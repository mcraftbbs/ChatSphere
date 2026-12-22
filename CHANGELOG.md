## 2.5.5-1.20.1

### Added
- Emoji storage budget
- Configurable console scroll speed (1–5, default 3)

### Changed
- Emoji lists and uploads only include channels you are in
- Arrow keys in the console pick command suggestions before history
- HUD message bubbles are rounded outside the square/original presets

### Fixed
- Partially visible messages no longer get skipped while scrolling
- Shutdown no longer reports a false crash when the optional Discord bridge is disabled

## 2.5.4

### Added
- Chat window size option: full screen, half-width side panel, or a small floating window
- The panel modes leave the world visible behind the chat instead of covering the screen
- A narrow panel starts with the channel tree folded away; the arrow on the sidebar edge toggles it
- Custom background image for the chat window, with adjustable dimming
- Addon API, so other mods can add badges, message actions and settings

### Changed
- The emoji panel narrows to fit a small chat panel instead of running past its edge
- Anti-spam looks back over recent messages instead of only the previous row, so an interleaved line no longer defeats duplicate merging

### Fixed
- The Done button in settings stopped responding after a group header scrolled onto the footer
## 2.5.3

### Added
- Read-only channels, where only the owner and admins can post
- Per-channel pinned message, shown above the list and clickable to jump there

### Changed
- Server config option to expire the client cache with the server
- The read-only switch is available on main channels and sub-channels alike

### Fixed
- The oldest message no longer gets clipped when scrolling back
- Expired chat images report that they are gone instead of a bad image format
- Item names in death messages keep their hover text; message styling survives a restart
- The default channel can be edited by operators and can no longer be left
- The custom emoji screen no longer overflows a short window
- Emoji and quick-phrase buttons use a proper plus icon instead of a font glyph
## 2.5.2

### Changed
- A channel with sub-channels now keeps main chat off and opens on its first sub-channel
- The default sub-channel can be changed in the channel settings, or typed while creating the channel
- The explore screen lists each public channel with its icon, before you join it

### Fixed
- The channel template's description, main chat switch and default sub-channel now reach the created channel
- Deleting or leaving a channel no longer leaves an empty channel info panel behind
- Deleting a channel now clears its history, so a channel created under the same name starts empty
- Deleting or leaving the channel you are reading switches you back to the default channel

## 2.5.1

### Added
- Channel icons: the rail, sidebar, info header and explorer show the name initial until one is set
- Channel icons: drop a png/jpg on the icon row or paste a link, and a non-square image is centre-cropped
- Voice rooms get their own section under the channel tree, with the head count and each occupant listed under the room

### Changed
- Server config is split into General and Chat media, each page made of collapsible titled groups
- General holds chat, sync, voice, emoji and backup; Chat media holds link previews and chat images
- Sidebar channel rows keep their `#` prefix and show the icon once one is set
- Redrawn toolbar and panel icons; voice room rows use a speaker, voice messages a microphone

### Fixed
- An image URL that fails to download stays in the chat box, so it can be retried
- The viewer had no close button while the image was missing; that state now says how to leave
- The UI border setting turned itself back on after every restart

## 2.5.0

### Added
- Link cards under messages: title, description and thumbnail, with three modes (off, text plus card, card only)
- Link previews are fetched only for messages on screen; the server can disable them or restrict the hosts
- Chat images: drag a png/jpg into the chat, or paste an image URL, and they load on demand from the server cache
- `[Image]` stands in wherever an image cannot be drawn, such as the HUD bubble and search results
- Client image settings, and a server Images category for size, dimensions, lifetime, cooldown and per-player cap
- Forge 1.20.1 support

### Fixed
- Console tabs keep the selected tab after a command is sent, and a tab edit refreshes the view
- The repeats counter sits on the left of console lines instead of running off the right edge

## 2.4.1

### Added
- Console tabs, off by default: split the console into tabs by regex
- Console tabs can be edited in the settings screen: name, regex, order, hide from All, live match count

