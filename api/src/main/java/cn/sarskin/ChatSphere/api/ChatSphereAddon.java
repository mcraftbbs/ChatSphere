package cn.sarskin.ChatSphere.api;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Implement this and the mod picks the addon up at startup.
 *
 * Declare the implementation under the entrypoint key in your mod metadata, or list it in
 * META-INF/services. Every method has a default, so adding a new one later never breaks a compiled
 * addon.
 */
public interface ChatSphereAddon {
    /** Unique id of this addon, used in logs and in the addon list. */
    ResourceLocation id();

    /**
     * Human readable name shown in the addon list.
     *
     * Return a translatable component keyed into this addon's own language file, so the name
     * follows the player's locale instead of staying in one language.
     */
    default Component name() {
        return Component.literal(displayName());
    }

    /** Plain fallback name, used when {@link #name()} is not overridden. */
    default String displayName() {
        return id().toString();
    }

    /** Called once during client startup. Registrations belong here. */
    default void onInitialize(AddonContext context) {}

    /** Called when the player leaves a world, so addon state can be dropped. */
    default void onShutdown() {}
}
