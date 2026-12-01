package ca.claytonrogers.golf12.net;

import android.content.Context;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.Transaction;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import ca.claytonrogers.golf12.logic.Constants;
import ca.claytonrogers.golf12.logic.Deck;
import ca.claytonrogers.golf12.logic.GameState;
import ca.claytonrogers.golf12.logic.GolfGame;
import ca.claytonrogers.golf12.logic.Hand;
import ca.claytonrogers.golf12.logic.ScoreCard;
import ca.claytonrogers.golf12.logic.State;

/**
 * A single game room backed by Firebase Realtime Database.
 * <p>
 * This is the Phase 3 networking layer. It replaces the original TCP relay server:
 * <ul>
 *   <li>Room codes replace the old join-a-queue model (creator = player 0, joiner = 1).</li>
 *   <li>The version handshake is done by each client writing its version to its player
 *       node; the joiner compares on join.</li>
 *   <li>Moves are appended to a {@code moves} node by the player who makes them and
 *       replayed by both clients. Each move is tagged with its turn number and sender,
 *       which fixes the original "message during my own turn" desync bug.</li>
 *   <li>Round transitions use {@code ready} flags: when both players are ready, both
 *       clients re-deal from the same continued {@link Random} (deterministic).</li>
 * </ul>
 * <p>
 * Because 12Golf is lockstep (both clients replay identical games from the shared seed),
 * scores never cross the wire — each client computes identical scores locally.
 * <p>
 * <b>Threading:</b> all Firebase listener callbacks and all UI actions run on the main
 * thread, so no synchronization is needed.
 */
public class GameRoom implements GameSession {

    /**
     * Callbacks delivered to the UI. All are invoked on the main thread.
     */
    public interface Listener {
        /** The room state changed (new move, player joined, round advanced, etc.). */
        void onSnapshot(RoomSnapshot snapshot);

        /** A join attempt failed because no room exists at that code. */
        void onRoomNotFound(String code);

        /** A join attempt failed because the host runs a different protocol version. */
        void onVersionMismatch(int theirVersion);

        /** A join attempt failed because both player slots are already occupied. */
        void onRoomFull(String code);

        /** A room create failed because a room already exists at that code. */
        void onRoomExists(String code);

        /** A room create failed for a reason other than a code collision. */
        void onCreateFailed(String code);
    }

    private final DatabaseReference roomRef;
    private final String code;
    private int myPlayerNumber;  // set at construction, or re-determined on rejoin
    private final String name;
    /** Stable per-install identity used to reclaim a player slot on rejoin. */
    private final String clientId;
    private final Listener listener;

    // Game session (all owned by this room; the Random is created ONCE from the seed
    // and kept across rounds so re-deals are deterministic on both clients).
    private Random random;
    private State state;
    private GolfGame game;
    private ScoreCard scoreCard;
    private int round;
    private int appliedCount;      // number of moves already applied/skipped
    private boolean scoresAdded;   // guard so the finished round's scores are added once
    private DataSnapshot lastSnapshot;

    // Lifecycle / connection state
    private boolean left = false;          // leave() was called; ignore late callbacks
    private boolean attached = false;      // room listener currently attached
    private boolean paused = false;        // was attached, then paused (backgrounded)
    private boolean connectionLost = false; // onCancelled fired, no fresh snapshot since
    private boolean opponentLeft = false;   // opponent was present, then removed their node
    private boolean wasOpponentJoined = false;

    private final ValueEventListener roomListener = new ValueEventListener() {
        @Override
        public void onDataChange(DataSnapshot snapshot) {
            connectionLost = false; // a fresh snapshot arrived → back online
            handleSnapshot(snapshot);
        }

        @Override
        public void onCancelled(DatabaseError error) {
            if (left) {
                return;
            }
            // Permission denied / connection issue. Surface it to the UI.
            connectionLost = true;
            System.out.println("GameRoom listener cancelled: " + error);
            notifyListeners(); // so the UI can show the connection banner
        }
    };

    // ------------------------------------------------------------------
    // Factories
    // ------------------------------------------------------------------

