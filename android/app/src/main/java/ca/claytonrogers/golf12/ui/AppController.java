package ca.claytonrogers.golf12.ui;

import android.content.Context;

import ca.claytonrogers.golf12.logic.Constants;
import ca.claytonrogers.golf12.net.GameRoom;
import ca.claytonrogers.golf12.net.GameSession;
import ca.claytonrogers.golf12.net.LocalGame;
import ca.claytonrogers.golf12.net.RoomSnapshot;

/**
 * Bridges the Compose UI (the single Kotlin file) and the game session layer
 * ({@link GameRoom} for online play, {@link LocalGame} for the offline CPU match).
 * It owns the active {@link GameSession}, implements the
 * {@link GameRoom.Listener} snapshot contract, and translates every snapshot into the flat
 * {@link UiState} the screens read. All actions are no-ops when not applicable
 * (the game logic is the source of truth for legality).
 * <p>
 * Everything runs on the main thread (Firebase/CPU callbacks and UI actions),
 * so no synchronization is needed.
 */
public class AppController implements GameRoom.Listener {

    private final Context context;
    private final UiState ui = new UiState();
    private GameSession room;
    /** True after the player has pressed "Next" on the final round layout. */
    private boolean finalLayoutAcknowledged;

    public AppController(Context context) {
        this.context = context;
        resetToRoomMenu();
    }

    public UiState uiState() {
        return ui;
    }

    // ------------------------------------------------------------------
    // Room screen actions
    // ------------------------------------------------------------------

    public void setMyName(String name) {
        ui.myName = name == null ? "" : name;
        ui.bump();
    }

    public void setJoinCode(String code) {
        ui.joinCode = code == null ? "" : code;
        ui.bump();
    }

    /** Creates a new room; the caller becomes player 0. */
    public void createRoom() {
        String name = ui.myName.trim();
        if (name.isEmpty()) {
            ui.roomError = "Enter your name first.";
            ui.bump();
            return;
        }
        if (room != null) {
            room.leave();
            room = null;
        }
        String code = GameRoom.generateRoomCode();
        room = GameRoom.createRoom(context, code, name, this);
        ui.vsCpu = false;
        ui.inRoom = true;
        ui.joining = false;
        ui.roomError = null;
        ui.activeRoomCode = code;
        ui.myPlayerNumber = 0;
        ui.player0Name = name;
        ui.player1Name = null;
        ui.opponentJoined = false;
        ui.screen = UiState.Screen.ROOM;
        ui.bump();
    }

    /**
     * Joins an existing room by code. Takes the empty player-1 slot, or reclaims
     * the slot whose name matches (rejoin after process death).
     */
    public void joinRoom() {
        String name = ui.myName.trim();
        String code = ui.joinCode.trim().toUpperCase();
        if (name.isEmpty()) {
            ui.roomError = "Enter your name first.";
            ui.bump();
            return;
        }
        if (code.isEmpty()) {
            ui.roomError = "Enter a room code.";
            ui.bump();
            return;
        }
        if (room != null) {
            room.leave();
            room = null;
        }
        ui.roomError = null;
        ui.joining = true;
        // The join completes asynchronously: the first onSnapshot signals success,
        // onRoomNotFound / onVersionMismatch signal failure.
        room = GameRoom.joinRoom(context, code, name, this);
        ui.vsCpu = false;
        ui.bump();
    }

    /**
     * Starts an offline match against the computer. No room code, account, or network
     * connection is involved; the local game uses the human as player 0 and the CPU as
     * player 1.
     */
    public void playVsCpu() {
        if (room != null) {
            room.leave();
            room = null;
        }
        String name = ui.myName.trim();
        if (name.isEmpty()) {
            name = "You";
        }
        LocalGame local = new LocalGame(name, this);
        room = local;
        ui.inRoom = true;
        ui.joining = false;
        ui.roomError = null;
        ui.activeRoomCode = null;
        ui.myPlayerNumber = 0;
        ui.player0Name = name;
        ui.player1Name = local.cpuName();
        ui.opponentJoined = true;
        ui.vsCpu = true;
        ui.bump();
        local.start();
    }

    /** Shows the How-to-Play (rules) screen on top of the room screen. */
    public void showHowToPlay() {
        ui.showHowToPlay = true;
        ui.bump();
    }

    /** Closes the How-to-Play screen, revealing the screen beneath it. */
    public void hideHowToPlay() {
        ui.showHowToPlay = false;
        ui.bump();
    }

    /** Leaves the current room and returns to the fresh room menu. */
    public void leaveRoom() {
        if (room != null) {
            room.leave();
        }
        room = null;
        resetToRoomMenu();
        ui.bump();
    }

    // ------------------------------------------------------------------
    // Game screen actions (delegated to the room; no-ops when not my turn)
    // ------------------------------------------------------------------

    public void chooseDrawPile() {
        if (room != null) {
            room.chooseDrawPile();
        }
    }

    public void chooseDiscardPile() {
        if (room != null) {
            room.chooseDiscardPile();
        }
    }

    public void chooseHandCard(int cardIndex) {
        if (room != null) {
            room.chooseHandCard(cardIndex);
        }
    }

    // ------------------------------------------------------------------
    // Round-end / score screen actions
    // ------------------------------------------------------------------

    /**
     * Leaves the final table layout (shown when a round ends) and opens the
     * completed round's score screen.
     */
    public void showScores() {
        if (!ui.gameOver) {
            return;
        }
        finalLayoutAcknowledged = true;
        ui.roundOver = false;
        ui.screen = UiState.Screen.SCORE;
        ui.bump();
    }

