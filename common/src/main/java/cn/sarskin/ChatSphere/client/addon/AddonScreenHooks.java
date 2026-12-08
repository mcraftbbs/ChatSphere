package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.client.screen.ModChatScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Glue between the addon surface and the chat screen. */
final class AddonScreenHooks {
    private AddonScreenHooks() {}

    /** The conversation the player has open, or an empty string when the chat is closed. */
    static String currentConversation() {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc == null ? null : mc.screen;
        if (s instanceof ModChatScreen chat) {
            return chat.currentConversationId();
        }
        return "";
    }

    /** Switches an open chat to another conversation. */
    static void openConversation(String conversationId) {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc == null ? null : mc.screen;
        if (s instanceof ModChatScreen chat) {
            chat.switchToConversation(conversationId);
            return;
        }
        // Chat is closed: reopening it on the wanted conversation is the closest equivalent
        if (mc != null) mc.setScreen(new ModChatScreen(""));
    }

    /** Sends a message as an addon. */
    static void sendAsAddon(String addonName, String conversationId, Component content) {
        if (content == null) return;
        String text = content.getString();
        if (text == null || text.isBlank()) return;
        // Prefix so players can tell an addon spoke, and so the bot does not answer itself
        String body = "[" + addonName + "] " + text;
        ModChatScreen.sendChannelChatPacketStatic(conversationId, body, null, null, null);
    }

    /** Sends a message that renders under a virtual participant. */
    static void sendAsParticipant(cn.sarskin.ChatSphere.api.VirtualParticipant participant,
                                  String conversationId, Component content, java.util.UUID messageId) {
        String text = content == null ? "" : content.getString();
        if (text == null) text = "";
        String name = participant == null ? "" : participant.displayName();
        String body = name.isEmpty() ? text : name + ": " + text;

        ModChatScreen.sendChannelChatPacketStatic(conversationId, body, null, null, null);

        // Local echo, so the row shows up immediately under the participant rather than the player
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;
        cn.sarskin.ChatSphere.client.ChatHistoryManager.getInstance().addMessage(
                Component.literal(name.isEmpty() ? "Addon" : name),
                mc.player.getUUID(),
                Component.literal(text),
                conversationId,
                cn.sarskin.ChatSphere.client.ChatMessageData.ConversationType.CHANNEL,
                false,
                null, null, null, messageId);
    }
}
