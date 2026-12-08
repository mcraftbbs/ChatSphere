![Views](https://komarev.com/ghpvc/?username=mcraftbbs&repo=ChatSphere&label=Views&color=brightgreen)

# ChatSphere

![ChatSphere](https://cdn.modrinth.com/data/cached_images/8cc6c14cc43b82f8053acb11d80eed267154bdab_0.webp)

A modern instant-messaging chat mod for Minecraft **NeoForge & Fabric (1.21.1)**, plus **Fabric & Forge (1.20.1)**. Replaces vanilla chat with channels, private messaging, voice rooms, emoji, and a full GUI.

> **License:** GNU LGPLv3 — released jars carry the LGPLv3 text and a third-party notice (`LICENSE`, `THIRD-PARTY.md`)
> **Mod ID:** `chatsphere`
> **Version:** 2.5.4-1.20.1

---

## Features

- Channels: public/private, invite codes, per-channel icons, sub-channels, read-only announcement channels, explore screen
- Pinned message per channel: pin from the message menu, shown in a banner at the top, click to jump
- Private messaging, `/msg` and `/tell`
- Custom emoji — local or server-shared, png/gif, animated
- 349 built-in emoji with search and `:shortcode:` autocomplete
- Voice rooms via Simple Voice Chat or PlasmoVoice
- Command console with history inside the chat window
- Console tabs (off by default): split the console by regex, repeats collapsed with a count
- Message search, quote reply, right-click menu
- Member management: admins, mute, kick, invites, ownership
- Rich text markup (`[b]`, `[color]`, `[gradient]`, `[url]`, `[code]`), bare URLs auto-linkified
- Link cards under messages, in three modes (off / text plus card / card only)
- Chat images: drag and drop a png/jpg, or paste an image URL; server cached, loaded as you scroll
- Chat window size: full screen, half-width side panel, or a floating window with a custom background
- Anti-spam duplicate merging
- 4 corner styles (square / pixel / rounded / stream) and custom `.ctheme` themes
- Optional Discord bridge: mirror a channel to Discord with a webhook, or both ways with a bot token
- No Chat Reports compatible

---

## Installation

1. Install **NeoForge 21.1.228** or **Fabric Loader 0.16.x** (+ Fabric API) for 1.21.1, or **Forge 47.4.0** / **Fabric 1.20.1**
2. Drop the matching ChatSphere `.jar` into `mods/`
3. (Optional) Install **Simple Voice Chat** and/or **PlasmoVoice** for voice rooms

The mod works client-only in local storage mode. Install on both server and client for channels, cross-player messaging and voice.

---

## Key Bindings

- `T` — open chat
- `/` — open chat in command mode
- `F7` — open settings

---

## Usage

- **Channels** — create with `+` or `#name`. A template prefills the name, the description and the sub-channels; the same fields can be set by hand. Join with `→` and an invite code, or browse public ones from the explore screen (search icon), which lists each channel with its icon. Gear icon opens per-channel settings (general, sub-channels, members, voice, delete)
- **Main chat vs sub-channels** — a channel that has sub-channels keeps main chat off and opens on its first sub-channel. Change the default one in the channel settings under general
- **Private messaging** — click a player name (or right-click an avatar → Private Message), or use `/msg` / `/tell`
- **Command console** — "Commands → Console" in the sidebar; up/down arrows recall history, ctrl+up/down walks the command suggestions
- **Emoji** — click the emoji button in the input bar, or type `:smile:` for autocomplete. Custom png/gif can be uploaded locally or shared to the server (public or per-channel)
- **Voice** — join a voice room from a channel's settings; both SVC and PlasmoVoice are detected automatically

---

## Settings

**Client** — `F7` or edit `config/chatsphere-client.json`. Tabs:

- **UI** — timestamps, sender name, avatar, dark theme, blur, popup border, bubble colors/radius, sounds
- **Corner Style** — square / pixel / rounded / stream presets
- **Behavior** — custom emoji & limits, chat/command history, URL filter, preserve input
- **Skin** — avatar cache, custom skin API
- **Advanced** — channels, network, voice cache
- **Custom Themes** — enable and browse installed `.ctheme` files

**Server** — in-game Server Config screen, or edit `config/chatsphere-server.json`. Notable options: `antiSpam`, `maxChatHistory`, `maxCommandMessages`, `enableChannels`, `channelHistoryEnabled`, `exploreEnabled`/`exploreMinMembers`, `backupIntervalMinutes`/`backupKeepMax`, `bannedWords`, `voiceOfflineStorage`/`voiceStorageMax`, `preventsChatReports`, `emojiSharingEnabled`, `emojiUploadRequiresOp`, `emojiUploadCooldownSeconds`, `emojiMaxTotal`, and the `discord*` options below.

---

## Discord bridge

Off by default. Point it at one Discord channel and one ChatSphere channel:

- **Webhook only** — paste a channel webhook URL, set the mirrored channel, enable the bridge. One way, Minecraft to Discord.
- **Bot token** — bot token plus Discord channel id. Required for the Discord to Minecraft direction, since Discord has no read API for webhooks.

Private messages and the command console are never forwarded. Bot and webhook messages are ignored on the way back, which keeps the two sides from echoing each other. Webhook URLs and bot tokens stay in the server config file and are never synced to clients.

Full setup steps (including the Developer Portal intents), configuration keys and troubleshooting: [`DISCORD.md`](DISCORD.md).

---

## Commands

- `/chatsphere help`
- `/chatsphere list`
- `/chatsphere info <name>`
- `/chatsphere doctor` — history sizes, data file sizes, backups, Discord bridge status
- `/chatsphere backup` / `backups` / `restore <timestamp>`
- `/chatsphere purge <channel>` / `reload`
- `#channelname` — quick-switch in the input field

---

## Storage

```
{gamedir}/ChatSphere/
├── client/
│   ├── singleplayer/<world>/
│   └── multiplayer/<server>/
└── server/
    ├── channels.json
    └── backups/
```

Client data saves asynchronously; server data is backed up automatically every N minutes (default 30, keeping 20).

---

## Compatibility

- **Mod Menu** — settings screen integration
- **Simple Voice Chat** / **PlasmoVoice** — auto-detected voice rooms
- **No Chat Reports** — security status display
- **Vanilla chat** — replaced by ChatSphere (vanilla rendering disabled)

---

## Building

```bash
./gradlew build
```

Emoji sprite sheet (requires internet):

```bash
./gradlew runEmojiSheetGenerator
```

---

## Network Protocol

Version `"1.0"`, NeoForge custom packet API. All payload decoders enforce size/count limits; identity always comes from the verified player connection.

---

## Credits

- **Author:** xwwsdd
- **Contributors:** [Spagles](https://github.com/Spagles)
- **Emoji:** [twemoji](https://twemoji.twitter.com/) by Twitter (CC-BY 4.0)
- **License:** GNU LGPLv3