    /**
     * Creates a new room. The creator is player 0 and the seed is written atomically
     * with the room so the joiner can read it immediately (no race).
     * <p>
     * The create is a transaction that aborts if a room already exists at this code,
     * so a (rare) code collision can never destroy a live room's session.
     */
    public static GameRoom createRoom(Context context, String code, String name, Listener listener) {
        FirebaseDatabase db = Firebase.init(context);
        DatabaseReference roomRef = db.getReference("games/" + code);
        String clientId = ClientId.get(context);
        long now = System.currentTimeMillis();

        // Nested players map: Realtime Database forbids '/' in keys passed to setValue.
        Map<String, Object> room = RoomSetup.buildRoom(name, clientId, new Random().nextLong(), now);

        GameRoom gameRoom = new GameRoom(roomRef, code, 0, name, clientId, listener);
        roomRef.runTransaction(new Transaction.Handler() {
            @Override
            public Transaction.Result doTransaction(MutableData mutableData) {
                if (mutableData.getValue() != null) {
                    return Transaction.abort(); // a room already exists at this code
                }
                mutableData.setValue(room);
                return Transaction.success(mutableData);
            }

            @Override
            public void onComplete(DatabaseError error, boolean committed, DataSnapshot current) {
                if (gameRoom.left) {
                    return; // the user left while the create was still in flight
                }
                if (error != null) {
                    listener.onCreateFailed(code);
                    return;
                }
                if (!committed) {
                    listener.onRoomExists(code);
                    return;
                }
                gameRoom.attach();
            }
        });
        return gameRoom;
    }

    /** Age after which an empty room is eligible for pruning. */
    private static final long STALE_ROOM_AGE_MS = 30L * 24 * 60 * 60 * 1000;

