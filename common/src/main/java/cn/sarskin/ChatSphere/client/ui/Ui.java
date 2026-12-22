package cn.sarskin.ChatSphere.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

public final class Ui {
    private static final ResourceLocation CLOSE_ICON = ResourceLocation.fromNamespaceAndPath("chatsphere", "textures/gui/close_icon.png");
    private static final ResourceLocation ADD_ICON = ResourceLocation.fromNamespaceAndPath("chatsphere", "textures/gui/add_icon.png");
    /** Hover colour for the add glyph: bright and saturated so hover reads as more prominent. */
    private static final int ADD_ICON_HOVER = 0xFF66CCFF;

    /** Shared close glyph, centred in a box of the given size. */
    public static void drawCloseIcon(GuiGraphics g, int x, int y, int size) {
        int icon = 10;
        int offset = Math.max(0, (size - icon) / 2);
        g.blit(CLOSE_ICON, x + offset, y + offset, icon, icon, 0f, 0f, icon, icon, icon, icon);
    }

    /** Same glyph centred inside an arbitrary rect, for buttons that are not square. */
    public static void drawCloseIcon(GuiGraphics g, int x, int y, int w, int h) {
        int icon = 10;
        g.blit(CLOSE_ICON, x + (w - icon) / 2, y + (h - icon) / 2, icon, icon, 0f, 0f, icon, icon, icon, icon);
    }

    /** The close glyph texture, for callers that draw it into their own button surface. */
    public static ResourceLocation closeIcon() {
        return CLOSE_ICON;
    }

    /** Shared plus glyph, centred in a box of the given size, faint at rest and lit on hover. */
    public static void drawAddIcon(GuiGraphics g, int x, int y, int size, boolean hover) {
        drawAddIcon(g, x, y, size, size, hover);
    }

    /** Same glyph in an arbitrary rect, faint at rest and lit on hover. */
    public static void drawAddIcon(GuiGraphics g, int x, int y, int w, int h, boolean hover) {
        drawAddIconTinted(g, x, y, w, h, hover ? ADD_ICON_HOVER : Theme.textFaint());
    }

    /** Centred glyph multiplied by {@code color}; the texture is white. */
    public static void drawAddIconTinted(GuiGraphics g, int x, int y, int w, int h, int color) {
        int icon = 12;
        g.setColor(((color >> 16) & 0xFF) / 255f, ((color >> 8) & 0xFF) / 255f,
                (color & 0xFF) / 255f, ((color >>> 24) & 0xFF) / 255f);
        g.blit(ADD_ICON, x + (w - icon) / 2, y + (h - icon) / 2, icon, icon, 0f, 0f, icon, icon, icon, icon);
        g.setColor(1f, 1f, 1f, 1f);
    }

    /** The add glyph texture, for callers that draw it into their own button surface or tint it. */
    public static ResourceLocation addIcon() {
        return ADD_ICON;
    }
    private Ui() {}

    private static final Map<Integer, int[]> CORNER_ALPHA_CACHE = new HashMap<>();

    /** Rounded only along the bottom edge, for strips against a panel border. */
    public static void fillRoundedRectBottom(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        if (r <= 0 || Theme.cornerStyle() == 0 || h <= r) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        r = Math.min(r, Math.min(w, h) / 2);
        // Use the same four-corner path as bubbles, then square off the top edge again
        fillRoundedRect(g, x, y, w, h, r, color);
        g.fill(x, y, x + w, y + r, color);
    }

    public static final int CORNER_TL = 1;
    public static final int CORNER_TR = 2;
    public static final int CORNER_BL = 4;
    public static final int CORNER_BR = 8;
    public static final int CORNER_ALL = CORNER_TL | CORNER_TR | CORNER_BL | CORNER_BR;

