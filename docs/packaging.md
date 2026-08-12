# Packaging notes

How a commit becomes a running pod, and the three things that cost time to
discover. All of it is encoded in `scripts/`; this file explains *why*.

## The pipeline

```
Gradle bootJar ──► Docker image ──┐
                                  ├──► local registry ──► kapp-controller ──► pods
ytt templates  ──► imgpkg bundle ─┘         (seam)          (reconciles)
```

`scripts/setup.sh` labels its stages **BUILD**, **PUBLISH**, **RECONCILE**. The
first two belong in CI on a real project; the third belongs to the cluster.
kapp-controller has no source checkout and no Docker daemon, so it can only
reconcile artifacts that already exist in the registry — it never builds.

## Why the local registry serves TLS

kapp-controller fetches bundles with its own HTTPS client and exposes no
HTTP-fallback switch: `fetch.imgpkgBundle` accepts only `image`, `secretRef` and
`tagSelection`. Against a plain-HTTP registry it fails with:

```
Get "https://eventim-registry:5000/v2/": http: server gave HTTP response to HTTPS client
```

The `dangerousSkipTLSVerify` key on the `kapp-controller-config` Secret does not
help — it relaxes certificate *verification*, it does not permit plain HTTP.

So `cluster-up.sh` generates a self-signed certificate (SANs:
`eventim-registry`, `localhost`, `127.0.0.1`), runs the registry with it, and
hands the certificate to kapp-controller as `caCerts`. Three consumers, three
different trust mechanisms:

| Consumer | How it trusts the registry |
| --- | --- |
| Docker (host push) | automatic — treats `127.0.0.0/8` as insecure |
| containerd (node pulls) | `/etc/containerd/certs.d/<host>/hosts.toml`, `skip_verify = true` |
| kapp-controller (bundle fetch) | `caCerts` in the `kapp-controller-config` Secret |
| imgpkg (host push) | `--registry-ca-cert-path`, via `imgpkg_tls_args` |

imgpkg has no localhost exemption, so it always needs the CA passed explicitly.

## Why ytt must be scoped to `config/`

An `App`/`Package` whose template step is a bare `ytt: {}` templates *everything*
in the bundle, including `.imgpkg/images.yml`. kapp then rejects it:

```
Expected 'metadata.name' on resource 'imageslock/ (imgpkg.carvel.dev/v1alpha1)' to be non-empty
```

The working shape, which every package here uses:

```yaml
template:
- ytt:
    paths: ["config"]
- kbld:
    paths: ["-", ".imgpkg/images.yml"]
```

`kbld` reads the previous step's output (`-`) plus the lock file, and rewrites
image references to digests.

## Why not `kind load docker-image`

It copies an image into the nodes where the kubelet can find it, and most kind
tutorials use it. It is useless here: kapp-controller resolves bundles through a
registry API from inside the cluster, and a sideloaded image is invisible to it.
A registry is required regardless, so images go through it too rather than
maintaining two paths.

## Verifying the platform

`./scripts/setup.sh` exercises the whole loop — push, fetch, ytt, kbld, kapp —
and ends with `smoke-test.sh` asserting real behaviour against the result. There
was a separate probe script that proved the Carvel loop before any packages
existed; it was scaffolding, and setup.sh now covers the same ground.
