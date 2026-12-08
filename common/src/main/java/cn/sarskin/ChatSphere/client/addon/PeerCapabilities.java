package cn.sarskin.ChatSphere.client.addon;

import net.minecraft.resources.ResourceLocation;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Which addons the other side of the connection reported having. */
public final class PeerCapabilities {
    private PeerCapabilities() {}

    private static final Set<String> PEER = ConcurrentHashMap.newKeySet();

    public static boolean supports(ResourceLocation addonId) {
        return addonId != null && PEER.contains(addonId.toString());
    }

    /** Replaces the whole set; called when a server advertises its addons. */
    public static void update(Iterable<String> ids) {
        PEER.clear();
        for (String id : ids) {
            if (id != null && !id.isEmpty()) PEER.add(id);
        }
    }

    /** Drops everything, used on disconnect so a stale claim cannot leak into the next server. */
    public static void clear() {
        PEER.clear();
    }
}
