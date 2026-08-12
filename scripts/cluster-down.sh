#!/usr/bin/env bash
#
# Tears the local platform down. `--keep-registry` preserves the registry so a
# rebuild does not have to re-push every layer.

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

KEEP_REGISTRY=false
[[ "${1:-}" == "--keep-registry" ]] && KEEP_REGISTRY=true

if kind get clusters 2>/dev/null | grep -qx "${CLUSTER_NAME}"; then
  kind delete cluster --name "${CLUSTER_NAME}"
  ok "cluster ${CLUSTER_NAME} deleted"
else
  ok "cluster ${CLUSTER_NAME} not present"
fi

if [[ "${KEEP_REGISTRY}" == "true" ]]; then
  ok "registry ${REGISTRY_NAME} and its certificate kept"
else
  docker rm -f "${REGISTRY_NAME}" >/dev/null 2>&1 && ok "registry ${REGISTRY_NAME} removed" \
    || ok "registry ${REGISTRY_NAME} not present"
  # The certificate belongs to that registry: a running one serves the copy it
  # read at startup, so keeping the files without the container would leave
  # cluster-up reusing a certificate nothing is presenting any more.
  rm -rf "${REGISTRY_CERT_DIR}"
  ok "registry certificate removed"
fi
