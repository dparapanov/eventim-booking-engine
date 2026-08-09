#!/usr/bin/env bash
#
# The deliverable entry point: one command, clean machine to running stack.
#
#   ./scripts/setup.sh
#
# The three stages below are deliberately labelled, because in a real deployment
# they do not live together. BUILD and PUBLISH belong to CI, triggered by a
# commit; RECONCILE belongs to the cluster, which pulls from the registry on its
# own schedule. They share a script here only because a reviewer has one laptop
# and no CI system. The registry is the seam between them.

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools docker kind kubectl ytt kbld kapp imgpkg
require_docker

VERSION="$(app_version)"
log "eventim-booking-engine ${VERSION}"

# ---------------------------------------------------------------------------
stage "PLATFORM  registry + kind + kapp-controller"
# ---------------------------------------------------------------------------
"${REPO_ROOT}/scripts/cluster-up.sh"

# ---------------------------------------------------------------------------
stage "BUILD  compile services and bake images   (CI's job in production)"
# ---------------------------------------------------------------------------
# Phase 5. Planned:
#   ./gradlew build
#   docker buildx build -t ${REGISTRY_HOST}/booking-service:${VERSION} services/booking-service
#   docker buildx build -t ${REGISTRY_HOST}/payment-service:${VERSION} services/payment-service
warn "BUILD not implemented yet (Phase 5)"

# ---------------------------------------------------------------------------
stage "PUBLISH  push images and package bundles  (CI's job in production)"
# ---------------------------------------------------------------------------
# Phase 6. Planned:
#   kbld resolves logical image names to digests and pushes
#   imgpkg push each packages/<component> bundle
#   imgpkg push the packages/repo bundle carrying the Package/PackageMetadata CRs
warn "PUBLISH not implemented yet (Phase 6)"

# ---------------------------------------------------------------------------
stage "RECONCILE  hand off to the cluster        (never CI's job)"
# ---------------------------------------------------------------------------
# Phase 6/7. Planned:
#   kapp deploy the PackageRepository
#   kapp deploy installs/ (PackageInstall CRs + values Secret + RBAC)
#   wait for reconciliation, then run scripts/smoke-test.sh
warn "RECONCILE not implemented yet (Phase 6/7)"

printf '\n'
ok "platform ready — application stages land in Phases 5-7"
