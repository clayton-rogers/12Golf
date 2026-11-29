package ca.claytonrogers.golf12.logic;

import java.util.ArrayList;
import java.util.List;

/**
 * This is the internal data representation of the score screen. It keeps track of round numbers
 * and totals and can be queried for its information.
 * <p>
 * Ported unchanged from the original project's Common package.
 */
public class ScoreCard {

    private final int numPlayers;
    private final List<int[]> scores = new ArrayList<>(Constants.NUMBER_OF_ROUNDS);

    public ScoreCard(int numPlayers) {
        this.numPlayers = numPlayers;
    }

    public void add(int[] scores) {
        if (scores.length != numPlayers) {
            throw new IllegalArgumentException("Called add scores with an incorrect number of scores.");
        }
        this.scores.add(scores);
    }

    public int getScore(int round, int player) {
        if (round >= getNumberOfRoundsPlayed() ||
                round < 0) {
            throw new IllegalArgumentException("Tried to get the score from an illegal round: " + round);
        }
        if (player >= numPlayers ||
                player < 0) {
            throw new IllegalArgumentException("Tried to get the score from an illegal player: " + player);
        }

        int[] roundScore = scores.get(round);
        return roundScore[player];
    }

    public int getNumberOfRoundsPlayed() {
        return scores.size();
    }

    public int getNumPlayers() {
        return numPlayers;
    }

    public int getTotal(int playerNumber) {
        if (playerNumber >= numPlayers ||
                playerNumber < 0) {
            throw new IllegalArgumentException("Tried to get the total score for a player that does not exist: " + playerNumber);
        }

        int totalScore = 0;
        for (int[] score : scores) {
            totalScore += score[playerNumber];
        }

        return totalScore;
    }
}
