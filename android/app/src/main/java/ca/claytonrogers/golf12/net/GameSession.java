package ca.claytonrogers.golf12.net;

/**
 * The actions the UI can take on an active game session.
 * <p>
 * Both the networked {@link GameRoom} and the offline {@link LocalGame} implement this, so
 * {@code AppController} can drive either one without caring where the opponent lives.
 * Every method is expected to be a safe no-op when the action is not currently legal.
 */
public interface GameSession {

    void chooseDrawPile();

    void chooseDiscardPile();

    void chooseHandCard(int cardIndex);

    /** Marks this player ready to advance past the score screen. */
    void setReady(boolean ready);

    /** Detaches any background work (app backgrounded). */
    void pause();

    /** Resumes after {@link #pause()}. */
    void resume();

    /** Ends the session and releases its resources. Idempotent. */
    void leave();
}
