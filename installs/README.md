# installs/

Authored by whoever *operates* the software. This is where environment-specific
choices live — replica counts, resource limits, credentials.

Planned contents:

```
rbac.yml               ServiceAccount + Role/Binding kapp-controller reconciles as
values-secret.yml      Values consumed by the PackageInstalls
postgresql.yml         PackageInstall
booking-service.yml    PackageInstall
payment-service.yml    PackageInstall
```

A `PackageInstall` names a package and a version constraint, and kapp-controller
keeps the cluster matching it — continuously, not just at apply time.

Landing in Phase 6. Directory is a placeholder until then.
