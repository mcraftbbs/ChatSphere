package cn.sarskin.ChatSphere.api;

import net.minecraft.network.chat.Component;

/**
 * Declares one field for the addon centre to draw and edit.
 *
 * You describe the field, the mod draws it. Values are plain strings: one set of controls covers
 * text, numbers and toggles.
 */
public interface AddonSetting {
    /** Stable key, also what the value is stored under. */
    String key();

    /**
     * Label shown on the row.
     *
     * Override it to return a translatable component if the label should follow the player's
     * language.
     */
    default Component labelComponent() {
        return Component.literal(label());
    }

    /** Plain label, the fallback when {@link #labelComponent()} is not overridden. */
    default String label() {
        return key();
    }

    /** Explanation shown under the label. Override this for a translatable one. */
    default Component descriptionComponent() {
        String text = description();
        return text == null || text.isEmpty() ? Component.empty() : Component.literal(text);
    }

    /** Plain explanation, the fallback for {@link #descriptionComponent()}. */
    default String description() {
        return "";
    }

    /** How the row is drawn. */
    Type type();

    /** Current value as text. */
    String value();

    /**
     * Stores a new value, called when the player edits the field or flips the toggle.
     *
     * Return false to refuse it and keep the previous value. That is how a field rejects input it
     * could not parse later.
     */
    default boolean setValue(String value) {
        return true;
    }

    /** Hides characters on the row, for keys and tokens. Display only, value() stays readable. */
    default boolean secret() {
        return false;
    }

    /**
     * Runs this setting's own action, for a row that behaves as a button rather than a value field.
     *
     * The host draws a button and calls this on click. An addon uses it to open its own editor, so a
     * feature can keep a full screen and still be reachable from the addon centre.
     */
    default void runAction() {}

    enum Type {
        /** Free text. */
        TEXT,
        /** On or off, stored as "true" or "false". */
        BOOLEAN,
        /** Whole number. */
        INTEGER,
        /** A button; the row calls runAction instead of editing a value. */
        ACTION
    }
}
