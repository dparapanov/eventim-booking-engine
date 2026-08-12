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
# clean, so build/libs cannot hold a jar from an earlier version: no Gradle task
# removes an artifact it did not create, and a stale one is how an image ends up
# silently running the previous release.
"${REPO_ROOT}/gradlew" --quiet --project-dir "${REPO_ROOT}" clean \
  :services:booking-service:bootJar :services:payment-service:bootJar

for service in booking-service payment-service; do
  image="${REGISTRY_HOST}/${service}:${VERSION}"
  jar="${REPO_ROOT}/services/${service}/build/libs/${service}-${VERSION}.jar"
  [[ -f "${jar}" ]] || die "expected ${jar} after the Gradle build"

  log "building ${image}"
  # The Dockerfile expects the jar to exist; it never runs Gradle itself, so the
  # build context stays one directory instead of the whole repository.
  #
  # The jar is named exactly rather than globbed. A stale jar from an earlier
  # version left in build/libs makes build/libs/*.jar match twice, and Docker
  # then copies both in alphabetical order, silently shipping whichever version
  # string sorts last: 0.10.0 loses to 0.9.0.
  docker build --quiet --tag "${image}" \
    --build-arg "JAR_FILE=build/libs/${service}-${VERSION}.jar" \
    "${REPO_ROOT}/services/${service}" >/dev/null

  log "pushing ${image}"
  # Docker treats localhost registries as insecure, so the self-signed
  # certificate needs no extra trust here. kbld and imgpkg do need it.
  docker push --quiet "${image}" >/dev/null
done

ok "images built and pushed at ${VERSION}"
