package cn.sarskin.ChatSphere.config;

import java.util.ArrayList;
import java.util.List;

public class ModClientConfig {
    public static final ModClientConfig CONFIG = new ModClientConfig();
    public static final ConfigStore CONFIG_SPEC = CONFIG.store;

    public final ConfigStore store;

    public final CfgValue.Bool showTimestamp;
    public final CfgValue.Bool showSenderName;
    public final CfgValue.Bool showAvatar;
    public final CfgValue.Bool notificationSound;
    public final CfgValue.Bool notificationFlash;
    public final CfgValue.Bool notificationPopup;
    public final CfgValue.Bool notificationBadge;
    public final CfgValue.Bool typingIndicator;
    /** Master switch for the HUD drawn outside the chat screen. */
    public final CfgValue.Bool hudEnabled;
    public final CfgValue.Int hudMaxChars;
    /** Default notification level for conversations without their own setting: 0 all, 1 mentions, 2 none. */
    public final CfgValue.Int defaultNotificationLevel;

    public final CfgValue.Bool preserveInput;
    public final CfgValue.Bool themeDark;
    public final CfgValue.Int uiCornerStyle;
    public final CfgValue.Bool backgroundBlur;
    public final CfgValue.Str bubbleColorOwn;
    public final CfgValue.Str bubbleColorOther;
    public final CfgValue.Int timeSeparatorMinutes;
    public final CfgValue.Bool soundMention;
    public final CfgValue.Bool soundWhisper;
    public final CfgValue.Bool soundSystem;
    public final CfgValue.Bool soundPublic;
    public final CfgValue.StrList quickPhrases;
    public final CfgValue.Int scrollHistoryLimit;
    // Wheel speed level, 1 (fine) to 5 (fast)
    public final CfgValue.Int scrollStep;
    public final CfgValue.Int commandHistoryLimit;
    public final CfgValue.Bool renderEmojiShortcodes;
    public final CfgValue.Bool renderRichText;
    public final CfgValue.Bool customEmojiEnabled;
    public final CfgValue.Int emojiLocalMaxTotal;
    public final CfgValue.Bool popupBorder;
    public final CfgValue.Bool ncrCompat;
    public final CfgValue.Str customSkinApiUrl;
    public final CfgValue.Bool avatarCacheEnabled;
    public final CfgValue.Bool allowVanillaConnection;
    public final CfgValue.Bool compatVanillaChat;
    public final CfgValue.Bool voiceCacheEnabled;
    public final CfgValue.Int voiceCacheMaxAgeHours;
    public final CfgValue.Int voiceCacheMaxMB;
    public final CfgValue.Bool customThemeActive;
    public final CfgValue.Str customThemeFile;
    public final CfgValue.StrList urlLinkFilter;
    /** Tabs shown above the console log; the tabs themselves live in {@link #consoleTabs}. */
    public final CfgValue.Bool consoleTabsEnabled;
    public final CfgValue.Str consoleTabs;
    /** Link cards: 0 off, 1 text plus card, 2 card only. */
    public final CfgValue.Int linkPreviewMode;
    /** Chat window size: 0 full screen, 1 half width side panel, 2 small floating window. */
    public final CfgValue.Int chatLayoutMode;
    /** Floating window position in thousandths of the window; ignored unless chatLayoutMode is 2. */
    public final CfgValue.Int chatFloatX;
    public final CfgValue.Int chatFloatY;
    /** Floating window size in GUI pixels, so enlarging the game window leaves the size alone. */
    public final CfgValue.Int chatFloatPxW;
    public final CfgValue.Int chatFloatPxH;
    /** Pre-pixel-era size, read once to convert the legacy key. */
    public final CfgValue.Int chatFloatWidth;
    public final CfgValue.Int chatFloatHeight;
    /** Keeps the floating window on screen while playing, so it never has to be reopened. */
    public final CfgValue.Bool chatFloatPinned;
    /** Opacity of the pinned preview backdrop, 0 clear to 100 solid. */
    public final CfgValue.Int chatFloatPinnedAlpha;
    /** Custom chat background picture: on/off, the file name, and how much the theme dims it. */
    public final CfgValue.Bool chatBackgroundEnabled;
    public final CfgValue.Str chatBackgroundPath;
    public final CfgValue.Int chatBackgroundDim;
    /** Shows the addon centre button in the rail; the addons themselves work either way. */
    public final CfgValue.Bool showAddonRailButton;
    public final CfgValue.Int linkPreviewCacheMb;
    public final CfgValue.Int linkPreviewTtlHours;
    public final CfgValue.Int linkPreviewMaxPerMessage;
    /** Chat images: dropped files or a pasted image URL. */
    public final CfgValue.Bool chatImagesEnabled;
    public final CfgValue.Int chatImageCacheMb;

