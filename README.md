# Eventim Booking Engine

A high-concurrency event ticketing engine: two Spring Boot services backed by
PostgreSQL, packaged with Carvel and deployed to a local `kind` cluster by
kapp-controller.

The design goal that drives everything else: **no double-bookings and no leaked
inventory**, under traffic spikes, slow payments, and process failures.

> **Status: skeleton.** The repository structure, build, and local platform are
> in place and working. Application logic lands in the phases listed at the
> bottom of this file.

## Requirements

| Tool | Purpose |
| --- | --- |
| JDK 17+ | Gradle downloads JDK 21 automatically if absent |
| Docker | local Postgres, image builds, kind nodes, registry |
| kind, kubectl | local cluster |
| ytt, kbld, kapp, imgpkg, kctrl | Carvel toolchain |

```bash
brew tap carvel-dev/carvel && brew trust carvel-dev/carvel
brew install ytt kbld kapp imgpkg vendir kctrl kind kubernetes-cli
```

## Quick start

```bash
./gradlew build                          # compile and test both services
./gradlew :services:booking-service:bootRun   # run it (starts Postgres too)

./scripts/cluster-up.sh          # registry + 3-node kind cluster + kapp-controller
./scripts/verify-platform.sh     # prove push -> fetch -> ytt -> kbld -> kapp works
./scripts/setup.sh               # the full deliverable path (Phases 5-7)
./scripts/cluster-down.sh        # tear the cluster down
```

Two commands worth knowing when something looks wrong:

```bash
kubectl get packagerepositories,packageinstalls,pods -n eventim   # what is deployed
curl -sk https://localhost:5001/v2/_catalog                       # what was published
```

## Development loop

Local iteration never touches Kubernetes. `compose.yaml` runs one Postgres with
a database per service, and Spring Boot's docker-compose support starts it on
`bootRun`, so a change is one command away — or one click from IntelliJ.

| | Booking | Payment |
| --- | --- | --- |
| URL | `http://localhost:18080` | `http://localhost:18081` |
| Database | `booking` | `payment` |
| Port inside the container | 8080 | 8081 |
| In-cluster NodePort | 30080 → host 18080 | 30081 → host 18081 |

The URL is the same whether a service is running locally via `bootRun` or
deployed to the cluster, so curl commands and demo scripts don't change.

The two services share a Postgres *container* but never a schema, so they stay
independently deployable while the demo stays a single container.

The ports are 18080/18081 rather than 8080/8081, which are the most contended
ports on a developer machine. `cluster-up.sh` checks them before creating the
cluster and names the offending container if one is taken; override with
`BOOKING_HOST_PORT` / `PAYMENT_HOST_PORT`.

## Layout

```
services/          Spring Boot sources, one Gradle subproject each
packages/          Carvel Package CRs, ytt templates, kbld config  (build-time)
installs/          PackageInstall CRs and values                   (deploy-time)
scripts/           setup.sh and the local platform lifecycle
specs/             implementation plan and open decisions
docs/              design notes and decision records
```

The `packages/` and `installs/` split is the point of the exercise: the first is
authored by whoever builds the software, the second by whoever runs it.

## How a commit becomes a running pod

```
Gradle  ──► jar ──► Docker image ─┐
                                  ├──► local registry ──► kapp-controller ──► pods
ytt templates ──► imgpkg bundle ──┘        (the seam)         (reconciles)
```

`scripts/setup.sh` prints its stages as **BUILD**, **PUBLISH**, **RECONCILE**.
In production the first two run in CI on commit and the third is the cluster's
job; they share one script here only because a reviewer has one laptop and no CI.
kapp-controller never builds anything — it has no source and no Docker daemon,
so it can only reconcile artifacts that already exist in the registry.

`kind load docker-image` is deliberately *not* used: kapp-controller fetches
imgpkg bundles over a registry API, and a sideloaded image is invisible to it.
That is why a registry exists from the very first script — and why it serves
TLS, since kapp-controller's fetcher has no plain-HTTP mode. See
[docs/packaging.md](docs/packaging.md).

## Roadmap

Full plan, open questions and cut list: [specs/plan.md](specs/plan.md).

| Phase | Scope | State |
| --- | --- | --- |
| 0 | Repo skeleton, Gradle build, local platform, verified Carvel loop | **done** |
| 1 | Seat/reservation schema and the concurrency core | next |
| 2 | Booking API: seats, reservations | |
| 3 | Payment API: payments, refunds, idempotency, simulation headers | |
| 4 | Checkout saga, compensation, reconciler | |
| 5 | Images (BUILD stage) | |
| 6 | Carvel packaging (PUBLISH + RECONCILE stages) | |
| 7 | setup.sh end to end | |
| 8 | Load and chaos testing, trade-off docs, demo | |

Phase 1 is where the assignment is won: seat acquisition is a single atomic
conditional `UPDATE` whose affected-row count must equal the number of seats
requested, with lazy expiry of stale holds, so correctness never depends on a
background job being alive.
