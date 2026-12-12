# ResQ — Professional UI/UX Redesign Plan (UI Only)

## Git Baseline
- Branch: `main`
- Base Commit: `57cec9b` (`Add Cloudflare Tunnel support, runtime server URL config, and live /health status`)
- Working Tree before UI changes: Clean (nothing modified/untracked)

## Layer Classification

### Protected Functional Files (DO NOT MODIFY)
- `backend/**`, `dashboard/**`, `start_server.bat`, `stop_server.bat`
- `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/cpp/**`, `app/src/main/assets/**`
- `app/src/main/java/com/resq/emergency/MainActivity.kt`
- `app/src/main/java/com/resq/emergency/ResQApplication.kt`
- `app/src/main/java/com/resq/emergency/core/config/EmergencyConfig.kt`
- `app/src/main/java/com/resq/emergency/data/**`
- `app/src/main/java/com/resq/emergency/domain/**`
- ViewModels: `AuthViewModel.kt`, `HomeViewModel.kt`, `MapViewModel.kt`, `RouteViewModel.kt`, `HazardViewModel.kt`, `SosViewModel.kt`, `AssistantViewModel.kt`, `ConnectedContactsViewModel.kt`
- Non-UI map utilities: `OfflinePack.kt`, `Eligibility.kt`

### Presentation-Layer Files (Target Redesign Scope)
- `core/theme/Theme.kt`
- `core/ui/Components.kt`, `core/ui/EmergencyContacts.kt`, `core/ui/ServerConfigCard.kt` (plus new UI helpers `UserFriendlyStatus.kt`, `Branding.kt`)
- `navigation/ResQRoot.kt`, `navigation/ResQApp.kt`
- `presentation/auth/AuthScreens.kt`
- `presentation/home/HomeScreen.kt`
- `presentation/map/MapScreen.kt`, `presentation/map/MapLayers.kt` (visual marker/route colors only), `presentation/map/RouteSummary.kt`
- `presentation/shelters/Shelters.kt` (UI composable `SheltersScreen` only; preserve `SheltersViewModel` untouched)
- `presentation/hazards/HazardReportScreen.kt`
- `presentation/sos/SosScreen.kt`
- `presentation/assistant/AssistantScreen.kt`
- `presentation/profile/ProfileScreen.kt`

## Execution Phases
1. **Phase 1 — Design System & Reusable Components**: Exact Light/Dark color palette (`#101114` / `#F6F7F9`), semantic colors (Red/Green/Amber/Blue/Gray), consistent typography & crisp borders, reduced-motion helper, user-friendly status formatter (hiding URLs/IPs/codes/model names), unified ResQ header/cards/badges/empty states.
2. **Phase 2 — Navigation, Auth & Home Dashboard**: Bottom bar with emphasized SOS action, subtle fade/slide screen transitions, clean Auth/Session recovery screens (Developer Settings hidden behind debug flag), and calm emergency-grade Home dashboard (Header + Online/Offline badge + Emergency Status Panel + Prominent SOS button + 2x3 Quick Actions grid + Emergency Contacts + Shelter access).
3. **Phase 3 — Interactive Map, Shelters & Hazard Report**: Edge-to-edge map canvas, floating map/location/zoom controls, compact filter/legend bar, semantic green open / gray closed shelter markers & red/amber hazard markers, clean bottom overlay sheets for selected shelters & routes, redesigned `Shelters.kt` UI & `HazardReportScreen.kt`.
4. **Phase 4 — SOS Interface**: Focused emergency dashboard, large tactile SOS trigger, accidental-activation confirmation screen with zero artificial delays, clear step-by-step SMS/server delivery cards.
5. **Phase 5 — Offline AI Assistant & Profile**: Text-only chat UI hiding internal model specs, user-friendly status pill, quick emergency topic chips, sectioned Profile screen with gated collapsible Developer Settings.
6. **Phase 6 — Animations, Accessibility & Regression Audit**: 120–250ms transitions respecting reduced motion, minimum 48dp touch targets, TalkBack semantics, full APK build + regression verification + `git diff` audit.