    private ModClientConfig() {
        this.store = new ConfigStore("chatsphere-client.json");

        showTimestamp = new CfgValue.Bool(store, "showTimestamp", true);
        showSenderName = new CfgValue.Bool(store, "showSenderName", true);
        showAvatar = new CfgValue.Bool(store, "showAvatar", true);
        themeDark = new CfgValue.Bool(store, "themeDark", true);
        uiCornerStyle = new CfgValue.Int(store, "uiCornerStyle", 3);
        popupBorder = new CfgValue.Bool(store, "popupBorder", true);
        backgroundBlur = new CfgValue.Bool(store, "backgroundBlur", true);
        bubbleColorOwn = new CfgValue.Str(store, "bubbleColorOwn", "#222222");
        bubbleColorOther = new CfgValue.Str(store, "bubbleColorOther", "#FFFFFF");

        preserveInput = new CfgValue.Bool(store, "preserveInput", true);
        timeSeparatorMinutes = new CfgValue.Int(store, "timeSeparatorMinutes", 5);
        quickPhrases = new CfgValue.StrList(store, "quickPhrases", new ArrayList<>());
        scrollHistoryLimit = new CfgValue.Int(store, "scrollHistoryLimit", 200);
        scrollStep = new CfgValue.Int(store, "scrollStep", 3);
        renderEmojiShortcodes = new CfgValue.Bool(store, "renderEmojiShortcodes", true);
        renderRichText = new CfgValue.Bool(store, "renderRichText", true);
        customEmojiEnabled = new CfgValue.Bool(store, "customEmojiEnabled", true);
        emojiLocalMaxTotal = new CfgValue.Int(store, "emojiLocalMaxTotal", 100);
        commandHistoryLimit = new CfgValue.Int(store, "commandHistoryLimit", 50);

        notificationSound = new CfgValue.Bool(store, "notificationSound", true);
        notificationFlash = new CfgValue.Bool(store, "notificationFlash", true);
        notificationPopup = new CfgValue.Bool(store, "notificationPopup", true);
        notificationBadge = new CfgValue.Bool(store, "notificationBadge", true);
        typingIndicator = new CfgValue.Bool(store, "typingIndicator", true);
        hudEnabled = new CfgValue.Bool(store, "hudEnabled", true);
        hudMaxChars = new CfgValue.Int(store, "hudMaxChars", 40);
        defaultNotificationLevel = new CfgValue.Int(store, "defaultNotificationLevel", 0);
        soundMention = new CfgValue.Bool(store, "soundMention", true);
        soundWhisper = new CfgValue.Bool(store, "soundWhisper", true);
        soundSystem = new CfgValue.Bool(store, "soundSystem", false);
        soundPublic = new CfgValue.Bool(store, "soundPublic", false);

        ncrCompat = new CfgValue.Bool(store, "ncrCompat", true);

        customSkinApiUrl = new CfgValue.Str(store, "customSkinApiUrl", "");
        avatarCacheEnabled = new CfgValue.Bool(store, "avatarCacheEnabled", true);

        allowVanillaConnection = new CfgValue.Bool(store, "allowVanillaConnection", false);

        compatVanillaChat = new CfgValue.Bool(store, "compatVanillaChat", false);

        voiceCacheEnabled = new CfgValue.Bool(store, "voiceCacheEnabled", true);
        voiceCacheMaxAgeHours = new CfgValue.Int(store, "voiceCacheMaxAgeHours", 24);
        voiceCacheMaxMB = new CfgValue.Int(store, "voiceCacheMaxMB", 512);

        customThemeActive = new CfgValue.Bool(store, "customThemeActive", false);
        customThemeFile = new CfgValue.Str(store, "customThemeFile", "");
        urlLinkFilter = new CfgValue.StrList(store, "urlLinkFilter", new ArrayList<>());

        consoleTabsEnabled = new CfgValue.Bool(store, "consoleTabsEnabled", false);
        consoleTabs = new CfgValue.Str(store, "consoleTabs", "[]");

        linkPreviewMode = new CfgValue.Int(store, "linkPreviewMode", 1);
        chatLayoutMode = new CfgValue.Int(store, "chatLayoutMode", 0);
        chatFloatX = new CfgValue.Int(store, "chatFloatX", 550);
        chatFloatY = new CfgValue.Int(store, "chatFloatY", 150);
        chatFloatPxW = new CfgValue.Int(store, "chatFloatPxW", 420);
        chatFloatPxH = new CfgValue.Int(store, "chatFloatPxH", 380);
        chatFloatWidth = new CfgValue.Int(store, "chatFloatWidth", 0);
        chatFloatHeight = new CfgValue.Int(store, "chatFloatHeight", 0);
        chatFloatPinned = new CfgValue.Bool(store, "chatFloatPinned", false);
        chatFloatPinnedAlpha = new CfgValue.Int(store, "chatFloatPinnedAlpha", 30);
        chatBackgroundEnabled = new CfgValue.Bool(store, "chatBackgroundEnabled", false);
        chatBackgroundPath = new CfgValue.Str(store, "chatBackgroundPath", "");
        chatBackgroundDim = new CfgValue.Int(store, "chatBackgroundDim", 45);
        showAddonRailButton = new CfgValue.Bool(store, "showAddonRailButton", false);
        migrateFloatGeometryUnits();
        linkPreviewCacheMb = new CfgValue.Int(store, "linkPreviewCacheMb", 32);
        linkPreviewTtlHours = new CfgValue.Int(store, "linkPreviewTtlHours", 168);
        linkPreviewMaxPerMessage = new CfgValue.Int(store, "linkPreviewMaxPerMessage", 2);

        chatImagesEnabled = new CfgValue.Bool(store, "chatImagesEnabled", true);
        chatImageCacheMb = new CfgValue.Int(store, "chatImageCacheMb", 64);

        store.save();
    }

    /** Copies the legacy thousandths size into the pixel keys, once per install. */
    private void migrateFloatGeometryUnits() {
        if (store.hasStoredKey("chatFloatPxSizeMigrated")) return;
        if (!store.hasStoredKey("chatFloatWidth")) {
            store.set("chatFloatPxSizeMigrated", true);
            store.save();
            return;
        }
        // Straight copy: scaling by the window would read a 420px size as 42 percent.
        int w = chatFloatWidth.get();
        int h = chatFloatHeight.get();
        if (w > 0) chatFloatPxW.set(Math.max(200, w));
        if (h > 0) chatFloatPxH.set(Math.max(160, h));
        store.set("chatFloatPxSizeMigrated", true);
        store.save();
    }

    public static int parseHexColor(String hex, int defaultColor) {
        try {
            String h = hex.replace("#", "").trim();
            if (h.length() != 6) return defaultColor;
            return 0xFF000000 | Integer.parseInt(h, 16);
        } catch (NumberFormatException e) {
            return defaultColor;
        }
    }
}