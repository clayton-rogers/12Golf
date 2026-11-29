package ca.claytonrogers.golf12.logic;

import java.util.Collections;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;

/**
 * Represents a deck of cards.
 * <p>
 * Ported from the original project's Common package. The copy constructor was removed
 * (it silently reversed the deck order and had no callers) and {@link #getShuffledDeck}
 * now takes its {@link Random} explicitly instead of using a global.
 */
public class Deck {

    private Deque<Card> cards = new LinkedList<>();

    public Deck() {}

    public void push(Card card) {
        cards.push(card);
    }

    public Card peek() {
        return cards.peek();
    }

    public Card pop() {
        return cards.pop();
    }

    public void shuffle (Random random) {
        // We have to convert the Deque to a list in order to shuffle it.
        // Note that the elements themselves are not copied.
        List<Card> temp = new LinkedList<>(cards);
        Collections.shuffle(temp, random);
        cards = new LinkedList<>(temp);
    }

    public static Deck getShuffledDeck(Random random) {
        Deck deck = new Deck();

        for (int i = 1; i <= 13; i++) {
            for (int j = 0; j < 4; j++) {
                deck.push(new Card(i, false, Card.Suit.values()[j]));
            }
        }
        //deck.push(new Card(14, false, null));   // TODO FUTURE And the jokers

        deck.shuffle(random);

        return deck;
    }

    public int size() {
        return cards.size();
    }
}
