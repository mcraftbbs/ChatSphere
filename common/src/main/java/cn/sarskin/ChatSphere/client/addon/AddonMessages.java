package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.api.MessageView;
import cn.sarskin.ChatSphere.client.ChatHistoryManager;
import cn.sarskin.ChatSphere.client.ChatMessageData;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/** The bridge addons use to read and write chat. */
final class AddonMessages {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChatSphere/AddonMessages");

    private AddonMessages() {}

    /** The conversation the player has open, or an empty string when the chat screen is closed. */
    static String currentConversation() {
        try {
            return AddonScreenHooks.currentConversation();
        } catch (Exception e) {
            return "";
        }
    }

    /** Switches the open chat to another conversation. */
    static void open(String conversationId) {
        if (conversationId == null || conversationId.isEmpty()) return;
        try {
            AddonScreenHooks.openConversation(conversationId);
        } catch (Exception e) {
            LOGGER.warn("Could not open conversation {}: {}", conversationId, e.getMessage());
        }
    }

    /** Recent messages of a conversation, oldest first. */
    static List<MessageView> recent(String conversationId, int limit) {
        if (conversationId == null || conversationId.isEmpty() || limit <= 0) return List.of();
        try {
            List<ChatMessageData> all = ChatHistoryManager.getInstance()
                    .getMessagesByConversation(conversationId);
            int from = Math.max(0, all.size() - limit);
            List<MessageView> out = new ArrayList<>();
            for (int i = from; i < all.size(); i++) {
                out.add(new MessageViewImpl(all.get(i)));
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** Sends a message through the normal chat path, so the server sees it as if typed. */
    static void send(String addonName, String conversationId, Component content) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        mc.execute(() -> {
            try {
                AddonScreenHooks.sendAsAddon(addonName, conversationId, content);
            } catch (Exception e) {
                LOGGER.warn("Addon {} could not send to {}: {}", addonName, conversationId, e.getMessage());
            }
        });
    }

    /** Sends a message that shows up under a virtual participant. */
    static void sendAs(cn.sarskin.ChatSphere.api.VirtualParticipant participant,
                       String conversationId, Component content) {
        if (content == null || conversationId == null || conversationId.isEmpty()) return;
        String text = content.getString();
        if (text == null || text.isBlank()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        mc.execute(() -> {
            try {
                java.util.UUID id = java.util.UUID.randomUUID();
                if (participant != null) {
                    VirtualParticipants.bind(id, participant.id());
                }
                AddonScreenHooks.sendAsParticipant(participant, conversationId, content, id);
            } catch (Exception e) {
                LOGGER.warn("Could not send as participant to {}: {}", conversationId, e.getMessage());
            }
        });
    }
}
