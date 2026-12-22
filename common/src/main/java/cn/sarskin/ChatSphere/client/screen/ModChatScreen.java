package cn.sarskin.ChatSphere.client.screen;

import cn.sarskin.ChatSphere.ModInfo;
import cn.sarskin.ChatSphere.client.ChatHistoryManager;
import cn.sarskin.ChatSphere.client.ChatMessageData;
import cn.sarskin.ChatSphere.client.ChatDataStore;
import cn.sarskin.ChatSphere.client.ConsoleTabs;
import cn.sarskin.ChatSphere.client.RichTextParser;
import cn.sarskin.ChatSphere.client.link.LinkPreview;
import cn.sarskin.ChatSphere.client.link.LinkPreviewCache;
import cn.sarskin.ChatSphere.client.link.LinkPreviewService;
import cn.sarskin.ChatSphere.config.ModClientConfig;
import cn.sarskin.ChatSphere.config.ModServerConfig;
import cn.sarskin.ChatSphere.client.widget.EmojiPanel;
import cn.sarskin.ChatSphere.client.widget.EmojiAutoComplete;
import cn.sarskin.ChatSphere.client.emoji.CustomEmojiRegistry;
import cn.sarskin.ChatSphere.client.emoji.EmojiEntry;
import cn.sarskin.ChatSphere.client.emoji.EmojiRegistry;
import cn.sarskin.ChatSphere.client.image.ChatImage;
import cn.sarskin.ChatSphere.client.image.ChatImageCache;
import cn.sarskin.ChatSphere.client.image.ChatImageClient;
import cn.sarskin.ChatSphere.client.image.ChatImageGuard;
import cn.sarskin.ChatSphere.client.widget.MentionPopup;
import cn.sarskin.ChatSphere.client.widget.QuickPhrasesPanel;
import cn.sarskin.ChatSphere.client.widget.ReplyBarWidget;
import cn.sarskin.ChatSphere.client.widget.CopyToast;
import cn.sarskin.ChatSphere.client.widget.ItemPickerPanel;
import cn.sarskin.ChatSphere.client.PlayerSkinCache;
import cn.sarskin.ChatSphere.client.ModVoiceMessagesIntegration;
import cn.sarskin.ChatSphere.client.voice.VoiceIntegration;
import cn.sarskin.ChatSphere.client.voice.VoiceRoom;
import cn.sarskin.ChatSphere.client.ui.BackgroundBlur;
import cn.sarskin.ChatSphere.client.ui.ChannelIcons;
import cn.sarskin.ChatSphere.client.ui.Theme;
import cn.sarskin.ChatSphere.client.ui.ThemeAnim;
import cn.sarskin.ChatSphere.client.ui.Ui;
import cn.sarskin.ChatSphere.style.CustomTheme;
import cn.sarskin.ChatSphere.style.ThemeSpec.AnimSpec;
import cn.sarskin.ChatSphere.network.ServerboundChannelActionPayload;
import org.lwjgl.glfw.GLFW;
import cn.sarskin.ChatSphere.network.ServerboundCommandMessagePayload;
import cn.sarskin.ChatSphere.network.ServerboundTypingPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

public class ModChatScreen extends Screen {
    private static final String COMMAND_CONVERSATION_ID = "__commands__";
    /** Sidebar prefix for voice room rows; they are entry points, not conversations. */
    private static final String VOICE_ROOM_PREFIX = "__voice__:";
    private static final int MAX_MESSAGE_LENGTH = 256;
    private int sidebarWidth() {
        if (sidebarHidden()) return 0;
        return Math.min(Theme.sidebarWidth(), compactMode() ? 160 : 240);
    }

    /**
     * A narrow panel starts with the channel tree folded away, while wider ones keep it. The user
     * can toggle it either way with the arrow on the sidebar edge.
     */
    private boolean sidebarHidden() {
        if (!panelMode()) return false;
        return sidebarFolded;
    }

    /** Stream-only rail width; 0 in other styles. */
    private int railW() {
        return Theme.stream() ? (compactMode() ? 44 : RAIL_W) : 0;
    }

    private int railIcon() {
        return compactMode() ? 24 : RAIL_ICON;
    }

    private int railGap() {
        return compactMode() ? 8 : RAIL_GAP;
    }

    private int railSlot() {
        return railIcon() + railGap();
    }

    private int railContentH() {
        return RAIL_TOP + railItems.size() * railSlot();
    }

    private int railMaxScroll() {
        return Math.max(0, railContentH() + RAIL_BOTTOM_PAD - this.height);
    }

    private int railItemY(int index) {
        return RAIL_TOP - railScroll + index * railSlot();
    }

    private int sidebarMaxScroll() {
        return Math.max(0, sidebarContentH + SIDEBAR_TOP - this.height);
    }

    private int rowAvatarSize() {
        return compactMode() ? 20 : ROW_AVATAR_SIZE;
    }

    private int rowAvatarCol() {
        return compactMode() ? 36 : ROW_AVATAR_COL;
    }

    /**
     * Compacts the furniture so a small surface stays usable. A floating window can be short or
     * narrow, so both dimensions are considered instead of height alone.
     */
    private boolean compactMode() {
        return height < 400 || (panelMode() && width < 420);
    }

    private int sidebarLeft() {
        return railW();
    }

    private int chatLeft() {
        return railW() + sidebarWidth();
    }
    private static final int HEADER_BAR_HEIGHT = 14;
    private static final long TYPING_INTERVAL_MS = 2000L;
    private long lastTypingSent;
    private static final int MUTE_BAR_H = 14;
    private static final int TAB_STRIP_H = 20;
    /** Height of the pinned-message banner; the message list starts below it. */
    private static final int PINNED_BAR_H = 18;
    private static final int AVATAR_SIZE = 10;
    private static final int SIDEBAR_AVATAR_SIZE = 12;
    private static final int BUBBLE_HPAD = 8;
    private static final int BUBBLE_VPAD = 4;
    private static final int SIDEBAR_ITEM_HEIGHT = 18;
    private static final int SIDEBAR_HEADER_HEIGHT = SIDEBAR_ITEM_HEIGHT + 2;
    private static final int CONFIG_ICON_SIZE = 10;
    private static final int TOOLBAR_HEIGHT = 14;
    private static final int NOTIF_BAR_H = 18;
    private static final int MESSAGE_BOTTOM_PAD = 10;
    private static final ResourceLocation SETTINGS_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/settings_gear.png");
    private static final ResourceLocation EMOJI_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/emoji.png");
    private static final ResourceLocation QUICK_PHRASES_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/quick_phrases.png");
    private static final ResourceLocation SEARCH_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/search.png");
    private static final ResourceLocation JOIN_CHANNEL_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/join_channel.png");
    private static final Pattern ITEM_REF_PATTERN = Pattern.compile("\\[\\d+\\]");
    private static final ResourceLocation CREATE_CHANNEL_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/create_channel.png");
    private static final ResourceLocation ADDONS_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/addons.png");
    private static final ResourceLocation BLOCK_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/block.png");
    private static final ResourceLocation ITEM_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/item_chest.png");
    /** Voice room rows in the sidebar; the microphone is separate, see VOICE_MESSAGE_ICON. */
    private static final ResourceLocation VOICE_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/voice.png");
    /** Toolbar button that records a voice message; a mic reads better there than a speaker. */
    private static final ResourceLocation VOICE_MESSAGE_ICON = ResourceLocation.fromNamespaceAndPath(
            ModInfo.MODID, "textures/gui/voice_message.png");

    private EditBox input;
    private String initial;
    private int historyPos = -1;
    /** What was typed before stepping into history, so leaving history restores it. */
    private String draftBeforeHistory = "";
    private final List<String> sentHistory = new ArrayList<>();
    private CommandSuggestions commandSuggestions;
    private final List<String> cmdHistoryEntries = new ArrayList<>();
    private int cmdHistoryPos = -1;
    private String currentConversation = ChatHistoryManager.DEFAULT_CHANNEL_ID;
    private int scrollOffset;
    // Sub-row pixel offset; the wheel moves smoothly instead of jumping whole rows.
    private int scrollSubPx;
    private int lastSubRow = -1;
    private boolean restoredConversation;
    /** Set by the pinned banner each frame so a click on it can jump to the message. */
    private boolean pinnedBannerHit;
    private String pinnedBannerMsgId = "";

    /** Slow mode (client-side countdown): channelId|playerUuid -> last send time (ms). */
    private final Map<String, Long> slowModeLastSent = new HashMap<>();

    private static int linesContentH(List<Component> displayLines, int lineH) {
        int h = 0;
        for (Component ln : displayLines) {
            int emojiH = CustomEmojiRegistry.lineHeightFor(ln.getString());
            h += emojiH > 0 ? Math.max(lineH, emojiH + 2) : lineH;
        }
        return h;
    }

    /** Spawn timestamp for entrance animations (0 = pre-existing). */
    private final Map<ChatMessageData, Long> msgSpawnMs = new HashMap<>();

    private final List<SidebarEntry> sidebarEntries = new ArrayList<>();
    private final Map<String, PlayerInfo> onlinePlayers = new LinkedHashMap<>();
    private int refreshTimerTicks;

    private final EmojiPanel emojiPanel = new EmojiPanel();
    private final EmojiAutoComplete emojiAutoComplete = new EmojiAutoComplete();
    private final QuickPhrasesPanel quickPhrasesPanel = new QuickPhrasesPanel();
    private final MentionPopup mentionPopup = new MentionPopup();
    private final ReplyBarWidget replyBar = new ReplyBarWidget();
    private final CopyToast copyToast = new CopyToast();
    private final ItemPickerPanel itemPickerPanel = new ItemPickerPanel();
    private int notifBarY;
    private String pendingItemNbt;
    private boolean showSearch;
    private EditBox searchInput;
    private String searchQuery = "";
    private List<Integer> searchResults = new ArrayList<>();
    private int searchResultIndex = -1;
    private int contextMsgIndex = -1;
    private static final int CTX_NONE = 0;
    private static final int CTX_BUBBLE = 1;
    private static final int CTX_AVATAR = 2;
    private int contextType = CTX_NONE;
    private int contextMenuX;
    private int contextMenuY;
    private String contextMenuName;
    private java.util.UUID contextMenuUuid;
    private int replyHighlightTarget = -1;
    private int replyHighlightTicks;
    private static ModChatScreen activeScreen;
    private static int lastConsoleTabIndex;
    private static int consoleTabIndex;
    private List<Integer> consoleView;
    private int consoleViewSig = Integer.MIN_VALUE;    private List<ConsoleTabs.Tab> cachedTabs;
    private String cachedTabsRaw;
    private final List<CommandHit> cmdHitBoxes = new ArrayList<>();
    private final List<VoiceHit> voiceHitBoxes = new ArrayList<>();
    private final List<BubbleHit> bubbleHitBoxes = new ArrayList<>();
    private final List<ReplyQuoteHit> replyQuoteHitBoxes = new ArrayList<>();
    private final List<LinkCardHit> linkCardHits = new ArrayList<>();
    private static final int LINK_CARD_H = 56;
    private static final int LINK_CARD_GAP = 4;
    private final List<ImageHit> imageHits = new ArrayList<>();
    private final java.util.Map<Integer, Integer> frameRowHeights = new java.util.HashMap<>();
    private int lastContentX = -1;
    private int lastContentW = 0;
    /** Bubble rect of the row being painted, so a right click can target only that box. */
    private int lastBubbleX = -1;
    private int lastBubbleW = 0;
    /** Top-left of the chat panel inside the window when not full screen. */
    private int panelOriginX = 0;
    private int panelOriginY = 0;
    /** Floating window gesture state: 0 idle, 1 moving, 2 resizing from the corner. */
    private int floatDragMode;
    /** Edges grabbed by the active resize: 1 left, 2 right, 4 top, 8 bottom. */
    private int floatDragEdges;
    private int floatDragStartMouseX;
    private int floatDragStartMouseY;
    private int floatDragStartX;
    private int floatDragStartY;
    private int floatDragStartW;
    private int floatDragStartH;
    /** Corner grab size for the floating window resize handle. */
    private static final int FLOAT_GRIP = 12;
    /** Smallest floating window, matching the config clamps. */
    /**
     * Smallest floating window. Kept low enough that the screen drops into compactMode, which
     * already shrinks the rail, avatar column and sidebar for tight spaces.
     */
    private static final int FLOAT_MIN_W = 200;
    private static final int FLOAT_MIN_H = 160;
    private static final int IMAGE_MAX_W = 200;
    private static final int IMAGE_MAX_H = 200;
    private static final int IMAGE_MIN_H = 36;
    private static final int IMAGE_GAP = 4;
    private static final Pattern IMAGE_URL = Pattern.compile("(?i)^https?://\\S+\\.(?:png|jpe?g)(?:[?#]\\S*)?$");

