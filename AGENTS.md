# AGENTS.md

## Where to work

- The active app is `android/` — a standalone Gradle project. `src/` is the legacy
  desktop Java/Swing + TCP server app, kept as a reference; do not change it unless
  the task is explicitly about the desktop version.
- `CONVERSION_NOTES.md` is the canonical design/status log ("read this first" after
  context loss). Trust the code and Gradle over stale test counts in it or the READMEs.
- Do not follow the root README's `javac` build recipe as-is: it now also picks up
  Android sources and references manifest paths that no longer exist.

## Commands (run from `android/`)

```sh
./gradlew :app:testDebugUnitTest    # all 70 JVM unit tests; no emulator/network
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:testDebugUnitTest --tests 'ca.claytonrogers.golf12.net.MoveReplayerTest'
```

- Requires JDK 17 and Android SDK 34. `local.properties` (`sdk.dir=...`) is gitignored
  and machine-specific.
- No lint, typecheck, or CI configuration exists in this repo; don't invent extra gates.
- APK: `app/build/outputs/apk/debug/app-debug.apk`. `app/build/` and similar build
  directories are generated and untracked.
- There is no local Firebase emulator; manual playtests use the hardcoded live
  Realtime Database. Emulator setup and install/run commands are in `android/README.md`.

## Architecture

- `logic/` — pure JVM game rules (12 cards, 10 rounds, `Constants.VERSION = 12`) and
  `CpuPlayer` (the single-player heuristics).
- `net/` — Firebase Realtime Database lockstep layer: room codes, move log, replay.
  Also hosts `LocalGame` (offline CPU match) behind the shared `GameSession` interface.
- `ui/` — Java `UiState` (single observable state; call `bump()` after mutating) and
  `AppController` (owns `GameRoom`, exposes all user actions).
- `ComposeGlue.kt` — the only Kotlin file. It holds every `@Composable` and only renders
  `UiState`; screen state and actions belong in the Java `ui/` classes. The Java→Compose
  bridge is the `@JvmStatic` `ComposeGlue.App(controller, composer, changed)` call in
  `MainActivity`.
- Firebase is initialized explicitly in `net/Firebase.java` with a hardcoded database
  URL. The `google-services` plugin/json are intentionally absent; do not add them.
- Firebase listener callbacks and UI actions all run on the main thread; the code uses
  no synchronization by design.

## Lockstep invariants (easy to break)

- Create one `Random(seed)` per room/game and keep it across rounds. Re-seeding per
  round makes the two clients deal different games.
- Capture `turn` **before** mutating `GolfGame` when pushing a move: a hand-card pick
  advances the turn, and a move tagged with the next turn is rejected on replay.
- Every move carries `round`, and the room's `round` is persisted. Never clear `moves`
  on a round transition; old moves are filtered by round on replay.
- Scores are computed locally and never sent over the wire.
- `MoveReplayer` and `RoomSetup` are deliberately free of Android/Firebase imports so
  protocol invariants stay JVM-testable. Keep that separation.
- Bump `Constants.VERSION` when changing the wire/move format; joiners refuse a room
  whose host version differs.

## Version constraints

- Pinned: AGP 8.5.2, Gradle 8.7, Kotlin 1.9.22, Compose compiler 1.5.10, Compose BOM
  2024.02.02, Firebase BOM 33.3.0, compileSdk 34 / minSdk 24, Java 17.
- Do not add the standalone `org.jetbrains.kotlin.plugin.compose` plugin; it only exists
  for Kotlin 2.0+. With Kotlin 1.9.x, AGP applies the Compose compiler automatically.
