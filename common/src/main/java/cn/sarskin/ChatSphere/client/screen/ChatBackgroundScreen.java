package cn.sarskin.ChatSphere.client.screen;

import cn.sarskin.ChatSphere.client.background.ChatBackgroundImage;
import cn.sarskin.ChatSphere.client.ui.BackgroundBlur;
import cn.sarskin.ChatSphere.client.ui.Theme;
import cn.sarskin.ChatSphere.client.ui.Ui;
import cn.sarskin.ChatSphere.client.widget.StyledButton;
import cn.sarskin.ChatSphere.config.ModClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Picks the chat background from the pictures in the mod folder. */
public class ChatBackgroundScreen extends Screen {
    private static final int POPUP_WIDTH = 320;
    private static final int PREFERRED_POPUP_HEIGHT = 340;
    private static final int ROW_H = 46;
    private static final int LIST_Y = 46;
    private static final int FOOTER_H = 62;

    private final Screen parent;

    private int popupX;
    private int popupY;
    private int popupW;
    private int popupH;
    private int listHeight;
    private int scroll;

    private List<String> files = List.of();

    public ChatBackgroundScreen(Screen parent) {
        super(Component.translatable("screen.chatsphere.background.title"));
        this.parent = parent;
    }

    /** Fits the dialog to the window and recomputes how many rows it can show. */
    private void layoutForWindow() {
        popupW = Math.min(POPUP_WIDTH, Math.max(220, this.width - 20));
        int wanted = LIST_Y + Math.max(1, files.size()) * ROW_H + FOOTER_H;
        popupH = Math.min(Math.max(wanted, 220), Math.max(200, this.height - 20));
        popupX = (this.width - popupW) / 2;
        popupY = (this.height - popupH) / 2;
        listHeight = Math.max(ROW_H, popupH - LIST_Y - FOOTER_H);
    }

    private int visibleRows() {
        return Math.max(1, listHeight / ROW_H);
    }

    private int maxScroll() {
        return Math.max(0, files.size() - visibleRows());
    }

    @Override
    protected void init() {
        reload();
    }

    /** Re-reads the folder and keeps the scroll offset inside the new range. */
    private void reload() {
        files = ChatBackgroundImage.listAvailable();
        layoutForWindow();
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        rebuildButtons();
    }

    private void rebuildButtons() {
        clearWidgets();
        int btnY = popupY + popupH - 26;

        // Only refresh lives here: enabling the feature is a setting, edited on the config screen
        addRenderableWidget(StyledButton.styledBuilder(
                Component.translatable("screen.chatsphere.background.refresh"),
                b -> reload()
        ).bounds(popupX + popupW / 2 - 50, btnY, 100, 20).style(StyledButton.Style.DEFAULT).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        BackgroundBlur.blurScreen(g, width, height);
        super.renderBackground(g, mx, my, pt);
        g.fill(0, 0, this.width, this.height, Theme.screenBg());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);

        int radius = Theme.cardRadius();
        Ui.fillRoundedRect(g, popupX, popupY, popupW, popupH, radius, Theme.popupBg());
        if (Theme.popupBorderVisible()) {
            Ui.renderRoundedOutline(g, popupX, popupY, popupW, popupH, radius, Theme.popupOutline());
        }

        g.drawString(font, title, popupX + 10, popupY + 8, Theme.text(), false);

        int closeX = popupX + popupW - 22;
        int closeY = popupY + 6;
        boolean closeHover = mouseX >= closeX && mouseX < closeX + 14
                && mouseY >= closeY && mouseY < closeY + 14;
        if (closeHover) Ui.fillRoundedRect(g, closeX, closeY, 14, 14, 4, Theme.hoverRow());
        Ui.drawCloseIcon(g, closeX, closeY, 14);

        if (files.isEmpty()) {
            // The folder is the only input path, so say where it is instead of failing silently
            String dir = ChatBackgroundImage.directory().toString();
            g.drawString(font, Component.translatable("screen.chatsphere.background.empty"),
                    popupX + 10, popupY + LIST_Y, Theme.textInactive(), false);
            String shown = font.plainSubstrByWidth(dir, popupW - 20);
            g.drawString(font, shown, popupX + 10, popupY + LIST_Y + 14, Theme.textDim(), false);
        } else {
            drawList(g, mouseX, mouseY);
        }

        for (var renderable : ((cn.sarskin.ChatSphere.mixin.ScreenAccessor) this).chatsphere$getRenderables()) {
            renderable.render(g, mouseX, mouseY, partialTick);
        }
    }