    // Per-corner mask through the same atlas as bubbles; no overpainting.
    public static void fillRoundedRectCorners(GuiGraphics g, int x, int y, int w, int h, int r, int color, int corners) {
        if (Theme.cornerStyle() == 0 || r <= 0 || corners == CORNER_ALL) {
            fillRoundedRect(g, x, y, w, h, r, color);
            return;
        }
        if (UiRoundedAtlas.fillRoundedCorners(g, x, y, w, h, r, color, corners)) return;
        r = Math.min(r, Math.min(w, h) / 2);
        g.fill(x + r, y, x + w - r, y + h, color);
        g.fill(x, y + r, x + r, y + h - r, color);
        g.fill(x + w - r, y + r, x + w, y + h - r, color);
        int[] alphas = cornerAlphas(r);
        for (int dy = 0; dy < r; dy++) {
            cornerPixels(g, x, y, r, dy, alphas, color, true, true, (corners & CORNER_TL) != 0);
            cornerPixels(g, x + w, y, r, dy, alphas, color, false, true, (corners & CORNER_TR) != 0);
            cornerPixels(g, x, y + h, r, dy, alphas, color, true, false, (corners & CORNER_BL) != 0);
            cornerPixels(g, x + w, y + h, r, dy, alphas, color, false, false, (corners & CORNER_BR) != 0);
        }
    }

    private static void cornerPixels(GuiGraphics g, int edgeX, int edgeY, int r, int dy,
                                     int[] alphas, int color, boolean left, boolean top, boolean rounded) {
        int baseY = top ? edgeY + dy : edgeY - 1 - dy;
        for (int col = 0; col < r; col++) {
            int px = left ? edgeX + col : edgeX - 1 - col;
            int pxx = px + 1;
            int pyy = baseY + 1;
            if (!rounded) {
                g.fill(px, baseY, pxx, pyy, color);
                continue;
            }
            int a = alphas[dy * r + col];
            if (a == 0) continue;
            g.fill(px, baseY, pxx, pyy, (a << 24) | (color & 0x00FFFFFF));
        }
    }

    public static void fillRoundedRect(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        switch (Theme.cornerStyle()) {
            case 0:
                g.fill(x, y, x + w, y + h, color);
                return;
            case 1:
            case 3:
                fillPixelRounded(g, x, y, w, h, r, color);
                return;
            default:
                fillOriginalRounded(g, x, y, w, h, r, color);
        }
    }

    public static void fillBubbleRect(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        fillRoundedRect(g, x, y, w, h, r, color);
    }

