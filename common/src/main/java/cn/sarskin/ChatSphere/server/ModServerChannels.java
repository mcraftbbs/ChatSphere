package cn.sarskin.ChatSphere.server;

import cn.sarskin.ChatSphere.platform.PacketSender;

import cn.sarskin.ChatSphere.ModInfo;
import static cn.sarskin.ChatSphere.ModInfo.DEFAULT_CHANNEL_ID;
import cn.sarskin.ChatSphere.config.ModServerConfig;
import cn.sarskin.ChatSphere.network.ClientboundChannelSyncPayload;
import cn.sarskin.ChatSphere.network.ClientboundChatPayload;
import cn.sarskin.ChatSphere.network.ClientboundMessageSyncPayload;
import cn.sarskin.ChatSphere.network.ClientboundMessageSyncPayload.StoredMessage;
import cn.sarskin.ChatSphere.network.ClientboundPublicChannelListPayload;
import cn.sarskin.ChatSphere.network.ServerboundChannelActionPayload;
import cn.sarskin.ChatSphere.storage.ModStoragePaths;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class ModServerChannels {
    /** Sent as the iconId to clear it; an empty iconId already means "leave it alone". */
    public static final String ICON_CLEAR = "#clear";
    private static final Logger LOGGER = LoggerFactory.getLogger("ModServerChannels");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<MinecraftServer, ModServerChannels> INSTANCES = new ConcurrentHashMap<>();
    private static final String BACKUPS_DIR_NAME = "chatsphere_backups";
    private static final DateTimeFormatter BACKUP_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final ScheduledExecutorService SAVE_TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ChatSphere-ServerSave");
        t.setDaemon(true);
        return t;
    });
    private static final long SAVE_DELAY_SECONDS = 2;

    private final MinecraftServer server;
    private final Map<String, ChannelEntry> channels = new LinkedHashMap<>();
    private final Map<String, String> knownPlayers = new LinkedHashMap<>();
    private final List<StoredMessage> messageHistory = new ArrayList<>();
    /** Separate cap: console entries must not evict chat history. */
    private final List<StoredMessage> commandHistory = new ArrayList<>();
    private boolean loaded;
    private long lastBackupTime;
    /** Debounced save state; only touched on the server thread. */
    private boolean saveScheduled;
    private boolean messagesDirty;
    private boolean channelsDirty;
    /** Slow mode: channelId|playerUuid -> last accepted message time (ms). */
    private final Map<String, Long> slowModeLastSent = new HashMap<>();
    /** Typing pings are fire-and-forget; only repeat relays are throttled. */
    private final Map<String, Long> typingLastSent = new HashMap<>();

    private ModServerChannels(MinecraftServer server) {
        this.server = server;
    }

    public static ModServerChannels getInstance(MinecraftServer server) {
        return INSTANCES.computeIfAbsent(server, s -> {
            ModServerChannels msc = new ModServerChannels(s);
            msc.load();
            return msc;
        });
    }

    public static void removeServer(MinecraftServer server) {
        INSTANCES.remove(server);
    }

    public synchronized Map<String, String> getKnownPlayers() {
        return new LinkedHashMap<>(knownPlayers);
    }

    public synchronized void learnPlayerName(String uuid, String name) {
        if (uuid != null && name != null && !name.isEmpty() && !knownPlayers.containsKey(uuid)) {
            knownPlayers.put(uuid, name);
            markChannelsDirty();
        }
    }

    public synchronized List<ChannelEntry> getAllChannels() {
        return new ArrayList<>(channels.values());
    }

    public synchronized ChannelEntry getChannel(String id) {
        return channels.get(id);
    }

    public static boolean isSubChannel(String id) {
        return id != null && id.contains("/");
    }

    public static String subParentOf(String id) {
        if (id == null) return "";
        int idx = id.lastIndexOf('/');
        return idx >= 0 ? id.substring(0, idx) : id;
    }

    public static String subNameOf(String id) {
        if (id == null) return "";
        int idx = id.lastIndexOf('/');
        return idx >= 0 ? id.substring(idx + 1) : id;
    }

    public static int channelDepth(String id) {
        if (id == null) return 0;
        int depth = 0;
        for (int i = 0; i < id.length(); i++) {
            if (id.charAt(i) == '/') depth++;
        }
        return depth;
    }

    public static boolean isValidChannelSegment(String name) {
        return name != null && !name.isEmpty() && !name.contains("/")
                && !name.equals("null") && name.length() <= 32;
    }

    public synchronized List<String> effectiveMembers(String channelId) {
        ChannelEntry e = channels.get(channelId);
        if (e == null) return List.of();
        ChannelEntry root = e;
        int guard = 0;
        while (root.parentId() != null && !root.parentId().isEmpty() && guard++ < 32) {
            ChannelEntry parent = channels.get(root.parentId());
            if (parent == null) break;
            root = parent;
        }
        return new ArrayList<>(root.members());
    }

    private ChannelEntry resolveTarget(String channelId) {
        ChannelEntry e = channels.get(channelId);
        if (e == null) return null;
        ChannelEntry root = e;
        int guard = 0;
        while (root.parentId() != null && !root.parentId().isEmpty() && guard++ < 32) {
            ChannelEntry parent = channels.get(root.parentId());
            if (parent == null) break;
            root = parent;
        }
        return root;
    }

    public synchronized boolean isMuted(String channelId, String playerUuid) {
        ChannelEntry target = resolveTarget(channelId);
        if (target == null || playerUuid == null) return false;
        return isMutedEntry(target.mutedPlayers(), playerUuid);
    }

    /** Mute entries: "uuid" (permanent) or "uuid:untilMillis" (timed; expired = unmuted). */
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

    /** Redirects sends to the default sub-channel when the main chat is disabled; null if unusable. */
    public synchronized String resolveChatChannel(String channelId) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null) return null;
        if (entry.mainChatEnabled() || entry.parentId() != null && !entry.parentId().isEmpty()) {
            return channelId;
        }
        String def = entry.defaultSubChannel();
        if (def == null || def.isEmpty()) return null;
        String defId = channelId + "/" + def;
        ChannelEntry defEntry = channels.get(defId);
        if (defEntry == null) return null;
        return defId;
    }

    public synchronized boolean isOwnerOrAdmin(String channelId, String playerUuid) {
        ChannelEntry root = resolveTarget(channelId);
        if (root == null || playerUuid == null) return false;
        if (root.owner().equals(playerUuid)) return true;
        return root.admins().contains(playerUuid);
    }

    /** Announcement channels let everyone read but only the owner and admins post. */
    /** The default channel has no owner, so server operators edit it instead. */
    public synchronized boolean canEdit(String channelId, String playerUuid, boolean operator) {
        if (isOwnerOrAdmin(channelId, playerUuid)) return true;
        return operator && DEFAULT_CHANNEL_ID.equals(channelId);
    }

    /** Read-only channels: everyone reads, owner and admins post. */
    public synchronized boolean isReadOnly(String channelId) {
        ChannelEntry own = channels.get(channelId);
        return own != null && own.readOnly();
    }

    public synchronized void setReadOnly(String channelId, UUID requester, boolean value, boolean operator) {
        ChannelEntry own = channels.get(channelId);
        if (own == null || requester == null) return;
        if (!canEdit(own.id(), requester.toString(), operator)) return;
        channels.put(own.id(), withReadOnly(own, value));
        markChannelsDirty();
        broadcastSync();
    }

    public synchronized void pinMessage(String channelId, UUID requester, String messageId, boolean operator) {
        ChannelEntry own = channels.get(channelId);
        if (own == null || requester == null) return;
        if (!canEdit(own.id(), requester.toString(), operator)) return;
        String pinned = messageId != null ? messageId : "";
        if (pinned.equals(own.pinnedMessageId())) return;
        channels.put(own.id(), withPinnedMessage(own, pinned));
        markChannelsDirty();
        broadcastSync();
    }

    private static ChannelEntry withReadOnly(ChannelEntry e, boolean readOnly) {
        return new ChannelEntry(e.id(), e.owner(), e.isPublic(), e.description(), e.displayName(),
                new ArrayList<>(e.admins()), new ArrayList<>(e.mutedPlayers()),
                new ArrayList<>(e.invitedPlayers()), new ArrayList<>(e.members()), e.inviteCode(),
                e.showInExplore(), e.voiceRooms(), e.parentId(), e.sortOrder(), e.mainChatEnabled(),
                e.defaultSubChannel(), e.slowModeSeconds(), e.iconId(), readOnly, e.pinnedMessageId());
    }

    private static ChannelEntry withPinnedMessage(ChannelEntry e, String messageId) {
        return new ChannelEntry(e.id(), e.owner(), e.isPublic(), e.description(), e.displayName(),
                new ArrayList<>(e.admins()), new ArrayList<>(e.mutedPlayers()),
                new ArrayList<>(e.invitedPlayers()), new ArrayList<>(e.members()), e.inviteCode(),
                e.showInExplore(), e.voiceRooms(), e.parentId(), e.sortOrder(), e.mainChatEnabled(),
                e.defaultSubChannel(), e.slowModeSeconds(), e.iconId(), e.readOnly(), messageId);
    }

    public synchronized List<ChannelEntry> sortedChannels() {
        return channels.values().stream()
                .sorted(Comparator.comparingInt(ChannelEntry::sortOrder)
                        .thenComparing(ChannelEntry::id))
                .collect(Collectors.toList());
    }

    public synchronized List<ChannelEntry> getSubChannels(String parentId) {
        return channels.values().stream()
                .filter(e -> parentId.equals(e.parentId()))
                .sorted(Comparator.comparingInt(ChannelEntry::sortOrder)
                        .thenComparing(ChannelEntry::id))
                .collect(Collectors.toList());
    }

    private void compactSortOrders() {
        List<ChannelEntry> ordered = sortedChannels();
        for (int i = 0; i < ordered.size(); i++) {
            ChannelEntry e = ordered.get(i);
            if (e.sortOrder() != i) {
                channels.put(e.id(), new ChannelEntry(e.id(), e.owner(), e.isPublic(), e.description(),
                        e.displayName(), new ArrayList<>(e.admins()), new ArrayList<>(e.mutedPlayers()),
                        new ArrayList<>(e.invitedPlayers()), new ArrayList<>(e.members()), e.inviteCode(),
                        e.showInExplore(), e.voiceRooms(), e.parentId(), i, e.mainChatEnabled(), e.defaultSubChannel(), e.slowModeSeconds(), e.iconId(), e.readOnly(), e.pinnedMessageId()));
            }
        }
    }

    public synchronized List<ClientboundPublicChannelListPayload.PublicChannelEntry> getPublicChannels() {
        if (!ModServerConfig.CONFIG.exploreEnabled.get()) return List.of();
        int minMembers = ModServerConfig.CONFIG.exploreMinMembers.get();
        List<ClientboundPublicChannelListPayload.PublicChannelEntry> result = new ArrayList<>();
        for (ChannelEntry e : channels.values()) {
            if (!e.isPublic() || !e.showInExplore()) continue;
            if (e.members().size() < minMembers) continue;
            int onlineCount = 0;
            for (String uid : e.members()) {
                try {
                    if (server.getPlayerList().getPlayer(UUID.fromString(uid)) != null)
                        onlineCount++;
                } catch (Exception ignored) {}
            }
            String dn = e.displayName() != null && !e.displayName().isEmpty()
                    ? e.displayName() : e.id();
            result.add(new ClientboundPublicChannelListPayload.PublicChannelEntry(
                    e.id(), dn, e.description(),
                    e.members().size(), onlineCount, e.inviteCode(),
                    e.iconId() != null ? e.iconId() : ""));
        }
        return result;
    }

    public synchronized void createChannel(String id, UUID ownerUuid, boolean isPublic, boolean showInExplore,
                                           String description, boolean mainChatEnabled, String defaultSubChannel,
                                           int slowModeSeconds) {
        if (channels.containsKey(id)) return;
        if (id == null || id.isEmpty()) return;
        if (isSubChannel(id)) {
            String parentId = subParentOf(id);
            String childName = subNameOf(id);
            ChannelEntry parent = channels.get(parentId);
            if (parent == null) return;
            String ownerStr = ownerUuid != null ? ownerUuid.toString() : "";
            if (!isOwnerOrAdmin(parentId, ownerStr)) return;
            if (!isValidChannelSegment(childName)) return;
            if (channels.containsKey(id)) return;
            int maxOrder = channels.values().stream()
                    .filter(e -> parentId.equals(e.parentId()))
                    .mapToInt(ChannelEntry::sortOrder)
                    .max().orElse(-1);
            ChannelEntry child = new ChannelEntry(id, parent.owner(), false, "", "",
                    new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                    generateInviteCode(), false, new ArrayList<>(), parentId, maxOrder + 1,
                    true, "", 0, "", false, "");
            channels.put(id, child);
            // Main chat and subs cannot both be open, so the first sub becomes the default
            if (parent.mainChatEnabled()) {
                channels.put(parentId, withMainChatOff(parent, childName));
            }
            markChannelsDirty();
            broadcastSync();
            return;
        }
        if (!isValidChannelSegment(id.startsWith("#") ? id.substring(1) : id)) return;
        if (defaultSubChannel != null && defaultSubChannel.contains("/")) return;
        String ownerStr = ownerUuid != null ? ownerUuid.toString() : "";
        List<String> members = new ArrayList<>();
        List<String> admins = new ArrayList<>();
        if (ownerUuid != null) {
            members.add(ownerStr);
            admins.add(ownerStr);
        }
        int maxOrder = channels.values().stream()
                .filter(e -> e.parentId() == null || e.parentId().isEmpty())
                .mapToInt(ChannelEntry::sortOrder)
                .max().orElse(-1);
        ChannelEntry entry = new ChannelEntry(id, ownerStr, isPublic,
                description != null ? description : "", "",
                admins, new ArrayList<>(), new ArrayList<>(), members, generateInviteCode(), showInExplore, new ArrayList<>(), "", maxOrder + 1,
                mainChatEnabled, defaultSubChannel != null ? defaultSubChannel : "", slowModeSeconds, "", false, "");
        channels.put(id, entry);
        markChannelsDirty();
        broadcastSync();
    }

    /** Copy of a channel with main chat closed and its first sub as the default, if none is named. */
    private static ChannelEntry withMainChatOff(ChannelEntry e, String firstSub) {
        String defSub = e.defaultSubChannel() == null || e.defaultSubChannel().isEmpty()
                ? firstSub : e.defaultSubChannel();
        return new ChannelEntry(e.id(), e.owner(), e.isPublic(), e.description(), e.displayName(),
                new ArrayList<>(e.admins()), new ArrayList<>(e.mutedPlayers()),
                new ArrayList<>(e.invitedPlayers()), new ArrayList<>(e.members()), e.inviteCode(),
                e.showInExplore(), e.voiceRooms(), e.parentId(), e.sortOrder(), false, defSub,
                e.slowModeSeconds(), e.iconId(), e.readOnly(), e.pinnedMessageId());
    }

    public synchronized void updateChannelConfig(String channelId, boolean isPublic, String description, String displayName,
                                                  List<String> admins, List<String> mutedPlayers,
                                                  List<String> invitedPlayers, String inviteCode, UUID requester,
                                                  boolean showInExplore, boolean mainChatEnabled, String defaultSubChannel,
                                                  int slowModeSeconds, String iconId, boolean readOnly,
                                                  String pinnedMessageId, boolean operator) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null) return;
        if (defaultSubChannel != null && defaultSubChannel.contains("/")) return;
        String reqStr = requester.toString();
        if (!canEdit(channelId, reqStr, operator)) return;
        String newCode = (inviteCode != null && !inviteCode.isEmpty()) ? inviteCode : entry.inviteCode();
        boolean isSub = entry.parentId() != null && !entry.parentId().isEmpty();
        List<String> membersToStore = isSub
                ? new ArrayList<>(entry.members())
                : effectiveMembers(channelId);
        String newDefault = defaultSubChannel != null ? defaultSubChannel : entry.defaultSubChannel();
        // Empty iconId already means "unchanged", so clearing needs a marker of its own
        String newIcon;
        if (ICON_CLEAR.equals(iconId)) {
            newIcon = "";
        } else {
            newIcon = (iconId == null || iconId.isEmpty()) ? entry.iconId() : iconId;
        }
        ChannelEntry updated = new ChannelEntry(channelId, entry.owner(), isPublic, description, displayName,
                new ArrayList<>(admins), new ArrayList<>(mutedPlayers), new ArrayList<>(invitedPlayers),
                membersToStore, newCode, showInExplore, entry.voiceRooms(), entry.parentId(), entry.sortOrder(),
                mainChatEnabled, newDefault, Math.max(0, Math.min(3600, slowModeSeconds)), newIcon,
                readOnly, pinnedMessageId != null ? pinnedMessageId : entry.pinnedMessageId());
        channels.put(channelId, updated);
        markChannelsDirty();
        broadcastSync();
    }

    public synchronized boolean renameChannel(String channelId, String newName, UUID requester) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null) return false;
        if (entry.parentId() == null || entry.parentId().isEmpty()) return false;
        if (!isOwnerOrAdmin(channelId, requester.toString())) return false;
        String newSegment = newName.startsWith("#") ? newName.substring(1) : newName;
        if (!isValidChannelSegment(newSegment)) return false;
        String newId = entry.parentId() + "/" + newSegment;
        if (channels.containsKey(newId)) return false;
        String oldSegment = subNameOf(channelId);
        if (!oldSegment.equals(newSegment)) {
            ChannelEntry parent = channels.get(entry.parentId());
            if (parent != null && oldSegment.equals(parent.defaultSubChannel())) {
                ChannelEntry parentUpdated = new ChannelEntry(parent.id(), parent.owner(), parent.isPublic(),
                        parent.description(), parent.displayName(), new ArrayList<>(parent.admins()),
                        new ArrayList<>(parent.mutedPlayers()), new ArrayList<>(parent.invitedPlayers()),
                        new ArrayList<>(parent.members()), parent.inviteCode(), parent.showInExplore(),
                        parent.voiceRooms(), parent.parentId(), parent.sortOrder(),
                        parent.mainChatEnabled(), newSegment, parent.slowModeSeconds(), parent.iconId(), parent.readOnly(), parent.pinnedMessageId());
                channels.put(parent.id(), parentUpdated);
            }
        }
        rekeyChannelTree(channelId, newId, requester, null);
        return true;
    }

    /** Tree-view drag nesting: moves a channel and its whole subtree. */
    public synchronized boolean moveChannel(String channelId, String newParentId, UUID requester) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null || newParentId == null) return false;
        boolean toRoot = ServerboundChannelActionPayload.ROOT_PARENT.equals(newParentId);
        ChannelEntry newParent = toRoot ? null : channels.get(newParentId);
        if (!toRoot && newParent == null) return false;
        if (channelId.equals(newParentId)) return false;
        if (!toRoot && channelDepth(newParentId) > 1) return false; // parents limited to top-level or level-1
        String reqStr = requester != null ? requester.toString() : "";
        if (!isOwnerOrAdmin(channelId, reqStr)) return false;
        if (!toRoot && !isOwnerOrAdmin(newParentId, reqStr)) return false;
        // Only a descendant would loop the tree; moving a channel up to an ancestor is fine
        if (!toRoot && newParentId.startsWith(channelId + "/")) return false;
        String newSegment = subNameOf(channelId);
        if (newSegment.startsWith("#")) newSegment = newSegment.substring(1);
        if (!isValidChannelSegment(newSegment)) return false;
        String newId = toRoot ? "#" + newSegment : newParentId + "/" + newSegment;
        if (channels.containsKey(newId)) return false;
        String orderParent = toRoot ? "" : newParentId;
        int newOrder = channels.values().stream()
                .filter(e -> orderParent.equals(e.parentId() == null ? "" : e.parentId()))
                .mapToInt(ChannelEntry::sortOrder)
                .max().orElse(-1) + 1;
        rekeyChannelTree(channelId, newId, requester, toRoot ? "" : newParentId, newOrder);
        return true;
    }

    /** Re-keys a channel + subtree (ids and message history) and broadcasts sync. */
    private void rekeyChannelTree(String oldId, String newId, UUID requester, String newParentId) {
        rekeyChannelTree(oldId, newId, requester, newParentId, null);
    }

    private void rekeyChannelTree(String oldId, String newId, UUID requester, String newParentId, Integer newSortOrder) {
        ChannelEntry entry = channels.get(oldId);
        if (entry == null) return;
        String effectiveParent = newParentId != null ? newParentId : entry.parentId();
        int sortOrder = newSortOrder != null ? newSortOrder : entry.sortOrder();
        ChannelEntry renamed = new ChannelEntry(newId, entry.owner(), entry.isPublic(), entry.description(),
                entry.displayName(), new ArrayList<>(entry.admins()), new ArrayList<>(entry.mutedPlayers()),
                new ArrayList<>(entry.invitedPlayers()), new ArrayList<>(entry.members()), entry.inviteCode(),
                entry.showInExplore(), entry.voiceRooms(), effectiveParent, sortOrder, entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId());
        channels.remove(oldId);
        channels.put(newId, renamed);
        Map<String, String> oldToNew = new HashMap<>();
        oldToNew.put(oldId, newId);
        String oldPrefix = oldId + "/";
        String newPrefix = newId + "/";
        for (ChannelEntry sub : channels.values().toArray(new ChannelEntry[0])) {
            if (sub.id().startsWith(oldPrefix)) {
                String childNewId = newPrefix + sub.id().substring(oldPrefix.length());
                ChannelEntry childUpdated = new ChannelEntry(childNewId, sub.owner(), sub.isPublic(), sub.description(),
                        sub.displayName(), new ArrayList<>(sub.admins()), new ArrayList<>(sub.mutedPlayers()),
                        new ArrayList<>(sub.invitedPlayers()), new ArrayList<>(sub.members()), sub.inviteCode(),
                        sub.showInExplore(), sub.voiceRooms(), subParentOf(childNewId), sub.sortOrder(), sub.mainChatEnabled(), sub.defaultSubChannel(), sub.slowModeSeconds(), sub.iconId(), sub.readOnly(), sub.pinnedMessageId());
                channels.remove(sub.id());
                channels.put(childNewId, childUpdated);
                oldToNew.put(sub.id(), childNewId);
            }
        }
        rekeyMessageHistory(oldToNew);
        markChannelsDirty();
        broadcastSync();
        for (Map.Entry<String, String> en : oldToNew.entrySet()) {
            cn.sarskin.ChatSphere.network.ClientboundChannelRenamedPayload renamedPayload =
                    new cn.sarskin.ChatSphere.network.ClientboundChannelRenamedPayload(en.getKey(), en.getValue());
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                PacketSender.toPlayer(p, cn.sarskin.ChatSphere.network.ClientboundChannelRenamedPayload.ID, renamedPayload.toBuf());
            }
        }
    }

    private void rekeyMessageHistory(Map<String, String> oldToNew) {
        synchronized (messageHistory) {
            for (int i = 0; i < messageHistory.size(); i++) {
                StoredMessage m = messageHistory.get(i);
                String mapped = oldToNew.get(m.conversationId());
                if (mapped != null) {
                    messageHistory.set(i, new StoredMessage(m.senderName(), m.senderUuid(), m.content(),
                            m.timestamp(), mapped, m.conversationType(), m.replyContent(), m.replySender(), m.itemNbt(),
                            m.messageId(), m.isInput()));
                }
            }
        }
        markMessagesDirty();
    }

    public synchronized boolean reorderChannels(List<String> orderedIds, UUID requester) {
        if (orderedIds == null || orderedIds.isEmpty()) return false;
        String groupParent = orderedIds.get(0).contains("/")
                ? subParentOf(orderedIds.get(0)) : "";
        String reqStr = requester != null ? requester.toString() : "";
        boolean hasPermission = false;
        for (int i = 0; i < orderedIds.size(); i++) {
            ChannelEntry e = channels.get(orderedIds.get(i));
            if (e == null) return false;
            String expected = groupParent;
            String actual = e.parentId() == null ? "" : e.parentId();
            if (!expected.equals(actual)) return false;
            if (isOwnerOrAdmin(orderedIds.get(i), reqStr)) hasPermission = true;
        }
        if (!hasPermission) return false;
        int base = Integer.MAX_VALUE;
        for (String id : orderedIds) {
            ChannelEntry e = channels.get(id);
            if (e != null) base = Math.min(base, e.sortOrder());
        }
        if (base == Integer.MAX_VALUE) return false;
        for (int i = 0; i < orderedIds.size(); i++) {
            ChannelEntry e = channels.get(orderedIds.get(i));
            ChannelEntry updated = new ChannelEntry(e.id(), e.owner(), e.isPublic(), e.description(),
                    e.displayName(), new ArrayList<>(e.admins()), new ArrayList<>(e.mutedPlayers()),
                    new ArrayList<>(e.invitedPlayers()), new ArrayList<>(e.members()), e.inviteCode(),
                    e.showInExplore(), e.voiceRooms(), e.parentId(), base + i, e.mainChatEnabled(), e.defaultSubChannel(), e.slowModeSeconds(), e.iconId(), e.readOnly(), e.pinnedMessageId());
            channels.put(e.id(), updated);
        }
        markChannelsDirty();
        broadcastSync();
        return true;
    }

    public synchronized boolean removeChannel(String channelId, UUID requester) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null) return false;
        // The default channel is permanent; nothing may delete it
        if (DEFAULT_CHANNEL_ID.equals(channelId)) return false;
        String reqStr = requester != null ? requester.toString() : "";
        boolean isSub = entry.parentId() != null && !entry.parentId().isEmpty();
        if (isSub) {
            if (!isOwnerOrAdmin(channelId, reqStr)) return false;
        } else {
            if (!entry.owner().equals(reqStr)) return false;
        }
        List<String> cascade = new ArrayList<>();
        String prefix = channelId + "/";
        for (ChannelEntry e : channels.values()) {
            if (e.id().startsWith(prefix) || e.id().equals(channelId)) cascade.add(e.id());
        }
        for (String id : cascade) channels.remove(id);
        // A deleted name is free again, so its history goes too or a new channel would reopen it
        purgeConversations(cascade);
        compactSortOrders();
        markChannelsDirty();
        broadcastSync();
        return true;
    }

    /** Drops every stored message of the given conversations. */
    private void purgeConversations(List<String> conversationIds) {
        if (conversationIds.isEmpty()) return;
        boolean changed = false;
        synchronized (messageHistory) {
            changed |= messageHistory.removeIf(m -> conversationIds.contains(m.conversationId()));
        }
        synchronized (commandHistory) {
            changed |= commandHistory.removeIf(m -> conversationIds.contains(m.conversationId()));
        }
        if (changed) markMessagesDirty();
    }

    /** Auto-join the default channel on login so existing players see the newcomer. */
    public void onPlayerJoined(ServerPlayer sp) {
        if (ModServerConfig.CONFIG.syncDefaultChannel.get()) {
            addMemberToChannel(DEFAULT_CHANNEL_ID, sp.getUUID().toString());
        }
        scheduleVoiceRebuild(sp);
    }

    /** Groups die with the server while member lists persist, and voice is not connected yet at login, so this waits. */
    private void scheduleVoiceRebuild(ServerPlayer sp) {
        java.util.UUID uuid = sp.getUUID();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            for (int attempt = 0; attempt < 10; attempt++) {
                try { Thread.sleep(2000L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                if (rebuildVoiceRoomsFor(uuid)) return;
            }
            LOGGER.warn("Voice rebuild gave up for {}: no voice connection after 20s", uuid);
        });
    }

    /** Re-creates the groups a returning player was in. Returns false while voice is not up yet. */
    private boolean rebuildVoiceRoomsFor(java.util.UUID uuid) {
        String puid = uuid.toString();
        List<String[]> pending = new ArrayList<>();
        boolean healed = false;
        synchronized (this) {
            for (ChannelEntry entry : channels.values()) {
                for (VoiceRoom vr : entry.voiceRooms()) {
                    if (vr.members.contains(puid)) pending.add(new String[] { entry.id(), vr.name });
                }
            }
            // Saves from before the one-room rule can list a player in several rooms; SVC holds one group, so keep the last
            if (pending.size() > 1) {
                String[] keep = pending.get(pending.size() - 1);
                detachFromOtherVoiceRooms(puid, keep[0], keep[1]);
                pending.clear();
                pending.add(keep);
                healed = true;
                LOGGER.warn("Voice rebuild: {} was recorded in several rooms, kept {}/{}", puid, keep[0], keep[1]);
            }
        }
        if (healed) {
            markChannelsDirty();
            broadcastSync();
        }
        if (pending.isEmpty()) return true;
        boolean anyConnected = false;
        for (String[] p : pending) {
            if (cn.sarskin.ChatSphere.client.voice.VoiceIntegration.isVoiceConnected(uuid)) {
                anyConnected = true;
                if (!cn.sarskin.ChatSphere.client.voice.VoiceIntegration.isInSvcGroup(p[0], p[1], uuid)) {
                    LOGGER.info("Voice rebuild: re-creating group for {} in {}/{}", puid, p[0], p[1]);
                    cn.sarskin.ChatSphere.client.voice.VoiceIntegration.joinVoiceRoom(p[0], p[1], uuid);
                }
            }
        }
        return anyConnected;
    }

    public void sendToPlayer(ServerPlayer player) {
        List<ChannelEntry> list = sortedChannels().stream()
                .filter(e -> effectiveMembers(e.id()).contains(player.getUUID().toString())
                    || (ModServerConfig.CONFIG.syncDefaultChannel.get() && DEFAULT_CHANNEL_ID.equals(e.id())))
                .collect(Collectors.toList());
        if (!list.isEmpty()) {
            collectOnlinePlayerNames();
            Map<String, String> kp = getKnownPlayers();
            PacketSender.toPlayer(player, ClientboundChannelSyncPayload.ID, new ClientboundChannelSyncPayload(list, kp).toBuf());
        }
    }

    public void sendMessagesToPlayer(ServerPlayer player) {
        List<StoredMessage> snapshot;
        List<StoredMessage> commandSnapshot;
        synchronized (messageHistory) {
            snapshot = new ArrayList<>(messageHistory);
        }
        synchronized (commandHistory) {
            commandSnapshot = new ArrayList<>(commandHistory);
        }
        // Filter outside the history lock (avoids lock-order inversion).
        List<StoredMessage> msgs = new ArrayList<>();
        String playerUuid = player.getUUID().toString();
        for (StoredMessage m : snapshot) {
            // Console entries live in commandHistory.
            if ("COMMAND".equals(m.conversationType())) {
                continue;
            } else if ("PRIVATE".equals(m.conversationType())) {
                String convId = m.conversationId();
                boolean isForPlayer = m.senderUuid().toString().equals(playerUuid);
                if (!isForPlayer) {
                    if (convId != null && convId.contains(":")) {
                        isForPlayer = convId.startsWith(playerUuid + ":") || convId.endsWith(":" + playerUuid);
                    } else {
                        isForPlayer = convId != null && convId.equals(playerUuid);
                    }
                }
                if (!isForPlayer) continue;
            } else if ("CHANNEL".equals(m.conversationType())) {
                if (!ModServerConfig.CONFIG.channelHistoryEnabled.get()) {
                    continue;
                }
                if (!effectiveMembers(m.conversationId()).contains(playerUuid)) {
                    continue;
                }
            }
            msgs.add(m);
        }
        // Console history is per-player: only the owner's entries sync; legacy NIL entries never redistribute.
        for (StoredMessage m : commandSnapshot) {
            UUID suid = m.senderUuid();
            if (suid != null && !suid.equals(Util.NIL_UUID) && suid.toString().equals(playerUuid)) {
                msgs.add(m);
            }
        }
        if (msgs.isEmpty()) return;
        PacketSender.toPlayer(player, ClientboundMessageSyncPayload.ID, new ClientboundMessageSyncPayload(msgs).toBuf());
    }

    /** Sends one channel's history to a player who just joined it. */
    public void sendChannelHistoryToPlayer(ServerPlayer player, String channelId) {
        if (!ModServerConfig.CONFIG.inviteHistoryEnabled.get()) return;
        if (!ModServerConfig.CONFIG.channelHistoryEnabled.get()) return;
        if (channelId == null || channelId.isEmpty()) return;
        String playerUuid = player.getUUID().toString();
        if (!effectiveMembers(channelId).contains(playerUuid)) return;
        List<StoredMessage> snapshot;
        synchronized (messageHistory) {
            snapshot = new ArrayList<>(messageHistory);
        }
        List<StoredMessage> msgs = new ArrayList<>();
        for (StoredMessage m : snapshot) {
            if ("CHANNEL".equals(m.conversationType()) && channelId.equals(m.conversationId())) {
                msgs.add(m);
            }
        }
        if (msgs.isEmpty()) return;
        PacketSender.toPlayer(player, ClientboundMessageSyncPayload.ID, new ClientboundMessageSyncPayload(msgs).toBuf());
    }

    public void sendChannelHistoryToOnlinePlayer(String channelId, String playerUuid) {
        if (!ModServerConfig.CONFIG.inviteHistoryEnabled.get()) return;
        UUID uuid;
        try {
            uuid = UUID.fromString(playerUuid);
        } catch (IllegalArgumentException e) {
            return;
        }
        ServerPlayer target = server.getPlayerList().getPlayer(uuid);
        if (target != null) sendChannelHistoryToPlayer(target, channelId);
    }

    /** Effective channel behind an invite code, or null when the code matches nothing. */
    public synchronized String channelIdForInviteCode(String inviteCode) {
        if (inviteCode == null || inviteCode.isEmpty()) return null;
        for (ChannelEntry entry : channels.values()) {
            if (entry.inviteCode().equalsIgnoreCase(inviteCode)) {
                ChannelEntry target = resolveTarget(entry.id());
                return target != null ? target.id() : null;
            }
        }
        return null;
    }

    public synchronized String joinByCode(String inviteCode, UUID playerUuid) {
        for (ChannelEntry entry : channels.values()) {
            if (entry.inviteCode().equalsIgnoreCase(inviteCode)) {
                ChannelEntry target = resolveTarget(entry.id());
                if (target == null) return "not_found";
                String puid = playerUuid.toString();
                if (target.members().contains(puid)) return "already_member";
                List<String> newMembers = new ArrayList<>(target.members());
                newMembers.add(puid);
                ChannelEntry updated = new ChannelEntry(target.id(), target.owner(), target.isPublic(),
                        target.description(), target.displayName(),
                        new ArrayList<>(target.admins()), new ArrayList<>(target.mutedPlayers()),
                        new ArrayList<>(target.invitedPlayers()), newMembers, target.inviteCode(), target.showInExplore(), target.voiceRooms(),
                        target.parentId(), target.sortOrder(), target.mainChatEnabled(), target.defaultSubChannel(), target.slowModeSeconds(), target.iconId(), target.readOnly(), target.pinnedMessageId());
                channels.put(target.id(), updated);
                markChannelsDirty();
                broadcastSync();
                return "success";
            }
        }
        return "not_found";
    }

    public StoredMessage addChatMessage(String senderName, UUID senderUuid, String content,
                                 String conversationId, String conversationType,
                                 String replyContent, String replySender,
                                 String itemNbt) {
        return addChatMessage(senderName, senderUuid, content, conversationId, conversationType,
                replyContent, replySender, itemNbt, false);
    }


    public StoredMessage addChatMessage(String senderName, UUID senderUuid, String content,
                                 String conversationId, String conversationType,
                                 String replyContent, String replySender,
                                 String itemNbt, boolean isInput) {
        return addChatMessage(senderName, senderUuid, content, conversationId, conversationType,
                replyContent, replySender, itemNbt, isInput, true);
    }

    /** relayToDiscord=false for messages the bridge injected, so they don't bounce back. */
    public StoredMessage addChatMessage(String senderName, UUID senderUuid, String content,
                                 String conversationId, String conversationType,
                                 String replyContent, String replySender,
                                 String itemNbt, boolean isInput, boolean relayToDiscord) {
        if (senderUuid != null && !senderUuid.equals(Util.NIL_UUID) && senderName != null && !senderName.isEmpty()) {
            learnPlayerName(senderUuid.toString(), senderName);
        }
        StoredMessage msg = new StoredMessage(senderName, senderUuid, content, System.currentTimeMillis(),
                conversationId, conversationType, replyContent, replySender, itemNbt,
                UUID.randomUUID(), isInput);
        // Console entries are capped separately from chat history.
        if ("COMMAND".equals(conversationType)) {
            synchronized (commandHistory) {
                commandHistory.add(msg);
                trimTo(commandHistory, ModServerConfig.CONFIG.maxCommandMessages.get());
            }
        } else {
            synchronized (messageHistory) {
                messageHistory.add(msg);
                trimTo(messageHistory, ModServerConfig.CONFIG.maxChatHistory.get());
            }
        }
        markMessagesDirty();
        if (relayToDiscord) DiscordBridge.getInstance(server).onChannelMessage(msg);
        return msg;
    }

    /** Keeps the newest entries; callers hold the list lock. */
    private static void trimTo(List<StoredMessage> list, int cap) {
        while (list.size() > cap) {
            list.remove(0);
        }
    }

    /** True if any stored message has this exact content. */
    public boolean hasMessageContent(String content) {
        if (content == null) return false;
        synchronized (messageHistory) {
            for (StoredMessage m : messageHistory) {
                if (content.equals(m.content())) return true;
            }
        }
        synchronized (commandHistory) {
            for (StoredMessage m : commandHistory) {
                if (content.equals(m.content())) return true;
            }
        }
        return false;
    }

    /** Pushes a stored message to every online member of its channel. */
    public void relayToOnlineMembers(StoredMessage msg) {
        if (msg == null || msg.conversationId() == null) return;
        List<String> recipients = effectiveMembers(msg.conversationId());
        if (recipients.isEmpty()) return;
        ClientboundChatPayload relay = new ClientboundChatPayload(
                new ClientboundChatPayload.StoredMessage(msg.senderName(), msg.senderUuid(), msg.content(),
                        msg.timestamp(), msg.conversationId(), msg.conversationType(), msg.replyContent(),
                        msg.replySender(), msg.itemNbt(), msg.messageId(), msg.isInput()));
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (recipients.contains(other.getUUID().toString())) {
                PacketSender.toPlayer(other, ClientboundChatPayload.ID, relay.toBuf());
            }
        }
    }

    public synchronized void addMemberToChannel(String channelId, String playerUuid) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null) return;
        if (!entry.isPublic() && !entry.members().contains(playerUuid)
                && !entry.invitedPlayers().contains(playerUuid)
                && !isOwnerOrAdmin(channelId, playerUuid)) {
            return;
        }
        List<String> newMembers = new ArrayList<>(entry.members());
        if (!newMembers.contains(playerUuid)) {
            newMembers.add(playerUuid);
            ChannelEntry updated = new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                    entry.description(), entry.displayName(),
                    new ArrayList<>(entry.admins()), new ArrayList<>(entry.mutedPlayers()),
                    new ArrayList<>(entry.invitedPlayers()), newMembers, entry.inviteCode(), entry.showInExplore(),
                    entry.voiceRooms(), entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId());
            channels.put(entry.id(), updated);
            markChannelsDirty();
            broadcastSync();
        }
    }

    public synchronized void createVoiceRoom(String channelId, String roomName, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null) return;
        String reqStr = requester.toString();
        // Any member may open a room; only deleting someone else's stays an admin action
        if (!effectiveMembers(channelId).contains(reqStr)) return;
        String finalName = roomName.trim();
        if (finalName.isEmpty() || finalName.length() > 32) return;
        List<VoiceRoom> rooms = new ArrayList<>(entry.voiceRooms());
        for (VoiceRoom vr : rooms) {
            if (vr.name.equals(finalName)) return;
        }
        // Creator lands in the new room, so drop them from any previous one first
        detachFromOtherVoiceRooms(reqStr, channelId, finalName);
        List<String> firstMembers = new ArrayList<>();
        firstMembers.add(reqStr);
        rooms.add(new VoiceRoom(finalName, firstMembers));
        channels.put(entry.id(), withRooms(entry, rooms));
        markChannelsDirty();
        broadcastSync();
        cn.sarskin.ChatSphere.client.voice.VoiceIntegration.joinVoiceRoom(channelId, finalName, requester);
    }

    public synchronized void deleteVoiceRoom(String channelId, String roomName, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null) return;
        String reqStr = requester.toString();
        if (!isOwnerOrAdmin(channelId, reqStr)) return;
        List<VoiceRoom> rooms = new ArrayList<>(entry.voiceRooms());
        VoiceRoom removed = null;
        for (VoiceRoom vr : rooms) {
            if (vr.name.equals(roomName)) { removed = vr; break; }
        }
        rooms.removeIf(vr -> vr.name.equals(roomName));
        ChannelEntry updated = new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(),
                new ArrayList<>(entry.admins()), new ArrayList<>(entry.mutedPlayers()),
                new ArrayList<>(entry.invitedPlayers()), new ArrayList<>(entry.members()),
                entry.inviteCode(), entry.showInExplore(), rooms, entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId());
        channels.put(entry.id(), updated);
        markChannelsDirty();
        broadcastSync();
        // Deleting the room only dropped the config, so everyone still sat in the voice group
        if (removed != null) {
            for (String member : new ArrayList<>(removed.members)) {
                try {
                    cn.sarskin.ChatSphere.client.voice.VoiceIntegration.leaveVoiceRoom(
                            entry.id(), roomName, UUID.fromString(member));
                } catch (IllegalArgumentException ignored) {
                    // a malformed uuid in the member list is not a reason to skip the others
                }
            }
        }
    }

    public synchronized void joinVoiceRoom(String channelId, String roomName, UUID playerUuid) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null || playerUuid == null) return;
        String puid = playerUuid.toString();
        if (!effectiveMembers(channelId).contains(puid)) return;
        List<VoiceRoom> rooms = new ArrayList<>(entry.voiceRooms());
        boolean found = false;
        for (int i = 0; i < rooms.size(); i++) {
            VoiceRoom vr = rooms.get(i);
            boolean target = vr.name.equals(roomName);
            if (target) found = true;
            // Target gains the player, every other room loses it; one pass also fixes a player already listed twice
            List<String> newMembers = new ArrayList<>(vr.members);
            newMembers.remove(puid);
            if (target) newMembers.add(puid);
            if (!newMembers.equals(vr.members)) rooms.set(i, new VoiceRoom(vr.name, newMembers));
        }
        if (!found) {
            LOGGER.warn("Voice join: room {} does not exist in channel {}", roomName, channelId);
            return;
        }
        // Across channels too: a second room would replace the first group while both lists claimed the player
        detachFromOtherVoiceRooms(puid, channelId, roomName);
        ChannelEntry updated = new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(),
                new ArrayList<>(entry.admins()), new ArrayList<>(entry.mutedPlayers()),
                new ArrayList<>(entry.invitedPlayers()), new ArrayList<>(entry.members()),
                entry.inviteCode(), entry.showInExplore(), rooms, entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId());
        channels.put(entry.id(), updated);
        markChannelsDirty();
        broadcastSync();
        cn.sarskin.ChatSphere.client.voice.VoiceIntegration.joinVoiceRoom(channelId, roomName, playerUuid);
    }

    /** Copies an entry with a replaced voice-room list, so callers skip the long constructor. */
    private static ChannelEntry withRooms(ChannelEntry e, List<VoiceRoom> rooms) {
        return new ChannelEntry(e.id(), e.owner(), e.isPublic(), e.description(), e.displayName(),
                new ArrayList<>(e.admins()), new ArrayList<>(e.mutedPlayers()), new ArrayList<>(e.invitedPlayers()),
                new ArrayList<>(e.members()), e.inviteCode(), e.showInExplore(), rooms, e.parentId(),
                e.sortOrder(), e.mainChatEnabled(), e.defaultSubChannel(), e.slowModeSeconds(), e.iconId(), e.readOnly(), e.pinnedMessageId());
    }

    /** SVC holds one group per connection, so two memberships meant a double listing and one leave silenced the other. */
    private void detachFromOtherVoiceRooms(String puid, String keepChannelId, String keepRoomName) {
        for (ChannelEntry e : new ArrayList<>(channels.values())) {
            List<VoiceRoom> rooms = new ArrayList<>(e.voiceRooms());
            boolean changed = false;
            for (int i = 0; i < rooms.size(); i++) {
                VoiceRoom vr = rooms.get(i);
                if (!vr.members().contains(puid)) continue;
                if (e.id().equals(keepChannelId) && vr.name().equals(keepRoomName)) continue;
                List<String> left = new ArrayList<>(vr.members());
                left.remove(puid);
                rooms.set(i, new VoiceRoom(vr.name(), left));
                changed = true;
            }
            if (changed) channels.put(e.id(), withRooms(e, rooms));
        }
    }

    public synchronized void leaveVoiceRoom(String channelId, String roomName, UUID playerUuid) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null || playerUuid == null) return;
        String puid = playerUuid.toString();
        List<VoiceRoom> rooms = new ArrayList<>(entry.voiceRooms());
        boolean wasMember = false;
        for (int i = 0; i < rooms.size(); i++) {
            VoiceRoom vr = rooms.get(i);
            if (vr.name.equals(roomName) && vr.members.contains(puid)) {
                wasMember = true;
                List<String> newMembers = new ArrayList<>(vr.members);
                newMembers.remove(puid);
                rooms.set(i, new VoiceRoom(vr.name, newMembers));
            }
        }
        if (wasMember) {
            ChannelEntry updated = new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                    entry.description(), entry.displayName(),
                    new ArrayList<>(entry.admins()), new ArrayList<>(entry.mutedPlayers()),
                    new ArrayList<>(entry.invitedPlayers()), new ArrayList<>(entry.members()),
                    entry.inviteCode(), entry.showInExplore(), rooms, entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId());
            channels.put(entry.id(), updated);
            markChannelsDirty();
            broadcastSync();
        }
        // SVC group is keyed by room name, so leave it even when the member list is out of sync
        cn.sarskin.ChatSphere.client.voice.VoiceIntegration.leaveVoiceRoom(channelId, roomName, playerUuid);
    }

    public synchronized void toggleMute(String channelId, String targetSpec, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null) return;
        String reqStr = requester.toString();
        if (!isOwnerOrAdmin(channelId, reqStr)) return;
        // targetSpec is "uuid" (permanent) or "uuid:untilMillis" (timed mute)
        String uuid = targetSpec;
        int colon = targetSpec.indexOf(':');
        if (colon > 0) uuid = targetSpec.substring(0, colon);
        List<String> newMuted = new ArrayList<>();
        boolean had = false;
        for (String e : entry.mutedPlayers()) {
            if (e.equals(uuid) || e.startsWith(uuid + ":")) had = true;
            else newMuted.add(e);
        }
        if (!had) newMuted.add(targetSpec);
        channels.put(entry.id(), new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(),
                new ArrayList<>(entry.admins()), newMuted,
                new ArrayList<>(entry.invitedPlayers()),
                new ArrayList<>(entry.members()), entry.inviteCode(), entry.showInExplore(), entry.voiceRooms(), entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId()));
        markChannelsDirty();
        broadcastSync();
    }

    public synchronized void toggleAdmin(String channelId, String targetUuid, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null) return;
        String reqStr = requester.toString();
        if (!entry.owner().equals(reqStr)) return;
        if (entry.owner().equals(targetUuid)) return;
        List<String> newAdmins = new ArrayList<>(entry.admins());
        if (newAdmins.contains(targetUuid)) newAdmins.remove(targetUuid);
        else newAdmins.add(targetUuid);
        channels.put(entry.id(), new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(), newAdmins,
                new ArrayList<>(entry.mutedPlayers()),
                new ArrayList<>(entry.invitedPlayers()),
                new ArrayList<>(entry.members()), entry.inviteCode(), entry.showInExplore(), entry.voiceRooms(), entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId()));
        markChannelsDirty();
        broadcastSync();
    }

    public synchronized void toggleInvite(String channelId, String targetUuid, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null) return;
        List<String> newInvited = new ArrayList<>(entry.invitedPlayers());
        if (newInvited.contains(targetUuid)) newInvited.remove(targetUuid);
        else newInvited.add(targetUuid);
        channels.put(entry.id(), new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(),
                new ArrayList<>(entry.admins()),
                new ArrayList<>(entry.mutedPlayers()), newInvited,
                new ArrayList<>(entry.members()), entry.inviteCode(), entry.showInExplore(), entry.voiceRooms(), entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId()));
        markChannelsDirty();
        broadcastSync();
    }

    public synchronized void kickMember(String channelId, String targetUuid, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null || requester == null) return;
        String reqStr = requester.toString();
        if (reqStr.equals(targetUuid)) return;
        if (!entry.owner().equals(reqStr) && !entry.admins().contains(reqStr)) return;
        if (!entry.owner().equals(reqStr) && entry.owner().equals(targetUuid)) return;
        if (!entry.owner().equals(reqStr) && !entry.owner().equals(targetUuid) && entry.admins().contains(targetUuid)) return;
        if (!entry.members().contains(targetUuid)) return;
        List<String> newMembers = new ArrayList<>(entry.members());
        newMembers.remove(targetUuid);
        List<String> newAdmins = new ArrayList<>(entry.admins());
        newAdmins.remove(targetUuid);
        List<String> newMuted = new ArrayList<>(entry.mutedPlayers());
        newMuted.remove(targetUuid);
        channels.put(entry.id(), new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(), newAdmins, newMuted,
                new ArrayList<>(entry.invitedPlayers()), newMembers, entry.inviteCode(), entry.showInExplore(), entry.voiceRooms(), entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId()));
        markChannelsDirty();
        broadcastSync();
    }

    public synchronized void leaveChannel(String channelId, UUID requester) {
        ChannelEntry entry = resolveTarget(channelId);
        if (entry == null || requester == null) return;
        // The default channel is the fallback for everyone, so nobody may leave it
        if (DEFAULT_CHANNEL_ID.equals(entry.id())) return;
        String reqStr = requester.toString();
        if (entry.owner().equals(reqStr)) return;
        List<String> newMembers = new ArrayList<>(entry.members());
        if (!newMembers.remove(reqStr)) return;
        List<String> newAdmins = new ArrayList<>(entry.admins());
        newAdmins.remove(reqStr);
        channels.put(entry.id(), new ChannelEntry(entry.id(), entry.owner(), entry.isPublic(),
                entry.description(), entry.displayName(), newAdmins,
                new ArrayList<>(entry.mutedPlayers()),
                new ArrayList<>(entry.invitedPlayers()), newMembers, entry.inviteCode(), entry.showInExplore(), entry.voiceRooms(), entry.parentId(), entry.sortOrder(), entry.mainChatEnabled(), entry.defaultSubChannel(), entry.slowModeSeconds(), entry.iconId(), entry.readOnly(), entry.pinnedMessageId()));
        markChannelsDirty();
        broadcastSync();
    }

    // Removes only rows that repeat an input row's exact text.
    private static void dropInputEchoes(List<StoredMessage> list) {
        java.util.Set<String> inputs = new java.util.HashSet<>();
        for (StoredMessage m : list) {
            if (m.isInput()) inputs.add(m.senderUuid() + "\0" + m.content());
        }
        list.removeIf(m -> !m.isInput() && inputs.contains(m.senderUuid() + "\0" + m.content()));
    }

    public void addCommandMessage(String senderName, UUID senderUuid, String commandText, boolean isInput) {
        if (commandText.isEmpty()) return;
        if (!isInput) {
            synchronized (commandHistory) {
                long now = System.currentTimeMillis();
                for (StoredMessage m : commandHistory) {
                    if (!m.isInput()) continue;
                    if (!java.util.Objects.equals(m.senderUuid(), senderUuid)) continue;
                    if (!commandText.equals(m.content())) continue;
                    if (now - m.timestamp() <= 5000) return;
                }
            }
        }
        addChatMessage(senderName, senderUuid, commandText,
                "__commands__",
                "COMMAND", "", "", "", isInput);
    }

    public List<StoredMessage> getRecentMessages(int count) {
        synchronized (messageHistory) {
            if (messageHistory.isEmpty()) return List.of();
            int from = Math.max(0, messageHistory.size() - count);
            return List.copyOf(messageHistory.subList(from, messageHistory.size()));
        }
    }

    private synchronized void collectOnlinePlayerNames() {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            knownPlayers.putIfAbsent(p.getUUID().toString(), p.getName().getString());
        }
    }

    private void broadcastSync() {
        collectOnlinePlayerNames();
        Map<String, String> kp = getKnownPlayers();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            List<ChannelEntry> playerChannels = sortedChannels().stream()
                    .filter(e -> effectiveMembers(e.id()).contains(p.getUUID().toString())
                            || (ModServerConfig.CONFIG.syncDefaultChannel.get() && DEFAULT_CHANNEL_ID.equals(e.id())))
                    .collect(Collectors.toList());
            PacketSender.toPlayer(p, ClientboundChannelSyncPayload.ID, new ClientboundChannelSyncPayload(playerChannels, kp).toBuf());
        }
    }

    private Path getDataPath() {
        return ModStoragePaths.getServerDataDir().resolve("channels.json");
    }

    private Path getMessagesPath() {
        return ModStoragePaths.getServerDataDir().resolve("messages.json");
    }

    /** Remaining slow-mode cooldown (ms); 0 = allowed now. */
    public synchronized long slowModeRemainingMillis(String channelId, String playerUuid) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null || entry.slowModeSeconds() <= 0) return 0;
        String key = channelId + "|" + playerUuid;
        Long last = slowModeLastSent.get(key);
        if (last == null) return 0;
        long elapsed = System.currentTimeMillis() - last;
        if (elapsed >= entry.slowModeSeconds() * 1000L) {
            slowModeLastSent.remove(key);
            return 0;
        }
        return entry.slowModeSeconds() * 1000L - elapsed;
    }

    /** True when this ping is the first in a while, which bounds relay traffic. */
    public synchronized boolean acceptTyping(String conversationId, String playerUuid) {
        if (conversationId == null || playerUuid == null) return false;
        String key = conversationId + "|" + playerUuid;
        long now = System.currentTimeMillis();
        Long last = typingLastSent.get(key);
        if (last != null && now - last < 1500L) return false;
        typingLastSent.put(key, now);
        if (typingLastSent.size() > 4096) {
            typingLastSent.entrySet().removeIf(e -> now - e.getValue() > 60_000L);
        }
        return true;
    }

    public synchronized void recordSlowModeMessage(String channelId, String playerUuid) {
        ChannelEntry entry = channels.get(channelId);
        if (entry == null || entry.slowModeSeconds() <= 0 || playerUuid == null) return;
        slowModeLastSent.put(channelId + "|" + playerUuid, System.currentTimeMillis());
        if (slowModeLastSent.size() > 4096) {
            long cutoff = System.currentTimeMillis() - 3600_000L;
            slowModeLastSent.entrySet().removeIf(e -> e.getValue() < cutoff);
        }
    }

    public synchronized void load() {
        if (loaded) return;
        loaded = true;
        Path path = getDataPath();
        if (!Files.exists(path)) {
            channels.clear();
            channels.put(DEFAULT_CHANNEL_ID, new ChannelEntry(DEFAULT_CHANNEL_ID, "", true, "", "",
                    List.of(), List.of(), List.of(), List.of(), generateInviteCode(), true, List.of(), "", 0,
                    true, "", 0, "", false, ""));
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonObject obj = GSON.fromJson(reader, JsonObject.class);
            if (obj == null) return;
            Map<String, ChannelEntry> loadedChannels = new LinkedHashMap<>();
            if (obj.has("channels")) {
                JsonArray arr = obj.getAsJsonArray("channels");
                int defaultOrder = 0;
                for (var el : arr) {
                    JsonObject c = el.getAsJsonObject();
                    ChannelEntry entry = new ChannelEntry(
                            c.get("id").getAsString(),
                            c.get("owner").getAsString(),
                            c.get("isPublic").getAsBoolean(),
                            c.has("description") ? c.get("description").getAsString() : "",
                            c.has("displayName") ? c.get("displayName").getAsString() : "",
                            readStringList(c, "admins"),
                            readStringList(c, "mutedPlayers"),
                            readStringList(c, "invitedPlayers"),
                            readStringList(c, "members"),
                            c.has("inviteCode") ? c.get("inviteCode").getAsString() : generateInviteCode(),
                            !c.has("showInExplore") || c.get("showInExplore").getAsBoolean(),
                            readVoiceRooms(c),
                            c.has("parentId") ? c.get("parentId").getAsString() : "",
                            c.has("sortOrder") ? c.get("sortOrder").getAsInt() : defaultOrder,
                            !c.has("mainChatEnabled") || c.get("mainChatEnabled").getAsBoolean(),
                            c.has("defaultSubChannel") ? c.get("defaultSubChannel").getAsString() : "",
                            c.has("slowModeSeconds") ? c.get("slowModeSeconds").getAsInt() : 0,
                            c.has("iconId") ? c.get("iconId").getAsString() : "",
                            c.has("readOnly") && c.get("readOnly").getAsBoolean(),
                            c.has("pinnedMessageId") ? c.get("pinnedMessageId").getAsString() : ""
                    );
                    loadedChannels.put(entry.id(), entry);
                    defaultOrder++;
                }
            }
            Map<String, String> loadedKnownPlayers = new LinkedHashMap<>();
            if (obj.has("knownPlayers")) {
                JsonObject kpObj = obj.getAsJsonObject("knownPlayers");
                for (String key : kpObj.keySet()) {
                    loadedKnownPlayers.put(key, kpObj.get(key).getAsString());
                }
            }
            if (!loadedChannels.containsKey(DEFAULT_CHANNEL_ID)) {
                loadedChannels.put(DEFAULT_CHANNEL_ID, new ChannelEntry(DEFAULT_CHANNEL_ID, "", true, "", "",
                        List.of(), List.of(), List.of(), List.of(), generateInviteCode(), true, List.of(), "", 0,
                        true, "", 0, "", false, ""));
            }
            channels.clear();
            channels.putAll(loadedChannels);
            knownPlayers.clear();
            knownPlayers.putAll(loadedKnownPlayers);
            compactSortOrders();
        } catch (Exception e) {
            LOGGER.error("Failed to load server channels (backing up corrupt file)", e);
            try {
                Files.move(path, path.resolveSibling(path.getFileName() + ".corrupt"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                LOGGER.error("Failed to back up corrupt channels file", ex);
            }
        }
        if (!channels.containsKey(DEFAULT_CHANNEL_ID)) {
            channels.put(DEFAULT_CHANNEL_ID, new ChannelEntry(DEFAULT_CHANNEL_ID, "", true, "", "",
                    List.of(), List.of(), List.of(), List.of(), generateInviteCode(), true, List.of(), "", 0,
                    true, "", 0, "", false, ""));
        }
        loadMessages();
    }

    private void loadMessages() {
        Path path = getMessagesPath();
        if (!Files.exists(path)) return;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonObject obj = GSON.fromJson(reader, JsonObject.class);
            if (obj == null) return;
            List<StoredMessage> loaded = new ArrayList<>();
            List<StoredMessage> loadedCommands = new ArrayList<>();
            // Older files mixed console entries into "messages"; split them on load.
            readMessageArray(obj, "messages", loaded, loadedCommands);
            readMessageArray(obj, "commandMessages", loaded, loadedCommands);
            synchronized (messageHistory) {
                messageHistory.clear();
                messageHistory.addAll(loaded);
                trimTo(messageHistory, ModServerConfig.CONFIG.maxChatHistory.get());
            }
            synchronized (commandHistory) {
                commandHistory.clear();
                commandHistory.addAll(loadedCommands);
                dropInputEchoes(commandHistory);
                trimTo(commandHistory, ModServerConfig.CONFIG.maxCommandMessages.get());
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load server messages (backing up corrupt file)", e);
            try {
                Files.move(path, path.resolveSibling(path.getFileName() + ".corrupt"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                LOGGER.error("Failed to back up corrupt messages file", ex);
            }
        }
    }

    private static void readMessageArray(JsonObject root, String key, List<StoredMessage> chat, List<StoredMessage> commands) {
        if (!root.has(key)) return;
        for (var el : root.getAsJsonArray(key)) {
            try {
                StoredMessage sm = parseStoredMessage(el.getAsJsonObject());
                if (sm == null) continue;
                if ("COMMAND".equals(sm.conversationType())) {
                    commands.add(sm);
                } else {
                    chat.add(sm);
                }
            } catch (Exception e) {
                LOGGER.warn("Skipping corrupt stored message: {}", e.getMessage());
            }
        }
    }

    private static StoredMessage parseStoredMessage(JsonObject m) {
        return new StoredMessage(
                m.get("senderName").getAsString(),
                UUID.fromString(m.get("senderUuid").getAsString()),
                m.get("content").getAsString(),
                m.get("timestamp").getAsLong(),
                m.has("conversationId") ? m.get("conversationId").getAsString() : DEFAULT_CHANNEL_ID,
                m.has("conversationType") ? m.get("conversationType").getAsString() : "CHANNEL",
                m.has("replyContent") ? m.get("replyContent").getAsString() : "",
                m.has("replySender") ? m.get("replySender").getAsString() : "",
                m.has("itemNbt") ? m.get("itemNbt").getAsString() : "",
                m.has("messageId") ? UUID.fromString(m.get("messageId").getAsString()) : Util.NIL_UUID,
                m.has("isInput") && m.get("isInput").getAsBoolean()
        );
    }

    private void saveMessages() {
        Path path = getMessagesPath();
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            JsonObject root = new JsonObject();
            root.add("messages", toJsonArray(messageHistory));
            root.add("commandMessages", toJsonArray(commandHistory));
            try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
            moveAtomically(tmp, path);
            performBackupIfNeeded();
        } catch (Exception e) {
            LOGGER.error("Failed to save server messages", e);
        }
    }

    private static JsonArray toJsonArray(List<StoredMessage> list) {
        JsonArray arr = new JsonArray();
        synchronized (list) {
            for (StoredMessage m : list) {
                JsonObject obj = new JsonObject();
                obj.addProperty("senderName", m.senderName());
                obj.addProperty("senderUuid", m.senderUuid().toString());
                obj.addProperty("content", m.content());
                obj.addProperty("timestamp", m.timestamp());
                obj.addProperty("conversationId", m.conversationId());
                obj.addProperty("conversationType", m.conversationType());
                obj.addProperty("isInput", m.isInput());
                if (m.replyContent() != null && !m.replyContent().isEmpty()) {
                    obj.addProperty("replyContent", m.replyContent());
                    obj.addProperty("replySender", m.replySender());
                }
                if (m.itemNbt() != null && !m.itemNbt().isEmpty()) {
                    obj.addProperty("itemNbt", m.itemNbt());
                }
                if (m.messageId() != null) {
                    obj.addProperty("messageId", m.messageId().toString());
                }
                arr.add(obj);
            }
        }
        return arr;
    }

    public synchronized void save() {
        Path path = getDataPath();
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            JsonObject root = new JsonObject();
            JsonArray arr = new JsonArray();
            for (ChannelEntry e : channels.values()) {
                JsonObject c = new JsonObject();
                c.addProperty("id", e.id());
                c.addProperty("owner", e.owner());
                c.addProperty("isPublic", e.isPublic());
                c.addProperty("description", e.description());
                c.addProperty("displayName", e.displayName());
                writeStringList(c, "admins", e.admins());
                writeStringList(c, "mutedPlayers", e.mutedPlayers());
                writeStringList(c, "invitedPlayers", e.invitedPlayers());
                writeStringList(c, "members", e.members());
                c.addProperty("inviteCode", e.inviteCode());
                c.addProperty("showInExplore", e.showInExplore());
                if (e.parentId() != null && !e.parentId().isEmpty()) {
                    c.addProperty("parentId", e.parentId());
                }
                c.addProperty("sortOrder", e.sortOrder());
                c.addProperty("mainChatEnabled", e.mainChatEnabled());
                if (e.defaultSubChannel() != null && !e.defaultSubChannel().isEmpty()) {
                    c.addProperty("defaultSubChannel", e.defaultSubChannel());
                }
                if (e.slowModeSeconds() > 0) {
                    c.addProperty("slowModeSeconds", e.slowModeSeconds());
                }
                if (e.iconId() != null && !e.iconId().isEmpty()) {
                    c.addProperty("iconId", e.iconId());
                }
                if (e.readOnly()) {
                    c.addProperty("readOnly", true);
                }
                if (e.pinnedMessageId() != null && !e.pinnedMessageId().isEmpty()) {
                    c.addProperty("pinnedMessageId", e.pinnedMessageId());
                }
                JsonArray vrArr = new JsonArray();
                for (VoiceRoom vr : e.voiceRooms()) {
                    JsonObject vrObj = new JsonObject();
                    vrObj.addProperty("name", vr.name());
                    JsonArray mArr = new JsonArray();
                    for (String m : vr.members()) mArr.add(m);
                    vrObj.add("members", mArr);
                    vrArr.add(vrObj);
                }
                c.add("voiceRooms", vrArr);
                arr.add(c);
            }
            root.add("channels", arr);
            if (!knownPlayers.isEmpty()) {
                JsonObject kpObj = new JsonObject();
                for (Map.Entry<String, String> e : knownPlayers.entrySet()) {
                    kpObj.addProperty(e.getKey(), e.getValue());
                }
                root.add("knownPlayers", kpObj);
            }
            try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
            moveAtomically(tmp, path);
            performBackupIfNeeded();
        } catch (Exception e) {
            LOGGER.error("Failed to save server channels", e);
        }
    }

    public synchronized void flush() {
        saveScheduled = false;
        messagesDirty = false;
        channelsDirty = false;
        saveMessages();
        save();
    }

    private void markMessagesDirty() {
        messagesDirty = true;
        scheduleSave();
    }

    private void markChannelsDirty() {
        channelsDirty = true;
        scheduleSave();
    }

    /** Coalesces bursts into a single disk write. */
    private void scheduleSave() {
        if (saveScheduled) return;
        saveScheduled = true;
        try {
            SAVE_TIMER.schedule(() -> server.execute(this::flushDirty), SAVE_DELAY_SECONDS, TimeUnit.SECONDS);
        } catch (RejectedExecutionException e) {
            saveScheduled = false;
            flushDirty();
        }
    }

    private void flushDirty() {
        saveScheduled = false;
        if (messagesDirty) {
            messagesDirty = false;
            saveMessages();
        }
        if (channelsDirty) {
            channelsDirty = false;
            save();
        }
    }

    /** Flushes and then takes a backup regardless of the configured interval. */
    public synchronized void backupNow() {
        flush();
        lastBackupTime = 0;
        performBackupIfNeeded();
    }

    /** Backup timestamps on disk (newest first); a set is messages_<ts>.json plus channels_<ts>.json. */
    public static List<String> listBackupTimestamps() {
        Path dir = ModStoragePaths.getServerDataDir().resolve(BACKUPS_DIR_NAME);
        if (!Files.exists(dir)) return List.of();
        try (var stream = Files.list(dir)) {
            return stream.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith("messages_") && n.endsWith(".json"))
                    .map(n -> n.substring("messages_".length(), n.length() - ".json".length()))
                    .distinct()
                    .sorted(Comparator.reverseOrder())
                    .collect(Collectors.toList());
        } catch (IOException e) {
            LOGGER.error("Failed to list server backups", e);
            return List.of();
        }
    }

    public int chatMessageCount() {
        synchronized (messageHistory) {
            return messageHistory.size();
        }
    }

    public int commandMessageCount() {
        synchronized (commandHistory) {
            return commandHistory.size();
        }
    }

    public long dataFileBytes(boolean messages) {
        Path path = messages ? getMessagesPath() : getDataPath();
        try {
            return Files.exists(path) ? Files.size(path) : 0L;
        } catch (IOException e) {
            return 0L;
        }
    }

    /** Drops one channel's stored messages; returns the row count. */
    public synchronized int purgeChannel(String channelId) {
        if (channelId == null || channelId.isEmpty()) return 0;
        int removed = 0;
        synchronized (messageHistory) {
            for (int i = messageHistory.size() - 1; i >= 0; i--) {
                StoredMessage m = messageHistory.get(i);
                if ("CHANNEL".equals(m.conversationType()) && channelId.equals(m.conversationId())) {
                    messageHistory.remove(i);
                    removed++;
                }
            }
        }
        if (removed > 0) markMessagesDirty();
        return removed;
    }

    /** Re-reads chat/console history from disk. */
    public synchronized void reloadMessages() {
        synchronized (messageHistory) {
            messageHistory.clear();
        }
        synchronized (commandHistory) {
            commandHistory.clear();
        }
        loadMessages();
    }

    /** Restores a backup, keeping a safety copy of the current file. */
    public synchronized String restoreMessagesFromBackup(String timestamp) {
        Path backupDir = ModStoragePaths.getServerDataDir().resolve(BACKUPS_DIR_NAME);
        Path source = backupDir.resolve("messages_" + timestamp + ".json");
        if (!Files.exists(source)) return "not_found";
        Path target = getMessagesPath();
        try {
            String stamp = LocalDateTime.now().format(BACKUP_TIMESTAMP);
            if (Files.exists(target)) {
                Files.copy(target, backupDir.resolve("messages_prerestore_" + stamp + ".json"),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            Files.createDirectories(target.getParent());
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            reloadMessages();
            return "ok";
        } catch (Exception e) {
            LOGGER.error("Failed to restore messages backup {}", timestamp, e);
            return "failed";
        }
    }

    private static void moveAtomically(Path tmp, Path target) {
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            try {
                Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                LOGGER.error("Failed to move temp data file into place", e2);
            }
        }
    }

    private void performBackupIfNeeded() {
        int intervalMin = cn.sarskin.ChatSphere.config.ModServerConfig.CONFIG.backupIntervalMinutes.get();
        if (intervalMin <= 0) return;
        long intervalMs = intervalMin * 60 * 1000L;
        if (System.currentTimeMillis() - lastBackupTime < intervalMs) return;
        Path channelsPath = getDataPath();
        Path messagesPath = getMessagesPath();
        try {
            Path backupDir = ModStoragePaths.getServerDataDir().resolve(BACKUPS_DIR_NAME);
            Files.createDirectories(backupDir);
            String ts = LocalDateTime.now().format(BACKUP_TIMESTAMP);
            if (Files.exists(channelsPath)) {
                Files.copy(channelsPath, backupDir.resolve("channels_" + ts + ".json"), StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.exists(messagesPath)) {
                Files.copy(messagesPath, backupDir.resolve("messages_" + ts + ".json"), StandardCopyOption.REPLACE_EXISTING);
            }
            lastBackupTime = System.currentTimeMillis();
            LOGGER.info("Created server data backup: {}", ts);
            pruneBackups(backupDir);
        } catch (Exception e) {
            LOGGER.error("Failed to perform server backup", e);
        }
    }

    private static void pruneBackups(Path backupDir) {
        try {
            if (!Files.exists(backupDir)) return;
            List<Path> sorted;
            try (var stream = Files.list(backupDir)) {
                sorted = stream
                        .filter(p -> p.toString().endsWith(".json"))
                        .sorted(Comparator.comparingLong(p -> {
                            try { return Files.getLastModifiedTime(p).toMillis(); }
                            catch (IOException e) { return 0; }
                        }))
                        .collect(Collectors.toList());
            }
            while (sorted.size() > cn.sarskin.ChatSphere.config.ModServerConfig.CONFIG.backupKeepMax.get()) {
                Path oldest = sorted.remove(0);
                Files.deleteIfExists(oldest);
                LOGGER.info("Pruned old server backup: {}", oldest);
            }
        } catch (Exception e) {
            LOGGER.error("Failed to prune server backups", e);
        }
    }

    private static List<String> readStringList(JsonObject obj, String key) {
        List<String> list = new ArrayList<>();
        if (obj.has(key)) {
            JsonArray arr = obj.getAsJsonArray(key);
            for (var el : arr) list.add(el.getAsString());
        }
        return list;
    }

    private static List<VoiceRoom> readVoiceRooms(JsonObject obj) {
        List<VoiceRoom> rooms = new ArrayList<>();
        if (obj.has("voiceRooms")) {
            JsonArray arr = obj.getAsJsonArray("voiceRooms");
            for (var el : arr) {
                JsonObject vrObj = el.getAsJsonObject();
                String name = vrObj.get("name").getAsString();
                List<String> members = new ArrayList<>();
                if (vrObj.has("members")) {
                    JsonArray mArr = vrObj.getAsJsonArray("members");
                    for (var mEl : mArr) members.add(mEl.getAsString());
                }
                rooms.add(new VoiceRoom(name, members));
            }
        }
        return rooms;
    }

    private static void writeStringList(JsonObject obj, String key, List<String> list) {
        JsonArray arr = new JsonArray();
        for (String s : list) arr.add(s);
        obj.add(key, arr);
    }

    public record ChannelEntry(
            String id, String owner, boolean isPublic, String description, String displayName,
            List<String> admins, List<String> mutedPlayers, List<String> invitedPlayers,
            List<String> members, String inviteCode, boolean showInExplore,
            List<VoiceRoom> voiceRooms, String parentId, int sortOrder,
            boolean mainChatEnabled, String defaultSubChannel, int slowModeSeconds,
            String iconId, boolean readOnly, String pinnedMessageId
    ) {
        public ChannelEntry {
            if (inviteCode == null || inviteCode.isEmpty()) {
                inviteCode = generateInviteCode();
            }
            if (voiceRooms == null) {
                voiceRooms = List.of();
            }
            if (parentId == null) {
                parentId = "";
            }
            if (defaultSubChannel == null) {
                defaultSubChannel = "";
            }
            if (slowModeSeconds < 0) {
                slowModeSeconds = 0;
            }
            if (iconId == null) {
                iconId = "";
            }
            if (pinnedMessageId == null) {
                pinnedMessageId = "";
            }
        }
    }

    public record VoiceRoom(String name, List<String> members) {}

    private static String generateInviteCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(chars.charAt(rng.nextInt(chars.length())));
        }
        return sb.toString();
    }
}
