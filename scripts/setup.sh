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
"${REPO_ROOT}/scripts/build-images.sh"

# ---------------------------------------------------------------------------
stage "PUBLISH  push images and package bundles  (CI's job in production)"
# ---------------------------------------------------------------------------
"${REPO_ROOT}/scripts/publish-packages.sh"

# ---------------------------------------------------------------------------
stage "RECONCILE  hand off to the cluster        (never CI's job)"
# ---------------------------------------------------------------------------
# Everything above ended at a digest in the registry. From here the cluster
# pulls: kapp only applies the CRs, and kapp-controller does the fetching,
# templating and deploying on its own.
REPO_DIGEST="$(cat "${REPO_ROOT}/.local/repo-digest")"
ytt --file "${REPO_ROOT}/installs/" \
    --data-value "repositoryBundle=${REGISTRY_IN_CLUSTER}/packages/repo@${REPO_DIGEST}" \
  | kapp deploy --app eventim-installs --namespace "${APP_NAMESPACE}" --file - --yes

log "waiting for rollouts"
for deployment in postgres booking-service payment-service; do
  kubectl rollout status "deploy/${deployment}" -n "${APP_NAMESPACE}" --timeout=5m
done

# ---------------------------------------------------------------------------
stage "VERIFY  end to end against the deployed stack"
# ---------------------------------------------------------------------------
"${REPO_ROOT}/scripts/smoke-test.sh"

printf '\n'
ok "eventim-booking-engine ${VERSION} is deployed and answering"
log "booking  http://localhost:${BOOKING_HOST_PORT}"
log "payment  http://localhost:${PAYMENT_HOST_PORT}"