### Fixed
- Arrow keys in the console cycle the command history again; ctrl+up/down moves through the suggestions
- The sub-channel parent picker listed channels from other trees, and its top entry tried to leave the tree; it now offers this channel plus same-tree parents
- Moving a sub-channel back up to its parent channel was refused, so nesting only ever worked downwards
- Console lines can no longer be quote replied from the right-click menu
- The local emoji list scrolls with the wheel and has a scrollbar
- Console search finds command output
- The item share picker, emoji and mention autocomplete and the quick phrase panel follow the corner style and popup border settings
- Buttons follow the corner style too

## 2.4.0

### Added
- `/chatsphere doctor` - data status: rows against the caps, file sizes, backups, Discord state
- `/chatsphere backup`, `backups`, `restore <timestamp>`, `purge <channel>`, `reload`
- Typing indicator, plus a notification level per conversation (all / mentions / muted), both configurable
- Channel history for players who join mid-session, and unread counts that survive a restart
- `inviteHistoryEnabled` server option: joining a channel delivers its stored history
- Create channel screen: three step wizard (template, basics, sub-channels) with templates that prefill the name and suggest sub-channels
- Client settings for the outside-chat HUD and the character cap per bubble
- HUD bubbles show custom emoji as `[emoji]` / `[animated emoji]` instead of the raw shortcode
- Optional Discord bridge: mirror one channel to Discord with a webhook, or both ways with a bot token (off by default)

### Changed
- Chat, console and channel writes are batched instead of one disk write per message
- Chat scrollback is never capped below the server's `maxChatHistory`
- Emoji uploads allow 512 KB, animated GIFs 320x320 / 60 frames, sprite sheets up to 8192 px
- Client settings page: notifications and HUD options have their own groups

### Fixed
- `/chatsphere info` showed the raw translation key instead of the label
- HUD unread badge could render underneath the chat icon while the count refreshed
- Channel info: the invite code no longer overlaps its label in longer languages
- The left rail and the sidebar scroll, so a long channel list no longer pushes the create button off screen
- Channel info: the owner gets a delete button instead of a leave button that did nothing
- Deleting a channel from its config screen no longer leaves the info panel open
- Custom skin API: avatars are fetched properly, and the refresh button updates every known player

## 2.3.1

### Fixed
- Chat history no longer lost when console output fills up: console/command entries have their own cap (`maxCommandMessages`) and can no longer evict channel/private messages
- Server history is trimmed to `maxChatHistory`/`maxCommandMessages` on load, and legacy files are split on load
- Client console history cap follows the server config instead of a hardcoded 500
- Server config is synced before history on login so the client applies the correct caps
- Voice messages always relay through ChatSphere in every conversation type, so the sender's row and audio upload stay consistent
- A cancelled voice recording can no longer make the next received voice look like your own

## 2.3.0

### Added
- Custom emoji: local png/gif uploads, animated GIFs, server sharing (public or per-channel), configurable limits
- Channel slow mode
- Per-player command console history
- Server-assigned message UUIDs (`messageId`), backward-compatible wire format
- `Ui` helper layer (`withOpacity`, `visible`, `containsRounded`, `withRoundedClip`)
- `ThemeSnapshot` for frame-consistent theming

### Changed
- Chat UI reworked to a modern messenger style (channel info, member list, invite/explore/join/create, block list)
- Corner radius follows the corner preset; popup borders work in every style
- Public channels, sub-channels and online status cached with version counters
- Console input/output stored per player

### Fixed
- Voice messages sometimes appearing as duplicate rows
- Crash when queued packets ran after disconnect
- Console output shown as player-sent messages

## 2.2.1

### Added
- Multi-platform build (Architectury): **Fabric** support alongside NeoForge for Minecraft 1.21.1, plus a **Fabric 1.20.1** port
- Bare URLs in messages are auto-linkified and clickable, subject to the URL whitelist config
- Quoting an item-show message now displays the item name instead of the raw slot placeholder
- Server config: `voiceStorageMax` (voice retention cap, 16–10000)
- Voice history re-delivery: players who join receive recent voice messages from their conversations

