# docs/

Design notes and decision records.

Planned:

- `concurrency.md` — how double-booking and inventory leaks are prevented, and
  why conditional-update CAS was chosen over `SELECT ... FOR UPDATE` or
  optimistic `@Version` retry. Summarised in the root README, which the brief
  asks for explicitly.
- `checkout-saga.md` — the checkout state machine, the compensation paths, and
  what happens when a payment outcome is unknown.
- `packaging.md` — how a commit becomes a running pod: Gradle, kbld, imgpkg,
  PackageRepository, PackageInstall.
