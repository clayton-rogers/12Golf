package ca.claytonrogers.golf12.logic;

import org.junit.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link State}, covering the deal and — critically for the lockstep
 * protocol — determinism given the same seed.
 */
public class StateTest {

    private static void collect(Hand hand, Set<String> out) {
        for (int i = 0; i < 12; i++) {
            out.add(key(hand.getCard(i)));
        }
    }

    private static void collectDeck(Deck deck, Set<String> out) {
        while (deck.size() > 0) {
            out.add(key(deck.pop()));
        }
    }

    private static String key(Card card) {
        return card.value + ":" + card.suit;
    }

    private static String deckKey(Deck deck) {
        StringBuilder sb = new StringBuilder();
        while (deck.size() > 0) {
            Card card = deck.pop();
            sb.append(card.value).append(card.suit).append(',');
        }
        return sb.toString();
    }

    @Test
    public void dealDistributesTheFullDeck() {
        State state = new State(2, new Random(42));
        assertEquals(2, state.getNumberOfPlayers());
        for (Hand hand : state.getPlayerHands()) {
            for (int i = 0; i < 12; i++) {
                assertNotNull(hand.getCard(i));
            }
        }
        // 52-card deck: 12 per player, 1 on the discard pile, the rest to draw.
        assertEquals(52 - 2 * 12 - 1, state.getDrawPile().size());
        assertEquals(1, state.getDiscardPile().size());

        // Every one of the 52 cards appears exactly once.
        Set<String> seen = new HashSet<>();
        collect(state.getPlayerHands()[0], seen);
        collect(state.getPlayerHands()[1], seen);
        collectDeck(state.getDrawPile(), seen);
        collectDeck(state.getDiscardPile(), seen);
        assertEquals(52, seen.size());
    }

    @Test
    public void initialDiscardIsFaceUp() {
        State state = new State(2, new Random(42));
        assertNotNull(state.getDiscardPile().peek());
        assertTrue(state.getDiscardPile().peek().isFaceUp);
    }

    @Test
    public void sameSeedProducesSameDeal() {
        State a = new State(2, new Random(987654321L));
        State b = new State(2, new Random(987654321L));
        for (int p = 0; p < 2; p++) {
            for (int i = 0; i < 12; i++) {
                Card ca = a.getPlayerHands()[p].getCard(i);
                Card cb = b.getPlayerHands()[p].getCard(i);
                assertEquals(ca.value, cb.value);
                assertEquals(ca.suit, cb.suit);
                assertEquals(ca.isFaceUp, cb.isFaceUp);
            }
        }
        assertEquals(deckKey(a.getDrawPile()), deckKey(b.getDrawPile()));
        assertEquals(deckKey(a.getDiscardPile()), deckKey(b.getDiscardPile()));
    }

    @Test
    public void differentSeedsProduceDifferentDeals() {
        State a = new State(2, new Random(1));
        State b = new State(2, new Random(2));
        assertNotEquals(deckKey(a.getDrawPile()), deckKey(b.getDrawPile()));
    }
}
