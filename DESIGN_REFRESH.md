# BondCam UI/UX refresh

Visual-only redesign. No features, screens, navigation routes, settings, ViewModels or business logic were changed.

- Design system (core/designsystem): new "Obsidian Signal" palette (deep ink + electric cyan + amber), full
  surface-container tones, heavier/tighter title typography, generous rounded shapes, `BondStatusColors`
  (live / healthy / warning / idle). Material You and AMOLED modes still work as before.
- Shared components: uppercase section labels, roomier rows, tonal secondary buttons, icon notice cards,
  illustrated empty states, chips with check marks, chevron badges, rounded dialogs, bold title bar.
- Navigation: filled icon + tinted pill for the active tab.
- Dashboard: live/standby hero panel with pulsing dot and big start/stop button, setup progress card,
  camera cards with status dots, health tiles for battery, safety, storage and upload queue.
- No-flash launch background matching the theme.
- Liquid glass: `GlassPanel` (ui/components/Glass.kt) gives the dashboard hero, cards and camera tiles a frosted
  translucent fill, drifting colour blobs, a sweeping light sheen and a glass edge.
- App is English only: the Bangla translation (res/values-bn) was removed.
