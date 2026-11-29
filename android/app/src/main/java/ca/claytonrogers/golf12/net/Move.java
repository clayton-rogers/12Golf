package ca.claytonrogers.golf12.net;

import ca.claytonrogers.golf12.logic.Constants;

/**
 * A single tagged move as stored in a room's {@code moves} node.
 * <p>
 * Tagging each move with its {@code turn} and {@code from} (sender) is what fixes the
 * original client's "message received during my own turn → permanent desync" bug:
 * a move is only valid to apply if it is from the player whose turn it is.
 *
 * @see MoveReplayer
 */
public final class Move {

    /** Move types. */
    public static final String DRAW = "draw";
    public static final String DISCARD = "discard";
    public static final String HAND = "hand";

    /** The sender's player number (0 or 1). */
    public final int from;

    /** The player turn when the move was made — always equals {@link #from}. */
    public final int turn;

    /** One of {@link #DRAW}, {@link #DISCARD}, {@link #HAND}. */
    public final String type;

    /** The hand index for {@link #HAND} moves; -1 otherwise. */
    public final int cardIndex;

    /** The round this move belongs to (1-based). */
    public final int round;

    public Move(int from, int turn, String type, int cardIndex, int round) {
        this.from = from;
        this.turn = turn;
        this.type = type;
        this.cardIndex = cardIndex;
        this.round = round;
    }

    /**
     * Whether this move is safe to feed into {@code MoveReplayer}.
     * <p>
     * Moves are read from the shared database, so they are untrusted input: an
     * unknown type or an out-of-range card index must be skipped rather than
     * applied, otherwise replay would throw and crash the receiving client.
     */
    public boolean isValid() {
        if (type == null) {
            return false;
        }
        if (from != 0 && from != 1) {
            return false;
        }
        if (turn != 0 && turn != 1) {
            return false;
        }
        if (round < 1) {
            return false;
        }
        switch (type) {
            case DRAW:
            case DISCARD:
                return cardIndex == -1;
            case HAND:
                return cardIndex >= 0 && cardIndex < Constants.NUMBER_OF_CARDS;
            default:
                return false;
        }
    }

    @Override
    public String toString() {
        return "Move{from=" + from + ", turn=" + turn + ", type=" + type
                + ", cardIndex=" + cardIndex + ", round=" + round + "}";
    }
}
