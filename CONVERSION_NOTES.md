# 12Golf → Android Conversion Notes

> **If your context was compacted: read this file first.** It contains the full plan,
> decisions, status, and everything needed to continue the conversion.

## Context

- Source project: `/home/cr/12Golf` — "12Golf", a 2-player card game in Java
  (Swing client + Java TCP relay server, seed-based lockstep game logic).
- Goal: convert into an **Android game**.
- A full code review of the original was done first (2026-11-24); key bugs listed below.

## Agreed decisions (user-confirmed 2026-11-24)

| Decision | Choice |
|---|---|
| UI | **Jetpack Compose** (not a Canvas/SurfaceView port of the old GUI toolkit) |
| Language | **Java** — one exception: `ComposeGlue.kt` hosts the root composable (Compose composables cannot be written in Java; see Risk notes) |
| Backend | **Firebase Realtime Database** (free Spark tier) — user wants 2 players, **zero hosting cost** |
| Matchmaking | **Room codes** (creator = player 0, joiner = player 1) replaces the old join-a-queue model |
| Location | All new code under `android/`; original repo untouched |
| Package | `ca.claytonrogers.golf12` (lowercase, Android convention) |

## Environment constraints

- This machine: Java 17 (openjdk 17.0.21.1) + Android SDK at `/home/cr/Android/Sdk`
  (platform-tools, platforms;android-34, build-tools;34.0.0) + Gradle 8.7
  (downloaded to `/tmp/opencode/gradle-8.7`; the project wrapper pins 8.7).
- **Verified 2026-11-25**: `:app:testDebugUnitTest` passes — 61/61 unit tests green.
- The user builds/runs in **Android Studio** on their machine (no emulator on this machine).
- `gradle-wrapper.jar` IS committed with the project (generated 2026-11-25).
- `local.properties` (sdk.dir) is gitignored and machine-specific.

## Target structure

```
android/
├── settings.gradle / build.gradle / gradle.properties / .gitignore
├── gradle/wrapper/gradle-wrapper.properties
├── README.md
└── app/
    ├── build.gradle
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/ (values/themes.xml, mipmap icons from ../res/Golf Icon.png)
        │   └── java/ca/claytonrogers/golf12/
        │       ├── MainActivity.java
        │       ├── logic/    ← ported from Common/ (Card, Hand, Deck, State, GolfGame,
        │       │               ScoreCard, GameState, IntVector, Constants)
        │       ├── net/      ← (Phase 3) GameRoom: Firebase listeners, move replay
        │       └── ui/       ← (Phase 4) room/, game/, score/, theme/
        └── test/java/ca/claytonrogers/golf12/logic/  ← JUnit 4 tests
```

## Protocol mapping (original TCP relay → Firebase RTDB)

| Original (server-relayed) | Firebase RTDB equivalent |
|---|---|
| Version handshake via server | Each client writes its version to its player node; joiner compares on join |
| `PlayerInfo` from server | Join order = player number (creator = 0, joiner = 1) |
| `Seed` relayed to player 1 | Player 0 writes `seed` to the room once player 1 has joined |
| `Username` messages | Name lives in the player node — no separate message |
| Moves relayed by server | Each client appends to `moves` array; both replay unapplied entries |
| `ReadyForNextRound` relayed | `players/<n>/ready` flags; both start new deal when both true, then reset (idempotent) |

Key invariant: 12Golf is strictly turn-based, so only one player writes a move at a time —
RTDB's lack of write-order guarantees is not a problem. Tag each move with its **turn number**
and **sender** so replay can validate (fixes the original "message during my own turn" desync bug).

## Firebase data model (Phase 3 design)

```
games/<CODE>/
  createdAt: <epoch ms>
  round: int              ← current round (1-based); written atomically with the ready clear
  players/{
    "0": { name: str, clientId: str, version: int, ready: bool, joinedAt: <ms> },
    "1": { name: str, clientId: str, version: int, ready: bool, joinedAt: <ms> }
  }
  seed: <long>            ← written by player 0 when player 1 joins
  moves/{ <pushId>: { from: int, turn: int, type: str, cardIndex: int } }
```

- Room code: 4 chars from unambiguous alphabet `ABCDEFGHJKMNPQRSTUVWXYZ23456789`.
- Both clients build `new Random(seed)` **once per game** and keep it across rounds
  (same as original `Constants.random` continuing across `initGame()` calls) —
  this is what makes the re-deal deterministic on both clients.
