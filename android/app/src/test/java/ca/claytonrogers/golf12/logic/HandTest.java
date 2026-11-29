package ca.claytonrogers.golf12.logic;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link Hand}, focusing on the pair scoring rules.
 * <p>
 * The hand is a 6x2 grid: position {@code i} pairs with position {@code i + 6}.
 */
public class HandTest {

    private static Card card(int value, boolean faceUp) {
        return new Card(value, faceUp, Card.Suit.spades);
    }

    private static Hand handOf(Card... cards) {
        Hand hand = new Hand();
        for (int i = 0; i < 12; i++) {
            hand.setCard(i, cards[i]);
        }
        return hand;
    }

    private static Card[] allFaceDown() {
        Card[] cards = new Card[12];
        for (int i = 0; i < 12; i++) {
            cards[i] = card(i + 2, false);
        }
        return cards;
    }

    @Test
    public void allFaceDownScoresZero() {
        assertEquals(0, handOf(allFaceDown()).getHandScore());
    }

    @Test
    public void faceUpCardsScoreTheirValue() {
        Card[] cards = allFaceDown();
        cards[0] = card(2, true);
        // Pair (0, 6) is 2 face up + 8 face down, so it scores 2.
        assertEquals(2, handOf(cards).getHandScore());
    }

    @Test
    public void pairOfSameValueScoresZero() {
        Card[] cards = allFaceDown();
        cards[0] = card(5, true);
        cards[6] = card(5, true);
        assertEquals(0, handOf(cards).getHandScore());
    }

    @Test
    public void pairOfKingsScoresMinusTwo() {
        Card[] cards = allFaceDown();
        cards[0] = card(13, true);
        cards[6] = card(13, true);
        assertEquals(-2, handOf(cards).getHandScore());
    }

    @Test
    public void mismatchedFaceUpPairScoresSum() {
        Card[] cards = allFaceDown();
        cards[0] = card(5, true);
        cards[6] = card(8, true);
        assertEquals(13, handOf(cards).getHandScore());
    }

    @Test
    public void kingInMixedPairScoresZero() {
        Card[] cards = allFaceDown();
        cards[0] = card(13, true);
        // Pair (0, 6) is K face up + 8 face down, so it scores 0 + 0.
        assertEquals(0, handOf(cards).getHandScore());
    }

    @Test
    public void multiplePairsAddUp() {
        Card[] cards = allFaceDown();
        cards[0] = card(13, true);
        cards[6] = card(13, true);   // -2
        cards[1] = card(5, true);
        cards[7] = card(8, true);    // +13
        cards[2] = card(3, true);
        cards[8] = card(3, true);    // 0
        assertEquals(11, handOf(cards).getHandScore());
    }

    @Test(expected = IllegalArgumentException.class)
    public void settingAnOccupiedLocationThrows() {
        Hand hand = new Hand();
        hand.setCard(0, card(2, false));
        hand.setCard(0, card(3, false));
    }

    @Test(expected = IllegalStateException.class)
    public void outOfRangeIndexThrows() {
        Hand hand = new Hand();
        hand.getCard(12);
    }

    @Test
    public void flipCardMakesItFaceUp() {
        Hand hand = handOf(allFaceDown());
        assertFalse(hand.isAllFlippedOver());
        hand.flipCard(0);
        assertTrue(hand.getCard(0).isFaceUp);
        assertFalse(hand.isAllFlippedOver());
        hand.flipRestOfCards();
        assertTrue(hand.isAllFlippedOver());
    }

    @Test
    public void clearHandReturnsCardsAndEmptiesHand() {
        Hand hand = handOf(allFaceDown());

        Card[] cleared = hand.clearHand();

        for (int i = 0; i < 12; i++) {
            assertNotNull("Cleared card " + i + " was lost", cleared[i]);
            assertNull("Hand location " + i + " was not cleared", hand.getCard(i));
        }
    }

    @Test
    public void replaceCardReturnsRemovedCard() {
        Hand hand = handOf(allFaceDown());
        Card replacement = card(9, true);
        Card removed = hand.replaceCard(3, replacement);
        assertSame(replacement, hand.getCard(3));
        assertNotSame(removed, replacement);
        assertFalse(removed.isFaceUp);
    }
}
