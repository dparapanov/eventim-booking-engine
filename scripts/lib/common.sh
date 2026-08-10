#!/usr/bin/env bash
# Shared helpers for every script in this repo. Source, do not execute.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export REPO_ROOT

# --- cluster / registry identity -------------------------------------------
export CLUSTER_NAME="${CLUSTER_NAME:-eventim}"
export REGISTRY_NAME="${REGISTRY_NAME:-eventim-registry}"
export REGISTRY_PORT="${REGISTRY_PORT:-5001}"
# Host-side address used by docker push and imgpkg.
export REGISTRY_HOST="localhost:${REGISTRY_PORT}"
# In-cluster address used by kapp-controller and containerd.
export REGISTRY_IN_CLUSTER="${REGISTRY_NAME}:5000"
export APP_NAMESPACE="${APP_NAMESPACE:-eventim}"

# Host ports the kind control plane publishes. Deliberately not 8080/8081: those
# are the most contended ports on any developer machine. Override if these clash.
export BOOKING_HOST_PORT="${BOOKING_HOST_PORT:-18080}"
export PAYMENT_HOST_PORT="${PAYMENT_HOST_PORT:-18081}"

# Self-signed TLS material for the local registry. Generated on first
# cluster-up, gitignored, regenerated if deleted.
export REGISTRY_CERT_DIR="${REPO_ROOT}/.local/registry-certs"
export REGISTRY_CA_CERT="${REGISTRY_CERT_DIR}/tls.crt"

# imgpkg talks to the registry over TLS and has no localhost exemption, so every
# imgpkg invocation needs the CA. Use as: imgpkg push $(imgpkg_tls_args) ...
imgpkg_tls_args() {
  printf -- '--registry-ca-cert-path=%s' "${REGISTRY_CA_CERT}"
}

# Version stamped on images and packages; single source of truth is gradle.properties.
app_version() {
  grep -E '^appVersion=' "${REPO_ROOT}/gradle.properties" | cut -d= -f2
}

# --- logging ----------------------------------------------------------------
if [[ -t 1 ]]; then
  _C_RESET=$'\033[0m'; _C_BLUE=$'\033[34m'; _C_GREEN=$'\033[32m'
  _C_YELLOW=$'\033[33m'; _C_RED=$'\033[31m'; _C_BOLD=$'\033[1m'
else
  _C_RESET=""; _C_BLUE=""; _C_GREEN=""; _C_YELLOW=""; _C_RED=""; _C_BOLD=""
fi

log()   { printf '%s\n' "${_C_BLUE}==>${_C_RESET} $*"; }
ok()    { printf '%s\n' "${_C_GREEN}  ✓${_C_RESET} $*"; }
warn()  { printf '%s\n' "${_C_YELLOW}  !${_C_RESET} $*" >&2; }
die()   { printf '%s\n' "${_C_RED}  ✗${_C_RESET} $*" >&2; exit 1; }

# Marks the build / publish / reconcile boundaries so it is obvious which stage
# is running — in a real deployment the first two live in CI and the third does not.
stage() {
  printf '\n%s\n' "${_C_BOLD}${_C_BLUE}──── $* ────${_C_RESET}"
}

# --- preflight --------------------------------------------------------------
require_tools() {
  local missing=()
  for tool in "$@"; do
    command -v "$tool" >/dev/null 2>&1 || missing+=("$tool")
  done
  if (( ${#missing[@]} > 0 )); then
    warn "missing required tools: ${missing[*]}"
    cat >&2 <<'EOF'

  Install everything with:

    brew tap carvel-dev/carvel && brew trust carvel-dev/carvel
    brew install ytt kbld kapp imgpkg vendir kctrl kind kubernetes-cli

  Docker must also be running.
EOF
    exit 1
  fi
}

require_docker() {
  docker info >/dev/null 2>&1 || die "docker daemon is not reachable — start Docker and retry"
}

# kind publishes host ports at cluster-creation time and fails with an opaque
# docker error if one is taken. Check first and say something useful.
require_free_ports() {
  local busy=()
  for port in "$@"; do
    if lsof -nP -iTCP:"${port}" -sTCP:LISTEN >/dev/null 2>&1; then
      busy+=("${port}")
    fi
  done
  if (( ${#busy[@]} > 0 )); then
    warn "host port(s) already in use: ${busy[*]}"
    for port in "${busy[@]}"; do
      local holder
      holder="$(docker ps --format '{{.Names}}\t{{.Ports}}' | grep ":${port}->" | cut -f1 | head -1 || true)"
      [[ -n "${holder}" ]] && warn "  ${port} is held by container '${holder}'"
    done
    cat >&2 <<EOF

  Free the port, or pick different ones:

    BOOKING_HOST_PORT=28080 PAYMENT_HOST_PORT=28081 ./scripts/cluster-up.sh

EOF
    exit 1
  fi
}
