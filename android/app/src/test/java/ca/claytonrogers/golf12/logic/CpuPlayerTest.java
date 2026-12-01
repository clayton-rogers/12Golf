package ca.claytonrogers.golf12.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Random;

/**
 * Unit tests for {@link CpuPlayer}. They cover the strategic decisions (take a pair,
 * reject a bad card, flip under a high card, count seen cards) and a full simulated
 * ten-round match to prove the CPU always acts legally and eventually finishes a round.
 */
public class CpuPlayerTest {

    private static final Card.Suit SUIT = Card.Suit.spades;

    private static final class Fixture {
        final State state;
        final GolfGame game;
        final int me;
        final int opponent;
        final CpuPlayer cpu = new CpuPlayer();

        Fixture(long seed) {
            Random random = new Random(seed);
            state = new State(2, random);
            game = new GolfGame(state, random);
            me = game.getPlayerTurn();
            opponent = 1 - me;
        }

        Hand myHand() {
            return state.getPlayerHands()[me];
        }

        Hand opponentHand() {
            return state.getPlayerHands()[opponent];
        }
    }

    /** Replaces every card in a hand, keeping the same column layout. */
    private static void setHand(Hand hand, int[] values, boolean[] faceUp) {
        for (int i = 0; i < Constants.NUMBER_OF_CARDS; i++) {
            hand.replaceCard(i, new Card(values[i], faceUp[i], SUIT));
        }
    }

    private static int[] values(int... v) {
        if (v.length != Constants.NUMBER_OF_CARDS) {
            throw new IllegalArgumentException("Need 12 values");
        }
        return v;
    }

    private static boolean[] all(boolean value) {
        boolean[] flags = new boolean[Constants.NUMBER_OF_CARDS];
        for (int i = 0; i < flags.length; i++) {
            flags[i] = value;
        }
        return flags;
    }

    private static void setDiscardTop(State state, int value) {
        setDiscardTop(state, value, true);
    }

    private static void setDiscardTop(State state, int value, boolean faceUp) {
        state.getDiscardPile().pop();
        state.getDiscardPile().push(new Card(value, faceUp, SUIT));
    }

    private static void setDrawTop(State state, int value) {
        state.getDrawPile().push(new Card(value, false, SUIT));
    }

    // ------------------------------------------------------------------
    // Placement / pile choices
    // ------------------------------------------------------------------

    @Test
    public void takesDiscardThatCompletesAPair() {
        Fixture f = new Fixture(11);

        // A queen on top of column 0 and a mismatched card below it. Taking the
        // queen from the discard should complete that column into a pair.
        int[] mine = values(12, 13, 13, 13, 13, 13,
                             5, 13, 13, 13, 13, 13);
        setHand(f.myHand(), mine, all(true));
        setHand(f.opponentHand(), values(13, 13, 13, 13, 13, 13,
                                          13, 13, 13, 13, 13, 13), all(false));
        setDiscardTop(f.state, 12);

        assertEquals(CpuPlayer.Type.DISCARD, f.cpu.decide(f.game, f.me, null).type);

        // Committing to it, the only sensible slot is the queen's column partner.
        f.game.chooseDiscardPile();
        CpuPlayer.Action placement = f.cpu.decide(f.game, f.me, null);
        assertEquals(CpuPlayer.Type.KEEP, placement.type);
        assertEquals(6, placement.cardIndex);
    }

    @Test
    public void keepsADrawnKingIntoHiddenColumn() {
        Fixture f = new Fixture(17);

        // Columns 0..4 are already paired; column 5 has a face-up 10 over a face-down card.
        // A drawn king is worth 0 (and -2 if paired), so placing it into column 5 is strong.
        int[] mine = values(4, 5, 6, 7, 8, 10,
                            4, 5, 6, 7, 8,  9);
        boolean[] mineFaceUp = all(true);
        mineFaceUp[11] = false;
        setHand(f.myHand(), mine, mineFaceUp);
        setHand(f.opponentHand(), values(13, 13, 13, 13, 13, 13,
                                          13, 13, 13, 13, 13, 13), all(false));
        setDiscardTop(f.state, 13);

        // Taking a king from the discard to replace the 10 (whose partner is hidden)
        // saves at least 10 points and must be accepted.
        assertEquals(CpuPlayer.Type.DISCARD, f.cpu.decide(f.game, f.me, null).type);
    }

