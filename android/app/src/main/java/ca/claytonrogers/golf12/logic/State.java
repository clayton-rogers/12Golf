package ca.claytonrogers.golf12.logic;

import java.util.Random;

/**
 * This holds the entire state of the game.
 * <p>
 * Ported from the original project's Common package. The shuffle {@link Random} is now passed
 * explicitly instead of coming from a global, so that both clients of a lockstep game can
 * construct identical states from the same seed.
 */
public class State {

    private final int numberOfPlayers;
    private final Deck discardPile;
    private final Deck drawPile;
    private final Hand[] playerHands;

    public State(int numberOfPlayers, Random random) {
        this.numberOfPlayers = numberOfPlayers;

        playerHands = new Hand[numberOfPlayers];
        for (int i = 0; i < numberOfPlayers; i++) {
            playerHands[i] = new Hand();
        }

        Deck drawPile = Deck.getShuffledDeck(random);
        // Deal the players
        for (int cardIndex = 0; cardIndex < Constants.NUMBER_OF_CARDS; cardIndex++) {
            for (int player = 0; player < numberOfPlayers; player++) {
                playerHands[player].setCard(cardIndex, drawPile.pop());
            }
        }
        // Add a card to the discard. The discard pile is always face up by rule.
        Deck discardPile = new Deck();
        Card initialDiscard = drawPile.pop();
        initialDiscard.isFaceUp = true;
        discardPile.push(initialDiscard);
        this.drawPile = drawPile;
        this.discardPile = discardPile;
        // What remains of the deck is in the draw pile (face down).
    }

    public Deck getDiscardPile() {
        return discardPile;
    }

    public Deck getDrawPile() {
        return drawPile;
    }

    public Hand[] getPlayerHands() {
        return playerHands;
    }

    public int getNumberOfPlayers() {
        return numberOfPlayers;
    }
}
