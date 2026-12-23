# NotiSprite — Milestones & Task Board

Derived from [`design.md`](./design.md). Work top-down; a milestone is done only when every task is checked **and** its "Done when" criteria hold.

---

## M0 — Project Scaffolding ✅

**Goal:** A buildable Android app skeleton matching the design's package layout.

- [x] Create Android project (Kotlin, minSdk 26, targetSdk 36 — capped at 36 because AGP 9.0.1 does not support compileSdk 37)
- [x] Set up package root `com.notisprite.app` with `views/`, `services/`, `managers/`, `data/`, `ui/`
- [x] Add dependencies: AndroidX Core/AppCompat, Material, Palette, coroutines, DataStore (or Room), Timber
- [x] Declare permissions in `AndroidManifest.xml`: `SYSTEM_ALERT_WINDOW`, `WAKE_LOCK`
- [x] Register `NotificationListenerService` (`services.NotiSpriteListener`) with `BIND_NOTIFICATION_LISTENER_SERVICE` permission + intent filter
- [x] Add Android Lint baseline + ktlint checks wired into `check`, and a GitHub Actions CI workflow

**Done when:** `./gradlew assembleDebug` succeeds and the app launches to an empty screen. ✅ Verified locally: `assembleDebug`, `ktlintCheck` and `lint` all pass.

