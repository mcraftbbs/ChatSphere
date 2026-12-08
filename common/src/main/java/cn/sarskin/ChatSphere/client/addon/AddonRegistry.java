package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.api.AddonContext;
import cn.sarskin.ChatSphere.api.ChatSphereAddon;
import cn.sarskin.ChatSphere.api.MessageAction;
import cn.sarskin.ChatSphere.api.MessageSurface;
import cn.sarskin.ChatSphere.api.PlayerBadge;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps every registered addon contribution in one place. */
public final class AddonRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChatSphere/Addons");

    private static final List<LoadedAddon> ADDONS = new CopyOnWriteArrayList<>();
    private static final List<PlayerBadge> BADGES = new CopyOnWriteArrayList<>();
    private static final List<MessageSurface> SURFACES = new CopyOnWriteArrayList<>();
    private static final List<MessageAction> ACTIONS = new CopyOnWriteArrayList<>();
    private static final List<cn.sarskin.ChatSphere.api.MessageListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final List<String> LOAD_ERRORS = new CopyOnWriteArrayList<>();
    /** Addons that threw, so the log is not flooded every frame. */
    private static final Map<String, Boolean> REPORTED = new ConcurrentHashMap<>();
    /** A listener slower than this on the client thread is worth a warning. */
    private static final long SLOW_LISTENER_MS = 20;

    private AddonRegistry() {}

    /** One addon plus the context handed to it. */
    public record LoadedAddon(ChatSphereAddon addon, AddonContextImpl context) {}

    /** The addons that loaded, for the addon list screen. */
    public static List<LoadedAddon> addons() {
        return List.copyOf(ADDONS);
    }

    /** Problems hit during discovery, shown to the player so a broken addon is visible. */
    public static List<String> loadErrors() {
        return List.copyOf(LOAD_ERRORS);
    }

    public static void markError(String message) {
        LOAD_ERRORS.add(message);
        LOGGER.warn(message);
    }

    /** Registers an addon and runs its initializer. Safe to call twice; the second call is ignored. */
    public static void register(ChatSphereAddon addon) {
        if (addon == null) return;
        ResourceLocation id;
        try {
            id = addon.id();
        } catch (Throwable t) {
            markError("Addon refused: id() threw " + t);
            return;
        }
        if (id == null) {
            markError("Addon refused: id() returned null");
            return;
        }
        for (LoadedAddon existing : ADDONS) {
            if (existing.addon().id().equals(id)) {
                LOGGER.info("Addon {} already registered, skipping", id);
                return;
            }
        }
        AddonContextImpl ctx = new AddonContextImpl(id);
        try {
            addon.onInitialize(ctx);
        } catch (Throwable t) {
            markError("Addon " + id + " failed in onInitialize: " + t);
            return;
        }
        ADDONS.add(new LoadedAddon(addon, ctx));
        LOGGER.info("Addon loaded: {} ({})", id, addon.displayName());
    }

    /** Tells every addon the player left the world. */
    public static void shutdownAll() {
        for (LoadedAddon a : ADDONS) {
            try {
                a.addon().onShutdown();
            } catch (Throwable t) {
                LOGGER.warn("Addon {} threw in onShutdown: {}", a.addon().id(), t.toString());
            }
        }
        ADDONS.clear();
        BADGES.clear();
        SURFACES.clear();
        ACTIONS.clear();
        LISTENERS.clear();
        REPORTED.clear();
        // Static state here outlives a world, so it is dropped with the rest
        VirtualParticipants.clear();
    }

    /** Badges ordered the way the name row draws them. */
    public static List<PlayerBadge> badgesFor(boolean beforeName) {
        List<PlayerBadge> out = new ArrayList<>();
        for (PlayerBadge b : BADGES) {
            try {
                if (b.beforeName() == beforeName) out.add(b);
            } catch (Throwable t) {
                reportOnce(b, t);
            }
        }
        out.sort(Comparator.comparingInt(b -> {
            try {
                return b.priority();
            } catch (Throwable t) {
                return 1000;
            }
        }));
        return out;
    }

    public static List<MessageSurface> surfaces() {
        return List.copyOf(SURFACES);
    }

    public static List<MessageAction> actions() {
        return List.copyOf(ACTIONS);
    }

    /** Records a throwing addon once, so a bug does not spam the log. */
    public static void reportOnce(Object who, Throwable t) {
        String key = who.getClass().getName();
        if (REPORTED.putIfAbsent(key, Boolean.TRUE) == null) {
            LOGGER.warn("Addon contribution {} threw, dropping it: {}", key, t.toString());
        }
    }

    // Registration entry points used by AddonContextImpl

    static boolean addBadge(PlayerBadge badge) {
        for (PlayerBadge b : BADGES) {
            if (b.id().equals(badge.id())) return false;
        }
        return BADGES.add(badge);
    }

    static boolean addSurface(MessageSurface surface) {
        for (MessageSurface s : SURFACES) {
            if (s.id().equals(surface.id())) return false;
        }
        return SURFACES.add(surface);
    }

    static boolean addAction(MessageAction action) {
        for (MessageAction a : ACTIONS) {
            if (a.id().equals(action.id())) return false;
        }
        return ACTIONS.add(action);
    }

    static boolean addListener(cn.sarskin.ChatSphere.api.MessageListener listener) {
        return LISTENERS.add(listener);
    }

    /** Listeners ordered by priority, called for each arriving message. */
    public static List<cn.sarskin.ChatSphere.api.MessageListener> listeners() {
        List<cn.sarskin.ChatSphere.api.MessageListener> out = new ArrayList<>(LISTENERS);
        out.sort(Comparator.comparingInt(l -> {
            try {
                return l.priority();
            } catch (Throwable t) {
                return 1000;
            }
        }));
        return out;
    }

    /** Hands one arriving message to every listener. */
    public static void fireMessage(cn.sarskin.ChatSphere.client.ChatMessageData message) {
        if (LISTENERS.isEmpty()) return;
        cn.sarskin.ChatSphere.api.MessageView view = new MessageViewImpl(message);
        for (cn.sarskin.ChatSphere.api.MessageListener listener : listeners()) {
            // Listeners run on the client thread, so a slow one freezes the game. Timing them makes
            // that visible in the log instead of showing up as unexplained stalls.
            long start = System.nanoTime();
            try {
                listener.onMessage(view);
            } catch (Throwable t) {
                reportOnce(listener, t);
            }
            long ms = (System.nanoTime() - start) / 1_000_000L;
            if (ms > SLOW_LISTENER_MS) {
                LOGGER.warn("Listener took {} ms on the client thread, move the work to a worker: {}",
                        ms, listener.getClass().getName());
            }
        }
    }

    /** True when no addon registered anything; lets callers skip the whole path. */
    public static boolean empty() {
        return BADGES.isEmpty() && SURFACES.isEmpty() && ACTIONS.isEmpty() && LISTENERS.isEmpty();
    }

    /** Small helper so callers can log without importing the logger. */
    static void log(Component message) {
        LOGGER.info(message.getString());
    }
}
