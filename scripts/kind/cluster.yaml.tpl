# Rendered by scripts/cluster-up.sh (envsubst) so the registry name and port stay
# defined in exactly one place: scripts/lib/common.sh.
#
# Three nodes on purpose: the concurrency guarantees have to hold with booking
# service replicas spread across nodes, not just across threads in one JVM.
kind: Cluster
apiVersion: kind.x-k8s.io/v1alpha4
name: ${CLUSTER_NAME}
nodes:
  - role: control-plane
    extraPortMappings:
      - containerPort: 30080   # booking-service NodePort
        hostPort: ${BOOKING_HOST_PORT}
        protocol: TCP
      - containerPort: 30081   # payment-service NodePort
        hostPort: ${PAYMENT_HOST_PORT}
        protocol: TCP
  - role: worker
  - role: worker

# Points containerd at the local registry. Without this, kapp-controller cannot
# fetch imgpkg bundles and the nodes cannot pull our images: `kind load` is not
# a substitute, because the controller needs a real registry API endpoint.
containerdConfigPatches:
  - |-
    [plugins."io.containerd.grpc.v1.cri".registry]
      config_path = "/etc/containerd/certs.d"
