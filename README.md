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
| `status` | state, nearby entities, saved places, rules |
| `do` | a whole program in one call: actions, long tasks, loops, conditions, macros, standing rules |
| `edit` | a whole build or terrain change in one call |
| `project` | long staged work that runs without the AI |
| `look` | blocks around you or between two corners, block states, only what changed |
| `find`, `inv`, `shot` | search, inventory, screenshot |

Claude builds only with `edit`: it sends the design once and the mod places it. Example:

```
walls ^`3,0 `9,3,6 oak_planks as hut; roof hut+0,4,0 hut.max+0,1,0 spruce_stairs; verify
```

**Instant build** (Settings > Claude, off by default, creative singleplayer only) sets blocks directly.

## Long projects

For big or overnight work the AI sends a project once: named stages, each an ordinary `do` program. The mod runs them in order, retries failures after 1, 5 and 15 minutes, saves progress per world and carries on after a restart once you open the world again. The chat does not need to stay open. In survival, builds gather materials in inventory sized slices. `/cc project` shows progress, `/cc project resume` retries, `/cc stop` or **K** pauses. On a Mac the computer is kept from idle sleeping while work runs; keep it plugged in with the lid open.

This is new: gathering can still stall on some terrain, and shulker boxes and elytra cannot be collected yet. See [docs/roadmap.md](docs/roadmap.md).

For a whole base in one call, give a theme instead of stages: "start a volcano themed base". `medieval`, `nordic`, `desert` and `volcano` each build a walled yard with four towers, a keep, storehouse, workshop and quarters (`size=huge` for a bigger one). The mod picks the flattest dry spot, levels it, and uses whatever wood grows nearby.

## PvP and independence

`/cc pvp <player|nearest>` (or `pvp` inside `do`) hands the whole fight to the mod: hunting, timed swings, strafing, shield blocking, an axe against shields, golden apples when hurt, totem or shield in the off hand, best armor on. **Fight back vs players** (Settings > Survival, off by default) starts this by itself when a player hits you. Using a combat bot on a public server is against most server rules and can get you banned.

A fight you order is never run from, so you can die in one you cannot win.

See [docs/benchmark.md](docs/benchmark.md) for token costs and `sh test.sh` for the parser and shape tests.

## Safety

- The mod listens on your own computer only and needs a random token.
- Servers are off by default. Many ban bots; check the rules.
- On servers, other players' chat reaches the AI and could try to steer it. Turn **Commands** off there.

- The world is backed up before the AI acts (Options > ClaudeCraft > World backups). In survival it can switch game mode when you ask; other commands stay blocked outside creative.
- A build only breaks blocks it was asked to (an explicit edit operation, air, or replace). Anything else in the way stops it, and both you and the AI are told.

## Limits

The pathfinder does not use ladders, vines, parkour, boats or elytra. Each call runs at most 50 seconds. Baritone, multiplayer, trading and furnaces are not tested yet. Windows and Linux setup is not tested yet.

## Build

Java 25, then `sh build-all.sh`. Jars land in `dist/`.
