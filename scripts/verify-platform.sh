#!/usr/bin/env bash
#
# Proves the platform can actually do what Phase 6 needs, before any packaging
# exists to debug at the same time:
#
#   host  --imgpkg push-->  registry  --kapp-controller fetch-->  ytt/kbld/kapp
#
# Pushes a throwaway bundle containing one ConfigMap, has kapp-controller deploy
# it, asserts the ConfigMap exists, then removes everything.

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

require_tools docker kubectl imgpkg
require_docker

PROBE=carvel-probe
PROBE_IMAGE="${REGISTRY_HOST}/${PROBE}:v1"
PROBE_IMAGE_IN_CLUSTER="${REGISTRY_IN_CLUSTER}/${PROBE}:v1"
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT

[[ -s "${REGISTRY_CA_CERT}" ]] || die "registry certificate missing — run ./scripts/cluster-up.sh first"

cleanup_cluster() {
  kubectl -n "${APP_NAMESPACE}" delete app "${PROBE}" --ignore-not-found --timeout=90s >/dev/null 2>&1 || true
  kubectl -n "${APP_NAMESPACE}" delete sa "${PROBE}-sa" --ignore-not-found >/dev/null 2>&1 || true
  kubectl delete clusterrolebinding "${PROBE}-sa-admin" --ignore-not-found >/dev/null 2>&1 || true
}

stage "1/4  build a throwaway bundle"
mkdir -p "${WORK}/bundle/.imgpkg" "${WORK}/bundle/config"
cat > "${WORK}/bundle/.imgpkg/images.yml" <<'EOF'
apiVersion: imgpkg.carvel.dev/v1alpha1
kind: ImagesLock
images: []
EOF
cat > "${WORK}/bundle/config/configmap.yml" <<EOF
apiVersion: v1
kind: ConfigMap
metadata:
  name: ${PROBE}-result
data:
  fetched: "true"
EOF
ok "bundle staged"

stage "2/4  push to the registry"
# imgpkg has no localhost TLS exemption the way docker does, so it always needs
# the CA explicitly.
imgpkg push $(imgpkg_tls_args) -b "${PROBE_IMAGE}" -f "${WORK}/bundle" >/dev/null
ok "pushed ${PROBE_IMAGE}"

stage "3/4  let kapp-controller fetch and deploy it"
cleanup_cluster
kubectl apply -f - >/dev/null <<EOF
apiVersion: v1
kind: ServiceAccount
metadata: {name: ${PROBE}-sa, namespace: ${APP_NAMESPACE}}
---
apiVersion: rbac.authorization.k8s.io/v1
kind: ClusterRoleBinding
metadata: {name: ${PROBE}-sa-admin}
subjects:
- kind: ServiceAccount
  name: ${PROBE}-sa
  namespace: ${APP_NAMESPACE}
roleRef: {apiGroup: rbac.authorization.k8s.io, kind: ClusterRole, name: cluster-admin}
---
apiVersion: kappctrl.k14s.io/v1alpha1
kind: App
metadata: {name: ${PROBE}, namespace: ${APP_NAMESPACE}}
spec:
  serviceAccountName: ${PROBE}-sa
  fetch:
  - imgpkgBundle:
      image: ${PROBE_IMAGE_IN_CLUSTER}
  template:
  # Scope ytt to config/ — templating the whole bundle would feed it
  # .imgpkg/images.yml, which kapp then rejects as an invalid resource.
  - ytt:
      paths: ["config"]
  - kbld:
      paths: ["-", ".imgpkg/images.yml"]
  deploy:
  - kapp: {}
EOF

status=""
for _ in $(seq 1 60); do
  status="$(kubectl -n "${APP_NAMESPACE}" get app "${PROBE}" \
    -o jsonpath='{.status.friendlyDescription}' 2>/dev/null || true)"
  [[ "${status}" == "Reconcile succeeded" ]] && break
  [[ "${status}" == Reconcile\ failed* ]] && break
  sleep 2
done

if [[ "${status}" != "Reconcile succeeded" ]]; then
  warn "App status: ${status:-<none>}"
  kubectl -n "${APP_NAMESPACE}" get app "${PROBE}" \
    -o jsonpath='{.status.usefulErrorMessage}' 2>/dev/null >&2 || true
  cleanup_cluster
  die "kapp-controller could not reconcile the probe bundle"
fi
ok "reconcile succeeded"

stage "4/4  assert and clean up"
result="$(kubectl -n "${APP_NAMESPACE}" get cm "${PROBE}-result" \
  -o jsonpath='{.data.fetched}' 2>/dev/null || true)"
cleanup_cluster
[[ "${result}" == "true" ]] || die "probe ConfigMap was not deployed"
ok "ConfigMap deployed by kapp-controller"

printf '\n'
ok "platform verified: push → fetch → ytt → kbld → kapp all work"
