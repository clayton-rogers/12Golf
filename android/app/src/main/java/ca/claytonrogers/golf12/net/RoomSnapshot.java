package ca.claytonrogers.golf12.net;

import ca.claytonrogers.golf12.logic.Constants;
import ca.claytonrogers.golf12.logic.Deck;
import ca.claytonrogers.golf12.logic.GameState;
import ca.claytonrogers.golf12.logic.Hand;
import ca.claytonrogers.golf12.logic.ScoreCard;

/**
 * An immutable view of a room's state, handed to the UI on every change.
 * <p>
 * All fields are final and populated at construction time; the UI is expected to
 * read them, never mutate them (all mutations go through {@link GameRoom}).
 * The card objects ({@link Hand}, {@link Deck}) reference the live game state —
 * reading them is safe because everything runs on the main thread.
 */
public final class RoomSnapshot {

    public final String roomCode;
    public final int myPlayerNumber;          // 0 (creator) or 1 (joiner)
    public final String player0Name;          // null until player 0 joins
    public final String player1Name;          // null until player 1 joins
    public final boolean opponentJoined;
    public final boolean gameActive;          // both players present + seed → game dealt
    public final int round;                   // 1-based; 0 before the first deal
    public final boolean myTurn;
    public final GameState gameState;
    public final boolean gameOver;
    public final int[] roundScores;           // this round's scores if over, else null
    public final ScoreCard scoreCard;         // cumulative scores (includes the finished round)
    public final Hand myHand;                 // null until the game is active
    public final Hand opponentHand;
    public final Deck drawPile;
    public final Deck discardPile;
    public final boolean IAmReady;
    public final boolean opponentReady;
    public final boolean connectionLost;   // listener cancelled / no fresh data
    public final boolean opponentLeft;     // opponent was present, then removed their node
    public final boolean cpuOpponent;       // offline match against the computer

    RoomSnapshot(
            String roomCode,
            int myPlayerNumber,
            String player0Name,
            String player1Name,
            boolean opponentJoined,
            boolean gameActive,
            int round,
            boolean myTurn,
            GameState gameState,
            boolean gameOver,
            int[] roundScores,
            ScoreCard scoreCard,
            Hand myHand,
            Hand opponentHand,
            Deck drawPile,
            Deck discardPile,
            boolean IAmReady,
            boolean opponentReady,
            boolean connectionLost,
            boolean opponentLeft,
            boolean cpuOpponent) {
        this.roomCode = roomCode;
        this.myPlayerNumber = myPlayerNumber;
        this.player0Name = player0Name;
        this.player1Name = player1Name;
        this.opponentJoined = opponentJoined;
        this.gameActive = gameActive;
        this.round = round;
        this.myTurn = myTurn;
        this.gameState = gameState;
        this.gameOver = gameOver;
        this.roundScores = roundScores;
        this.scoreCard = scoreCard;
        this.myHand = myHand;
        this.opponentHand = opponentHand;
        this.drawPile = drawPile;
        this.discardPile = discardPile;
        this.IAmReady = IAmReady;
        this.opponentReady = opponentReady;
        this.connectionLost = connectionLost;
        this.opponentLeft = opponentLeft;
        this.cpuOpponent = cpuOpponent;
    }

    public String myName() {
        return myPlayerNumber == 0 ? player0Name : player1Name;
    }

    public String opponentName() {
        return myPlayerNumber == 0 ? player1Name : player0Name;
    }

    /** The game is played over this many rounds (the 10-round limit, original bug #7). */
    public int maxRounds() {
        return Constants.NUMBER_OF_ROUNDS;
    }

    /** True while the current round can still be played. */
    public boolean canAct() {
        return gameActive && !gameOver && myTurn;
    }
}
