package cn.sarskin.ChatSphere.client.ui;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;

import java.util.ArrayList;
import java.util.List;

/** A vertical scrolling window over a column of widgets. */
public final class ScrollArea {
    private final List<AbstractWidget> widgets = new ArrayList<>();
    private int top;
    private int bottom;
    private int offset;
    private int contentHeight;

    /** Sets the visible band in screen coordinates. */
    public ScrollArea viewport(int top, int bottom) {
        this.top = top;
        this.bottom = Math.max(top, bottom);
        return this;
    }

    /** Total height of the content, which is what the scroll range is derived from. */
    public ScrollArea contentHeight(int height) {
        this.contentHeight = Math.max(0, height);
        clamp();
        return this;
    }

    /** Registers a widget so its visibility follows the viewport. */
    public <T extends AbstractWidget> T add(T widget) {
        if (widget != null) widgets.add(widget);
        return widget;
    }

    /** Forgets every widget, called when the caller rebuilds its rows. */
    public void clear() {
        widgets.clear();
    }

    public int offset() {
        return offset;
    }

    /** Scrolls by a number of pixels, clamped to the content. Returns true when it moved. */
    public boolean scroll(int deltaPixels) {
        int before = offset;
        offset += deltaPixels;
        clamp();
        return offset != before;
    }

    /** Scrolls by whole rows, for callers that page rather than smooth-scroll. */
    public boolean scrollRows(int rows, int rowHeight) {
        return scroll(rows * rowHeight);
    }

    /** Resets to the top, used when the selected item changes. */
    public void reset() {
        offset = 0;
    }

    public int viewportHeight() {
        return Math.max(0, bottom - top);
    }

    public int maxScroll() {
        return Math.max(0, contentHeight - viewportHeight());
    }

    private void clamp() {
        offset = Math.max(0, Math.min(maxScroll(), offset));
    }

    /** True when the point is inside the viewport horizontally bounded by the given range. */
    public boolean contains(double mouseX, double mouseY, int left, int right) {
        return mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
    }

    /** Call once per frame: a scissor does not clip widgets, so their visible flag must follow the scroll. */
    public void syncVisibility() {
        for (AbstractWidget w : widgets) {
            int wy = w.getY();
            int wh = w.getHeight();
            w.visible = wy >= top && wy + wh <= bottom;
        }
    }

    /** Convenience overload taking the screen's own renderable list. */
    public static void syncVisibility(List<? extends GuiEventListener> listeners, int top, int bottom) {
        for (GuiEventListener listener : listeners) {
            if (!(listener instanceof AbstractWidget w)) continue;
            int wy = w.getY();
            int wh = w.getHeight();
            w.visible = wy >= top && wy + wh <= bottom;
        }
    }
}
