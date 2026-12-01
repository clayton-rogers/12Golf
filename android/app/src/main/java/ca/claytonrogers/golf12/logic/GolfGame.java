package ca.claytonrogers.golf12.logic;

import java.util.Random;

/**
 * This class handles the meat of the game. It figures out what to do for any inputs and advances
 * the game state appropriately.
 * <p>
 * Ported from the original project's Common package with the following changes:
 * <ul>
 *   <li>The shuffle {@link Random} is passed explicitly instead of using a global.</li>
 *   <li>{@link #chooseDrawPile()} now returns on an invalid state (the original logged the
 *       invalid state but applied the transition anyway).</li>
 *   <li>The unused {@code setPlayerTurn} setter was removed (it allowed corrupting the turn).</li>
 *   <li>Fixed a copy-paste log string in {@link #chooseDiscardPile()}.</li>
 * </ul>
 */
public class GolfGame {
    private final State state;
    private final Random random;
    private GameState gameState = GameState.Waiting_for_draw_selection;
    private int playerTurn;
    private boolean isLastTurn = false;
    private int playerWhoEndedIt = -1;

    public GolfGame(State state, Random random) {
        this.state = state;
        this.random = random;
        playerTurn = random.nextInt(state.getNumberOfPlayers());
    }

    public void chooseDrawPile() {
        if (gameState != GameState.Waiting_for_draw_selection) {
            System.out.println("Tried to choose the draw pile while in state: " + gameState);
            return;
        }

        // The drawn card is turned face up for the player to consider.
        Card drawn = state.getDrawPile().peek();
        if (drawn != null) {
            drawn.isFaceUp = true;
        }
        gameState = GameState.Draw_card_selected;
    }

    public void chooseDiscardPile() {
        if (gameState == GameState.Waiting_for_draw_selection) {
            // The discard pile is always face up; normalize defensively.
            Card top = state.getDiscardPile().peek();
            if (top != null) {
                top.isFaceUp = true;
            }
            gameState = GameState.Discard_card_selected;
        } else if (gameState == GameState.Draw_card_selected) {
            pushToDiscard(state.getDrawPile().pop());
            gameState = GameState.Draw_card_discarded;
        } else {
            System.out.println("Tried to choose the discard pile while in state: " + gameState);
        }
    }

    public void chooseHandCard(int cardIndex) {
        if (gameState == GameState.Discard_card_selected) {
            Card discardedCard = state.getDiscardPile().pop();
            discardedCard.isFaceUp = true;
            Card cardToBeDiscarded = state.getPlayerHands()[playerTurn].replaceCard(cardIndex, discardedCard);
            pushToDiscard(cardToBeDiscarded);
        } else if (gameState == GameState.Draw_card_selected) {
            Card drawCard = state.getDrawPile().pop();
            drawCard.isFaceUp = true;
            Card cardToBeDiscarded = state.getPlayerHands()[playerTurn].replaceCard(cardIndex, drawCard);
            pushToDiscard(cardToBeDiscarded);
        } else if (gameState == GameState.Draw_card_discarded) {
            if (state.getPlayerHands()[playerTurn].getCard(cardIndex).isFaceUp) {
                // If the card to be flipped is already flipped over, then just ignore it.
                return;
            }
            state.getPlayerHands()[playerTurn].flipCard(cardIndex);
        } else {
            System.out.println("Tried to choose a card from the hand while in state: " + gameState);
            return;
        }
        gameState = GameState.Waiting_for_draw_selection;
        nextTurn();
    }

    private void nextTurn() {
        if (isLastTurn) {
            incrementPlayer();
            if (playerTurn == playerWhoEndedIt) {
                gameState = GameState.Game_Over;
                for (Hand hand : state.getPlayerHands()) {
                    hand.flipRestOfCards();
                }
            }
        } else {
            Hand hand = state.getPlayerHands()[playerTurn];
            if (hand.isAllFlippedOver()) {
                playerWhoEndedIt = playerTurn;
                isLastTurn = true;
            }
            incrementPlayer();
        }
        if (state.getDrawPile().size() == 0) {
            shuffleDiscard();
        }
    }

    private void shuffleDiscard() {
        Deck discard = state.getDiscardPile();
        Deck draw = state.getDrawPile();

        Card topDiscardCard = discard.pop();
        int discardSize = discard.size();
        for (int i = 0; i < discardSize; i++) {
            Card card = discard.pop();
            card.isFaceUp = false; // back into the hidden draw pile
            draw.push(card);
        }
        topDiscardCard.isFaceUp = true; // the discard top is always visible
        discard.push(topDiscardCard);
        draw.shuffle(random);
    }

    /**
     * Puts a card on the discard pile. The discard pile is always face up by rule, so
     * every card entering it is revealed (including a face-down hand card that was
     * replaced).
     */
    private void pushToDiscard(Card card) {
        card.isFaceUp = true;
        state.getDiscardPile().push(card);
    }

    private void incrementPlayer() {
        playerTurn++;
        playerTurn %= state.getNumberOfPlayers();
    }

    /**
     * Returns the underlying {@link State} (hands, draw pile, discard pile).
     * Exposed so the networking layer and UI can read the current game position.
     */
    public State getState() {
        return state;
    }

    public int getPlayerTurn() {
        return playerTurn;
    }

    public GameState getGameState() {
        return gameState;
    }

    public boolean isGameOver() {
        return gameState == GameState.Game_Over;
    }

    public int[] getScores() {
        if (!isGameOver()) {
            throw new IllegalStateException("Should not be getting the scores of a game " +
                    "before it is over.");
        }

        int[] scores = new int[state.getNumberOfPlayers()];
        for (int i = 0; i < state.getNumberOfPlayers(); i++) {
            scores[i] = state.getPlayerHands()[i].getHandScore();
        }

        return scores;
    }
}
