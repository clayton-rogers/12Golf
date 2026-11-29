package ca.claytonrogers.golf12.net;

import java.util.List;

import ca.claytonrogers.golf12.logic.GolfGame;

/**
 * Applies opponent moves to a local {@link GolfGame}.
 * <p>
 * This is the pure, JVM-testable core of the networking layer. It contains no
 * Android or Firebase dependencies, so the move-replay invariants (own moves are
 * skipped, turn-matched moves are applied, out-of-order/desynced moves are not)
 * can be verified with unit tests.
 * <p>
 * Moves are expected in chronological order (Firebase push-id order). A move is
 * applied only if:
 * <ul>
 *   <li>it is <b>not</b> from this client (a client applies its own moves locally
 *       at the time they are made), and</li>
 *   <li>its {@link Move#turn} equals the current player turn in the local game.</li>
 * </ul>
 * A move that fails the turn check is a desync: it is left unapplied so the game
 * state is not corrupted.
 */
public final class MoveReplayer {

    private MoveReplayer() {
    }

    /**
     * Applies all pending moves (from {@code appliedCount} onward) to the game,
     * skipping this client's own moves (they were applied locally when made).
     *
     * @see #applyMoves(GolfGame, List, int, int, int, boolean)
     */
    public static int applyMoves(GolfGame game, List<Move> moves, int appliedCount, int myPlayerNumber, int currentRound) {
        return applyMoves(game, moves, appliedCount, myPlayerNumber, currentRound, false);
    }

    /**
     * Applies all pending moves (from {@code appliedCount} onward) to the game.
     *
     * @param game           the local game, mutated in place
     * @param moves          every move in the room, in chronological order
     * @param appliedCount   the number of moves already applied/skipped
     * @param myPlayerNumber this client's player number
     * @param currentRound   the round the local game is currently in; only moves
     *                       from this round are applied
     * @param applyOwnMoves  when true, this client's own moves are applied too —
     *                       used when rebuilding a game from history (rejoin),
     *                       where they were NOT applied locally
     * @return the new applied count — normally {@code moves.size()}
     */
    public static int applyMoves(GolfGame game, List<Move> moves, int appliedCount, int myPlayerNumber, int currentRound, boolean applyOwnMoves) {
        for (int i = appliedCount; i < moves.size(); i++) {
            Move m = moves.get(i);
            appliedCount++;
            if (!m.isValid()) {
                // Untrusted input from the database: never let a bad type/index throw.
                System.out.println("MoveReplayer: invalid move, skipping " + m);
                continue;
            }
            if (game.isGameOver()) {
                continue; // no moves should arrive after game over
            }
            if (m.round != currentRound) {
                continue; // not a move from the current round
            }
            if (m.from == myPlayerNumber && !applyOwnMoves) {
                continue; // my own move, already applied locally
            }
            if (m.turn == game.getPlayerTurn()) {
                applyMove(game, m);
            } else {
                // Turn mismatch → desync, intentionally left unapplied.
                System.out.println("MoveReplayer: turn mismatch, NOT applying " + m
                        + " (current turn " + game.getPlayerTurn() + ")");
            }
        }
        return appliedCount;
    }

    /**
     * Applies a single move to the game. The caller is responsible for validating
     * that the move is legal for the current turn/state before calling this.
     */
    public static void applyMove(GolfGame game, Move m) {
        switch (m.type) {
            case Move.DRAW:
                game.chooseDrawPile();
                break;
            case Move.DISCARD:
                game.chooseDiscardPile();
                break;
            case Move.HAND:
                game.chooseHandCard(m.cardIndex);
                break;
            default:
                throw new IllegalArgumentException("Unknown move type: " + m.type);
        }
    }
}
