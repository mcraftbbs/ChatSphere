package cn.sarskin.ChatSphere.client.background;

import cn.sarskin.ChatSphere.api.AddonContext;
import cn.sarskin.ChatSphere.api.AddonSetting;
import cn.sarskin.ChatSphere.api.ChatSphereAddon;
import cn.sarskin.ChatSphere.config.ModClientConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** The bundled addon that provides custom chat backgrounds. */
public final class BackgroundAddon implements ChatSphereAddon {
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath("chatsphere", "background");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public Component name() {
        return Component.translatable("addon.chatsphere.background.name");
    }

    @Override
    public String displayName() {
        return "Chat Background";
    }

    @Override
    public void onInitialize(AddonContext context) {
        context.registerSetting(new ConfigSetting("backgroundEnabled",
                "addon.chatsphere.background.enabled",
                "addon.chatsphere.background.enabled.desc",
                AddonSetting.Type.BOOLEAN,
                () -> String.valueOf(ModClientConfig.CONFIG.chatBackgroundEnabled.get()),
                v -> ModClientConfig.CONFIG.chatBackgroundEnabled.set(Boolean.parseBoolean(v))));
        context.registerSetting(new ConfigSetting("backgroundDim",
                "addon.chatsphere.background.dim",
                "addon.chatsphere.background.dim.desc",
                AddonSetting.Type.INTEGER,
                () -> String.valueOf(ModClientConfig.CONFIG.chatBackgroundDim.get()),
                v -> ModClientConfig.CONFIG.chatBackgroundDim.set(parseInt(v, 45))));
        context.registerSetting(new ConfigSetting("backgroundFile",
                "addon.chatsphere.background.file",
                "addon.chatsphere.background.file.desc",
                AddonSetting.Type.TEXT,
                () -> ModClientConfig.CONFIG.chatBackgroundPath.get(),
                v -> ModClientConfig.CONFIG.chatBackgroundPath.set(v)));
        // The picker is a screen of its own, so the centre row just opens it
        context.registerSetting(new ConfigSetting("backgroundPick",
                "addon.chatsphere.background.pick",
                "addon.chatsphere.background.pick.desc",
                AddonSetting.Type.ACTION,
                () -> "",
                v -> {}) {
            @Override
            public void runAction() {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (mc != null) {
                    mc.setScreen(new cn.sarskin.ChatSphere.client.screen.ChatBackgroundScreen(mc.screen));
                }
            }
        });

        context.logger().info("Chat background addon ready, pictures go in {}",
                ChatBackgroundImage.directory());
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
