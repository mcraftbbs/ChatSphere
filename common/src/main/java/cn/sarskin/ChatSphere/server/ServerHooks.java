package cn.sarskin.ChatSphere.server;

import cn.sarskin.ChatSphere.config.ModServerConfig;
import cn.sarskin.ChatSphere.network.ClientboundConfigSyncPayload;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Shared server lifecycle hooks used by both the NeoForge and Fabric platforms. */
public final class ServerHooks {
    private ServerHooks() {}

    public static void onPlayerJoin(ServerPlayer sp) {
        ModServerChannels msc = ModServerChannels.getInstance(sp.server);
        // Send caps first so the client trims history with them.
        sp.connection.send(new ClientboundCustomPayloadPacket(
                new ClientboundConfigSyncPayload(ModServerConfig.snapshot())));
        msc.onPlayerJoined(sp);
        msc.sendToPlayer(sp);
        msc.sendMessagesToPlayer(sp);
        ModVoiceStorage vs = ModVoiceStorage.getInstance(sp.server);
        vs.deliverToPlayer(sp, msc);
        ModServerEmoji.getInstance(sp.server).syncTo(sp);
        ModServerImages.getInstance(sp.server).sweep();
    }

    public static void onServerStarted(MinecraftServer server) {
        ModServerImages.getInstance(server).sweep();
    }

    public static void onServerStopping(MinecraftServer server) {
        ModServerChannels msc = ModServerChannels.getInstance(server);
        msc.flush();
        ModServerChannels.removeServer(server);
        ModVoiceStorage.removeServer(server);
        ModServerEmoji.removeServer(server);
        ModServerImages.removeServer(server);
        if (ModServerConfig.CONFIG.discordEnabled.get()) {
            try {
                DiscordBridge.removeServer(server);
            } catch (LinkageError ignored) {
                // Discord is optional; a missing client must not crash shutdown
            }
        }
    }
}
