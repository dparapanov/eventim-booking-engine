#!/usr/bin/env bash
#
# Packages each component as an imgpkg bundle and publishes a PackageRepository
# bundle that points at them by digest.
#
#   ./scripts/publish-packages.sh

set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools kbld imgpkg ytt
require_docker

VERSION="$(app_version)"
COMPONENTS=(postgresql booking-service payment-service)

LOCKS="$(mktemp -d)"
trap 'rm -rf "${LOCKS}"' EXIT

# imgpkg writes a BundleLock recording the digest it just pushed, so the digest
# comes from the tool that produced it rather than a second call to the registry.
bundle_digest() {
  awk -F'@' '/^  image:/ { gsub(/ /, "", $2); print $2 }' "$1"
}

for component in "${COMPONENTS[@]}"; do
  log "locking images for ${component}"
  # kbld will not create the directory, and the lock is not committed.
  mkdir -p "${REPO_ROOT}/packages/${component}/.imgpkg"
  kbld --file "${REPO_ROOT}/packages/${component}/config/" \
       --imgpkg-lock-output "${REPO_ROOT}/packages/${component}/.imgpkg/images.yml" \
       $(imgpkg_tls_args) >/dev/null

  log "pushing bundle packages/${component}:${VERSION}"
  imgpkg push $(imgpkg_tls_args) \
    --bundle "${REGISTRY_HOST}/packages/${component}:${VERSION}" \
    --file "${REPO_ROOT}/packages/${component}" \
    --lock-output "${LOCKS}/${component}.yml" >/dev/null

  ok "pushed ${component}"
done

# Read separately rather than into an associative array: macOS ships bash 3.2.
POSTGRESQL_DIGEST="$(bundle_digest "${LOCKS}/postgresql.yml")"
BOOKING_DIGEST="$(bundle_digest "${LOCKS}/booking-service.yml")"
PAYMENT_DIGEST="$(bundle_digest "${LOCKS}/payment-service.yml")"
for digest in "${POSTGRESQL_DIGEST}" "${BOOKING_DIGEST}" "${PAYMENT_DIGEST}"; do
  [[ -n "${digest}" ]] || die "a bundle digest came back empty"
done

# The Package CRs address bundles as kapp-controller reaches the registry, which
# is not the address used to push them. Same content, same digest, two names.
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}" "${LOCKS}"' EXIT
mkdir -p "${WORK}/packages" "${WORK}/.imgpkg"

log "rendering PackageRepository contents"
ytt --file "${REPO_ROOT}/packages/repo/packages/" \
  --data-value "version=${VERSION}" \
  --data-value "bundles.postgresql=${REGISTRY_IN_CLUSTER}/packages/postgresql@${POSTGRESQL_DIGEST}" \
  --data-value "bundles.bookingService=${REGISTRY_IN_CLUSTER}/packages/booking-service@${BOOKING_DIGEST}" \
  --data-value "bundles.paymentService=${REGISTRY_IN_CLUSTER}/packages/payment-service@${PAYMENT_DIGEST}" \
  > "${WORK}/packages/packages.yml"

kbld --file "${WORK}/packages/" --imgpkg-lock-output "${WORK}/.imgpkg/images.yml" \
  $(imgpkg_tls_args) >/dev/null

log "pushing bundle packages/repo:${VERSION}"
imgpkg push $(imgpkg_tls_args) \
  --bundle "${REGISTRY_HOST}/packages/repo:${VERSION}" --file "${WORK}" \
  --lock-output "${LOCKS}/repo.yml" >/dev/null

REPO_DIGEST="$(bundle_digest "${LOCKS}/repo.yml")"
ok "repository ${REGISTRY_IN_CLUSTER}/packages/repo@${REPO_DIGEST}"
printf '%s\n' "${REPO_DIGEST}" > "${REPO_ROOT}/.local/repo-digest"
