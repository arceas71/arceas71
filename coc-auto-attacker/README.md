# CoC Auto Attacker (MVP)

Android app (Kotlin, no third-party libraries, no INTERNET permission) that runs **one attack per Start press** in Clash of Clans using an Accessibility Service.
Targets Android 15 (API 35), min API 30. No root. Everything is processed on-device.

> **Risk:** Supercell's terms forbid automation. Using this can get your account banned. Use a throw-away account. This app contains no anti-detection or bypass code.

## Install
1. Push this folder to a **new** GitHub repo (e.g. `coc-auto-attacker`) – `arceas71/arceas71` is your profile-README repo, don't put it there.
2. Actions tab -> **Build APK** -> *Run workflow*. The APK is uploaded as an artifact and (if ticked) published under Releases.
3. Install the APK. On Android 15 / Realme UI: App info -> ⋮ -> **Allow restricted settings**, then Settings -> Accessibility -> **CoC Auto Attacker** -> on.
4. In Clash of Clans open a **war base preview** (the screen with the orange *Attack!* button), the **army screen**, or a **scouted base**. Press **START**.

## Stopping
Red **STOP** button over the game (top centre), **Volume Down**, or **EMERGENCY STOP** in the app. Disabling the accessibility service also stops it.

## Safety limits
- Service config is limited to `com.supercell.clashofclans`; every tap/screenshot is additionally refused if another window is active (so Play Store billing sheets etc. are untouchable).
- Taps happen only on screens the recogniser knows (war preview, army panel, scout/battle, result). Unknown screen for 15 s = abort. It never taps Shop, Next (costs gold), or any login/payment screen.

## What works (designed + calibrated on your screenshots)
| Feature | Status |
|---|---|
| Screen state detection (home / war preview / army panel / scout / battle) | Implemented; colour-region heuristics tested on your 8 screenshots (all 5 relevant screens classify correctly) |
| Troop-bar card detection (troops, CC, heroes, spells, CC spells) | Implemented; verified on your scout screenshot (12/12 card centres within 3 px) |
| Army recipe choice from levels + 320 housing | Implemented (picks Dragon+Healer 13/4/1) |
| Entry side / drop line / spell path | Implemented (lowest-density side of the base footprint) |
| Deploy CC, heroes, dragons (2 waves), healers, wizard | Implemented, **untested on a device** |
| Hero abilities (8 s), spell walk-in (11 s+), CC spells on stall/40 s | Implemented, untested |
| Stop detection, Return Home | Implemented, untested |

## NOT implemented / known limits
- **Not compiled in the sandbox that wrote it** (no Android SDK / network). First CI run may need small fixes.
- Town Hall and defence **types** are not identified (no templates/ML). It estimates the base footprint from non-grass density and uses the density centroid as the "core". Air-defence avoidance is therefore only "thinnest side".
- Army **training** is not implemented (your army was already 320/320). Home -> Battle -> matchmaking navigation is not implemented; start from a base.
- No OCR: loot, destruction % and troop counts are not read. "Adaptation" = follow remaining base mass for spells, detect stalls by frame difference, re-read the card bar after every drop batch.
- The first troop card (x30, lvl 15) in your scout screenshot and the red "x3" item on the army screen were not identified; extra cards are ignored.
- Spell types are unknown (icons only), so spells are dropped as generic "walk-in" drops.
- Card positions assume the layout in your screenshots (1600x720, landscape). Other aspect ratios may need threshold tuning in `Analyzer.kt`.
- Result-screen *Return Home* uses an orange-button search; unverified.

## Layout
`app/src/main/kotlin/dev/arceas/cocauto/` – `BotService` (gestures, screenshots, overlay), `BotEngine` (flow), `Analyzer` (vision), `Planner`, `Cards`, `Profile`, `MainActivity`.
