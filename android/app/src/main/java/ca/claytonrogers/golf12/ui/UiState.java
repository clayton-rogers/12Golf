package ca.claytonrogers.golf12.ui;

import java.util.ArrayList;
import java.util.List;

import ca.claytonrogers.golf12.logic.Deck;
import ca.claytonrogers.golf12.logic.GameState;
import ca.claytonrogers.golf12.logic.Hand;
import ca.claytonrogers.golf12.logic.ScoreCard;

/**
 * The single observable state object read by the Compose UI.
 * <p>
 * All of the app's screen state lives here so the Kotlin UI layer (the one and only
 * Kotlin file, {@code ComposeGlue}) has exactly one thing to observe. The state is
 * mutated only by {@link AppController}, always on the main thread, and every mutation
 * ends with {@link #bump()}, which increments {@link #version} and notifies listeners.
 * <p>
 * The card/deck/score objects ({@link Hand}, {@link Deck}, {@link ScoreCard}) reference
 * the live game state; reading them during composition is safe because everything runs
 * on the main thread and any change that matters triggers a {@link #bump()}.
 */
public final class UiState {

    /** Which screen is currently shown. */
    public enum Screen { ROOM, GAME, SCORE }

    /** Callback invoked (on the main thread) whenever the state changes. */
    public interface ChangeListener {
        void onChange();
    }

    // ------------------------------------------------------------------
    // Observability
    // ------------------------------------------------------------------

    private final List<ChangeListener> listeners = new ArrayList<>();

    /** Monotonic change counter; the Compose layer watches this to re-compose. */
    public int version;

    public void bump() {
        version++;
        for (ChangeListener l : new ArrayList<>(listeners)) {
            l.onChange();
        }
    }

    public void addChangeListener(ChangeListener l) {
        listeners.add(l);
    }

    public void removeChangeListener(ChangeListener l) {
        listeners.remove(l);
    }

    // ------------------------------------------------------------------
    // Navigation
    // ------------------------------------------------------------------

    public Screen screen = Screen.ROOM;
    public boolean showHowToPlay = false;   // rules screen on top of the room screen

    // ------------------------------------------------------------------
    // Room screen
    // ------------------------------------------------------------------

    public String myName = "";            // username (input before joining, fixed after)
    public String joinCode = "";          // room code being joined
    public boolean inRoom = false;        // created or joined a room
    public boolean joining = false;       // join attempt in flight
    public String activeRoomCode;         // set once in a room; null on the fresh menu
    public int myPlayerNumber = -1;       // 0 (creator) or 1 (joiner); -1 when not in a room
    public String player0Name;
    public String player1Name;
    public boolean opponentJoined;
    public String roomError;              // "not found" / "version mismatch" / input error

    // ------------------------------------------------------------------
    // Game screen
    // ------------------------------------------------------------------

    public int round;                      // 1-based
    public boolean myTurn;
    public boolean vsCpu;                  // offline single-player match
    public GameState gameState;            // current turn phase (null before the deal)
    public String gamePrompt;              // GameState.toString()
    public boolean gameOver;
    public boolean roundOver;              // final table shown, waiting for "Next"
    public boolean canAct;                 // myTurn && !gameOver (opponent moves gated out)
    public Hand myHand;                    // null until the game is dealt
    public Hand opponentHand;              // null until the game is dealt
    public Deck drawPile;
    public Deck discardPile;
    public int player0Score;               // live score: revealed cards only (face-down = 0)
    public int player1Score;

    // ------------------------------------------------------------------
    // Score screen
    // ------------------------------------------------------------------

    public int[] roundScores;              // this round's scores (2 entries) if over, else null
    public ScoreCard scoreCard;            // cumulative scores (includes the finished round)
    public boolean myReady;
    public boolean opponentReady;
    public int maxRounds;                  // 10

    // ------------------------------------------------------------------
    // Connection / lifecycle
    // ------------------------------------------------------------------

    public boolean connectionLost;         // listener cancelled / no fresh data
    public boolean opponentLeft;           // opponent was present, then left

    // ------------------------------------------------------------------
    // Derived helpers
    // ------------------------------------------------------------------

    public String opponentName() {
        return myPlayerNumber == 0 ? player1Name : player0Name;
    }
}