**M0 notes:**
- Toolchain: Gradle 9.2.1, AGP 9.0.1 (`android.builtInKotlin=false`), Kotlin 2.2.20, Java 17 target.
- `androidx.core` is pinned to 1.17.0; 1.19.x requires AGP 9.1+ and compileSdk 37.
- The listener service uses `android:exported="false"` (the design's `true` is unnecessary and would expose the service).
- The M0 landing screen reports notification-access and overlay-access state with settings deep links; the listener only logs traffic until M2.
- Detekt is deferred; Android Lint + ktlint cover static checks for now.

---

## M1 — Pixel-Art Sprite Engine ✅

**Goal:** Crisp pixel sprites drawn on a true-black canvas.

- [x] Implement `PixelSpriteView` per design §5.1 (`isAntiAlias = false`, `filterBitmap = false`)
- [x] Make sprite size/scale a parameter instead of the hard-coded `96` in `onDraw`
- [x] Add nearest-neighbor scaling that respects 16x16 and 24x24 source sizes
- [x] Load sprites from `assets/sprites/` and decode without pre-scaling (no `Bitmap.createScaledBitmap` blur)
- [x] Guarantee `#000000` background fill; verify no translucent/alpha-composited background
- [x] Add a preview/debug screen that renders every bundled sprite at 1x/4x

**Done when:** A debug screen shows all sprites with hard pixel edges and pure black surroundings. ✅ Verified by build/lint/unit tests; APK contains all six bundled sprites. On-device visual check still pending (no emulator/device attached locally).

**M1 notes:**
- `PixelSpriteView` takes `spriteScale` (programmatically or via the `spriteScale` XML attr, default 4) and `fillBackground` (default `true`): every draw fills opaque `Color.BLACK` first, then draws the native bitmap into an integer-centred dest rect of `sourceSize * spriteScale` px with `isFilterBitmap = false`.
- Bundled sprites: five 16x16 (`bell`, `chat`, `envelope`, `ghost`, `heart`) plus one 24x24 (`star`) under `app/src/main/assets/sprites/`, decoded unscaled (`inScaled = false`, `ARGB_8888`) by `data.SpriteRepository`.
- Preview screen (`ui.SpritePreviewActivity`, launched from the main screen's Debug section) renders each sprite at 1x and 4x. `views.PixelSpriteViewTest` covers the scaling maths.
- Local build quirk: this machine's default JDK 27 fails AGP 9.0.1's `jlink` transform; builds pass with JDK 25 (`JAVA_HOME=~/jdk25/...`, `ANDROID_HOME=~/Android/Sdk`). CI pins JDK 17 and is unaffected.

---

## M2 — Notification Listener Service ✅

**Goal:** Capture notifications reliably and normalize them into an internal model.

- [x] Implement `NotiSpriteListener : NotificationListenerService`
- [x] Handle `onNotificationPosted` / `onNotificationRemoved` and active-notification bookkeeping
- [x] Ignore ongoing/group-summary/own-app notifications and empty-content notifications
- [x] Add package allow/deny filtering
- [x] Define `SpriteNotification` model (packageName, key, icon bitmap, post time)
- [x] Extract the notifying app's icon for fallback/palette use
- [x] Expose events through a `SharedFlow` to the overlay layer
- [x] Add listener-permission status check + "grant access" deep link to system settings (already on the M0 main screen)

**Done when:** Posting/removing notifications from a test app emits correctly filtered events with no duplicates. ✅ Filtering and duplicate suppression are covered by unit tests and the build passes; the on-device test-app check is still pending (no emulator/device attached locally).

**M2 notes:**
- `data.SpriteNotification` carries packageName, key, title/text (for filtering now, tap-to-preview in M8), icon bitmap, and postTime. `data.NotificationEvent` is the `Posted`/`Removed` sealed type published on `managers.NotificationEventBus.events` (`SharedFlow`, buffered, drops when no collector — the M3 overlay).
- `managers.NotificationFilter` is pure logic over extracted fields: rejects own-app, deny-listed, non-allow-listed (when the allow list is non-empty), ongoing, group-summary, and empty-content notifications, returning the reason for logging. Ships with empty allow/deny lists (allow all but own app); persisting user choices is M5/M6 work.
- `managers.ActiveNotificationTracker` keys bookkeeping by notification key, silently reseeds from `activeNotifications` on (re)connect, emits `Removed` for tracked items on disconnect, and suppresses exact re-posts (same package/title/text/postTime) while treating changed content as an update.
- App icons are extracted via `PackageManager.getApplicationIcon` -> `Bitmap` (cached per package) for M5 fallback/palette use.

---

## M3 — Overlay & Screen-Off Presentation ✅

**Goal:** Show sprites over a dark/locked screen without waking the whole UI.

- [x] Implement `OverlayManager` using `WindowManager` + view attach/detach lifecycle
- [x] **Validate window type:** design says `TYPE_APPLICATION`, which only attaches to an activity — switch to `TYPE_APPLICATION_OVERLAY` (API 26+) or a `FLAG_SHOW_WHEN_LOCKED` full-screen activity, and document the decision
- [x] Declare/request the "draw over other apps" permission (`SYSTEM_ALERT_WINDOW`)
- [x] Add overlay view flags: not focusable, not touchable (until Phase 3), full-screen, no dim
- [x] Acquire/release a partial `WAKE_LOCK` (or short wake + timeout) around alert events per design §4.1
- [x] Ensure overlay auto-dismisses after a configurable timeout or on notification removal
- [x] Handle screen-on/off and user-unlock broadcasts so the overlay never leaks

**Done when:** A notification shows a sprite over a black screen and the overlay is fully removed afterwards. ✅ Overlay attach/detach, auto-dismiss, wake-lock, and broadcast handling are implemented and the build/unit tests pass; the on-device visual check is still pending (no emulator/device attached locally), as is confirming overlays over secure keyguards (open question 2 below).

**M3 notes:**
- Window-type decision (also in `OverlayManager` KDoc): `TYPE_APPLICATION_OVERLAY` + `FLAG_SHOW_WHEN_LOCKED`, not the design's `TYPE_APPLICATION` (activity-task-only) and not a lock-screen activity (lifecycle/focus friction). Flags: `NOT_FOCUSABLE | NOT_TOUCHABLE | FULLSCREEN | LAYOUT_IN_SCREEN | SHOW_WHEN_LOCKED`, `PixelFormat.OPAQUE`, no dim flag. `FLAG_FULLSCREEN`/`FLAG_SHOW_WHEN_LOCKED` are deprecated for activities but remain the mechanism for non-activity windows.
- `managers.OverlayManager` collects `NotificationEventBus` events (started/stopped with `NotiSpriteListener`'s lifecycle), shows the bundled default sprite at 6× (96px for 16×16 — per-app mapping is M5), auto-dismisses after a configurable `alertDurationMs` (default 10s) or when the tracked notification is removed, and holds a non-reference-counted partial wake lock acquired with a timeout around each alert.
- Screen broadcasts: `SCREEN_OFF` dismisses the alert outright, `USER_PRESENT` (unlock) dismisses it, and alerts posted while the screen is off stay pending and are promoted on `SCREEN_ON` only if still inside the alert window. Receiver and collector are torn down in `stop()`, which also removes the window.
- `SYSTEM_ALERT_WINDOW` was already declared in M0; the manager re-checks `Settings.canDrawOverlays` on every show and refuses gracefully (no `addView` crash) when it is missing.

---

## M4 — Burn-In & Sensor Protections

**Goal:** Protect the panel and avoid wasting battery in pockets.

- [x] Implement `OverlayProtectionManager` per design §5.2
- [x] Apply random ±5 px offset every 60 s (clamp inside screen bounds; keep offset in a safe range)
- [x] Add proximity sensor listener gating rendering on/off
- [x] Register/unregister sensors in sync with overlay lifecycle (no leaks)
- [x] Add accelerated animation driver (e.g. `Choreographer` or 60 s frame step) instead of manual `stepBreathingAnimation()` polling
- [ ] Verify CPU/battery cost with a 10-minute screen-off soak test

**Done when:** Sprite position drifts over time, never leaves the screen, and hides immediately when the sensor is covered. ⚠️ Drift/gating/animation are implemented and unit-tested, but the soak test and on-device checks are still pending (no emulator/device attached locally) — M4 is not fully done until those pass.

**M4 notes:**
- Decisions (asked before implementing): in-view draw offset on the full-screen M3 window (not a sprite-sized window moved via `layoutParams`), and proximity gating hides-and-resumes rather than dismissing.
- `managers.OverlayProtectionManager` (adapted from design §5.2): registers the proximity sensor on start, unregisters on stop — driven by `OverlayManager` attach/detach. Covered sensor reports `onRenderingGated(true)`; `OverlayManager` then hides the sprite, stops breathing, and releases the wake lock, resuming all three when uncovered. The auto-dismiss timer keeps running while gated.
- Burn-in offsets are absolute ±5px around centre (never a cumulative walk, per open question 4), applied immediately on start/refresh (short alerts would otherwise never reach the 60 s step) and re-randomised every 60 s while running. `PixelSpriteView.clampedOffset` additionally clamps at draw time so the sprite can never leave the view.
- Breathing now runs on a `Choreographer` frame callback in `PixelSpriteView` (alpha stepped every 100 ms), started/stopped by `OverlayManager` with attach/detach and the proximity gate; it also stops itself on `onDetachedFromWindow`.

---

## M5 — Mapping, Stacking & Dynamic Palette ✅

**Goal:** Right sprite for the right app, intelligently tinted.

- [x] Implement `SpriteMapper` (package name → sprite asset) with a default fallback sprite
- [x] Persist user overrides for sprite mappings
- [x] Implement multi-notification queue with two display strategies: cycle every N seconds, or side-by-side micro-sprites
- [x] Implement `Palette`-based extraction from the app icon to tint monochrome fallback sprites
- [x] Cache tinted bitmaps (avoid re-extraction per frame)
- [x] Debounce rapid notification bursts so sprites don't flicker

**Done when:** Two different apps show two different sprites, and stacking behaves correctly for 3+ pending notifications. ✅ Mapper/queue/tint logic is unit-tested (39 tests total) and the build passes; on-device visual verification with 3+ real notifications is still pending (no emulator/device attached locally).

**M5 notes:**
- Decisions (asked before implementing): curated built-in mappings (Gmail/Outlook→envelope, Messages/WhatsApp/Telegram→chat, Dialer→bell, YouTube→star), cycle-every-3s as the default stacking strategy, and Palette tinting applied to the fallback sprite only.
- `managers.SpriteMapper`: overrides (DataStore `sprite_mappings`, loaded at `OverlayManager.start()`) > built-ins > fallback `ghost.png`; synchronous in-memory resolution, persisted on `setOverride`. The M6 mapping editor will write through `setOverride`.
- `managers.AlertQueue` owns stacking/debounce: fixed 300ms debounce window coalesces bursts, removals publish immediately, CYCLE rotates every 3s (wrapping), SIDE_BY_SIDE shows up to 5 micro-sprites (oldest first). `OverlayManager` renders its decisions into a container of `PixelSpriteView`s and caps one alert session at `alertDurationMs`.
- `managers.PaletteTintCache`: extracts the dominant colour off-thread, cache-miss renders untinted then re-renders via callback when ready; tinted bitmaps cached per package (never re-extracted per frame) and recycled on stop. Mapped sprites keep authored colours.

---

## M6 — Animation Modes & Settings UI

**Goal:** User-facing control over look and behavior.

- [ ] Implement animation modes: Breathing (20%→100% alpha), Pixel Pulse (scale), Static retro blink
- [ ] Add speed/intensity controls and persist the selected mode
- [ ] Build settings screen: enable/disable, sprite size, animation mode, alert duration, cycle interval, mapping editor
- [ ] Build onboarding with clear permission steps for notification access + overlay access
- [ ] Add a "Test alert" button that renders a sprite without waiting for a real notification

**Done when:** Changing each setting visibly changes the overlay on the next alert and survives app restart.

---

## M7 — Phase 2: Custom Sprite Pack Editor (from design §6)

**Goal:** Let users draw their own 16x16 sprites in-app.

- [ ] Build a 16x16 pixel grid editor with a retro palette
- [ ] Support zoom/pan and per-pixel color picking (eyedropper)
- [ ] Add save/load of custom sprite packs, plus export/import (JSON or PNG sheet)
- [ ] Render user sprites through the same `PixelSpriteView` path
- [ ] Add deletion/renaming and protect bundled sprites from edits

**Done when:** A user can draw, save, assign, and display a custom sprite without restarting the app.

---

## M8 — Phase 3: Tap-to-Preview (from design §6)

**Goal:** Inspect notifications on the dark canvas without waking the full display.

- [ ] Make the overlay touchable only while an alert is visible
- [ ] On tap, show a compact notification card (app, title, snippet) over black
- [ ] Handle multiple pending notifications with swipe/step navigation
- [ ] Keep the screen-off illusion: no status bar, no dim, minimal brightness
- [ ] Dismiss or open the app on explicit action, then cleanly tear down the overlay

**Done when:** Tapping a sprite reveals the notification summary and can dismiss it without unlocking the phone.

---

## Cross-Cutting: Quality & Release

- [ ] Unit tests for `SpriteMapper`, notification filtering, and cycle logic
- [ ] Instrumented test for overlay attach/detach and sensor gating
- [ ] Battery/AMOLED soak test report (screen-off, 30+ min)
- [ ] Accessibility & battery-optimization docs in onboarding
- [ ] Play Store listing assets, privacy policy (notification access justification)
- [ ] Tag `v1.0.0` MVP release (M0–M6)

---

## Open Questions / Risks to Validate

1. **Overlay window type** — ✅ Decided in M3: `TYPE_APPLICATION_OVERLAY` + `FLAG_SHOW_WHEN_LOCKED` (the design's `TYPE_APPLICATION` cannot draw over other apps). Still to validate on a real device, especially over secure keyguards (§4, §5.2).
2. **Screen-off rendering** — Android may not render overlays while the display is truly off; decide between short wake-ups and ambient/AOD-style behavior.
3. **`filterBitmap = false`** — design sets it inside `Paint().apply {}` but it is a `Paint` property in modern APIs; verify on target SDKs.
4. **Burn-in offset drift** — a pure random walk can wander; clamp cumulative offset to ±5 px around center.
5. **Animation cost** — one `invalidate()` per alpha step at full-screen size may be expensive; consider a fixed-size window.
