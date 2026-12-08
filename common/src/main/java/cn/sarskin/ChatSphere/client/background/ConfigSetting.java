package cn.sarskin.ChatSphere.client.background;

import cn.sarskin.ChatSphere.api.AddonSetting;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Bridges a client config value to a setting shown in the addon centre. */
class ConfigSetting implements AddonSetting {
    private final String key;
    private final String labelKey;
    private final String descriptionKey;
    private final Type type;
    private final Supplier<String> getter;
    private final Consumer<String> setter;

    ConfigSetting(String key, String labelKey, String descriptionKey, Type type,
                  Supplier<String> getter, Consumer<String> setter) {
        this.key = key;
        this.labelKey = labelKey;
        this.descriptionKey = descriptionKey;
        this.type = type;
        this.getter = getter;
        this.setter = setter;
    }

    @Override
    public String key() {
        return key;
    }

    @Override
    public Component labelComponent() {
        return Component.translatable(labelKey);
    }

    @Override
    public String label() {
        return labelKey;
    }

    @Override
    public Component descriptionComponent() {
        return descriptionKey == null || descriptionKey.isEmpty()
                ? Component.empty()
                : Component.translatable(descriptionKey);
    }

    @Override
    public String description() {
        return descriptionKey;
    }

    @Override
    public Type type() {
        return type;
    }

    @Override
    public String value() {
        return getter.get();
    }

    @Override
    public boolean setValue(String value) {
        String text = value == null ? "" : value;
        if (type == Type.INTEGER) {
            if (text.isBlank()) return false;
            try {
                Integer.parseInt(text.trim());
            } catch (NumberFormatException e) {
                return false;
            }
        }
        if (type == Type.BOOLEAN && !text.isBlank()
                && !text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false")) {
            return false;
        }
        setter.accept(text);
        return true;
    }
}
