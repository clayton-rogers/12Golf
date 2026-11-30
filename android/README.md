# 12Golf for Android

Android port of the original 12Golf card game (see the repository root for the
desktop version). Two players match by room code and play over Firebase
Realtime Database — no server, no hosting cost.

> The full conversion plan, decisions, protocol mapping, and Firebase data
> model live in [`../CONVERSION_NOTES.md`](../CONVERSION_NOTES.md).

## Status

| Phase | Scope | Status |
|---|---|---|
| 1 | Scaffold (Gradle, manifest, theme, icons, placeholder activity) | done |
| 2 | Ported game logic (`logic/`) + unit tests | done — tests pass |
| 3 | `net/` Firebase layer (rooms, listeners, move replay, ready flags) | done — 61/61 tests pass |
| 4 | Compose screens (room, game, score) + `ui/` state layer | done — compiles, packages |
| 5 | Lifecycle + connection state + polish | code done — two-device playtest pending (manual) |

## Layout

```
android/
├── settings.gradle / build.gradle / gradle.properties
├── gradlew (+ wrapper)
└── app/
    ├── build.gradle
    └── src/
        ├── main/java/ca/claytonrogers/golf12/
        │   ├── MainActivity.java        ← hosts the Compose UI
        │   ├── ComposeGlue.kt           ← the one Kotlin file (root + all screens)
        │   ├── logic/                   ← ported game rules (pure JVM, testable)
        │   │   ├── Card, GameState, Constants
        │   │   ├── Deck, Hand, ScoreCard
        │   │   ├── State                ← deal from a seeded Random
        │   │   └── GolfGame             ← turn state machine
        │   ├── net/                     ← Firebase Realtime Database layer
        │   │   ├── Firebase.java        ← init with explicit DB URL
        │   │   ├── GameRoom.java        ← create/join, listener, moves, ready
        │   │   ├── Move.java            ← a tagged move (from, turn, type, index, round)
        │   │   ├── MoveReplayer.java    ← pure JVM replay core (tested)
        │   │   └── RoomSnapshot.java    ← immutable view for the UI
        │   └── ui/                      ← Compose state + action bridge
        │       ├── UiState.java         ← the single observable state the UI reads
        │       └── AppController.java   ← owns GameRoom, flattens snapshots, actions
        └── test/java/ca/claytonrogers/golf12/
            ├── logic/  ← JUnit 4 tests (36)
            └── net/    ← MoveReplayerTest (6)
```

## Building

Requirements: JDK 17, Android SDK 34 (Android Studio handles both).

- **Android Studio**: open the `android/` folder. Run the unit tests with
  `./gradlew test` from a terminal, or via the test runner in the IDE.
- **Command line** (Linux/macOS):

  ```sh
  ./gradlew :app:testDebugUnitTest   # unit tests
  ./gradlew :app:assembleDebug       # debug APK
  ```

`local.properties` (with `sdk.dir=...`) is gitignored; create it per machine,
or let Android Studio write it when you open the project.

## Playtesting on the PC (emulator)

Because the game is two-player over Firebase, an Android emulator on the
development PC is a complete second client (with its own `clientId`). Use it
together with a phone, or run two emulators for a phone-free test.

The snippets below use POSIX shell syntax; fish users can use the
`golf12-emulator` wrapper or run a block with `bash -c '...'`.

### One-time setup

Requires the Android SDK command-line tools and, on Linux, KVM (`/dev/kvm`).

```sh
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
SDKM="$SDK/cmdline-tools/latest/bin"

yes | "$SDKM/sdkmanager" "emulator" "system-images;android-34;google_apis;x86_64"

echo no | "$SDKM/avdmanager" create avd \
  -n golf12 \
  -k "system-images;android-34;google_apis;x86_64" \
  -d medium_phone
```

### Launch, install, and start

Run from `android/`, after `./gradlew :app:assembleDebug`:

```sh
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$SDK/platform-tools/adb"
DEV=emulator-5554

"$SDK/emulator/emulator" -avd golf12 -gpu auto -memory 3072 -no-snapshot -no-audio &
"$ADB" -s "$DEV" wait-for-device
until [ "$("$ADB" -s "$DEV" shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do
  sleep 2
done

# Keep the virtual screen awake during a match
"$ADB" -s "$DEV" shell svc power stayon true

"$ADB" -s "$DEV" install -r app/build/outputs/apk/debug/app-debug.apk
"$ADB" -s "$DEV" shell am start -n ca.claytonrogers.golf12/.MainActivity
```

