package cn.sarskin.ChatSphere.client.screen;

import cn.sarskin.ChatSphere.api.AddonSetting;
import cn.sarskin.ChatSphere.api.ChatSphereApi;
import cn.sarskin.ChatSphere.client.addon.AddonRegistry;
import cn.sarskin.ChatSphere.client.ui.BackgroundBlur;
import cn.sarskin.ChatSphere.client.ui.Theme;
import cn.sarskin.ChatSphere.client.ui.ThemeAnim;
import cn.sarskin.ChatSphere.client.ui.Ui;
import cn.sarskin.ChatSphere.client.widget.StyledButton;
import cn.sarskin.ChatSphere.config.ModClientConfig;
import cn.sarskin.ChatSphere.style.ThemeSpec.AnimSpec;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Lists the addons that loaded and edits the settings of the selected one. */
public class AddonCenterScreen extends Screen {
    private static final int PREFERRED_W = 420;
    private static final int PREFERRED_H = 320;
    private static final int HEADER_H = 34;
    private static final int FOOTER_H = 40;
    private static final int LIST_W = 132;
    private static final int LIST_ROW_H = 40;
    private static final int CARD_GAP = 6;
    private static final int CARD_PAD = 7;

    private final Screen parent;

    private int popupX;
    private int popupY;
    private int popupW;
    private int popupH;
    private int listTop;
    private int listBottom;

    /** When the screen opened, for the shared open animation. */
    private long openedAt;

    /** One selectable row in the left column. */
    private record Row(String title, String subtitle, boolean error, int addonIndex) {}

    /** One laid-out setting in the right column: where its card sits and how tall it is. */
    private record Card(AddonSetting setting, int y, int h) {}

    private final List<Row> rows = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    /** Detail column scrolling, including the widget-visibility bookkeeping. */
    private final cn.sarskin.ChatSphere.client.ui.ScrollArea detailScroll =
            new cn.sarskin.ChatSphere.client.ui.ScrollArea();

    private int selectedAddon = -1;
    private int listScroll;

    public AddonCenterScreen(Screen parent) {
        super(Component.translatable("screen.chatsphere.addons.title"));
        this.parent = parent;
    }

    private void layout() {
        popupW = Math.min(PREFERRED_W, Math.max(300, this.width - 20));
        popupH = Math.min(PREFERRED_H, Math.max(200, this.height - 20));
        popupX = (this.width - popupW) / 2;
        popupY = (this.height - popupH) / 2;
        listTop = popupY + HEADER_H;
        listBottom = popupY + popupH - FOOTER_H;
    }

    private int detailX() {
        return popupX + LIST_W + 6;
    }

    private int detailW() {
        return popupW - LIST_W - 10;
    }

    @Override
    protected void init() {
        layout();
        openedAt = System.currentTimeMillis();
        rebuildRows();
        rebuildContent();
    }

    private void rebuildRows() {
        rows.clear();
        var addons = AddonRegistry.addons();
        for (int i = 0; i < addons.size(); i++) {
            var a = addons.get(i);
            // name() is translatable, so an addon shipping its own lang file shows localised text
            rows.add(new Row(a.addon().name().getString(), a.addon().id().getPath(), false, i));
        }
        for (String error : AddonRegistry.loadErrors()) {
            rows.add(new Row("Load problem", error, true, -1));
        }
        if (selectedAddon < 0 && !addons.isEmpty()) {
            selectedAddon = 0;
        }
    }

    private List<AddonSetting> selectedSettings() {
        var addons = AddonRegistry.addons();
        if (selectedAddon < 0 || selectedAddon >= addons.size()) return List.of();
        // Read through the API interface, so the implementation package stays private
        cn.sarskin.ChatSphere.api.AddonContext ctx = addons.get(selectedAddon).context();
        return ctx.settings();
    }

