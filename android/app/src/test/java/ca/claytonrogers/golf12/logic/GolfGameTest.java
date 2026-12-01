package ca.claytonrogers.golf12.logic;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Unit tests for {@link GolfGame}.
 * <p>
 * Beyond the individual rule checks, this class contains the lockstep tests that are the
 * heart of the network protocol: two games constructed from the same seed and fed the same
 * moves must remain in identical states after every move. If these fail, the two clients
 * of a game would silently desync.
 */
public class GolfGameTest {

    private static final class Game {
        final State state;
        final GolfGame game;

        Game(long seed) {
            Random random = new Random(seed);
            state = new State(2, random);
            game = new GolfGame(state, random);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * A deterministic string representation of everything a client needs to stay in sync:
     * both hands, both piles (top to bottom), the current turn, and the game state.
     */
    private static String fingerprint(State state, GolfGame game) {
        StringBuilder sb = new StringBuilder();
        for (int p = 0; p < state.getNumberOfPlayers(); p++) {
            for (int i = 0; i < 12; i++) {
                Card card = state.getPlayerHands()[p].getCard(i);
                sb.append(card.value).append(card.isFaceUp ? 'u' : 'd').append(card.suit).append(',');
            }
        }
        sb.append('|').append(deckFingerprint(state.getDiscardPile()));
        sb.append('|').append(deckFingerprint(state.getDrawPile()));
        sb.append('|').append(game.getPlayerTurn()).append('|').append(game.getGameState());
        return sb.toString();
    }

    private static String deckFingerprint(Deck deck) {
        List<Card> cards = new ArrayList<>();
        while (deck.size() > 0) {
            cards.add(deck.pop());
        }
        // Restore the deck: push the bottom card first so the top ends up on top.
        for (int i = cards.size() - 1; i >= 0; i--) {
            deck.push(cards.get(i));
        }
        StringBuilder sb = new StringBuilder();
        for (Card card : cards) {
            sb.append(card.value).append(card.suit).append(card.isFaceUp ? 'u' : 'd').append(',');
        }
        return sb.toString();
    }

    /**
     * Index of the first face-down card in the current player's hand (-1 if none).
     */
    private static int firstFaceDown(Game g) {
        Hand hand = g.state.getPlayerHands()[g.game.getPlayerTurn()];
        for (int i = 0; i < 12; i++) {
            if (!hand.getCard(i).isFaceUp) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Plays legal moves (draw + flip the first face-down card) until the game is over.
     *
     * @return the number of moves played.
     */
    private static int autoPlayToGameOver(Game g) {
        int moves = 0;
        while (!g.game.isGameOver()) {
            g.game.chooseDrawPile();
            g.game.chooseDiscardPile();
            g.game.chooseHandCard(firstFaceDown(g));
            moves++;
        }
        return moves;
    }

    /**
     * A fixed sequence of 20 legal moves that exercises all three move types
     * (draw, discard, draw-then-discard) for both players.
     * <p>
     * After this sequence the original first player has the turn and the discard pile
     * holds 6 cards (the initial card plus the five cards discarded during the
     * eight turns — draw-then-discard turns each add one, plain-discard turns net zero).
     */
    private static void playMixedSequence(Game g) {
        g.game.chooseDrawPile();
        g.game.chooseHandCard(0);
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(0);
        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(1);
        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(2);
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(3);
        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(4);
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(5);
        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(6);
    }

    // ------------------------------------------------------------------
    // Setup
    // ------------------------------------------------------------------

    @Test
    public void gameStartsWaitingForDrawSelection() {
        Game g = new Game(1);
        assertEquals(GameState.Waiting_for_draw_selection, g.game.getGameState());
        assertTrue(g.game.getPlayerTurn() == 0 || g.game.getPlayerTurn() == 1);
    }

    // ------------------------------------------------------------------
    // Move rules
    // ------------------------------------------------------------------

    @Test
    public void choosingDrawPileOutsideWaitingStateIsIgnored() {
        // Regression test: the original applied the state transition even in invalid states.
        Game g = new Game(7);
        g.game.chooseDiscardPile();
        g.game.chooseDrawPile();
        assertEquals(GameState.Discard_card_selected, g.game.getGameState());
    }

    @Test
    public void drawingReplacesCardAndPassesTurn() {
        Game g = new Game(3);
        int turn = g.game.getPlayerTurn();
        int drawSize = g.state.getDrawPile().size();
        int discardSize = g.state.getDiscardPile().size();
        Card drawTop = g.state.getDrawPile().peek();
        Card handCard = g.state.getPlayerHands()[turn].getCard(1);

        g.game.chooseDrawPile();
        g.game.chooseHandCard(1);

        assertSame(drawTop, g.state.getPlayerHands()[turn].getCard(1));
        assertTrue(g.state.getPlayerHands()[turn].getCard(1).isFaceUp);
        assertSame(handCard, g.state.getDiscardPile().peek());
        assertEquals(drawSize - 1, g.state.getDrawPile().size());
        assertEquals(discardSize + 1, g.state.getDiscardPile().size());
        assertEquals(GameState.Waiting_for_draw_selection, g.game.getGameState());
        assertNotEquals(turn, g.game.getPlayerTurn());
    }

    @Test
    public void discardingReplacesCardAndPassesTurn() {
        Game g = new Game(3);
        int turn = g.game.getPlayerTurn();
        int drawSize = g.state.getDrawPile().size();
        int discardSize = g.state.getDiscardPile().size();
        Card discardTop = g.state.getDiscardPile().peek();
        Card handCard = g.state.getPlayerHands()[turn].getCard(2);

        g.game.chooseDiscardPile();
        g.game.chooseHandCard(2);

        assertSame(discardTop, g.state.getPlayerHands()[turn].getCard(2));
        assertTrue(g.state.getPlayerHands()[turn].getCard(2).isFaceUp);
        assertSame(handCard, g.state.getDiscardPile().peek());
        assertEquals(drawSize, g.state.getDrawPile().size());
        assertEquals(discardSize, g.state.getDiscardPile().size());
        assertNotEquals(turn, g.game.getPlayerTurn());
    }

    @Test
    public void discardPileIsAlwaysFaceUp() {
        Game g = new Game(3);

        // Rejecting a drawn card puts it on the discard pile face up.
        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        assertTrue(g.state.getDiscardPile().peek().isFaceUp);
        g.game.chooseHandCard(firstFaceDown(g));

        // Replacing a face-down hand card reveals the old card on the discard pile.
        int turn = g.game.getPlayerTurn();
        int faceDown = firstFaceDown(g);
        assertFalse(g.state.getPlayerHands()[turn].getCard(faceDown).isFaceUp);
        g.game.chooseDrawPile();
        g.game.chooseHandCard(faceDown);
        assertTrue(g.state.getDiscardPile().peek().isFaceUp);

        // Taking the discard and replacing a face-up card also leaves a face-up top.
        int nextTurn = g.game.getPlayerTurn();
        Hand hand = g.state.getPlayerHands()[nextTurn];
        hand.flipCard(0);
        Card replaced = hand.getCard(0);
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(0);
        assertSame(replaced, g.state.getDiscardPile().peek());
        assertTrue(g.state.getDiscardPile().peek().isFaceUp);
    }

    @Test
    public void choosingDiscardAfterDrawMovesTopDrawCardToDiscard() {
        Game g = new Game(3);
        int turn = g.game.getPlayerTurn();
        Card drawTop = g.state.getDrawPile().peek();
        int drawSize = g.state.getDrawPile().size();
        int discardSize = g.state.getDiscardPile().size();

        g.game.chooseDrawPile();
        assertEquals(GameState.Draw_card_selected, g.game.getGameState());
        g.game.chooseDiscardPile();

        // The drawn card is moved straight onto the discard pile.
        assertEquals(GameState.Draw_card_discarded, g.game.getGameState());
        assertSame(drawTop, g.state.getDiscardPile().peek());
        assertEquals(drawSize - 1, g.state.getDrawPile().size());
        assertEquals(discardSize + 1, g.state.getDiscardPile().size());

        // In Draw_card_discarded the only move is to flip a face-down card —
        // no further cards move between the piles.
        int faceDown = firstFaceDown(g);
        assertFalse(g.state.getPlayerHands()[turn].getCard(faceDown).isFaceUp);
        g.game.chooseHandCard(faceDown);

        assertTrue(g.state.getPlayerHands()[turn].getCard(faceDown).isFaceUp);
        assertEquals(GameState.Waiting_for_draw_selection, g.game.getGameState());
        assertNotEquals(turn, g.game.getPlayerTurn());
        // The drawn card remains on top of the discard pile.
        assertSame(drawTop, g.state.getDiscardPile().peek());
    }

    @Test
    public void flippingTurnsCardFaceUpAndPassesTurn() {
        Game g = new Game(5);
        int turn = g.game.getPlayerTurn();

        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        assertFalse(g.state.getPlayerHands()[turn].getCard(3).isFaceUp);
        g.game.chooseHandCard(3);

        assertTrue(g.state.getPlayerHands()[turn].getCard(3).isFaceUp);
        assertEquals(GameState.Waiting_for_draw_selection, g.game.getGameState());
        assertNotEquals(turn, g.game.getPlayerTurn());
    }

    @Test
    public void flippingAnAlreadyFlippedCardIsIgnored() {
        Game g = new Game(9);
        int start = g.game.getPlayerTurn();

        // Both players draw a card; each ends up with a face-up card 0.
        g.game.chooseDrawPile();
        g.game.chooseHandCard(0);
        g.game.chooseDrawPile();
        g.game.chooseHandCard(0);
        assertEquals(start, g.game.getPlayerTurn());

        // The first player now "flips" their already face-up card 0.
        g.game.chooseDrawPile();
        g.game.chooseDiscardPile();
        g.game.chooseHandCard(0);

        // It must be ignored: no state transition, no turn change.
        assertEquals(GameState.Draw_card_discarded, g.game.getGameState());
        assertEquals(start, g.game.getPlayerTurn());
    }

    // ------------------------------------------------------------------
    // End of game
    // ------------------------------------------------------------------

    @Test
    public void gameEndsWhenAllCardsAreFlipped() {
        Game g = new Game(123);
        int moves = autoPlayToGameOver(g);
        assertEquals(24, moves);
        assertTrue(g.game.isGameOver());
        assertEquals(GameState.Game_Over, g.game.getGameState());
        for (Hand hand : g.state.getPlayerHands()) {
            assertTrue(hand.isAllFlippedOver());
        }
        int[] scores = g.game.getScores();
        assertEquals(2, scores.length);
    }

    @Test
    public void scoresThrowBeforeGameOver() {
        Game g = new Game(1);
        try {
            g.game.getScores();
            fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    // ------------------------------------------------------------------
    // Discard shuffle
    // ------------------------------------------------------------------

    @Test
    public void shuffleRefillsDrawPileWhenItRunsOut() {
        Game g = new Game(5);
        playMixedSequence(g);
        assertEquals(6, g.state.getDiscardPile().size());

        Deck draw = g.state.getDrawPile();
        while (draw.size() > 1) {
            draw.pop();
        }
        g.game.chooseDrawPile();
        g.game.chooseHandCard(firstFaceDown(g));

        // Drawing the last card empties the draw pile, which triggers the shuffle:
        // the 6 non-top discard cards are shuffled into the draw pile, the top
        // discard card stays put.
        assertEquals(6, draw.size());
        assertEquals(1, g.state.getDiscardPile().size());
        assertTrue(g.state.getDiscardPile().peek().isFaceUp);

        // Cards returned to the draw pile are hidden again.
        while (draw.size() > 0) {
            assertFalse(draw.pop().isFaceUp);
        }
    }

    // ------------------------------------------------------------------
    // Lockstep determinism
    // ------------------------------------------------------------------

    @Test
    public void lockstepSameSeedSameMoves() {
        Game a = new Game(2024);
        Game b = new Game(2024);
        int move = 0;
        while (!a.game.isGameOver() || !b.game.isGameOver()) {
            a.game.chooseDrawPile();
            a.game.chooseDiscardPile();
            a.game.chooseHandCard(firstFaceDown(a));
            b.game.chooseDrawPile();
            b.game.chooseDiscardPile();
            b.game.chooseHandCard(firstFaceDown(b));
            move++;
            assertEquals("state diverged after move " + move,
                    fingerprint(a.state, a.game), fingerprint(b.state, b.game));
        }
        assertTrue(a.game.isGameOver());
        assertTrue(b.game.isGameOver());
    }

    @Test
    public void lockstepMixedMoves() {
        Game a = new Game(2024);
        Game b = new Game(2024);
        playMixedSequence(a);
        playMixedSequence(b);
        assertFalse(a.game.isGameOver());
        assertEquals(fingerprint(a.state, a.game), fingerprint(b.state, b.game));
    }

    @Test
    public void lockstepIncludesShuffle() {
        Game a = new Game(77);
        Game b = new Game(77);
        playMixedSequence(a);
        playMixedSequence(b);
        assertEquals(fingerprint(a.state, a.game), fingerprint(b.state, b.game));

        // Drain both draw piles to a single card, then draw it: the shuffle path runs.
        while (a.state.getDrawPile().size() > 1) {
            a.state.getDrawPile().pop();
        }
        while (b.state.getDrawPile().size() > 1) {
            b.state.getDrawPile().pop();
        }
        a.game.chooseDrawPile();
        a.game.chooseHandCard(firstFaceDown(a));
        b.game.chooseDrawPile();
        b.game.chooseHandCard(firstFaceDown(b));

        assertTrue(a.state.getDrawPile().size() > 0);
        assertEquals(fingerprint(a.state, a.game), fingerprint(b.state, b.game));
    }
}
