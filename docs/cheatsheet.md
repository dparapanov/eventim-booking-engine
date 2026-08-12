# Cheatsheet

Everything below was run against this repository. Ports come from
`scripts/lib/common.sh`; override with `BOOKING_HOST_PORT` / `PAYMENT_HOST_PORT`.

```bash
EVENT=11111111-1111-1111-1111-111111111111
BOOKING=http://localhost:18080
PAYMENT=http://localhost:18081
```

## From nothing to a running stack

```bash
./scripts/cluster-down.sh        # remove cluster + registry (safe if absent)
./scripts/setup.sh               # ~3.5 min: build, publish, reconcile, verify
```

`setup.sh` ends with the smoke test, so a clean exit means the stack is up **and**
the guarantee held. To tear down but keep pushed layers: `./scripts/cluster-down.sh --keep-registry`.

Individual stages, when iterating:

```bash
./scripts/cluster-up.sh          # registry + kind + kapp-controller only
./scripts/build-images.sh        # recompile and push images
./scripts/publish-packages.sh    # re-bundle and publish packages
./scripts/smoke-test.sh          # re-run the assertions on their own
```

## Tests

```bash
./gradlew build                                              # all 48, both services
./gradlew :services:booking-service:test --tests '*ReservationServiceTest'
./gradlew :services:booking-service:test --tests '*CheckoutServiceTest'
./gradlew :services:booking-service:test --tests '*StuckCheckoutReconcilerTest'
open services/booking-service/build/reports/tests/test/index.html
```

Gradle caches passing tests; add `--rerun-tasks` to force them.

### Contention against the deployed cluster

```bash
./scripts/contention-test.sh          # 50 concurrent on one seat
./scripts/contention-test.sh 200      # any number
```

```
==> requests 100
==> won      1
==> 409      99
==> other    0
  ✓ exactly one winner, 99 clean rejections, nothing else
```

Requests are load-balanced across two booking pods on two nodes, so this proves
the guarantee across processes, not just across threads in one JVM.

## The three endpoints

```bash
curl -s $BOOKING/v1/events/$EVENT/seats | jq '.[:3]'

SEATS=$(curl -s $BOOKING/v1/events/$EVENT/seats \
        | jq -c '[.[] | select(.status=="AVAILABLE") | .id][:2]')
R=$(curl -s -X POST $BOOKING/v1/reservations -H 'Content-Type: application/json' \
     -d "{\"eventId\":\"$EVENT\",\"seatIds\":$SEATS,\"customerRef\":\"me\"}" | jq -r .reservationId)

curl -s -X POST $BOOKING/v1/checkout -H 'Content-Type: application/json' \
  -d "{\"reservationId\":\"$R\",\"paymentMethod\":\"card\"}" | jq
curl -s $BOOKING/v1/reservations/$R | jq
```

## Failure paths

| Goal | Command |
| --- | --- |
| Declined card → `402` | add `-H 'X-Simulate-Failure: decline'` to checkout |
| Provider outage → `503`, then auto-recovery | add `-H 'X-Simulate-Failure: error'` |
| Slow but successful | add `-H 'X-Simulate-Delay-Ms: 2000'` |
| Slower than the 10s read timeout | add `-H 'X-Simulate-Delay-Ms: 20000'` |

After an outage, watch the reconciler finish the job by itself:

```bash
watch -n2 "curl -s $BOOKING/v1/reservations/$R | jq -r .status"
# PAYMENT_PENDING -> CONFIRMED, roughly 30s later
```

### Hold lapsing mid-payment (the compensating refund)

```bash
kubectl set env deploy/booking-service -n eventim EVENTIM_BOOKING_HOLD_TTL=3s
kubectl rollout status deploy/booking-service -n eventim
# hold a seat, then check out with -H 'X-Simulate-Delay-Ms: 6000'
# -> 409, reservation REFUNDED, seat AVAILABLE, refund row written
kubectl set env deploy/booking-service -n eventim EVENTIM_BOOKING_HOLD_TTL=5m
```

### Killing it mid-payment

```bash
curl -s -X POST $BOOKING/v1/checkout -H 'Content-Type: application/json' \
  -H 'X-Simulate-Delay-Ms: 15000' \
  -d "{\"reservationId\":\"$R\",\"paymentMethod\":\"card\"}" &
kubectl delete pod -n eventim -l app.kubernetes.io/name=booking-service --grace-period=0 --force
kubectl rollout status deploy/booking-service -n eventim
watch -n2 "curl -s $BOOKING/v1/reservations/$R | jq -r .status"
```

## Postgres

Both databases live in one Postgres. `psql` is not needed on the host.

**In the cluster:**

```bash
kubectl exec -it -n eventim deploy/postgres -- psql -U eventim -d booking
kubectl exec -it -n eventim deploy/postgres -- psql -U eventim -d payment
```

**Locally** (`bootRun`, not Kubernetes):

```bash
docker exec -it eventim-postgres psql -U eventim -d booking
```

**From a GUI** — port-forward, then connect to `localhost:15432`, user/password
`eventim`/`eventim`:

```bash
kubectl port-forward -n eventim svc/postgres 15432:5432
```

### Queries worth having

```sql
-- seat inventory at a glance
SELECT status, count(*) FROM seat GROUP BY status;

-- reservations and where they got to
SELECT status, count(*) FROM reservation GROUP BY status;

-- anything the reconciler still owes work on
SELECT id, status, payment_attempts, last_attempt_at
  FROM reservation WHERE status IN ('PAYMENT_PENDING','REFUND_PENDING');

-- one reservation, end to end
SELECT r.status, s.status AS seat_status, s.held_until
  FROM reservation r
  JOIN reservation_seat rs ON rs.reservation_id = r.id
  JOIN seat s ON s.id = rs.seat_id
 WHERE r.id = '<reservation-id>';
```

```sql
-- payment database: one charge per reservation, ever
SELECT reservation_id, status, amount_minor FROM payment ORDER BY created_at DESC LIMIT 10;
SELECT p.reservation_id, r.amount_minor, r.reason
  FROM refund r JOIN payment p ON p.id = r.payment_id;
```

## Resetting between demo runs

Seats get consumed. This puts all 40 back and clears both databases:

```bash
kubectl exec -n eventim deploy/postgres -- psql -U eventim -d booking -c "
UPDATE seat SET status='AVAILABLE', held_by=NULL, held_until=NULL;
DELETE FROM reservation_seat;
DELETE FROM reservation;"

kubectl exec -n eventim deploy/postgres -- psql -U eventim -d payment -c "
DELETE FROM refund; DELETE FROM payment;"
```

Order matters: `seat.held_by` references `reservation`, so the seats have to let
go before the reservations can be deleted.

## What is deployed

```bash
kubectl get packagerepositories,packageinstalls -n eventim
kubectl get pods -n eventim -o wide            # note the two booking pods, two nodes
kubectl logs -n eventim -l app.kubernetes.io/name=booking-service -f --tail=50
curl -sk https://localhost:5001/v2/_catalog    # what was published
kapp ls -n eventim
```
