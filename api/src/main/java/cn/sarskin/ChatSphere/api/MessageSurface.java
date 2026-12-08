package cn.sarskin.ChatSphere.api;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws extra content underneath a chat message, such as a translation or a sticker reply.
 *
 * Height is asked for before drawing, and that is what keeps scrolling and hit tests correct. Return
 * the exact height you will occupy, or the transcript jumps as messages pass.
 *
 * Called every frame for every visible message. Do not block, touch files or the network, or
 * allocate heavily.
 */
public interface MessageSurface {
    /** Unique id, used to deduplicate registrations. */
    ResourceLocation id();

    /** Lower numbers draw first, so a later surface can sit under an earlier one. */
    default int priority() {
        return 100;
    }

    /** True when this surface has something to show for the given message. */
    boolean applies(MessageView message);

    /** Extra height in pixels, or 0 for none. Must match what render actually uses. */
    int height(MessageView message, int availableWidth);

    /** Draws the extra content; the rect is the area reserved by height. */
    void render(GuiGraphics graphics, MessageView message, int x, int y, int width, int height);
}