    /** Sets this player's ready flag to advance to the next round. */
    public void setReady() {
        if (room != null) {
            room.setReady(true);
        }
    }

    // ------------------------------------------------------------------
    // Lifecycle (called from the activity's onStart/onStop)
    // ------------------------------------------------------------------

    /** Detaches the room listener (app backgrounded). */
    public void pause() {
        if (room != null) {
            room.pause();
        }
    }

    /** Re-attaches the room listener (app foregrounded). */
    public void resume() {
        if (room != null) {
            room.resume();
        }
    }

    // ------------------------------------------------------------------
    // GameRoom.Listener
    // ------------------------------------------------------------------

    @Override
    public void onSnapshot(RoomSnapshot s) {
        ui.inRoom = true;
        ui.joining = false;
        ui.roomError = null;
        ui.myPlayerNumber = s.myPlayerNumber;
        ui.activeRoomCode = s.roomCode;
        ui.player0Name = s.player0Name;
        ui.player1Name = s.player1Name;
        ui.opponentJoined = s.opponentJoined;
        if (!s.cpuOpponent && s.myName() != null) {
            ui.myName = s.myName();
        }

        ui.round = s.round;
        ui.myTurn = s.myTurn;
        ui.vsCpu = s.cpuOpponent;
        ui.gameState = s.gameState;
        ui.gameOver = s.gameOver;
        ui.gamePrompt = s.gameState == null ? "" : s.gameState.toString();
        ui.canAct = s.canAct();
        ui.myHand = s.myHand;
        ui.opponentHand = s.opponentHand;
        ui.drawPile = s.drawPile;
        ui.discardPile = s.discardPile;
        // Live scores (as in the original): revealed cards only — face-down cards
        // count as 0 and revealed pairs cancel, exactly like the final scoring.
        int myScore = s.myHand == null ? 0 : s.myHand.getHandScore();
        int opponentScore = s.opponentHand == null ? 0 : s.opponentHand.getHandScore();
        ui.player0Score = (s.myPlayerNumber == 0) ? myScore : opponentScore;
        ui.player1Score = (s.myPlayerNumber == 0) ? opponentScore : myScore;
        ui.roundScores = s.roundScores;
        ui.scoreCard = s.scoreCard;
        ui.myReady = s.IAmReady;
        ui.opponentReady = s.opponentReady;
        ui.maxRounds = s.maxRounds();
        ui.connectionLost = s.connectionLost;
        ui.opponentLeft = s.opponentLeft;

        // At the end of a round, stay on the table so both players can see the
        // final layout; "Next" moves to the score screen. Pressing Next is reset
        // automatically when the next round is dealt.
        if (!s.gameOver) {
            finalLayoutAcknowledged = false;
        }
        if (!s.gameActive) {
            ui.screen = UiState.Screen.ROOM;
            ui.roundOver = false;
        } else if (s.gameOver && !finalLayoutAcknowledged) {
            ui.screen = UiState.Screen.GAME;
            ui.roundOver = true;
        } else if (s.gameOver) {
            ui.screen = UiState.Screen.SCORE;
            ui.roundOver = false;
        } else {
            ui.screen = UiState.Screen.GAME;
            ui.roundOver = false;
        }
        ui.bump();
    }

    @Override
    public void onRoomNotFound(String code) {
        room = null;
        resetToRoomMenu();
        ui.roomError = "Room " + code + " not found.";
        ui.bump();
    }

    @Override
    public void onVersionMismatch(int theirVersion) {
        room = null;
        resetToRoomMenu();
        ui.roomError = "Version mismatch (host is version " + theirVersion + ").";
        ui.bump();
    }

    @Override
    public void onRoomFull(String code) {
        room = null;
        resetToRoomMenu();
        ui.roomError = "Room " + code + " is full.";
        ui.bump();
    }

    @Override
    public void onRoomExists(String code) {
        room = null;
        resetToRoomMenu();
        ui.roomError = "Room " + code + " already exists.";
        ui.bump();
    }

    @Override
    public void onCreateFailed(String code) {
        room = null;
        resetToRoomMenu();
        ui.roomError = "Could not create room " + code + ". Check your connection and try again.";
        ui.bump();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void resetToRoomMenu() {
        ui.screen = UiState.Screen.ROOM;
        ui.showHowToPlay = false;
        ui.inRoom = false;
        ui.joining = false;
        ui.roomError = null;
        ui.activeRoomCode = null;
        ui.myPlayerNumber = -1;
        ui.player0Name = null;
        ui.player1Name = null;
        ui.opponentJoined = false;
        ui.round = 0;
        ui.myTurn = false;
        ui.vsCpu = false;
        ui.gameState = null;
        ui.gameOver = false;
        ui.roundOver = false;
        ui.gamePrompt = "";
        ui.canAct = false;
        ui.myHand = null;
        ui.opponentHand = null;
        ui.drawPile = null;
        ui.discardPile = null;
        ui.player0Score = 0;
        ui.player1Score = 0;
        ui.roundScores = null;
        ui.scoreCard = null;
        ui.myReady = false;
        ui.opponentReady = false;
        ui.maxRounds = Constants.NUMBER_OF_ROUNDS;
        ui.connectionLost = false;
        ui.opponentLeft = false;
        finalLayoutAcknowledged = false;
    }
}