    private void drawList(GuiGraphics g, int mouseX, int mouseY) {
        int listTop = popupY + LIST_Y;
        g.enableScissor(popupX + 2, listTop, popupX + popupW - 2, listTop + listHeight);

        String selected = ModClientConfig.CONFIG.chatBackgroundPath.get();
        int end = Math.min(scroll + visibleRows() + 1, files.size());

        for (int i = scroll; i < end; i++) {
            String name = files.get(i);
            int rowY = listTop + (i - scroll) * ROW_H;
            boolean isSelected = name.equals(selected);
            boolean hovered = mouseX >= popupX + 4 && mouseX < popupX + popupW - 4
                    && mouseY >= rowY && mouseY < rowY + ROW_H;

            if (isSelected) {
                Ui.fillRoundedRect(g, popupX + 4, rowY + 1, popupW - 8, ROW_H - 2, 4, Theme.hoverRow());
            } else if (hovered) {
                Ui.fillRoundedRect(g, popupX + 4, rowY + 1, popupW - 8, ROW_H - 2, 4, Theme.emojiCellBg());
            }

            // A thumbnail would need a texture per file; the name plus a tick is enough to choose
            String shown = font.plainSubstrByWidth(name, popupW - 60);
            g.drawString(font, shown, popupX + 12, rowY + ROW_H / 2 - 4,
                    isSelected ? Theme.accent() : Theme.text(), false);

            if (isSelected) {
                g.drawString(font, "\u2713", popupX + popupW - 20, rowY + ROW_H / 2 - 4, Theme.accent(), false);
            }
        }
        g.disableScissor();

        drawScrollbar(g, listTop);
    }

    private void drawScrollbar(GuiGraphics g, int listTop) {
        int total = files.size();
        int visible = visibleRows();
        if (total <= visible) return;
        int trackX = popupX + popupW - 5;
        int barH = Math.max(12, listHeight * visible / total);
        int barY = listTop + (listHeight - barH) * scroll / Math.max(1, total - visible);
        g.fill(trackX, listTop, trackX + 2, listTop + listHeight, 0x40000000);
        g.fill(trackX, barY, trackX + 2, barY + barH, Theme.scrollThumb());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int closeX = popupX + popupW - 22;
        int closeY = popupY + 6;
        if (mx >= closeX && mx < closeX + 14 && my >= closeY && my < closeY + 14) {
            onClose();
            return true;
        }

        // Click a row to select that picture
        if (button == 0 && !files.isEmpty()) {
            int listTop = popupY + LIST_Y;
            if (mx >= popupX + 4 && mx < popupX + popupW - 4
                    && my >= listTop && my < listTop + listHeight) {
                int row = (int) ((my - listTop) / ROW_H) + scroll;
                if (row >= 0 && row < files.size()) {
                    select(files.get(row));
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    /** Applies a choice and reloads the texture. */
    private void select(String name) {
        if (name.equals(ModClientConfig.CONFIG.chatBackgroundPath.get())
                && ModClientConfig.CONFIG.chatBackgroundEnabled.get()) {
            return;
        }
        ModClientConfig.CONFIG.chatBackgroundPath.set(name);
        ModClientConfig.CONFIG.chatBackgroundEnabled.set(true);
        ChatBackgroundImage.enable();
        rebuildButtons();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (!files.isEmpty() && maxScroll() > 0) {
            int dir = scrollY > 0 ? -1 : 1;
            int next = Math.max(0, Math.min(maxScroll(), scroll + dir));
            if (next != scroll) {
                scroll = next;
                return true;
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