    @Test
    public void keepsALowDrawnCard() {
        Fixture f = new Fixture(12);

        // Every column is 10 + 9 = 19. A drawn 2 is a clear improvement.
        int[] mine = values(10, 10, 10, 10, 10, 10,
                             9,  9,  9,  9,  9,  9);
        setHand(f.myHand(), mine, all(true));
        setHand(f.opponentHand(), values(13, 13, 13, 13, 13, 13,
                                          13, 13, 13, 13, 13, 13), all(false));
        setDrawTop(f.state, 2);

        f.game.chooseDrawPile();
        CpuPlayer.Action action = f.cpu.decide(f.game, f.me, null);

        assertEquals(CpuPlayer.Type.KEEP, action.type);
    }

    @Test
    public void rejectsAHighDrawnCard() {
        Fixture f = new Fixture(13);

        int[] mine = values(10, 10, 10, 10, 10, 10,
                             9,  9,  9,  9,  9,  9);
        boolean[] mineFaceUp = all(true);
        mineFaceUp[11] = false; // one face-down card is available to flip
        setHand(f.myHand(), mine, mineFaceUp);

        // The opponent's visible hand is much worse, so the CPU is comfortably ahead and
        // should not delay ending the round to avoid the bad draw.
        setHand(f.opponentHand(), values(12, 12, 12, 12, 12, 12,
                                          11, 11, 11, 11, 11, 11), all(true));
        setDrawTop(f.state, 12);

        f.game.chooseDrawPile();
        CpuPlayer.Action action = f.cpu.decide(f.game, f.me, null);

        assertEquals(CpuPlayer.Type.DISCARD, action.type); // reject, then flip
    }

    @Test
    public void avoidsEndingTheRoundWhenFarBehind() {
        Fixture f = new Fixture(16);

        int[] mine = values(10, 10, 10, 10, 10, 10,
                             9,  9,  9,  9,  9,  9);
        boolean[] mineFaceUp = all(true);
        mineFaceUp[11] = false; // rejecting would flip the last face-down card
        setHand(f.myHand(), mine, mineFaceUp);

        // The opponent is way ahead, so ending the round now would be bad; the CPU should
        // take the bad card into a face-up slot and keep playing instead.
        setHand(f.opponentHand(), values(1, 1, 1, 1, 1, 1,
                                          2, 2, 2, 2, 2, 2), all(true));
        setDrawTop(f.state, 12);

        f.game.chooseDrawPile();
        CpuPlayer.Action action = f.cpu.decide(f.game, f.me, null);

        assertEquals(CpuPlayer.Type.KEEP, action.type);
    }

    // ------------------------------------------------------------------
    // Flipping
    // ------------------------------------------------------------------

    @Test
    public void flipsUnderTheMostValuableFaceUpPartner() {
        Fixture f = new Fixture(14);

        int[] mine = values(0, 0, 5, 5, 5, 5,
                             12, 3, 5, 5, 5, 5);
        boolean[] faceUp = all(true);
        faceUp[0] = false; // hidden under a face-up queen
        faceUp[1] = false; // hidden under a face-up three
        setHand(f.myHand(), mine, faceUp);
        setHand(f.opponentHand(), values(13, 13, 13, 13, 13, 13,
                                          13, 13, 13, 13, 13, 13), all(false));

        f.game.chooseDrawPile();
        f.game.chooseDiscardPile();
        CpuPlayer.Action action = f.cpu.decide(f.game, f.me, null);

        assertEquals(CpuPlayer.Type.FLIP, action.type);
        assertEquals(0, action.cardIndex); // queen beats three
    }

