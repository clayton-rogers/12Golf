package ca.claytonrogers.golf12.net;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link Move#isValid()}. Moves are read from the shared database,
 * so an invalid type or index must be rejected before replay.
 */
public class MoveTest {

    @Test
    public void validMovesPassValidation() {
        assertTrue(new Move(0, 0, Move.DRAW, -1, 1).isValid());
        assertTrue(new Move(1, 1, Move.DISCARD, -1, 10).isValid());
        assertTrue(new Move(0, 0, Move.HAND, 0, 1).isValid());
        assertTrue(new Move(1, 1, Move.HAND, 11, 1).isValid());
    }

    @Test
    public void unknownTypeIsInvalid() {
        assertFalse(new Move(0, 0, "fly", -1, 1).isValid());
        assertFalse(new Move(0, 0, null, -1, 1).isValid());
    }

    @Test
    public void handIndexMustBeInRange() {
        assertFalse(new Move(0, 0, Move.HAND, -1, 1).isValid());
        assertFalse(new Move(0, 0, Move.HAND, 12, 1).isValid());
    }

    @Test
    public void pileMovesMustNotCarryACardIndex() {
        assertFalse(new Move(0, 0, Move.DRAW, 3, 1).isValid());
        assertFalse(new Move(0, 0, Move.DISCARD, 3, 1).isValid());
    }

    @Test
    public void playerAndRoundMustBeInRange() {
        assertFalse(new Move(2, 0, Move.DRAW, -1, 1).isValid());
        assertFalse(new Move(0, 2, Move.DRAW, -1, 1).isValid());
        assertFalse(new Move(0, 0, Move.DRAW, -1, 0).isValid());
    }
}
