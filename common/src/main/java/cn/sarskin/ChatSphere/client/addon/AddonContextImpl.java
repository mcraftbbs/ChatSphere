package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.ModInfo;
import cn.sarskin.ChatSphere.api.AddonContext;
import cn.sarskin.ChatSphere.api.MessageAction;
import cn.sarskin.ChatSphere.api.MessageListener;
import cn.sarskin.ChatSphere.api.MessageSurface;
import cn.sarskin.ChatSphere.api.PlayerBadge;
import cn.sarskin.ChatSphere.platform.PlatformPaths;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/** The concrete context handed to an addon. */
final class AddonContextImpl implements AddonContext {
    private final ResourceLocation addonId;
    private final Logger logger;
    /** Declared settings, kept in registration order so the host screen is stable. */
    private final java.util.List<cn.sarskin.ChatSphere.api.AddonSetting> settingsList =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    AddonContextImpl(ResourceLocation addonId) {
        this.addonId = addonId;
        this.logger = LoggerFactory.getLogger("ChatSphere/addon/" + addonId.getPath());
    }

    @Override
    public ResourceLocation addonId() {
        return addonId;
    }

    @Override
    public void registerSetting(cn.sarskin.ChatSphere.api.AddonSetting setting) {
        if (setting == null || setting.key() == null || setting.key().isEmpty()) return;
        for (var existing : settingsList) {
            if (existing.key().equals(setting.key())) return;
        }
        settingsList.add(setting);
    }

    @Override
    public java.util.List<cn.sarskin.ChatSphere.api.AddonSetting> settings() {
        return java.util.List.copyOf(settingsList);
    }

    @Override
    public boolean registerPlayerBadge(PlayerBadge badge) {
        if (badge == null || badge.id() == null) return false;
        return AddonRegistry.addBadge(badge);
    }

    @Override
    public boolean registerMessageSurface(MessageSurface surface) {
        if (surface == null || surface.id() == null) return false;
        return AddonRegistry.addSurface(surface);
    }

    @Override
    public boolean registerMessageAction(MessageAction action) {
        if (action == null || action.id() == null) return false;
        return AddonRegistry.addAction(action);
    }

    @Override
    public boolean registerMessageListener(MessageListener listener) {
        if (listener == null) return false;
        return AddonRegistry.addListener(listener);
    }

    @Override
    public boolean registerVirtualParticipant(cn.sarskin.ChatSphere.api.VirtualParticipant participant) {
        if (participant == null || participant.id() == null) return false;
        return VirtualParticipants.register(participant);
    }

    @Override
    public void sendMessageAs(cn.sarskin.ChatSphere.api.VirtualParticipant participant,
                              String conversationId, net.minecraft.network.chat.Component content) {
        if (conversationId == null || conversationId.isEmpty() || content == null) return;
        AddonMessages.sendAs(participant, conversationId, content);
    }

    @Override
    public void sendMessage(String conversationId, net.minecraft.network.chat.Component content) {
        if (conversationId == null || conversationId.isEmpty() || content == null) return;
        AddonMessages.send(addonId.getPath(), conversationId, content);
    }

    @Override
    public java.util.List<cn.sarskin.ChatSphere.api.MessageView> recentMessages(
            String conversationId, int limit) {
        return AddonMessages.recent(conversationId, limit);
    }

    @Override
    public String currentConversation() {
        return AddonMessages.currentConversation();
    }

    @Override
    public void openConversation(String conversationId) {
        AddonMessages.open(conversationId);
    }

    @Override
    public boolean peerSupports(ResourceLocation other) {
        return PeerCapabilities.supports(other);
    }

    @Override
    public Path dataDirectory() {
        Path dir = PlatformPaths.configDir()
                .resolve(ModInfo.MODID).resolve("addons").resolve(addonId.getPath());
        try {
            Files.createDirectories(dir);
        } catch (Exception e) {
            logger.warn("Could not create data folder {}: {}", dir, e.getMessage());
        }
        return dir;
    }

    @Override
    public void notify(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.execute(() -> mc.gui.setOverlayMessage(message, false));
    }

    @Override
    public Logger logger() {
        return logger;
    }
}
