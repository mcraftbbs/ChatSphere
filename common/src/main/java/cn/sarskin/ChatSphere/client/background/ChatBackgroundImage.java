package cn.sarskin.ChatSphere.client.background;

import cn.sarskin.ChatSphere.ModInfo;
import cn.sarskin.ChatSphere.config.ModClientConfig;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/** The player's chat background picture, loaded once and kept as a texture. */
public final class ChatBackgroundImage {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChatSphere/Background");

    /** Longest side kept when loading, so a 4K photo does not eat a hundred megabytes. */
    private static final int MAX_SIDE = 1920;

    private static final ResourceLocation TEXTURE_ID =
            ResourceLocation.fromNamespaceAndPath(ModInfo.MODID, "chat_background");

    /** Current picture, or null when nothing is set or the file is gone. */
    private static volatile Loaded current;
    /** File name the loaded texture came from, so a reload is skipped when it has not changed. */
    private static volatile String loadedName;
    private static final AtomicReference<Thread> loader = new AtomicReference<>();

    private ChatBackgroundImage() {}

    private record Loaded(ResourceLocation texture, int width, int height) {}

    /** Folder the player drops pictures into. */
    public static Path directory() {
        return cn.sarskin.ChatSphere.platform.PlatformPaths.configDir()
                .resolve(ModInfo.MODID).resolve("backgrounds");
    }

    /** Every readable picture in the folder, sorted by name. */
    public static List<String> listAvailable() {
        List<String> out = new ArrayList<>();
        Path dir = directory();
        try {
            Files.createDirectories(dir);
            try (var stream = Files.list(dir)) {
                stream.filter(Files::isRegularFile)
                        .map(p -> p.getFileName().toString())
                        .filter(ChatBackgroundImage::isImageName)
                        .sorted()
                        .forEach(out::add);
            }
        } catch (Exception e) {
            LOGGER.warn("Could not list backgrounds in {}: {}", dir, e.getMessage());
        }
        return out;
    }

    private static boolean isImageName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")
                || n.endsWith(".gif") || n.endsWith(".bmp");
    }

    /** Picks the next picture in the folder, wrapping around. Returns the new file name. */
    public static String cycle() {
        List<String> files = listAvailable();
        if (files.isEmpty()) {
            ModClientConfig.CONFIG.chatBackgroundPath.set("");
            ModClientConfig.CONFIG.chatBackgroundEnabled.set(false);
            release();
            return "";
        }
        String cur = ModClientConfig.CONFIG.chatBackgroundPath.get();
        int idx = files.indexOf(cur);
        String next = files.get((idx + 1) % files.size());
        ModClientConfig.CONFIG.chatBackgroundPath.set(next);
        ModClientConfig.CONFIG.chatBackgroundEnabled.set(true);
        loadNow(next);
        return next;
    }

    /** Turns the picture off without forgetting which file was chosen. */
    public static void disable() {
        ModClientConfig.CONFIG.chatBackgroundEnabled.set(false);
        release();
    }

    /** Turns it back on if a file is still selected. */
    public static void enable() {
        String name = ModClientConfig.CONFIG.chatBackgroundPath.get();
        if (name.isEmpty()) return;
        ModClientConfig.CONFIG.chatBackgroundEnabled.set(true);
        loadNow(name);
    }

    /** The texture to draw, or null when there is nothing to draw. */
    public static ResourceLocation texture() {
        if (!ModClientConfig.CONFIG.chatBackgroundEnabled.get()) return null;
        Loaded l = current;
        return l == null ? null : l.texture();
    }

    public static int width() {
        Loaded l = current;
        return l == null ? 0 : l.width();
    }

    public static int height() {
        Loaded l = current;
        return l == null ? 0 : l.height();
    }

    /** True when a picture is selected but its texture is not ready yet. */
    public static boolean pending() {
        return ModClientConfig.CONFIG.chatBackgroundEnabled.get()
                && !ModClientConfig.CONFIG.chatBackgroundPath.get().isEmpty()
                && current == null;
    }

    /** Loads the selected file if it is not loaded yet. */
    public static void ensureLoaded() {
        String want = ModClientConfig.CONFIG.chatBackgroundPath.get();
        if (!ModClientConfig.CONFIG.chatBackgroundEnabled.get() || want.isEmpty()) {
            if (current != null) release();
            return;
        }
        if (current != null && want.equals(loadedName)) return;
        if (loader.get() != null) return;

        Thread t = new Thread(() -> {
            try {
                decode(want);
            } finally {
                loader.set(null);
            }
        }, "ChatSphere-Background-Load");
        t.setDaemon(true);
        if (loader.compareAndSet(null, t)) {
            release();
            t.start();
        }
    }

    /** Loads synchronously; used right after the player cycles to a new file. */
    private static void loadNow(String name) {
        release();
        decode(name);
    }

    private static void decode(String fileName) {
        Path file = directory().resolve(fileName);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("Background file missing: {}", file);
            return;
        }
        try (InputStream in = Files.newInputStream(file)) {
            BufferedImage src = ImageIO.read(in);
            if (src == null) {
                LOGGER.warn("Background is not a readable image: {}", fileName);
                return;
            }
            BufferedImage scaled = scaleToFit(src, MAX_SIDE);
            NativeImage img = toNative(scaled);
            // Registration must happen on the render thread; TextureManager is not thread safe
            Minecraft.getInstance().execute(() -> register(img, scaled.getWidth(), scaled.getHeight(), fileName));
        } catch (Exception e) {
            LOGGER.warn("Could not read background {}: {}", fileName, e.getMessage());
        }
    }

    private static void register(NativeImage img, int w, int h, String fileName) {
        try {
            Minecraft mc = Minecraft.getInstance();
            DynamicTexture tex = new DynamicTexture(img);
            mc.getTextureManager().register(TEXTURE_ID, tex);
            current = new Loaded(TEXTURE_ID, w, h);
            loadedName = fileName;
            LOGGER.info("Chat background ready: {} ({}x{})", fileName, w, h);
        } catch (Exception e) {
            LOGGER.warn("Could not register background texture: {}", e.getMessage());
        }
    }

    private static void release() {
        current = null;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) mc.getTextureManager().release(TEXTURE_ID);
        } catch (Exception ignored) {
        }
    }

    /** Keeps the aspect ratio, shrinking only when the picture is larger than the cap. */
    private static BufferedImage scaleToFit(BufferedImage src, int maxSide) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxSide) return src;
        double s = (double) maxSide / longest;
        int nw = Math.max(1, (int) Math.round(w * s));
        int nh = Math.max(1, (int) Math.round(h * s));
        BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        var g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, nw, nh, null);
        g.dispose();
        return out;
    }

    /** Converts to the image type the game uploads. */
    private static NativeImage toNative(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                img.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        return img;
    }
}