    private record LinkCardHit(int x, int y, int w, int h, String url) {}
    private record ImageHit(int x, int y, int w, int h, String id) {}
    private final List<BubbleItemHit> itemHitBoxes = new ArrayList<>();
    private final List<RichTextHit> richTextHitBoxes = new ArrayList<>();
    private static final int ROW_AVATAR_COL = 44;
    private static final int ROW_AVATAR_SIZE = 24;
    private static final int RAIL_W = 60;
    /** Below this panel width the channel tree folds away and only the rail stays. */
    private static final int RAIL_COLLAPSE_WIDTH = 520;
    /** Strip below the toolbar holding the input row; keeps the box off the panel edge. */
    private static final int INPUT_STRIP_H = 14;
    private static final int RAIL_ICON = 32;
    private static final int RAIL_GAP = 12;
    private static final int RAIL_SLOT = RAIL_ICON + RAIL_GAP;
    private static final int RAIL_MAX_ITEMS = 128;
    private static final int RAIL_TOP = 12;
    private static final int RAIL_BOTTOM_PAD = 8;
    private static final int SIDEBAR_TOP = 10;
    private final boolean[] railHoverOn = new boolean[RAIL_MAX_ITEMS];
    private final long[] railHoverStart = new long[RAIL_MAX_ITEMS];
    /** Wheel offsets for the two left columns, clamped to their content. */
    private int railScroll;
    private int sidebarScroll;
    private int sidebarContentH;
    private static final int RK_HOME = 0;
    private static final int RK_GROUP = 1;
    private static final int RK_CONSOLE = 2;
    private static final int RK_EXPLORE = 3;
    private static final int RK_JOIN = 4;
    private static final int RK_CREATE = 5;
    private static final int RK_ADDONS = 6;
    private final List<RailItem> railItems = new ArrayList<>();
    private String railSelectedGroup;
    private boolean sidebarPrivateMode;
    /** Panel mode only: whether the channel tree is folded away behind the edge arrow. */
    private boolean sidebarFolded;
    /** Initial value for {@link #sidebarFolded}, decided from the panel width on first layout. */
    private boolean sidebarFoldResolved;
    private record RailItem(int kind, String channelId) {}
    private record RowPaint(int height, boolean emojiOnly, int emojiX, int emojiY, int emojiW, int emojiH, boolean hovered) {}
    private record AvatarHit(int x, int y, int w, int h, String senderName, java.util.UUID senderUuid) {}
    private final List<AvatarHit> avatarHitBoxes = new ArrayList<>();
    private static final int MAX_VOICE_PLAYER_CACHE = 256;
    private final Map<ChatMessageData, WrappedLines> wrappedLinesCache = new HashMap<>();
    private final boolean openedWhileSleeping;
    private final Map<java.util.UUID, Object> voicePlayerCache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<java.util.UUID, Object> eldest) {
            return size() > MAX_VOICE_PLAYER_CACHE;
        }
    };


    private record CommandHit(int x, int y, int w, int h, Component component) {}

    private static final class WrappedLines {
        final int width;
        final boolean command;
        final List<Component> lines;

        WrappedLines(int width, boolean command, List<Component> lines) {
            this.width = width;
            this.command = command;
            this.lines = lines;
        }
    }
    private record VoiceHit(int x, int y, int w, int h, java.util.UUID voiceUuid, Object playbackPlayer) {}
    private record BubbleHit(int x, int y, int w, int h, int globalIndex) {}
    private record ReplyQuoteHit(int x, int y, int w, int h, String replySender, String replyContent) {}
    private record BubbleItemHit(int x, int y, int w, int h, ItemStack itemStack) {}
    private record RichTextHit(int x, int y, int w, int h, Component component) {}

    public ModChatScreen(String initial) {
        super(Component.translatable("screen.chatsphere.mod_chat.title"));
        this.initial = initial;
        this.scrollOffset = 0;
        this.consoleTabIndex = lastConsoleTabIndex;
        Minecraft mc = Minecraft.getInstance();
        this.openedWhileSleeping = mc.player != null && mc.player.isSleeping();
        ChatHistoryManager.getInstance().load();
    }

    @Override
    protected void init() {
        voicePlayerCache.clear();
        // Sized before any widget is built from this.width, or the edit box lands off-panel
        applyPanelLayout();
        CustomEmojiRegistry.ensureScanned();
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        history.load();
        history.ensureDefaultChannel();
        history.refreshPrivateConversationDisplayNames();
        // Restore last conversation only on first init (async save may not have hit disk yet)
        if (!restoredConversation) {
            restoredConversation = true;
            String cached = history.getLastConversation();
            if (cached != null && !cached.isEmpty()
                    && (history.getChannels().contains(cached)
                        || history.hasConversation(cached)
                        || COMMAND_CONVERSATION_ID.equals(cached))) {
                currentConversation = cached;
                if (COMMAND_CONVERSATION_ID.equals(cached)) {
                    cmdHistoryEntries.clear();
                    cmdHistoryEntries.addAll(localCommandHistory(history));
                    cmdHistoryPos = cmdHistoryEntries.size();
                }
            }
        }
        seedMsgSpawns();
        if (!history.getChannels().contains(currentConversation)
                && !COMMAND_CONVERSATION_ID.equals(currentConversation)
                && history.getConversationType(currentConversation) != ChatMessageData.ConversationType.PRIVATE) {
            // A removed channel lands here first; the default channel is the expected resting place
            List<String> channels = history.getChannels();
            currentConversation = channels.contains(ChatHistoryManager.DEFAULT_CHANNEL_ID)
                    ? ChatHistoryManager.DEFAULT_CHANNEL_ID
                    : (channels.isEmpty() ? ChatHistoryManager.DEFAULT_CHANNEL_ID : channels.get(0));
        }

        if (this.initial.startsWith("/")) {
            if (!COMMAND_CONVERSATION_ID.equals(currentConversation)) {
                currentConversation = COMMAND_CONVERSATION_ID;
                cmdHistoryEntries.clear();
                cmdHistoryEntries.addAll(localCommandHistory(history));
                cmdHistoryPos = cmdHistoryEntries.size();
                this.initial = this.initial.substring(1);
            }
            history.markConversationRead(COMMAND_CONVERSATION_ID);
        } else if (this.initial.isEmpty() && ModClientConfig.CONFIG.preserveInput.get()) {
            String saved = history.getSavedInput();
            if (saved != null && !saved.isEmpty()) this.initial = saved;
        }

        int inputX = chatLeft() + 2;
        int inputWidth = this.width - chatLeft() - 6;
        int inputY = this.height - INPUT_STRIP_H + 1;
        this.input = new EditBox(this.minecraft.font, inputX, inputY,
                inputWidth, 12,
                Component.translatable("chat.editBox"));
        this.input.setMaxLength(MAX_MESSAGE_LENGTH);
        this.input.setBordered(false);
        this.input.setValue(this.initial);
        if (!COMMAND_CONVERSATION_ID.equals(currentConversation))
            this.input.setTextColor(Theme.inputText());
        this.input.setResponder(this::onCommandInputChanged);
        this.input.setFormatter((text, cursor) -> EmojiRegistry.toFormattedCharSequence(text));
        this.addWidget(this.input);
        this.setInitialFocus(this.input);
        // Announcement channels stay readable but reject posts from everyone below admin
        if (readOnlyForMe()) {
            this.input.setEditable(false);
            this.input.setHint(Component.translatable("screen.chatsphere.mod_chat.read_only_placeholder"));
        }

        this.commandSuggestions = new CommandSuggestions(this.minecraft, this, this.input, this.font,
                true, false, 1, 10, true, -805306368);
        this.commandSuggestions.setAllowHiding(false);
        if (COMMAND_CONVERSATION_ID.equals(currentConversation))
            this.commandSuggestions.updateCommandInfo();

        this.searchInput = new EditBox(this.font, chatLeft() + 4, HEADER_BAR_HEIGHT + 8,
                Math.max(80, width - chatLeft() - 30), 14,
                Component.translatable("screen.chatsphere.search.hint"));
        this.searchInput.setTextColor(Theme.inputText());
        this.searchInput.setMaxLength(64);
        this.searchInput.setBordered(true);
        this.searchInput.setVisible(false);
        this.searchInput.setResponder(this::onSearchChanged);
        this.addWidget(this.searchInput);

        refreshOnlinePlayers();
        ChatHistoryManager.getInstance().refreshPrivateConversationDisplayNames();
        activeScreen = this;
        ChatImageClient.setTokenSink(this::insertImageToken);
        ChatImageClient.setMessageSink(this::showImageMessage);
        ChatImageClient.setUrlSink(this::replaceImageUrl);
    }

    /** Re-derives the panel size, then repositions widgets that were built from it. */
    private void applyPanelLayoutAndSyncWidgets() {
        applyPanelLayout();
        syncInputGeometry();
    }

    /** Keeps the edit box on the input strip as the panel size changes. */
    private void syncInputGeometry() {
        if (this.input == null) return;
        this.input.setX(chatLeft() + 2);
        this.input.setWidth(Math.max(20, this.width - chatLeft() - 6));
        this.input.setY(this.height - INPUT_STRIP_H + 1);
    }

    /**
     * Shrinks the screen's own width and height to the panel the layout mode asks for, and records
     * where the panel sits. Everything inside already lays out from these two fields, so a smaller
     * width plus a draw-time translate turns the whole screen into a side panel or a floating box.
     */
    private void applyPanelLayout() {
        int mode = ModClientConfig.CONFIG.chatLayoutMode.get();
        if (mode <= 0) {
            panelOriginX = 0;
            panelOriginY = 0;
            return;
        }
        // A live gesture owns the geometry; recomputing here would undo the drag every frame
        if (floatDragMode != 0) return;
        Screen cur = minecraft != null ? minecraft.screen : null;
        // this.width holds the panel width, so the window size must come from the screen itself
        // Always measure against the game window. A child screen can be open (a dialog, the
        // inventory), and its size is not the space the panel lives in, which used to clamp the
        // stored height down and make the panel open shorter than the preview.
        int fullW = (int) (minecraft != null ? minecraft.getWindow().getGuiScaledWidth() : this.width + panelOriginX);
        int fullH = (int) (minecraft != null ? minecraft.getWindow().getGuiScaledHeight() : this.height + panelOriginY);
        if (fullW <= 0 || fullH <= 0) return;
        if (mode == 1) {
            // Half: a full-height strip down the left edge, like a docked sidebar
            int w = Math.min(Math.max(320, fullW * 42 / 100), fullW);
            panelOriginX = 0;
            panelOriginY = 0;
            this.width = w;
            this.height = fullH;
        } else {
            applyFloatGeometry(fullW, fullH);
        }
        // Narrow panels start folded; the user can still open the tree with the edge arrow
        if (!sidebarFoldResolved) {
            sidebarFoldResolved = true;
            sidebarFolded = this.width < RAIL_COLLAPSE_WIDTH;
        }
    }

    /**
     * Resolves the floating rect. Exact pixels win so a resize survives a restart without drifting;
     * the percentages are only a starting point for a fresh install.
     */
    /**
     * The floating rect as {x, y, w, h}. Both the open screen and the HUD preview read it, so the
     * preview can never show a different box from the one the screen takes over.
     */
    private static int[] floatRect(int fullW, int fullH) {
        int w = clampInt(ModClientConfig.CONFIG.chatFloatPxW.get(), FLOAT_MIN_W, Math.max(FLOAT_MIN_W, fullW));
        int h = clampInt(ModClientConfig.CONFIG.chatFloatPxH.get(), FLOAT_MIN_H, Math.max(FLOAT_MIN_H, fullH));
        int wantX = fullW * clampInt(ModClientConfig.CONFIG.chatFloatX.get(), 0, 1000) / 1000;
        int wantY = fullH * clampInt(ModClientConfig.CONFIG.chatFloatY.get(), 0, 1000) / 1000;
        int x = Math.max(0, Math.min(fullW - w, wantX));
        int y = Math.max(0, Math.min(fullH - h, wantY));
        return new int[]{x, y, w, h};
    }

    private void applyFloatGeometry(int fullW, int fullH) {
        int[] r = floatRect(fullW, fullH);
        panelOriginX = r[0];
        panelOriginY = r[1];
        this.width = r[2];
        this.height = r[3];
    }

    /** True when the chat occupies a sub-rectangle of the window rather than the whole screen. */
    private boolean panelMode() {
        return ModClientConfig.CONFIG.chatLayoutMode.get() > 0;
    }

    /** Where the fold arrow sits: on the sidebar's outer edge, or on the rail when folded. */
    private int sidebarToggleX() {
        return sidebarHidden() ? railW() : railW() + sidebarWidth();
    }

    private int[] sidebarToggleRect() {
        // A tall thin tab centred vertically, matching the notch used elsewhere in this UI
        int tabW = 8;
        int tabH = 40;
        int x = sidebarToggleX() - tabW / 2;
        int y = (this.height - tabH) / 2;
        return new int[]{x, y, tabW, tabH};
    }

    /** Edge tab that folds the channel tree away, leaving the message column full width. */
    private void drawSidebarToggle(GuiGraphics g, int mouseX, int mouseY) {
        if (!panelMode()) return;
        int[] r = sidebarToggleRect();
        int x = r[0], y = r[1], w = r[2], h = r[3];
        boolean hover = mouseX >= x - 2 && mouseX <= x + w + 2 && mouseY >= y && mouseY <= y + h;
        // Same surface as the rail, so the tab reads as part of it rather than a sticker
        Ui.fillRoundedRect(g, x, y, w, h, 4, hover ? Theme.menuHover() : Theme.railBg());
        String arrow = sidebarHidden() ? "\u203A" : "\u2039";
        g.drawString(font, arrow, x + (w - font.width(arrow)) / 2, y + h / 2 - 4,
                hover ? Theme.text() : Theme.textFaint(), false);
    }

    /**
     * True when the click landed on the fold tab and was handled. Checked before the sidebar so a
     * click on the tab never also selects whatever row sits under it.
     */
    private boolean mouseClickedSidebarToggle(double mouseX, double mouseY) {
        if (!panelMode()) return false;
        int[] r = sidebarToggleRect();
        if (mouseX < r[0] - 2 || mouseX > r[0] + r[2] + 2) return false;
        if (mouseY < r[1] || mouseY > r[1] + r[3]) return false;
        sidebarFolded = !sidebarFolded;
        return true;
    }

    /** Floating mode only: the window can be dragged by its header and resized from the corner. */
    private boolean floatWindowMode() {
        return ModClientConfig.CONFIG.chatLayoutMode.get() == 2;
    }

    /** Panel-local corner rect used as the resize handle. */
    private int[] floatGripRect() {
        return new int[]{this.width - FLOAT_GRIP, this.height - FLOAT_GRIP, FLOAT_GRIP, FLOAT_GRIP};
    }

    /**
     * Which edges the press is grabbing, as a bitmask: 1 left, 2 right, 4 top, 8 bottom. A corner
     * grabs two edges, which is what makes the window feel like a desktop one.
     */
    private int floatResizeEdges(int localX, int localY) {
        int edges = 0;
        if (localX <= FLOAT_GRIP) edges |= 1;
        if (localX >= this.width - FLOAT_GRIP) edges |= 2;
        if (localY <= FLOAT_GRIP) edges |= 4;
        if (localY >= this.height - FLOAT_GRIP) edges |= 8;
        return edges;
    }

    /**
     * Starts a move or resize gesture. Header drags move the window, the bottom-right corner
     * resizes it; the numbers are captured up front so the drag stays relative to its origin.
     */
    private boolean mousePressedFloatWindow(double localX, double localY) {
        if (!floatWindowMode()) return false;
        int edges = floatResizeEdges((int) localX, (int) localY);
        // The title bar moves the window, but its corners belong to the resize handles, so a
        // window can still be widened by grabbing the top edge near either side
        boolean inTitle = localY < 14 && localX > FLOAT_GRIP && localX < this.width - FLOAT_GRIP;
        if (edges == 0 && !inTitle) return false;
        floatDragMode = (edges != 0 && !inTitle) ? 2 : 1;
        // A title drag only moves; keep the edges at zero so resize maths never runs
        floatDragEdges = floatDragMode == 2 ? edges : 0;
        // Stored in window space so the drag delta matches what mouseDragged reports
        floatDragStartMouseX = (int) localX + panelOriginX;
        floatDragStartMouseY = (int) localY + panelOriginY;
        floatDragStartX = panelOriginX;
        floatDragStartY = panelOriginY;
        floatDragStartW = this.width;
        floatDragStartH = this.height;
        return true;
    }

    /**
     * Applies the active gesture and writes the result back to config, so a resize survives
     * reopening the chat. Coordinates stay in window space while the panel itself is translated.
     */
    private void mouseDraggedFloatWindow(double mouseX, double mouseY) {
        if (floatDragMode == 0) return;
        // Window bounds, never a child screen: its size is unrelated to the panel's space
        int fullW = (int) (minecraft != null ? minecraft.getWindow().getGuiScaledWidth() : this.width + panelOriginX);
        int fullH = (int) (minecraft != null ? minecraft.getWindow().getGuiScaledHeight() : this.height + panelOriginY);
        int dx = (int) mouseX - floatDragStartMouseX;
        int dy = (int) mouseY - floatDragStartMouseY;

        if (floatDragMode == 1) {
            panelOriginX = clampInt(floatDragStartX + dx, 0, Math.max(0, fullW - this.width));
            panelOriginY = clampInt(floatDragStartY + dy, 0, Math.max(0, fullH - this.height));
        } else {
            // Each grabbed edge moves independently, so corners grow in both directions at once
            int left = floatDragStartX;
            int top = floatDragStartY;
            int right = floatDragStartX + floatDragStartW;
            int bottom = floatDragStartY + floatDragStartH;
            if ((floatDragEdges & 1) != 0) left = clampInt(left + dx, 0, right - FLOAT_MIN_W);
            if ((floatDragEdges & 2) != 0) right = clampInt(right + dx, left + FLOAT_MIN_W, fullW);
            if ((floatDragEdges & 4) != 0) top = clampInt(top + dy, 0, bottom - FLOAT_MIN_H);
            if ((floatDragEdges & 8) != 0) bottom = clampInt(bottom + dy, top + FLOAT_MIN_H, fullH);
            panelOriginX = left;
            panelOriginY = top;
            this.width = Math.max(FLOAT_MIN_W, right - left);
            this.height = Math.max(FLOAT_MIN_H, bottom - top);
        }
        syncInputGeometry();
        persistFloatGeometry(fullW, fullH);
    }

    private void mouseReleasedFloatWindow() {
        floatDragMode = 0;
    }

    /** Stores the panel position in thousandths and its size in pixels, matching the config. */
    private void persistFloatGeometry(int fullW, int fullH) {
        if (fullW <= 0 || fullH <= 0) return;
        // Position in thousandths so it survives a window resize; size in pixels so it does not
        ModClientConfig.CONFIG.chatFloatX.set(panelOriginX * 1000 / fullW);
        ModClientConfig.CONFIG.chatFloatY.set(panelOriginY * 1000 / fullH);
        ModClientConfig.CONFIG.chatFloatPxW.set(this.width);
        ModClientConfig.CONFIG.chatFloatPxH.set(this.height);
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** The panel needs its own surface, since the world shows through around it. */
    private void drawPanelShell(GuiGraphics g) {
        Ui.fillRoundedRectCorners(g, 0, 0, this.width, this.height, 6, Theme.screenBgSolid(),
                Ui.CORNER_TL | Ui.CORNER_TR | Ui.CORNER_BR);
        // The picture sits above the flat fill but below every control, so text keeps its contrast.
        // The pose is already translated into the panel, so the panel origin goes along for the
        // scissor, which works in window space.
        if (cn.sarskin.ChatSphere.client.background.ChatBackgroundRenderer.active()) {
            cn.sarskin.ChatSphere.client.background.ChatBackgroundRenderer.draw(
                    g, 0, 0, this.width, this.height, panelOriginX, panelOriginY);
        }
        if (Theme.popupBorderVisible()) {
            Ui.renderRoundedOutlineCorners(g, 0, 0, this.width, this.height, 6, Theme.popupOutline(),
                    Ui.CORNER_TL | Ui.CORNER_TR | Ui.CORNER_BR);
        }
        // Two short strokes mark the corner as draggable, the usual window resize affordance
        if (floatWindowMode()) {
            int c = Theme.textInactive();
            int gx = this.width - 3;
            int gy = this.height - 3;
            for (int i = 0; i < 3; i++) {
                int len = 4 + i * 4;
                g.fill(gx - len, gy - i * 4 - 1, gx, gy - i * 4, c);
            }
        }
    }

    /** Messages already loaded are pre-existing and never animate. */
    private void seedMsgSpawns() {
        msgSpawnMs.clear();
        for (ChatMessageData m : ChatHistoryManager.getInstance().snapshotAllMessages()) {
            msgSpawnMs.put(m, 0L);
        }
    }

    private void refreshOnlinePlayers() {
        Minecraft mc = Minecraft.getInstance();
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        onlinePlayers.clear();
        if (mc.getConnection() != null && mc.player != null) {
            history.syncOnlinePlayers(mc.getConnection().getOnlinePlayers());
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                onlinePlayers.put(info.getProfile().getId().toString(), info);
            }
        } else {
            history.syncOnlinePlayers(List.of());
        }
    }

    private void onCommandInputChanged(String value) {
        if (this.commandSuggestions != null && COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            this.commandSuggestions.setAllowSuggestions(true);
            this.commandSuggestions.updateCommandInfo();
        }
        // No mention popup in the console (@a/@e/@p are command selectors)
        if (!COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            mentionPopup.update(value, onlinePlayers);
        }
        if (!value.isEmpty()) sendTypingPing();
    }

    /** Typing ping throttle; only sent where the server can relay it. */
    private void sendTypingPing() {
        if (!ModClientConfig.CONFIG.typingIndicator.get()) return;
        if (this.minecraft == null || this.minecraft.getConnection() == null) return;
        ChatMessageData.ConversationType type = ChatHistoryManager.getInstance().getConversationType(currentConversation);
        if (type == ChatMessageData.ConversationType.COMMAND) return;
        long now = System.currentTimeMillis();
        if (now - lastTypingSent < TYPING_INTERVAL_MS) return;
        lastTypingSent = now;
        this.minecraft.getConnection().getConnection().send(
                new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                        new ServerboundTypingPayload(currentConversation, type.name())));
    }

    private void onSearchChanged(String query) {
        searchQuery = query;
        if (query.isEmpty()) {
            searchResults = List.of();
            searchResultIndex = -1;
            return;
        }
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        searchResults = history.searchMessages(currentConversation, query);
        searchResultIndex = searchResults.isEmpty() ? -1 : 0;
    }

    @Override
    public void tick() {
        super.tick();
        if (openedWhileSleeping && minecraft.player != null && !minecraft.player.isSleeping()) {
            onClose();
            return;
        }
        if (++refreshTimerTicks >= 20) {
            refreshTimerTicks = 0;
            refreshOnlinePlayers();
            ChatHistoryManager.getInstance().refreshPrivateConversationDisplayNames();
            fallBackFromMissingChannel();
        }
        if (scrollOffset <= 1
                && ChatHistoryManager.getInstance().getUnreadCount(currentConversation) > 0) {
            ChatHistoryManager.getInstance().markConversationRead(currentConversation);
        }
        if (replyHighlightTicks > 0 && --replyHighlightTicks == 0) {
            replyHighlightTarget = -1;
        }
        copyToast.tick();
    }

    /** Moves to #general when the open channel was deleted by its owner or left here. */
    private void fallBackFromMissingChannel() {
        if (COMMAND_CONVERSATION_ID.equals(currentConversation)) return;
        // Private conversations are keyed by the two uuids, not by a channel id
        if (currentConversation.contains(":")) return;
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        if (!history.isServerConnected() || history.hasChannel(currentConversation)) return;
        // A server that hides #general still leaves the first readable channel as a resting place
        List<String> channels = history.getChannels();
        currentConversation = channels.contains(ChatHistoryManager.DEFAULT_CHANNEL_ID)
                ? ChatHistoryManager.DEFAULT_CHANNEL_ID
                : (channels.isEmpty() ? ChatHistoryManager.DEFAULT_CHANNEL_ID : channels.get(0));
        sidebarPrivateMode = false;
        voicePlayerCache.clear();
        scrollOffset = 0;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // The grip sits on the panel edge, so it is tested in window space before any shift
        if (button == 0 && mousePressedFloatWindow(mouseX - panelOriginX, mouseY - panelOriginY)) {
            return true;
        }
        // Panel mode shifts drawing by the origin, so hit tests need the same shift removed
        mouseX -= panelOriginX;
        mouseY -= panelOriginY;
        if (button == 0) {
            if (mouseClickedSidebarToggle(mouseX, mouseY)) return true;
            // The banner owns its band only, and never while a menu is open
            if (pinnedBannerHit && contextType == CTX_NONE
                    && mouseY >= chatAreaTop() - PINNED_BAR_H && mouseY < chatAreaTop()) {
                if (jumpToPinnedMessage(pinnedBannerMsgId)) return true;
            }
            if (consoleTabClicked(mouseX, mouseY)) return true;
            boolean popupOpen = emojiPanel.visible || itemPickerPanel.visible || quickPhrasesPanel.visible
                    || emojiAutoComplete.visible || mentionPopup.visible || contextType != CTX_NONE;
            if (!popupOpen) {
            synchronized (linkCardHits) {
                for (LinkCardHit hit : linkCardHits) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        openLinkCard(hit.url);
                        return true;
                    }
                }
            }
            synchronized (imageHits) {
                for (ImageHit hit : imageHits) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        openImageViewer(hit.id);
                        return true;
                    }
                }
            }
            }
            if (showSearch && searchInput != null && searchInput.isVisible()) {
                int barY = HEADER_BAR_HEIGHT + 6;
                int barH = 20;
                int areaLeft = chatLeft() + 2;
                int areaRight = this.width;
                if (mouseX >= searchInput.getX() && mouseX <= searchInput.getX() + searchInput.getWidth()
                        && mouseY >= searchInput.getY() && mouseY <= searchInput.getY() + searchInput.getHeight()) {
                    setFocused(searchInput);
                    input.setFocused(false);
                    return true;
                }
                int closeX = areaRight - 18;
                if (mouseX >= closeX && mouseX <= closeX + 14 && mouseY >= barY + 3 && mouseY <= barY + 17) {
                    showSearch = false;
                    searchInput.setVisible(false);
                    searchQuery = "";
                    searchResults = List.of();
                    searchResultIndex = -1;
                    setFocused(input);
                    return true;
                }
                if (!searchResults.isEmpty() && mouseY >= barY && mouseY <= barY + barH && mouseX >= areaLeft && mouseX <= closeX) {
                    searchResultIndex = (searchResultIndex + 1) % searchResults.size();
                    scrollToMessageIndex(searchResults.get(searchResultIndex));
                    return true;
                }
            }

            int toolbarY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H;
            int btnH = TOOLBAR_HEIGHT - 2;
            int btnY = toolbarY + 1;
            if (mouseY >= toolbarY && mouseY <= toolbarY + TOOLBAR_HEIGHT) {
                int btnX = chatLeft() + 4;
                if (mouseX >= btnX && mouseX <= btnX + btnH) {
                    emojiPanel.toggle();
                    quickPhrasesPanel.visible = false;
                    return true;
                }
                btnX += btnH + 2;
                if (mouseX >= btnX && mouseX <= btnX + btnH) {
                    quickPhrasesPanel.toggle();
                    emojiPanel.visible = false;
                    return true;
                }
                btnX += btnH + 2;
                if (mouseX >= btnX && mouseX <= btnX + btnH) {
                    showSearch = !showSearch;
                    searchInput.setVisible(showSearch);
                    if (showSearch) { setFocused(searchInput); input.setFocused(false); }
                    else { setFocused(input); }
                    emojiPanel.visible = false;
                    quickPhrasesPanel.visible = false;
                    return true;
                }
                btnX += btnH + 2;
                if (mouseX >= btnX && mouseX <= btnX + btnH) {
                    if (minecraft != null) {
                        minecraft.setScreen(new BlockListScreen(this));
                    }
                    return true;
                }
                btnX += btnH + 2;
                if (mouseX >= btnX && mouseX <= btnX + btnH) {
                    itemPickerPanel.toggle();
                    emojiPanel.visible = false;
                    quickPhrasesPanel.visible = false;
                    return true;
                }
                if (ModVoiceMessagesIntegration.canSendVoiceMessages()) {
                    btnX += btnH + 2;
                    if (mouseX >= btnX && mouseX <= btnX + btnH) {
                        if (isMainChatLocked(currentConversation)) {
                            if (this.minecraft != null && this.minecraft.player != null) {
                                this.minecraft.player.displayClientMessage(
                                    Component.translatable("screen.chatsphere.mod_chat.main_chat_disabled"), false);
                            }
                            return true;
                        }
                        ChatHistoryManager history = ChatHistoryManager.getInstance();
                        ChatMessageData.ConversationType convType = history.getConversationType(currentConversation);
                        if (convType == ChatMessageData.ConversationType.CHANNEL || convType == ChatMessageData.ConversationType.PRIVATE) {
                            // All conversations relay through us, so the sender sees the row at once.
                            ModVoiceMessagesIntegration.setPendingVoice(currentConversation, convType.name());
                            ModVoiceMessagesIntegration.openRecordingScreen(this, btnX, this.height - btnY + 1, "chatsphere_internal");
                        } else {
                            String target = resolveVoiceTarget();
                            ModVoiceMessagesIntegration.openRecordingScreen(this, btnX, this.height - btnY + 1, target);
                        }
                        return true;
                    }
                }
            }

            int emojiPanelX = chatLeft() + 4;
            int emojiPanelY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - emojiPanel.panelH() - 4;
            if (emojiPanel.mouseClicked(mouseX, mouseY, button, emojiPanelX, emojiPanelY, input)) return true;

            if (itemPickerPanel.visible) {
                int ipY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - ItemPickerPanel.ITEM_PICKER_PANEL_H - 4;
                if (itemPickerPanel.mouseClicked(mouseX, mouseY, button, chatLeft() + 4, ipY)) {
                    if (itemPickerPanel.selectedItemNbt != null && !itemPickerPanel.selectedItemNbt.isEmpty()) {
                        pendingItemNbt = itemPickerPanel.selectedItemNbt;
                        input.setValue("[" + (itemPickerPanel.selectedSlotIndex + 1) + "]");
                    }
                    return true;
                }
            }

            // Same placement the renderer uses; a hand-rolled copy drifted and missed the input box
            int qpPanelY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - 4 - quickPhrasesPanel.panelH();
            if (quickPhrasesPanel.mouseClicked(mouseX, mouseY, button, chatLeft() + 4, qpPanelY, input)) return true;

            if (replyBar.mouseClicked(mouseX, mouseY, chatLeft(), this.width, 0, false)) {
                replyHighlightTarget = -1;
                return true;
            }
            if (replyBar.isOnBody(mouseX, mouseY, chatLeft(), this.width, 0, false)) {
                replyHighlightTarget = replyBar.targetIndex;
                replyHighlightTicks = 100;
                scrollToMessageIndex(replyBar.targetIndex);
                return true;
            }

            synchronized (replyQuoteHitBoxes) {
                for (ReplyQuoteHit hit : replyQuoteHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        ChatHistoryManager history = ChatHistoryManager.getInstance();
                        List<ChatMessageData> msgs = history.getMessagesByConversation(currentConversation);
                        for (int i = msgs.size() - 1; i >= 0; i--) {
                            ChatMessageData m = msgs.get(i);
                            if (m.senderName().getString().equals(hit.replySender)) {
                                String mContent = m.content().getString();
                                if (mContent.equals(hit.replyContent) || quoteTextFor(m).equals(hit.replyContent)) {
                                    replyHighlightTarget = history.getMessageIndex(m);
                                    replyHighlightTicks = 100;
                                    scrollToMessageIndex(replyHighlightTarget);
                                    return true;
                                }
                            }
                        }
                    }
                }
            }

            if (!COMMAND_CONVERSATION_ID.equals(currentConversation)
                    && mentionPopup.mouseClicked(mouseX, mouseY, button, input)) return true;

            if (!COMMAND_CONVERSATION_ID.equals(currentConversation)
                    && emojiAutoComplete.mouseClicked(mouseX, mouseY, button, input)) return true;
        }

        if (button == 0 && COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            synchronized (cmdHitBoxes) {
                for (CommandHit hit : cmdHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        if (handleComponentClick(hit.component, (int) mouseX - hit.x)) return true;
                    }
                }
            }
        }

        if (button == 0) {
            synchronized (voiceHitBoxes) {
                for (VoiceHit hit : voiceHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        if (ModVoiceMessagesIntegration.handlePlaybackClick(hit.playbackPlayer, (int) mouseX, (int) mouseY, button))
                            return true;
                    }
                }
            }
        }

        if (button == 1 && Theme.stream()) {
            synchronized (avatarHitBoxes) {
                for (AvatarHit hit : avatarHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        contextType = CTX_AVATAR;
                        contextMsgIndex = 0;
                        contextMenuName = hit.senderName();
                        contextMenuUuid = hit.senderUuid();
                        contextMenuX = (int) mouseX;
                        contextMenuY = (int) mouseY;
                        return true;
                    }
                }
            }
        }

        if (button == 1) {
            synchronized (bubbleHitBoxes) {
                for (int i = bubbleHitBoxes.size() - 1; i >= 0; i--) {
                    BubbleHit hit = bubbleHitBoxes.get(i);
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        contextType = CTX_BUBBLE;
                        contextMsgIndex = hit.globalIndex;
                        contextMenuX = (int) mouseX;
                        contextMenuY = (int) mouseY;
                        return true;
                    }
                }
            }
        }

        if (button == 0 && contextType == CTX_BUBBLE) {
            handleContextMenuClick((int) mouseX, (int) mouseY);
            return true;
        }
        if (button == 0 && contextType == CTX_AVATAR) {
            handleContextMenuClick((int) mouseX, (int) mouseY);
            return true;
        }
        if (contextType != CTX_NONE) { contextType = CTX_NONE; contextMsgIndex = -1; return true; }

        if (button == 0) {
            synchronized (richTextHitBoxes) {
                for (RichTextHit hit : richTextHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        if (handleComponentClick(hit.component, (int) mouseX - hit.x)) return true;
                    }
                }
            }
        }

        if (COMMAND_CONVERSATION_ID.equals(currentConversation)
                && this.commandSuggestions != null
                && this.commandSuggestions.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }

        if (button == 0 && Theme.stream() && mouseX < railW()) {
            int rw = railW();
            int icon = railIcon();
            int iconX = (rw - icon) / 2;
            for (int i = 0; i < railItems.size(); i++) {
                RailItem item = railItems.get(i);
                int y = railItemY(i);
                if (y + icon < 0 || y > this.height) continue;
                if (mouseX >= iconX && mouseX <= iconX + icon && mouseY >= y && mouseY <= y + icon) {
                    switch (item.kind) {
                        case RK_HOME -> {
                            sidebarPrivateMode = !sidebarPrivateMode;
                            if (sidebarPrivateMode) {
                                ChatHistoryManager hist = ChatHistoryManager.getInstance();
                                // Select a private conv so the console loses its highlight
                                if (COMMAND_CONVERSATION_ID.equals(currentConversation)) {
                                    String firstPrivate = firstPrivateConversation(hist);
                                    if (firstPrivate != null) {
                                        currentConversation = firstPrivate;
                                        hist.markConversationRead(firstPrivate);
                                    }
                                }
                                voicePlayerCache.clear();
                                scrollOffset = 0;
                            }
                        }
                        case RK_GROUP -> {
                            if (item.channelId == null) break;
                            ChatHistoryManager hist = ChatHistoryManager.getInstance();
                            String target = item.channelId;
                            ChatDataStore.ChannelConfig cfg = hist.getChannelConfig(target);
                            if (!cfg.mainChatEnabled && !cfg.defaultSubChannel.isEmpty()) {
                                String def = target + "/" + cfg.defaultSubChannel;
                                if (hist.getChannels().contains(def) || hist.hasConversation(def)) {
                                    target = def;
                                }
                            }
                            railSelectedGroup = item.channelId;
                            sidebarPrivateMode = false;
                            currentConversation = target;
                            hist.markConversationRead(target);
                            voicePlayerCache.clear();
                            scrollOffset = 0;
                        }
                        case RK_CONSOLE -> {
                            ChatHistoryManager hist = ChatHistoryManager.getInstance();
                            currentConversation = COMMAND_CONVERSATION_ID;
                            cmdHistoryEntries.clear();
                            cmdHistoryEntries.addAll(localCommandHistory(hist));
                            cmdHistoryPos = cmdHistoryEntries.size();
                            hist.markConversationRead(COMMAND_CONVERSATION_ID);
                            voicePlayerCache.clear();
                            scrollOffset = 0;
                        }
                        case RK_EXPLORE -> {
                            if (this.minecraft != null) { this.onClose(); this.minecraft.setScreen(new ExploreServersScreen(this)); }
                        }
                        case RK_JOIN -> {
                            if (this.minecraft != null) { this.onClose(); this.minecraft.setScreen(new JoinChannelScreen(this)); }
                        }
                        case RK_CREATE -> {
                            if (this.minecraft != null) { this.onClose(); this.minecraft.setScreen(new CreateChannelScreen(this)); }
                        }
                        case RK_ADDONS -> {
                            if (this.minecraft != null) {
                                this.onClose();
                                this.minecraft.setScreen(new AddonCenterScreen(this));
                            }
                        }
                        default -> { }
                    }
                    return true;
                }
            }
        }

        if (button == 0 && mouseX >= sidebarLeft() && mouseX < chatLeft()) {
            int yOffset = SIDEBAR_TOP - sidebarScroll;
            int headerIdx = 0;
            for (int i = 0; i < sidebarEntries.size(); i++) {
                SidebarEntry entry = sidebarEntries.get(i);
                if (entry.isHeader) {
                    if (headerIdx == 0 && !(Theme.stream() && sidebarPrivateMode)) {
                        int plusX = chatLeft() - 6 - 10;
                        int plusY = yOffset + (SIDEBAR_ITEM_HEIGHT - 8) / 2;
                        if (mouseX >= plusX && mouseX <= plusX + 10 && mouseY >= plusY && mouseY <= plusY + 10) {
                            if (this.minecraft != null) { this.onClose(); this.minecraft.setScreen(new CreateChannelScreen(this)); }
                            return true;
                        }
                        int joinX = plusX - 14;
                        if (mouseX >= joinX && mouseX <= joinX + 10 && mouseY >= plusY && mouseY <= plusY + 10) {
                            if (this.minecraft != null) { this.onClose(); this.minecraft.setScreen(new JoinChannelScreen(this)); }
                            return true;
                        }
                        int exploreX = joinX - 14;
                        if (mouseX >= exploreX && mouseX <= exploreX + 10 && mouseY >= plusY && mouseY <= plusY + 10) {
                            if (this.minecraft != null) { this.onClose(); this.minecraft.setScreen(new ExploreServersScreen(this)); }
                            return true;
                        }
                    }
                    headerIdx++;
                    yOffset += SIDEBAR_HEADER_HEIGHT;
                    continue;
                }
                int rowTop = yOffset;
                int rowBottom = yOffset + SIDEBAR_ITEM_HEIGHT;
                if (entry.indent > 0) {
                    rowTop = yOffset + 2;
                    rowBottom = yOffset + 2 + (SIDEBAR_ITEM_HEIGHT - 4);
                }
                if (mouseY >= rowTop && mouseY < rowBottom) {
                    // Voice captions and occupant rows are labels, not targets
                    if (entry.voiceGroup || entry.voiceMember) return true;
                    // Must run before the channel branch, or the gear opens a bad card.
                    if (entry.conversationId != null && entry.conversationId.startsWith(VOICE_ROOM_PREFIX)) {
                        handleVoiceRoomClick(entry.conversationId);
                        return true;
                    }
                    if (entry.type == ChatMessageData.ConversationType.CHANNEL && entry.conversationId != null) {
                        int gearX = chatLeft() - 6 - CONFIG_ICON_SIZE;
                        if (mouseX >= gearX && mouseX <= gearX + CONFIG_ICON_SIZE) {
                            if (this.minecraft != null) {
                                // Everyone opens the detail card; admins edit inside it
                                this.onClose(); this.minecraft.setScreen(new ChannelInfoScreen(this, entry.conversationId));
                            }
                            return true;
                        }
                    }
                    if (entry.conversationId != null && !entry.conversationId.equals(currentConversation)) {
                        ChatHistoryManager history = ChatHistoryManager.getInstance();
                        if (entry.type == ChatMessageData.ConversationType.PRIVATE && !history.hasConversation(entry.conversationId)) {
                            history.addPrivateConversation(entry.conversationId, entry.displayName);
                        }
                        if (entry.type == ChatMessageData.ConversationType.COMMAND) {
                            cmdHistoryEntries.clear();
                            cmdHistoryEntries.addAll(localCommandHistory(history));
                            cmdHistoryPos = cmdHistoryEntries.size();
                            history.markConversationRead(COMMAND_CONVERSATION_ID);
                        }
                        if (entry.type == ChatMessageData.ConversationType.CHANNEL && history.isServerConnected()) {
                            sendChannelPacket(ServerboundChannelActionPayload.Action.JOIN_MEMBER, entry.conversationId, this.minecraft.player.getUUID());
                        }
                        String targetConversation = entry.conversationId;
                        if (entry.type == ChatMessageData.ConversationType.CHANNEL) {
                            ChatDataStore.ChannelConfig cfg = history.getChannelConfig(entry.conversationId);
                            if (!cfg.mainChatEnabled && !cfg.defaultSubChannel.isEmpty()) {
                                String def = ChatHistoryManager.subParentOf(entry.conversationId) + "/" + cfg.defaultSubChannel;
                                if (!ChatHistoryManager.isSubChannel(entry.conversationId)) {
                                    def = entry.conversationId + "/" + cfg.defaultSubChannel;
                                }
                                if (history.getChannels().contains(def) || history.hasConversation(def)) {
                                    targetConversation = def;
                                }
                            }
                        }
                        currentConversation = targetConversation;
                        voicePlayerCache.clear();
                        scrollOffset = 0;
                        if (!searchQuery.isEmpty()) {
                            searchResults = history.searchMessages(currentConversation, searchQuery);
                            searchResultIndex = searchResults.isEmpty() ? -1 : 0;
                        }
                    }
                    return true;
                }
                yOffset += SIDEBAR_ITEM_HEIGHT;
            }
        }
        if (button == 0 && mouseY >= notifBarY && mouseY < notifBarY + NOTIF_BAR_H && mouseX >= chatLeft()) {
            handleNotifBarClick();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void handleNotifBarClick() {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        history.markConversationRead(currentConversation);
        scrollOffset = 0;
    }

    private boolean closed;

    /** Persist input, last conversation and history; safe to run once. */
    private void persistState() {
        // Keep the floating rect, so switching layout modes or reopening lands on the size the
        // player last dragged the window to, not on the default
        if (ModClientConfig.CONFIG.chatLayoutMode.get() == 2) {
            persistFloatGeometry(
                    (int) minecraft.getWindow().getGuiScaledWidth(),
                    (int) minecraft.getWindow().getGuiScaledHeight());
        }
        if (minecraft.player != null && minecraft.player.connection != null && minecraft.player.isSleeping()) {
            minecraft.player.connection.send(new ServerboundPlayerCommandPacket(
                    minecraft.player, ServerboundPlayerCommandPacket.Action.STOP_SLEEPING));
        }
        wrappedLinesCache.clear();
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        if (ModClientConfig.CONFIG.preserveInput.get()) {
            history.setSavedInput(input.getValue());
        }
        history.setLastConversation(currentConversation);
        history.saveNow();
    }

    @Override
    public void onClose() {
        if (closed) return;
        closed = true;
        persistState();
        super.onClose();
    }

    @Override
    public void removed() {
        super.removed();
        // setScreen() bypasses onClose(); persist here too, without setScreen(null)
        if (!closed) {
            closed = true;
            persistState();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && minecraft.player != null && minecraft.player.isSleeping()) {
            if (minecraft.player.connection != null) {
                minecraft.player.connection.send(new ServerboundPlayerCommandPacket(
                        minecraft.player, ServerboundPlayerCommandPacket.Action.STOP_SLEEPING));
            }
            if (!openedWhileSleeping) {
                onClose();
            }
            return true;
        }
        boolean console = COMMAND_CONVERSATION_ID.equals(currentConversation);
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        // Suggestions win while open; history only gets the arrows when the popup is closed
        if (console && (keyCode == 265 || keyCode == 264)
                && input != null && input.isFocused()
                && (searchInput == null || !searchInput.isFocused())) {
            if (this.commandSuggestions != null && this.commandSuggestions.isVisible()
                    && this.commandSuggestions.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            if (!ctrl) {
                moveInHistory(keyCode == 265 ? -1 : 1);
                if (this.commandSuggestions != null) this.commandSuggestions.updateCommandInfo();
            }
            return true;
        }
        if (console && this.commandSuggestions != null
                && this.commandSuggestions.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }

        if (showSearch && searchInput != null && searchInput.isFocused()) {
            if (keyCode == 256) {
                showSearch = false;
                searchInput.setVisible(false);
                searchQuery = "";
                searchResults = List.of();
                searchResultIndex = -1;
                setFocused(input);
                return true;
            }
            if ((keyCode == 257 || keyCode == 335) && !searchResults.isEmpty()) {
                searchResultIndex = (searchResultIndex + 1) % searchResults.size();
                scrollToMessageIndex(searchResults.get(searchResultIndex));
                return true;
            }
        }

        if (!COMMAND_CONVERSATION_ID.equals(currentConversation)
                && emojiAutoComplete.keyPressed(keyCode, input)) return true;

        if (emojiPanel.keyPressed(keyCode, scanCode, modifiers)) return true;

        if (!COMMAND_CONVERSATION_ID.equals(currentConversation)
                && mentionPopup.keyPressed(keyCode, input)) return true;

        if (quickPhrasesPanel.keyPressed(keyCode, scanCode, modifiers)) return true;

        // ESC - close panels first, then screen
        if (keyCode == 256) {
            if (emojiPanel.visible) { emojiPanel.visible = false; return true; }
            if (emojiAutoComplete.visible) { emojiAutoComplete.visible = false; return true; }
            if (quickPhrasesPanel.visible) { quickPhrasesPanel.visible = false; return true; }
            this.onClose();
            this.minecraft.setScreen(null);
            return true;
        }

        if (super.keyPressed(keyCode, scanCode, modifiers)) {
            if (!COMMAND_CONVERSATION_ID.equals(currentConversation)) {
                emojiAutoComplete.update(input.getValue());
            }
            return true;
        }
        if (keyCode == 257 || keyCode == 335) {
            // a bare image URL stays in the box until the download succeeds
            if (!sendMessage(this.input.getValue())) this.input.setValue("");
            return true;
        }
        if (keyCode == 265) {
            if (!(console && ctrl)) moveInHistory(-1);
            return true;
        }
        if (keyCode == 264) {
            if (!(console && ctrl)) moveInHistory(1);
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (emojiPanel.charTyped(codePoint)) return true;
        if (quickPhrasesPanel.charTyped(codePoint, modifiers)) return true;
        boolean handled = super.charTyped(codePoint, modifiers);
        if (input != null && input.isFocused() && !COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            emojiAutoComplete.update(input.getValue());
        }
        return handled;
    }

    /** True when the channel's main chat is disabled and no usable sub-channel exists. */
    private boolean isMainChatLocked(String conversationId) {
        if (conversationId == null) return false;
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        if (history.getConversationType(conversationId) != ChatMessageData.ConversationType.CHANNEL) return false;
        if (ChatHistoryManager.isSubChannel(conversationId)) return false;
        ChatDataStore.ChannelConfig cfg = history.getChannelConfig(conversationId);
        return !cfg.mainChatEnabled && cfg.defaultSubChannel.isEmpty();
    }

    /** True when this player may not post in the open channel because it is read-only. */
    private boolean readOnlyForMe() {
        if (COMMAND_CONVERSATION_ID.equals(currentConversation)) return false;
        if (currentConversation.contains(":")) return false;
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        if (!history.isReadOnly(currentConversation)) return false;
        if (minecraft == null || minecraft.player == null) return false;
        return !history.isAdmin(currentConversation, minecraft.player.getUUID());
    }

    /** Returns true when the text went to the image downloader instead of the chat, so the input stays put. */
    private boolean sendMessage(String text) {
        text = cn.sarskin.ChatSphere.client.emoji.EmojiRegistry.shortcodesToUnicode(text);
        text = text.trim();
        if (text.isEmpty()) return false;
        if (IMAGE_URL.matcher(text).matches() && ChatImageClient.uploadFromUrl(text)) return true;
        if (text.startsWith("#") && text.length() > 1 && ModServerConfig.CONFIG.enableChannels.get()) {
            String newChannel = text.substring(1).trim();
            if (!newChannel.isEmpty()) {
                String channelId = "#" + newChannel;
                ChatHistoryManager history = ChatHistoryManager.getInstance();
                UUID ownerUuid = this.minecraft != null && this.minecraft.player != null
                        ? this.minecraft.player.getUUID() : null;
                if (ownerUuid != null && history.isServerConnected()) {
                    sendChannelPacket(ServerboundChannelActionPayload.Action.CREATE, channelId, ownerUuid);
                } else {
                    history.addChannel(channelId, ownerUuid);
                }
                currentConversation = channelId;
                voicePlayerCache.clear();
                if (this.minecraft.player != null) {
                    this.minecraft.player.displayClientMessage(
                            Component.translatable("screen.chatsphere.mod_chat.switched_channel", newChannel), false);
                }
            }
            this.input.setValue("");
            return false;
        }

        String stripped = text.startsWith("/") ? text.substring(1) : text;
        if (stripped.startsWith("msg ") || stripped.startsWith("tell ") || stripped.startsWith("w ")) {
            String[] parts = stripped.split(" ", 3);
            if (parts.length >= 3) {
                String targetName = parts[1];
                String msgText = parts[2];
                UUID localUuid = this.minecraft.player.getUUID();
                PlayerInfo targetInfo = null;
                for (PlayerInfo info : onlinePlayers.values()) {
                    if (info.getProfile().getName().equalsIgnoreCase(targetName)) {
                        targetInfo = info;
                        break;
                    }
                }
                if (targetInfo != null) {
                    UUID targetUuid = targetInfo.getProfile().getId();
                    String convId = localUuid.compareTo(targetUuid) < 0
                            ? localUuid + ":" + targetUuid
                            : targetUuid + ":" + localUuid;
                    currentConversation = convId;
                    voicePlayerCache.clear();
                    ChatHistoryManager history = ChatHistoryManager.getInstance();
                    history.addPrivateConversation(convId, Component.literal(targetInfo.getProfile().getName()));
                    this.minecraft.player.connection.sendCommand("msg " + targetName + " " + msgText);
                    history.addMessage(
                            Component.literal(this.minecraft.player.getName().getString()),
                            localUuid,
                            Component.literal(msgText),
                            convId,
                            ChatMessageData.ConversationType.PRIVATE,
                            true);
                    this.input.setValue("");
                    this.scrollOffset = 0;
                    this.consoleTabIndex = lastConsoleTabIndex;
                    return false;
                }
            }
        }

        ChatHistoryManager history = ChatHistoryManager.getInstance();
        ChatMessageData.ConversationType currentType = history.getConversationType(currentConversation);
        String replyText = replyBar.replyText;
        String replySender = replyBar.replySender;
        String localItemNbt = pendingItemNbt;

        if (currentType == ChatMessageData.ConversationType.COMMAND) {
            this.minecraft.player.connection.sendCommand(stripped);
            history.addCommandEntry(this.minecraft.player.getUUID(), stripped);
            cmdHistoryEntries.add(stripped);
            cmdHistoryPos = cmdHistoryEntries.size();
            history.addCommandMessage(
                    Component.literal(stripped),
                    this.minecraft.player.getUUID(),
                    Component.literal(""),
                    true);
            // Persist to server for cross-session sync
            if (history.isServerConnected()) {
                this.minecraft.player.connection.getConnection().send(
                    new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                            new ServerboundCommandMessagePayload(
                                    Component.Serializer.toJson(Component.literal(stripped), RegistryAccess.EMPTY),
                                    this.minecraft.player.getUUID(), true)));
            }
        } else if (currentType == ChatMessageData.ConversationType.PRIVATE) {
            sentHistory.add(text);
            historyPos = sentHistory.size();
            if (history.isServerConnected()) {
                sendChannelChatPacket(currentConversation, text, replyText, replySender);
            } else {
                String targetUuidStr = currentConversation;
                if (currentConversation.contains(":")) {
                    String[] parts = currentConversation.split(":");
                    String localStr = this.minecraft.player.getUUID().toString();
                    targetUuidStr = parts[0].equals(localStr) ? parts[1] : parts[0];
                }
                PlayerInfo info = targetUuidStr.length() == 36 ? onlinePlayers.get(targetUuidStr) : null;
                String targetName = info != null ? info.getProfile().getName() : targetUuidStr;
                this.minecraft.player.connection.sendCommand("msg " + targetName + " " + text);
            }
            history.addMessage(
                    Component.literal(this.minecraft.player.getName().getString()),
                    this.minecraft.player.getUUID(),
                    Component.literal(text),
                    currentConversation,
                    ChatMessageData.ConversationType.PRIVATE,
                    true,
                    replyText, replySender,
                    localItemNbt);
        } else {
            if (history.isServerConnected() && currentType == ChatMessageData.ConversationType.CHANNEL) {
                var cfg = history.getChannelConfig(currentConversation);
                if (isMutedEntry(cfg.mutedPlayers, this.minecraft.player.getUUID().toString())) {
                    this.minecraft.player.displayClientMessage(
                        Component.translatable("chatsphere.mute.feedback"), false);
                    this.input.setValue("");
                    return false;
                }
                if (isMainChatLocked(currentConversation)) {
                    this.minecraft.player.displayClientMessage(
                        Component.translatable("screen.chatsphere.mod_chat.main_chat_disabled"), false);
                    this.input.setValue("");
                    return false;
                }
                // Local countdown mirror; the server re-checks authoritatively
                if (cfg.slowModeSeconds > 0) {
                    String smKey = currentConversation + "|" + this.minecraft.player.getUUID();
                    Long smLast = slowModeLastSent.get(smKey);
                    long smRemain = smLast == null ? 0
                            : cfg.slowModeSeconds * 1000L - (System.currentTimeMillis() - smLast);
                    if (smRemain > 0) {
                        this.minecraft.player.displayClientMessage(
                            Component.translatable("chatsphere.slowmode.feedback", (smRemain + 999) / 1000), false);
                        this.input.setValue("");
                        return false;
                    }
                    slowModeLastSent.put(smKey, System.currentTimeMillis());
                }
            }
            sentHistory.add(text);
            historyPos = sentHistory.size();
            if (history.isServerConnected()) {
                sendChannelChatPacket(currentConversation, text, replyText, replySender);
            } else {
                this.minecraft.player.connection.sendChat(text);
            }
            history.addMessage(
                    Component.literal(this.minecraft.player.getName().getString()),
                    this.minecraft.player.getUUID(),
                    Component.literal(text),
                    currentConversation,
                    ChatMessageData.ConversationType.CHANNEL,
                    true,
                    replyText, replySender,
                    localItemNbt);
        }

        replyBar.clear();
        replyHighlightTarget = -1;
        this.input.setValue("");
        this.scrollOffset = 0;
        this.consoleTabIndex = lastConsoleTabIndex;
        return false;
    }

    /**
     * Command history for this client. The per-uuid map misses entries after a relaunch
     * because the screen can open before the player is known, so the local list is preferred.
     */
    private static List<String> localCommandHistory(ChatHistoryManager h) {
        List<String> local = h.getLocalCommandHistory();
        if (!local.isEmpty()) return local;
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null ? h.getCommandHistory(mc.player.getUUID()) : new ArrayList<>();
    }

    private void moveInHistory(int direction) {
        if (COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            int newPos = cmdHistoryPos + direction;
            if (newPos < 0 || newPos > cmdHistoryEntries.size()) return;
            if (cmdHistoryPos == cmdHistoryEntries.size()) {
                // First step into history: keep what was being typed so it can come back
                draftBeforeHistory = this.input.getValue();
            }
            cmdHistoryPos = newPos;
            this.input.setValue(newPos == cmdHistoryEntries.size()
                    ? draftBeforeHistory
                    : cmdHistoryEntries.get(newPos));
        } else {
            int newPos = historyPos + direction;
            if (newPos < 0 || newPos > sentHistory.size()) return;
            if (historyPos == sentHistory.size()) {
                draftBeforeHistory = this.input.getValue();
            }
            historyPos = newPos;
            this.input.setValue(newPos == sentHistory.size()
                    ? draftBeforeHistory
                    : sentHistory.get(newPos));
        }
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (floatDragMode != 0) {
            // Gesture maths works in window space, so put the origin back before applying it
            mouseDraggedFloatWindow(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (floatDragMode != 0) {
            mouseReleasedFloatWindow();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        mouseX -= panelOriginX;
        mouseY -= panelOriginY;
        // Wheel up walks back to the first entries, like the message list
        if (Theme.stream() && mouseX < railW() && railMaxScroll() > 0) {
            int railStep = Math.max(8, railSlot() / 2);
            railScroll += scrollY > 0 ? -railStep : railStep;
            railScroll = Math.max(0, Math.min(railScroll, railMaxScroll()));
            return true;
        }
        if (mouseX >= sidebarLeft() && mouseX < chatLeft() && sidebarMaxScroll() > 0) {
            sidebarScroll += scrollY > 0 ? -18 : 18;
            sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll()));
            return true;
        }

        int emojiPanelX = chatLeft() + 4;
        int emojiPanelY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - emojiPanel.panelH() - 4;
        if (emojiPanel.mouseScrolled(mouseX, mouseY, emojiPanelX, emojiPanelY, scrollY)) return true;
        if (quickPhrasesPanel.mouseScrolled(scrollY)) return true;

        if (COMMAND_CONVERSATION_ID.equals(currentConversation)
                && this.commandSuggestions != null
                && this.commandSuggestions.mouseScrolled(scrollY)) {
            return true;
        }
        if (mouseX >= chatLeft() && mouseY >= chatAreaTop()) {
            int level = Math.max(1, Math.min(5, ModClientConfig.CONFIG.scrollStep.get()));
            int step = new int[]{8, 16, 24, 40, 64}[level - 1];
            int delta = (int) Math.round(Math.abs(scrollY) * step);
            if (delta == 0) delta = step;
            int maxRows = maxScrollOffset();
            if (maxRows == 0) {
                int overflow = scrollLimit().overflow();
                if (overflow > 0) {
                    if (scrollY > 0) scrollSubPx = Math.min(overflow, scrollSubPx + delta);
                    else if (scrollY < 0) scrollSubPx = Math.max(0, scrollSubPx - delta);
                    lastSubRow = 0;
                    return true;
                }
            }
            if (scrollY > 0) {
                scrollSubPx += delta;
                int guard = 0;
                while (guard++ < 200) {
                    int h = boundaryRowHeight();
                    if (scrollSubPx < h || scrollOffset >= maxScrollOffset()) break;
                    scrollSubPx -= h;
                    scrollOffset++;
                }
                if (scrollOffset >= maxScrollOffset()) scrollSubPx = 0;
            } else if (scrollY < 0) {
                scrollSubPx -= delta;
                int guard = 0;
                while (scrollSubPx < 0 && scrollOffset > 0 && guard++ < 200) {
                    scrollOffset--;
                    scrollSubPx += boundaryRowHeight();
                }
                if (scrollOffset == 0 && scrollSubPx < 0) scrollSubPx = 0;
            }
            scrollOffset = Math.max(0, Math.min(scrollOffset, maxScrollOffset()));
            lastSubRow = scrollOffset;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // A panel leaves the world visible, so it paints no window-sized backdrop of its own
        if (panelMode()) return;
        if (Theme.originalStyle() || ModClientConfig.CONFIG.backgroundBlur.get()) {
            BackgroundBlur.blurScreen(guiGraphics, width, height);
            super.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
            if (!Theme.originalStyle()) {
                guiGraphics.fill(0, 0, this.width, this.height, Theme.screenBg());
            }
        } else {
            super.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
            guiGraphics.fill(0, 0, this.width, this.height, Theme.screenBgSolid());
        }
        // Full screen paints its own window-sized backdrop, so the picture goes on top of it here.
        // Panel layouts draw the same picture inside drawPanelShell instead.
        if (cn.sarskin.ChatSphere.client.background.ChatBackgroundRenderer.active()) {
            cn.sarskin.ChatSphere.client.background.ChatBackgroundRenderer.drawScreen(
                    guiGraphics, this.width, this.height);
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        Theme.beginFrame();
        cn.sarskin.ChatSphere.client.background.ChatBackgroundImage.ensureLoaded();
        CustomEmojiRegistry.setCurrentChannel(currentConversation);
        // Sync dimensions when rendered as parent of an overlay screen
        Screen curScreen = minecraft.screen;
        if (curScreen != null && curScreen != this) {
            // Panel mode re-derives its own size, so only a full-screen chat copies the window
            if (panelMode()) {
                applyPanelLayoutAndSyncWidgets();
            } else {
                this.width = curScreen.width;
                this.height = curScreen.height;
                syncInputGeometry();
            }
        }

        // Shift the whole panel into place; every inner coordinate stays panel-relative
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(panelOriginX, panelOriginY, 0);
        if (panelMode()) drawPanelShell(guiGraphics);
        // Drawing is shifted, so hover maths has to use panel-local coordinates too
        int localMouseX = mouseX - panelOriginX;
        int localMouseY = mouseY - panelOriginY;
        super.render(guiGraphics, localMouseX, localMouseY, partialTick);

        buildSidebarEntries();
        drawRail(guiGraphics, localMouseX, localMouseY, System.currentTimeMillis());
        drawSidebar(guiGraphics, localMouseX, localMouseY);
        drawSidebarToggle(guiGraphics, localMouseX, localMouseY);

        int screenWidth = this.width;
        int screenHeight = this.height;

        drawHeaderBar(guiGraphics);
        renderConsoleTabs(guiGraphics, localMouseX, localMouseY);
        // rows scroll under the header, so keep them inside the message viewport
        int clipBottom = screenHeight - TOOLBAR_HEIGHT - INPUT_STRIP_H - MESSAGE_BOTTOM_PAD
                - (replyBar.targetIndex >= 0 ? ReplyBarWidget.BAR_HEIGHT + 2 : 0);
        // Scissor takes window coordinates while the panel draws through a translate, so the
        // clip box needs the same offset or the cut lands inside the panel
        guiGraphics.enableScissor(chatLeft() + panelOriginX, chatAreaTop() + panelOriginY,
                screenWidth + panelOriginX, clipBottom + panelOriginY);
        renderMessages(guiGraphics, localMouseX, localMouseY, screenWidth, screenHeight);
        guiGraphics.disableScissor();
        renderComponentHover(guiGraphics, localMouseX, localMouseY);
        // Outside the scissor on purpose: the banner lives in the band above the message viewport
        renderPinnedBanner(guiGraphics, localMouseX, localMouseY, chatLeft() + 4, screenWidth - 4, chatAreaTop());
        renderNotificationBar(guiGraphics, screenHeight);

        // The strip covers the toolbar and the input row together, so the box never sits on the
        // panel edge where the rounded corner would clip it
        int stripTop = screenHeight - TOOLBAR_HEIGHT - INPUT_STRIP_H;
        if (panelMode()) {
            // Bottom strip of a panel has to follow the shell corners, or it spills past them
            Ui.fillRoundedRectCorners(guiGraphics, chatLeft(), stripTop, screenWidth - chatLeft(),
                    screenHeight - stripTop, 6, Theme.toolbarBg(), Ui.CORNER_BR);
        } else {
            guiGraphics.fill(chatLeft(), stripTop, screenWidth, screenHeight, Theme.toolbarBg());
        }
        this.input.render(guiGraphics, localMouseX, localMouseY, partialTick);
        drawToolbar(guiGraphics, localMouseX, localMouseY, screenHeight, screenWidth);

        if (COMMAND_CONVERSATION_ID.equals(currentConversation) && this.commandSuggestions != null) {
            this.commandSuggestions.render(guiGraphics, localMouseX, localMouseY);
        }

        renderTooltips(guiGraphics, localMouseX, localMouseY, screenWidth, screenHeight);

        if (COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            synchronized (cmdHitBoxes) {
                for (CommandHit hit : cmdHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        renderHoverTooltip(guiGraphics, mouseX, mouseY, hit.component, (int) mouseX - hit.x);
                        break;
                    }
                }
            }
        }

        if (!emojiPanel.visible && !itemPickerPanel.visible) {
            synchronized (richTextHitBoxes) {
                for (RichTextHit hit : richTextHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        renderHoverTooltip(guiGraphics, mouseX, mouseY, hit.component, (int) mouseX - hit.x);
                        break;
                    }
                }
            }
        }

        // Panels render above messages and tooltips so nothing covers them
        drawWidgetPanels(guiGraphics, localMouseX, localMouseY);
        guiGraphics.pose().popPose();
    }

    private void renderHoverTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY,
                                    Component component, int relX) {
        Style style = minecraft.font.getSplitter().componentStyleAtWidth(component, relX);
        if (style == null || style.getHoverEvent() == null) return;
        var hoverEvent = style.getHoverEvent();
        var action = hoverEvent.getAction();
        Object val = hoverEvent.getValue(action);
        if (!(val instanceof Component tooltip)) return;
        String raw = tooltip.getString();
        if (raw.contains("\n")) {
            List<Component> lines = new ArrayList<>();
            MutableComponent[] curRef = { Component.literal("") };
            tooltip.visit((sty, text) -> {
                int start = 0;
                while (true) {
                    int idx = text.indexOf('\n', start);
                    if (idx < 0) {
                        if (start < text.length())
                            curRef[0] = curRef[0].append(Component.literal(text.substring(start)).withStyle(sty));
                        break;
                    }
                    if (start < idx)
                        curRef[0] = curRef[0].append(Component.literal(text.substring(start, idx)).withStyle(sty));
                    lines.add(curRef[0]);
                    curRef[0] = Component.literal("");
                    start = idx + 1;
                }
                return Optional.empty();
            }, Style.EMPTY);
            if (!curRef[0].getString().isEmpty() || lines.isEmpty())
                lines.add(curRef[0]);
            guiGraphics.renderTooltip(minecraft.font, lines, Optional.empty(), mouseX, mouseY);
        } else {
            guiGraphics.renderTooltip(minecraft.font, tooltip, mouseX, mouseY);
        }
    }

    private String resolveVoiceTarget() {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        ChatMessageData.ConversationType type = history.getConversationType(currentConversation);
        if (type == ChatMessageData.ConversationType.PRIVATE) {
            String localUuid = minecraft.player.getUUID().toString();
            if (currentConversation.contains(":")) {
                String[] parts = currentConversation.split(":");
                String otherUuid = parts[0].equals(localUuid) ? parts[1] : parts[0];
                PlayerInfo info = otherUuid.length() == 36 ? onlinePlayers.get(otherUuid) : null;
                if (info != null) return info.getProfile().getName();
            }
            Component displayName = history.getConversationDisplayName(currentConversation);
            return displayName.getString();
        }
        return "all";
    }

    private void drawToolbar(GuiGraphics g, int mouseX, int mouseY, int screenHeight, int screenWidth) {
        int ty = screenHeight - TOOLBAR_HEIGHT - INPUT_STRIP_H;
        g.fill(chatLeft(), ty, screenWidth, ty + TOOLBAR_HEIGHT, Theme.toolbarBg());

        int btnX = chatLeft() + 4;
        int btnY = ty + 1;
        int iconSize = TOOLBAR_HEIGHT - 2;

        int hc = Theme.iconBtnHover();
        int nc = Theme.isDark() ? Theme.iconBtnBg() : 0x00000000;

        boolean emojiHover = mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize;
        Ui.fillRoundedRect(g, btnX, btnY, iconSize, iconSize, 3, emojiHover || emojiPanel.visible ? hc : nc);
        g.blit(EMOJI_ICON, btnX + 1, btnY + 1, 0, 0, iconSize - 2, iconSize - 2, iconSize - 2, iconSize - 2);

        btnX += iconSize + 2;
        boolean qpHover = mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize;
        Ui.fillRoundedRect(g, btnX, btnY, iconSize, iconSize, 3, qpHover || quickPhrasesPanel.visible ? hc : nc);
        g.blit(QUICK_PHRASES_ICON, btnX + 1, btnY + 1, 0, 0, iconSize - 2, iconSize - 2, iconSize - 2, iconSize - 2);

        btnX += iconSize + 2;
        boolean searchHover = mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize;
        Ui.fillRoundedRect(g, btnX, btnY, iconSize, iconSize, 3, searchHover || showSearch ? hc : nc);
        g.blit(SEARCH_ICON, btnX + 1, btnY + 1, 0, 0, iconSize - 2, iconSize - 2, iconSize - 2, iconSize - 2);

        btnX += iconSize + 2;
        boolean blockHover = mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize;
        Ui.fillRoundedRect(g, btnX, btnY, iconSize, iconSize, 3, blockHover ? hc : nc);
        g.blit(BLOCK_ICON, btnX + 1, btnY + 1, 0, 0, iconSize - 2, iconSize - 2, iconSize - 2, iconSize - 2);

        btnX += iconSize + 2;
        boolean itemHover = mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize;
        Ui.fillRoundedRect(g, btnX, btnY, iconSize, iconSize, 3, itemHover || itemPickerPanel.visible ? hc : nc);
        g.blit(ITEM_ICON, btnX + 1, btnY + 1, 0, 0, iconSize - 2, iconSize - 2, iconSize - 2, iconSize - 2);

        if (ModVoiceMessagesIntegration.canSendVoiceMessages()) {
            btnX += iconSize + 2;
            boolean vmHover = mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize;
            Ui.fillRoundedRect(g, btnX, btnY, iconSize, iconSize, 3, vmHover ? hc : nc);
            g.blit(VOICE_MESSAGE_ICON, btnX + 1, btnY + 1, 0, 0, iconSize - 2, iconSize - 2, iconSize - 2, iconSize - 2);
        }
    }

    private void renderTooltips(GuiGraphics g, int mouseX, int mouseY, int screenWidth, int screenHeight) {
        if (Theme.stream() && mouseX < railW()) {
            int rw = railW();
            int icon = railIcon();
            int iconX = (rw - icon) / 2;
            for (int i = 0; i < railItems.size(); i++) {
                RailItem item = railItems.get(i);
                int y = railItemY(i);
                if (y + icon < 0 || y > this.height) continue;
                if (mouseX >= iconX && mouseX <= iconX + icon && mouseY >= y && mouseY <= y + icon) {
                    Component tip;
                    switch (item.kind) {
                        case RK_HOME -> tip = minecraft != null && minecraft.player != null
                                ? Component.literal(minecraft.player.getGameProfile().getName())
                                : Component.empty();
                        case RK_GROUP -> tip = item.channelId != null
                                ? ChatHistoryManager.getInstance().getConversationDisplayName(item.channelId)
                                : Component.empty();
                        case RK_CONSOLE -> tip = Component.translatable("screen.chatsphere.mod_chat.console_name");
                        case RK_EXPLORE -> tip = Component.translatable("screen.chatsphere.rail.explore");
                        case RK_JOIN -> tip = Component.translatable("screen.chatsphere.rail.join");
                        case RK_ADDONS -> tip = Component.translatable("screen.chatsphere.addons.title");
                        default -> tip = Component.translatable("screen.chatsphere.rail.create");
                    }
                    g.renderTooltip(font, tip, rw + 8, mouseY);
                    return;
                }
            }
        }
        int ty = screenHeight - TOOLBAR_HEIGHT - INPUT_STRIP_H;
        int btnY = ty + 1;
        int iconSize = TOOLBAR_HEIGHT - 2;
        int btnX = chatLeft() + 4;

        if (mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize) {
            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.emoji"), mouseX, mouseY);
            return;
        }
        btnX += iconSize + 2;
        if (mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize) {
            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.quick_phrases"), mouseX, mouseY);
            return;
        }
        btnX += iconSize + 2;
        if (mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize) {
            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.search"), mouseX, mouseY);
            return;
        }
        btnX += iconSize + 2;
        if (mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize) {
            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.blocklist"), mouseX, mouseY);
            return;
        }
        btnX += iconSize + 2;
        if (mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize) {
            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.pick_item"), mouseX, mouseY);
            return;
        }

        if (ModVoiceMessagesIntegration.canSendVoiceMessages()) {
            btnX += iconSize + 2;
            if (mouseX >= btnX && mouseX <= btnX + iconSize && mouseY >= btnY && mouseY <= btnY + iconSize) {
                g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.voice_message"), mouseX, mouseY);
                return;
            }
        }

        if (showSearch) {
            int muteOffset = isCurrentChannelMuted() ? MUTE_BAR_H : 0;
            int barY = HEADER_BAR_HEIGHT + 6 + muteOffset;
            int areaRight = screenWidth;
            int closeX = areaRight - 18;
            if (mouseX >= closeX && mouseX <= closeX + 14 && mouseY >= barY + 3 && mouseY <= barY + 17) {
                g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.search_close"), mouseX, mouseY);
                return;
            }
        }

        if (mouseX >= sidebarLeft() && mouseX < chatLeft()) {
            int y = SIDEBAR_TOP - sidebarScroll;
            int headerIdx = 0;
            for (int i = 0; i < sidebarEntries.size(); i++) {
                SidebarEntry entry = sidebarEntries.get(i);
                if (entry.isHeader) {
                    if (headerIdx == 0 && !Theme.stream()) {
                        int plusX = chatLeft() - 6 - 10;
                        int plusY = y + (SIDEBAR_ITEM_HEIGHT - 8) / 2;
                        if (mouseX >= plusX && mouseX <= plusX + 10 && mouseY >= plusY && mouseY <= plusY + 10) {
                            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.create_channel"), mouseX, mouseY);
                            return;
                        }
                        int joinX = plusX - 14;
                        if (mouseX >= joinX && mouseX <= joinX + 10 && mouseY >= plusY && mouseY <= plusY + 10) {
                            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.join_channel"), mouseX, mouseY);
                            return;
                        }
                        int exploreX = joinX - 14;
                        if (mouseX >= exploreX && mouseX <= exploreX + 10 && mouseY >= plusY && mouseY <= plusY + 10) {
                            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.explore_servers"), mouseX, mouseY);
                            return;
                        }
                    }
                    headerIdx++;
                    y += SIDEBAR_HEADER_HEIGHT;
                } else {
                    // Voice rows carry no gear, so the settings tooltip must not fire for them
                    if (entry.type == ChatMessageData.ConversationType.CHANNEL && entry.conversationId != null
                            && !entry.conversationId.startsWith(VOICE_ROOM_PREFIX)
                            && !entry.voiceGroup && !entry.voiceMember) {
                        int gearX = chatLeft() - 6 - CONFIG_ICON_SIZE;
                        int gearY = y + (SIDEBAR_ITEM_HEIGHT - CONFIG_ICON_SIZE) / 2;
                        if (mouseX >= gearX && mouseX <= gearX + CONFIG_ICON_SIZE && mouseY >= gearY && mouseY <= gearY + CONFIG_ICON_SIZE) {
                            g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.channel_settings"), mouseX, mouseY);
                            return;
                        }
                    }
                    y += SIDEBAR_ITEM_HEIGHT;
                }
            }
        }

        if (contextType == CTX_NONE && !emojiPanel.visible && !itemPickerPanel.visible) {
            synchronized (itemHitBoxes) {
                for (BubbleItemHit hit : itemHitBoxes) {
                    if (mouseX >= hit.x && mouseX <= hit.x + hit.w && mouseY >= hit.y && mouseY <= hit.y + hit.h) {
                        g.renderTooltip(font, hit.itemStack, mouseX, mouseY);
                        return;
                    }
                }
            }
        }

        if (contextType == CTX_BUBBLE) {
            int menuH = 16 * 3 + 4;
            int menuX = Math.min(contextMenuX, this.width - 80 - 10);
            int menuY = contextMenuY - menuH;
            if (menuY < HEADER_BAR_HEIGHT + 6) menuY = contextMenuY + 4;

            if (mouseX >= menuX && mouseX <= menuX + 80) {
                if (mouseY >= menuY && mouseY <= menuY + 16) {
                    g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.copy"), mouseX, mouseY);
                } else if (mouseY >= menuY + 18 && mouseY <= menuY + 34) {
                    g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.reply"), mouseX, mouseY);
                } else if (mouseY >= menuY + 36 && mouseY <= menuY + 52) {
                    g.renderTooltip(font, Component.translatable("screen.chatsphere.tip.blocklist"), mouseX, mouseY);
                }
            }
        }
    }

    private void drawWidgetPanels(GuiGraphics g, int mouseX, int mouseY) {
        // z=200: above item icons (z=150), below tooltips (z=400)
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        if (showSearch && searchInput != null) {
            int muteOffset = isCurrentChannelMuted() ? MUTE_BAR_H : 0;
            int barY = HEADER_BAR_HEIGHT + 6 + muteOffset;
            int barH = 20;
            int areaLeft = chatLeft() + 2;
            int areaRight = this.width;
            Ui.fillRoundedRect(g, areaLeft, barY, areaRight - areaLeft, barH, 4, Theme.searchBg());
            g.fill(areaLeft, barY + barH - 1, areaRight, barY + barH, Theme.accentLine());

            searchInput.setX(areaLeft + 4);
            searchInput.setY(barY + 3);
            searchInput.setWidth(areaRight - areaLeft - 60);
            searchInput.render(g, mouseX, mouseY, 0);

            int closeX = areaRight - 18;
            boolean closeHover = mouseX >= closeX && mouseX <= closeX + 14 && mouseY >= barY + 3 && mouseY <= barY + 17;
            Ui.fillRoundedRect(g, closeX, barY + 3, 14, 14, 3, closeHover ? 0x44FF4444 : Theme.searchCloseBg());
            Ui.drawCloseIcon(g, closeX, barY + 3, 14, 14);

            if (!searchResults.isEmpty()) {
                String counter = (searchResultIndex + 1) + "/" + searchResults.size();
                g.drawString(font, counter, searchInput.getX() + searchInput.getWidth() + 4, barY + 5, Theme.accent(), false);
            } else if (!searchQuery.isEmpty()) {
                g.drawString(font, Component.translatable("screen.chatsphere.search.no_match"), searchInput.getX() + searchInput.getWidth() + 4, barY + 5, Theme.floatingTextDim(), false);
            }
        }

        // Below the floating panels so menus never cover them
        if (contextType == CTX_BUBBLE) {
            drawContextMenu(g, mouseX, mouseY);
        } else if (contextType == CTX_AVATAR) {
            drawAvatarContextMenu(g, mouseX, mouseY);
        }

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        if (emojiPanel.visible) {
            // Tell the panel how much room is left, so a narrow chat panel still fits it
            emojiPanel.setWidthBudget(Math.max(0, this.width - chatLeft() - 8));
            emojiPanel.render(g, chatLeft() + 4, this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - emojiPanel.panelH() - 4,
                    mouseX, mouseY, panelOriginX, panelOriginY);
        }

        if (quickPhrasesPanel.visible) {
            int qpY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - 4 - quickPhrasesPanel.panelH();
            quickPhrasesPanel.render(g, chatLeft() + 4, qpY, mouseX, mouseY);
        }

        if (itemPickerPanel.visible) {
            int ipY = this.height - TOOLBAR_HEIGHT - INPUT_STRIP_H - ItemPickerPanel.ITEM_PICKER_PANEL_H - 4;
            itemPickerPanel.render(g, mouseX, mouseY, chatLeft() + 4, ipY);
        }

        // Mention popup (command console has no @player recognition)
        if (!COMMAND_CONVERSATION_ID.equals(currentConversation) && mentionPopup.visible) {
            mentionPopup.render(g, input, mouseX, mouseY);
        }

        // Emoji autocomplete (command console is commands only)
        if (emojiAutoComplete.visible && !COMMAND_CONVERSATION_ID.equals(currentConversation)) {
            emojiAutoComplete.render(g, input, mouseX, mouseY);
        }
        g.pose().popPose();

        replyBar.render(g, mouseX, mouseY, chatLeft(), this.width, 0, false);

        copyToast.render(g, sidebarLeft(), this.width);
        g.pose().popPose();
    }

    /** Right-click menu action directory: label + style + enabled state + action. */
    private record MenuRow(Component label, int textColor, int hoverColor, boolean enabled, Runnable action) {}

    private static final int MENU_ROW_H = 16;
    private static final int MENU_PAD = 4;

    private List<MenuRow> messageMenuRows(ChatMessageData msg, ChatHistoryManager history) {
        List<MenuRow> rows = new ArrayList<>();
        rows.add(new MenuRow(Component.translatable("screen.chatsphere.context.copy"),
                0xCCCCCC, Theme.menuHover(), msg != null,
                () -> {
                    if (msg == null) return;
                    minecraft.keyboardHandler.setClipboard(msg.content().getString());
                    copyToast.show();
                }));
        // Console lines are not chat messages, so they have nothing to reply to
        if (msg == null || msg.conversationType() != ChatMessageData.ConversationType.COMMAND) {
            rows.add(new MenuRow(Component.translatable("screen.chatsphere.context.reply"),
                    0xCCCCCC, Theme.menuHover(), msg != null,
                    () -> {
                        if (msg == null) return;
                        replyBar.targetIndex = contextMsgIndex;
                        replyBar.replyText = quoteTextFor(msg);
                        replyBar.replySender = msg.senderName().getString();
                    }));
        }
        boolean blockOk = msg != null && msg.senderUuid() != null && !msg.isOwn();
        rows.add(new MenuRow(Component.translatable("screen.chatsphere.context.block"),
                0xFFAA6666, 0x44884444, blockOk,
                () -> {
                    if (msg != null && msg.senderUuid() != null && !msg.isOwn()) {
                        history.blockPlayer(msg.senderUuid().toString());
                    }
                }));
        // Pinning is an admin write, so the row only shows for those who may use it
        boolean canPin = msg != null && canPinHere();
        if (canPin) {
            String pinned = history.pinnedMessageId(currentConversation);
            String thisId = msg.messageId().toString();
            boolean alreadyPinned = thisId.equals(pinned);
            rows.add(new MenuRow(Component.translatable(alreadyPinned
                            ? "screen.chatsphere.context.unpin_message"
                            : "screen.chatsphere.context.pin_message"),
                    0xCCCCCC, Theme.menuHover(), true,
                    () -> {
                        if (minecraft != null && minecraft.player != null) {
                            sendChannelPacket(ServerboundChannelActionPayload.Action.PIN_MESSAGE,
                                    currentConversation, minecraft.player.getUUID(),
                                    alreadyPinned ? "" : thisId);
                        }
                    }));
        }
        return rows;
    }

    /** Scrolls to the pinned message and flashes it, or reports that it left the history. */
    private boolean jumpToPinnedMessage(String messageId) {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        ChatMessageData msg = history.messageById(messageId);
        if (msg == null) return false;
        int globalIdx = history.getMessageIndex(msg);
        if (globalIdx < 0) return false;
        scrollToMessageIndex(globalIdx);
        replyHighlightTarget = globalIdx;
        replyHighlightTicks = 60;
        return true;
    }

    /** Only the owner and admins may pin, and only inside a channel conversation. */
    private boolean canPinHere() {
        if (COMMAND_CONVERSATION_ID.equals(currentConversation)) return false;
        if (currentConversation.contains(":")) return false;
        if (minecraft == null || minecraft.player == null) return false;
        return ChatHistoryManager.getInstance().isAdmin(currentConversation, minecraft.player.getUUID());
    }

    private List<MenuRow> avatarMenuRows(String name, UUID uuid) {
        String label = "@" + name;
        List<MenuRow> rows = new ArrayList<>();
        rows.add(new MenuRow(Component.literal(label),
                0xCCCCCC, Theme.menuHover(), true,
                () -> {
                    if (name.isEmpty()) return;
                    String current = input.getValue();
                    String prefix = current.isEmpty() ? "" : (current.endsWith(" ") ? "" : " ");
                    input.setValue(current + prefix + "@" + name + " ");
                    input.moveCursorToEnd(false);
                    setFocused(input);
                }));
        rows.add(new MenuRow(Component.translatable("screen.chatsphere.context.private_message"),
                0xCCCCCC, Theme.menuHover(), true,
                () -> {
                    if (uuid != null && minecraft != null && minecraft.player != null) {
                        UUID local = minecraft.player.getUUID();
                        String convId = local.compareTo(uuid) < 0 ? local + ":" + uuid : uuid + ":" + local;
                        ChatHistoryManager h = ChatHistoryManager.getInstance();
                        currentConversation = convId;
                        sidebarPrivateMode = true;
                        voicePlayerCache.clear();
                        h.addPrivateConversation(convId, Component.literal(name));
                        scrollOffset = 0;
                    }
                }));
        return rows;
    }

    private int menuHeight(List<MenuRow> rows) {
        return MENU_PAD + rows.size() * MENU_ROW_H;
    }

    private int menuWidth(List<MenuRow> rows) {
        int w = 80;
        for (MenuRow row : rows) {
            w = Math.max(w, font.width(row.label()) + 16);
        }
        return w;
    }

    private int[] menuPlacement(List<MenuRow> rows, int menuW) {
        int menuH = menuHeight(rows);
        int menuX = Math.min(contextMenuX, this.width - menuW - 10);
        int menuY = contextMenuY - menuH;
        if (menuY < HEADER_BAR_HEIGHT + 6) menuY = contextMenuY + 4;
        return new int[]{ menuX, menuY, menuH };
    }

    private void drawMenuRows(GuiGraphics g, int menuX, int menuY, int menuW, List<MenuRow> rows, int mouseY) {
        for (int i = 0; i < rows.size(); i++) {
            MenuRow row = rows.get(i);
            int ry = menuY + MENU_PAD / 2 + i * MENU_ROW_H;
            boolean hover = row.enabled() && mouseY >= ry && mouseY < ry + MENU_ROW_H;
            Ui.fillRoundedRect(g, menuX + 1, ry, menuW - 2, MENU_ROW_H - 1, 3, hover ? row.hoverColor() : 0);
            g.drawString(font, row.label(), menuX + 8, ry + 3,
                    row.enabled() ? row.textColor() : 0x66666666, false);
        }
    }

    private void drawMenuBox(GuiGraphics g, int mouseX, int mouseY, List<MenuRow> rows) {
        if (rows.isEmpty()) return;
        // Above item renders (z=150), below tooltips (z=400)
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        int menuW = menuWidth(rows);
        int[] p = menuPlacement(rows, menuW);
        int menuX = p[0], menuY = p[1], menuH = p[2];

        Ui.fillRoundedRect(g, menuX, menuY, menuW, menuH, 4, Theme.panelBg());
        Ui.renderRoundedOutline(g, menuX, menuY, menuW, menuH, 4, Theme.popupOutline());
        drawMenuRows(g, menuX, menuY, menuW, rows, mouseY);
        g.pose().popPose();
    }

    private boolean handleMenuClick(int mx, int my, List<MenuRow> rows) {
        if (rows.isEmpty()) return false;
        int menuW = menuWidth(rows);
        int[] p = menuPlacement(rows, menuW);
        int menuX = p[0], menuY = p[1], menuH = p[2];
        if (mx < menuX || mx > menuX + menuW || my < menuY || my >= menuY + menuH) return false;
        int idx = (my - menuY - MENU_PAD / 2) / MENU_ROW_H;
        if (idx >= 0 && idx < rows.size()) {
            MenuRow row = rows.get(idx);
            if (row.enabled()) row.action().run();
        }
        return true;
    }

    private void drawContextMenu(GuiGraphics g, int mouseX, int mouseY) {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        ChatMessageData msg = history.getMessageByIndex(contextMsgIndex);
        drawMenuBox(g, mouseX, mouseY, messageMenuRows(msg, history));
    }

    private void drawAvatarContextMenu(GuiGraphics g, int mouseX, int mouseY) {
        drawMenuBox(g, mouseX, mouseY, avatarMenuRows(
                contextMenuName != null ? contextMenuName : "", contextMenuUuid));
    }

    private void handleContextMenuClick(int mx, int my) {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        if (contextType == CTX_AVATAR) {
            handleMenuClick(mx, my, avatarMenuRows(
                    contextMenuName != null ? contextMenuName : "", contextMenuUuid));
            contextType = CTX_NONE;
            contextMenuName = null;
            contextMenuUuid = null;
            return;
        }
        ChatMessageData msg = history.getMessageByIndex(contextMsgIndex);
        if (msg != null) {
            handleMenuClick(mx, my, messageMenuRows(msg, history));
        }
        contextType = CTX_NONE;
        contextMsgIndex = -1;
    }

    /** Human-readable quote text for an item-show message: slot ref becomes the item name. */
    private static String quoteTextFor(ChatMessageData msg) {
        String content = msg.content().getString();
        if (msg.itemNbt() != null && !msg.itemNbt().isEmpty()
                && ITEM_REF_PATTERN.matcher(content).matches()) {
            ItemStack stack = msg.parsedItem();
            if (!stack.isEmpty()) {
                return "[" + stack.getHoverName().getString() + "]";
            }
        }
        return content;
    }

    /** Fallback for reply quotes whose original item NBT is unavailable (legacy/remote). */
    private static String quoteTextForDisplay(String replyContent) {
        if (replyContent != null && ITEM_REF_PATTERN.matcher(replyContent).matches()) {
            return Component.translatable("screen.chatsphere.item_ref").getString();
        }
        return replyContent;
    }

    /** Card space this row has to reserve; zero when cards are off or nothing qualifies. */
    private int linkCardHeight(ChatMessageData msg) {
        if (msg == null || msg.conversationType() == ChatMessageData.ConversationType.COMMAND) return 0;
        int cards = LinkPreviewService.cardUrls(msg.plainText()).size();
        return cards == 0 ? 0 : cards * LINK_CARD_H + (cards - 1) * LINK_CARD_GAP;
    }

    /** Card space a row reserves once previews exist; linkCardHeight reports zero before that. */
    private int predictedLinkCardHeight(ChatMessageData msg) {
        if (msg == null || msg.conversationType() == ChatMessageData.ConversationType.COMMAND) return 0;
        if (LinkPreviewService.mode() == 0) return 0;
        int max = Math.max(1, ModClientConfig.CONFIG.linkPreviewMaxPerMessage.get());
        int cards = 0;
        for (String url : cn.sarskin.ChatSphere.client.RichTextParser.findUrls(msg.plainText(), max)) {
            if (LinkPreviewService.allowed(url)) cards++;
        }
        return cards == 0 ? 0 : cards * LINK_CARD_H + (cards - 1) * LINK_CARD_GAP;
    }

    /** Text as drawn; card-only mode leaves the URL out because the card below shows it. */
    private static Component displayText(ChatMessageData msg) {
        if (msg.conversationType() == ChatMessageData.ConversationType.COMMAND) return msg.senderName().copy();
        Component rendered = msg.renderedContent();
        if (LinkPreviewService.mode() == 2) {
            String plain = rendered.getString();
            String stripped = RichTextParser.stripUrls(plain, url -> LinkPreviewService.preview(url) != null);
            if (!stripped.equals(plain)) return RichTextParser.parse(stripped);
        }
        return rendered;
    }

    /** Cards under the text of a visible row; asking for the preview here keeps fetches on screen only. */
    private void renderLinkCards(GuiGraphics g, ChatMessageData msg, int x, int right, int top, int mouseX, int mouseY) {
        List<String> urls = LinkPreviewService.cardUrls(msg.plainText());
        if (urls.isEmpty()) return;
        int w = Math.min(240, Math.max(120, right - x));
        int y = top;
        for (String url : urls) {
            LinkPreview preview = LinkPreviewService.preview(url);
            if (preview == null) LinkPreviewService.request(url);
            Ui.fillRoundedRect(g, x, y, w, LINK_CARD_H, 6, Theme.popupBg());
            if (Theme.popupBorderVisible()) {
                Ui.renderRoundedOutline(g, x, y, w, LINK_CARD_H, 6, Theme.popupOutline());
            }
            int textX = x + 54;
            if (preview != null) {
                ResourceLocation texture = LinkPreviewCache.texture(url);
                int[] size = LinkPreviewCache.thumbSize(url);
                if (texture != null && size != null) {
                    g.blit(texture, x + 5, y + 6, 44, 44, 0f, 0f, size[0], size[1], size[0], size[1]);
                } else {
                    drawCardLetter(g, x + 5, y + 6, preview);
                }
                int textW = Math.max(20, x + w - 6 - textX);
                String title = preview.title().isEmpty() ? url : preview.title();
                g.drawString(font, font.plainSubstrByWidth(title, textW), textX, y + 6, Theme.text(), false);
                String desc = preview.description().isEmpty() ? preview.site() : preview.description();
                g.drawString(font, font.plainSubstrByWidth(desc, textW), textX, y + 20, Theme.textDim(), false);
                if (!preview.site().isEmpty() && !preview.description().isEmpty()) {
                    g.drawString(font, font.plainSubstrByWidth(preview.site(), textW), textX, y + 36, Theme.textFaint(), false);
                }
            }
            synchronized (linkCardHits) {
                linkCardHits.add(new LinkCardHit(x, y, w, LINK_CARD_H, url));
            }
            y += LINK_CARD_H + LINK_CARD_GAP;
        }
    }

    /** One image box: width capped by the chat width, height from the token ratio, clamped for compact rows. */
    private static int[] imageBox(int chatWidth, ChatImage.Token token) {
        int maxW = Math.max(40, Math.min(IMAGE_MAX_W, chatWidth - 40));
        int srcW = Math.max(1, token.width());
        int srcH = Math.max(1, token.height());
        float scale = Math.min(1f, Math.min((float) maxW / srcW, (float) IMAGE_MAX_H / srcH));
        int w = Math.max(1, Math.round(srcW * scale));
        int h = Math.max(1, Math.round(srcH * scale));
        if (w < 40) {
            float up = 40f / w;
            w = Math.round(w * up);
            h = Math.round(h * up);
        }
        return new int[]{w, Math.max(IMAGE_MIN_H, Math.min(IMAGE_MAX_H, h))};
    }

    /** Box space this row has to reserve for its image tokens; zero when there are none. */
    private int imageBlockHeight(ChatMessageData msg) {
        if (msg == null || msg.conversationType() == ChatMessageData.ConversationType.COMMAND) return 0;
        List<ChatImage.Token> tokens = ChatImage.tokens(msg.plainText());
        int total = 0;
        for (int i = 0; i < tokens.size(); i++) {
            total += imageBox(IMAGE_MAX_W, tokens.get(i))[1] + (i > 0 ? IMAGE_GAP : 0);
        }
        return total;
    }

    /** Boxes under the text of a visible row; a missing texture is fetched here, so only visible rows load. */
    private void renderImageBlocks(GuiGraphics g, ChatMessageData msg, int x, int y, int chatWidth) {
        List<ChatImage.Token> tokens = ChatImage.tokens(msg.plainText());
        if (tokens.isEmpty()) return;
        String label = Component.translatable("chatsphere.image.label").getString();
        for (ChatImage.Token token : tokens) {
            int[] box = imageBox(IMAGE_MAX_W, token);
            int w = box[0];
            int h = box[1];
            ResourceLocation texture = ChatImageCache.texture(token.id());
            int[] size = texture != null ? ChatImageCache.textureSize(token.id()) : null;
            if (size == null || size[0] <= 0 || size[1] <= 0) size = new int[]{Math.max(1, token.width()), Math.max(1, token.height())};
            if (texture == null || size == null) {
                Ui.fillRoundedRect(g, x, y, w, h, 6, Theme.popupBg());
                if (Theme.popupBorderVisible()) {
                    Ui.renderRoundedOutline(g, x, y, w, h, 6, Theme.popupOutline());
                }
                // A swept image is already known gone, so show that instead of retrying forever
                String boxLabel = ChatImageCache.missing(token.id())
                        ? Component.translatable("chatsphere.image.err_missing").getString()
                        : label;
                g.drawString(font, boxLabel, x + (w - font.width(boxLabel)) / 2, y + h / 2 - 4, Theme.textDim(), false);
                if (!ChatImageCache.missing(token.id())) ChatImageClient.request(token.id());
            } else {
                g.blit(texture, x, y, w, h, 0f, 0f, size[0], size[1], size[0], size[1]);
            }
            synchronized (imageHits) {
                imageHits.add(new ImageHit(x, y, w, h, token.id()));
            }
            y += h + IMAGE_GAP;
        }
    }

    private void openImageViewer(String id) {
        if (minecraft != null) minecraft.setScreen(new ChatImageViewerScreen(this, id));
    }

    /** Uploader feedback for rejected files and failed requests. */
    private void showImageMessage(String langKey) {
        copyToast.show(Component.translatable(langKey));
    }

    private void insertImageToken(String token) {
        if (input == null) return;
        String value = input.getValue();
        int pos = Math.max(0, Math.min(input.getCursorPosition(), value.length()));
        input.setValue(value.substring(0, pos) + token + value.substring(pos));
        input.setCursorPosition(pos + token.length());
        setFocused(input);
    }

    /** Puts the token where the URL was; appending it would leave the URL to be sent as text as well. */
    private void replaceImageUrl(String url, String token) {
        if (input == null) return;
        String value = input.getValue();
        int at = value.indexOf(url);
        if (at < 0) {
            insertImageToken(token);
            return;
        }
        input.setValue(value.substring(0, at) + token + value.substring(at + url.length()));
        input.setCursorPosition(at + token.length());
        setFocused(input);
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (paths == null || paths.isEmpty()) return;
        long maxBytes = (long) Math.max(1, ModServerConfig.CONFIG.chatImageMaxKb.get()) * 1024L;
        for (Path path : paths) {
            if (path == null || path.getFileName() == null) continue;
            String name = path.getFileName().toString().toLowerCase();
            if (!name.endsWith(".png") && !name.endsWith(".jpg") && !name.endsWith(".jpeg")) continue;
            try {
                if (Files.size(path) > maxBytes) {
                    showImageMessage(ChatImageGuard.ERR_SIZE);
                    continue;
                }
                byte[] data = Files.readAllBytes(path);
                int[] dims = new int[2];
                String error = ChatImageGuard.validate(data, dims);
                if (error == null) error = ChatImageClient.upload(data, null, dims);
                if (error != null) showImageMessage(error);
            } catch (Exception e) {
                showImageMessage(ChatImageGuard.ERR_FORMAT);
            }
        }
    }

    private static final int[] CARD_COLORS = {0xFF5865F2, 0xFF3BA55D, 0xFFED4245, 0xFFFAA61A, 0xFF9B59B6, 0xFF1ABC9C};

    /** Square with the site's first letter, shown while a page offers no jpeg or png. */
    private void drawCardLetter(GuiGraphics g, int x, int y, LinkPreview preview) {
        String site = preview.site().isEmpty() ? preview.url() : preview.site();
        String letter = site.isEmpty() ? "?" : site.substring(0, 1).toUpperCase();
        int color = CARD_COLORS[Math.floorMod(site.hashCode(), CARD_COLORS.length)];
        Ui.fillRoundedRect(g, x, y, 44, 44, 6, color);
        g.drawString(font, letter, x + (44 - font.width(letter)) / 2, y + 18, 0xFFFFFFFF, false);
    }

    private void openLinkCard(String url) {
        Component link = Component.literal(url).withStyle(style -> style.withClickEvent(
                new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.OPEN_URL, url)));
        handleComponentClick(link, 0);
    }

    private boolean handleComponentClick(Component component, int relX) {
        if (component == null || minecraft == null || minecraft.player == null) return false;
        Style style = minecraft.font.getSplitter().componentStyleAtWidth(component, relX);
        if (style == null || style.getClickEvent() == null) return false;
        net.minecraft.network.chat.ClickEvent click = style.getClickEvent();
        switch (click.getAction()) {
            case OPEN_URL -> net.minecraft.Util.getPlatform().openUri(click.getValue());
            case OPEN_FILE -> net.minecraft.Util.getPlatform().openFile(new java.io.File(click.getValue()));
            case RUN_COMMAND -> {
                String cmd = click.getValue();
                minecraft.player.connection.sendCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
            }
            case SUGGEST_COMMAND -> {
                input.setValue(click.getValue());
                input.moveCursorToEnd(false);
                setFocused(input);
            }
            case COPY_TO_CLIPBOARD -> minecraft.keyboardHandler.setClipboard(click.getValue());
            default -> handleComponentClicked(style);
        }
        return true;
    }

    private void renderComponentHover(GuiGraphics g, int mouseX, int mouseY) {
        synchronized (richTextHitBoxes) {
            for (RichTextHit hit : richTextHitBoxes) {
                if (mouseX < hit.x || mouseX > hit.x + hit.w || mouseY < hit.y || mouseY > hit.y + hit.h) continue;
                Style style = font.getSplitter().componentStyleAtWidth(hit.component, Math.max(0, mouseX - hit.x));
                if (style != null && style.getHoverEvent() != null) {
                    g.renderComponentHoverEffect(font, style, mouseX, mouseY);
                    return;
                }
            }
        }
    }

    private static boolean hasInteractive(Component component) {
        if (component == null) return false;
        Style style = component.getStyle();
        if (style != null && (style.getClickEvent() != null || style.getHoverEvent() != null)) return true;
        for (Component child : component.getSiblings()) {
            if (hasInteractive(child)) return true;
        }
        return false;
    }

    // Achievements are excluded from generic component interaction (they have their own popup).
    private static boolean isAdvancement(ChatMessageData msg) {
        return isAdvancementComponent(msg.content()) || isAdvancementComponent(msg.senderName());
    }

    private static boolean isAdvancementComponent(Component component) {
        if (component == null) return false;
        if (component.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                && tc.getKey().startsWith("chat.type.advancement")) return true;
        for (Component child : component.getSiblings()) {
            if (isAdvancementComponent(child)) return true;
        }
        return false;
    }

    /** Scroll count that puts the target row near the middle; newer rows stack below it. */
    private void scrollToMessageIndex(int targetIdx) {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        List<ChatMessageData> msgs = history.getMessagesByConversation(currentConversation);
        List<Integer> view = COMMAND_CONVERSATION_ID.equals(currentConversation) ? consoleView(msgs) : null;
        int total = rowCount(msgs);
        for (int i = 0; i < msgs.size(); i++) {
            if (history.getMessageIndex(msgs.get(i)) != targetIdx) continue;
            int row = view != null ? view.indexOf(i) : i;
            if (row < 0) return;

            int areaBottom = height - TOOLBAR_HEIGHT - INPUT_STRIP_H - MESSAGE_BOTTOM_PAD
                    - (replyBar.targetIndex >= 0 ? ReplyBarWidget.BAR_HEIGHT + 2 : 0);
            int space = areaBottom - chatAreaTop();
            int half = space / 2;

            // Add newer rows below the target until its centre reaches the viewport middle
            int targetH = rowHeightForRow(msgs, view, row);
            int below = 0;
            int rowsBelow = 0;
            while (row + rowsBelow + 1 < total && below + targetH / 2 < half) {
                below += rowHeightForRow(msgs, view, row + rowsBelow + 1);
                rowsBelow++;
            }
            int idx = row + rowsBelow;
            scrollOffset = Math.max(0, Math.min(total - 1 - idx, maxScrollOffset()));

            // Warm the cards the landing view will show, so their height stops changing early
            for (int r = Math.max(0, row - 1); r <= Math.min(total - 1, idx + 2); r++) {
                prefetchCardsForRow(msgs, view, r);
            }
            return;
        }
    }


    /** Asks for the previews of one row without waiting on them. */
    private void prefetchCardsForRow(List<ChatMessageData> msgs, List<Integer> view, int row) {
        if (LinkPreviewService.mode() == 0) return;
        int i = view != null ? view.get(row) : row;
        if (i < 0 || i >= msgs.size()) return;
        ChatMessageData msg = msgs.get(i);
        if (msg.conversationType() == ChatMessageData.ConversationType.COMMAND) return;
        int max = Math.max(1, ModClientConfig.CONFIG.linkPreviewMaxPerMessage.get());
        for (String url : cn.sarskin.ChatSphere.client.RichTextParser.findUrls(msg.plainText(), max)) {
            if (LinkPreviewService.allowed(url)) LinkPreviewService.request(url);
        }
    }

    /** Height for a row that may never have been painted; card space is recomputed from URLs. */
    private int rowHeightForRow(List<ChatMessageData> msgs, List<Integer> view, int row) {
        int i = view != null ? view.get(row) : row;
        ChatMessageData msg = msgs.get(i);
        int prevI = view != null ? (row > 0 ? view.get(row - 1) : -1) : (row > 0 ? row - 1 : -1);
        ChatMessageData prev = prevI >= 0 && prevI < msgs.size() ? msgs.get(prevI) : null;
        int predictedCards = predictedLinkCardHeight(msg);
        Integer rendered = frameRowHeights.get(i);
        if (rendered != null) {
            // Replace whatever card space the cached frame measured with the full prediction
            int measuredCards = linkCardHeight(msg);
            return Math.max(2, rendered - measuredCards + predictedCards);
        }
        return measureRowHeight(msg, prev, chatLeft() + 4, width - 4, Theme.stream())
                - linkCardHeight(msg) + predictedCards + 2;
    }

    /** Rooms are flat, so listing them inside the tree read as if they were children of one channel. */
    private void appendVoiceSection(ChatHistoryManager history, List<String> visibleChannels) {
        if (visibleChannels.isEmpty()) return;
        if (!VoiceIntegration.isAnyVoiceModPresent()) return;
        if (minecraft == null || minecraft.player == null) return;

        List<String> withRooms = new ArrayList<>();
        for (String channelId : visibleChannels) {
            if (channelId == null || channelId.isEmpty()) continue;
            ChatDataStore.ChannelConfig cfg = history.getChannelConfig(channelId);
            if (cfg != null && !cfg.voiceRooms.isEmpty()) withRooms.add(channelId);
        }
        if (withRooms.isEmpty()) return;

        String myUuid = minecraft.player.getUUID().toString();
        // Only worth a row when several channels have rooms; one channel just repeats the tree row above
        boolean captions = withRooms.size() > 1;

        List<SidebarEntry> section = new ArrayList<>();
        for (String channelId : withRooms) {
            ChatDataStore.ChannelConfig cfg = history.getChannelConfig(channelId);
            if (captions) {
                Component name = history.getConversationDisplayName(channelId);
                if (name == null) {
                    name = Component.literal(ChatHistoryManager.isSubChannel(channelId)
                            ? ChatHistoryManager.subNameOf(channelId) : channelId);
                }
                section.add(SidebarEntry.voiceCaption(name));
            }
            for (VoiceRoom vr : cfg.voiceRooms) {
                boolean joined = vr.members.contains(myUuid);
                Component label = Component.literal(vr.name);
                if (!vr.members.isEmpty()) {
                    label = label.copy().append(Component.literal("  " + vr.members.size())
                            .withStyle(ChatFormatting.GRAY));
                }
                section.add(SidebarEntry.voiceRoom(VOICE_ROOM_PREFIX + channelId + "|" + vr.name, label, joined));
                for (String member : vr.members) {
                    section.add(SidebarEntry.voiceMember(member, voiceMemberName(member)));
                }
            }
        }
        if (section.isEmpty()) return;

        sidebarEntries.add(new SidebarEntry(null,
                Component.translatable("screen.chatsphere.mod_chat.voice_header"), null, true, null));
        sidebarEntries.addAll(section);
    }

    /** Member name from the online profile; a short uuid stands in for someone already offline. */
    private Component voiceMemberName(String uuidStr) {
        PlayerInfo info = onlinePlayers.get(uuidStr);
        if (info != null) return Component.literal(info.getProfile().getName());
        return Component.literal(uuidStr.length() > 8 ? uuidStr.substring(0, 8) : uuidStr);
    }

    /** Join a room from the sidebar, or leave it when already in. */
    private void handleVoiceRoomClick(String conversationId) {
        String rest = conversationId.substring(VOICE_ROOM_PREFIX.length());
        int bar = rest.indexOf('|');
        if (bar < 0) return;
        String channelId = rest.substring(0, bar);
        String roomName = rest.substring(bar + 1);
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        ChatDataStore.ChannelConfig cfg = history.getChannelConfig(channelId);
        if (cfg == null) return;
        String myUuid = minecraft.player.getUUID().toString();

        VoiceRoom target = null;
        for (VoiceRoom vr : cfg.voiceRooms) {
            if (vr.name.equals(roomName)) { target = vr; break; }
        }
        if (target == null) return;

        boolean joined = target.members.contains(myUuid);
        if (joined) {
            target.members.remove(myUuid);
            history.sendVoiceRoomAction(
                    ServerboundChannelActionPayload.Action.LEAVE_VOICE_ROOM, channelId, roomName);
        } else {
            // One room per player, across every channel, matching the server's own rule
            history.detachFromOtherVoiceRooms(myUuid, channelId, roomName);
            target.members.add(myUuid);
            history.sendVoiceRoomAction(
                    ServerboundChannelActionPayload.Action.JOIN_VOICE_ROOM, channelId, roomName);
        }
    }

    private void buildSidebarEntries() {
        sidebarEntries.clear();
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        boolean streamMode = Theme.stream();

        List<String> channelIds = history.getChannels();
        List<String> topLevel = new ArrayList<>();
        List<String> subIds = new ArrayList<>();
        for (String id : channelIds) {
            if (id == null || id.isEmpty() || id.equals("null")) continue;
            if (ChatHistoryManager.isSubChannel(id)) subIds.add(id);
            else topLevel.add(id);
        }

        List<String> shownTop = new ArrayList<>();
        List<String> shownSubs = new ArrayList<>();
        boolean commandConv = COMMAND_CONVERSATION_ID.equals(currentConversation);

        if (streamMode) {
            if (sidebarPrivateMode) {
            } else if (commandConv) {
                // console header lives in the rail
            } else {
                if (railSelectedGroup != null && !topLevel.contains(railSelectedGroup)) railSelectedGroup = null;
                if (railSelectedGroup == null) {
                    if (topLevel.contains(currentConversation)) railSelectedGroup = currentConversation;
                    else if (currentConversation != null && ChatHistoryManager.isSubChannel(currentConversation)) {
                        String root = currentConversation;
                        while (ChatHistoryManager.isSubChannel(root)) root = ChatHistoryManager.subParentOf(root);
                        if (topLevel.contains(root)) railSelectedGroup = root;
                    }
                }
                if (railSelectedGroup == null) {
                    railSelectedGroup = !topLevel.isEmpty() ? topLevel.get(0) : ChatHistoryManager.DEFAULT_CHANNEL_ID;
                }
                shownTop.add(railSelectedGroup);
                for (String sid : subIds) {
                    if (sid.startsWith(railSelectedGroup + "/")) shownSubs.add(sid);
                }
            }
        } else {
            shownTop.addAll(topLevel);
            shownSubs.addAll(subIds);
        }

        boolean showChannelTree = !(streamMode && (sidebarPrivateMode || commandConv));
        if (showChannelTree) {
            sidebarEntries.add(new SidebarEntry(null,
                    Component.translatable("screen.chatsphere.mod_chat.channels_header"),
                    null, true, null));
        }

        List<String> visibleChannels = new ArrayList<>();
        for (String id : shownTop) {
            Component display = history.getConversationDisplayName(id);
            if (display == null) display = Component.literal(id);
            sidebarEntries.add(new SidebarEntry(id, display,
                    ChatMessageData.ConversationType.CHANNEL, false, null, 0));
            visibleChannels.add(id);
        }
        for (String id : shownSubs) {
            Component display = history.getConversationDisplayName(id);
            if (display == null) display = Component.literal(ChatHistoryManager.subNameOf(id));
            int depth = 0;
            for (int j = 0; j < id.length(); j++) {
                if (id.charAt(j) == '/') depth++;
            }
            sidebarEntries.add(new SidebarEntry(id, display,
                    ChatMessageData.ConversationType.CHANNEL, false, null, depth));
            visibleChannels.add(id);
        }
        if (shownTop.isEmpty() && shownSubs.isEmpty() && showChannelTree) {
            sidebarEntries.add(new SidebarEntry(ChatHistoryManager.DEFAULT_CHANNEL_ID,
                    Component.translatable("screen.chatsphere.mod_chat.general_channel"),
                    ChatMessageData.ConversationType.CHANNEL, false, null, 0));
            visibleChannels.add(ChatHistoryManager.DEFAULT_CHANNEL_ID);
        }
        if (showChannelTree) {
            appendVoiceSection(history, visibleChannels);
        }

        boolean showPrivate = !Theme.stream() || sidebarPrivateMode;
        if (showPrivate) {
            sidebarEntries.add(new SidebarEntry(null,
                    Component.translatable("screen.chatsphere.mod_chat.private_header"),
                    null, true, null));
            for (String id : history.getConversationIds()) {
                if (id == null || id.isEmpty() || id.equals("null")) continue;
                if (id.equals(ChatHistoryManager.DEFAULT_CHANNEL_ID)) continue; // default channel is not a private chat
                if (history.getConversationType(id) == ChatMessageData.ConversationType.PRIVATE) {
                    Component name = history.getConversationDisplayName(id);
                    if (name == null) continue;
                    UUID targetUuid = null;
                    if (id.contains(":") && this.minecraft != null && this.minecraft.player != null) {
                        try {
                            String[] parts = id.split(":");
                            String localStr = this.minecraft.player.getUUID().toString();
                            String targetStr = parts[0].equals(localStr) ? parts[1] : parts[0];
                            if (targetStr.length() == 36) {
                                targetUuid = UUID.fromString(targetStr);
                            }
                        } catch (Exception ex) {
                            // a malformed conversation id just leaves the target unknown
                        }
                    }
                    sidebarEntries.add(new SidebarEntry(id, name,
                            ChatMessageData.ConversationType.PRIVATE, false, targetUuid));
                }
            }
        }

        // Stream mode: private list and console page are mutually exclusive
        if (!Theme.stream() || (Theme.stream() && commandConv && !sidebarPrivateMode)) {
            sidebarEntries.add(new SidebarEntry(null,
                    Component.translatable("screen.chatsphere.mod_chat.commands_header"),
                    null, true, null));
            sidebarEntries.add(new SidebarEntry(COMMAND_CONVERSATION_ID,
                    Component.translatable("screen.chatsphere.mod_chat.console_name"),
                    ChatMessageData.ConversationType.COMMAND, false, null));
        }
        buildRailItems(history, topLevel);
    }

    private void buildRailItems(ChatHistoryManager history, List<String> topLevel) {
        railItems.clear();
        if (!Theme.stream()) return;
        railItems.add(new RailItem(RK_HOME, null));
        for (String id : topLevel) {
            if (railItems.size() >= RAIL_MAX_ITEMS - 4) break;
            railItems.add(new RailItem(RK_GROUP, id));
        }
        if (railItems.size() < RAIL_MAX_ITEMS - 3) {
            railItems.add(new RailItem(RK_CONSOLE, COMMAND_CONVERSATION_ID));
        }
        railItems.add(new RailItem(RK_EXPLORE, null));
        railItems.add(new RailItem(RK_JOIN, null));
        railItems.add(new RailItem(RK_CREATE, null));
        if (ModClientConfig.CONFIG.showAddonRailButton.get()) {
            railItems.add(new RailItem(RK_ADDONS, null));
        }
        railScroll = Math.max(0, Math.min(railScroll, railMaxScroll()));
    }

    private void drawRail(GuiGraphics g, int mouseX, int mouseY, long now) {
        int rw = railW();
        if (rw == 0) return;
        int icon = railIcon();
        // Scissor is in window space and ignores the pose, so the panel offset is added by hand.
        // Without it a partially scrolled icon paints its rounded block past the panel edge.
        g.enableScissor(panelOriginX, panelOriginY, panelOriginX + rw, panelOriginY + this.height);
        g.fill(0, 0, rw, this.height, Theme.railBg());
        g.fill(rw - 1, 0, rw, this.height, Theme.railSep());
        int iconX = (rw - icon) / 2;
        boolean overRail = mouseX < rw;
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        for (int i = 0; i < railItems.size(); i++) {
            RailItem item = railItems.get(i);
            int y = railItemY(i);
            if (y + icon < 0 || y > this.height) continue;
            boolean over = overRail && mouseX >= iconX && mouseX <= iconX + icon
                    && mouseY >= y && mouseY <= y + icon;
            if (over != railHoverOn[i]) {
                railHoverOn[i] = over;
                railHoverStart[i] = now;
            }
            int drawY = y;
            if (over) drawY -= 2;
            int r = 8;

            if (item.kind == RK_HOME) {
                if (minecraft != null && minecraft.player != null) {
                    // Player avatar (no rounded background)
                    drawPlayerFace(g, minecraft.player.getUUID(), iconX, y, icon, Theme.railBg());
                    if (privateUnread(history) > 0) {
                        g.fill(iconX + icon - 8, y + 2, iconX + icon - 4, y + 6, 0xFFFF3F42);
                    }
                }
                continue;
            }

            boolean active = false;
            if (item.kind == RK_GROUP && item.channelId != null) {
                if (item.channelId.equals(currentConversation)) active = true;
                else if (currentConversation != null && currentConversation.startsWith(item.channelId + "/")) active = true;
            } else if (item.kind == RK_CONSOLE && COMMAND_CONVERSATION_ID.equals(currentConversation)) {
                active = true;
            }

            int bg = over ? Theme.accent() : Theme.railIconBg();
            Ui.fillRoundedRectStyle(g, 1, iconX, drawY, icon, icon, r, bg);

            int iconColor = over ? 0xFFFFFFFF : Theme.textDim();
            switch (item.kind) {
                case RK_GROUP -> {
                    if (item.channelId != null) {
                        ChannelIcons.draw(g, item.channelId, iconX, drawY, icon, iconColor);
                        int unread = groupUnread(history, item.channelId);
                        if (unread > 0 && !active) {
                            g.fill(iconX + icon - 8, drawY + 2, iconX + icon - 4, drawY + 6, 0xFFFF3F42);
                        }
                    }
                }
                case RK_CONSOLE -> {
                    g.drawString(font, ">", iconX + (icon - font.width(">")) / 2, drawY + (icon - 8) / 2, active ? 0xFF66FF66 : 0xFF66AA66, false);
                    int unread = history.getUnreadCount(COMMAND_CONVERSATION_ID);
                    if (unread > 0 && !active) {
                        g.fill(iconX + icon - 8, drawY + 2, iconX + icon - 4, drawY + 6, 0xFFFF3F42);
                    }
                }
                case RK_EXPLORE -> g.blit(SEARCH_ICON, iconX + (icon - 16) / 2, drawY + (icon - 16) / 2, 0, 0, 16, 16, 16, 16);
                case RK_JOIN -> g.blit(JOIN_CHANNEL_ICON, iconX + (icon - 16) / 2, drawY + (icon - 16) / 2, 0, 0, 16, 16, 16, 16);
                case RK_CREATE -> g.blit(CREATE_CHANNEL_ICON, iconX + (icon - 16) / 2, drawY + (icon - 16) / 2, 0, 0, 16, 16, 16, 16);
                // A 2x2 block grid, the usual sign for a set of extensions
                case RK_ADDONS -> g.blit(ADDONS_ICON, iconX + (icon - 16) / 2, drawY + (icon - 16) / 2, 0, 0, 16, 16, 16, 16);
                default -> { }
            }
            // After the icon, so an uploaded picture cannot cover the active marker
            if (active) {
                g.fill(2, drawY + 8, 4, drawY + icon - 8, 0xFFFFFFFF);
            }
        }
        g.disableScissor();
    }

    private static int groupUnread(ChatHistoryManager history, String groupId) {
        int total = history.getUnreadCount(groupId);
        if (total <= 0) {
            for (String id : history.getChannels()) {
                if (id.startsWith(groupId + "/")) total += history.getUnreadCount(id);
            }
        }
        return total;
    }

    private static int privateUnread(ChatHistoryManager history) {
        int total = 0;
        for (String id : history.getConversationIds()) {
            if (history.getConversationType(id) == ChatMessageData.ConversationType.PRIVATE) {
                total += history.getUnreadCount(id);
            }
        }
        return total;
    }

    private static String firstPrivateConversation(ChatHistoryManager history) {
        for (String id : history.getConversationIds()) {
            if (id == null || id.isEmpty()) continue;
            if (history.getConversationType(id) == ChatMessageData.ConversationType.PRIVATE) {
                return id;
            }
        }
        return null;
    }

    private void drawSidebar(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        // Collapsed away in a narrow panel, and drawing it would overlap the message column
        if (sidebarWidth() <= 0) return;
        boolean shifted = railW() > 0;
        if (shifted) guiGraphics.pose().pushPose();
        if (shifted) guiGraphics.pose().translate(sidebarLeft(), 0, 0);
        int xo = sidebarLeft();
        // Scissor works in window space and ignores the pose, so both offsets are added by hand;
        // a scrolled list otherwise paints rows past the top and bottom edges
        guiGraphics.enableScissor(panelOriginX + xo, panelOriginY,
                panelOriginX + xo + sidebarWidth(), panelOriginY + this.height);
        guiGraphics.fill(0, 0, sidebarWidth(), this.height, Theme.sidebarBg());

        int y = SIDEBAR_TOP - sidebarScroll;
        int headerIdx = 0;
        for (int i = 0; i < sidebarEntries.size(); i++) {
            SidebarEntry entry = sidebarEntries.get(i);
            int hoverTop = entry.indent > 0 ? y + 2 : y;
            int hoverBottom = entry.indent > 0 ? y + 2 + (SIDEBAR_ITEM_HEIGHT - 4) : y + SIDEBAR_ITEM_HEIGHT;
            boolean hovered = mouseX >= sidebarLeft() && mouseX < chatLeft() && mouseX >= 0
                    && mouseY >= hoverTop && mouseY < hoverBottom;
            boolean active = entry.conversationId != null && entry.conversationId.equals(currentConversation);
            if (!active && entry.conversationId != null && entry.indent == 0
                    && entry.type == ChatMessageData.ConversationType.CHANNEL
                    && currentConversation != null
                    && currentConversation.startsWith(entry.conversationId + "/")) {
                active = true;
            }

            if (entry.isHeader) {
                if (Theme.stream()) {
                    String title = entry.displayName.getString().toUpperCase(java.util.Locale.ROOT);
                    guiGraphics.pose().pushPose();
                    guiGraphics.pose().translate(8, y + 5, 0);
                    guiGraphics.pose().scale(0.8f, 0.8f, 1f);
                    guiGraphics.drawString(font, title, 0, 0, Theme.textFaint(), false);
                    guiGraphics.pose().popPose();
                } else {
                    if (headerIdx > 0) {
                        guiGraphics.fill(4, y + 1, sidebarWidth() - 4, y + 2, Theme.sectionLine());
                    }
                    guiGraphics.drawString(font, entry.displayName, 8, y + 5, Theme.textDim(), false);
                }
                if (headerIdx == 0 && !Theme.stream()) {
                    int plusX = sidebarWidth() - 6 - 10;
                    int plusY = y + (SIDEBAR_ITEM_HEIGHT - 8) / 2;
                    boolean plusHovered = mouseX >= plusX + xo && mouseX <= plusX + 10 + xo
                            && mouseY >= plusY && mouseY <= plusY + 10;
                    Ui.fillRoundedRect(guiGraphics, plusX, plusY, 10, 10, 2,
                            plusHovered ? 0xFF44AA44 : 0xFF333388);
                    guiGraphics.blit(CREATE_CHANNEL_ICON, plusX + 1, plusY + 1, 0, 0, 8, 8, 8, 8);

                    int joinX = plusX - 14;
                    int joinY = plusY;
                    boolean joinHovered = mouseX >= joinX + xo && mouseX <= joinX + 10 + xo
                            && mouseY >= joinY && mouseY <= joinY + 10;
                    Ui.fillRoundedRect(guiGraphics, joinX, joinY, 10, 10, 2,
                            joinHovered ? 0xFF4488AA : 0xFF333366);
                    guiGraphics.blit(JOIN_CHANNEL_ICON, joinX + 1, joinY + 1, 0, 0, 8, 8, 8, 8);

                    int exploreX = joinX - 14;
                    boolean exploreHovered = mouseX >= exploreX + xo && mouseX <= exploreX + 10 + xo
                            && mouseY >= joinY && mouseY <= joinY + 10;
                    Ui.fillRoundedRect(guiGraphics, exploreX, joinY, 10, 10, 2,
                            exploreHovered ? 0xFF44AA88 : 0xFF334466);
                    guiGraphics.blit(SEARCH_ICON, exploreX + 1, joinY + 1, 0, 0, 8, 8, 8, 8);
                }
                headerIdx++;
                y += SIDEBAR_HEADER_HEIGHT;
            } else {
                if (entry.indent == 0) {
                    int bgColor = active ? Theme.activeRow() : (hovered ? Theme.hoverRow() : 0x00000000);
                    if (bgColor != 0) {
                        Ui.fillRoundedRect(guiGraphics, 2, y, sidebarWidth() - 4, SIDEBAR_ITEM_HEIGHT, 4, bgColor);
                    }
                    if (active) {
                        Ui.fillRoundedRect(guiGraphics, 2, y + 4, 3, SIDEBAR_ITEM_HEIGHT - 8, 2, Theme.accent());
                    }
                }
                if (entry.type == ChatMessageData.ConversationType.COMMAND) {
                    guiGraphics.drawString(font, ">", 6, y + 4, 0xFF66AA66, false);
                    guiGraphics.drawString(font, entry.displayName, 14, y + 4,
                            active ? Theme.text() : Theme.textInactive(), false);
                    if (ModClientConfig.CONFIG.notificationBadge.get()) {
                        int unread = ChatHistoryManager.getInstance().getUnreadCount(COMMAND_CONVERSATION_ID);
                        if (unread > 0) {
                            String badge = unread > 99 ? "99+" : String.valueOf(unread);
                            int bw = font.width(badge) + 3;
                            int bx = 14 + font.width(entry.displayName) + 5;
                            guiGraphics.fill(bx, y + 4, bx + bw, y + 12, 0xCCFF4444);
                            guiGraphics.drawString(font, badge, bx + 1, y + 4, 0xFFFFFFFF, false);
                        }
                    }
                } else if (entry.type == ChatMessageData.ConversationType.PRIVATE) {
                    drawPlayerFace(guiGraphics, entry.targetUuid, 6, y + 3, SIDEBAR_AVATAR_SIZE, Theme.sidebarBg());
                    guiGraphics.drawString(font, entry.displayName, 6 + SIDEBAR_AVATAR_SIZE + 2, y + 4,
                            Theme.textMain(), false);
                    boolean online = entry.targetUuid != null && onlinePlayers.containsKey(entry.targetUuid.toString());
                    int dotColor = online ? 0xFF44FF44 : 0xFF666666;
                    guiGraphics.fill(sidebarWidth() - 8, y + SIDEBAR_ITEM_HEIGHT - 6, sidebarWidth() - 4, y + SIDEBAR_ITEM_HEIGHT - 2, dotColor);
                } else {
                    if (entry.voiceMember) {
                        renderVoiceMemberEntry(guiGraphics, entry, y);
                    } else if (entry.voiceGroup) {
                        renderVoiceGroupEntry(guiGraphics, entry, y);
                    } else if (entry.conversationId != null && entry.conversationId.startsWith(VOICE_ROOM_PREFIX)) {
                        renderVoiceRoomEntry(guiGraphics, entry, y, hovered);
                    } else if (entry.indent > 0) {
                        renderSubSidebarEntry(guiGraphics, entry, y, mouseX, mouseY, active, hovered);
                    } else {
                        // "# " stays: it reads as a channel, not a DM, at a glance.
                        MutableComponent label = Component.literal(entry.indent > 0 ? "" : "# ");
                        label.append(entry.displayName);
                        guiGraphics.drawString(font, label, 6, y + 4,
                                active ? Theme.text() : Theme.textInactive(), false);

                        int gearX = sidebarWidth() - 6 - CONFIG_ICON_SIZE;
                        int gearY = y + (SIDEBAR_ITEM_HEIGHT - CONFIG_ICON_SIZE) / 2;
                        boolean gearHovered = mouseX >= gearX + xo && mouseX <= gearX + CONFIG_ICON_SIZE + xo
                                && mouseY >= gearY && mouseY <= gearY + CONFIG_ICON_SIZE;
                        int tint = gearHovered ? 0xFFFFFFFF : 0xCCAAAAAA;
                        guiGraphics.setColor(
                                ((tint >> 16) & 0xFF) / 255f,
                                ((tint >> 8) & 0xFF) / 255f,
                                (tint & 0xFF) / 255f,
                                ((tint >> 24) & 0xFF) / 255f);
                        guiGraphics.blit(SETTINGS_ICON, gearX, gearY, 0, 0, CONFIG_ICON_SIZE, CONFIG_ICON_SIZE, CONFIG_ICON_SIZE, CONFIG_ICON_SIZE);
                        guiGraphics.setColor(1f, 1f, 1f, 1f);
                    }
                }
                y += SIDEBAR_ITEM_HEIGHT;
            }
        }
        sidebarContentH = Math.max(0, y - SIDEBAR_TOP + sidebarScroll);
        // A shorter list after switching conversations must keep the offset in range
        sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll()));
        if (shifted) guiGraphics.pose().popPose();
        guiGraphics.disableScissor();
    }

    /** Joins or leaves the room on click, so no gear; occupants render under it via {@link #renderVoiceMemberEntry}. */
    private void renderVoiceRoomEntry(GuiGraphics guiGraphics, SidebarEntry entry, int y, boolean hovered) {
        int subH = SIDEBAR_ITEM_HEIGHT - 4;
        if (hovered) {
            Ui.fillRoundedRect(guiGraphics, 8, y + 2, sidebarWidth() - 8, subH, 3, Theme.hoverRow());
        }
        if (entry.voiceJoined) {
            Ui.fillRoundedRect(guiGraphics, 8, y + 4, 2, subH - 4, 1, Theme.accent());
        }
        int iconSize = 8;
        int iconX = 14;
        int iconY = y + (SIDEBAR_ITEM_HEIGHT - iconSize) / 2;
        float alpha = entry.voiceJoined ? 1f : 0.6f;
        guiGraphics.setColor(1f, 1f, 1f, alpha);
        guiGraphics.blit(VOICE_ICON, iconX, iconY, 0, 0, iconSize, iconSize, iconSize, iconSize);
        guiGraphics.setColor(1f, 1f, 1f, 1f);
        guiGraphics.drawString(font, entry.displayName, iconX + iconSize + 4, y + 5,
                entry.voiceJoined ? Theme.text() : Theme.textInactive(), false);
    }

    /** Occupant row: face plus name, smaller and dimmer so it reads as nested inside the room. */
    private void renderVoiceMemberEntry(GuiGraphics guiGraphics, SidebarEntry entry, int y) {
        int face = 10;
        int faceX = 26;
        int faceY = y + (SIDEBAR_ITEM_HEIGHT - face) / 2;
        drawPlayerFace(guiGraphics, entry.targetUuid, faceX, faceY, face, Theme.sidebarBg());
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(faceX + face + 4, y + 5, 0);
        guiGraphics.pose().scale(0.8f, 0.8f, 1f);
        guiGraphics.drawString(font, entry.displayName, 0, 0, Theme.textDim(), false);
        guiGraphics.pose().popPose();
    }

    /** Channel caption inside the voice section; dim and smaller, so it reads as a group label. */
    private void renderVoiceGroupEntry(GuiGraphics guiGraphics, SidebarEntry entry, int y) {
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(12, y + 6, 0);
        guiGraphics.pose().scale(0.72f, 0.72f, 1f);
        guiGraphics.drawString(font, Component.literal("# ").append(entry.displayName),
                0, 0, Theme.textFaint(), false);
        guiGraphics.pose().popPose();
    }

    private void renderSubSidebarEntry(GuiGraphics guiGraphics, SidebarEntry entry, int y,
                                       int mouseX, int mouseY, boolean active, boolean hovered) {
        int depth = Math.max(1, entry.indent);
        int subH = SIDEBAR_ITEM_HEIGHT - 4;
        int bgColor = active ? 0x33FFFFFF : (hovered ? Theme.hoverRow() : 0x00000000);
        if (bgColor != 0) {
            Ui.fillRoundedRect(guiGraphics, 8, y + 2, sidebarWidth() - 8, subH, 3, bgColor);
        }
        if (active) {
            int barX = 8 + (depth - 1) * 6;
            Ui.fillRoundedRect(guiGraphics, barX, y + 4, 2, subH - 4, 1, Theme.accent());
        }
        int textX = 14 + depth * 10;
        int textY = y + 5;
        float scale = depth >= 3 ? 0.68f : (depth == 2 ? 0.74f : 0.8f);
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(textX, textY, 0);
        guiGraphics.pose().scale(scale, scale, 1);
        int color = active ? Theme.text() : Theme.textInactive();
        guiGraphics.drawString(font, entry.displayName, 0, 0, color, false);
        guiGraphics.pose().popPose();

        int gearX = sidebarWidth() - 6 - CONFIG_ICON_SIZE;
        int gearY = y + (subH - CONFIG_ICON_SIZE) / 2 + 1;
        boolean gearHovered = mouseX >= gearX + sidebarLeft() && mouseX <= gearX + CONFIG_ICON_SIZE + sidebarLeft()
                && mouseY >= gearY && mouseY <= gearY + CONFIG_ICON_SIZE;
        int tint = gearHovered ? 0xFFFFFFFF : 0xAA999999;
        guiGraphics.setColor(
                ((tint >> 16) & 0xFF) / 255f,
                ((tint >> 8) & 0xFF) / 255f,
                (tint & 0xFF) / 255f,
                ((tint >> 24) & 0xFF) / 255f);
        guiGraphics.blit(SETTINGS_ICON, gearX, gearY, 0, 0, CONFIG_ICON_SIZE, CONFIG_ICON_SIZE, CONFIG_ICON_SIZE, CONFIG_ICON_SIZE);
        guiGraphics.setColor(1f, 1f, 1f, 1f);
    }

    private void drawPlayerFace(GuiGraphics guiGraphics, UUID uuid, int x, int y, int size, int cornerColor) {
        if (uuid == null) return;
        PlayerFaceRenderer.draw(guiGraphics, PlayerSkinCache.getSkin(uuid), x, y, size);
        int r = Theme.avatarRadius();
        if (r > 0) Ui.fillAvatarCorners(guiGraphics, x, y, size, r, cornerColor);
    }

    /**
     * Draws the portrait for a chat row, preferring a virtual participant's own art.
     *
     * A participant has no skin, so drawing it through PlayerFaceRenderer would fall back to the
     * default Steve; its registered texture is used instead, sized to the row.
     */
    private void drawMessageAvatar(GuiGraphics g, ChatMessageData msg, int x, int y, int size, int cornerColor) {
        cn.sarskin.ChatSphere.api.VirtualParticipant participant =
                cn.sarskin.ChatSphere.client.addon.VirtualParticipants.forMessage(msg.messageId());
        if (participant != null && participant.portrait() != null) {
            // The texture is a 64x64 face like a skin, so the head area is the top-left eighth
            int src = Math.max(1, size / 2);
            g.blit(participant.portrait(), x, y, size, size, 8f, 8f, 8, 8, 64, 64);
            int r = Theme.avatarRadius();
            if (r > 0) Ui.fillAvatarCorners(g, x, y, size, r, cornerColor);
            return;
        }
        drawPlayerFace(g, msg.senderUuid(), x, y, size, cornerColor);
    }

    private void drawHeaderBar(GuiGraphics guiGraphics) {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        ChatMessageData.ConversationType type = history.getConversationType(currentConversation);

        Component header;
        if (type == ChatMessageData.ConversationType.COMMAND) {
            header = Component.literal("> ")
                    .append(history.getConversationDisplayName(currentConversation))
                    .withStyle(ChatFormatting.BOLD);
        } else if (type == ChatMessageData.ConversationType.CHANNEL) {
            header = Component.literal("# ").append(history.getConversationDisplayName(currentConversation))
                    .withStyle(ChatFormatting.BOLD);
        } else {
            header = Component.literal("").append(history.getConversationDisplayName(currentConversation))
                    .withStyle(ChatFormatting.BOLD);
        }

        int hw = font.width(header);
        int headerX = sidebarLeft() + (this.width - chatLeft() - hw) / 2;
        guiGraphics.drawString(font, header, headerX, 3, Theme.floatingText(), false);

        drawTypingNames(guiGraphics, headerX, hw);

        if (type == ChatMessageData.ConversationType.PRIVATE) {
            boolean online = currentConversation != null && isTargetOnline(currentConversation);
            int dotX = chatLeft() + 4;
            int dotY = 6;
            int dotR = 3;
            int dotColor = online ? 0xFF44FF44 : 0xFF666666;
            guiGraphics.fill(dotX - dotR, dotY - dotR, dotX + dotR, dotY + dotR, dotColor);
        }

        if (isCurrentChannelMuted()) {
            int barY = HEADER_BAR_HEIGHT + 2;
            guiGraphics.fill(chatLeft(), barY, width, barY + MUTE_BAR_H, 0xCC661111);
            guiGraphics.fill(chatLeft(), barY + MUTE_BAR_H - 1, width, barY + MUTE_BAR_H, 0xFF441111);
            Component muteText = Component.translatable("chatsphere.mute.feedback");
            guiGraphics.drawString(font, muteText, chatLeft() + 6, barY + 3, 0xFFFF8888, false);
        }
    }

    /** Names of players typing, drawn on the right of the header bar. */
    private void drawTypingNames(GuiGraphics g, int headerX, int headerWidth) {
        if (!ModClientConfig.CONFIG.typingIndicator.get()) return;
        List<String> names = ChatHistoryManager.getInstance().typingNames(currentConversation);
        if (names.isEmpty()) return;
        Component text = names.size() == 1
                ? Component.translatable("chatsphere.typing.one", names.get(0))
                : Component.translatable("chatsphere.typing.many", names.get(0), names.size() - 1);
        int textW = font.width(text);
        int right = width - 6;
        if (headerX + headerWidth + 6 + textW > right) return;
        g.drawString(font, text, right - textW, 3, Theme.floatingText(), false);
    }

    private boolean isTargetOnline(String convId) {
        if (minecraft == null || minecraft.player == null || convId == null || !convId.contains(":"))
            return false;
        String[] parts = convId.split(":");
        String localStr = minecraft.player.getUUID().toString();
        String targetStr = parts[0].equals(localStr) ? parts[1] : parts[0];
        return onlinePlayers.containsKey(targetStr);
    }

    private boolean isCurrentChannelMuted() {
        if (minecraft == null || minecraft.player == null) return false;
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        if (history.getConversationType(currentConversation) != ChatMessageData.ConversationType.CHANNEL)
            return false;
        var cfg = history.getChannelConfig(currentConversation);
        return isMutedEntry(cfg.mutedPlayers, minecraft.player.getUUID().toString());
    }

    /** Mute entries are "uuid" (permanent) or "uuid:untilMillis" (timed). */
    private static boolean isMutedEntry(List<String> mutedPlayers, String playerUuid) {
        long now = System.currentTimeMillis();
        for (String e : mutedPlayers) {
            String uuidPart = e;
            long until = Long.MAX_VALUE;
            int colon = e.indexOf(':');
            if (colon > 0) {
                uuidPart = e.substring(0, colon);
                try {
                    until = Long.parseLong(e.substring(colon + 1));
                } catch (NumberFormatException ignored) {
                    until = 0;
                }
            }
            if (uuidPart.equals(playerUuid) && until > now) return true;
        }
        return false;
    }

    private void renderNotificationBar(GuiGraphics g, int screenHeight) {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        int unread = history.getUnreadCount(currentConversation);
        boolean atBottom = scrollOffset <= 1;
        if (atBottom) {
            unread = 0;
        }
        if (unread <= 0) return;

        int barY = screenHeight - TOOLBAR_HEIGHT - INPUT_STRIP_H - NOTIF_BAR_H;
        notifBarY = barY;
        int barH = NOTIF_BAR_H;

        g.fillGradient(chatLeft(), barY, width, barY + barH, Theme.notifGradTop(), Theme.notifGradBot());

        // notificationPulse animation
        float pulse = ThemeAnim.pulseFactor(CustomTheme.INSTANCE.anim("notificationPulse"));
        int lineColor;
        int textColor = 0xFFFFCC66;
        if (pulse >= 0) {
            int a = (int) (0x33 + 0xCC * pulse);
            lineColor = (a << 24) | (Theme.accentLine() & 0xFFFFFF);
            if (pulse > 0.8f) textColor = 0xFFFFFFFF;
        } else {
            lineColor = Theme.accentLine();
        }
        g.fill(chatLeft(), barY, width, barY + 1, lineColor);
        g.fill(chatLeft(), barY + barH - 1, width, barY + barH, lineColor);

        String text = Component.translatable("chatsphere.notif.new_messages", unread).getString() + " \u25BD";
        int textW = font.width(text);
        int textX = sidebarLeft() + (width - chatLeft() - textW) / 2;
        g.drawString(font, text, textX + 1, barY + 5, 0xAA000000, false);
        g.drawString(font, text, textX, barY + 4, textColor, false);
    }

    private int chatAreaTop() {
        return HEADER_BAR_HEIGHT + 6 + (isCurrentChannelMuted() ? MUTE_BAR_H : 0)
                + (consoleTabsVisible() ? TAB_STRIP_H : 0) + (pinnedBannerVisible() ? PINNED_BAR_H : 0);
    }

    /** True when a banner is drawn above the message list, so the list has to start lower. */
    private boolean pinnedBannerVisible() {
        if (COMMAND_CONVERSATION_ID.equals(currentConversation)) return false;
        if (currentConversation.contains(":")) return false;
        return !ChatHistoryManager.getInstance().pinnedMessageId(currentConversation).isEmpty();
    }

    public static void invalidateConsoleTabs() {
        // The editor is its own screen, so fall back to the chat screen it was opened from
        ModChatScreen chat = Minecraft.getInstance().screen instanceof ModChatScreen screen
                ? screen : activeScreen;
        if (chat == null) return;
        chat.cachedTabs = null;
        chat.cachedTabsRaw = null;
        chat.consoleView = null;
        chat.consoleViewSig = Integer.MIN_VALUE;
        chat.consoleTabIndex = Math.max(0, chat.consoleTabIndex);
        chat.scrollOffset = 0;
    }

    private void renderConsoleTabs(GuiGraphics g, int mouseX, int mouseY) {
        if (!consoleTabsVisible()) return;
        List<ConsoleTabs.Tab> tabs = tabs();
        int x = chatLeft() + 6;
        int y = HEADER_BAR_HEIGHT + 6 + (isCurrentChannelMuted() ? MUTE_BAR_H : 0);
        for (int i = 0; i <= tabs.size(); i++) {
            String name = i == 0
                    ? Component.translatable("screen.chatsphere.console_tabs.all").getString()
                    : tabs.get(i - 1).name();
            int w = font.width(name) + 12;
            boolean selected = i == consoleTabIndex;
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + TAB_STRIP_H - 2;
            int bg = selected ? Theme.activeRow() : (hover ? Theme.hoverRow() : Theme.iconBtnBg());
            Ui.fillRoundedRect(g, x, y, w, TAB_STRIP_H - 2, Theme.buttonRadius(), bg);
            g.drawString(font, name, x + 6, y + 5, selected ? Theme.accent() : Theme.textDim(), false);
            x += w + 4;
        }
    }

    private boolean consoleTabClicked(double mouseX, double mouseY) {
        if (!consoleTabsVisible()) return false;
        List<ConsoleTabs.Tab> tabs = tabs();
        int x = chatLeft() + 6;
        int y = HEADER_BAR_HEIGHT + 6 + (isCurrentChannelMuted() ? MUTE_BAR_H : 0);
        if (mouseY < y || mouseY >= y + TAB_STRIP_H - 2) return false;
        for (int i = 0; i <= tabs.size(); i++) {
            int w = font.width(i == 0
                    ? Component.translatable("screen.chatsphere.console_tabs.all").getString()
                    : tabs.get(i - 1).name()) + 12;
            if (mouseX >= x && mouseX < x + w) {
                consoleTabIndex = i;
                lastConsoleTabIndex = i;
                consoleViewSig = Integer.MIN_VALUE;
                scrollOffset = 0;
                return true;
            }
            x += w + 4;
        }
        return false;
    }

    private void renderMessages(GuiGraphics guiGraphics, int mouseX, int mouseY, int screenWidth, int screenHeight) {
        int chatAreaLeft = chatLeft() + 4;
        int chatAreaRight = screenWidth - 4;
        int chatAreaTop = chatAreaTop();
        int chatAreaBottom = screenHeight - TOOLBAR_HEIGHT - INPUT_STRIP_H - MESSAGE_BOTTOM_PAD - (replyBar.targetIndex >= 0 ? ReplyBarWidget.BAR_HEIGHT + 2 : 0);

        ChatHistoryManager history = ChatHistoryManager.getInstance();
        List<ChatMessageData> messages = history.getMessagesByConversation(currentConversation);
        boolean commandConv = COMMAND_CONVERSATION_ID.equals(currentConversation);
        List<Integer> view = commandConv ? consoleView(messages) : null;
        int totalMessages = view != null ? view.size() : messages.size();
        if (totalMessages == 0) return;
        ScrollLimit limit = scrollLimit();
        scrollOffset = Math.max(0, Math.min(scrollOffset, limit.rows()));
        if (scrollOffset != lastSubRow) {
            scrollSubPx = 0;
            lastSubRow = scrollOffset;
        }
        // Only at the limit is the content taller than the viewport, so only there does it shift
        int topShift = limit.rows() > 0 && scrollOffset >= limit.rows() ? limit.overflow() : 0;
        synchronized (cmdHitBoxes) { cmdHitBoxes.clear(); }
        synchronized (voiceHitBoxes) { voiceHitBoxes.clear(); }
        synchronized (bubbleHitBoxes) { bubbleHitBoxes.clear(); }
        synchronized (replyQuoteHitBoxes) { replyQuoteHitBoxes.clear(); }
        frameRowHeights.clear();
        synchronized (linkCardHits) { linkCardHits.clear(); }
        synchronized (imageHits) { imageHits.clear(); }
        synchronized (itemHitBoxes) { itemHitBoxes.clear(); }
        synchronized (richTextHitBoxes) { richTextHitBoxes.clear(); }
        synchronized (avatarHitBoxes) { avatarHitBoxes.clear(); }

        int yOffset = chatAreaBottom + topShift + scrollSubPx;
        int idx = Math.max(0, totalMessages - 1 - scrollOffset);
        int sepInterval = ModClientConfig.CONFIG.timeSeparatorMinutes.get();
        String lastTimeKey = null;

        ChatHistoryManager historyMgr = history;
        boolean streamRows = Theme.stream();
        int unreadCount = streamRows ? history.getUnreadCount(currentConversation) : 0;
        Set<Integer> searchSet = showSearch && !searchResults.isEmpty() ? new HashSet<>(searchResults) : Set.of();
        Map<ChatMessageData, Integer> globalIndexMap = null;
        if (!commandConv) {
            List<ChatMessageData> all = history.snapshotAllMessages();
            globalIndexMap = new HashMap<>(all.size());
            for (int j = 0; j < all.size(); j++) {
                globalIndexMap.putIfAbsent(all.get(j), j);
            }
        }
        for (int row = idx; row >= 0; row--) {
            int i = view != null ? view.get(row) : row;
            ChatMessageData msg = messages.get(i);
            int globalIdx = commandConv ? i : globalIndexMap.getOrDefault(msg, -1);

            if (unreadCount > 0 && row == totalMessages - unreadCount) {
                yOffset -= 18;
                if (yOffset < chatAreaTop) break;
                String label = Component.translatable("screen.chatsphere.unread_divider").getString();
                int lw = font.width(label);
                int cy = yOffset + 8;
                int lineColor = 0xFFF23F42;
                int centerX = chatAreaLeft + (chatAreaRight - chatAreaLeft - lw) / 2;
                guiGraphics.drawString(font, label, centerX, yOffset + 1, lineColor, false);
                guiGraphics.fill(chatAreaLeft + 4, cy, centerX - 6, cy + 1, lineColor);
                guiGraphics.fill(centerX + lw + 6, cy, chatAreaRight - 4, cy + 1, lineColor);
            }

            if (msg.senderUuid() != null && historyMgr.isPlayerBlocked(msg.senderUuid().toString())) {
                yOffset -= 2;
                continue;
            }

            if (sepInterval > 0 && !streamRows) {
                String key = ChatHistoryManager.timeSeparatorKey(msg.timestamp(), sepInterval);
                if (lastTimeKey != null && !key.equals(lastTimeKey)) {
                    yOffset -= 16;
                    if (yOffset < chatAreaTop) break;
                    String sepText = ChatHistoryManager.formatTimestampSmart(msg.timestamp());
                    int sepW = font.width(sepText);
                    int sepX = chatAreaLeft + (chatAreaRight - chatAreaLeft - sepW) / 2;
                    guiGraphics.drawString(font, sepText, sepX, yOffset + 1, Theme.floatingTextDim(), false);
                    guiGraphics.fill(chatAreaLeft + 8, yOffset + 10, chatAreaRight - 8, yOffset + 11, Theme.sectionLine());
                }
                lastTimeKey = key;
            } else if (streamRows && row + 1 < totalMessages) {
                ChatMessageData next = messages.get(view != null ? view.get(row + 1) : row + 1);
                if (!ChatHistoryManager.isSameDay(next.timestamp(), msg.timestamp())) {
                    yOffset -= 26;
                    if (yOffset < chatAreaTop) break;
                    String sepText = ChatHistoryManager.formatDateHeader(next.timestamp());
                    int sepW = font.width(sepText);
                    int sepX = chatAreaLeft + (chatAreaRight - chatAreaLeft - sepW) / 2;
                    guiGraphics.drawString(font, sepText, sepX, yOffset + 1, Theme.floatingTextDim(), false);
                    guiGraphics.fill(chatAreaLeft + 8, yOffset + 10, sepX - 8, yOffset + 11, Theme.sectionLine());
                    guiGraphics.fill(sepX + sepW + 8, yOffset + 10, chatAreaRight - 8, yOffset + 11, Theme.sectionLine());
                }
            }

            int bubbleHeight;
            RowPaint paint;
            int cardH = linkCardHeight(msg);
            int imgH = imageBlockHeight(msg);
            int rowY = yOffset - cardH - imgH;
            if (streamRows && msg.conversationType() != ChatMessageData.ConversationType.COMMAND) {
                // Merge into the older row
                ChatMessageData older = i > 0 ? messages.get(i - 1) : null;
                paint = renderMessageRow(guiGraphics, msg, chatAreaLeft, chatAreaRight, rowY, older, globalIdx, mouseX, mouseY);
            } else {
                paint = new RowPaint(renderMessageBubble(guiGraphics, msg, chatAreaLeft, chatAreaRight, rowY), false, 0, 0, 0, 0, false);
            }
            bubbleHeight = paint.height() + cardH + imgH;
            // Conversation-local key: the scroll limit reads rows by this index, not the global one
            frameRowHeights.put(i, bubbleHeight + 2);
            int rowTop = yOffset - bubbleHeight;
            int contentX = lastContentX > 0 ? lastContentX : chatAreaLeft + 10;
            int contentW = lastContentW > 0 ? lastContentW : Math.max(40, chatAreaRight - contentX - 10);
            if (cardH > 0) renderLinkCards(guiGraphics, msg, contentX, contentX + contentW, rowY, mouseX, mouseY);
            if (imgH > 0) renderImageBlocks(guiGraphics, msg, contentX, rowY + cardH, contentW);
            synchronized (bubbleHitBoxes) {
                // Only the bubble reacts to a right click, not cards, images or the row's empty tail
                int hitX = lastBubbleX >= 0 ? lastBubbleX : chatAreaLeft;
                int hitW = lastBubbleW > 0 ? lastBubbleW : chatAreaRight - chatAreaLeft;
                int bubbleTop = rowY - paint.height();
                bubbleHitBoxes.add(new BubbleHit(hitX, bubbleTop, hitW, paint.height() + 2, globalIdx));
            }
            if (showSearch && !searchQuery.isEmpty() && !searchResults.isEmpty()) {
                if (searchSet.contains(globalIdx)) {
                    boolean isCurrent = searchResultIndex >= 0 && searchResultIndex < searchResults.size()
                            && searchResults.get(searchResultIndex) == globalIdx;
                    int hlColor = isCurrent ? 0x44FFAA00 : 0x228888FF;
                    if (paint.emojiOnly()) {
                        Ui.fillRoundedRect(guiGraphics, paint.emojiX() - 6, paint.emojiY() - 2, paint.emojiW() + 12, paint.emojiH() + 4, 8, hlColor);
                    } else {
                        guiGraphics.fill(chatAreaLeft, rowTop + 2, chatAreaRight, yOffset + 2, hlColor);
                    }
                }
            }
            if (replyHighlightTarget >= 0) {
                if (globalIdx == replyHighlightTarget) {
                    if (paint.emojiOnly()) {
                        Ui.fillRoundedRect(guiGraphics, paint.emojiX() - 6, paint.emojiY() - 2, paint.emojiW() + 12, paint.emojiH() + 4, 8, 0x4433AA33);
                    } else {
                        guiGraphics.fill(chatAreaLeft, rowTop + 2, chatAreaRight, yOffset + 2, 0x4433AA33);
                    }
                }
            }
            yOffset -= bubbleHeight + 2;
            if (yOffset < chatAreaTop) break;
        }
    }

    /** Banner across the top of the channel holding the pinned message; clicking it jumps there. */
    private void renderPinnedBanner(GuiGraphics g, int mouseX, int mouseY, int left, int right, int top) {
        pinnedBannerHit = false;
        if (!pinnedBannerVisible()) return;
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        String pinned = history.pinnedMessageId(currentConversation);
        ChatMessageData msg = history.messageById(pinned);
        // Sits in the band chatAreaTop reserved for it, above the message list
        int h = PINNED_BAR_H;
        int y = top - h;
        boolean hovered = mouseX >= left && mouseX < right && mouseY >= y && mouseY < y + h;
        g.fill(left, y, right, y + h, hovered ? Theme.menuHover() : Theme.popupBg3());
        String label = Component.translatable("screen.chatsphere.pinned.title").getString() + "  ";
        String body = msg != null ? msg.content().getString()
                : Component.translatable("screen.chatsphere.pinned.missing").getString();
        String text = label + body;
        int maxW = right - left - 8;
        while (font.width(text) > maxW && text.length() > 1) {
            text = text.substring(0, text.length() - 1);
        }
        g.drawString(font, text, left + 4, y + 5, Theme.textDim(), false);
        pinnedBannerHit = true;
        pinnedBannerMsgId = pinned;
    }

    private RowPaint renderMessageRow(GuiGraphics g, ChatMessageData msg, int areaLeft, int areaRight, int y,
                                      ChatMessageData prev, int globalIdx, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getInstance();
        boolean showName = ModClientConfig.CONFIG.showSenderName.get();
        boolean showAvatar = ModClientConfig.CONFIG.showAvatar.get();
        // Reset per row: a row that bails out must not inherit the previous row's rect
        lastBubbleX = -1;
        lastBubbleW = 0;

        boolean merge = prev != null
                && prev.senderUuid() != null && msg.senderUuid() != null
                && prev.senderUuid().equals(msg.senderUuid())
                && Math.abs(msg.timestamp() - prev.timestamp()) < 5L * 60L * 1000L;

        int lineH = mc.font.lineHeight + 1;
        int dupW = msg.duplicateCount() > 1 ? mc.font.width("x" + msg.duplicateCount()) : 0;
        int textX = areaLeft + rowAvatarCol();
        int textAreaW = Math.max(120, areaRight - textX - 4 - (merge && dupW > 0 ? dupW + 6 : 0));

        Component contentText = displayText(msg);
        boolean isVoice = msg.content().getString().startsWith("VoiceMessage#")
                && ModVoiceMessagesIntegration.isVoiceMessagesLoaded();
        java.util.UUID vmUuid = null;
        if (isVoice) {
            try {
                vmUuid = java.util.UUID.fromString(msg.content().getString().substring("VoiceMessage#".length()));
            } catch (Exception ignored) {
                isVoice = false;
            }
        }

        List<Component> displayLines = getWrappedLines(mc, msg, contentText, false, textAreaW);
        int contentH = linesContentH(displayLines, lineH);
        if (msg.replyContent() != null) contentH += lineH;
        if (msg.itemNbt() != null && !msg.itemNbt().isEmpty()) contentH += 18;
        if (isVoice) contentH = Math.max(contentH, 20);

        boolean pureEmoji = displayLines.size() == 1
                && !displayLines.get(0).getString().isEmpty()
                && EmojiRegistry.isEmojiOnly(displayLines.get(0).getString())
                && msg.replyContent() == null
                && (msg.itemNbt() == null || msg.itemNbt().isEmpty())
                && !isVoice;
        int emojiBlockX = 0, emojiBlockY = 0, emojiBlockW = 0, emojiBlockH = 0;
        if (pureEmoji) {
            contentH = 26;
            emojiBlockW = mc.font.width(displayLines.get(0)) + 8;
        }

        int headerH = merge ? 0 : lineH;
        int contentPaintH = headerH + contentH;
        int rowH = Math.max(contentPaintH, (merge ? 0 : rowAvatarSize()) + 4);
        int rowTop = y - rowH;
        if (rowTop + rowH < HEADER_BAR_HEIGHT + 6) return new RowPaint(rowH + 2, false, 0, 0, 0, 0, false);

        // Stream rows have no bubble; the text column is what a right click may target
        int textHitW = 0;
        if (pureEmoji) {
            textHitW = emojiBlockW;
        } else {
            for (Component line : displayLines) textHitW = Math.max(textHitW, mc.font.width(line));
            if (msg.replyContent() != null) textHitW = Math.max(textHitW, mc.font.width(" \u2191 " + msg.replySender()));
            if (msg.itemNbt() != null && !msg.itemNbt().isEmpty()) textHitW = Math.max(textHitW, 18);
        }
        if (dupW > 0) textHitW += dupW + 4;
        lastBubbleX = textX;
        lastBubbleW = Math.min(textAreaW, textHitW + 8);

        long spawnMs = msgSpawnMs.computeIfAbsent(msg, k -> System.currentTimeMillis());
        AnimSpec slideIn = CustomTheme.INSTANCE.anim("messageSlideIn");
        AnimSpec fadeIn = CustomTheme.INSTANCE.anim("bubbleFadeIn");
        float slideP = ThemeAnim.progress(spawnMs, slideIn);
        float fadeP = ThemeAnim.progress(spawnMs, fadeIn);
        if (slideP < 0 && fadeP < 0) {
            Long stamp = msgSpawnMs.get(msg);
            if (stamp != null && stamp != 0L) msgSpawnMs.put(msg, 0L);
        }
        boolean animating = slideP >= 0;
        if (animating) {
            g.pose().pushPose();
            g.pose().translate(0, (1 - slideP) * 10, 0);
        }
        if (fadeP >= 0) g.setColor(1f, 1f, 1f, 0.2f + 0.8f * fadeP);

        boolean hovered = mouseX >= areaLeft && mouseX <= areaRight && mouseY >= rowTop && mouseY < y;

        if (!merge && showAvatar && msg.senderUuid() != null) {
            int avSize = rowAvatarSize();
            int avX = textX - avSize - 8;
            int avY = rowTop + 2;
            drawMessageAvatar(g, msg, avX, avY, avSize, Theme.sidebarBg());
            // Avatar hit area (includes name/action column)
            synchronized (avatarHitBoxes) {
                avatarHitBoxes.add(new AvatarHit(areaLeft, rowTop, Math.min(textX - areaLeft, rowAvatarCol() - 4), rowH,
                        msg.senderName().getString(), msg.senderUuid()));
            }
        }

        lastContentX = textX;
        lastContentW = Math.max(40, areaRight - textX - 24);
        int textY = rowTop + headerH;
        if (pureEmoji) {
            emojiBlockX = textX - 2;
            emojiBlockY = textY + EmojiRegistry.EMOJI_Y_OFFSET;
            emojiBlockH = 22;
        }
        if (!merge && showName) {
            String nameStr = msg.senderName().getString();
            cn.sarskin.ChatSphere.api.VirtualParticipant speaker =
                    cn.sarskin.ChatSphere.client.addon.VirtualParticipants.forMessage(msg.messageId());
            int nameColor = speaker != null && speaker.nameColor() != 0
                    ? 0xFF000000 | speaker.nameColor()
                    : Theme.nameColor(nameStr);
            g.drawString(mc.font, nameStr, textX, rowTop, nameColor, false);
            // A short tag after the name marks the speaker as something other than a player
            if (speaker != null && !speaker.tag().isEmpty()) {
                String tag = speaker.tag();
                int tagX = textX + mc.font.width(nameStr) + 4;
                g.drawString(mc.font, tag, tagX, rowTop, Theme.textDim(), false);
            }
        }
        if (!merge) {
            String ts = ChatHistoryManager.formatTimestampSmart(msg.timestamp());
            int tsX = areaRight - mc.font.width(ts) - 4;
            g.drawString(mc.font, ts, tsX, rowTop, Theme.textDim(), false);
        }
        if (dupW > 0) {
            drawDupBadge(g, msg, areaRight - mc.font.width(dupLabelOf(msg)) - 4, rowTop + headerH + 1, areaLeft, areaRight);
        }

        if (msg.replyContent() != null) {
            String rawReply = "\u2191 " + msg.replySender() + ": " + quoteTextForDisplay(msg.replyContent());
            String truncated = mc.font.plainSubstrByWidth(rawReply, textAreaW);
            Component replyLine = EmojiRegistry.toComponent(truncated);
            int emojiOff = EmojiRegistry.containsPua(replyLine) ? EmojiRegistry.EMOJI_Y_OFFSET : 0;
            if (CustomEmojiRegistry.containsToken(replyLine)) {
                CustomEmojiRegistry.renderLine(g, replyLine, textX, textY + emojiOff, Theme.accent(), false);
            } else {
                g.drawString(mc.font, replyLine, textX, textY + emojiOff, Theme.accent(), false);
            }
            synchronized (replyQuoteHitBoxes) {
                replyQuoteHitBoxes.add(new ReplyQuoteHit(textX, textY, mc.font.width(truncated), lineH,
                        msg.replySender(), msg.replyContent()));
            }
            textY += lineH;
        }

        boolean itemRendered = false;
        if (msg.itemNbt() != null && !msg.itemNbt().isEmpty()) {
            ItemStack stack = msg.parsedItem();
            if (!stack.isEmpty()) {
                g.renderItem(stack, textX, textY);
                String nameStr = mc.font.plainSubstrByWidth(stack.getHoverName().getString(), Math.max(textAreaW - 18, 0));
                g.drawString(mc.font, nameStr, textX + 18, textY + 4, 0xFFFFAA00, false);
                synchronized (itemHitBoxes) {
                    itemHitBoxes.add(new BubbleItemHit(textX, textY, 18 + mc.font.width(nameStr), 16, stack));
                }
                textY += 18;
                itemRendered = true;
            }
        }

        if (pureEmoji) {
            int emojiOff = EmojiRegistry.containsPua(contentText) ? EmojiRegistry.EMOJI_Y_OFFSET : 0;
            Component line = displayLines.get(0);
            g.drawString(mc.font, line, textX, textY + emojiOff, Theme.text(), false);
            emojiBlockY = textY + emojiOff;
        } else if (isVoice) {
            int vmW = textAreaW, vmH = 20;
            Object pp = voicePlayerCache.computeIfAbsent(vmUuid, u -> ModVoiceMessagesIntegration.createPlaybackPlayer(u, 0x00000000));
            if (pp != null) {
                ModVoiceMessagesIntegration.setupPlaybackPlayer(pp, textX, textY, vmW, vmH);
                ModVoiceMessagesIntegration.renderPlaybackPlayer(pp, g);
                synchronized (voiceHitBoxes) { voiceHitBoxes.add(new VoiceHit(textX, textY, vmW, vmH, vmUuid, pp)); }
            } else {
                g.drawString(mc.font, Component.translatable("chatsphere.voice.received"), textX, textY, Theme.textDim(), false);
            }
        } else if (!itemRendered || !ITEM_REF_PATTERN.matcher(contentText.getString()).matches()) {
            int emojiOff = EmojiRegistry.containsPua(contentText) ? EmojiRegistry.EMOJI_Y_OFFSET : 0;
            int ly = textY + emojiOff;
            for (int li = 0; li < displayLines.size(); li++) {
                Component line = displayLines.get(li);
                if (line.getString().isEmpty()) {
                    ly += lineH;
                    continue;
                }
                int emojiH = CustomEmojiRegistry.lineHeightFor(line.getString());
                int lh = emojiH > 0 ? Math.max(lineH, emojiH + 2) : lineH;
                if (CustomEmojiRegistry.containsToken(line)) {
                    CustomEmojiRegistry.renderLine(g, line, textX, ly, Theme.text(), false);
                } else {
                    g.drawString(mc.font, line, textX, ly, Theme.text(), false);
                }
                if (!isAdvancement(msg) && hasInteractive(line)) {
                    synchronized (richTextHitBoxes) {
                        richTextHitBoxes.add(new RichTextHit(textX, ly,
                                mc.font.width(line), lineH, line));
                    }
                }
                ly += lh;
            }
        }

        if (fadeP >= 0) g.setColor(1f, 1f, 1f, 1f);
        if (animating) g.pose().popPose();
        return new RowPaint(rowH + 2, pureEmoji, emojiBlockX, emojiBlockY, emojiBlockW, emojiBlockH, hovered);
    }

    /** The repeat badge text, or null when the message stands alone. */
    private static String dupLabelOf(ChatMessageData msg) {
        return msg.duplicateCount() > 1 ? "x" + msg.duplicateCount() : null;
    }

    /**
     * The one place that paints a repeat badge. Both render paths call it, so a placement tweak
     * only has to happen here instead of in every branch.
     */
    private static void drawDupBadge(GuiGraphics g, ChatMessageData msg, int x, int y,
                                     int areaLeft, int areaRight) {
        String label = dupLabelOf(msg);
        if (label == null) return;
        int width = Minecraft.getInstance().font.width(label);
        // Keep the badge inside the message column no matter which side the caller picked
        int drawX = Math.max(areaLeft + 2, Math.min(x, areaRight - width - 2));
        g.drawString(Minecraft.getInstance().font, label, drawX, y, 0xFFFFAA00, false);
    }

    private int renderMessageBubble(GuiGraphics guiGraphics, ChatMessageData msg,
                                    int areaLeft, int areaRight, int y) {
        Minecraft mc = Minecraft.getInstance();
        lastBubbleX = -1;
        lastBubbleW = 0;
        boolean showName = ModClientConfig.CONFIG.showSenderName.get();
        boolean showTime = ModClientConfig.CONFIG.showTimestamp.get();
        boolean showAvatar = ModClientConfig.CONFIG.showAvatar.get();

        boolean isCommand = msg.conversationType() == ChatMessageData.ConversationType.COMMAND;

        // Entrance animation tween (messageSlideIn / bubblePopIn)
        long spawnMs = msgSpawnMs.computeIfAbsent(msg, k -> System.currentTimeMillis());
        AnimSpec slideIn = CustomTheme.INSTANCE.anim("messageSlideIn");
        AnimSpec popIn = CustomTheme.INSTANCE.anim("bubblePopIn");
        AnimSpec fadeIn = CustomTheme.INSTANCE.anim("bubbleFadeIn");
        float slideP = isCommand ? -1 : ThemeAnim.progress(spawnMs, slideIn);
        float popP = isCommand ? -1 : ThemeAnim.progress(spawnMs, popIn);
        float fadeP = ThemeAnim.progress(spawnMs, fadeIn);
        boolean animating = slideP >= 0 || popP >= 0;
        if (!animating) {
            Long stamp = msgSpawnMs.get(msg);
            if (stamp != null && stamp != 0L) msgSpawnMs.put(msg, 0L);
        }

        Component contentText;
        MutableComponent infoLine = Component.literal("");
        if (isCommand) {
            contentText = msg.senderName().copy();
            if (msg.isInput()) {
                infoLine.append(Component.translatable("screen.chatsphere.cmd_input").withStyle(ChatFormatting.DARK_GREEN));
            } else {
                infoLine.append(Component.translatable("screen.chatsphere.cmd_output").withStyle(ChatFormatting.GRAY));
            }
        } else {
            contentText = displayText(msg);
            if (showName) {
                infoLine.append(msg.senderName().copy().withStyle(ChatFormatting.AQUA));
            }
        }
        // Short label for VoiceMessage#UUID when VM mod is absent
        if (contentText.getString().startsWith("VoiceMessage#") && !ModVoiceMessagesIntegration.isVoiceMessagesLoaded()) {
            contentText = Component.translatable("chatsphere.voice.received").withStyle(ChatFormatting.LIGHT_PURPLE);
        }
        if (showTime && !isCommand) {
            String ts = ChatHistoryManager.formatTimestampSmart(msg.timestamp());
            if (showName) infoLine.append("  ");
            infoLine.append(Component.literal(ts).withStyle(ChatFormatting.GRAY));
        }

        int dupW = 0;
        String dupLabel = null;
        if (msg.duplicateCount() > 1) {
            dupLabel = "x" + msg.duplicateCount();
            dupW = mc.font.width(dupLabel) + 3;
        }
        int replyW = msg.replyContent() != null ? mc.font.width(" ↑ " + msg.replySender()) : 0;

        int infoWidth = mc.font.width(infoLine);
        int maxLineWidth = infoWidth;
        if (isCommand) {
            int prefixWidth = mc.font.width(msg.isInput() ? "> " : "\u2192 ");
            String raw = contentText.getString();
            if (raw.contains("\n")) {
                int maxW = 0;
                for (String l : raw.split("\n", -1))
                    maxW = Math.max(maxW, mc.font.width(l));
                maxLineWidth = Math.max(maxLineWidth, maxW + prefixWidth);
            } else {
                int contentW = mc.font.width(contentText);
                maxLineWidth = Math.max(maxLineWidth, contentW + prefixWidth);
            }
        } else {
            int contentW = mc.font.width(contentText);
            maxLineWidth = Math.max(maxLineWidth, contentW);
        }

        int lineH = mc.font.lineHeight + Theme.messageLineSpacing();
        int avReserve = (showAvatar && !isCommand) ? AVATAR_SIZE + 4 : 0;
        int bubbleW = Math.min(maxLineWidth + replyW + BUBBLE_HPAD * 2, areaRight - areaLeft - avReserve - 30);
        int textAreaW = Math.max(bubbleW - BUBBLE_HPAD * 2, 40);

        List<Component> displayLines = getWrappedLines(mc, msg, contentText, isCommand, textAreaW);

        int lines = displayLines.size() + (isCommand ? 0 : 1);
        if (msg.replyContent() != null) lines++;
        if (!isCommand && msg.content().getString().startsWith("VoiceMessage#") && ModVoiceMessagesIntegration.isVoiceMessagesLoaded()) lines += 2;
        boolean hasItem = msg.itemNbt() != null && !msg.itemNbt().isEmpty();

        int contentH = linesContentH(displayLines, lineH) + (lines - displayLines.size()) * lineH;
        if (hasItem) contentH += 18 - lineH; // item line is taller than normal line
        contentH += linkCardHeight(msg) + imageBlockHeight(msg);

        int bubbleH = contentH + BUBBLE_VPAD * 2 + 1;

        int bubbleX;

        if (isCommand) {
            bubbleX = areaRight - bubbleW;
        } else if (msg.isOwn()) {
            bubbleX = Math.max(areaLeft, areaRight - bubbleW - avReserve);
        } else {
            bubbleX = Math.max(areaLeft + avReserve, areaLeft);
        }
        int bubbleY = y - bubbleH;
        if (bubbleY + bubbleH < HEADER_BAR_HEIGHT + 6) return bubbleH + 2;
        lastBubbleX = bubbleX;
        lastBubbleW = bubbleW;

        if (animating) {
            guiGraphics.pose().pushPose();
            if (slideP >= 0) guiGraphics.pose().translate(0, (1 - slideP) * 12, 0);
            if (popP >= 0) {
                float s = 0.85f + 0.15f * popP;
                float cx = bubbleX + bubbleW / 2f, cy = bubbleY + bubbleH / 2f;
                guiGraphics.pose().translate(cx, cy, 0);
                guiGraphics.pose().scale(s, s, 1);
                guiGraphics.pose().translate(-cx, -cy, 0);
            }
        }
        boolean fading = fadeP >= 0;
        if (fading) {
            float alpha = 0.15f + 0.85f * fadeP;
            guiGraphics.setColor(1f, 1f, 1f, alpha);
        }

        int bgColor;
        if (isCommand) {
            bgColor = msg.isInput() ? Theme.cmdBubbleOwnBg() : Theme.cmdBubbleOtherBg();
        } else if (msg.isOwn()) {
            bgColor = Theme.bubbleOwnFallback();
        } else {
            bgColor = Theme.bubbleOtherFallback();
        }
        boolean gradient = !isCommand && Theme.bubbleGradientEnabled();
        if (gradient) {
            Ui.fillBubbleGradient(guiGraphics, bubbleX, bubbleY, bubbleW, bubbleH, Theme.bubbleCornerRadius(),
                    Theme.bubbleGradientTop(), Theme.bubbleGradientBottom());
        } else {
            Ui.fillBubbleRect(guiGraphics, bubbleX, bubbleY, bubbleW, bubbleH,
                    Theme.bubbleCornerRadius(), bgColor);
        }

        if (dupLabel != null) {
            int dupX;
            if (msg.conversationType() == ChatMessageData.ConversationType.COMMAND
                    || msg.isOwn()) {
                dupX = bubbleX - dupW - 2;
            } else {
                dupX = bubbleX + bubbleW + 2;
            }
            drawDupBadge(guiGraphics, msg, dupX, bubbleY + (bubbleH - lineH) / 2, areaLeft, areaRight);
        }

        if (showAvatar && !isCommand) {
            UUID senderUuid = msg.senderUuid();
            if (senderUuid != null) {
                int avX = msg.isOwn() ? areaRight - AVATAR_SIZE : areaLeft;
                drawMessageAvatar(guiGraphics, msg, avX, bubbleY + 4, AVATAR_SIZE, bgColor);
            }
        }

        int textX = bubbleX + BUBBLE_HPAD;
        lastContentX = textX;
        lastContentW = Math.max(40, bubbleW - BUBBLE_HPAD * 2);
        int textY = bubbleY + BUBBLE_VPAD;

        if (msg.replyContent() != null) {
            String replyPrefix = "↑ " + msg.replySender() + ": ";
            String rawReply = replyPrefix + quoteTextForDisplay(msg.replyContent());
            String truncated = mc.font.plainSubstrByWidth(rawReply, bubbleW - BUBBLE_HPAD * 2);
            Component replyComponent = EmojiRegistry.toComponent(truncated);
            int emojiOff = EmojiRegistry.containsPua(replyComponent) ? EmojiRegistry.EMOJI_Y_OFFSET : 0;
            int replyQuoteW = mc.font.width(truncated);
            int quoteY = textY - 2;
            if (CustomEmojiRegistry.containsToken(replyComponent)) {
                CustomEmojiRegistry.renderLine(guiGraphics, replyComponent, textX, quoteY + emojiOff, Theme.accent(), false);
            } else {
                guiGraphics.drawString(mc.font, replyComponent, textX, quoteY + emojiOff, Theme.accent(), false);
            }
            synchronized (replyQuoteHitBoxes) {
                replyQuoteHitBoxes.add(new ReplyQuoteHit(textX, quoteY, replyQuoteW, lineH, msg.replySender(), msg.replyContent()));
            }
            textY += lineH;
        }

        boolean itemRendered = false;
        if (hasItem) {
            ItemStack itemStack = msg.parsedItem();
            if (!itemStack.isEmpty()) {
                guiGraphics.renderItem(itemStack, textX, textY);
                Component itemName = itemStack.getHoverName();
                int maxNameW = bubbleW - BUBBLE_HPAD * 2 - 18;
                String nameStr = mc.font.plainSubstrByWidth(itemName.getString(), Math.max(maxNameW, 0));
                int nameX = textX + 18;
                guiGraphics.drawString(mc.font, nameStr, nameX, textY + 4, 0xFFFFAA00, false);
                int itemW = 18 + mc.font.width(nameStr);
                synchronized (itemHitBoxes) {
                    itemHitBoxes.add(new BubbleItemHit(textX, textY, itemW, 16, itemStack));
                }
                textY += 18;
                itemRendered = true;
            }
        }

        if (isCommand) {
            boolean isVoice = false;
            java.util.UUID vmUuid = null;
            if (msg.content().getString().startsWith("VoiceMessage#") && ModVoiceMessagesIntegration.isVoiceMessagesLoaded()) {
                try {
                    vmUuid = java.util.UUID.fromString(msg.content().getString().substring("VoiceMessage#".length()));
                    isVoice = true;
                } catch (Exception ex) {
                    // not a voice row after all, draw it as plain text
                    isVoice = false;
                }
            }
            if (isVoice) {
                int vmBg = 0x00000000;
                int vmH = 20;
                int vmY = textY;
                if (msg.isOwn()) vmY = textY - 2;
                int vmX = textX;
                int vmW = bubbleW - BUBBLE_HPAD * 2;
                Object pp = voicePlayerCache.computeIfAbsent(vmUuid, u -> ModVoiceMessagesIntegration.createPlaybackPlayer(u, vmBg));
                if (pp != null) {
                    ModVoiceMessagesIntegration.setupPlaybackPlayer(pp, vmX, vmY, vmW, vmH);
                    ModVoiceMessagesIntegration.renderPlaybackPlayer(pp, guiGraphics);
                    synchronized (voiceHitBoxes) { voiceHitBoxes.add(new VoiceHit(vmX, vmY, vmW, vmH, vmUuid, pp)); }
                } else {
                    guiGraphics.drawString(mc.font, Component.translatable("chatsphere.voice.received"),
                            vmX, vmY, Theme.textDim(), false);
                }
            } else {
                // Scissor ignores the pose translate, so the panel offset has to be added here too
                guiGraphics.enableScissor(bubbleX + panelOriginX, bubbleY + panelOriginY,
                        bubbleX + bubbleW + panelOriginX, bubbleY + bubbleH + panelOriginY);
                int ly = textY;
                for (int li = 0; li < displayLines.size(); li++) {
                    Component line = displayLines.get(li);
                    if (line.getString().isEmpty()) {
                        ly += lineH;
                        continue;
                    }
                    int emojiH = CustomEmojiRegistry.lineHeightFor(line.getString());
                    int lh = emojiH > 0 ? Math.max(lineH, emojiH + 2) : lineH;
                    if (CustomEmojiRegistry.containsToken(line)) {
                        CustomEmojiRegistry.renderLine(guiGraphics, line, textX, ly, Theme.bubbleTextOn(bgColor), false);
                    } else {
                        guiGraphics.drawString(mc.font, line, textX, ly, Theme.bubbleTextOn(bgColor), false);
                    }
                    synchronized (cmdHitBoxes) { cmdHitBoxes.add(new CommandHit(textX, ly, textAreaW, lineH, line)); }
                    ly += lh;
                }
                guiGraphics.disableScissor();
            }
        } else {
            int textColor = Theme.bubbleTextOn(bgColor);
            guiGraphics.drawString(mc.font, infoLine, textX, textY, Theme.bubbleInfoLine(), false);
            textY += lineH + 1;
            boolean isVoice = false;
            java.util.UUID vmUuid = null;
            if (msg.content().getString().startsWith("VoiceMessage#") && ModVoiceMessagesIntegration.isVoiceMessagesLoaded()) {
                try {
                    vmUuid = java.util.UUID.fromString(msg.content().getString().substring("VoiceMessage#".length()));
                    isVoice = true;
                } catch (Exception ex) {
                    // not a voice row after all, draw it as plain text
                    isVoice = false;
                }
            }
            if (isVoice) {
                int vmBg = msg.isOwn() ? 0x44000000 : 0x44FFFFFF;
                Object pp = voicePlayerCache.computeIfAbsent(vmUuid, u -> ModVoiceMessagesIntegration.createPlaybackPlayer(u, vmBg));
                if (pp != null) {
                    int vmW = bubbleW - BUBBLE_HPAD * 2;
                    int vmH = 20;
                    ModVoiceMessagesIntegration.setupPlaybackPlayer(pp, textX, textY, vmW, vmH);
                    ModVoiceMessagesIntegration.renderPlaybackPlayer(pp, guiGraphics);
                    synchronized (voiceHitBoxes) { voiceHitBoxes.add(new VoiceHit(textX, textY, vmW, vmH, vmUuid, pp)); }
                } else {
                    guiGraphics.drawString(mc.font, Component.translatable("chatsphere.voice.received"),
                            textX, textY, Theme.textDim(), false);
                }
            } else if (!itemRendered || !ITEM_REF_PATTERN.matcher(contentText.getString()).matches()) {
                int emojiOff = EmojiRegistry.containsPua(contentText) ? EmojiRegistry.EMOJI_Y_OFFSET : 0;
                int ly = textY + emojiOff;
                for (int li = 0; li < displayLines.size(); li++) {
                    Component line = displayLines.get(li);
                    if (line.getString().isEmpty()) {
                        ly += lineH;
                        continue;
                    }
                    int emojiH = CustomEmojiRegistry.lineHeightFor(line.getString());
                    int lh = emojiH > 0 ? Math.max(lineH, emojiH + 2) : lineH;
                    if (CustomEmojiRegistry.containsToken(line)) {
                        CustomEmojiRegistry.renderLine(guiGraphics, line, textX, ly, textColor, false);
                    } else {
                        guiGraphics.drawString(mc.font, line, textX, ly, textColor, false);
                    }
                    if (!isAdvancement(msg) && hasInteractive(line)) {
                        synchronized (richTextHitBoxes) {
                            richTextHitBoxes.add(new RichTextHit(textX, ly,
                                    mc.font.width(line), lineH, line));
                        }
                    }
                    ly += lh;
                }
            }
        }

        if (fading) guiGraphics.setColor(1f, 1f, 1f, 1f);
        if (animating) guiGraphics.pose().popPose();
        return bubbleH + 2;
    }

    /**
     * Draws the floating window over the HUD while it is pinned, so the player keeps seeing chat
     * without reopening the screen. Only a preview is drawn; clicks still open the real screen, so
     * gameplay input is never captured by a pinned window.
     */
    public static boolean renderPinnedFloatWindow(GuiGraphics g) {
        if (ModClientConfig.CONFIG.chatLayoutMode.get() != 2) return false;
        if (!ModClientConfig.CONFIG.chatFloatPinned.get()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return false;

        int fullW = g.guiWidth();
        int fullH = g.guiHeight();
        // One resolver feeds both the preview and the screen, so the boxes always match
        int[] rect = floatRect(fullW, fullH);
        int x = rect[0];
        int y = rect[1];
        int w = rect[2];
        int h = rect[3];

        g.pose().pushPose();
        g.pose().translate(x, y, 0);

        // A quiet surface of its own, with the opacity the player picked for it
        int surfaceAlpha = clampInt(ModClientConfig.CONFIG.chatFloatPinnedAlpha.get(), 0, 100) * 255 / 100;
        Ui.fillRoundedRect(g, 0, 0, w, h, 6, (surfaceAlpha << 24) | (Theme.screenBgSolid() & 0x00FFFFFF));
        if (Theme.popupBorderVisible()) {
            Ui.renderRoundedOutline(g, 0, 0, w, h, 6, Theme.popupOutline());
        }

        int pad = 6;
        int lineH = mc.font.lineHeight + 2;
        int avatar = 8;
        int textX = pad + avatar + 4;
        int textW = Math.max(40, w - textX - pad);

        List<ChatMessageData> recent = new ArrayList<>(ChatHistoryManager.getInstance().getRecentMessages(24));
        Collections.reverse(recent);

        // Bottom-up layout so the newest line sits at the bottom edge, like every chat ever
        List<ChatMessageData> shown = new ArrayList<>();
        List<Integer> heights = new ArrayList<>();
        int used = pad;
        for (ChatMessageData m : recent) {
            int step = pinnedLineStep(m, textW);
            if (used + step > h - pad) break;
            shown.add(0, m);
            heights.add(0, step);
            used += step;
        }

        int rowTop = h - pad - used + pad;
        for (int i = 0; i < shown.size(); i++) {
            ChatMessageData m = shown.get(i);
            int step = heights.get(i);

            // Name on its own line, message under it: the shape this mod already uses
            String name = mc.font.plainSubstrByWidth(m.senderName().getString(), textW - 30);
            g.drawString(mc.font, name, textX, rowTop, Theme.nameColor(m.senderName().getString()), false);
            if (m.duplicateCount() > 1) {
                String badge = "x" + m.duplicateCount();
                g.drawString(mc.font, badge, w - pad - mc.font.width(badge), rowTop, 0xFFFFAA00, false);
            }

            int bodyTop = rowTop + lineH;
            int bodyLines = Math.max(1, (step - lineH) / lineH);
            List<FormattedCharSequence> wrapped = mc.font.split(displayText(m), textW);
            for (int li = 0; li < wrapped.size() && li < bodyLines; li++) {
                g.drawString(mc.font, wrapped.get(li), textX, bodyTop + li * lineH, Theme.text(), false);
            }

            if (m.senderUuid() != null) {
                PlayerFaceRenderer.draw(g, PlayerSkinCache.getSkin(m.senderUuid()), pad, rowTop, avatar);
            }
            rowTop += step;
        }

        g.pose().popPose();
        return true;
    }

    /** Height of one preview row: a name line plus however many body lines it wraps to. */
    private static int pinnedLineStep(ChatMessageData m, int textW) {
        Minecraft mc = Minecraft.getInstance();
        int bodyLines = Math.max(1, mc.font.split(displayText(m), textW).size());
        return (mc.font.lineHeight + 2) * (1 + bodyLines) + 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int getMessageCount() {
        return rowCount(ChatHistoryManager.getInstance().getMessagesByConversation(currentConversation));
    }

    /** Console rows with the selected tab applied. */
    private List<Integer> consoleView(List<ChatMessageData> messages) {
        List<ConsoleTabs.Tab> tabs = tabs();
        int size = messages.size();
        String tail = size == 0 ? "" : messages.get(size - 1).content().getString();
        int tabsHash = 1;
        for (ConsoleTabs.Tab tab : tabs) tabsHash = tabsHash * 31 + tab.name().hashCode() * 31 + tab.pattern().hashCode();
        String head = size == 0 ? "" : messages.get(0).content().getString();
        int sig = java.util.Objects.hash(size, head, tail, tabsHash, consoleTabIndex,
                ChatHistoryManager.getInstance().getCommandMessagesVersion());
        if (consoleView != null && consoleViewSig == sig) return consoleView;
        if (consoleTabIndex > tabs.size()) consoleTabIndex = 0;
        consoleView = ConsoleTabs.build(messages, tabs, consoleTabIndex);
        consoleViewSig = sig;
        return consoleView;
    }

    private List<ConsoleTabs.Tab> tabs() {
        if (!ModClientConfig.CONFIG.consoleTabsEnabled.get()) return List.of();
        String raw = ModClientConfig.CONFIG.consoleTabs.get();
        if (cachedTabs == null || !raw.equals(cachedTabsRaw)) {
            cachedTabs = ConsoleTabs.parse(raw);
            cachedTabsRaw = raw;
        }
        return cachedTabs;
    }

    private int rowCount(List<ChatMessageData> messages) {
        return COMMAND_CONVERSATION_ID.equals(currentConversation)
                ? consoleView(messages).size()
                : messages.size();
    }

    private boolean consoleTabsVisible() {
        return COMMAND_CONVERSATION_ID.equals(currentConversation) && !tabs().isEmpty();
    }

    private int getVisibleMessageCount() {
        int avail = (height - TOOLBAR_HEIGHT - INPUT_STRIP_H - MESSAGE_BOTTOM_PAD - chatAreaTop()) / (font.lineHeight + 10);
        return Math.max(1, avail);
    }

    /** Height of one rendered message (no drawing), mirroring renderMessageRow/Bubble layout math. */
    private int measureRowHeight(ChatMessageData msg, ChatMessageData prev, int areaLeft, int areaRight, boolean stream) {
        Minecraft mc = Minecraft.getInstance();
        int lineH = mc.font.lineHeight + 1;
        boolean merge = prev != null
                && prev.senderUuid() != null && msg.senderUuid() != null
                && prev.senderUuid().equals(msg.senderUuid())
                && Math.abs(msg.timestamp() - prev.timestamp()) < 5L * 60L * 1000L;
        if (stream) {
            int dupW = msg.duplicateCount() > 1 ? mc.font.width("x" + msg.duplicateCount()) : 0;
            int textX = areaLeft + rowAvatarCol();
            int textAreaW = Math.max(120, areaRight - textX - 4 - (merge && dupW > 0 ? dupW + 6 : 0));
            Component contentText = displayText(msg);
            boolean isVoice = msg.content().getString().startsWith("VoiceMessage#")
                    && ModVoiceMessagesIntegration.isVoiceMessagesLoaded();
            List<Component> displayLines = getWrappedLines(mc, msg, contentText, false, textAreaW);
            int contentH = linesContentH(displayLines, lineH);
            if (msg.replyContent() != null) contentH += lineH;
            if (msg.itemNbt() != null && !msg.itemNbt().isEmpty()) contentH += 18;
            if (isVoice) contentH = Math.max(contentH, 20);
            contentH += linkCardHeight(msg) + imageBlockHeight(msg);
            boolean pureEmoji = displayLines.size() == 1
                    && !displayLines.get(0).getString().isEmpty()
                    && EmojiRegistry.isEmojiOnly(displayLines.get(0).getString())
                    && msg.replyContent() == null
                    && (msg.itemNbt() == null || msg.itemNbt().isEmpty())
                    && !isVoice;
            if (pureEmoji) contentH = 26;
            int headerH = merge ? 0 : lineH;
            int rowH = Math.max(headerH + contentH, (merge ? 0 : rowAvatarSize()) + 4);
            return rowH + 2;
        }
        boolean isCommand = msg.conversationType() == ChatMessageData.ConversationType.COMMAND;
        boolean showName = ModClientConfig.CONFIG.showSenderName.get();
        boolean showTime = ModClientConfig.CONFIG.showTimestamp.get();
        boolean showAvatar = ModClientConfig.CONFIG.showAvatar.get();
        Component contentText;
        MutableComponent infoLine = Component.literal("");
        if (isCommand) {
            contentText = msg.senderName().copy();
        } else {
            contentText = displayText(msg);
            if (showName) {
                infoLine.append(msg.senderName().copy().withStyle(ChatFormatting.AQUA));
            }
        }
        if (contentText.getString().startsWith("VoiceMessage#") && !ModVoiceMessagesIntegration.isVoiceMessagesLoaded()) {
            contentText = Component.translatable("chatsphere.voice.received").withStyle(ChatFormatting.LIGHT_PURPLE);
        }
        if (showTime && !isCommand) {
            String ts = ChatHistoryManager.formatTimestampSmart(msg.timestamp());
            if (showName) infoLine.append("  ");
            infoLine.append(Component.literal(ts).withStyle(ChatFormatting.GRAY));
        }
        int replyW = msg.replyContent() != null ? mc.font.width(" \u2191 " + msg.replySender()) : 0;
        int maxLineWidth = mc.font.width(infoLine);
        if (isCommand) {
            int prefixWidth = mc.font.width(msg.isInput() ? "> " : "\u2192 ");
            String raw = contentText.getString();
            if (raw.contains("\n")) {
                int maxW = 0;
                for (String l : raw.split("\n", -1))
                    maxW = Math.max(maxW, mc.font.width(l));
                maxLineWidth = Math.max(maxLineWidth, maxW + prefixWidth);
            } else {
                maxLineWidth = Math.max(maxLineWidth, mc.font.width(contentText) + prefixWidth);
            }
        } else {
            maxLineWidth = Math.max(maxLineWidth, mc.font.width(contentText));
        }
        int lineHb = mc.font.lineHeight + Theme.messageLineSpacing();
        int avReserve = (showAvatar && !isCommand) ? AVATAR_SIZE + 4 : 0;
        int bubbleW = Math.min(maxLineWidth + replyW + BUBBLE_HPAD * 2, areaRight - areaLeft - avReserve - 30);
        int textAreaW = Math.max(bubbleW - BUBBLE_HPAD * 2, 40);
        List<Component> displayLines = getWrappedLines(mc, msg, contentText, isCommand, textAreaW);
        int lines = displayLines.size() + (isCommand ? 0 : 1);
        if (msg.replyContent() != null) lines++;
        if (!isCommand && msg.content().getString().startsWith("VoiceMessage#") && ModVoiceMessagesIntegration.isVoiceMessagesLoaded()) lines += 2;
        boolean hasItem = msg.itemNbt() != null && !msg.itemNbt().isEmpty();
        int contentH = linesContentH(displayLines, lineHb) + (lines - displayLines.size()) * lineHb;
        if (hasItem) contentH += 18 - lineHb;
        contentH += linkCardHeight(msg) + imageBlockHeight(msg);
        int bubbleH = contentH + BUBBLE_VPAD * 2 + 1;
        return bubbleH + 2;
    }

    /** Scroll limit: how many rows back the oldest message sits, and the pixels left over there. */
    private record ScrollLimit(int rows, int overflow) {}

    /** Largest scroll offset that still fills the chat area with the oldest messages. */
    private int maxScrollOffset() {
        return scrollLimit().rows();
    }

    // Height of the row just past the current top, used to convert pixels into row steps.
    private int boundaryRowHeight() {
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        List<ChatMessageData> messages = history.getMessagesByConversation(currentConversation);
        List<Integer> view = COMMAND_CONVERSATION_ID.equals(currentConversation) ? consoleView(messages) : null;
        int total = view != null ? view.size() : messages.size();
        int row = total - 1 - scrollOffset;
        if (row < 0) return 1;
        int i = view != null ? view.get(row) : row;
        ChatMessageData msg = messages.get(i);
        ChatMessageData prev = row > 0 ? messages.get(view != null ? view.get(row - 1) : row - 1) : null;
        int areaLeft = chatLeft() + 4;
        int areaRight = width - 4;
        boolean stream = Theme.stream() || msg.conversationType() == ChatMessageData.ConversationType.COMMAND;
        Integer cached = frameRowHeights.get(i);
        int h = cached != null ? cached : measureRowHeight(msg, prev, areaLeft, areaRight, stream) + 2;
        return Math.max(1, h);
    }

    /** Leftover pixels above the viewport at the row limit; the content shifts down by this. */
    private ScrollLimit scrollLimit() {
        // Never below the server's history size: those rows are already in memory
        int limit = Math.max(ModClientConfig.CONFIG.scrollHistoryLimit.get(),
                ModServerConfig.CONFIG.maxChatHistory.get());
        ChatHistoryManager history = ChatHistoryManager.getInstance();
        List<ChatMessageData> messages = history.getMessagesByConversation(currentConversation);
        List<Integer> view = COMMAND_CONVERSATION_ID.equals(currentConversation) ? consoleView(messages) : null;
        int total = rowCount(messages);
        int capped = Math.min(total, limit);
        boolean stream = Theme.stream();
        int sepInterval = ModClientConfig.CONFIG.timeSeparatorMinutes.get();
        int unreadCount = stream ? history.getUnreadCount(currentConversation) : 0;
        int areaTop = chatAreaTop();
        int areaBottom = height - TOOLBAR_HEIGHT - INPUT_STRIP_H - MESSAGE_BOTTOM_PAD
                - (replyBar.targetIndex >= 0 ? ReplyBarWidget.BAR_HEIGHT + 2 : 0);
        int areaLeft = chatLeft() + 4;
        int areaRight = width - 4;
        int space = areaBottom - areaTop;
        if (space <= 0) return new ScrollLimit(0, 0);
        if (capped <= 1) {
            if (capped == 1) {
                int onlyIndex = view != null ? view.get(0) : 0;
                int onlyH = measureRowHeight(messages.get(onlyIndex), null, areaLeft, areaRight, stream);
                int overflow = Math.max(0, onlyH - space);
                if (overflow > 0) return new ScrollLimit(0, overflow);
            }
            return new ScrollLimit(0, 0);
        }
        int accumulated = 0;
        int idx = 0;
        while (idx < capped) {
            int i = view != null ? view.get(idx) : idx;
            ChatMessageData msg = messages.get(i);
            int nextI = view != null
                    ? (idx + 1 < total ? view.get(idx + 1) : -1)
                    : (idx + 1 < total ? idx + 1 : -1);
            if (stream && unreadCount > 0 && idx == total - unreadCount) {
                accumulated += 18;
                if (accumulated >= space) break;
            }
            if (sepInterval > 0 && !stream) {
                String key = ChatHistoryManager.timeSeparatorKey(msg.timestamp(), sepInterval);
                if (nextI >= 0) {
                    String nextKey = ChatHistoryManager.timeSeparatorKey(messages.get(nextI).timestamp(), sepInterval);
                    if (!key.equals(nextKey)) {
                        accumulated += 16;
                        if (accumulated >= space) break;
                    }
                }
            } else if (stream && nextI >= 0
                    && !ChatHistoryManager.isSameDay(messages.get(nextI).timestamp(), msg.timestamp())) {
                accumulated += 26;
                if (accumulated >= space) break;
            }
            int prevI = view != null
                    ? (idx > 0 ? view.get(idx - 1) : -1)
                    : (idx > 0 ? idx - 1 : -1);
            Integer rendered = frameRowHeights.get(i);
            int h = rendered != null ? rendered
                    : measureRowHeight(msg, prevI >= 0 ? messages.get(prevI) : null, areaLeft, areaRight, stream) + 2;
            accumulated += h;
            idx++;
            if (accumulated >= space) break;
        }
        return new ScrollLimit(Math.max(0, capped - idx), Math.max(0, accumulated - space));
    }

    private void sendChannelChatPacket(String channelId, String text, String replyContent, String replySender) {
        if (this.minecraft == null || this.minecraft.getConnection() == null) return;
        String itemNbt = pendingItemNbt;
        pendingItemNbt = null;
        sendChannelChatPacketStatic(channelId, text, replyContent, replySender, itemNbt);
    }

    /** The open conversation, exposed for the addon surface. */
    public String currentConversationId() {
        return currentConversation;
    }

    /** Switches the open chat to another conversation, for the addon surface. */
    public void switchToConversation(String conversationId) {
        if (conversationId == null || conversationId.isEmpty()) return;
        if (conversationId.equals(currentConversation)) return;
        currentConversation = conversationId;
        voicePlayerCache.clear();
        scrollOffset = 0;
        ChatHistoryManager.getInstance().markConversationRead(conversationId);
    }

    /**
     * Sends a channel message without needing an open screen. Used by the addon surface, which may
     * act while the chat is closed.
     */
    public static void sendChannelChatPacketStatic(String channelId, String text,
                                                   String replyContent, String replySender,
                                                   String itemNbt) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc == null || mc.getConnection() == null || mc.player == null) return;
        if (channelId == null || channelId.isEmpty() || text == null || text.isEmpty()) return;
        try {
            mc.getConnection().getConnection().send(
                    new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                            new ServerboundChannelActionPayload(
                                    ServerboundChannelActionPayload.Action.SEND_CHAT,
                                    channelId, mc.player.getUUID(),
                                    true, text, "", List.<String>of(), List.<String>of(), List.<String>of(), "", true,
                                    replyContent, replySender, itemNbt, false, "")));
        } catch (Exception e) {
            // A failed send must not break the caller, which may be an addon worker thread
        }
    }

    private void sendChannelPacket(ServerboundChannelActionPayload.Action action, String channelId, UUID ownerUuid) {
        sendChannelPacket(action, channelId, ownerUuid, "");
    }

    /** Overload for the admin actions that carry their value in the description slot. */
    private void sendChannelPacket(ServerboundChannelActionPayload.Action action, String channelId,
                                   UUID ownerUuid, String description) {
        if (this.minecraft == null || this.minecraft.getConnection() == null) return;
        var conn = this.minecraft.getConnection().getConnection();
        conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new ServerboundChannelActionPayload(action, channelId, ownerUuid,
                        true, description, "", List.<String>of(), List.<String>of(), List.<String>of(),
                        "", true, "", "", "", false, "")));
    }

    private static List<Component> splitCommandLines(Component component) {
        List<Component> lines = new ArrayList<>();
        MutableComponent[] cur = { Component.literal("") };
        component.visit((style, text) -> {
            int start = 0;
            while (true) {
                int idx = text.indexOf('\n', start);
                if (idx < 0) {
                    if (start < text.length())
                        cur[0] = cur[0].append(Component.literal(text.substring(start)).withStyle(style));
                    break;
                }
                if (start < idx)
                    cur[0] = cur[0].append(Component.literal(text.substring(start, idx)).withStyle(style));
                lines.add(cur[0]);
                cur[0] = Component.literal("");
                start = idx + 1;
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);
        if (!cur[0].getString().isEmpty())
            lines.add(cur[0]);
        return lines;
    }

    private List<Component> getWrappedLines(Minecraft mc, ChatMessageData msg, Component content,
                                            boolean isCommand, int width) {
        WrappedLines cached = wrappedLinesCache.get(msg);
        if (cached == null || cached.width != width || cached.command != isCommand) {
            cached = new WrappedLines(width, isCommand, computeWrappedLines(mc, msg, content, isCommand, width));
            wrappedLinesCache.put(msg, cached);
        }
        return cached.lines;
    }

    private List<Component> computeWrappedLines(Minecraft mc, ChatMessageData msg, Component content,
                                                boolean isCommand, int width) {
        String raw = content.getString();
        boolean multiLine = raw.contains("\n");
        if (!isCommand) {
            if (multiLine) return wrapMultiline(mc, content, width);
            if (mc.font.width(raw) <= width) return List.of(content);
            return toComponentList(mc.font.split(content, width));
        }
        Component prefix = msg.isInput()
                ? Component.literal("> ").withStyle(ChatFormatting.GREEN)
                : Component.literal("\u2192 ").withStyle(ChatFormatting.GRAY);
        if (multiLine) {
            List<Component> out = new ArrayList<>();
            for (Component line : splitCommandLines(content)) {
                Component withPrefix = prefix.copy().append(line);
                if (mc.font.width(withPrefix.getString()) <= width) {
                    out.add(withPrefix);
                } else {
                    out.addAll(toComponentList(mc.font.split(withPrefix, width)));
                }
            }
            if (out.isEmpty()) out.add(prefix.copy());
            return out;
        }
        if (mc.font.width(raw) + mc.font.width(prefix) <= width) {
            return List.of(prefix.copy().append(content));
        }
        return toComponentList(mc.font.split(prefix.copy().append(content), width));
    }

    // Splits on newlines first; Font.split only wraps a single line and gives blank rows otherwise.
    private static List<Component> wrapMultiline(Minecraft mc, Component content, int width) {
        List<Component> out = new ArrayList<>();
        for (Component line : splitCommandLines(content)) {
            if (mc.font.width(line.getString()) <= width) {
                out.add(line);
            } else {
                out.addAll(toComponentList(mc.font.split(line, width)));
            }
        }
        if (out.isEmpty()) out.add(Component.empty());
        return out;
    }

    private boolean allLinesFit(Minecraft mc, String raw, int width) {
        for (String line : raw.split("\n", -1)) {
            if (mc.font.width(line) > width) return false;
        }
        return true;
    }

    private static List<Component> toComponentList(List<FormattedCharSequence> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (FormattedCharSequence line : lines) out.add(toComponent(line));
        return out;
    }

    private static Component toComponent(FormattedCharSequence sequence) {
        MutableComponent comp = Component.literal("");
        sequence.accept((index, style, codePoint) -> {
            comp.append(Component.literal(new String(Character.toChars(codePoint))).withStyle(style));
            return true;
        });
        return comp;
    }

    private static class SidebarEntry {
        final String conversationId;
        final Component displayName;
        final ChatMessageData.ConversationType type;
        final boolean isHeader;
        final UUID targetUuid;
        final int indent;
        /** Channel caption inside the voice section; a caption, so it is not clickable. */
        final boolean voiceGroup;
        /** The local player is in this room, which the row shows as its active colour. */
        final boolean voiceJoined;
        /** Occupant row under a voice room; display only. */
        final boolean voiceMember;

        SidebarEntry(String conversationId, Component displayName,
                     ChatMessageData.ConversationType type, boolean isHeader, UUID targetUuid) {
            this(conversationId, displayName, type, isHeader, targetUuid, 0);
        }

        SidebarEntry(String conversationId, Component displayName,
                     ChatMessageData.ConversationType type, boolean isHeader, UUID targetUuid, int indent) {
            this(conversationId, displayName, type, isHeader, targetUuid, indent, false, false, false);
        }

        SidebarEntry(String conversationId, Component displayName,
                     ChatMessageData.ConversationType type, boolean isHeader, UUID targetUuid, int indent,
                     boolean voiceGroup, boolean voiceJoined, boolean voiceMember) {
            this.conversationId = conversationId;
            this.displayName = displayName;
            this.type = type;
            this.isHeader = isHeader;
            this.targetUuid = targetUuid;
            this.indent = indent;
            this.voiceGroup = voiceGroup;
            this.voiceJoined = voiceJoined;
            this.voiceMember = voiceMember;
        }

        /** Channel caption above a group of rooms. */
        static SidebarEntry voiceCaption(Component name) {
            return new SidebarEntry(null, name, null, false, null, 0, true, false, false);
        }

        /** A room row; clicking joins or leaves it. */
        static SidebarEntry voiceRoom(String conversationId, Component name, boolean joined) {
            return new SidebarEntry(conversationId, name, ChatMessageData.ConversationType.CHANNEL,
                    false, null, 1, false, joined, false);
        }

        /** One occupant under a room. */
        static SidebarEntry voiceMember(String uuid, Component name) {
            UUID id = null;
            try {
                id = UUID.fromString(uuid);
            } catch (IllegalArgumentException ignored) {
                // a malformed uuid just loses the face, the name still shows
            }
            return new SidebarEntry(null, name, null, false, id, 2, false, false, true);
        }
    }
}