Then create a room on the phone and join it from the emulator (or vice versa).

> On the current development machine, the `golf12-emulator` wrapper in
> `~/.local/bin` runs the launch/install/start sequence above.

### Common commands

```sh
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$SDK/platform-tools/adb"
DEV=emulator-5554

# Reinstall after rebuilding
"$ADB" -s "$DEV" install -r app/build/outputs/apk/debug/app-debug.apk

# Stop the emulator
"$ADB" -s "$DEV" emu kill
adb -s emulator-5554 emu kill

# Restart the app
"$ADB" -s "$DEV" shell am force-stop ca.claytonrogers.golf12
"$ADB" -s "$DEV" shell am start -n ca.claytonrogers.golf12/.MainActivity

# Screenshot and filtered log
"$ADB" -s "$DEV" exec-out screencap -p > emulator-screen.png
"$ADB" -s "$DEV" logcat | grep -iE "firebase|golf12|AndroidRuntime"
```

If `adb` or `emulator` is not on `PATH`, use the full paths shown above, or
add `$HOME/Android/Sdk/platform-tools` and `$HOME/Android/Sdk/emulator` to it.

### Two emulators (no phone)

Create a second AVD, then give each emulator its own port:

```sh
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$SDK/platform-tools/adb"

echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd \
  -n golf12b \
  -k "system-images;android-34;google_apis;x86_64" \
  -d medium_phone

"$SDK/emulator/emulator" -avd golf12 -port 5554 &
"$SDK/emulator/emulator" -avd golf12b -port 5556 &
"$ADB" devices   # emulator-5554 and emulator-5556
```

Target one with `adb -s emulator-5554 ...` and the other with
`adb -s emulator-5556 ...`.

## Notes

- **Language**: Java, with a single Kotlin file (`ComposeGlue.kt`). Compose
  composables must be written in Kotlin — the Compose compiler is a Kotlin
  plugin — so that file hosts the root composable **and all the screens**
  (pure rendering). All screen *state and actions* live in Java under `ui/`
  (`UiState` + `AppController`); `ComposeGlue` observes `UiState` and forwards
  user actions to `AppController`. Logic and networking are also Java.
- **Versions** (verified working): AGP 8.5.2, Gradle 8.7, Kotlin 1.9.22,
  Compose BOM 2024.02.02 + Compose Compiler 1.5.10, compileSdk 34, minSdk 24,
  Firebase BOM 33.3.0, JUnit 4.13.2.
- **Firebase**: initialized with explicit `FirebaseOptions` (applicationId,
  projectId, database URL) in `net/Firebase.java` — no google-services plugin,
  keeps the build self-contained. `FirebaseApp.initializeApp(context)` by itself
  returns `null` without the plugin's generated resources, so the options are
  constructed manually. The database URL is already wired in.
- **Determinism**: the shuffle `Random` is created **once per room** from the
  shared seed and kept across rounds, passed explicitly into
  `State` / `GolfGame` / `Deck.getShuffledDeck`. Both clients therefore replay
  identical games (covered by the lockstep tests in `GolfGameTest` and the
  replay tests in `MoveReplayerTest`).
- **Networking** (`net/`): room codes (4 chars), creator = player 0, joiner = 1.
  Each client appends tagged moves (`from` + `turn` + `type` + `cardIndex` + `round`)
  to the room's `moves` node and replays the opponent's moves via `MoveReplayer`.
  The per-move `round` tag is what keeps re-deals race-free (a new-round move pushed
  before the slower client re-deals is still applied). Round transitions use `ready`
  flags — when both are set, both clients re-deal from the same continued `Random`.
  Scores never cross the wire (lockstep).
- **UI** (`ComposeGlue.kt` + `ui/`): three screens — `RoomScreen` (create a room
   to get a code, or join by code), `GameScreen` (12-card hand in a 6x2 grid,
   draw/discard piles, turn prompt, live scores), and `ScoreScreen` (per-round
   table + totals).
   The score button is **"Next Round"** for rounds 1-9 and **"Finish"** after
   round 10 (the 10-round limit, original bug #7). Cards are 52dp with >=48dp
   touch targets. The room screen also links to an in-app **How to Play**
   rules screen (styled like a card game's instruction leaflet).
