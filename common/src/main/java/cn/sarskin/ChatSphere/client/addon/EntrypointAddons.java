package cn.sarskin.ChatSphere.client.addon;

import cn.sarskin.ChatSphere.api.ChatSphereAddon;
import cn.sarskin.ChatSphere.api.ChatSphereApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Collects addons declared through a mod loader entrypoint. */
final class EntrypointAddons {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChatSphere/AddonEntrypoints");

    private EntrypointAddons() {}

    /** Every addon instance the loader reports, or an empty list when neither loader applies. */
    static List<ChatSphereAddon> collect() {
        List<ChatSphereAddon> out = new ArrayList<>();
        // Fabric: FabricLoader.getInstance().getEntrypointContainers(key, type)
        collectFabric(out);
        // NeoForge: the loader specific initializer registers addons through AddonLoader instead
        return out;
    }

    private static void collectFabric(List<ChatSphereAddon> out) {
        try {
            Class<?> loaderClass = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object loader = loaderClass.getMethod("getInstance").invoke(null);
            Method getContainers = loaderClass.getMethod("getEntrypointContainers",
                    String.class, Class.class);
            Object containers = getContainers.invoke(loader, ChatSphereApi.ENTRYPOINT_KEY,
                    ChatSphereAddon.class);
            if (!(containers instanceof Iterable<?> iterable)) return;

            for (Object container : iterable) {
                try {
                    Method getEntrypoint = container.getClass().getMethod("getEntrypoint");
                    Object instance = getEntrypoint.invoke(container);
                    if (instance instanceof ChatSphereAddon addon) {
                        out.add(addon);
                    }
                } catch (Throwable t) {
                    AddonRegistry.markError("Entrypoint could not be read: " + t);
                }
            }
        } catch (ClassNotFoundException e) {
            // Not on Fabric, expected on NeoForge
        } catch (Throwable t) {
            LOGGER.warn("Fabric entrypoint discovery failed: {}", t.toString());
        }
    }
}
