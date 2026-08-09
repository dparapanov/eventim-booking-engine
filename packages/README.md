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

Landing in Phase 6. Directories are placeholders until then.
