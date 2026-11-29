package ca.claytonrogers.golf12.logic;

/**
 * A collection of game rules constants.
 * <p>
 * Ported from the original project's Constants class. The AWT GUI colors were dropped
 * (they belong in the UI layer) and the global mutable {@code Random} was removed:
 * a {@link java.util.Random} instance is now passed explicitly into
 * {@link State}, {@link GolfGame} and {@link Deck#getShuffledDeck(Random)} so that the
 * lockstep determinism no longer depends on hidden global state.
 */
public class Constants {

    // Protocol version sent to the other player for the version check.
    public static final int VERSION = 12;

    // Game rules
    public static final int NUMBER_OF_CARDS = 12;
    public static final int NUMBER_OF_ROUNDS = 10;
}
