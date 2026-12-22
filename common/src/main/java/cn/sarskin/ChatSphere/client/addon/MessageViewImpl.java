package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.api.MessageView;
import cn.sarskin.ChatSphere.client.ChatMessageData;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/** Adapts an internal message to the read-only view addons receive. */
public record MessageViewImpl(ChatMessageData message) implements MessageView {

    @Override
    public String conversationId() {
        return message.conversationId();
    }

    @Override
    public UUID senderUuid() {
        return message.senderUuid();
    }

    @Override
    public Component senderName() {
        return message.senderName();
    }

    @Override
    public Component content() {
        return message.renderedContent();
    }

    @Override
    public String plainText() {
        return message.renderedContent().getString();
    }

    @Override
    public long timestamp() {
        return message.timestamp();
    }

    @Override
    public boolean isOwn() {
        return message.isOwn();
    }

    @Override
    public Component replyContent() {
        String reply = message.replyContent();
        return reply == null || reply.isEmpty() ? null : Component.literal(reply);
    }
}
