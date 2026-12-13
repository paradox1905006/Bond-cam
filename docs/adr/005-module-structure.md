# ADR 005 - Module structure

Status: accepted, 2026-11-24

## Decision
Phase 1 modules: :app, :core:common, :core:model, :core:database, :core:datastore,
:core:security, :core:designsystem, :core:testing.

Features (cameras, recording, gallery, player and so on) live as packages inside :app
until a boundary is stable. Telegram, recorder and playback become modules in Phases 3
to 6 when their interfaces are real.

## Reasons
- The spec lists about 28 modules and also says not to create modules for appearance.
- Each module adds Gradle configuration surface, and AGP 9 is new. Fewer modules means a
  better chance the Phase 1 build is green on the first try.
- Package boundaries (data / domain / ui) are still enforced so splitting later is cheap.
