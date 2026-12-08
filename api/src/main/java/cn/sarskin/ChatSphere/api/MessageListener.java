package cn.sarskin.ChatSphere.api;

/**
 * Called for each chat message that arrives, before it is shown.
 *
 * It runs on the client thread for every incoming message. Anything slow, such as a network call to
 * a model, belongs on a worker thread with the result delivered later through
 * {@link AddonContext#sendMessage}.
 */
public interface MessageListener {
    /** Lower numbers run first. */
    default int priority() {
        return 100;
    }

    /**
     * Called once per arriving message. The message is read only: reacting to it is the point,
     * changing it is not offered.
     */
    void onMessage(MessageView message);
}
