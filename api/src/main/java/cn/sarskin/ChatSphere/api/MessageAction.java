package cn.sarskin.ChatSphere.api;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Adds an entry to the message right-click menu.
 *
 * The label is asked for at click time so an addon can show different wording per message.
 */
public interface MessageAction {
    /** Unique id, used to deduplicate registrations. */
    ResourceLocation id();

    /** Lower numbers appear higher in the menu. */
    default int priority() {
        return 100;
    }

    /** True when this action applies to the message. */
    boolean applies(MessageView message);

    /** Text shown in the menu. */
    Component label(MessageView message);

    /** Runs when the player picks this entry. */
    void run(MessageView message);
}
