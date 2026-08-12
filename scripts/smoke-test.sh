#!/usr/bin/env bash
#
# End-to-end check against the deployed stack. Run by setup.sh once RECONCILE
# completes, and useful on its own during development.
#
# Ports come from the kind extraPortMappings in scripts/kind/cluster.yaml.tpl.

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools curl

BOOKING_URL="${BOOKING_URL:-http://localhost:${BOOKING_HOST_PORT}}"
PAYMENT_URL="${PAYMENT_URL:-http://localhost:${PAYMENT_HOST_PORT}}"

check_health() {
  local name="$1" url="$2"
  local code
  code="$(curl -fsS -o /dev/null -w '%{http_code}' --max-time 10 "${url}/actuator/health" 2>/dev/null || echo 000)"
  [[ "${code}" == "200" ]] && ok "${name} healthy (${url})" && return 0
  warn "${name} unhealthy — HTTP ${code} from ${url}/actuator/health"
  return 1
}

stage "health"
failed=0
check_health booking-service "${BOOKING_URL}" || failed=1
check_health payment-service "${PAYMENT_URL}" || failed=1
(( failed == 0 )) || die "smoke test failed"

stage "booking flow"

DEMO_EVENT="11111111-1111-1111-1111-111111111111"
api() { curl -fsS --max-time 20 "$@"; }

seats_free() {
  api "${BOOKING_URL}/v1/events/${DEMO_EVENT}/seats" \
    | tr '{' '\n' | grep '"status":"AVAILABLE"' | sed 's/.*"id":"\([^"]*\)".*/\1/'
}

total="$(api "${BOOKING_URL}/v1/events/${DEMO_EVENT}/seats" | tr ',' '\n' | grep -c '"id"')"
[[ "${total}" -gt 0 ]] || die "no seats returned for the demo event"
ok "availability lists ${total} seats"

# --- a hold, then a checkout ------------------------------------------------
seat="$(seats_free | head -1)"
[[ -n "${seat}" ]] || die "no available seat to reserve"
reservation="$(api -X POST "${BOOKING_URL}/v1/reservations" -H 'Content-Type: application/json' \
  -d "{\"eventId\":\"${DEMO_EVENT}\",\"seatIds\":[\"${seat}\"],\"customerRef\":\"smoke\"}" \
  | sed 's/.*"reservationId":"\([^"]*\)".*/\1/')"
[[ -n "${reservation}" ]] || die "reservation was not created"
ok "held a seat as ${reservation}"

confirmed="$(api -X POST "${BOOKING_URL}/v1/checkout" -H 'Content-Type: application/json' \
  -d "{\"reservationId\":\"${reservation}\",\"paymentMethod\":\"smoke-card\"}")"
grep -q '"status":"CONFIRMED"' <<<"${confirmed}" || die "checkout did not confirm: ${confirmed}"
grep -q '"status":"BOOKED"' <<<"${confirmed}" || die "seats were not booked: ${confirmed}"
ok "checkout confirmed and booked the seat"

# --- replaying it must not charge again --------------------------------------
payment="$(sed 's/.*"paymentId":"\([^"]*\)".*/\1/' <<<"${confirmed}")"
replay="$(api -X POST "${BOOKING_URL}/v1/checkout" -H 'Content-Type: application/json' \
  -d "{\"reservationId\":\"${reservation}\",\"paymentMethod\":\"smoke-card\"}")"
grep -q "\"paymentId\":\"${payment}\"" <<<"${replay}" \
  || die "replayed checkout returned a different payment"
ok "replayed checkout returned the original charge"

# --- the guarantee, against whatever replica the load balancer picks ---------
stage "contention"
contested="$(seats_free | head -1)"
[[ -n "${contested}" ]] || die "no free seat left to contend for"

attempts=50
results="$(mktemp)"; trap 'rm -f "${results}"' EXIT
for i in $(seq 1 "${attempts}"); do
  (curl -s -o /dev/null -w '%{http_code}\n' --max-time 20 \
     -X POST "${BOOKING_URL}/v1/reservations" -H 'Content-Type: application/json' \
     -d "{\"eventId\":\"${DEMO_EVENT}\",\"seatIds\":[\"${contested}\"],\"customerRef\":\"rush-${i}\"}" \
     >> "${results}") &
done
wait

winners="$(grep -c '^201$' "${results}" || true)"
rejected="$(grep -c '^409$' "${results}" || true)"
[[ "${winners}" == "1" ]] || die "${attempts} requests for one seat produced ${winners} winners"
[[ "${rejected}" == "$((attempts - 1))" ]] \
  || die "expected $((attempts - 1)) rejections, got ${rejected}"
ok "${attempts} concurrent requests for one seat: 1 winner, ${rejected} clean 409s"

printf '\n'
ok "smoke test passed"
