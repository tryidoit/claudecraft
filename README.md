# ClaudeCraft

A Fabric mod that lets Claude (or any MCP app) play Minecraft. The AI says *what* to do (`mine 4,64,2`, `craft stick 4`, `go 120,-40`) and the mod does the looking, walking and screen handling. Output is compressed to save tokens: a field of grass is two corner points, not hundreds of blocks.

Unofficial. Not affiliated with Anthropic, Mojang or Microsoft.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.20+ for Minecraft 26.3 or 26.4.1 in any launcher.
2. Put the jar matching your version from [Releases](../../releases/latest) in your `mods` folder, and remove any other Baritone jar. Fabric API is built in. [Mod Menu](https://modrinth.com/mod/modmenu) is optional.
3. Start the game, join a world, type `/claudecraft` and press **Connect Claude Desktop**.
4. Fully quit and reopen Claude Desktop. Ask it to check your Minecraft status.

**K** stops Claude at once; press again to allow it.

## Other ways to set up

Join a world and type `/claudecraft`:

- **Copy AI setup prompt**: paste it into an AI that has terminal or computer access. It contains the exact paths for your machine.
- **Copy manual steps**: config snippet, file locations and the Claude Code command.

Sandboxed launchers (such as Flatpak) may keep files where your AI app cannot run them; install the launcher natively if connecting fails.

### Let an AI do the whole install

Paste this into an AI with terminal access:

> Install the ClaudeCraft mod from the latest GitHub release of tryidoit/claudecraft. Find my Minecraft Fabric instance (ask if there are several), put the jar matching its version in its mods folder, then tell me to start the game, join a world, type /claudecraft and press "Copy AI setup prompt", and paste that back to you.

## Tools

| Tool | Does |
| --- | --- |
| `status` | gamemode, health, position, nearby mobs, saved memory |
| `look` | nearby blocks as boxes; `far=10..100` for a surface map by percent of render distance |
| `find` | nearest blocks or entities by name |
| `go` | travel: straight line, built-in pathfinder, or Baritone if installed |
| `act` | several actions in one call: mine, place, use, craft, attack, eat, move items, chat, commands... |
| `task` | longer jobs: get items, travel, follow, store, hunt |
| `build` | build a schematic block by block; `fast` for creative singleplayer |
| `inv` | inventory and open container |
| `key` | list, search and run any game or mod key action |
| `shot` | screenshot |
| `mem` | notes and places saved per world |

While the AI is thinking, the mod runs from nearby mobs and reports what happened.

## Safety

- The mod listens on your own computer only and needs a random token.
- Servers are off by default. Many ban bots; check the rules.
- On servers, other players' chat reaches the AI and could try to steer it. Turn **Commands** off there.

- The world is backed up before the AI acts (Options > ClaudeCraft > World backups). In survival it can switch game mode when you ask; other commands stay blocked outside creative.
- `build` only breaks blocks it was asked to (`A` cells or `replace`). Anything else in the way stops it, and both you and the AI are told.

## Limits

The pathfinder does not use ladders, vines, parkour, boats or elytra. Each call runs at most 50 seconds. Baritone, multiplayer, trading and furnaces are not tested yet. Windows and Linux setup is not tested yet.

## Build

Java 25, then `sh build-all.sh`. Jars land in `dist/`.
