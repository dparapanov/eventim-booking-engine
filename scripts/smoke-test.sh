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
# Phase 2/4. Planned:
#   GET  /v1/events/{id}/seats            -> availability
#   POST /v1/reservations                 -> reservationId + expiresAt
#   POST /v1/checkout                     -> CONFIRMED
#   re-POST the same checkout             -> idempotent, no second charge
#   concurrent reservations on one seat   -> exactly one winner
warn "booking flow assertions not implemented yet (Phase 2/4)"

printf '\n'
ok "smoke test passed"