    @Test
    public void countsCardsItHasSeen() {
        Fixture f = new Fixture(15);

        int[] mine = values(6, 6, 6, 13, 13, 13,
                             13, 13, 13, 13, 13, 13);
        setHand(f.myHand(), mine, all(true));
        setHand(f.opponentHand(), values(13, 13, 13, 13, 13, 13,
                                          13, 13, 13, 13, 13, 13), all(false));
        setDiscardTop(f.state, 6); // the fourth six is visible on the discard pile

        f.cpu.decide(f.game, f.me, null); // decision observes the table

        assertEquals(0, f.cpu.remainingCopiesForTest(6));
    }

    @Test
    public void doesNotUseAFaceDownDiscardTop() {
        Fixture f = new Fixture(18);

        // A visible 2 on the discard would be taken (it replaces a 9 in a 10+9 column),
        // but a face-down card must not be read or counted.
        int[] mine = values(10, 10, 10, 10, 10, 10,
                             9,  9,  9,  9,  9,  9);
        setHand(f.myHand(), mine, all(true));
        setHand(f.opponentHand(), values(13, 13, 13, 13, 13, 13,
                                          13, 13, 13, 13, 13, 13), all(false));
        setDiscardTop(f.state, 2, false);

        CpuPlayer.Action action = f.cpu.decide(f.game, f.me, null);

        assertEquals(CpuPlayer.Type.DRAW, action.type);
        assertEquals(4, f.cpu.remainingCopiesForTest(2));
    }

    // ------------------------------------------------------------------
    // Full-match simulation
    // ------------------------------------------------------------------

    @Test
    public void cpuPlaysAFullLegalMatch() {
        Random random = new Random(20261130L);
        ScoreCard scoreCard = new ScoreCard(2);

        for (int round = 1; round <= Constants.NUMBER_OF_ROUNDS; round++) {
            State state = new State(2, random);
            GolfGame game = new GolfGame(state, random);
            CpuPlayer[] players = {new CpuPlayer(), new CpuPlayer()};
            int actions = 0;

            while (!game.isGameOver()) {
                if (++actions > 5000) {
                    fail("Round " + round + " did not finish; state="
                            + game.getGameState() + " turn=" + game.getPlayerTurn());
                }
                int turn = game.getPlayerTurn();
                CpuPlayer.Action action = players[turn].decide(game, turn, scoreCard);
                applyChecked(game, turn, action);
            }

            assertTrue(game.isGameOver());
            int[] scores = game.getScores();
            assertEquals(2, scores.length);
            scoreCard.add(scores);
        }

        assertEquals(Constants.NUMBER_OF_ROUNDS, scoreCard.getNumberOfRoundsPlayed());
    }

    private static void applyChecked(GolfGame game, int turn, CpuPlayer.Action action) {
        GameState state = game.getGameState();
        switch (action.type) {
            case DRAW:
                assertEquals(GameState.Waiting_for_draw_selection, state);
                game.chooseDrawPile();
                break;
            case DISCARD:
                assertTrue(state.canChooseDiscardPile());
                game.chooseDiscardPile();
                break;
            case KEEP:
                assertTrue(state.canChooseHandCard());
                assertTrue(action.cardIndex >= 0
                        && action.cardIndex < Constants.NUMBER_OF_CARDS);
                game.chooseHandCard(action.cardIndex);
                break;
            case FLIP:
                assertEquals(GameState.Draw_card_discarded, state);
                assertTrue(action.cardIndex >= 0
                        && action.cardIndex < Constants.NUMBER_OF_CARDS);
                assertFalse(game.getState().getPlayerHands()[turn]
                        .getCard(action.cardIndex).isFaceUp);
                game.chooseHandCard(action.cardIndex);
                break;
        }
    }
}