### Changed
- Voice playback resolution is event-driven (audio arrival registers the playback directly) with a failure short-circuit — no per-frame reflection in the render loop
- Voice uploads deduplicated server-side: multiple recipients uploading the same message are recorded and relayed once
- Config screens debounce per-keystroke saves / config-update packets
- Bundled presets carry a version marker; stale or corrupt presets are reinstalled from the jar automatically
- Date formatters precompiled (removes per-frame allocations)
- Hardcoded UI strings moved to lang keys

### Fixed
- Server security: voice packets validated before history writes, private-channel join requires membership/invite, forged command-message UUIDs dropped, config-update ints range-checked, item NBT capped on the server and parsed with a size-limited `NbtAccounter` on the client
- Corrupted config JSON no longer crashes the game (backed up as `.corrupt`, defaults used)
- Server data files (channels/messages/voice index) written atomically (tmp + atomic move)
- Lock-order inversion between message history and channel state removed
- Theme `preset-stream.ctheme` had invalid 10-digit hex values in its light block, rejecting the whole theme
- Malformed voice frames rejected (frame length validated, no OOM)

## 2.2.0

### Added
- Stream style (4th corner style, icon-rail layout): 60px icon rail with player avatar / channel groups / console / explore / join / create, flat message rows with row avatars, avatar right-click menu (@mention and Private Message), rail hover animations, unread indicators, date group headers, smart timestamps; compact layout automatically shrinks rail/icons/avatars/sidebar on small windows
- Sub-channels: create, rename, delete, drag-to-reorder and cascade delete; inherit members/admins/mute state from parent; indented in the sidebar; old save files load automatically
- Rich text markup in chat messages (toggleable via `renderRichText`): `[b]`, `[i]`, `[u]`, `[s]`, `[o]`, `[color]`, `[gradient]`, `[code]`, `[url]` with escaping and URL whitelist; `bubbleFadeIn` animation
- Custom theme gallery with real-color preview cards and a load-error banner showing the failing file; parse failures keep the previous theme
- Voice cache size limit config (`voiceCacheMaxMB`, default 512 MB) with oldest-first eviction
- Chat history now respects `maxChatHistory` on the server (was hardcoded to 200); scroll range matches (`scrollHistoryLimit` up to 1000)

### Changed
- Corner style cards show a live miniature preview per style (square / pixel / rounded / stream)
- Long messages wrap to fit the bubble instead of being truncated (incl. command console)
- Performance: per-conversation message list caching, message index lookups no longer O(n²) per frame, theme gallery and emoji/component rendering allocation reduced, reply bar component cached
- Data reliability: corrupt save entries are skipped individually, fully corrupt files are backed up as `.corrupt`; voice cache index written atomically; server channels/messages parse into temp structures; server instances and voice cleaner threads released on ServerStopping

### Fixed
- Server security: payload decoders enforce size/count limits (no more OOM DoS), identity/authorization always uses the server-verified player UUID (packet-supplied UUIDs ignored), channel chat and login history are filtered by channel membership, sub-channel voice messages reach members (were silently dropped)
- Stream rows now show the anti-spam duplicate label (`xN`) without overlapping the timestamp
- History visible after reconnect matches the configured limit; long VoiceMessages (>60 s) are no longer dropped by the audio size cap
- Crash when a system message with an item hover reached the command console

## 2.1.2

### Added
- Custom theme system: `.ctheme` files in `config/chatsphere/themes/` — `dark`/`light` color blocks, `styles` numeric block, `animations` block; white-listed keys, strict parsing, size/property limits, rejected themes keep the previous one
- All built-in colors overridable per dark/light mode; new numerics: bubble gradient, sidebar width, message line spacing, avatar radius, blur intensity
- Three bundled style presets as editable `.ctheme` files (auto-installed on first run); `uiCornerStyle` editable from the config screen
- `colorSeed` tonal derivation: unset colors derive harmonized tints from one seed; explicit colors always win
- Custom Themes gallery screen (Config -> Custom Theme -> Browse): real-color preview cards, enable toggle
- Animations now render: `messageSlideIn`, `bubblePopIn`, `notificationPulse`, with configurable duration and easing
- Config screen linkage — bubble corner radius, bubble colors and the corner style cards write through to the active theme file (presets and custom themes included)
- Command console unread badge — the sidebar console entry shows the same digit count as the HUD icon for new command output

