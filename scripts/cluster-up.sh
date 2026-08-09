#!/usr/bin/env bash
#
# Stands up the local platform: OCI registry, kind cluster wired to it, and
# kapp-controller. Idempotent — safe to re-run; it only creates what is missing.
#
# Deliberately separate from setup.sh so the slow, stable part (cluster) is not
# rebuilt on every application change during development.

source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

KAPP_CONTROLLER_VERSION="${KAPP_CONTROLLER_VERSION:-v0.60.4}"

require_tools docker kind kubectl kapp openssl
require_docker

# ---------------------------------------------------------------------------
stage "1/4  local OCI registry"
# ---------------------------------------------------------------------------
# Everything flows through here: service images AND imgpkg package bundles.
# kapp-controller runs inside the cluster with no docker daemon, so a real
# registry endpoint is the only way it can fetch what we publish.
#
# The registry serves TLS rather than plain HTTP. This is not optional polish:
# kapp-controller fetches bundles with an HTTPS client and offers no
# HTTP-fallback switch, so a plain-HTTP registry fails with
# "server gave HTTP response to HTTPS client". A self-signed cert plus a
# caCerts entry on kapp-controller is the smallest thing that actually works,
# and it mirrors how a real registry would be trusted.
if [[ ! -s "${REGISTRY_CA_CERT}" ]]; then
  mkdir -p "${REGISTRY_CERT_DIR}"
  openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes \
    -keyout "${REGISTRY_CERT_DIR}/tls.key" \
    -out "${REGISTRY_CA_CERT}" \
    -subj "/CN=${REGISTRY_NAME}" \
    -addext "subjectAltName=DNS:${REGISTRY_NAME},DNS:localhost,IP:127.0.0.1" \
    >/dev/null 2>&1
  ok "generated registry TLS certificate (${REGISTRY_CERT_DIR})"
else
  ok "reusing registry TLS certificate"
fi

if [[ "$(docker inspect -f '{{.State.Running}}' "${REGISTRY_NAME}" 2>/dev/null || true)" == "true" ]]; then
  ok "registry ${REGISTRY_NAME} already running on ${REGISTRY_HOST}"
else
  docker rm -f "${REGISTRY_NAME}" >/dev/null 2>&1 || true
  docker run -d --restart=always \
    --name "${REGISTRY_NAME}" \
    -p "127.0.0.1:${REGISTRY_PORT}:5000" \
    -v "${REGISTRY_CERT_DIR}:/certs:ro" \
    -e REGISTRY_HTTP_TLS_CERTIFICATE=/certs/tls.crt \
    -e REGISTRY_HTTP_TLS_KEY=/certs/tls.key \
    registry:2 >/dev/null
  ok "registry started on ${REGISTRY_HOST} (TLS)"
fi

# ---------------------------------------------------------------------------
stage "2/4  kind cluster"
# ---------------------------------------------------------------------------
if kind get clusters 2>/dev/null | grep -qx "${CLUSTER_NAME}"; then
  ok "cluster ${CLUSTER_NAME} already exists"
else
  require_free_ports "${BOOKING_HOST_PORT}" "${PAYMENT_HOST_PORT}"
  rendered="$(mktemp)"
  # sed rather than envsubst: gettext is not installed by default on macOS and
  # this script has to run on a reviewer's machine untouched.
  sed -e "s|\${CLUSTER_NAME}|${CLUSTER_NAME}|g" \
      -e "s|\${BOOKING_HOST_PORT}|${BOOKING_HOST_PORT}|g" \
      -e "s|\${PAYMENT_HOST_PORT}|${PAYMENT_HOST_PORT}|g" \
    "${REPO_ROOT}/scripts/kind/cluster.yaml.tpl" > "${rendered}"
  kind create cluster --config "${rendered}" --wait 120s
  rm -f "${rendered}"
  ok "cluster ${CLUSTER_NAME} created"
fi

kubectl config use-context "kind-${CLUSTER_NAME}" >/dev/null
ok "kubectl context set to kind-${CLUSTER_NAME}"

# Teach every node to resolve ${REGISTRY_HOST} to the registry container.
log "wiring nodes to the registry"
for node in $(kind get nodes --name "${CLUSTER_NAME}"); do
  docker exec "${node}" mkdir -p "/etc/containerd/certs.d/${REGISTRY_HOST}"
  docker exec -i "${node}" cp /dev/stdin "/etc/containerd/certs.d/${REGISTRY_HOST}/hosts.toml" <<EOF
[host."https://${REGISTRY_IN_CLUSTER}"]
  capabilities = ["pull", "resolve"]
  skip_verify = true
EOF
done
ok "containerd on $(kind get nodes --name "${CLUSTER_NAME}" | wc -l | tr -d ' ') nodes points at ${REGISTRY_IN_CLUSTER}"

# The registry must share kind's docker network or the nodes cannot resolve it.
if [[ "$(docker inspect -f '{{json .NetworkSettings.Networks.kind}}' "${REGISTRY_NAME}")" == "null" ]]; then
  docker network connect kind "${REGISTRY_NAME}"
  ok "registry joined the kind network"
else
  ok "registry already on the kind network"
fi

# Convention documented by kind so other tooling can discover the registry.
kubectl apply -f - >/dev/null <<EOF
apiVersion: v1
kind: ConfigMap
metadata:
  name: local-registry-hosting
  namespace: kube-public
data:
  localRegistryHosting.v1: |
    host: "${REGISTRY_HOST}"
    help: "https://kind.sigs.k8s.io/docs/user/local-registry/"
EOF

# ---------------------------------------------------------------------------
stage "3/4  kapp-controller"
# ---------------------------------------------------------------------------
if kubectl get deployment kapp-controller -n kapp-controller >/dev/null 2>&1; then
  ok "kapp-controller already installed"
else
  kapp deploy -a kapp-controller -y \
    -f "https://github.com/carvel-dev/kapp-controller/releases/download/${KAPP_CONTROLLER_VERSION}/release.yml"
  ok "kapp-controller ${KAPP_CONTROLLER_VERSION} installed"
fi

# kapp-controller fetches bundles itself, with its own HTTPS client — containerd's
# certs.d does not apply to it. Handing it the registry's certificate as a trusted
# CA is what makes `fetch.imgpkgBundle` work against our local registry.
kubectl create secret generic kapp-controller-config \
  -n kapp-controller \
  --from-file=caCerts="${REGISTRY_CA_CERT}" \
  --dry-run=client -o yaml | kubectl apply -f - >/dev/null
kubectl rollout restart deployment/kapp-controller -n kapp-controller >/dev/null
kubectl rollout status deployment/kapp-controller -n kapp-controller --timeout=120s >/dev/null
ok "kapp-controller trusts ${REGISTRY_IN_CLUSTER}"

# ---------------------------------------------------------------------------
stage "4/4  application namespace"
# ---------------------------------------------------------------------------
kubectl create namespace "${APP_NAMESPACE}" --dry-run=client -o yaml | kubectl apply -f - >/dev/null
ok "namespace ${APP_NAMESPACE} ready"

printf '\n'
ok "platform is up"
printf '    registry (host)    : %s\n' "${REGISTRY_HOST}"
printf '    registry (cluster) : %s\n' "${REGISTRY_IN_CLUSTER}"
printf '    context            : kind-%s\n' "${CLUSTER_NAME}"
printf '    booking            : http://localhost:%s\n' "${BOOKING_HOST_PORT}"
printf '    payment            : http://localhost:%s\n' "${PAYMENT_HOST_PORT}"
printf '    next               : ./scripts/setup.sh\n\n'
