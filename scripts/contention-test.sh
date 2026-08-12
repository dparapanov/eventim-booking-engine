#!/usr/bin/env bash
#
# Fires N concurrent reservations at a single seat and reports the outcome.
#
#   ./scripts/contention-test.sh          # 50 requests, the brief's number
#   ./scripts/contention-test.sh 200      # or any other
#
# Exactly one request must win. Every other one must be told 409, immediately,
# rather than being queued or served a seat somebody else already has.
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools curl

ATTEMPTS="${1:-50}"
BOOKING_URL="${BOOKING_URL:-http://localhost:${BOOKING_HOST_PORT}}"
DEMO_EVENT="${DEMO_EVENT:-11111111-1111-1111-1111-111111111111}"

seat="$(curl -fsS "${BOOKING_URL}/v1/events/${DEMO_EVENT}/seats" \
  | tr '{' '\n' | grep '"status":"AVAILABLE"' | sed 's/.*"id":"\([^"]*\)".*/\1/' | head -1)"
[[ -n "${seat}" ]] || die "no AVAILABLE seat left — reset the demo data first (see docs/cheatsheet.md)"

log "${ATTEMPTS} concurrent requests for seat ${seat}"
results="$(mktemp)"
trap 'rm -f "${results}"' EXIT

started="$(date +%s)"
for i in $(seq 1 "${ATTEMPTS}"); do
  (curl -s -o /dev/null -w '%{http_code}\n' --max-time 30 \
     -X POST "${BOOKING_URL}/v1/reservations" -H 'Content-Type: application/json' \
     -d "{\"eventId\":\"${DEMO_EVENT}\",\"seatIds\":[\"${seat}\"],\"customerRef\":\"rush-${i}\"}" \
     >> "${results}") &
done
wait
elapsed="$(( $(date +%s) - started ))"

# Counted by subtraction rather than an inverted match: BSD grep and GNU grep
# disagree about \| in a basic regular expression, and this has to be right.
total="$(wc -l < "${results}" | tr -d ' ')"
winners="$(grep -c '^201$' "${results}" || true)"
conflicts="$(grep -c '^409$' "${results}" || true)"
other="$(( total - winners - conflicts ))"

printf '\n'
log "requests ${total}"
log "won      ${winners}"
log "409      ${conflicts}"
log "other    ${other}"
log "elapsed  ${elapsed}s"
printf '\n'

[[ "${winners}" == "1" ]] || die "expected exactly 1 winner, got ${winners}"
[[ "${other}" == "0" ]] || die "${other} requests failed with something other than 201/409"
ok "exactly one winner, ${conflicts} clean rejections, nothing else"
