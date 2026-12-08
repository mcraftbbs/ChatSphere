package cn.sarskin.ChatSphere.client.background;

import cn.sarskin.ChatSphere.config.ModClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Draws the player's picture behind chat content. */
public final class ChatBackgroundRenderer {
    private ChatBackgroundRenderer() {}

    /** True when there is a picture to draw right now. */
    public static boolean active() {
        return ChatBackgroundImage.texture() != null;
    }

    /** Fills the given rect with the picture, cropped to cover it, then dims it. */
    public static void draw(GuiGraphics g, int x, int y, int w, int h, int originX, int originY) {
        ResourceLocation tex = ChatBackgroundImage.texture();
        if (tex == null || w <= 0 || h <= 0) return;
        int iw = ChatBackgroundImage.width();
        int ih = ChatBackgroundImage.height();
        if (iw <= 0 || ih <= 0) return;

        // Cover fit: scale so the picture fills the rect, then crop the overflow evenly
        double scale = Math.max((double) w / iw, (double) h / ih);
        int dw = (int) Math.round(iw * scale);
        int dh = (int) Math.round(ih * scale);
        int dx = x - (dw - w) / 2;
        int dy = y - (dh - h) / 2;

        // Clip so the overflow does not paint outside the rect; scissor is in window space
        g.enableScissor(originX + x, originY + y, originX + x + w, originY + y + h);
        g.blit(tex, dx, dy, 0, 0, dw, dh, dw, dh);
        g.disableScissor();

        int dim = Math.max(0, Math.min(100, ModClientConfig.CONFIG.chatBackgroundDim.get()));
        if (dim > 0) {
            g.fill(x, y, x + w, y + h, (dim * 255 / 100) << 24);
        }
    }

    /** Draws for a whole screen, using the window rect. */
    public static void drawScreen(GuiGraphics g, int w, int h) {
        draw(g, 0, 0, w, h, 0, 0);
    }
}
