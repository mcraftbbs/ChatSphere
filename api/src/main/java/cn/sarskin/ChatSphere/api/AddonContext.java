package cn.sarskin.ChatSphere.api;

import net.minecraft.network.chat.Component;

/**
 * The handle an addon gets at startup.
 *
 * Register through this rather than by touching the mod. Every method here has a default that does
 * nothing, and that is what lets an addon built against an older jar keep loading.
 */
public interface AddonContext {
    /** The id of the addon that owns this context. */
    net.minecraft.resources.ResourceLocation addonId();

    /**
     * Adds a badge shown next to a player name, such as a title or a friend marker.
     * Returns false when the mod refused it, for example on a duplicate id.
     */
    default boolean registerPlayerBadge(PlayerBadge badge) {
        return false;
    }

    /**
     * Registers a place that draws extra content under a chat message, like a translation or a
     * sticker reply.
     */
    default boolean registerMessageSurface(MessageSurface surface) {
        return false;
    }

    /** Registers a named action shown in the message right-click menu. */
    default boolean registerMessageAction(MessageAction action) {
        return false;
    }

    /**
     * Registers a listener called for every arriving message.
     *
     * It runs on the client thread while the message is being added to history, so keep it short.
     * The mod logs a warning when one takes longer than a frame.
     */
    default boolean registerMessageListener(MessageListener listener) {
        return false;
    }

    /**
     * Registers a non-player identity so its messages render with a portrait and a name.
     * Returns false when the mod refused it, for example on a duplicate id.
     *
     * The identity never reaches the server: the message itself is an ordinary player message and
     * the mod restores the participant when it draws the row.
     */
    default boolean registerVirtualParticipant(VirtualParticipant participant) {
        return false;
    }

    /**
     * Declares a setting for the addon centre to show. The host draws the row and writes values
     * back through the setting object. No screen of your own is needed.
     */
    default void registerSetting(AddonSetting setting) {}

    /** Settings declared so far, in registration order. */
    default java.util.List<AddonSetting> settings() {
        return java.util.List.of();
    }

    /**
     * Sends a message to a conversation as this addon.
     *
     * The text goes out through the normal chat path, so the server sees exactly what the player
     * would have sent. Safe to call from any thread.
     */
    default void sendMessage(String conversationId, Component content) {
        sendMessageAs(null, conversationId, content);
    }

    /**
     * Sends a message that renders under the given virtual participant instead of the player.
     *
     * The wire format does not change. The identity is local to this client and the server never
     * hears about addons at all.
     */
    default void sendMessageAs(VirtualParticipant participant, String conversationId, Component content) {}

    /** Recent messages of a conversation, oldest first. Returns at most limit entries. */
    default java.util.List<MessageView> recentMessages(String conversationId, int limit) {
        return java.util.List.of();
    }

    /** The conversation the player currently has open, or an empty string when the chat is closed. */
    default String currentConversation() {
        return "";
    }

    /** Switches the player to another conversation, the same as clicking it in the rail. */
    default void openConversation(String conversationId) {}

    /**
     * Looks up whether the other side of the connection has this addon installed. Addons use this
     * to decide between a shared feature and a local fallback.
     */
    default boolean peerSupports(net.minecraft.resources.ResourceLocation addonId) {
        return false;
    }

    /** A folder for this addon's own files, created on first use. */
    default java.nio.file.Path dataDirectory() {
        return java.nio.file.Path.of(".");
    }

    /** Shows a short client-side notice, used for feedback without opening a screen. */
    default void notify(Component message) {}

    /** Logger scoped to this addon, so problems are attributable in the log. */
    default org.slf4j.Logger logger() {
        return org.slf4j.LoggerFactory.getLogger("ChatSphere/addon");
    }
}
