# Token audit (before this branch)

Token counts are estimates (characters / 4). Exact counts need the model's tokenizer.

## Fixed cost per session

Instructions 751 chars + tool list 3912 chars = 4663 chars, about 1170 tokens (13 tools).

## Cost per reply

| Tool | What it sends | Typical tokens |
| --- | --- | --- |
| first call of a session | status + whole memory, prepended | 80-300 |
| status | state, 20 entities, memory | 90-250 |
| look | boxes, capped at 6000 chars; no summary | 300-1500 |
| find | up to 30 hits | 30-300 |
| inv | every stack with its slot, up to 30 GUI widgets | 60-400 |
| go / act | one line per action + hp, food, position every time | 20-80 |
| task / build finished | header, time, moved, hp, damage, inventory diff, 6 log lines | 100-250 |
| task / build running | the same full report every 45 s | 100-250 each |
| every reply | queued events: mob sightings, hurt, chat, game messages | 0-300 |

A 10 minute job costs about 13 polls, or 2000-3000 tokens of repeated reports.
A survival job with several steps also costs one call per step, plus checks.

## What UnionClef does that the AI could not reach, or was not told about

`task run` passes any text to UnionClef's command list, but the tool text named only some commands.

Registered commands that were never mentioned: `list`, `wander`, `selfcare`, `give`, `punk`, `combat`,
`shoot`, `avoid`, `pursue`, `forget`, `coverwithsand`, `place`, `mineblock`,
`build grave|sign|golem|bed|portal`, `status`, `inventory`, `coords`, `stop`, `pause`, `unpause`.

Tasks with no command at all, so truly unreachable:

| Task | Does |
| --- | --- |
| SleepThroughNightTask, PlaceBedAndSetSpawnTask | place or find a bed, sleep, set spawn |
| KillEntitiesTask | hunt chosen mob types |
| ClearRegionTask | dig out a box |
| LootContainerTask, PickupFromContainerTask, StoreInContainerTask | move items out of / into one chest |
| NightShelterTask, PutOutFireTask, ClearLiquidTask | survival helpers |
| ConstructNetherPortal*Task, ConstructIronGolemTask | constructions |

Reachable only indirectly through `get ITEM`: smelting and cooking (furnace, smoker, blast furnace),
villager trading, structure looting, crops (CollectCropTask), shearing, milking.

Not present in UnionClef at all: fishing, breeding, lighting an area, strip mining, vein mining,
tree felling as its own job, chest sorting, memory of chest contents that survives a restart.

## MCP timeout

Claude Desktop's logs on this machine show 1815 `tools/call` requests to local servers, all with
`metadata: undefined`, so it sends no `progressToken`. Progress notifications therefore cannot
extend its timeout. The longest successful call found was 49 s. Published reports put the default
at 60 s (MCP TypeScript SDK) or 4 min (some Claude Desktop builds). Default wait: 55 s,
configurable as `wait` in `config/claudecraft.json`. Not tested: an actual call longer than 60 s.
