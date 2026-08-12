#!/usr/bin/env bash
#
# Packages each component as an imgpkg bundle and publishes a PackageRepository
# bundle that points at them by digest.
#
#   ./scripts/publish-packages.sh
#
# In production this is CI's job. The registry is the seam: everything below
# ends at a digest in the registry, and the cluster pulls from there on its own.
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools kbld imgpkg ytt
require_docker

VERSION="$(app_version)"
COMPONENTS=(postgresql booking-service payment-service)

# The digest of a freshly pushed bundle, read back over the host address.
bundle_digest() {
  curl -sk -o /dev/null -D - \
    -H "Accept: application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json" \
    "https://${REGISTRY_HOST}/v2/packages/$1/manifests/${VERSION}" \
    | grep -i '^docker-content-digest' | tr -d '\r' | awk '{print $2}'
}

for component in "${COMPONENTS[@]}"; do
  log "locking images for ${component}"
  # Pins every image the config names to a digest, so what the cluster runs can
  # never drift from what was published under this tag.
  kbld --file "${REPO_ROOT}/packages/${component}/config/" \
       --imgpkg-lock-output "${REPO_ROOT}/packages/${component}/.imgpkg/images.yml" \
       $(imgpkg_tls_args) >/dev/null

  log "pushing bundle packages/${component}:${VERSION}"
  imgpkg push $(imgpkg_tls_args) \
    --bundle "${REGISTRY_HOST}/packages/${component}:${VERSION}" \
    --file "${REPO_ROOT}/packages/${component}" >/dev/null

  ok "pushed ${component}"
done

# Read back separately rather than into an associative array: macOS still ships
# bash 3.2, which does not have them.
POSTGRESQL_DIGEST="$(bundle_digest postgresql)"
BOOKING_DIGEST="$(bundle_digest booking-service)"
PAYMENT_DIGEST="$(bundle_digest payment-service)"
for digest in "${POSTGRESQL_DIGEST}" "${BOOKING_DIGEST}" "${PAYMENT_DIGEST}"; do
  [[ -n "${digest}" ]] || die "a bundle digest came back empty"
done

# The Package CRs address bundles as kapp-controller reaches the registry, which
# is not the address used to push them. Same content, same digest, two names.
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT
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
  --bundle "${REGISTRY_HOST}/packages/repo:${VERSION}" --file "${WORK}" >/dev/null

REPO_DIGEST="$(bundle_digest repo)"
ok "repository ${REGISTRY_IN_CLUSTER}/packages/repo@${REPO_DIGEST}"
printf '%s\n' "${REPO_DIGEST}" > "${REPO_ROOT}/.local/repo-digest"