    /** Lays out the detail column once, then builds widgets from that layout. */
    private void rebuildContent() {
        clearWidgets();
        cards.clear();
        detailScroll.clear();

        int y = listTop + 2 - detailScroll.offset();
        for (AddonSetting setting : selectedSettings()) {
            // Measure the translatable description, not the fallback string
            Component desc = setting.descriptionComponent();
            int lines = desc.getString().isEmpty() ? 0
                    : font.split(desc, detailW() - CARD_PAD * 2).size();
            int h = CARD_PAD * 2 + font.lineHeight + lines * (font.lineHeight + 1) + 18;
            cards.add(new Card(setting, y, h));
            y += h + CARD_GAP;
        }
        // The viewport and content height drive the scroll clamp, so they are set with the layout
        detailScroll.viewport(listTop, listBottom)
                .contentHeight(y + detailScroll.offset() - (listTop + 2));

        for (Card card : cards) {
            AddonSetting setting = card.setting();
            int controlY = card.y() + card.h() - CARD_PAD - 14;
            if (setting.type() == AddonSetting.Type.BOOLEAN) {
                boolean on = Boolean.parseBoolean(setting.value());
                var button = addRenderableWidget(StyledButton.styledBuilder(
                        Component.literal(on ? "ON" : "OFF"),
                        b -> {
                            setting.setValue(String.valueOf(!Boolean.parseBoolean(setting.value())));
                            rebuildContent();
                        }
                ).bounds(detailX() + CARD_PAD, controlY, 46, 14)
                        .style(on ? StyledButton.Style.CONFIRM : StyledButton.Style.DEFAULT).build());
                detailScroll.add(button);
            } else if (setting.type() == AddonSetting.Type.ACTION) {
                // The addon owns the editor; this row only opens it
                var button = addRenderableWidget(StyledButton.styledBuilder(
                        Component.translatable("screen.chatsphere.addons.open"),
                        b -> setting.runAction()
                ).bounds(detailX() + CARD_PAD, controlY, 72, 14)
                        .style(StyledButton.Style.CONFIRM).build());
                detailScroll.add(button);
            } else {
                EditBox box = new EditBox(font, detailX() + CARD_PAD, controlY,
                        detailW() - CARD_PAD * 2 - 2, 14, Component.literal(""));
                box.setMaxLength(512);
                if (setting.secret()) {
                    box.setFormatter((text, cursor) -> {
                        StringBuilder masked = new StringBuilder();
                        for (int i = 0; i < text.length(); i++) masked.append('*');
                        return Component.literal(masked.toString()).getVisualOrderText();
                    });
                }
                box.setValue(setting.value() == null ? "" : setting.value());
                box.setResponder(setting::setValue);
                addRenderableWidget(box);
                detailScroll.add(box);
            }
        }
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
        // Widgets paint outside the column scissor, so their visibility has to follow the scroll
        detailScroll.viewport(listTop, listBottom).syncVisibility();

        // Shared open animation. Only the backdrop fades: moving the panel would separate the cards
        AnimSpec open = cn.sarskin.ChatSphere.style.CustomTheme.INSTANCE.anim("bubbleFadeIn");
        float p = ThemeAnim.progress(openedAt, open);
        float t = p < 0 ? 1f : p;

        g.pose().pushPose();

        int radius = Theme.cardRadius();
        Ui.fillRoundedRect(g, popupX, popupY, popupW, popupH, radius, Theme.popupBg());
        if (Theme.popupBorderVisible()) {
            Ui.renderRoundedOutline(g, popupX, popupY, popupW, popupH, radius, Theme.popupOutline());
        }

        g.drawString(font, title, popupX + 10, popupY + 9, Theme.text(), false);
        String ver = "API " + ChatSphereApi.VERSION_STRING;
        g.drawString(font, ver, popupX + popupW - 30 - font.width(ver), popupY + 9,
                Theme.textDim(), false);

        int closeX = popupX + popupW - 20;
        int closeY = popupY + 7;
        boolean closeHover = mouseX >= closeX && mouseX < closeX + 12
                && mouseY >= closeY && mouseY < closeY + 12;
        if (closeHover) Ui.fillRoundedRect(g, closeX - 1, closeY - 1, 14, 14, 4, Theme.hoverRow());
        Ui.drawCloseIcon(g, closeX, closeY, 12);

        g.fill(detailX() - 3, listTop, detailX() - 2, listBottom, Theme.divider());

        drawAddonList(g, mouseX, mouseY);
        drawSettings(g, mouseX, mouseY);

        for (var renderable : ((cn.sarskin.ChatSphere.mixin.ScreenAccessor) this).chatsphere$getRenderables()) {
            renderable.render(g, mouseX, mouseY, partialTick);
        }

        g.pose().popPose();

        // Dim the whole screen as the panel fades in
        if (p >= 0) {
            int dim = (int) ((1f - t) * 90);
            if (dim > 0) g.fill(0, 0, this.width, this.height, dim << 24);
        }
    }