- Version mismatch: joiner sees `players/0/version` ≠ own → show dialog, do not join.
- Ready race: both see both-ready at the same time, both reset flags to false — idempotent, fine.
- Room cleanup: best-effort client-side prune of old rooms on app launch (RTDB has no TTL).
- Security rules: permissive for now (casual game); note for future.

**Implementation decisions (Phase 3, verified 2026-11-25):**
- **Seed written atomically at room creation** (not "when player 1 joins" as originally
  sketched): `createRoom` writes `{createdAt, seed, players: {"0": …}}` in one `setValue`,
  so the joiner can read the seed immediately with no race. Simpler and race-free.
  The players map is **nested** because RTDB forbids `/` in keys passed to `setValue`
  (writing `"players/0"` as a map key throws). `RoomSetup` builds/tests this map.
- **Player identity is a stable `clientId`** (UUID in SharedPreferences), not the display
  name: two players may share a name, and name-matching let a joiner overwrite the host's
  slot. Rejoin/reclaim matches on `clientId` only (`RoomSetup.resolvePlayerNumber`, tested).
- **Moves are NOT cleared between rounds.** Clearing `moves=null` on both-ready would race
  with a concurrent new-round move push (a new move could be wiped). Old-round moves
  accumulate harmlessly; the replayer skips them via a round filter (below).
- **The room's current `round` is persisted** (written as 1 at creation, then atomically
  with the ready-flag clear). This is the authoritative transition marker. Without it, a
  client that missed the both-ready snapshot (backgrounded/process death) could not tell
  that a new round started when that round had no moves yet — a permanent score-screen
  deadlock. On every snapshot the client catches up to the room round, re-deals locally,
  and replays that round's moves (including its own, since the local deal is fresh).
- **Re-deal race fixed with a per-move round tag.** Each move stores its `round`. At the
  start of a new round, `appliedCount` is set to the index of the first move belonging to
  that round (not the stale total move count). Without this, a move pushed by the faster
  client *before* the slower client re-dealt would be counted in the total and silently
  skipped → desync. The round filter in `MoveReplayer` (`m.round == currentRound`) is what
  guarantees a current-round move is never skipped, regardless of timing.
- **Pure replay core extracted** to `MoveReplayer` (no Android/Firebase deps) so the
  protocol invariants are JVM-unit-testable: opponent moves applied, own moves skipped,
  turn-mismatched (desync) moves NOT applied, other-round moves NOT applied, post-game-over
  moves skipped, full-round lockstep, and the re-deal race. 6 tests in `MoveReplayerTest`.
- Init: explicit `FirebaseOptions` (`applicationId`, `projectId`, `databaseUrl`) passed to
  `FirebaseApp.initializeApp(context, options)`, then
  `FirebaseDatabase.getInstance(app, "<db-url>")`. The google-services plugin is not used;
  note that `FirebaseApp.initializeApp(context)` alone returns `null` without the
  google-services resources (see `net/Firebase.java`).
  Firebase project + DB URL come from the user in Phase 3.

## Phase status

- [x] **Phase 1** — Scaffold (Gradle, manifest, theme, icon, MainActivity placeholder)
- [x] **Phase 2** — Ported `logic/` + JUnit tests for game rules
- [x] **Phase 3** — `net/` Firebase layer (GameRoom, MoveReplayer, Move, RoomSnapshot,
      Firebase init). Verified: **61/61 tests pass** (39 logic + 22 net).
      - `net/Firebase.java` — init with explicit DB URL (no google-services plugin)
      - `net/GameRoom.java` — create/join, room listener, move push, ready flags, re-deal
      - `net/Move.java` + `net/MoveReplayer.java` — pure JVM replay core (6 unit tests)
      - `net/RoomSnapshot.java` — immutable view handed to the UI
      - `GolfGame.getState()` getter added (exposes hands/piles to net + UI)
