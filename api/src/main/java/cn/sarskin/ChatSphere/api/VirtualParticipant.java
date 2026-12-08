package cn.sarskin.ChatSphere.api;

import net.minecraft.resources.ResourceLocation;

/**
 * Lets something that is not a player speak in chat with a face and a name.
 *
 * Register one and its messages show a portrait instead of the local player's skin. It is only a
 * label plus a portrait, no player is invented for it, and the server stays unaware.
 */
public interface VirtualParticipant {
    /** Stable id, used to match a message back to the participant that sent it. */
    ResourceLocation id();

    /** Name shown in the chat row. */
    String displayName();

    /**
     * Portrait texture, or null to fall back to the initial letter.
     *
     * Expected to be a 64x64 image laid out like a player skin: the renderer reads the head area at
     * (8, 8) with a size of 8x8, the same region a skin uses for the face.
     */
    ResourceLocation portrait();

    /** Optional colour for the name, as 0xRRGGBB; 0 means use the theme colour. */
    default int nameColor() {
        return 0;
    }

    /** Optional short label drawn after the name, such as a role or a model name. */
    default String tag() {
        return "";
    }

    /**
     * Conversations this participant belongs to, so it shows up in the member list like anyone else.
     *
     * An empty list means it is not a member anywhere and only appears when it speaks.
     */
    default java.util.List<String> conversations() {
        return java.util.List.of();
    }
}
