# Roadmap

Goal: one request such as "a volcano themed base with storage halls, on a new survival world" that finishes on its own.

## Done
- Projects: named stages saved per world, retried, resumed after a restart, run without the AI.
- Survival builds in inventory sized slices, drawing on opened chests first, then gathering.
- `materials` preflight: block counts and what cannot be gathered.
- Mac stays awake while work runs.

## Next, most valuable first
1. Reliable gathering. Test `get` for every common block on several seeds and fix what stalls. Everything else depends on it.
2. Supply depot. A stage that places double chests, gathers the whole bill of materials into them and labels them.
3. Bulk producers. Tree farm, cobblestone generator, furnace arrays with fuel planning, sand and basalt collection trips.
4. Recovery. Return to the death point for dropped items, keep spare tools and food, sleep at night, eat before trips.
5. Safety for builds. Lava and water aware placing, scaffolding cleanup, spawn proofing.
6. Endgame. Test the full dragon fight, then end gateway travel, end city search, shulker and elytra looting.
7. Shulker logistics. Pack and unpack shulker boxes for long material runs.
8. Design library. Reusable rooms (armory, storage hall, enchanting room) with anchors for doors, so a megabase is a few lines.
9. Structures beyond view distance, split by region.
