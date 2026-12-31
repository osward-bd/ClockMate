# ClockMate v3.0.0 — Modern 3D Architectural & Frosted-Glass Clock Edition

A native Android (**Kotlin / Jetpack Compose**) bedside and office tabletop digital alarm clock for Android 5.0–15 (`minSdk 21`–`targetSdk 35`) combining a real-time **3D architectural dollhouse & frosted-glass clock** with the classic **2D monochrome LCD pixel** edition.

## What's New in v3.0.0

- **`3D MODERN ↔ 2D PIXEL` Style Slider**: Seamlessly switch between the new **3D Modern Architectural** renderer (default) and the classic **2D Pixel LCD** clock at any time from the top bar or Settings.
- **Maarten Baas Depth-Blurred Frosted-Glass Clock Mechanic**: A recessed architectural translucent glass clock wall where the Clock Mechanic walks behind the frosted glass—softly depth-blurred when deep inside the catwalk and sharpening into crisp focus as they step up to press glowing LED bars flush against the pane at `:53 → :00` (with 2-person helper crew on multi-digit rollovers).
- **Quartz Brown Metallic Honda ADV 160**: Custom 3D metallic-shaded scooter for the daily commute with warm clearcoat highlights, tall adjustable windscreen, twin LED DRLs, stepped seat, dual rear shocks, upswept exhaust, and smooth road parallax.
- **Connected Multi-Room 3D Apartment & 4 Natural Sleep Poses**: Seamless architectural apartment linking entryway, living room, kitchen, and bedroom with dynamic lighting, plus 4 natural rotating sleep poses (`Back Sleep`, `Side Curl`, `Starfish`, `Stomach Sleep`) with gentle breathing motion.
- **Focus Bezel Timer**: Integrated tabletop Pomodoro/focus countdown rendered directly along the clock bezel with subtle progress glow.
- **Procedural Ambient Soundscape**: Built-in zero-asset synthesized ambient audio (rain, lo-fi room hum, night crickets, mechanical ticks) mixed live on-device.
- **Android Screen Saver (`DreamService`)**: Runs natively as a docked/charging Android Daydream screen saver directly from Android Display Settings.

## Classic & Shared Features

- **Classic Wall-Mounted Tabletop LCD Clock (`HH:MM` Only)**
  - Bold beveled 7-segment digits with subtle unlit LCD ghost segments, blinking colon, `AM/PM` or `24H` toggle, and stacked `ALARM`, `MONTH | DATE`, and `TEMP` readouts (no seconds or milliseconds).
  - **Zero-Chrome Display at Rest**: Unobstructed screen with no persistent buttons; tap anywhere to reveal a floating auto-hiding top control bar (`SPLIT / UNIFIED`, `DAY / NIGHT`, `LIGHT / SNOOZE`, `SETTINGS`).
  - **Two Switchable Layouts**:
    - **Unified Living LCD**: Wall-mounted clock shifted upward with pixel mounting brackets above a spacious, zero-overlap room floor stage.
    - **Adaptive Split View**: Classic tabletop LCD clock panel paired with a dedicated monochrome pixel diorama window.
  - **Day LCD & Night Glow Themes**: Switchable (or automatic at bedtime) between pale sage-ivory Day LCD and OLED-friendly Night Glow (**Warm Amber** or **Retro Green**), casting a gentle ambient glow downward onto the bedroom below, plus **OLED burn-in pixel-shifting** and unplugged dimming.

- **The Clock Mechanic (`:53 → :00` Disassembly & Assembly)**
  - Starting 7 seconds before every minute rollover, a pixel-art Clock Mechanic walks in with a toolbox and folding step-ladder, climbs up to the wall-mounted clock, unscrews and removes obsolete 7-segment bars with wrench sparks, and snaps the new bars flush into place right on `:00`.
  - **2-Person Helper Crew**: Automatically dispatches a helper mechanic with a parts cart on multi-digit rollovers (e.g., `12:59 → 01:00`).
  - **Alarm Sync**: Bangs a wrench on the alarm section while ringing and leans lazily on the folded ladder when snoozed.

- **Autonomous Daily-Life Buddy & Honda ADV 160 Commute**
  - Strictly driven by your configurable daily schedule (Wake, Work, Lunch & Afternoon Breaks, Go Home, Bedtime, and Weekend Relax Mode):
    - **Work**: Typing at desk, random overhead stretches, full coffee-machine loop, and scheduled break lounging.
    - **30-Minute Honda ADV 160 Ride Home**: Full-face helmet ride on a pixel-art Honda ADV 160 (tall windscreen, twin LED front cowl, stepped two-tier seat, dual rear shocks, upswept exhaust) → **Parking the ADV 160** → **Entering Home** → **Hanging Keys on Hook**.
    - **Evening & Pre-Bed Routine**: Cooking, reading on the couch, watching TV/gaming, watering the plant → **Changing Clothes into Pajamas** → **Brushing Teeth** → **Sleeping (`Z z z`)**.
  - **Live Weather & Sky Window**: Keyless Open-Meteo integration updates `TEMP` (`°C`/`°F`) and renders live rain, thunderstorms, clouds, snow, sunbeams, or moon & stars through the room window.
  - **Interactive Demo Controls**: Settings includes **`PREVIEW MECHANIC`**, **`2-CREW TEST`**, **`TEST ALARM`**, and a **24-Hour Time Scrubber** (`00:00 → 23:59`) with quick phase presets.

## Requirements & Compatibility

- **Android 5.0 Lollipop (`minSdk 21`) through Android 15 (`targetSdk 35`)** via `coreLibraryDesugaring`.
- Responsive landscape layouts for phones, foldables, and tablets (`resizeableActivity="true"`), with `FLAG_KEEP_SCREEN_ON` wake lock and immersive fullscreen.

## Build & Test

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

To build a signed release APK:
```bash
export CLOCKMATE_KEYSTORE=/path/to/release.jks
export CLOCKMATE_KEYSTORE_PASS=...
export CLOCKMATE_KEY_ALIAS=...
export CLOCKMATE_KEY_PASS=...
./gradlew assembleRelease
```
