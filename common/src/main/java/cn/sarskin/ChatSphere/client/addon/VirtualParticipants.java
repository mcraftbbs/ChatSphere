package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.api.VirtualParticipant;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps the participants addons registered; the mapping is client side, the server never sees an identity. */
public final class VirtualParticipants {
    private VirtualParticipants() {}

    private static final Map<ResourceLocation, VirtualParticipant> BY_ID = new ConcurrentHashMap<>();
    /** Message id -> participant id, filled when an addon sends as a participant. */
    private static final Map<UUID, ResourceLocation> BY_MESSAGE = new ConcurrentHashMap<>();
    /** Kept small so a long session cannot grow it without bound. */
    private static final List<UUID> ORDER = new CopyOnWriteArrayList<>();
    private static final int MAX_TRACKED = 512;

    public static boolean register(VirtualParticipant participant) {
        if (participant == null || participant.id() == null) return false;
        return BY_ID.putIfAbsent(participant.id(), participant) == null;
    }

    public static VirtualParticipant byId(ResourceLocation id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static List<VirtualParticipant> all() {
        return List.copyOf(BY_ID.values());
    }

    /** Finds the participant that sent a message, or null for a normal player message. */
    public static VirtualParticipant forMessage(UUID messageId) {
        if (messageId == null) return null;
        ResourceLocation id = BY_MESSAGE.get(messageId);
        return id == null ? null : BY_ID.get(id);
    }

    /** Participants that declared membership of a conversation, for the member list. */
    public static List<VirtualParticipant> membersOf(String conversationId) {
        if (conversationId == null || conversationId.isEmpty()) return List.of();
        List<VirtualParticipant> out = new java.util.ArrayList<>();
        for (VirtualParticipant p : BY_ID.values()) {
            try {
                if (p.conversations().contains(conversationId)) out.add(p);
            } catch (Exception ignored) {
                // A throwing addon must not break the member list
            }
        }
        return out;
    }

    /** Records that a message now belongs to a participant. */
    public static void bind(UUID messageId, ResourceLocation participantId) {
        if (messageId == null || participantId == null) return;
        BY_MESSAGE.put(messageId, participantId);
        ORDER.add(messageId);
        while (ORDER.size() > MAX_TRACKED) {
            UUID old = ORDER.remove(0);
            BY_MESSAGE.remove(old);
        }
    }

    public static void clear() {
        BY_ID.clear();
        BY_MESSAGE.clear();
        ORDER.clear();
    }
}
