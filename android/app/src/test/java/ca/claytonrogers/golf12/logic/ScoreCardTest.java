package ca.claytonrogers.golf12.logic;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Unit tests for {@link ScoreCard}.
 */
public class ScoreCardTest {

    @Test
    public void addAndRetrieve() {
        ScoreCard scoreCard = new ScoreCard(2);
        scoreCard.add(new int[]{5, 10});
        scoreCard.add(new int[]{8, 3});
        assertEquals(5, scoreCard.getScore(0, 0));
        assertEquals(10, scoreCard.getScore(0, 1));
        assertEquals(8, scoreCard.getScore(1, 0));
        assertEquals(3, scoreCard.getScore(1, 1));
        assertEquals(2, scoreCard.getNumberOfRoundsPlayed());
        assertEquals(2, scoreCard.getNumPlayers());
        assertEquals(13, scoreCard.getTotal(0));
        assertEquals(13, scoreCard.getTotal(1));
    }

    @Test
    public void addWrongNumberOfScoresThrows() {
        ScoreCard scoreCard = new ScoreCard(2);
        try {
            scoreCard.add(new int[]{1, 2, 3});
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void getScoreIllegalRoundThrows() {
        ScoreCard scoreCard = new ScoreCard(2);
        scoreCard.add(new int[]{1, 2});
        try {
            scoreCard.getScore(1, 0);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void getScoreIllegalPlayerThrows() {
        ScoreCard scoreCard = new ScoreCard(2);
        scoreCard.add(new int[]{1, 2});
        try {
            scoreCard.getScore(0, 2);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void getTotalIllegalPlayerThrows() {
        ScoreCard scoreCard = new ScoreCard(2);
        try {
            scoreCard.getTotal(2);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
