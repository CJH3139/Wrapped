# Wrapped

**Your year in Minecraft, Wrapped.**

The late nights. The server you kept coming back to. That session that went on a little too long. Wrapped turns your Minecraft history into a personal year in review, inspired by Spotify Wrapped.

Press **K** to play through fullscreen cards about your year, then save a summary image to share.

[Download on Modrinth](https://modrinth.com/mod/wrapped) | [Report a bug](https://github.com/CJH3139/Wrapped/issues)

## What's in your recap?

- **Your time:** Hours played, your longest session, and when you play most.
- **Your places:** Your most played servers.
- **Your habits:** Play streaks and chat highlights.
- **Your adventures:** Blocks, fights, and a player type based on your stats.
- **Your year to share:** A portrait summary card you can export as an image.

Wrapped reads the logs and singleplayer world statistics already on your PC. You can look back at play from before you installed the mod, as long as that history is still available. If you have history from multiple years, switch between them on the title card.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) and [Fabric API](https://modrinth.com/mod/fabric-api) for your Minecraft version.
2. Download the matching Wrapped jar from [Modrinth](https://modrinth.com/mod/wrapped).
3. Put the jar in your instance's `mods/` folder.
4. Launch Minecraft and press **K**.

Wrapped is a **client-side mod**. No server plugin is required. Running a server? See [Wrapped for servers](#wrapped-for-servers).

### Supported versions

**26.3, 26.2, every 26.1.x, 1.21.x and 1.20.x release, and 1.16.1.**

**Speedrunners: Minecraft 1.16.1 is supported too.** Wrapped can read the history of your 1.16.1 instances, or you can install it in them directly, and bring them together in your Total.

| Minecraft version | Required Java version |
| --- | --- |
| Supported 26.x releases | 25 or newer |
| 1.20.5 through 1.21.11 | 21 or newer |
| 1.16.1 and 1.20 through 1.20.4 | 17 or newer |

## Explore and share

| Action | Control |
| --- | --- |
| Open Wrapped | **K**, rebindable in Controls |
| Next card | Click, **Space**, or **Right Arrow** |
| Previous card | **Left Arrow** or click the left side of the screen |
| Change year | Use the arrows beside the year on the title card |
| Export your recap | Choose **Save as image** on the summary card |

Exported summaries are **1080 × 1920 PNGs**, saved in `screenshots/wrapped/` inside your game folder.

## One instance or your whole year

Different launcher instances keep separate histories. Wrapped gives you two views on the title card:

- **Instance:** The history in the game folder you currently have open.
- **Total:** The combined history from your other instances too, tied to your Minecraft account.

Wrapped can include your other instances for you. It knows where common launchers keep their instances and analyzes the Minecraft logs it finds there, so you don't have to install the mod in each one. It reads logs written by Forge and NeoForge games as well as vanilla, Fabric and Quilt ones, though Wrapped itself is still a Fabric mod. It asks until you answer, and one answer is enough. You can say no. You can turn it off or narrow it to chosen sources any time in **Settings**, the button on the title card.

A few things to know:

- Identical log files are counted once, even when copied between instances.
- Another instance's most recent log is counted while it exists, and kept for good once that game has been started again. Finished logs stay in Total even if the instance is later deleted.
- World statistics from other instances are used carefully. Only worlds that began and ended inside the year count, never a world that also exists in another instance, and never in place of numbers from an instance where Wrapped is installed. Installing the mod in an instance still gives the best world numbers there.
- Instances you said no to earlier stay out until you turn them on in Settings. Instances you already added to Total stay added.
- Turning it off removes the history it added from Total at once. **Forget scanned history** in Settings deletes the log history and world statistics Wrapped stored (never your log files). While the scan is on, the logs still on your PC are read again right after. Earlier names it found stay remembered for your account, as names from your own instance always have.

You can still install Wrapped in each instance, which also covers custom setups. Open Wrapped in each one and accept **Add this instance to your Total?**, then select **Total** in any of them. If your launcher keeps instances somewhere unusual, use **Add folder** in Settings to point Wrapped at it. On Minecraft 26.3 there is no folder picker, so the button becomes **Paste folder path** and takes the path from your clipboard.

Inside the Modrinth App sandbox, other instances can't be read. Add a folder instead.

Total is stored outside your game folders, in `%APPDATA%\wrapped` on Windows. What Wrapped keeps from other instances (parsed log history and the list of folders it found) is stored beside it in the same folder, in `wrapped/scan`, never inside those instances. If you decline to add the instance you have open, it stays out of Total and Wrapped will not ask again.

## Privacy and available history

Wrapped builds your recap locally from files Minecraft already wrote. You don't need to have had Wrapped installed throughout the year. Your stats, chat and logs never leave your PC.

When it includes other instances, it reads their game logs and singleplayer world statistics. From launcher settings files it reads only the setting that says where the launcher keeps its instances. It never opens launcher account files. Nothing it reads is sent anywhere, and including other instances adds no new kind of online request.

Wrapped only goes online for two lookups:

- **Server addresses:** a DNS lookup for servers in your server list, so a server you joined through two addresses counts once.
- **Earlier names:** if your logs contain other usernames, Wrapped sends your account's UUID to [crafty.gg](https://crafty.gg) to get your name history, so play from before a name change still counts. Logs from other instances you included can trigger this lookup too, and earlier names found in their `usercache.json` are remembered for your account like names from the instance you have open. This happens at most once every 30 days.

Your recap depends on what's available. Missing or deleted logs can leave gaps, and world statistics come from local singleplayer saves. The first card shows how many log files your year is built from and the dates they cover.

You can hide your most used chat word on the chat card. It will also stay hidden on the summary card and in exported images.

## Wrapped for servers

Wrapped also comes as a **Paper plugin** that plays your whole server's year as fullscreen cards in game: total hours, the crowd, when people play, and a podium for the top 3 players in each stat. It works with vanilla clients, so players don't need the mod to watch.

Like the mod, it reads the history your server already has (its logs and player stat files), so you can see your year the day you install it.

### Install

1. Run [Paper](https://papermc.io/) (or a fork like Purpur) on Minecraft **1.19.4 or newer**, with Java 17 or newer.
2. Put the `wrapped-server` jar in your server's `plugins/` folder.
3. Restart the server and run `/wrapped`.

The plugin and the mod are separate downloads. A player who has both gets their own recap with **K** and the server's with `/wrapped`.

### Commands and permissions

| Command | What it does | Permission (default: op) |
| --- | --- | --- |
| `/wrapped` | Play this year's show | `wrapped.view` |
| `/wrapped <year>` | Play a past year | `wrapped.view` |
| `/wrapped party [year]` | Play the show for everyone online at once | `wrapped.party` |
| `/wrapped reload` | Reload `config.yml` | `wrapped.reload` |
| `/wrapped exportpack` | Save the resource pack to `plugins/Wrapped/wrapped-pack.zip` | `wrapped.reload` |

While the show plays, the viewer is held in place. Click to go to the next card, or sneak to leave.

### Configuration

Everything lives in `plugins/Wrapped/config.yml`:

- `access`: who can watch: `op`, `permission` (needs `wrapped.view`), or `everyone`.
- `cards` and `podiums`: which cards and stat podiums to show, in order.
- `excluded`: player names or UUIDs to leave out of every card, such as staff alts or bots.
- `stat-names`: rename the podium titles.
- `server-name`: the name on the title card. Left empty, it uses your MOTD.
- `cooldown-seconds`: time between shows for each player.
- `watch-party`: `enabled: true` turns on `/wrapped party`. `advance: host` lets the host click through, `timer` moves on every `card-seconds`.

### Resource pack

The cards look best with a small resource pack that uses Minecraft's own block textures for backgrounds. Players are offered it when a show starts, never on join. Without it, the show still plays with plain colored backgrounds.

- `pack.mode: auto` (default): the plugin serves the pack itself on `pack.port` (8178). The port must be reachable from players. Many hosts only open the game port, so if downloads fail, the plugin tells ops how to fix it.
- `pack.mode: external`: run `/wrapped exportpack`, upload the zip somewhere players can download it, and set `pack.url`. Use this behind Velocity or BungeeCord, or when you can't open a port.
- `pack.mode: off`: always use plain backgrounds.

On 1.20.3 and newer the pack is added alongside your server's own pack. On older versions it is only sent when the server has no pack of its own.

### Your server's history

Hours, sessions, streaks, chat, and the crowd come from your server logs, so they can be split by year. Blocks mined, kills, deaths, and distance come from player stat files, which only store lifetime totals. Until the plugin has seen a full year, those cards say "all time". After that it saves a snapshot every January 1, so later years are exact.

If old logs were deleted, cards show where the data starts, for example "since Mar 4".

## Build from source

Run this from the project folder:

```sh
./gradlew build collectJars
```

On Windows PowerShell:

```powershell
.\gradlew.bat build collectJars
```

The collected mod jars are written to `build/libs/`.

To build the server plugin:

```sh
./gradlew :plugin:build
```

The plugin jar is written to `plugin/build/libs/`.