    /** Left column: a card per addon, with its id underneath as a subtitle. */
    private void drawAddonList(GuiGraphics g, int mouseX, int mouseY) {
        g.enableScissor(popupX + 2, listTop, popupX + LIST_W, listBottom);

        if (rows.isEmpty()) {
            g.drawString(font, Component.translatable("screen.chatsphere.addons.empty"),
                    popupX + 8, listTop + 6, Theme.textInactive(), false);
            g.disableScissor();
            return;
        }

        int visible = Math.max(1, (listBottom - listTop) / LIST_ROW_H);
        int maxScroll = Math.max(0, rows.size() - visible);
        listScroll = Math.max(0, Math.min(listScroll, maxScroll));
        int end = Math.min(listScroll + visible + 1, rows.size());

        for (int i = listScroll; i < end; i++) {
            Row row = rows.get(i);
            int rowY = listTop + (i - listScroll) * LIST_ROW_H;
            boolean active = row.addonIndex >= 0 && row.addonIndex == selectedAddon;
            boolean hovered = mouseX >= popupX + 2 && mouseX < popupX + LIST_W
                    && mouseY >= rowY && mouseY < rowY + LIST_ROW_H;

            int cardH = LIST_ROW_H - 4;
            if (active) {
                Ui.fillRoundedRect(g, popupX + 4, rowY + 2, LIST_W - 10, cardH, 4, Theme.hoverRow());
                // Accent bar marks the open addon without relying on colour alone
                g.fill(popupX + 4, rowY + 2, popupX + 6, rowY + 2 + cardH, Theme.accent());
            } else if (hovered && row.addonIndex >= 0) {
                Ui.fillRoundedRect(g, popupX + 4, rowY + 2, LIST_W - 10, cardH, 4, Theme.emojiCellBg());
            }

            // Addon glyph: a small tile built from the accent colour, no texture needed
            int tileX = popupX + 10;
            int tileY = rowY + 9;
            int tileColor = row.error() ? 0xFFFF6666 : (active ? Theme.accent() : Theme.textDim());
            Ui.fillRoundedRect(g, tileX, tileY, 14, 14, 3, (tileColor & 0x00FFFFFF) | 0x33000000);
            for (int bx = 0; bx < 2; bx++) {
                for (int by = 0; by < 2; by++) {
                    g.fill(tileX + 3 + bx * 5, tileY + 3 + by * 5, tileX + 6 + bx * 5, tileY + 6 + by * 5, tileColor);
                }
            }

            int textX = tileX + 19;
            int textW = popupX + LIST_W - 10 - textX;
            String name = font.plainSubstrByWidth(row.title(), textW);
            g.drawString(font, name, textX, rowY + 8,
                    row.error() ? 0xFFFF6666 : (active ? Theme.accent() : Theme.text()), false);
            String sub = font.plainSubstrByWidth(row.subtitle(), textW);
            g.drawString(font, sub, textX, rowY + 20, Theme.textDim(), false);
        }
        g.disableScissor();
    }

    /** Right column: one card per setting, so each row reads as a unit. */
    private void drawSettings(GuiGraphics g, int mouseX, int mouseY) {
        var addons = AddonRegistry.addons();
        if (selectedAddon < 0 || selectedAddon >= addons.size()) {
            g.drawString(font, Component.translatable("screen.chatsphere.addons.pick"),
                    detailX() + 6, listTop + 8, Theme.textInactive(), false);
            return;
        }

        if (cards.isEmpty()) {
            g.drawString(font, Component.translatable("screen.chatsphere.addons.no_settings"),
                    detailX() + 6, listTop + 8, Theme.textInactive(), false);
            return;
        }

        g.enableScissor(detailX(), listTop, detailX() + detailW(), listBottom);
        for (Card card : cards) {
            // Skip cards entirely outside the viewport
            if (card.y() + card.h() < listTop || card.y() > listBottom) continue;

            boolean hovered = mouseX >= detailX() && mouseX < detailX() + detailW()
                    && mouseY >= card.y() && mouseY < card.y() + card.h();
            Ui.fillRoundedRect(g, detailX(), card.y(), detailW(), card.h(), 4,
                    hovered ? Theme.inputBg() : Theme.popupBg2());

            AddonSetting setting = card.setting();
            g.drawString(font, setting.labelComponent(), detailX() + CARD_PAD,
                    card.y() + CARD_PAD, Theme.text(), false);

            Component desc = setting.descriptionComponent();
            if (!desc.getString().isEmpty()) {
                int dy = card.y() + CARD_PAD + font.lineHeight + 1;
                for (var line : font.split(desc, detailW() - CARD_PAD * 2)) {
                    g.drawString(font, line, detailX() + CARD_PAD, dy, Theme.textDim(), false);
                    dy += font.lineHeight + 1;
                }
            }

            if (setting.type() != AddonSetting.Type.BOOLEAN
                    && setting.type() != AddonSetting.Type.ACTION) {
                // Frame behind the edit box, so the control reads as part of the card
                int controlY = card.y() + card.h() - CARD_PAD - 14;
                g.fill(detailX() + CARD_PAD, controlY, detailX() + detailW() - CARD_PAD, controlY + 14,
                        Theme.inputBg());
            }
        }
        g.disableScissor();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            int closeX = popupX + popupW - 20;
            int closeY = popupY + 7;
            if (mx >= closeX - 1 && mx < closeX + 13 && my >= closeY - 1 && my < closeY + 13) {
                onClose();
                return true;
            }

            if (mx >= popupX + 2 && mx < popupX + LIST_W && my >= listTop && my < listBottom) {
                int idx = (int) ((my - listTop) / LIST_ROW_H) + listScroll;
                if (idx >= 0 && idx < rows.size()) {
                    Row row = rows.get(idx);
                    if (row.addonIndex >= 0 && row.addonIndex != selectedAddon) {
                        selectedAddon = row.addonIndex;
                        detailScroll.reset();
                        rebuildContent();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int dir = scrollY > 0 ? -1 : 1;

        if (mx >= popupX + 2 && mx < popupX + LIST_W) {
            int visible = Math.max(1, (listBottom - listTop) / LIST_ROW_H);
            int maxScroll = Math.max(0, rows.size() - visible);
            int next = Math.max(0, Math.min(maxScroll, listScroll + dir));
            if (next != listScroll) {
                listScroll = next;
                return true;
            }
        }

        if (mx >= detailX() && mx < detailX() + detailW()) {
            if (detailScroll.scroll(dir * 16)) {
                rebuildContent();
                return true;
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        ModClientConfig.CONFIG.store.save();
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
