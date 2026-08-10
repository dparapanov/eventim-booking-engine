# packages/

Authored by whoever *builds* the software. Nothing here names an environment.

Each component directory becomes one imgpkg bundle, pushed to the registry
during the PUBLISH stage of `scripts/setup.sh`:

```
<component>/
  config/            ytt templates + values schema (Deployment, Service, ...)
  .imgpkg/images.yml image references, rewritten to digests by kbld
  package.yml        Package CR — one version, with an OpenAPI valuesSchema
  metadata.yml       PackageMetadata CR — name, description, maintainers
```

`repo/` is the PackageRepository bundle: it collects every `package.yml` and
`metadata.yml` above so that applying a single resource makes all of them
discoverable in-cluster (`kubectl get packages`).

Carvel's own convention names these directories after the fully-qualified
package name and the CR file after its version (`booking.eventim.io/0.1.0.yml`).
kapp-controller reads every YAML in the bundle regardless of filename, so that
naming is convention rather than a requirement, and plain component names are
easier to follow here.

Landing in Phase 6. Directories are placeholders until then.