    /** Vertical gradient bubble fill (custom theme feature); rounded corners preserved. */
    public static void fillBubbleGradient(GuiGraphics g, int x, int y, int w, int h, int r, int top, int bottom) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            g.fillGradient(x, y, x + w, y + h, top, bottom);
            return;
        }
        g.fillGradient(x + r, y + r, x + w - r, y + h - r,
                interpColor(top, bottom, (r + 0.5f) / h), interpColor(top, bottom, (h - r - 0.5f) / h));
        g.fillGradient(x + r, y, x + w - r, y + r, top, interpColor(top, bottom, (r - 0.5f) / h));
        g.fillGradient(x + r, y + h - r, x + w - r, y + h,
                interpColor(top, bottom, (h - r + 0.5f) / h), bottom);
        int sideTop = interpColor(top, bottom, (r + 0.5f) / h);
        int sideBot = interpColor(top, bottom, (h - r - 0.5f) / h);
        g.fillGradient(x, y + r, x + r, y + h - r, sideTop, sideBot);
        g.fillGradient(x + w - r, y + r, x + w, y + h - r, sideTop, sideBot);
        for (int dy = 0; dy < r; dy++) {
            int c = interpColor(top, bottom, (dy + 0.5f) / h);
            int dx = (int) Math.sqrt(r * r - dy * dy);
            int sy1 = y + r - dy - 1;
            g.fill(x + r - dx, sy1, x + r, sy1 + 1, c);
            g.fill(x + w - r, sy1, x + w - r + dx, sy1 + 1, c);
            int sy2 = y + h - r + dy;
            g.fill(x + r - dx, sy2, x + r, sy2 + 1, c);
            g.fill(x + w - r, sy2, x + w - r + dx, sy2 + 1, c);
        }
    }

    private static int interpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = (a >> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return ((int) (aa + (ba - aa) * t) << 24)
                | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8)
                | (int) (ab + (bb - ab) * t);
    }

    /** Rounded border tracing the fill's arc; atlas ring tiles with a per-pixel fallback. */
    public static void renderRoundedOutline(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        // Square corner style: sharp outline to match the sharp fill
        if (Theme.cornerStyle() == 0) {
            g.renderOutline(x, y, w, h, color);
            return;
        }
        if (UiRoundedAtlas.fillRoundedBorder(g, x, y, w, h, r, 1, color)) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        if (r <= 0) {
            g.renderOutline(x, y, w, h, color);
            return;
        }
        int bw = 1;
        int x1 = x + w, y1 = y + h;
        g.fill(x + r, y, x1 - r, y + bw, color);
        g.fill(x + r, y1 - bw, x1 - r, y1, color);
        g.fill(x, y + r, x + bw, y1 - r, color);
        g.fill(x1 - bw, y + r, x1, y1 - r, color);
        if (r <= bw) return;
        int colorA = color >>> 24;
        for (int dy = 0; dy < r; dy++) {
            double v = r - dy - 0.5;
            for (int col = 0; col < r; col++) {
                double dx = r - col - 0.5;
                double d = Math.sqrt(dx * dx + v * v);
                double outer = Math.max(0.0, Math.min(1.0, r + 0.5 - d));
                double inner = Math.max(0.0, Math.min(1.0, r - bw + 0.5 - d));
                int ring = (int) Math.round(255 * Math.max(0.0, outer - inner));
                if (ring == 0) continue;
                int a = (colorA * ring) / 255;
                if (a == 0) continue;
                int ac = (a << 24) | (color & 0x00FFFFFF);
                g.fill(x + col, y + dy, x + col + 1, y + dy + 1, ac);
                g.fill(x1 - 1 - col, y + dy, x1 - col, y + dy + 1, ac);
                g.fill(x + col, y1 - 1 - dy, x + col + 1, y1 - dy, ac);
                g.fill(x1 - 1 - col, y1 - 1 - dy, x1 - col, y1 - dy, ac);
            }
        }
    }

    // Per-corner outline, matching fillRoundedRectCorners.
    public static void renderRoundedOutlineCorners(GuiGraphics g, int x, int y, int w, int h, int r, int color, int corners) {
        if (Theme.cornerStyle() == 0 || corners == CORNER_ALL) {
            renderRoundedOutline(g, x, y, w, h, r, color);
            return;
        }
        if (UiRoundedAtlas.fillRoundedBorderCorners(g, x, y, w, h, r, 1, color, corners)) return;
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        if (r <= 0) {
            g.renderOutline(x, y, w, h, color);
            return;
        }
        int tl = (corners & CORNER_TL) != 0 ? r : 0;
        int tr = (corners & CORNER_TR) != 0 ? r : 0;
        int bl = (corners & CORNER_BL) != 0 ? r : 0;
        int br = (corners & CORNER_BR) != 0 ? r : 0;
        g.fill(x + tl, y, x + w - tr, y + 1, color);
        g.fill(x + bl, y + h - 1, x + w - br, y + h, color);
        g.fill(x, y + tl, x + 1, y + h - bl, color);
        g.fill(x + w - 1, y + tr, x + w, y + h - br, color);
        int colorA = color >>> 24;
        for (int dy = 0; dy < r; dy++) {
            double v = r - dy - 0.5;
            for (int col = 0; col < r; col++) {
                double dx = r - col - 0.5;
                double d = Math.sqrt(dx * dx + v * v);
                double outer = Math.max(0.0, Math.min(1.0, r + 0.5 - d));
                double inner = Math.max(0.0, Math.min(1.0, r - 1 + 0.5 - d));
                int ring = (int) Math.round(255 * Math.max(0.0, outer - inner));
                if (ring == 0) continue;
                int a = (colorA * ring) / 255;
                if (a == 0) continue;
                int ac = (a << 24) | (color & 0x00FFFFFF);
                if ((corners & CORNER_TL) != 0) g.fill(x + col, y + dy, x + col + 1, y + dy + 1, ac);
                if ((corners & CORNER_TR) != 0) g.fill(x + w - 1 - col, y + dy, x + w - col, y + dy + 1, ac);
                if ((corners & CORNER_BL) != 0) g.fill(x + col, y + h - 1 - dy, x + col + 1, y + h - dy, ac);
                if ((corners & CORNER_BR) != 0) g.fill(x + w - 1 - col, y + h - 1 - dy, x + w - col, y + h - dy, ac);
            }
        }
    }

    /** Cut rounded corners out of a blitted avatar texture (corner pixels filled with the given color). */
    public static void fillAvatarCorners(GuiGraphics g, int x, int y, int size, int r, int color) {
        fillCornersOutsideArc(g, x, y, size, size, r, color);
    }

    /** Paints only the pixels outside the corner arcs, so whatever was drawn inside reads rounded. */
    public static void fillCornersOutsideArc(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        if (g == null || w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) return;
        int baseAlpha = color >>> 24;
        if (baseAlpha == 0) return;
        int rgb = color & 0x00FFFFFF;
        int[] alphas = cornerAlphas(r);
        int x1 = x + w, y1 = y + h;
        for (int dy = 0; dy < r; dy++) {
            int topY = y + dy;
            int botY = y1 - 1 - dy;
            for (int col = 0; col < r; col++) {
                int outside = 255 - alphas[dy * r + col];
                if (outside <= 0) continue;
                int a = (baseAlpha * outside) / 255;
                if (a == 0) continue;
                int argb = (a << 24) | rgb;
                g.fill(x + col, topY, x + col + 1, topY + 1, argb);
                g.fill(x1 - 1 - col, topY, x1 - col, topY + 1, argb);
                g.fill(x + col, botY, x + col + 1, botY + 1, argb);
                g.fill(x1 - 1 - col, botY, x1 - col, botY + 1, argb);
            }
        }
    }

    public static void fillRoundedRectStyle(GuiGraphics g, int style, int x, int y, int w, int h, int r, int color) {
        switch (style) {
            case 0:
                g.fill(x, y, x + w, y + h, color);
                return;
            case 1:
            case 3:
                fillPixelRounded(g, x, y, w, h, r, color);
                return;
            default:
                fillOriginalRounded(g, x, y, w, h, r, color);
        }
    }

    private static void fillPixelRounded(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        if (UiRoundedAtlas.fillRounded(g, x, y, w, h, r, color)) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        int x1 = x + w;
        int y1 = y + h;
        g.fill(x + r, y + r, x1 - r, y1 - r, color);
        g.fill(x + r, y, x1 - r, y + r, color);
        g.fill(x + r, y1 - r, x1 - r, y1, color);
        g.fill(x, y + r, x + r, y1 - r, color);
        g.fill(x1 - r, y + r, x1, y1 - r, color);
        int[] alphas = cornerAlphas(r);
        int colorA = color >>> 24;
        for (int dy = 0; dy < r; dy++) {
            int topY = y + dy;
            int botY = y1 - 1 - dy;
            for (int col = 0; col < r; col++) {
                int a = (colorA * alphas[dy * r + col]) / 255;
                if (a == 0) continue;
                int ac = (a << 24) | (color & 0x00FFFFFF);
                g.fill(x + col, topY, x + col + 1, topY + 1, ac);
                g.fill(x1 - 1 - col, topY, x1 - col, topY + 1, ac);
                g.fill(x + col, botY, x + col + 1, botY + 1, ac);
                g.fill(x1 - 1 - col, botY, x1 - col, botY + 1, ac);
            }
        }
    }

    private static int[] cornerAlphas(int r) {
        int[] cached = CORNER_ALPHA_CACHE.get(r);
        if (cached != null) return cached;
        int[] table = new int[r * r];
        for (int dy = 0; dy < r; dy++) {
            double v = r - dy - 0.5;
            for (int col = 0; col < r; col++) {
                double dx = r - col - 0.5;
                double d = Math.sqrt(dx * dx + v * v);
                double a = Math.max(0.0, Math.min(1.0, r + 0.5 - d));
                table[dy * r + col] = (int) (255 * a);
            }
        }
        CORNER_ALPHA_CACHE.put(r, table);
        return table;
    }

    private static void fillOriginalRounded(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.fill(x + r, y + r, x + w - r, y + h - r, color);
        g.fill(x + r, y, x + w - r, y + r, color);
        g.fill(x + r, y + h - r, x + w - r, y + h, color);
        g.fill(x, y + r, x + r, y + h - r, color);
        g.fill(x + w - r, y + r, x + w, y + h - r, color);
        for (int dy = 0; dy < r; dy++) {
            int dx = (int) Math.sqrt(r * r - dy * dy);
            int sy1 = y + r - dy - 1;
            g.fill(x + r - dx, sy1, x + r, sy1 + 1, color);
            g.fill(x + w - r, sy1, x + w - r + dx, sy1 + 1, color);
            int sy2 = y + h - r + dy;
            g.fill(x + r - dx, sy2, x + r, sy2 + 1, color);
            g.fill(x + w - r, sy2, x + w - r + dx, sy2 + 1, color);
        }
    }

    /** Multiply the alpha channel by [0..1] opacity; unchanged when fully opaque/transparent. */
    public static int withOpacity(int color, float opacity) {
        if (opacity <= 0f) return color & 0x00FFFFFF;
        if (opacity >= 1f) return color;
        int alpha = Math.round(((color >>> 24) & 0xFF) * opacity);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** True when the color has any visible alpha (skip fully transparent draws). */
    public static boolean visible(int color) {
        return (color >>> 24) != 0;
    }

    /** True when (px, py) is inside the rounded rect, matching the visual corner shape. */
    public static boolean containsRounded(int x, int y, int w, int h, int r, int px, int py) {
        if (px < x || px >= x + w || py < y || py >= y + h) return false;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) return true;
        if (px >= x + r && px < x + w - r) return true;
        if (py >= y + r && py < y + h - r) return true;
        int row = py - y;
        int edgeRow = Math.min(row, h - 1 - row);
        int edgeInset = edgeRow >= r ? 0 : cornerInset(r, edgeRow);
        return px >= x + edgeInset && px < x + w - edgeInset;
    }

    /** Runs draw clipped to the rounded rect (middle band + per-row corner scissor bands). */
    public static void withRoundedClip(GuiGraphics g, int x, int y, int w, int h, int r, Runnable draw) {
        if (g == null || draw == null || w <= 0 || h <= 0) return;
        // Square corner style: plain rectangular clip
        if (Theme.cornerStyle() == 0) {
            g.enableScissor(x, y, x + w, y + h);
            try {
                draw.run();
            } finally {
                g.disableScissor();
            }
            return;
        }
        withRoundedClipAlways(g, x, y, w, h, r, draw);
    }

    /** Same as {@link #withRoundedClip} but rounded even in the square corner style. */
    public static void withRoundedClipAlways(GuiGraphics g, int x, int y, int w, int h, int r, Runnable draw) {
        if (g == null || draw == null || w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            g.enableScissor(x, y, x + w, y + h);
            try {
                draw.run();
            } finally {
                g.disableScissor();
            }
            return;
        }
        int middleTop = y + r;
        int middleBottom = y + h - r;
        if (middleBottom > middleTop) {
            drawClippedBand(g, x, middleTop, x + w, middleBottom, draw);
        }
        for (int row = 0; row < r; row++) {
            int inset = cornerInset(r, row);
            drawClippedBand(g, x + inset, y + row, x + w - inset, y + row + 1, draw);
            drawClippedBand(g, x + inset, y + h - row - 1, x + w - inset, y + h - row, draw);
        }
    }

    private static void drawClippedBand(GuiGraphics g, int left, int top, int right, int bottom, Runnable draw) {
        if (right <= left || bottom <= top) return;
        g.enableScissor(left, top, right, bottom);
        try {
            draw.run();
        } finally {
            g.disableScissor();
        }
    }

    /** Horizontal inset (px) of the arc at a given corner row; same geometry as cornerAlphas. */
    public static int cornerInset(int radius, int row) {
        double centerDistance = radius - row - 0.5D;
        double horizontal = Math.sqrt(Math.max(0.0D, radius * radius - centerDistance * centerDistance));
        return Math.max(0, radius - (int) Math.floor(horizontal));
    }
}
