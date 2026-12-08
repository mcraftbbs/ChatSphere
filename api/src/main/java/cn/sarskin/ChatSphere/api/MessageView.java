package cn.sarskin.ChatSphere.api;

import net.minecraft.network.chat.Component;

import java.util.UUID;

/**
 * Gives an addon a snapshot of one chat message.
 *
 * A snapshot on purpose: addons never receive the mod's internal message object, and a change to
 * how history is stored cannot break them. Copy the values you need, the view only lives for the
 * callback it arrived in.
 */
public interface MessageView {
    String conversationId();

    UUID senderUuid();

    /** The sender's name as shown in chat. */
    Component senderName();

    /** The message body, already resolved for emoji and rich text. */
    Component content();

    /** Plain text of the body, for addons that only need to match words. */
    String plainText();

    /** When the message arrived, in milliseconds since the epoch. */
    long timestamp();

    /** True when this client sent it. */
    boolean isOwn();

    /** Replies carried by this message, or null. */
    Component replyContent();
}
