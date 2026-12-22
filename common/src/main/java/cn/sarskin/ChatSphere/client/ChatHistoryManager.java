package cn.sarskin.ChatSphere.client;

import cn.sarskin.ChatSphere.ModInfo;
import cn.sarskin.ChatSphere.client.PlayerSkinCache;
import cn.sarskin.ChatSphere.config.ModClientConfig;
import cn.sarskin.ChatSphere.config.ModServerConfig;
import cn.sarskin.ChatSphere.network.ClientboundBridgeInfoPayload;
import cn.sarskin.ChatSphere.network.ClientboundMessageSyncPayload;
import cn.sarskin.ChatSphere.network.ClientboundPublicChannelListPayload;
import cn.sarskin.ChatSphere.network.ServerboundChannelActionPayload;
import cn.sarskin.ChatSphere.server.ModServerChannels;
import cn.sarskin.ChatSphere.storage.ModStoragePaths;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class ChatHistoryManager {
    public static final String COMMAND_CONVERSATION_ID = "__commands__";
    public static final String ROOT_PARENT = ServerboundChannelActionPayload.ROOT_PARENT;
    public static final String DEFAULT_CHANNEL_ID = cn.sarskin.ChatSphere.ModInfo.DEFAULT_CHANNEL_ID;
    public static final int BRIDGE_PROTOCOL_VERSION = 2;
    /** Notification levels: everything, mentions only, or silent. */
    public static final int NOTIFY_ALL = 0;
    public static final int NOTIFY_MENTIONS = 1;
    public static final int NOTIFY_NONE = 2;
    private static final long TYPING_TTL_MS = 4000L;
    private static final ChatHistoryManager INSTANCE = new ChatHistoryManager();
    private static final int MAX_COMMAND_HISTORY = 50;

    private final List<ChatMessageData> messages = new ArrayList<>();
    private final List<ChatMessageData> commandMessages = new ArrayList<>();
    private final Map<String, Component> conversationDisplayNames = new LinkedHashMap<>();
    private final Set<String> knownPrivateConversations = new LinkedHashSet<>();
    private final Set<String> knownChannels = new LinkedHashSet<>();
    private final Map<String, ChatDataStore.ChannelConfig> channelConfigs = new LinkedHashMap<>();
    private final Map<String, List<String>> commandHistory = new LinkedHashMap<>();
    private final Map<String, String> knownPlayers = new HashMap<>();
    private final Map<String, Integer> unreadCounts = new HashMap<>();
    /** Per-conversation notification level; see NOTIFY_*. */
    private final Map<String, Integer> notificationLevels = new HashMap<>();
    private final Map<String, Map<UUID, TypingEntry>> typingByConversation = new HashMap<>();
    /** Cached online player uuids (event-driven; version bumps only on real changes). */
    private final Set<String> onlineUuids = new HashSet<>();
    private long onlineVersion;
    private List<ClientboundPublicChannelListPayload.PublicChannelEntry> publicChannels;
    /** Icons of listed public channels, so the explorer can draw them before the player joins. */
    private final Map<String, String> publicChannelIcons = new HashMap<>();
    private boolean publicChannelsDirty;
    private long publicChannelsVersion;
    private long subChannelsVersion;
    private boolean loaded;
    /** Serialises the whole server-history merge; a fast reconnect used to interleave two of them. */
    private final Object syncApplyLock = new Object();
    private String activeDataDirKey = "";
    private boolean newMessageSinceLastCheck;
    private boolean serverConnected;
    private volatile boolean saveDirty;
    private ScheduledFuture<?> pendingSave;
    private int bridgeProtocolVersion;
    private String bridgeVersion;
    private int bridgeCapabilities;
    private Set<String> bridgeOnlinePlayers = Set.of();
    private boolean bridgeProtocolMismatch;
    private boolean bridgeMismatchNotified;
    private static final ScheduledExecutorService SAVE_TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ChatSphere-SaveTimer");
        t.setDaemon(true);
        return t;
    });
    private String savedInput;
    // Last command typed here, so the server's echo of it is not stored as a second row.
    private String lastInputCommand;
    private long lastInputAt;
    private String lastConversation;
    private final Set<String> blockedPlayers = new LinkedHashSet<>();
    private final List<Runnable> channelConfigChangeListeners = new ArrayList<>();
    private List<String> conversationIdsCache;
    private int conversationIdsCacheVersion = -1;
    private int conversationIdsVersion;
    private int cachedUnreadTotal = -1;
    private int messagesVersion;
    // Bumped whenever the console list changes, so cached tab views cannot go stale.
    private long commandMessagesVersion;
    private Map<String, List<ChatMessageData>> messagesByConvCache;
    private int messagesByConvCacheVersion = -1;

    public void addChannelConfigChangeListener(Runnable listener) {
        synchronized (channelConfigChangeListeners) {
            channelConfigChangeListeners.add(listener);
        }
    }

    public void removeChannelConfigChangeListener(Runnable listener) {
        synchronized (channelConfigChangeListeners) {
            channelConfigChangeListeners.remove(listener);
        }
    }
    private String pendingReplyContent;
    private String pendingReplySender;

    public static ChatHistoryManager getInstance() {
        return INSTANCE;
    }

    public void addMessage(Component senderName, UUID senderUuid, Component content,
                           String conversationId, ChatMessageData.ConversationType type, boolean isOwn) {
        addMessage(senderName, senderUuid, content, conversationId, type, isOwn, null, null, null);
    }

    public void addMessage(Component senderName, UUID senderUuid, Component content,
                           String conversationId, ChatMessageData.ConversationType type, boolean isOwn,
                           String replyContent, String replySender) {
        addMessage(senderName, senderUuid, content, conversationId, type, isOwn, replyContent, replySender, null);
    }

    public void addMessage(Component senderName, UUID senderUuid, Component content,
                           String conversationId, ChatMessageData.ConversationType type, boolean isOwn,
                           String replyContent, String replySender,
                           String itemNbt) {
        addMessage(senderName, senderUuid, content, conversationId, type, isOwn, replyContent, replySender, itemNbt, null);
    }

    public void addMessage(Component senderName, UUID senderUuid, Component content,
                           String conversationId, ChatMessageData.ConversationType type, boolean isOwn,
                           String replyContent, String replySender,
                           String itemNbt, UUID messageId) {
        String contentStr = content.getString();
        synchronized (messages) {
            // One row per voice id regardless of delivery path
            if (contentStr.startsWith("VoiceMessage#")) {
                for (ChatMessageData m : messages) {
                    if (contentStr.equals(m.content().getString())) return;
                }
            }
            if (ModServerConfig.CONFIG.antiSpam.get() && !messages.isEmpty()) {
                // Only the latest non-command row may absorb a repeat
                ChatMessageData last = null;
                for (int i = messages.size() - 1; i >= 0; i--) {
                    ChatMessageData m = messages.get(i);
                    if (!m.conversationId().equals(conversationId)) continue;
                    if (m.conversationType() == ChatMessageData.ConversationType.COMMAND) continue;
                    last = m;
                    break;
                }
                if (last != null
                        && last.senderName().getString().equals(senderName.getString())
                        && last.content().getString().equals(contentStr)
                        && Objects.equals(last.replyContent(), replyContent)
                        && Objects.equals(last.replySender(), replySender)
                        && Objects.equals(last.itemNbt(), itemNbt)) {
                    last.setDuplicateCount(last.duplicateCount() + 1);
                    // Keep the merged row where it is, so the counter stays put instead of jumping
                    newMessageSinceLastCheck = true;
                    if (!isOwn) notifySoundForMessage(content, type, conversationId);
                    return;
                }
            }
            if (messages.size() >= ModServerConfig.CONFIG.maxChatHistory.get()) {
                messages.remove(0);
            }
            ChatMessageData msg = new ChatMessageData(senderName, senderUuid, content,
                    System.currentTimeMillis(), conversationId, type, isOwn, messageId);
            if (replyContent != null && !replyContent.isEmpty() && replySender != null && !replySender.isEmpty()) {
                msg = msg.withReply(replyContent, replySender);
            } else if (isOwn && pendingReplyContent != null) {
                msg = msg.withReply(pendingReplyContent, pendingReplySender);
                pendingReplyContent = null;
                pendingReplySender = null;
            }
            if (itemNbt != null && !itemNbt.isEmpty()) {
                msg.setItemNbt(itemNbt);
            }
            messages.add(msg);
            messagesVersion++;
            // Notify addons outside the synchronized block would be ideal, but the message must be
            // in history first; listeners are required to return quickly for this reason.
            cn.sarskin.ChatSphere.client.addon.AddonRegistry.fireMessage(msg);
        }
        if (senderUuid != null && type == ChatMessageData.ConversationType.CHANNEL) {
            synchronized (channelConfigs) {
                ChatDataStore.ChannelConfig cfg = channelConfigs.get(conversationId);
                if (cfg != null) {
                    cfg.playerNames.put(senderUuid.toString(), senderName.getString());
                }
            }
        }
        if (type == ChatMessageData.ConversationType.CHANNEL) {
            synchronized (knownChannels) {
                knownChannels.add(conversationId);
            }
            bumpSubChannels();
        } else {
            synchronized (conversationDisplayNames) {
                if (!conversationDisplayNames.containsKey(conversationId)) {
                    Component displayName;
                    if (isOwn && type == ChatMessageData.ConversationType.PRIVATE) {
                        displayName = resolveOtherPartyName(conversationId, senderName);
                    } else {
                        displayName = senderName;
                    }
                    conversationDisplayNames.put(conversationId, displayName);
                    knownPrivateConversations.add(conversationId);
                }
            }
        }
        if (!isOwn) {
            newMessageSinceLastCheck = true;
            unreadCounts.merge(conversationId, 1, Integer::sum);
            cachedUnreadTotal = -1;
            notifySoundForMessage(content, type, conversationId);
            checkMentionAndHint(contentStr, senderName);
        }
        markDirty();
    }

    // Rebuilds the underlined OPEN_FILE link for screenshot feedback.
    private static final Pattern SCREENSHOT_LINE = Pattern.compile(
            "(?:已将截图保存为|Saved screenshot as)\\s*([^\\s]+\\.(?:png|jpg|jpeg))",
            Pattern.CASE_INSENSITIVE);

    private static Component decorateScreenshot(Component component) {
        if (component == null) return null;
        String text = component.getString();
        Matcher m = SCREENSHOT_LINE.matcher(text);
        if (!m.find()) return component;
        String file = m.group(1);
        String path = new java.io.File(Minecraft.getInstance().gameDirectory,
                "screenshots/" + file).getAbsolutePath();
        MutableComponent out = Component.literal(text.substring(0, m.start(1)));
        out.append(Component.literal(file).withStyle(style -> style
                .withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                        net.minecraft.network.chat.ClickEvent.Action.OPEN_FILE, path))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                        net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                        Component.translatable("chatsphere.screenshot.open")))));
        out.append(Component.literal(text.substring(m.end(1))));
        return out;
    }

    /** Component as JSON so styles and hover survive a save; empty when unstyled. */
    private static String componentJson(Component component) {
        if (component == null) return "";
        String text = component.getString();
        Matcher shot = SCREENSHOT_LINE.matcher(text);
        if (shot.find()) {
            String file = shot.group(1);
            String path = new java.io.File(Minecraft.getInstance().gameDirectory,
                    "screenshots/" + file).getAbsolutePath();
            com.google.gson.JsonObject root = new com.google.gson.JsonObject();
            root.addProperty("text", text.substring(0, shot.start(1)));
            com.google.gson.JsonArray extra = new com.google.gson.JsonArray();
            com.google.gson.JsonObject link = new com.google.gson.JsonObject();
            link.addProperty("text", file);
            link.addProperty("underlined", true);
            com.google.gson.JsonObject click = new com.google.gson.JsonObject();
            click.addProperty("action", "open_file");
            click.addProperty("value", path);
            link.add("clickEvent", click);
            extra.add(link);
            root.add("extra", extra);
            return new com.google.gson.Gson().toJson(root);
        }
        try {
            RegistryAccess access = Minecraft.getInstance().level != null
                    ? Minecraft.getInstance().level.registryAccess()
                    : RegistryAccess.EMPTY;
            return Component.Serializer.toJson(component, access);
        } catch (Exception e) {
            return "";
        }
    }

    /** Reads the stored JSON back, falling back to plain text for entries saved before it existed. */
    private static Component componentOf(String json, String plain) {
        if (json != null && !json.isEmpty()) {
            try {
                RegistryAccess access = Minecraft.getInstance().level != null
                        ? Minecraft.getInstance().level.registryAccess()
                        : RegistryAccess.EMPTY;
                Component parsed = Component.Serializer.fromJson(json, access);
                if (parsed != null) return parsed;
            } catch (Exception e) {
                // fall through to the plain text the old format stored
            }
        }
        return Component.literal(plain != null ? plain : "");
    }

    /** Points the local echo at the server id, otherwise the next sync duplicates the row. */
    public void adoptServerMessageId(String conversationId, UUID senderUuid, String content, UUID serverId) {
        if (serverId == null || content == null) return;
        synchronized (messages) {
            for (int i = messages.size() - 1; i >= 0; i--) {
                ChatMessageData m = messages.get(i);
                if (!m.conversationId().equals(conversationId)) continue;
                if (!m.content().getString().equals(content)) continue;
                if (senderUuid != null && !senderUuid.equals(m.senderUuid())) continue;
                if (m.messageId().equals(serverId)) return;
                messages.set(i, m.withMessageId(serverId));
                messagesVersion++;
                markDirty();
                return;
            }
        }
    }

    private void markDirty() {
        saveDirty = true;
        invalidateConversationIds();
        synchronized (this) {
            if (pendingSave == null || pendingSave.isDone()) {
                pendingSave = SAVE_TIMER.schedule(() -> {
                    if (saveDirty) {
                        saveDirty = false;
                        net.minecraft.client.Minecraft.getInstance().execute(ChatHistoryManager.this::save);
                    }
                }, 2, TimeUnit.SECONDS);
            }
        }
    }

    public void saveNow() {
        synchronized (this) {
            if (pendingSave != null) {
                pendingSave.cancel(false);
                pendingSave = null;
            }
        }
        saveDirty = false;
        save();
    }

    private void notifySoundForMessage(Component content, ChatMessageData.ConversationType type, String conversationId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !ModClientConfig.CONFIG.notificationSound.get()) return;
        int level = getNotificationLevel(conversationId);
        if (level == NOTIFY_NONE) return;
        String text = content.getString();
        String playerName = mc.player.getName().getString();
        // Command selectors (@a/@e/@p) are not mentions
        if (type != ChatMessageData.ConversationType.COMMAND
                && text.contains("@" + playerName) && ModClientConfig.CONFIG.soundMention.get()) {
            mc.player.playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.6F, 1.0F);
            return;
        }
        if (level == NOTIFY_MENTIONS) return;
        if (type == ChatMessageData.ConversationType.PRIVATE && ModClientConfig.CONFIG.soundWhisper.get()) {
            mc.player.playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.4F, 1.5F);
            return;
        }
        if (type == ChatMessageData.ConversationType.COMMAND && ModClientConfig.CONFIG.soundSystem.get()) {
            mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.2F, 0.8F);
            return;
        }
        if (type == ChatMessageData.ConversationType.CHANNEL && ModClientConfig.CONFIG.soundPublic.get()) {
            mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.3F, 1.0F);
        }
    }

    public List<Integer> searchMessages(String conversationId, String query) {
        if (query == null || query.isEmpty()) return List.of();
        String lower = query.toLowerCase();
        if (COMMAND_CONVERSATION_ID.equals(conversationId)) {
            synchronized (commandMessages) {
                List<Integer> results = new ArrayList<>();
                for (int i = 0; i < commandMessages.size(); i++) {
                    if (searchText(commandMessages.get(i)).contains(lower)) results.add(i);
                }
                return results;
            }
        }
        synchronized (messages) {
            List<Integer> results = new ArrayList<>();
            for (int i = 0; i < messages.size(); i++) {
                ChatMessageData msg = messages.get(i);
                if (msg.conversationId().equals(conversationId)
                        && searchText(msg).contains(lower)) {
                    results.add(i);
                }
            }
            return results;
        }
    }

    /** Search reads image tokens as their label, the same text the HUD shows. */
    private static String searchText(ChatMessageData msg) {
        String plain = msg.plainText();
        if (cn.sarskin.ChatSphere.client.image.ChatImage.hasToken(plain)) {
            plain = cn.sarskin.ChatSphere.client.image.ChatImage.mapTokens(plain,
                    Component.translatable("chatsphere.image.label").getString());
        }
        return plain.toLowerCase();
    }

    public ChatMessageData getMessageByIndex(int index) {
        synchronized (messages) {
            if (index < 0 || index >= messages.size()) return null;
            return messages.get(index);
        }
    }

    /** The message carrying this id, or null; used to resolve a channel's pinned message. */
    public ChatMessageData messageById(String messageId) {
        if (messageId == null || messageId.isEmpty()) return null;
        synchronized (messages) {
            for (ChatMessageData m : messages) {
                if (m.messageId() != null && m.messageId().toString().equals(messageId)) return m;
            }
        }
        return null;
    }

    public int getMessageIndex(ChatMessageData target) {
        synchronized (messages) {
            for (int i = 0; i < messages.size(); i++) {
                if (messages.get(i) == target) return i;
            }
        }
        synchronized (commandMessages) {
            for (int i = 0; i < commandMessages.size(); i++) {
                if (commandMessages.get(i) == target) return i;
            }
        }
        return -1;
    }

    /** Snapshot of every loaded message (channels + command history). */
    public List<ChatMessageData> snapshotAllMessages() {
        synchronized (messages) {
            List<ChatMessageData> out = new ArrayList<>(messages);
            synchronized (commandMessages) {
                out.addAll(commandMessages);
            }
            return out;
        }
    }

    /** True if the voice message is already in history (dedupe redelivery). */
    public boolean hasVoiceMessage(UUID voiceMessageId) {
        String needle = "VoiceMessage#" + voiceMessageId;
        synchronized (messages) {
            for (ChatMessageData m : messages) {
                if (needle.equals(m.content().getString())) return true;
            }
        }
        synchronized (commandMessages) {
            for (ChatMessageData m : commandMessages) {
                if (needle.equals(m.content().getString())) return true;
            }
        }
        return false;
    }

    public void setPendingReply(String content, String sender) {
        this.pendingReplyContent = content;
        this.pendingReplySender = sender;
    }

    public String getPendingReplyContent() { return pendingReplyContent; }
    public String getPendingReplySender() { return pendingReplySender; }

    public void setSavedInput(String input) { this.savedInput = input; }
    public String getSavedInput() { return savedInput; }

    public void setLastConversation(String conversationId) { this.lastConversation = conversationId; }
    public String getLastConversation() { return lastConversation; }

    private void checkMentionAndHint(String text, Component senderName) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String playerName = mc.player.getName().getString();
        if (text.contains("@" + playerName)) {
            cn.sarskin.ChatSphere.client.ChatHintsManager.getInstance().addHint(
                    Component.translatable("hint.chatsphere.mentioned", senderName.getString()), true);
        }
    }

    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    // Precompiled per-locale date formatters (dateLabel runs per message per frame)
    private static final DateTimeFormatter DATE_ZH = DateTimeFormatter.ofPattern("M月d日");
    private static final DateTimeFormatter DATE_EN = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter DATE_ZH_YEAR = DateTimeFormatter.ofPattern("yyyy年M月d日");
    private static final DateTimeFormatter DATE_EN_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

    public static String timeSeparatorKey(long millis, int intervalMinutes) {
        if (intervalMinutes <= 0) return "";
        LocalDateTime dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
        int totalMin = dt.getHour() * 60 + dt.getMinute();
        int bucket = totalMin / intervalMinutes;
        int h = (bucket * intervalMinutes) / 60;
        int m = (bucket * intervalMinutes) % 60;
        return (h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m;
    }

    public static String formatTimestamp(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
                .format(TIMESTAMP_FORMATTER);
    }

    /** Same day: HH:mm; this year: month-day HH:mm; earlier years: with yyyy. */
    public static String formatTimestampSmart(long millis) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone);
        LocalDateTime now = LocalDateTime.now(zone);
        String date = dateLabel(dt, now, true);
        return date + " " + dt.format(TIMESTAMP_FORMATTER);
    }

    /** Group header label: Today / Yesterday / month-day / year-month-day (no time). */
    public static String formatDateHeader(long millis) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone);
        LocalDateTime now = LocalDateTime.now(zone);
        return dateLabel(dt, now, false);
    }

    private static String dateLabel(LocalDateTime dt, LocalDateTime now, boolean withYear) {
        if (dt.toLocalDate().equals(now.toLocalDate())) {
            return net.minecraft.client.resources.language.I18n.get("screen.chatsphere.today");
        }
        if (dt.toLocalDate().equals(now.toLocalDate().minusDays(1))) {
            return net.minecraft.client.resources.language.I18n.get("screen.chatsphere.yesterday");
        }
        boolean zh = Locale.getDefault().getLanguage().startsWith("zh");
        if (dt.getYear() == now.getYear()) {
            return zh ? dt.format(DATE_ZH) : dt.format(DATE_EN);
        }
        if (withYear) {
            return zh ? dt.format(DATE_ZH_YEAR) : dt.format(DATE_EN_YEAR);
        }
        return zh ? dt.format(DATE_ZH_YEAR) : dt.format(DATE_EN_YEAR);
    }

    public static boolean isSameDay(long a, long b) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate da = LocalDate.ofInstant(Instant.ofEpochMilli(a), zone);
        LocalDate db = LocalDate.ofInstant(Instant.ofEpochMilli(b), zone);
        return da.equals(db);
    }

    public boolean consumeNewMessageFlag() {
        boolean flag = newMessageSinceLastCheck;
        newMessageSinceLastCheck = false;
        return flag;
    }

    public int getUnreadCount(String conversationId) {
        return unreadCounts.getOrDefault(conversationId, 0);
    }

    /** Names typing in a conversation; entries expire on their own. */
    public List<String> typingNames(String conversationId) {
        if (conversationId == null) return List.of();
        synchronized (typingByConversation) {
            Map<UUID, TypingEntry> entries = typingByConversation.get(conversationId);
            if (entries == null) return List.of();
            long now = System.currentTimeMillis();
            entries.entrySet().removeIf(e -> e.getValue().expiresAt() < now);
            if (entries.isEmpty()) {
                typingByConversation.remove(conversationId);
                return List.of();
            }
            List<String> names = new ArrayList<>(entries.size());
            for (TypingEntry entry : entries.values()) names.add(entry.name());
            return names;
        }
    }

    public void noteTyping(String conversationId, UUID playerUuid, String playerName) {
        if (conversationId == null || playerUuid == null) return;
        synchronized (typingByConversation) {
            typingByConversation.computeIfAbsent(conversationId, k -> new LinkedHashMap<>())
                    .put(playerUuid, new TypingEntry(playerName == null ? "" : playerName,
                            System.currentTimeMillis() + TYPING_TTL_MS));
        }
    }

    public int getNotificationLevel(String conversationId) {
        if (conversationId == null) return NOTIFY_ALL;
        synchronized (notificationLevels) {
            Integer override = notificationLevels.get(conversationId);
            if (override != null) return override;
        }
        return ModClientConfig.CONFIG.defaultNotificationLevel.get();
    }

    /** Cycles all -> mentions -> none and persists the choice. */
    public int cycleNotificationLevel(String conversationId) {
        if (conversationId == null) return NOTIFY_ALL;
        int next;
        synchronized (notificationLevels) {
            next = (getNotificationLevel(conversationId) + 1) % 3;
            notificationLevels.put(conversationId, next);
        }
        markDirty();
        return next;
    }

    /** Label for the current level, e.g. "Notify: All". */
    public static Component notificationLevelLabel(int level) {
        String key = switch (level) {
            case NOTIFY_MENTIONS -> "chatsphere.notify.mentions";
            case NOTIFY_NONE -> "chatsphere.notify.none";
            default -> "chatsphere.notify.all";
        };
        return Component.translatable("chatsphere.notify.chip", Component.translatable(key));
    }

    private record TypingEntry(String name, long expiresAt) {}

    private static String levelName(int level) {
        return switch (level) {
            case NOTIFY_MENTIONS -> "mentions";
            case NOTIFY_NONE -> "none";
            default -> "all";
        };
    }

    private static int levelValue(String name) {
        if (name == null) return NOTIFY_ALL;
        return switch (name) {
            case "mentions" -> NOTIFY_MENTIONS;
            case "none" -> NOTIFY_NONE;
            default -> NOTIFY_ALL;
        };
    }

    public void markConversationRead(String conversationId) {
        unreadCounts.remove(conversationId);
        cachedUnreadTotal = -1;
        markDirty();
    }

    public int getTotalUnreadCount() {
        if (cachedUnreadTotal < 0) {
            cachedUnreadTotal = unreadCounts.values().stream().mapToInt(Integer::intValue).sum();
        }
        return cachedUnreadTotal;
    }

    public List<ChatMessageData> getMessages() {
        synchronized (messages) {
            return Collections.unmodifiableList(new ArrayList<>(messages));
        }
    }

    public List<ChatMessageData> getMessagesByConversation(String conversationId) {
        if (COMMAND_CONVERSATION_ID.equals(conversationId)) {
            synchronized (commandMessages) {
                return Collections.unmodifiableList(new ArrayList<>(commandMessages));
            }
        }
        synchronized (messages) {
            if (messagesByConvCache == null || messagesByConvCacheVersion != messagesVersion) {
                Map<String, List<ChatMessageData>> fresh = new HashMap<>();
                for (ChatMessageData m : messages) {
                    fresh.computeIfAbsent(m.conversationId(), k -> new ArrayList<>()).add(m);
                }
                messagesByConvCache = fresh;
                messagesByConvCacheVersion = messagesVersion;
            }
            List<ChatMessageData> list = messagesByConvCache.get(conversationId);
            return list != null ? list : List.of();
        }
    }

    public List<ChatMessageData> getRecentMessages(int count) {
        synchronized (messages) {
            int size = messages.size();
            if (size == 0) return List.of();
            int from = Math.max(0, size - count);
            return List.copyOf(messages.subList(from, size));
        }
    }

    public List<ChatMessageData> getRecentMessagesByConversation(String conversationId, int count) {
        if (COMMAND_CONVERSATION_ID.equals(conversationId)) {
            synchronized (commandMessages) {
                int size = commandMessages.size();
                if (size == 0) return List.of();
                int from = Math.max(0, size - count);
                return List.copyOf(commandMessages.subList(from, size));
            }
        }
        synchronized (messages) {
            return messages.stream()
                    .filter(m -> m.conversationId().equals(conversationId))
                    .skip(Math.max(0, messages.size() - count))
                    .collect(Collectors.toList());
        }
    }

    public void addChannel(String channelName, UUID ownerUuid) {
        String id = channelName.startsWith("#") ? channelName : "#" + channelName;
        synchronized (knownChannels) {
            knownChannels.add(id);
        }
        bumpSubChannels();
        invalidateConversationIds();
        synchronized (channelConfigs) {
            if (!channelConfigs.containsKey(id)) {
                ChatDataStore.ChannelConfig cfg = new ChatDataStore.ChannelConfig();
                if (ownerUuid != null) {
                    String ownerStr = ownerUuid.toString();
                    cfg.owner = ownerStr;
                    if (!cfg.admins.contains(ownerStr)) cfg.admins.add(ownerStr);
                    if (!cfg.members.contains(ownerStr)) cfg.members.add(ownerStr);
                }
                channelConfigs.put(id, cfg);
            }
        }
        save();
    }

    public List<String> getChannelMembers(String channelId) {
        synchronized (channelConfigs) {
            ChatDataStore.ChannelConfig cfg = channelConfigs.get(effectiveConfigId(channelId));
            if (cfg == null) return List.of();
            return new ArrayList<>(cfg.members);
        }
    }

    public boolean isOwner(String channelId, UUID playerUuid) {
        if (playerUuid == null) return false;
        String effectiveId = effectiveConfigId(channelId);
        synchronized (channelConfigs) {
            ChatDataStore.ChannelConfig cfg = channelConfigs.get(effectiveId);
            return cfg != null && cfg.owner.equals(playerUuid.toString());
        }
    }

    public boolean isAdmin(String channelId, UUID playerUuid) {
        if (playerUuid == null) return false;
        String effectiveId = effectiveConfigId(channelId);
        synchronized (channelConfigs) {
            ChatDataStore.ChannelConfig cfg = channelConfigs.get(effectiveId);
            return cfg != null && (cfg.owner.equals(playerUuid.toString()) || cfg.admins.contains(playerUuid.toString()));
        }
    }

    /** True when this channel accepts posts from the owner and admins only. */
    public boolean isReadOnly(String channelId) {
        if (channelId == null) return false;
        synchronized (channelConfigs) {
            ChatDataStore.ChannelConfig cfg = channelConfigs.get(channelId);
            return cfg != null && cfg.readOnly;
        }
    }

    /** Message id pinned at the top of this channel, or empty. */
    public String pinnedMessageId(String channelId) {
        if (channelId == null) return "";
        synchronized (channelConfigs) {
            ChatDataStore.ChannelConfig cfg = channelConfigs.get(channelId);
            return cfg != null && cfg.pinnedMessageId != null ? cfg.pinnedMessageId : "";
        }
    }

    private String effectiveConfigId(String channelId) {
        String cur = channelId;
        int guard = 0;
        while (isSubChannel(cur) && guard++ < 32) {
            String parentId = subParentOf(cur);
            synchronized (channelConfigs) {
                if (channelConfigs.containsKey(parentId)) {
                    cur = parentId;
                    continue;
                }
            }
            break;
        }
        return cur;
    }

    public ChatDataStore.ChannelConfig getChannelConfig(String channelId) {
        synchronized (channelConfigs) {
            return channelConfigs.computeIfAbsent(channelId, k -> new ChatDataStore.ChannelConfig());
        }
    }

    public void updateChannelConfig(String channelId, ChatDataStore.ChannelConfig config) {
        synchronized (channelConfigs) {
            channelConfigs.put(channelId, config);
        }
        if (serverConnected) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.getConnection() != null) {
                var conn = mc.getConnection().getConnection();
                conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                        new ServerboundChannelActionPayload(
                                ServerboundChannelActionPayload.Action.UPDATE_CONFIG,
                                channelId, mc.player.getUUID(),
                                config.isPublic, config.description, config.displayName,
                                new ArrayList<>(config.admins),
                                new ArrayList<>(config.mutedPlayers),
                                new ArrayList<>(config.invitedPlayers),
                                config.inviteCode,
                                config.showInExplore, "", "", "", config.mainChatEnabled, config.defaultSubChannel,
                                config.slowModeSeconds, config.iconId != null ? config.iconId : "",
                                config.readOnly, config.pinnedMessageId != null ? config.pinnedMessageId : "")));
            }
        }
    }

    /** Sends its own update: an empty iconId in {@link #updateChannelConfig} already means "unchanged". */
    public void clearChannelIcon(String channelId) {
        ChatDataStore.ChannelConfig config;
        synchronized (channelConfigs) {
            config = channelConfigs.get(channelId);
            if (config == null) return;
            config.iconId = "";
        }
        if (!serverConnected) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        var conn = mc.getConnection().getConnection();
        conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new ServerboundChannelActionPayload(
                        ServerboundChannelActionPayload.Action.UPDATE_CONFIG,
                        channelId, mc.player.getUUID(),
                        config.isPublic, config.description, config.displayName,
                        new ArrayList<>(config.admins),
                        new ArrayList<>(config.mutedPlayers),
                        new ArrayList<>(config.invitedPlayers),
                        config.inviteCode,
                        config.showInExplore, "", "", "", config.mainChatEnabled, config.defaultSubChannel,
                        config.slowModeSeconds, cn.sarskin.ChatSphere.server.ModServerChannels.ICON_CLEAR)));
    }

    public void sendRenameSubChannel(String oldId, String newName) {
        if (oldId == null || oldId.isEmpty() || newName == null || newName.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        var conn = mc.getConnection().getConnection();
        conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new ServerboundChannelActionPayload(
                        ServerboundChannelActionPayload.Action.RENAME_SUBCHANNEL,
                        oldId, mc.player.getUUID(), false, "", newName,
                        List.of(), List.of(), List.of(), "", false, "", "", "", false, "")));
    }

    public void sendMoveSubChannel(String channelId, String newParentId) {
        if (channelId == null || channelId.isEmpty()) return;
        String parent = newParentId == null || newParentId.isEmpty() ? ROOT_PARENT : newParentId;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        var conn = mc.getConnection().getConnection();
        conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new ServerboundChannelActionPayload(
                        ServerboundChannelActionPayload.Action.MOVE_CHANNEL,
                        channelId, mc.player.getUUID(), false, parent, "",
                        List.of(), List.of(), List.of(), "", false, "", "", "", false, "")));
    }

    public void sendReorderChannels(String groupParent, List<String> orderedIds) {
        if (orderedIds == null || orderedIds.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        StringBuilder sb = new StringBuilder();
        for (String id : orderedIds) {
            if (sb.length() > 0) sb.append(",");
            sb.append(id);
        }
        var conn = mc.getConnection().getConnection();
        conn.send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new ServerboundChannelActionPayload(
                        ServerboundChannelActionPayload.Action.REORDER_CHANNEL,
                        groupParent != null ? groupParent : "", mc.player.getUUID(), false,
                        sb.toString(), "", List.of(), List.of(), List.of(), "", false, "", "", "", false, "")));
    }

    public Map<String, ChatDataStore.ChannelConfig> getAllChannelConfigs() {
        synchronized (channelConfigs) {
            return new LinkedHashMap<>(channelConfigs);
        }
    }

    public List<String> getChannels() {
        synchronized (knownChannels) {
            return new ArrayList<>(knownChannels);
        }
    }

    /** False once the channel is deleted or left; screens must not treat a missing one as empty. */
    public boolean hasChannel(String channelId) {
        if (channelId == null) return false;
        synchronized (knownChannels) {
            return knownChannels.contains(channelId);
        }
    }

    public List<String> getConversationIds() {
        if (conversationIdsCache != null && conversationIdsCacheVersion == conversationIdsVersion) {
            return conversationIdsCache;
        }
        Set<String> ids = new LinkedHashSet<>();
        synchronized (messages) {
            for (ChatMessageData msg : messages) {
                ids.add(msg.conversationId());
            }
        }
        synchronized (knownChannels) {
            ids.addAll(knownChannels);
        }
        synchronized (knownPrivateConversations) {
            ids.addAll(knownPrivateConversations);
        }
        conversationIdsCache = new ArrayList<>(ids);
        conversationIdsCacheVersion = conversationIdsVersion;
        return conversationIdsCache;
    }

    private void invalidateConversationIds() {
        conversationIdsVersion++;
    }

    public Component getConversationDisplayName(String conversationId) {
        if (COMMAND_CONVERSATION_ID.equals(conversationId)) {
            return Component.translatable("screen.chatsphere.mod_chat.console_name");
        }
        if (conversationId.startsWith("#")) {
            synchronized (channelConfigs) {
                ChatDataStore.ChannelConfig cfg = channelConfigs.get(conversationId);
                if (cfg != null && !cfg.displayName.isEmpty()) {
                    return Component.literal(cfg.displayName);
                }
            }
            if (DEFAULT_CHANNEL_ID.equals(conversationId)) {
                return Component.translatable("screen.chatsphere.mod_chat.general_channel");
            }
            if (isSubChannel(conversationId)) {
                return Component.literal(subNameOf(conversationId));
            }
            return Component.literal(conversationId.substring(1));
        }
        synchronized (conversationDisplayNames) {
            return conversationDisplayNames.getOrDefault(conversationId,
                    resolveFallbackPrivateName(conversationId));
        }
    }

    public ChatMessageData.ConversationType getConversationType(String conversationId) {
        if (COMMAND_CONVERSATION_ID.equals(conversationId)) {
            return ChatMessageData.ConversationType.COMMAND;
        }
        if (conversationId.startsWith("#")) {
            return ChatMessageData.ConversationType.CHANNEL;
        }
        return ChatMessageData.ConversationType.PRIVATE;
    }

    public static boolean isSubChannel(String conversationId) {
        return conversationId != null && conversationId.contains("/");
    }

    public static String subParentOf(String conversationId) {
        if (conversationId == null) return "";
        int idx = conversationId.lastIndexOf('/');
        return idx >= 0 ? conversationId.substring(0, idx) : conversationId;
    }

    public static String subNameOf(String conversationId) {
        if (conversationId == null) return "";
        int idx = conversationId.lastIndexOf('/');
        return idx >= 0 ? conversationId.substring(idx + 1) : conversationId;
    }

    public List<String> getSubChannels(String parentId) {
        List<String> result = new ArrayList<>();
        synchronized (knownChannels) {
            for (String id : knownChannels) {
                if (isSubChannel(id) && parentId.equals(subParentOf(id))) result.add(id);
            }
        }
        return result;
    }

    /** All descendants of parentId (any depth), in server sync order (sortOrder-driven). */
    public List<String> getDescendantChannels(String parentId) {
        List<String> result = new ArrayList<>();
        String prefix = parentId + "/";
        synchronized (knownChannels) {
            for (String id : knownChannels) {
                if (id.startsWith(prefix)) result.add(id);
            }
        }
        return result;
    }

    public static int channelDepth(String conversationId) {
        if (conversationId == null) return 0;
        int depth = 0;
        for (int i = 0; i < conversationId.length(); i++) {
            if (conversationId.charAt(i) == '/') depth++;
        }
        return depth;
    }

    public boolean hasConversation(String conversationId) {
        if (COMMAND_CONVERSATION_ID.equals(conversationId)) {
            synchronized (commandMessages) {
                return !commandMessages.isEmpty();
            }
        }
        synchronized (messages) {
            return messages.stream().anyMatch(m -> m.conversationId().equals(conversationId));
        }
    }

    public void addPrivateConversation(String conversationId, Component playerName) {
        synchronized (conversationDisplayNames) {
            if (!conversationDisplayNames.containsKey(conversationId)) {
                conversationDisplayNames.put(conversationId, playerName);
            }
        }
        synchronized (knownPrivateConversations) {
            knownPrivateConversations.add(conversationId);
        }
    }

    public void addCommandEntry(UUID playerUuid, String commandText) {
        String key = playerUuid.toString();
        synchronized (commandHistory) {
            List<String> cmds = commandHistory.computeIfAbsent(key, k -> new ArrayList<>());
            cmds.add(commandText);
            if (cmds.size() > MAX_COMMAND_HISTORY) {
                cmds.remove(0);
            }
            // A local copy keyed by nothing but this client, so it survives relaunches and
            // servers whose player id changes; the per-uuid list above stays the authority
            List<String> local = localCommandHistory;
            if (local.isEmpty() || !local.get(local.size() - 1).equals(commandText)) {
                local.add(commandText);
                while (local.size() > MAX_COMMAND_HISTORY) local.remove(0);
            }
        }
        save();
    }

    /** Command history that belongs to this client rather than to one server-side uuid. */
    private final List<String> localCommandHistory = new ArrayList<>();

    public List<String> getLocalCommandHistory() {
        synchronized (commandHistory) {
            return new ArrayList<>(localCommandHistory);
        }
    }

    void replaceLocalCommandHistory(List<String> entries) {
        synchronized (commandHistory) {
            localCommandHistory.clear();
            if (entries != null) localCommandHistory.addAll(entries);
        }
    }

    public List<String> getCommandHistory(UUID playerUuid) {
        synchronized (commandHistory) {
            return new ArrayList<>(commandHistory.getOrDefault(playerUuid.toString(), List.of()));
        }
    }

    public void addCommandMessage(Component senderName, UUID senderUuid, Component content, boolean isInput) {
        addCommandMessage(senderName, senderUuid, content, isInput, true);
    }

    // notify is false for lines captured from the local chat feed; they are not new arrivals.
    public void addCommandMessage(Component senderName, UUID senderUuid, Component content, boolean isInput, boolean notify) {
        addCommandMessageInternal(senderName, senderUuid, content, isInput, notify);
    }

    private void addCommandMessageInternal(Component senderName, UUID senderUuid, Component content, boolean isInput, boolean notify) {
        senderName = decorateScreenshot(senderName);
        String contentStr = content.getString();
        // Captured system lines carry their text in senderName with an empty body
        String plain = contentStr.isEmpty() ? senderName.getString() : contentStr;
        String plainCommand = plain.startsWith("/") ? plain.substring(1).trim() : plain.trim();
        long now = System.currentTimeMillis();
        synchronized (commandMessages) {
            if (isInput) {
                lastInputCommand = plainCommand;
                lastInputAt = now;
            } else if (!plainCommand.isEmpty() && lastInputCommand != null
                    && now - lastInputAt < 2000 && lastInputCommand.equals(plainCommand)) {
                // The server echoes this command's text once; the input row already shows it
                lastInputCommand = null;
                return;
            }
            if (commandMessages.size() >= commandMessageCap()) {
                commandMessages.remove(0);
            }
            // isOwn = "sent by me"; isInput = typed command vs console output (stored separately)
            net.minecraft.client.Minecraft mcInst = net.minecraft.client.Minecraft.getInstance();
            boolean own = senderUuid != null && mcInst.player != null
                    && senderUuid.equals(mcInst.player.getUUID());
            ChatMessageData msg = new ChatMessageData(senderName, senderUuid, content,
                    System.currentTimeMillis(), COMMAND_CONVERSATION_ID, ChatMessageData.ConversationType.COMMAND,
                    own, null, isInput);
            commandMessages.add(msg);
            commandMessagesVersion++;
        }
        if (!isInput) {
            newMessageSinceLastCheck = true;
            unreadCounts.merge(COMMAND_CONVERSATION_ID, 1, Integer::sum);
            cachedUnreadTotal = -1;
            if (notify) {
                notifySoundForMessage(content, ChatMessageData.ConversationType.COMMAND, COMMAND_CONVERSATION_ID);
            }
        }
        markDirty();
    }

    /** Console cap follows the server config. */
    private static int commandMessageCap() {
        return Math.max(1, ModServerConfig.CONFIG.maxCommandMessages.get());
    }

    private static void trimCommandMessages(List<ChatMessageData> list) {
        int cap = commandMessageCap();
        if (list.size() > cap) {
            list.subList(0, list.size() - cap).clear();
        }
    }

    // Removes only rows that repeat an input row's exact text; console output rarely equals a command.
    private static void dropInputEchoes(List<ChatMessageData> list) {
        Set<String> inputs = new HashSet<>();
        for (ChatMessageData m : list) {
            if (m.isInput()) inputs.add(m.senderName().getString() + "\0" + m.plainText());
        }
        list.removeIf(m -> !m.isInput()
                && inputs.contains(m.senderName().getString() + "\0" + m.plainText()));
    }

    // Folds console lines that ended up identical and adjacent into one entry with a count.

    public void clear() {
        synchronized (messages) {
            messages.clear();
            messagesVersion++;
        }
        synchronized (commandMessages) {
            commandMessages.clear();
            commandMessagesVersion++;
        }
        synchronized (conversationDisplayNames) {
            conversationDisplayNames.clear();
        }
        synchronized (knownPrivateConversations) {
            knownPrivateConversations.clear();
        }
        synchronized (knownChannels) {
            knownChannels.clear();
        }
        bumpSubChannels();
        invalidateConversationIds();
        synchronized (channelConfigs) {
            channelConfigs.clear();
        }
        synchronized (commandHistory) {
            commandHistory.clear();
        }
        synchronized (unreadCounts) {
            unreadCounts.clear();
        }
        synchronized (notificationLevels) {
            notificationLevels.clear();
        }
        synchronized (typingByConversation) {
            typingByConversation.clear();
        }
        cachedUnreadTotal = -1;
        synchronized (knownPlayers) {
            knownPlayers.clear();
        }
    }

    public static void resolveStorageContext() {
        Minecraft mc = Minecraft.getInstance();
        Path base;
        if (mc.isSingleplayer() && mc.getSingleplayerServer() != null) {
            String worldName = mc.getSingleplayerServer().getWorldData().getLevelName();
            base = ModStoragePaths.getSingleplayerDir(worldName);
            ChatDataStore.setDataDir(base);
        } else {
            ServerData serverData = mc.getCurrentServer();
            if (serverData != null) {
                base = ModStoragePaths.getMultiplayerDir(serverData.ip);
                ChatDataStore.setDataDir(base);
            } else {
                base = null;
                ChatDataStore.setDataDir(null);
            }
        }
        if (base != null) PlayerSkinCache.setCacheDir(base);
    }

    /** Identifier of the directory the client data currently belongs to. */
    private static String storageKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSingleplayer() && mc.getSingleplayerServer() != null) {
            return "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        }
        ServerData serverData = mc.getCurrentServer();
        return serverData != null ? "mp:" + serverData.ip : "";
    }

    public void load() {
        if (loaded) return;
        loaded = true;
        resolveStorageContext();
        ChatDataStore.SavedData data = ChatDataStore.load();

        synchronized (knownChannels) {
            knownChannels.clear();
            for (String ch : data.channels) {
                knownChannels.add(ch.startsWith("#") ? ch : "#" + ch);
            }
            if (knownChannels.isEmpty()) {
                knownChannels.add(DEFAULT_CHANNEL_ID);
            }
        }

        synchronized (conversationDisplayNames) {
            conversationDisplayNames.clear();
            for (Map.Entry<String, String> e : data.privateDisplayNames.entrySet()) {
                conversationDisplayNames.put(e.getKey(), Component.literal(e.getValue()));
            }
        }

        synchronized (knownPrivateConversations) {
            knownPrivateConversations.clear();
            knownPrivateConversations.addAll(data.privateDisplayNames.keySet());
        }

        synchronized (channelConfigs) {
            channelConfigs.clear();
            channelConfigs.putAll(data.channelConfigs);
        }

        synchronized (knownChannels) {
            synchronized (channelConfigs) {
                for (String ch : knownChannels) {
                    channelConfigs.computeIfAbsent(ch, k -> new ChatDataStore.ChannelConfig());
                }
            }
        }

        synchronized (commandHistory) {
            commandHistory.clear();
            commandHistory.putAll(data.commandHistory);
            localCommandHistory.clear();
            localCommandHistory.addAll(data.localCommandHistory);
        }

        synchronized (messages) {
            messages.clear();
            for (ChatDataStore.SavedMessage sm : data.messages) {
                ChatMessageData.ConversationType ctype;
                if ("PRIVATE".equals(sm.conversationType())) {
                    ctype = ChatMessageData.ConversationType.PRIVATE;
                } else if ("COMMAND".equals(sm.conversationType())) {
                    ctype = ChatMessageData.ConversationType.COMMAND;
                } else {
                    ctype = ChatMessageData.ConversationType.CHANNEL;
                }
                ChatMessageData loaded = new ChatMessageData(
                        componentOf(sm.senderNameJson(), sm.senderName()),
                        sm.senderUuid(),
                        componentOf(sm.contentJson(), sm.content()),
                        sm.timestamp(),
                        sm.conversationId(),
                        ctype,
                        sm.isOwn()
                );
                if (sm.replyContent() != null && sm.replySender() != null)
                    loaded = loaded.withReply(sm.replyContent(), sm.replySender());
                if (sm.itemNbt() != null && !sm.itemNbt().isEmpty())
                    loaded.setItemNbt(sm.itemNbt());
                if (sm.duplicateCount() > 1)
                    loaded.setDuplicateCount(sm.duplicateCount());
                messages.add(loaded);
            }
            messagesVersion++;
        }

        synchronized (commandMessages) {
            commandMessages.clear();
            for (ChatDataStore.SavedMessage sm : data.commandMessages) {
                ChatMessageData loaded = new ChatMessageData(
                        decorateScreenshot(componentOf(sm.senderNameJson(), sm.senderName())),
                        sm.senderUuid(),
                        componentOf(sm.contentJson(), sm.content()),
                        sm.timestamp(),
                        sm.conversationId(),
                        ChatMessageData.ConversationType.COMMAND,
                        sm.isOwn()
                );
                if (sm.replyContent() != null && sm.replySender() != null)
                    loaded = loaded.withReply(sm.replyContent(), sm.replySender());
                if (sm.itemNbt() != null && !sm.itemNbt().isEmpty())
                    loaded.setItemNbt(sm.itemNbt());
                if (sm.duplicateCount() > 1)
                    loaded.setDuplicateCount(sm.duplicateCount());
                commandMessages.add(loaded);
            }
            dropInputEchoes(commandMessages);
            commandMessagesVersion++;
        }
        savedInput = data.savedInput;
        lastConversation = data.lastConversation;
        synchronized (unreadCounts) {
            unreadCounts.clear();
            unreadCounts.putAll(data.unreadCounts);
        }
        cachedUnreadTotal = -1;
        synchronized (notificationLevels) {
            notificationLevels.clear();
            for (Map.Entry<String, String> e : data.notificationLevels.entrySet()) {
                notificationLevels.put(e.getKey(), levelValue(e.getValue()));
            }
        }
        synchronized (typingByConversation) {
            typingByConversation.clear();
        }
        invalidateConversationIds();
    }

    public void save() {
        ChatDataStore.SavedData data = new ChatDataStore.SavedData();

        synchronized (knownChannels) {
            for (String ch : knownChannels) {
                data.channels.add(ch);
            }
        }

        synchronized (conversationDisplayNames) {
            for (Map.Entry<String, Component> e : conversationDisplayNames.entrySet()) {
                data.privateDisplayNames.put(e.getKey(), e.getValue().getString());
            }
        }

        synchronized (channelConfigs) {
            data.channelConfigs.clear();
            for (Map.Entry<String, ChatDataStore.ChannelConfig> e : channelConfigs.entrySet()) {
                data.channelConfigs.put(e.getKey(), copyConfig(e.getValue()));
            }
        }

        synchronized (commandHistory) {
            data.commandHistory.clear();
            for (Map.Entry<String, List<String>> e : commandHistory.entrySet()) {
                data.commandHistory.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
            data.localCommandHistory.clear();
            data.localCommandHistory.addAll(localCommandHistory);
        }

        synchronized (messages) {
            for (ChatMessageData msg : messages) {
                data.messages.add(new ChatDataStore.SavedMessage(
                        msg.senderName().getString(),
                        msg.senderUuid(),
                        msg.content().getString(),
                        msg.timestamp(),
                        msg.conversationId(),
                        msg.conversationType().name(),
                        msg.isOwn(),
                        msg.duplicateCount(),
                        msg.replyContent(),
                        msg.replySender(),
                        msg.itemNbt(),
                        msg.messageId(),
                        componentJson(msg.senderName()),
                        componentJson(msg.content())
                ));
            }
        }

        synchronized (commandMessages) {
            for (ChatMessageData msg : commandMessages) {
                data.commandMessages.add(new ChatDataStore.SavedMessage(
                        msg.senderName().getString(),
                        msg.senderUuid(),
                        msg.content().getString(),
                        msg.timestamp(),
                        msg.conversationId(),
                        msg.conversationType().name(),
                        msg.isOwn(),
                        msg.duplicateCount(),
                        msg.replyContent(),
                        msg.replySender(),
                        msg.itemNbt(),
                        msg.messageId(),
                        componentJson(msg.senderName()),
                        componentJson(msg.content())
                ));
            }
        }

        data.savedInput = savedInput;
        data.lastConversation = lastConversation;
        synchronized (unreadCounts) {
            data.unreadCounts.putAll(unreadCounts);
        }
        synchronized (notificationLevels) {
            for (Map.Entry<String, Integer> e : notificationLevels.entrySet()) {
                data.notificationLevels.put(e.getKey(), levelName(e.getValue()));
            }
        }
        ChatDataStore.saveAsync(data);
    }

    private static ChatDataStore.ChannelConfig copyConfig(ChatDataStore.ChannelConfig src) {
        ChatDataStore.ChannelConfig c = new ChatDataStore.ChannelConfig();
        c.isPublic = src.isPublic;
        c.owner = src.owner;
        c.description = src.description;
        c.displayName = src.displayName;
        c.inviteCode = src.inviteCode;
        c.admins.addAll(src.admins);
        c.members.addAll(src.members);
        c.mutedPlayers.addAll(src.mutedPlayers);
        c.invitedPlayers.addAll(src.invitedPlayers);
        c.playerNames.putAll(src.playerNames);
        c.showInExplore = src.showInExplore;
        c.mainChatEnabled = src.mainChatEnabled;
        c.defaultSubChannel = src.defaultSubChannel;
        c.slowModeSeconds = src.slowModeSeconds;
        for (cn.sarskin.ChatSphere.client.voice.VoiceRoom vr : src.voiceRooms) {
            cn.sarskin.ChatSphere.client.voice.VoiceRoom copy = new cn.sarskin.ChatSphere.client.voice.VoiceRoom();
            copy.name = vr.name;
            copy.members.addAll(vr.members);
            c.voiceRooms.add(copy);
        }
        return c;
    }

    public boolean isServerConnected() {
        return serverConnected;
    }

    public void setKnownPlayers(Map<String, String> names) {
        synchronized (knownPlayers) {
            knownPlayers.clear();
            knownPlayers.putAll(names);
        }
    }

    public boolean isPlayerBlocked(String uuid) {
        return blockedPlayers.contains(uuid);
    }

    public void blockPlayer(String uuid) {
        if (blockedPlayers.add(uuid)) {
            save();
        }
    }

    public void unblockPlayer(String uuid) {
        if (blockedPlayers.remove(uuid)) {
            save();
        }
    }

    public List<String> getBlockedPlayers() {
        return new ArrayList<>(blockedPlayers);
    }

    public String getPlayerName(String uuid) {
        synchronized (knownPlayers) {
            String name = knownPlayers.get(uuid);
            if (name != null) return name;
        }
        synchronized (channelConfigs) {
            for (ChatDataStore.ChannelConfig cfg : channelConfigs.values()) {
                String n = cfg.playerNames.get(uuid);
                if (n != null) return n;
            }
        }
        return null;
    }

    public List<ClientboundPublicChannelListPayload.PublicChannelEntry> getPublicChannels() {
        return publicChannels;
    }

    public void setPublicChannels(List<ClientboundPublicChannelListPayload.PublicChannelEntry> list) {
        this.publicChannels = list;
        this.publicChannelsDirty = false;
        this.publicChannelsVersion++;
        synchronized (publicChannelIcons) {
            publicChannelIcons.clear();
            for (ClientboundPublicChannelListPayload.PublicChannelEntry e : list) {
                if (e.iconId() != null && !e.iconId().isEmpty()) {
                    publicChannelIcons.put(e.channelId(), e.iconId());
                }
            }
        }
    }

    /** Set by the public list, which is the only source for channels the player has not joined. */
    public String publicChannelIcon(String channelId) {
        if (channelId == null) return "";
        synchronized (publicChannelIcons) {
            String id = publicChannelIcons.get(channelId);
            return id != null ? id : "";
        }
    }

    /** Config of a channel that exists locally, or null; unlike getChannelConfig it creates nothing. */
    public ChatDataStore.ChannelConfig findChannelConfig(String channelId) {
        if (channelId == null) return null;
        synchronized (channelConfigs) {
            return channelConfigs.get(channelId);
        }
    }

    /** Cached public-channel version; bump on every setPublicChannels. */
    public long getPublicChannelsVersion() { return publicChannelsVersion; }

    /** Cached sub-channel-tree version; bump whenever knownChannels structure changes. */
    public long getSubChannelsVersion() { return subChannelsVersion; }

        public long getCommandMessagesVersion() { return commandMessagesVersion; }

    private void bumpSubChannels() { subChannelsVersion++; }

    public boolean isPlayerOnline(String uuid) {
        synchronized (onlineUuids) { return uuid != null && onlineUuids.contains(uuid); }
    }

    public long getOnlineVersion() { return onlineVersion; }

    public void markPlayerOnline(String uuid) {
        synchronized (onlineUuids) {
            if (uuid != null && onlineUuids.add(uuid)) onlineVersion++;
        }
    }

    public void markPlayerOffline(String uuid) {
        synchronized (onlineUuids) {
            if (uuid != null && onlineUuids.remove(uuid)) onlineVersion++;
        }
    }

    /** Rebuild from a fresh snapshot; bumps the version only when the set actually changed. */
    public void syncOnlinePlayers(Iterable<? extends net.minecraft.client.multiplayer.PlayerInfo> infos) {
        synchronized (onlineUuids) {
            Set<String> next = new HashSet<>();
            if (infos != null) {
                for (var info : infos) next.add(info.getProfile().getId().toString());
            }
            if (!next.equals(onlineUuids)) {
                onlineUuids.clear();
                onlineUuids.addAll(next);
                onlineVersion++;
            }
        }
    }

    public void setBridgeInfo(ClientboundBridgeInfoPayload payload) {
        this.bridgeProtocolVersion = payload.protocolVersion();
        this.bridgeVersion = payload.bridgeVersion();
        this.bridgeCapabilities = payload.capabilities();
        this.bridgeOnlinePlayers = payload.onlinePlayers() != null ? payload.onlinePlayers() : Set.of();
        this.bridgeProtocolMismatch = payload.protocolVersion() != BRIDGE_PROTOCOL_VERSION;
        if (bridgeProtocolMismatch && !bridgeMismatchNotified) {
            bridgeMismatchNotified = true;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.translatable(
                        "chatsphere.bridge.version_warning",
                        String.valueOf(payload.protocolVersion()),
                        String.valueOf(BRIDGE_PROTOCOL_VERSION),
                        payload.bridgeVersion() != null ? payload.bridgeVersion() : "?"), false);
            }
        }
    }

    public int getBridgeProtocolVersion() { return bridgeProtocolVersion; }
    public String getBridgeVersion() { return bridgeVersion; }
    public int getBridgeCapabilities() { return bridgeCapabilities; }
    public Set<String> getBridgeOnlinePlayers() { return bridgeOnlinePlayers; }
    public boolean hasBridgeCapability(int cap) { return (bridgeCapabilities & cap) != 0; }
    public boolean isBridgeProtocolMismatch() { return bridgeProtocolMismatch; }

    public boolean isPublicChannelsDirty() {
        return publicChannelsDirty;
    }

    public void applyServerChannels(List<ModServerChannels.ChannelEntry> serverChannels, Map<String, String> knownPlayersMap) {
        serverConnected = true;
        publicChannelsDirty = true;
        setKnownPlayers(knownPlayersMap != null ? knownPlayersMap : Map.of());
        synchronized (knownChannels) {
            knownChannels.clear();
            for (ModServerChannels.ChannelEntry e : serverChannels) {
                knownChannels.add(e.id());
            }
        }
        bumpSubChannels();
        invalidateConversationIds();
        java.util.Set<String> joined;
        synchronized (knownChannels) {
            joined = new HashSet<>(knownChannels);
        }
        cn.sarskin.ChatSphere.client.emoji.CustomEmojiRegistry.pruneChannels(joined);
        synchronized (channelConfigs) {
            channelConfigs.clear();
            for (ModServerChannels.ChannelEntry e : serverChannels) {
                ChatDataStore.ChannelConfig cfg = new ChatDataStore.ChannelConfig();
                cfg.owner = e.owner();
                cfg.isPublic = e.isPublic();
                cfg.description = e.description();
                cfg.displayName = e.displayName();
                cfg.admins.addAll(e.admins());
                cfg.mutedPlayers.addAll(e.mutedPlayers());
                cfg.invitedPlayers.addAll(e.invitedPlayers());
                cfg.members.addAll(e.members());
                cfg.inviteCode = e.inviteCode();
                cfg.showInExplore = e.showInExplore();
                cfg.mainChatEnabled = e.mainChatEnabled();
                cfg.defaultSubChannel = e.defaultSubChannel() != null ? e.defaultSubChannel() : "";
                cfg.slowModeSeconds = e.slowModeSeconds();
                cfg.iconId = e.iconId() != null ? e.iconId() : "";
                cfg.readOnly = e.readOnly();
                cfg.pinnedMessageId = e.pinnedMessageId() != null ? e.pinnedMessageId() : "";
                cfg.voiceRooms.clear();
                for (ModServerChannels.VoiceRoom vr : e.voiceRooms()) {
                    cn.sarskin.ChatSphere.client.voice.VoiceRoom cvr = new cn.sarskin.ChatSphere.client.voice.VoiceRoom();
                    cvr.name = vr.name();
                    cvr.members.addAll(vr.members());
                    cfg.voiceRooms.add(cvr);
                }
                channelConfigs.put(e.id(), cfg);
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                    String uuid = info.getProfile().getId().toString();
                    String name = info.getProfile().getName();
                    for (ChatDataStore.ChannelConfig cfg : channelConfigs.values()) {
                        if (cfg.members.contains(uuid)) {
                            cfg.playerNames.put(uuid, name);
                        }
                    }
                }
            }
        }
        refreshPrivateConversationDisplayNames();
        loaded = true;
        synchronized (channelConfigChangeListeners) {
            for (Runnable listener : channelConfigChangeListeners) {
                listener.run();
            }
        }
    }

    public void applyChannelRename(String oldId, String newId) {
        if (oldId == null || newId == null || oldId.equals(newId)) return;
        synchronized (knownChannels) {
            if (knownChannels.remove(oldId)) {
                knownChannels.add(newId);
            }
        }
        bumpSubChannels();
        synchronized (channelConfigs) {
            ChatDataStore.ChannelConfig cfg = channelConfigs.remove(oldId);
            if (cfg != null) {
                channelConfigs.put(newId, cfg);
            }
        }
        synchronized (conversationDisplayNames) {
            Component name = conversationDisplayNames.remove(oldId);
            if (name != null) {
                conversationDisplayNames.put(newId, name);
            }
        }
        synchronized (knownPrivateConversations) {
            if (knownPrivateConversations.remove(oldId)) {
                knownPrivateConversations.add(newId);
            }
        }
        String oldPrefix = oldId + "/";
        String newPrefix = newId + "/";
        synchronized (knownChannels) {
            List<String> childIds = new ArrayList<>();
            for (String id : knownChannels) {
                if (id.startsWith(oldPrefix)) childIds.add(id);
            }
            for (String id : childIds) {
                knownChannels.remove(id);
                knownChannels.add(newPrefix + id.substring(oldPrefix.length()));
            }
        }
        bumpSubChannels();
        synchronized (channelConfigs) {
            Map<String, ChatDataStore.ChannelConfig> childCfgs = new HashMap<>();
            for (String id : new ArrayList<>(channelConfigs.keySet())) {
                if (id.startsWith(oldPrefix)) {
                    childCfgs.put(id, channelConfigs.remove(id));
                }
            }
            for (Map.Entry<String, ChatDataStore.ChannelConfig> en : childCfgs.entrySet()) {
                channelConfigs.put(newPrefix + en.getKey().substring(oldPrefix.length()), en.getValue());
            }
        }
        synchronized (messages) {
            List<ChatMessageData> rekeyed = new ArrayList<>();
            for (int i = 0; i < messages.size(); i++) {
                ChatMessageData m = messages.get(i);
                String conv = m.conversationId();
                String mapped = null;
                if (oldId.equals(conv)) {
                    mapped = newId;
                } else if (conv.startsWith(oldPrefix)) {
                    mapped = newPrefix + conv.substring(oldPrefix.length());
                }
                if (mapped != null) {
                    ChatMessageData copy = new ChatMessageData(m.senderName(), m.senderUuid(), m.content(),
                            m.timestamp(), mapped, m.conversationType(), m.isOwn(), m.messageId(), m.isInput())
                            .withReply(m.replyContent(), m.replySender())
                            .withItemNbt(m.itemNbt());
                    copy.setDuplicateCount(m.duplicateCount());
                    messages.set(i, copy);
                }
            }
            messagesVersion++;
        }
        invalidateConversationIds();
        save();
        synchronized (channelConfigChangeListeners) {
            for (Runnable listener : channelConfigChangeListeners) {
                listener.run();
            }
        }
    }

    public void applyServerMessages(List<ClientboundMessageSyncPayload.StoredMessage> serverMessages, UUID localPlayerUuid) {
        // A quick reconnect can arrive before the old session cleaned up, so serialise the whole merge
        synchronized (syncApplyLock) {
            applyServerMessagesLocked(serverMessages, localPlayerUuid);
        }
    }

    private void applyServerMessagesLocked(List<ClientboundMessageSyncPayload.StoredMessage> serverMessages,
                                           UUID localPlayerUuid) {
        serverConnected = true;
        // The directory depends on the connect address, so an IPv4 to IPv6 switch must reload
        String key = storageKey();
        if (!key.equals(activeDataDirKey)) {
            activeDataDirKey = key;
            loaded = false;
        }
        if (!loaded) load();
        loaded = true;
        Map<String, String[]> replyMap = new HashMap<>();
        List<ChatMessageData> localMessages;
        List<ChatMessageData> localCommands;
        synchronized (messages) {
            localMessages = new ArrayList<>(messages);
            for (ChatMessageData existing : messages) {
                if (existing.replyContent() != null) {
                    replyMap.put(existing.senderName().getString() + "|" + existing.content().getString() + "|" + existing.conversationId(),
                            new String[]{existing.replyContent(), existing.replySender()});
                }
            }
            // Refilled below under the same syncApplyLock hold, so no merge sees the list empty
        }
        synchronized (commandMessages) {
            localCommands = new ArrayList<>(commandMessages);
            commandMessages.clear();
        }
        List<ChatMessageData> cmdList = new ArrayList<>();
        List<ChatMessageData> otherList = new ArrayList<>();
        for (ClientboundMessageSyncPayload.StoredMessage sm : serverMessages) {
            UUID suid = sm.senderUuid();
            boolean isOwn = localPlayerUuid != null && suid != null && !suid.equals(Util.NIL_UUID) && suid.equals(localPlayerUuid);
            String convId = sm.conversationId() != null ? sm.conversationId() : DEFAULT_CHANNEL_ID;
            ChatMessageData.ConversationType ctype;
            String typeStr = sm.conversationType();
            if ("COMMAND".equals(typeStr)) {
                ctype = ChatMessageData.ConversationType.COMMAND;
            } else if ("PRIVATE".equals(typeStr)) {
                ctype = ChatMessageData.ConversationType.PRIVATE;
                synchronized (conversationDisplayNames) {
                    if (!conversationDisplayNames.containsKey(convId)) {
                        Component displayName;
                        if (isOwn) {
                            displayName = resolveOtherPartyName(convId, Component.literal(sm.senderName()));
                        } else {
                            displayName = Component.literal(sm.senderName());
                        }
                        conversationDisplayNames.put(convId, displayName);
                        knownPrivateConversations.add(convId);
                        invalidateConversationIds();
                    }
                }
            } else {
                ctype = ChatMessageData.ConversationType.CHANNEL;
            }
            String text = sm.content();
            String senderName = sm.senderName();
            String rc = sm.replyContent();
            String rs = sm.replySender();
            ChatMessageData msgData;
            if (ctype == ChatMessageData.ConversationType.COMMAND) {
                Component cmdText;
                if (text.isEmpty()) {
                    cmdText = Component.literal(senderName);
                } else {
                    try {
                        RegistryAccess access = Minecraft.getInstance().level != null
                                ? Minecraft.getInstance().level.registryAccess()
                                : RegistryAccess.EMPTY;
                        cmdText = Component.Serializer.fromJson(text, access);
                    } catch (Exception e) {
                        cmdText = Component.literal(text);
                    }
                }
                cmdText = decorateScreenshot(cmdText);
                msgData = new ChatMessageData(
                        cmdText,
                        sm.senderUuid(),
                        Component.literal(""),
                        sm.timestamp(),
                        convId,
                        ctype,
                        isOwn,
                        sm.messageId(),
                        sm.isInput()
                );
            } else {
                msgData = new ChatMessageData(
                        Component.literal(senderName),
                        sm.senderUuid(),
                        Component.literal(text),
                        sm.timestamp(),
                        convId,
                        ctype,
                        isOwn,
                        sm.messageId()
                );
            }
            if (rc != null && !rc.isEmpty() && rs != null && !rs.isEmpty()) {
                msgData = msgData.withReply(rc, rs);
            }
            String inbt = sm.itemNbt();
            if (inbt != null && !inbt.isEmpty()) {
                msgData.setItemNbt(inbt);
            }
            if (ctype == ChatMessageData.ConversationType.COMMAND) {
                cmdList.add(msgData);
            } else {
                otherList.add(msgData);
            }
        }

        synchronized (commandMessages) {
            commandMessages.addAll(cmdList);
            mergeLocalOnly(commandMessages, localCommands);
            dropInputEchoes(commandMessages);
            trimCommandMessages(commandMessages);
            commandMessagesVersion++;
        }

        synchronized (messages) {
            Map<String, ChatMessageData> lastPerConv = new HashMap<>();
            List<ChatMessageData> deduped = new ArrayList<>();
            for (ChatMessageData msg : otherList) {
                ChatMessageData last = lastPerConv.get(msg.conversationId());
                if (last != null && last.senderName().getString().equals(msg.senderName().getString())
                        && last.content().getString().equals(msg.content().getString())
                        && Objects.equals(last.itemNbt(), msg.itemNbt())) {
                    last.setDuplicateCount(last.duplicateCount() + 1);
                } else {
                    deduped.add(msg);
                    lastPerConv.put(msg.conversationId(), msg);
                }
            }
            messages.clear();
            messages.addAll(deduped);
            mergeLocalOnly(messages, localMessages);
            invalidateConversationIds();
            for (int i = 0; i < messages.size(); i++) {
                ChatMessageData msg = messages.get(i);
                if (msg.replyContent() != null) continue;
                String replyKey = msg.senderName().getString() + "|" + msg.content().getString() + "|" + msg.conversationId();
                String[] replyData = replyMap.get(replyKey);
                if (replyData != null) {
                    messages.set(i, msg.withReply(replyData[0], replyData[1]));
                }
            }
            messagesVersion++;
        }
    }

    /** True when two messages represent the same entry (messageId when available, else content match). */
    /**
     * Strict identity: the same stored entry. Only a shared message id proves this, and a voice
     * message proves itself through its embedded id because every delivery path mints a new one.
     */
    private static boolean isSameIdentity(ChatMessageData a, ChatMessageData b) {
        String ca = a.content().getString();
        String cb = b.content().getString();
        if (ca.startsWith("VoiceMessage#") || cb.startsWith("VoiceMessage#")) {
            return ca.equals(cb) && a.conversationId().equals(b.conversationId());
        }
        return a.messageId() != null && b.messageId() != null
                && !a.messageId().equals(Util.NIL_UUID) && !b.messageId().equals(Util.NIL_UUID)
                && a.messageId().equals(b.messageId());
    }

    /**
     * Loose identity: the same words from the same sender in the same conversation. Used when
     * folding a client copy back into a server snapshot, where the ids legitimately differ.
     */
    private static boolean isSameContent(ChatMessageData a, ChatMessageData b) {
        if (!a.conversationId().equals(b.conversationId())) return false;
        boolean console = ChatMessageData.ConversationType.COMMAND == a.conversationType()
                && ChatMessageData.ConversationType.COMMAND == b.conversationType();
        // Replayed lines get fresh timestamps, so identity also needs the text and a match window
        if (console) {
            return a.plainText().equals(b.plainText()) && a.isInput() == b.isInput()
                    && Math.abs(a.timestamp() - b.timestamp()) < CONTENT_MATCH_WINDOW_MS;
        }
        // Same sender and words is enough: the send time of one message never changes between
        // the local copy and the server copy, so the timestamp only has to agree loosely
        if (!a.senderName().getString().equals(b.senderName().getString())) return false;
        if (!a.content().getString().equals(b.content().getString())) return false;
        return Math.abs(a.timestamp() - b.timestamp()) < CONTENT_MATCH_WINDOW_MS;
    }

    /** How far apart two copies of one message may sit; disk and server keep the same stamp. */
    private static final long CONTENT_MATCH_WINDOW_MS = 60_000L;

    /** Keep local-only messages the server sync lacks, in timestamp order. */
    private static void mergeLocalOnly(List<ChatMessageData> merged, List<ChatMessageData> local) {
        if (local == null || local.isEmpty()) return;
        Set<ChatMessageData> used = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ChatMessageData lm : local) {
            ChatMessageData hit = null;
            for (ChatMessageData m : merged) {
                if (!used.contains(m) && isSameIdentity(m, lm)) {
                    hit = m;
                    break;
                }
            }
            // Ids differ whenever a cache was rebuilt, so fall back to the nearest copy by text
            if (hit == null) {
                long best = Long.MAX_VALUE;
                for (ChatMessageData m : merged) {
                    if (used.contains(m) || !isSameContent(m, lm)) continue;
                    long delta = Math.abs(m.timestamp() - lm.timestamp());
                    if (delta < best) {
                        best = delta;
                        hit = m;
                    }
                }
            }
            if (hit != null) {
                used.add(hit);
                // Console rows are a log: a repeat is a separate line, never a count
                boolean console = hit.conversationType() == ChatMessageData.ConversationType.COMMAND;
                if (!console && lm.duplicateCount() > hit.duplicateCount()) {
                    hit.setDuplicateCount(lm.duplicateCount());
                }
                continue;
            }
            int pos = 0;
            while (pos < merged.size() && merged.get(pos).timestamp() <= lm.timestamp()) pos++;
            merged.add(pos, lm);
        }
    }

    public void setServerConnected(boolean connected) {
        this.serverConnected = connected;
        if (!connected) {
            loaded = false;
            // Forget the resolved directory so the next session re-resolves it after a missed hook
            activeDataDirKey = "";
        }
    }

    public static Component resolveOtherPartyName(String conversationId, Component fallback) {
        if (!conversationId.contains(":")) return fallback;
        String[] parts = conversationId.split(":");
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return fallback;
        String localStr = mc.player.getUUID().toString();
        String otherUuidStr = parts[0].equals(localStr) ? parts[1] : parts[0];
        var info = mc.getConnection().getPlayerInfo(UUID.fromString(otherUuidStr));
        if (info != null) return Component.literal(info.getProfile().getName());
        String cached = getInstance().getPlayerName(otherUuidStr);
        if (cached != null) return Component.literal(cached);
        return Component.literal(otherUuidStr.substring(0, 8) + "...");
    }

    private static Component resolveFallbackPrivateName(String conversationId) {
        if (!conversationId.contains(":")) {
            return Component.literal(conversationId.substring(0, Math.min(conversationId.length(), 8)) + "...");
        }
        String[] parts = conversationId.split(":");
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return Component.literal(conversationId.substring(0, Math.min(conversationId.length(), 8)) + "...");
        }
        String localStr = mc.player.getUUID().toString();
        String otherUuidStr = parts[0].equals(localStr) ? parts[1] : parts[0];
        String cached = getInstance().getPlayerName(otherUuidStr);
        if (cached != null) return Component.literal(cached);
        return Component.literal(otherUuidStr.substring(0, 8) + "...");
    }

    public void refreshPrivateConversationDisplayNames() {
        synchronized (conversationDisplayNames) {
            for (Map.Entry<String, Component> entry : conversationDisplayNames.entrySet()) {
                if (!entry.getKey().contains(":")) continue;
                Component resolved = resolveOtherPartyName(entry.getKey(), entry.getValue());
                if (!resolved.getString().equals(entry.getValue().getString())) {
                    conversationDisplayNames.put(entry.getKey(), resolved);
                }
            }
        }
    }

    public void ensureDefaultChannel() {
        synchronized (knownChannels) {
            if (knownChannels.isEmpty()) {
                knownChannels.add(DEFAULT_CHANNEL_ID);
                invalidateConversationIds();
            }
        }
        synchronized (channelConfigs) {
            if (!channelConfigs.containsKey(DEFAULT_CHANNEL_ID)) {
                channelConfigs.put(DEFAULT_CHANNEL_ID, new ChatDataStore.ChannelConfig());
            }
        }
    }

    public void sendVoiceRoomAction(ServerboundChannelActionPayload.Action action, String channelId, String roomName) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        UUID playerUuid = mc.player.getUUID();
        var payload = new ServerboundChannelActionPayload(
                action, channelId, playerUuid, true, roomName, "",
                List.<String>of(), List.<String>of(), List.<String>of(), "", true, "", "", "", false, "");
        mc.getConnection().send(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(payload));
    }

    /** One room per player; SVC holds a single group, so a stale second room would be silenced by one leave. */
    public void detachFromOtherVoiceRooms(String uuid, String keepChannelId, String keepRoomName) {
        if (uuid == null) return;
        synchronized (channelConfigs) {
            for (Map.Entry<String, ChatDataStore.ChannelConfig> e : channelConfigs.entrySet()) {
                for (cn.sarskin.ChatSphere.client.voice.VoiceRoom vr : e.getValue().voiceRooms) {
                    if (e.getKey().equals(keepChannelId) && vr.name.equals(keepRoomName)) continue;
                    vr.members.remove(uuid);
                }
            }
        }
    }
}
