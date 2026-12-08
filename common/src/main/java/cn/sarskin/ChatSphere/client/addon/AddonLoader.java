package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.api.ChatSphereAddon;
import cn.sarskin.ChatSphere.api.ChatSphereApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/** Finds and loads addons. */
public final class AddonLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChatSphere/Addons");

    private AddonLoader() {}

    private static boolean loaded;

    /** Loads every addon it can find. */
    public static void loadAll() {
        if (loaded) return;
        loaded = true;

        List<String> errors = new ArrayList<>();

        // ServiceLoader path: works with no mod loader cooperation
        try {
            for (ChatSphereAddon addon : ServiceLoader.load(ChatSphereAddon.class)) {
                AddonRegistry.register(addon);
            }
        } catch (Throwable t) {
            errors.add("ServiceLoader discovery failed: " + t);
        }

        // Entrypoint path: filled in by the loader specific initializer
        for (ChatSphereAddon addon : EntrypointAddons.collect()) {
            AddonRegistry.register(addon);
        }

        for (String e : errors) {
            AddonRegistry.markError(e);
        }

        LOGGER.info("ChatSphere API {} loaded {} addon(s)",
                ChatSphereApi.VERSION_STRING, AddonRegistry.addons().size());
    }

    /** Registers one addon directly, used for the bundled addon and for hand written integrations. */
    public static void register(ChatSphereAddon addon) {
        AddonRegistry.register(addon);
    }
}