    /**
     * Deletes stale rooms: rooms created more than {@link #STALE_ROOM_AGE_MS} ago
     * that have no players present. Called on app start.
     * <p>
     * Firebase RTDB has no TTL, so without this the database would grow without
     * bound. Only <b>empty</b> rooms are deleted, so no live session is ever
     * affected (a room with a present player is kept, whatever its age).
     */
    public static void pruneStaleRooms(Context context) {
        FirebaseDatabase db = Firebase.init(context);
        long cutoff = System.currentTimeMillis() - STALE_ROOM_AGE_MS;
        DatabaseReference gamesRef = db.getReference("games");
        gamesRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                Map<String, Object> removals = new HashMap<>();
                for (DataSnapshot room : snapshot.getChildren()) {
                    Long createdAt = room.child("createdAt").getValue(Long.class);
                    boolean hasPlayers = room.child("players/0").exists()
                            || room.child("players/1").exists();
                    if (createdAt != null && createdAt < cutoff && !hasPlayers) {
                        removals.put(room.getKey(), null);
                    }
                }
                if (!removals.isEmpty()) {
                    gamesRef.updateChildren(removals);
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                // Pruning is best-effort; ignore.
            }
        });
    }

    /**
     * Joins an existing room. The room is validated (exists, host present, version
     * matches) before the player node is written.
     * <p>
     * The player number is determined by the existing player nodes: if this client's
     * name is already in a slot, it <b>reclaims that slot</b> (rejoin after process
     * death) and rebuilds its game from the move history; otherwise it takes
     * {@code players/1} (which must be empty — a full room is rejected).
     *
     * <p>The returned {@link GameRoom} exists immediately (for lifecycle management);
     * the join itself completes asynchronously — success is signalled by the first
     * {@link Listener#onSnapshot}, failure by {@link Listener#onRoomNotFound},
     * {@link Listener#onVersionMismatch}, or {@link Listener#onRoomFull}.
     */
    public static GameRoom joinRoom(Context context, String code, String name, Listener listener) {
        FirebaseDatabase db = Firebase.init(context);
        DatabaseReference roomRef = db.getReference("games/" + code);
        GameRoom gameRoom = new GameRoom(roomRef, code, 1, name, ClientId.get(context), listener);
        gameRoom.doJoin();
        return gameRoom;
    }

    /** Generates a 4-character room code from an unambiguous alphabet. */
    public static String generateRoomCode() {
        String alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        Random r = new Random();
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private GameRoom(DatabaseReference roomRef, String code, int myPlayerNumber, String name,
                     String clientId, Listener listener) {
        this.roomRef = roomRef;
        this.code = code;
        this.myPlayerNumber = myPlayerNumber;
        this.name = name;
        this.clientId = clientId;
        this.listener = listener;
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    private void attach() {
        if (left || attached) {
            return; // don't resurrect a room the user already left, and don't double-attach
        }
        roomRef.addValueEventListener(roomListener);
        attached = true;
    }

    /**
     * Detaches the room listener (e.g. when the app goes to the background).
     * Call {@link #resume()} to re-attach; on re-attach Firebase re-delivers the
     * current state, and {@link #handleSnapshot} replays any moves made meanwhile.
     */
    public void pause() {
        if (!left && attached) {
            roomRef.removeEventListener(roomListener);
            attached = false;
            paused = true;
        }
    }

    /** Re-attaches the room listener after {@link #pause()}. */
    public void resume() {
        if (!left && paused) {
            paused = false;
            attach();
        }
    }

    /**
     * Leaves the room: detaches the listener and removes this player's node.
     * The room itself is left in place for the other player.
     * <p>
     * Idempotent, and any asynchronous create/join callback that completes after
     * this point is ignored (see {@link #left}).
     */
    public void leave() {
        if (left) {
            return;
        }
        left = true;
        roomRef.removeEventListener(roomListener);
        roomRef.child("players/" + myPlayerNumber).removeValue();
        attached = false;
        paused = false;
    }

    // ------------------------------------------------------------------
    // Player actions (all no-ops unless it is my turn in an active round)
    // ------------------------------------------------------------------

    public void chooseDrawPile() {
        if (!canAct() || game.getGameState() != GameState.Waiting_for_draw_selection) {
            return; // no-op: not in the state where a draw is legal
        }
        int turn = game.getPlayerTurn(); // capture BEFORE mutating (HAND moves advance the turn)
        game.chooseDrawPile();
        pushMove(Move.DRAW, -1, turn);
        notifyListeners();
    }

    public void chooseDiscardPile() {
        if (!canAct()) {
            return;
        }
        GameState state = game.getGameState();
        // In other states GolfGame ignores the call, so don't push a no-op move.
        if (!state.canChooseDiscardPile()) {
            return;
        }
        int turn = game.getPlayerTurn();
        game.chooseDiscardPile();
        pushMove(Move.DISCARD, -1, turn);
        notifyListeners();
    }

    public void chooseHandCard(int cardIndex) {
        if (!canAct() || cardIndex < 0 || cardIndex >= Constants.NUMBER_OF_CARDS) {
            return;
        }
        GameState state = game.getGameState();
        // A hand card is only selectable after a pile has been chosen; in the
        // waiting state GolfGame ignores the call, so don't push a no-op move.
        if (!state.canChooseHandCard()) {
            return;
        }
        if (state == GameState.Draw_card_discarded
                && game.getState().getPlayerHands()[myPlayerNumber].getCard(cardIndex).isFaceUp) {
            return; // no-op: the card is already face-up
        }
        int turn = game.getPlayerTurn(); // capture BEFORE mutating (a hand-card pick advances the turn)
        game.chooseHandCard(cardIndex);
        pushMove(Move.HAND, cardIndex, turn);
        notifyListeners();
    }

    /**
     * Sets this player's ready flag. Only meaningful between rounds (game over).
     * When both players are ready, both clients re-deal (see {@link #handleSnapshot}).
     */
    public void setReady(boolean ready) {
        if (left || game == null || !game.isGameOver()) {
            return;
        }
        roomRef.child("players/" + myPlayerNumber + "/ready").setValue(ready);
    }

    private boolean canAct() {
        return !left && game != null && !game.isGameOver()
                && game.getPlayerTurn() == myPlayerNumber;
    }

    // ------------------------------------------------------------------
    // Snapshot handling
    // ------------------------------------------------------------------

    private void handleSnapshot(DataSnapshot snapshot) {
        if (left) {
            return; // a callback raced with leave(); don't resurrect the room
        }
        this.lastSnapshot = snapshot;

        String p0Name = playerName(snapshot, 0);
        String p1Name = playerName(snapshot, 1);
        boolean bothPlayers = p0Name != null && p1Name != null;
        Long seed = snapshot.child("seed").getValue(Long.class);

        // Detect "opponent left": they were present, then removed their node.
        // Cleared again if they come back (e.g. rejoin after process death).
        String oppName = (myPlayerNumber == 0) ? p1Name : p0Name;
        boolean opponentPresent = oppName != null;
        if (wasOpponentJoined && !opponentPresent) {
            opponentLeft = true;
        } else if (opponentPresent) {
            opponentLeft = false;
        }
        wasOpponentJoined = opponentPresent;

        // 1. Start the game once both players are present and the seed exists.
        //    If moves already exist (we are rejoining a live room), rebuild the
        //    local game by replaying the full history INCLUDING our own moves —
        //    a fresh game would skip them and desync permanently.
        if (game == null && bothPlayers && seed != null) {
            List<Move> moves = readMoves(snapshot);
            if (moves.isEmpty()) {
                startGame(seed);
            } else {
                rebuildGame(seed, moves);
            }
        }

        // 2. Catch up if the room advanced to a later round while we were away
        //    (backgrounded or reconnecting). The persisted room round is the only
        //    transition signal that survives the ready flags being cleared: the
        //    new round may not have any moves yet, so moves alone cannot detect it.
        int roomRound = RoomSetup.normalizeRoomRound(
                snapshot.child("round").getValue(Integer.class));
        boolean caughtUp = false;
        if (game != null && roomRound > round) {
            catchUpToRound(snapshot, roomRound);
            caughtUp = true;
        }

        // 3. Apply any remote (opponent) moves. This also re-applies a new round's
        //    moves after a catch-up or after a local re-deal, which is required when
        //    the opponent already completed a turn while we were away.
        if (game != null) {
            applyRemoteMoves(snapshot);
        }

        // 4. Record the finished round's scores exactly once.
        if (game != null && game.isGameOver() && !scoresAdded) {
            scoreCard.add(game.getScores());
            scoresAdded = true;
        }

        // 5. Both ready → advance the room's round atomically with clearing the
        //    ready flags, then re-deal. A catch-up already used the authoritative
        //    room round, so don't also act on the (possibly stale) ready flags.
        if (!caughtUp && game != null && game.isGameOver() && bothReady(snapshot)
                && round < Constants.NUMBER_OF_ROUNDS) {
            // A move from the new round may already have been pushed by the faster
            // client, so start replaying at that move instead of the total count.
            List<Move> moves = readMoves(snapshot);
            int newRound = round + 1;
            int firstOfNewRound = RoomSetup.firstMoveIndexOfRound(moves, newRound);
            if (firstOfNewRound < 0) {
                firstOfNewRound = moves.size();
            }
            commitRoundTransition(newRound);
            startNewRound(firstOfNewRound);
            // Apply any new-round move that was pushed before we got here.
            applyRemoteMoves(snapshot);
        }

        notifyListeners();
    }

    /**
     * Re-deals locally until {@link #round} reaches {@code targetRound}, replaying
     * each round's moves. Used when the room's persisted round shows that a
     * transition happened while this client was backgrounded/away.
     * <p>
     * The local game for each caught-up round is freshly dealt, so <b>every</b> move
     * of that round is applied (including this client's own); this is the same rule
     * as {@link #rebuildGame(long, List)}.
     */
    private void catchUpToRound(DataSnapshot snapshot, int targetRound) {
        List<Move> moves = readMoves(snapshot);
        while (game != null && round < targetRound) {
            // The round we are leaving is finished; record its score before dealing
            // the next one (normally already recorded when the round ended).
            if (game.isGameOver() && !scoresAdded) {
                scoreCard.add(game.getScores());
                scoresAdded = true;
            }

            int nextRound = round + 1;
            int firstOfRound = RoomSetup.firstMoveIndexOfRound(moves, nextRound);
            if (firstOfRound < 0) {
                firstOfRound = moves.size(); // transition happened, but no move yet
            }
            startNewRound(firstOfRound);

            // Replay this round's moves on top of the fresh deal. applyOwnMoves is
            // true because this local round started empty (unlike normal live play,
            // where our own moves were already applied when made).
            appliedCount = MoveReplayer.applyMoves(
                    game, moves, firstOfRound, myPlayerNumber, round, true);
        }
    }

    private void startGame(long seed) {
        // One Random per game, kept across rounds so re-deals match on both clients.
        this.random = new Random(seed);
        this.scoreCard = new ScoreCard(2);
        this.round = 0;
        startNewRound(0);
    }

    private void startNewRound(int appliedCount) {
        round++;
        state = new State(2, random);
        game = new GolfGame(state, random);
        this.appliedCount = appliedCount;
        scoresAdded = false;
    }

    /**
     * Rebuilds the local game from the room's full move history. Used when
     * rejoining a live room (e.g. after process death): the local game is fresh,
     * so <b>every</b> move in the history — including our own — must be replayed.
     * <p>
     * Rounds are reconstructed in order: each starts with a fresh {@link State}
     * dealt from the continued shared {@link Random} (deterministic on both
     * clients), and the round's moves are applied on top of it. Finished rounds
     * record their scores in the {@link ScoreCard}.
     */
    private void rebuildGame(long seed, List<Move> allMoves) {
        this.random = new Random(seed);
        this.scoreCard = new ScoreCard(2);
        this.round = 0;
        this.appliedCount = 0;
        this.scoresAdded = false;

        int maxRound = 0;
        for (Move m : allMoves) {
            if (m.round > maxRound) {
                maxRound = m.round;
            }
        }
        if (maxRound == 0) {
            startNewRound(0);
            return;
        }

        for (int r = 1; r <= maxRound; r++) {
            // Rounds are contiguous and every finished round has at least one move,
            // so each round 1..maxRound has a first move in the history.
            int firstOfRound = allMoves.size();
            for (int i = 0; i < allMoves.size(); i++) {
                if (allMoves.get(i).round == r) {
                    firstOfRound = i;
                    break;
                }
            }
            startNewRound(firstOfRound);
            // Replay this round's moves, applying our own moves as well.
            appliedCount = MoveReplayer.applyMoves(game, allMoves, firstOfRound, myPlayerNumber, round, true);
            if (game.isGameOver()) {
                scoreCard.add(game.getScores());
                scoresAdded = true;
            }
        }
    }

    /**
     * Applies opponent moves that have arrived since the last snapshot.
     * <p>
     * Moves are stored in push-id order (chronological). A move is applied only if:
     * <ul>
     *   <li>it is NOT from me (my own moves are applied locally at the time they're made), and</li>
     *   <li>its turn number matches the current player turn in my local game.</li>
     * </ul>
     * The turn check is the desync detector: if the opponent sends a move that is not
     * valid for my current state, something is out of sync and it is logged, not applied.
     */
    private void applyRemoteMoves(DataSnapshot snapshot) {
        List<Move> moves = readMoves(snapshot);
        appliedCount = MoveReplayer.applyMoves(game, moves, appliedCount, myPlayerNumber, round);
    }

    /**
     * Pushes a move to the room's {@code moves} node.
     * <p>
     * The {@code turn} must be captured <b>before</b> the local game is mutated: a
     * hand-card pick advances the player turn, so reading it afterwards would tag
     * the move with the next player's number and the receiver would reject it
     * (see {@link MoveReplayer}).
     */
    private void pushMove(String type, int cardIndex, int turn) {
        Map<String, Object> move = new HashMap<>();
        move.put("from", myPlayerNumber);
        move.put("turn", turn);
        move.put("type", type);
        move.put("cardIndex", cardIndex);
        move.put("round", round);
        roomRef.child("moves").push().setValue(move);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private List<Move> readMoves(DataSnapshot snapshot) {
        List<Move> moves = new ArrayList<>();
        DataSnapshot movesSnap = snapshot.child("moves");
        for (DataSnapshot child : movesSnap.getChildren()) {
            Integer from = child.child("from").getValue(Integer.class);
            Integer turn = child.child("turn").getValue(Integer.class);
            String type = child.child("type").getValue(String.class);
            Integer cardIndex = child.child("cardIndex").getValue(Integer.class);
            Integer round = child.child("round").getValue(Integer.class);
            if (from == null || turn == null || type == null || cardIndex == null || round == null) {
                continue; // malformed move entry; skip
            }
            Move move = new Move(from, turn, type, cardIndex, round);
            if (!move.isValid()) {
                continue; // unknown type / out-of-range index: never feed it to the replayer
            }
            moves.add(move);
        }
        return moves;
    }

    private String playerName(DataSnapshot snapshot, int player) {
        DataSnapshot p = snapshot.child("players/" + player);
        if (!p.exists()) {
            return null;
        }
        return p.child("name").getValue(String.class);
    }

    private boolean bothReady(DataSnapshot snapshot) {
        Boolean r0 = snapshot.child("players/0/ready").getValue(Boolean.class);
        Boolean r1 = snapshot.child("players/1/ready").getValue(Boolean.class);
        return Boolean.TRUE.equals(r0) && Boolean.TRUE.equals(r1);
    }

    /**
     * Atomically records the room's new round and clears both ready flags.
     * <p>
     * The round write is what lets a client that missed this transition catch up
     * later (even when the new round has no moves yet). Both clients normally
     * perform this write with the same {@code newRound}, so it is idempotent.
     */
    private void commitRoundTransition(int newRound) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("players/0/ready", false);
        updates.put("players/1/ready", false);
        updates.put("round", newRound);
        roomRef.updateChildren(updates);
    }

    // ------------------------------------------------------------------
    // Join (asynchronous)
    // ------------------------------------------------------------------

    /**
     * Joins the room. Determines this client's player number from its stable
     * {@link #clientId} (never from the display name):
     * <ul>
     *   <li>our id is in {@code players/0} or {@code players/1}
     *       → we are <b>rejoining</b> (e.g. after process death) and reclaim
     *       that slot, rebuilding our game from the move history;</li>
     *   <li>{@code players/1} is empty → we are the new joiner (player 1);</li>
     *   <li>both slots belong to other clients → the room is full.</li>
     * </ul>
     */
    private void doJoin() {
        roomRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (left) {
                    return;
                }
                DataSnapshot host = snapshot.child("players/0");
                if (!snapshot.exists() || !host.exists()) {
                    listener.onRoomNotFound(code);
                    return;
                }
                Integer theirVersion = host.child("version").getValue(Integer.class);
                if (theirVersion == null || theirVersion != Constants.VERSION) {
                    listener.onVersionMismatch(theirVersion == null ? -1 : theirVersion);
                    return;
                }

                DataSnapshot p0 = snapshot.child("players/0");
                DataSnapshot p1 = snapshot.child("players/1");
                String p0ClientId = p0.child("clientId").getValue(String.class);
                String p1ClientId = p1.exists() ? p1.child("clientId").getValue(String.class) : null;

                int playerNumber = RoomSetup.resolvePlayerNumber(
                        p1.exists(), p0ClientId, p1ClientId, clientId);
                if (playerNumber == RoomSetup.NO_SLOT) {
                    listener.onRoomFull(code);
                    return;
                }
                myPlayerNumber = playerNumber;

                roomRef.child("players/" + playerNumber)
                        .setValue(RoomSetup.buildPlayer(name, clientId, System.currentTimeMillis()));

                attach();
            }

            @Override
            public void onCancelled(DatabaseError error) {
                if (!left) {
                    listener.onRoomNotFound(code);
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Snapshot building
    // ------------------------------------------------------------------

    private void notifyListeners() {
        listener.onSnapshot(buildSnapshot());
    }

    private RoomSnapshot buildSnapshot() {
        String p0Name = lastSnapshot == null ? null : playerName(lastSnapshot, 0);
        String p1Name = lastSnapshot == null ? null : playerName(lastSnapshot, 1);
        boolean opponentJoined = myPlayerNumber == 0
                ? p1Name != null
                : p0Name != null;

        Hand myHand = null;
        Hand opponentHand = null;
        Deck drawPile = null;
        Deck discardPile = null;
        boolean gameOver = false;
        int[] roundScores = null;
        GameState gameState = null;
        boolean myTurn = false;

        if (game != null) {
            State s = game.getState();
            myHand = s.getPlayerHands()[myPlayerNumber];
            opponentHand = s.getPlayerHands()[1 - myPlayerNumber];
            drawPile = s.getDrawPile();
            discardPile = s.getDiscardPile();
            gameOver = game.isGameOver();
            gameState = game.getGameState();
            myTurn = game.getPlayerTurn() == myPlayerNumber;
            if (gameOver) {
                roundScores = game.getScores();
            }
        }

        boolean IAmReady = false;
        boolean opponentReady = false;
        if (lastSnapshot != null) {
            Boolean rMe = lastSnapshot.child("players/" + myPlayerNumber + "/ready").getValue(Boolean.class);
            Boolean rOpp = lastSnapshot.child("players/" + (1 - myPlayerNumber) + "/ready").getValue(Boolean.class);
            IAmReady = Boolean.TRUE.equals(rMe);
            opponentReady = Boolean.TRUE.equals(rOpp);
        }

        return new RoomSnapshot(
                code,
                myPlayerNumber,
                p0Name,
                p1Name,
                opponentJoined,
                game != null,
                round,
                myTurn,
                gameState,
                gameOver,
                roundScores,
                scoreCard,
                myHand,
                opponentHand,
                drawPile,
                discardPile,
                IAmReady,
                opponentReady,
                connectionLost,
                opponentLeft,
                false);
    }
}