### Changed
- Background blur switched from the vanilla post-effect shader to a self-drawn GL blit blur (no global post slot, Iris-friendly)
- Voice playback cache bounded (LRU, 256 entries)
- Parsed item stacks cached — the HUD no longer re-deserializes item NBT per frame
- Lying in bed opens the mod's chat screen instead of the vanilla sleeping chat bar
- Chat background follows the corner style (solid/blurred variants; original style unchanged)
- Floating text and inputs follow the theme again instead of being locked light; command bubbles keep their dark terminal look in light mode
- HUD bubbles now include new command console messages (`>` / `→` prefixed)

### Fixed
- Chat data never falls back to the config folder when the storage context is unresolved
- Emoji panel bottom hint truncated and clipped instead of overflowing the panel

## 2.1.1

### Added
- Corner style system — square / pixel-rounded / original, applied to all UI components in real time
- Dedicated "Corner Style" config category with three selectable cards, each showing a live miniature preview that scales with window size; click to apply immediately
- Background blur toggle for config and list screens (`backgroundBlur`)
- Pixel-rounded corners via per-pixel coverage rendering (1px transition)
- Pending server config queue — toggling server options (strong hint, anti-spam, enable channels, etc.) from the mod list menu no longer requires a loaded world; changes are staged and applied on joining a world (singleplayer: written to config file; multiplayer: sent via config update packet)

### Changed
- Config screen reorganized into 6 categories; advanced settings grouped into collapsible sections
- Original style preserves the UI appearance of versions below this one, kept as a retro option
- Toggle slider shape follows the selected corner style (square in square mode, rounded in pixel-rounded mode)
- Config/list screens use `screenBg` layered over the vanilla blur
- Popup outlines neutralized (no longer purple solid line)
- Floating text on the chat screen (title, time separators, empty search result) and chat/search inputs locked to light colors so they stay readable in light mode
- Config page option rows fully clipped to the content area — scrolling can no longer draw rows above the category bar or below the action buttons
- Pixel-rounded corners use a cached corner alpha table — per-pixel distance math replaced with table lookup, fully transparent pixels skipped
- Chat data file saved atomically (temp file + atomic move, cross-platform fallback) — interrupted saves can no longer corrupt data, recovery on next launch

