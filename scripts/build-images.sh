#!/usr/bin/env bash
#
# Compiles both services and pushes their images to the local registry.
#
#   ./scripts/build-images.sh
#
# Split out of setup.sh so a code change can be redeployed without rebuilding
# the cluster. In production this is CI's job, triggered by a commit.
set -euo pipefail

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools docker
require_docker

VERSION="$(app_version)"

log "compiling (tests are run separately by ./gradlew build)"
# clean, and the Dockerfile depends on it: it copies build/libs/*.jar, and Docker
# does not reject a glob that matches twice — it copies each match over the same
# destination, leaving whichever version sorts last. No Gradle task removes an
# artifact it did not create, so without clean a version bump would leave the
# previous release's jar behind and the image could quietly ship it.
"${REPO_ROOT}/gradlew" --quiet --project-dir "${REPO_ROOT}" clean \
  :services:booking-service:bootJar :services:payment-service:bootJar

for service in booking-service payment-service; do
  image="${REGISTRY_HOST}/${service}:${VERSION}"
  log "building ${image}"
  # The Dockerfile expects the jar to exist; it never runs Gradle itself, so the
  # build context stays one directory instead of the whole repository.
  docker build --quiet --tag "${image}" "${REPO_ROOT}/services/${service}" >/dev/null

  log "pushing ${image}"
  # Docker treats localhost registries as insecure, so the self-signed
  # certificate needs no extra trust here. kbld and imgpkg do need it.
  docker push --quiet "${image}" >/dev/null
done

ok "images built and pushed at ${VERSION}"