- [x] **Phase 4** — Compose UI. Verified: compiles + packages (fresh debug APK),
      61/61 tests still green.
      - `ui/UiState.java` — the single observable state object the UI reads
        (room/game/score fields + a `version` counter + change listeners)
      - `ui/AppController.java` — owns the `GameRoom`, implements its `Listener`,
        flattens each `RoomSnapshot` into `UiState`, exposes all user actions
      - `ComposeGlue.kt` (the one Kotlin file) — root composable + `RoomScreen`
        (create/join), `GameScreen` (hand grid, draw/discard piles, turn prompt),
        `ScoreScreen` (per-round table + totals; "Next Round" rounds 1–9,
        "Finish" after round 10), and the `ObserveUiState` Java→Compose bridge
      - `MainActivity.java` — creates the `AppController` and hands it to the
        root composable (`ComposeGlue.App(controller, composer, 0)`)
      - dp-scaled 52dp cards, ≥48dp touch targets, 10-round endgame (bug #7),
        name/code validation (bug #5). Connection-lost handling is Phase 5.
- [x] **Phase 5 (code)** — Lifecycle + connection-state handling + polish.
      Verified: compiles + packages, 61/61 tests still green.
      - `GameRoom.pause()`/`resume()` detach/reattach the room listener;
        `MainActivity.onStart`/`onStop` drive them (re-sync on foreground).
      - `RoomSnapshot` + `UiState` now carry `connectionLost` (from the listener's
        `onCancelled`) and `opponentLeft` (opponent's node removed while we were in
        the room). The UI shows a red "reconnecting…" banner and a dimmed
        "Opponent left" overlay with a "Back to menu" button.
      - Polish: in-game "Leave" button.
- [ ] **Phase 5 (playtest)** — two-device playtest of a full 10-round match
      (manual step — load the APK on two phones).
- [x] **Addition** — in-app **"How to Play"** rules screen, styled like a
      card game's instruction leaflet (Goal / Setting Up / Your Turn /
      Ending a Round / Scoring / Draw-pile exhaustion). Reachable from the
      room screen. `UiState.showHowToPlay` flag +
      `AppController.showHowToPlay()`/`hideHowToPlay()`; rendered by
      `HowToPlayScreen` in `ComposeGlue.kt`. Verified: compiles + packages,
      61/61 tests still green.

- [x] **Addition — Single-player vs CPU** (2026-11-30) — an offline match with no
      Firebase or network involvement.
      - `logic/CpuPlayer.java` — pure-JVM heuristic AI (unit-testable, no Android
        imports). It only uses information a human could see: face-up cards, the
        discard top, the card being considered, and a memory of seen cards. It
        takes pairs, replaces high cards, rejects bad draws to flip face-down
        cards, avoids feeding the opponent a match, counts burned ranks, and
        uses the score differential to rush or delay the end of a round. Fun
        names: Frank, Carl, Lisa, Anne, etc.
      - `net/GameSession.java` — shared action interface implemented by both
        `GameRoom` and `LocalGame`.
      - `net/LocalGame.java` — owns the same `State`/`GolfGame`/`ScoreCard` as a
        room and emits `RoomSnapshot`, so the UI has one code path. Player 0 is
        the human, player 1 the CPU. Every individual CPU action is delayed
        600 ms on the main-thread `Handler`; pause/resume cancels and reschedules.
        The CPU is automatically ready between rounds.
      - `RoomSnapshot` gained `cpuOpponent`; `UiState` gained `vsCpu`.
        `AppController.playVsCpu()` starts a match, and the room screen has a
        "Play vs CPU" button. The game header reads "Single Player".
      - `CpuPlayerTest` (9 tests): pair-taking, king placement, low keeps, high-draw
        rejection, flip-under-high-card choice, card counting, delaying the end when
        behind, ignoring a face-down discard top, and a full simulated 10-round match
        with legality assertions.
      - Verified: **74/74** JVM tests pass and `:app:assembleDebug` produces the APK.

- [x] **Post-review fix — discard visibility model** (2026-11-30) — the discard pile
      is now consistently modeled as face-up:
      - `State` deals the initial discard card face up.
      - `GolfGame` reveals the drawn card while it is being considered, reveals every
        card entering the discard (including a replaced face-down hand card and a
        rejected draw), and turns cards face down again when a reshuffle moves them
        into the draw pile. The discard top stays face up.
      - `CpuPlayer` now checks `isFaceUp` before reading, counting, or taking a
        discard top, so it can never use a card whose value is not visible.
      - Regression tests: initial discard is face up, all discard-entry paths leave a
        face-up top, reshuffled draw-pile cards are face down, and a face-down discard
        top is ignored by the CPU.

- [x] **Post-review fixes** (2026-11-25) — addressed the code-review findings:
      explicit `FirebaseOptions` (startup crash); nested `players` map (room-creation
      crash); discard-pile pickup enabled; action gating moved to `GameState` helpers
      (no more no-op moves); `Move.isValid()` validation for untrusted DB moves;
      stable `clientId` identity (a joiner can no longer hijack the host slot); late
      create/join callbacks ignored after `leave()`; my-turn prompt and card face
      fixes; `Hand.clearHand` now returns a copy; **persisted room `round`** so a
      client that misses a round transition while backgrounded/rejoining catches up
      (fixes the mode-1 score-screen and mode-2 turn deadlocks). New tests:
      `GameStateTest`, `MoveTest`, `RoomSetupTest`, plus `HandTest`/`MoveReplayerTest`
      additions (including a missed-transition catch-up replay test).

## Original-review bugs → disposition in the port

| # | Bug (original) | Disposition |
|---|---|---|
| 1 | `Connection.waitForNextMessage()` never times out (server hang) | Obsoleted — Phase 3 uses listeners, no polling |
| 2 | `Message.parse` AIOOBE on bad byte kills reader thread | New codec validates all bytes (Phase 3) |
| 3 | `GolfGame.chooseDrawPile` logs but applies invalid state | **FIXED in ported `GolfGame`** (returns on invalid state) |
| 4 | Message during own turn dropped → permanent desync | **Fixed by design** — moves tagged with turn+sender, validated on replay (Phase 3/4) |
| 5 | Null username (dialog cancelled) → NPE crash | **FIXED in Phase 4** — create/join disabled until name + code are non-blank |
| 6 | README jar build misses icon | n/a (Android) |
| 7 | 10-round limit never enforced | **FIXED in Phase 4** — ScoreScreen button is "Finish" after round 10 (leaves, no round 11) |
| 8 | 4-player support crashes (vertical hands throw) | Out of scope — 2 players only |
| 9 | `Constants.random` global mutable state | **FIXED in port** — `Random` passed into `State`/`GolfGame`/`Deck.getShuffledDeck` |
| 10 | `Deck` copy constructor silently reverses order | Removed in port |
| 11 | `GolfGame.setPlayerTurn` dead public setter | Removed in port |
| 12 | `chooseDiscardPile` copy-paste log string ("draw pile") | Fixed in port |

## Versions chosen (app/build.gradle) — verified working 2026-11-25

- AGP 8.5.2, Kotlin plugin **1.9.22** (the exact match for Compose Compiler 1.5.10)
- Compose BOM **2024.02.02** (Compose 1.6.x), `buildFeatures { compose true }` +
  `composeOptions { kotlinCompilerExtensionVersion = "1.5.10" }`
  (for Kotlin 1.9.x, AGP applies the Compose compiler automatically — the standalone
  `org.jetbrains.kotlin.plugin.compose` plugin only exists for Kotlin 2.0+)
- Gradle wrapper 8.7 (committed)
- compileSdk 34, minSdk 24, targetSdk 34, Java 17
- activity-compose 1.9.2, material3
- Firebase BOM 33.3.0, firebase-database
- JUnit 4.13.2

## Risk notes / fallbacks

- **Compose-from-Java — RESOLVED**: `@Composable` functions cannot be written in Java
  (the Compose compiler is a Kotlin plugin and does not process Java sources).
  The fallback was triggered: ONE tiny Kotlin file (`ComposeGlue.kt`) hosts the root
  composable (and all screens); everything else is Java. From Java:
  `ComponentActivityKt.setContent(this, null, (composer, changed) -> { ComposeGlue.App(controller, composer, 0); ... })`
  — the file facade class of the Kotlin extension. Note the Compose compiler orders
  the generated static signature as `(domainParams…, Composer, int)`, so the
  `AppController` comes **before** `composer`/`changed`.
- Unit tests are pure JVM (no emulator needed) — verified green on this machine
  (61/61) and runnable from Android Studio's test runner.

## Immediate next steps (when user returns)

1. User opens `android/` in Android Studio → build + run unit tests (already
   verified green on this machine 2026-11-25: **61/61**, including 22 net tests).
2. ~~User creates a Firebase project + RTDB → shares DB URL for Phase 3.~~
   **DONE** — DB URL `https://golf-a6e40-default-rtdb.firebaseio.com/` is wired into
   `net/Firebase.java` (explicit URL init, no google-services plugin).
3. ~~Implement Phase 3 `net/GameRoom.java` per the data model above.~~ **DONE.**
4. ~~Implement Phase 4 screens (RoomScreen create/join, GameScreen, ScoreScreen).~~
    **DONE** - `ui/AppController` + `ui/UiState` + `ComposeGlue.kt` (see Phase 4 above).
5. ~~Add lifecycle/pause handling and connection-state (reconnect / "opponent
   left") handling; polish.~~ **DONE** (see Phase 5 (code) above).
6. **Phase 5 (playtest)** - load the fresh debug APK on two devices and
   playtest a full 10-round match (manual step).
