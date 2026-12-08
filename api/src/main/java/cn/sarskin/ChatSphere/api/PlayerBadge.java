package cn.sarskin.ChatSphere.api;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws a small marker beside a player name, such as a title or a friend marker.
 *
 * Width is asked for separately: the name row reserves room before anything is drawn, and the
 * layout holds whatever the badge turns out to render.
 */
public interface PlayerBadge {
    /** Unique id, also used to deduplicate registrations. */
    ResourceLocation id();

    /** True to draw before the name, false to draw after it. */
    default boolean beforeName() {
        return false;
    }

    /** Lower numbers sit further inside, closer to the name. */
    default int priority() {
        return 100;
    }

    /** Horizontal space this badge needs. Must match what render actually draws. */
    int width();

    /** Draws the badge with its top-left corner at the given point. */
    void render(GuiGraphics graphics, int x, int y);
}
