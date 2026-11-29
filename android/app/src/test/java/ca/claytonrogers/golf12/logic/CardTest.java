package ca.claytonrogers.golf12.logic;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Unit tests for {@link Card}.
 */
public class CardTest {

    @Test
    public void faceUpCardScoresItsValue() {
        assertEquals(7, new Card(7, true, Card.Suit.hearts).score());
    }

    @Test
    public void faceUpKingScoresZero() {
        assertEquals(0, new Card(13, true, Card.Suit.spades).score());
    }

    @Test
    public void faceDownCardScoresZero() {
        assertEquals(0, new Card(7, false, Card.Suit.clubs).score());
    }

    @Test
    public void faceValues() {
        assertEquals("A", new Card(1, true, null).faceValue());
        assertEquals("2", new Card(2, true, null).faceValue());
        assertEquals("10", new Card(10, true, null).faceValue());
        assertEquals("J", new Card(11, true, null).faceValue());
        assertEquals("Q", new Card(12, true, null).faceValue());
        assertEquals("K", new Card(13, true, null).faceValue());
        assertEquals("Jo", new Card(14, true, null).faceValue());
        assertEquals("", new Card(-1, true, null).faceValue());
    }
}
