# Spec 012: app launcher icon

> Owner: Santi · Status: approved · Date: 2026-12-02
> Owner request 2026-12-02: "Colócale un ícono que sea acorde". Owner: this small change needs no new hub test round.
> Built on `iter/011-stop-100ms` (branch `iter/012-icon`); resources and manifest only, no Kotlin app code.

## 0. Owner summary
- The app now has its own icon: a white bed with the head raised, on the app's dark background.
- The simulated app ("Cama SIMULADO") has the same bed on a red background, so you can tell the two apart.
- With themed icons on (Android 13+ "Themed icons"), both use one colour; the simulated one adds a small dot.
- App names unchanged. Nothing else changed from 0.1.59.
- Preview: `/mnt/shared/bed/icon-real.png` and `icon-sim.png`.

## 1. Problem and user
- **Who**: the owner, finding the app on the phone's home screen.
- **Job**: spot "Cama" at a glance; never confuse it with the simulated app.
- **Why now**: the app used a generic Android "rotate" icon.

## 2. Scope
- **In**: adaptive launcher icon (vector foreground, solid background, monochrome layer), sim flavor variant, PNG
  renders for the hub.
- **Out**: app names, any Kotlin app code, in-app icons, legacy PNG mipmaps (minSdk 31 always uses adaptive icons).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data).

## 4. Acceptance criteria

### AC-46: Own adaptive icon
- The launcher icon is `@mipmap/ic_launcher`, an adaptive icon with a monochrome layer: a white bed side view,
  head section raised, no text, inside the safe zone.

### AC-47: Real and sim told apart
- Real: background `#141218` (the app's dark background). Sim: background `#C62828` (the PARAR red) and a dot in
  its monochrome layer, so they differ with themed icons too.

## 4a. Test interface
- `app/src/test/.../LauncherIconTest.kt` runs per flavor, renders the icon at 512 px into `proof/icons/icon-<flavor>.png`.

## 5. Invariants and rules
**Rules touched:** none

## 6. User-facing strings
None (no text added or changed).

## 7a. Assumptions
- ✅ A-30: minSdk 31, so no PNG fallback icons are needed (adaptive icons exist since Android 8).

## 8. Owner test
1. Install `bed-debug-icon.apk` and `bed-sim-icon.apk`; look at the home screen / app drawer: dark bed icon "Cama",
   red bed icon "Cama SIMULADO".
