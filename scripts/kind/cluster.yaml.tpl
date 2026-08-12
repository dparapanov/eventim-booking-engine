# Rendered by scripts/cluster-up.sh, so ports and names stay defined only in
# scripts/lib/common.sh. Three nodes because the guarantee has to hold with
# booking replicas on different nodes, not just threads in one JVM.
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

# Points containerd at the local registry. `kind load` is not a substitute:
# kapp-controller needs a real registry API to fetch bundles.
containerdConfigPatches:
  - |-
    [plugins."io.containerd.grpc.v1.cri".registry]
      config_path = "/etc/containerd/certs.d"