### Fixed
- Crash when toggling server-side options from the mod list menu before joining a world
- Option labels/buttons rendering outside the clipped content area
- Voice message parsing crash — invalid/non-UUID message IDs no longer crash the chat screen (PR #1)
- File stream leak in backup pruning — `Files.list` now closed properly (PR #1)
- Channel config screen registered a duplicate config change listener on reopen (PR #1)
- Multi-codepoint emoji (ZWJ sequences etc.) now parse correctly — parser advances by full Unicode sequence, not single code point (PR #1)
- Corner style picker cards overflowed the content area on small windows — card height/preview bounds fixed

### Credits
- Special thanks to [Spagles](https://github.com/Spagles) for contributing PR #1 — voice message parsing crash fix, file/listener leak fixes, and emoji rendering glitch fixes

## 2.1.0

### Added
- VoiceMessages mod compatibility — offline delivery, local cache, chat bubble playback, custom packet routing
- Command console persistence — input/output stored on server, restored on reconnect
- HUD unread count badge on chat icon (configurable toggle)
- Multi-line command output rendering with per-line click/hover support

### Changed
- Color and formatting now preserved across reconnects (JSON serialization)
- System messages use correct UUID to fix green `"> "` prefix on reconnect
- Voice messages routed through ChatSphere custom packets (VM used as library only)
- Version bumped to 2.1.0

### Fixed
- Color codes lost on reconnect
- Multi-line command output shown as separate bubbles instead of one message
- Text overflow outside bubble in narrow windows
- Banned words input extending past screen edge
- Missing PV addon localization

## 2.0.2

### Added
- Item NBT sharing — pick an item from inventory via the new item picker panel (item_chest icon); item NBT serialized and sent with chat messages; displayed as item icon + name in chat bubbles (ModChatScreen) and HUD overlay (ChatHudOverlay)
- ItemSerialization utility for NBT-based item serialization/deserialization
- ItemPickerPanel widget for inventory item selection

### Changed
- ChatMessageData, StoredMessage records now carry an optional `itemNbt` field through the entire pipeline: client send → server channel action → bridge relay → message sync → client display
- Duplicate message detection now compares `itemNbt` to avoid merging different items
- HUD bubble rendering adapts height and layout when an item is present
- `addMessage()` skips reply bar rendering when `replyContent`/`replySender` is empty
- ModChatScreen preserves `currentConversation` for PRIVATE conversations on window resize
- Input placeholder uses dynamic `[slotNumber]` format when an item is selected
- Version bumped to 2.0.2

### Fixed
- Empty replyContent no longer creates a visible reply bar in chat bubbles (fix applied during 2.0.2 development)
- Window resize no longer resets current conversation from PRIVATE to default channel (fix applied during 2.0.2 development)
- Sender now sees their own item-share message immediately (pendingItemNbt captured before sendChannelChatPacket — fix applied during 2.0.2 development)
- Missing `bridge_info` payload registration causing handshake failure on proxy setups (fix applied during 2.0.2 development)
- ServerboundConfigUpdatePayload registration accidentally dropped during development, causing ClassCastException on config save (fix applied during 2.0.2 development)

### Notes
All fixes listed above were identified and resolved during the 2.0.2 development cycle, not inherited from 2.0.1.

## 2.0.1

### Added
- Right-click context menu: Block Messages from a player
- BlockListScreen — manage blocked players (click to unblock), blur background
- Online status indicator — green/gray dot in private chat header, sidebar, and member list
- Banned words library — server-side regex filtering in SEND_CHAT handler
- Skin cache refresh button in settings UI
- Context menu type system (CTX_BUBBLE) for future extensibility
- Block icon SVG resource

### Changed
- Context menu: now only activates on bubble hit area, third option "Block Messages" added
- PlayerSkinCache: network I/O moved to background thread; `pendingFetches` removal after successful cache
- `drawContextMenu`/`handleContextMenuClick` use `contextType` instead of raw `contextMsgIndex`
- Skin config screen: "Refresh Skin Cache" button added
- Duplicate message "xN" label no longer shifts own message bubble position
- Translation: blocklist empty state text corrected

### Fixed
- Channel config not persisting after `applyServerChannels()` — missing `loaded = true`
- Reply/quote data not transmitted over network — missing fields in 3 payload classes
- "N new messages" bar scrolled to top instead of bottom — reversed scroll direction
- Skin race condition causing duplicate fetches — `pendingFetches.remove()` before cache populated
- Server crash on startup — `ModNetworkSetup` reading client config on server side
- Duplicate-detected own message bubbles shifted left — `dupW` wrongly subtracted from `bubbleX`

---

## 2.0.0

### Added
- Full IM-style chat GUI with left sidebar (channels/DMs) and right sidebar (online members)
- Emoji picker — 349 twemoji, category tabs, search, `:shortcode:` autocomplete
- Voice chat — Simple Voice Chat and PlasmoVoice integration
- Channel explore/discovery screen
- Chat search, quote reply, right-click context menu
- Member management: admins, mute, invite, transfer ownership
- Server configuration GUI
- Quick phrases panel, @mention autocomplete
- NCR compatibility settings tab

### Changed
- Complete UI rewrite — tabbed settings, bubble customization, per-type sound toggles
- Network protocol updated (requires matching server version)

### Fixed
- Various chat history and synchronization issues

