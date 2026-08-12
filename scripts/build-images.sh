#!/usr/bin/env bash
#
# Compiles both services and pushes their images to the local registry.
# Separate from setup.sh so a code change can be redeployed without rebuilding
# the cluster. In production this is CI's job.
#
#   ./scripts/build-images.sh
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools docker
require_docker

VERSION="$(app_version)"

log "compiling (tests are run separately by ./gradlew build)"
# clean matters: the Dockerfile copies build/libs/*.jar, and Docker answers a
# glob that matches twice by copying each over the same destination, keeping
# whichever version sorts last. Gradle never removes a jar it did not create.
"${REPO_ROOT}/gradlew" --quiet --project-dir "${REPO_ROOT}" clean \
  :services:booking-service:bootJar :services:payment-service:bootJar

for service in booking-service payment-service; do
  image="${REGISTRY_HOST}/${service}:${VERSION}"

  log "building ${image}"
  docker build --quiet --tag "${image}" "${REPO_ROOT}/services/${service}" >/dev/null

  log "pushing ${image}"
  # Docker exempts localhost registries from TLS checks. kbld and imgpkg do not.
  docker push --quiet "${image}" >/dev/null
done

ok "images built and pushed at ${VERSION}"
