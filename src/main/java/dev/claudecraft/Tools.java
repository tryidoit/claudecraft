package dev.claudecraft;
/** Tool list shared by the bridge; no Minecraft imports here. */
public final class Tools {
  public static final String HELP = "Controls a Minecraft player. Call status first (it returns saved memory). Coords are x,y,z with x,z relative to o=X,Z shown by status/look (add o for world coords, e.g. inside cmd). y is absolute. North=-z, east=+x. Events since your last call are appended after !. The mod auto-flees mobs while you think. The world is backed up before you act, and after creative work the player is offered their old inventory back. Outside creative, do only what survival allows: cmd is limited to gamemode and chat commands.";
  static String t(String name, String desc, String props) {
    return "{'name':'"+name+"','description':'"+desc+"','inputSchema':{'type':'object','properties':{"+props+"}}}";
  }
  static String s(String n) { return "'"+n+"':{'type':'string'}"; }
  static String i(String n) { return "'"+n+"':{'type':'integer'}"; }
  public static String list() {
    String j = "[" + String.join(",",
      t("status", "State, gamemode, nearby entities, memory.", ""),
      t("look", "Visible blocks around you as name:boxes (x,y,z or x,y,z>x,y,z). r radius(default 8,max 32), up/down(default 8). far=10..100: surface map out to that percent of render distance.", i("r")+","+i("up")+","+i("down")+","+i("far")),
      t("find", "Nearest blocks or entities whose id contains q.", s("q")+","+i("n")),
      t("go", "Travel. to=x,y,z | x,z | #entityId | memory name. mode auto(default)|line|path|baritone. dig: may break and place blocks. near: stop distance.", s("to")+","+s("mode")+",'dig':{'type':'boolean'},"+i("near")),
      t("act", "Run ;-separated actions in order, stops on failure. Never aim or turn first: give the target and the mod walks, looks and closes screens itself. mine breaks only the given blocks. P=x,y,z. mine P [P2] | place ITEM P [P2] | use P|#id (open/interact) | useitem [ticks] [P|#id to aim at] | attack #id | eat [ITEM] | hold ITEM | mv A B [n] | shift A | drop A [all] | craft ITEM [n] (uses a nearby table itself) | close | gui (show screen) | press N|label | type TEXT | enter | trade N | button N (enchant etc.) | jump | sneak on|off | sprint on|off | respawn | chat TEXT | cmd COMMAND | wait SECONDS (ends early on danger). Slots A,B: h1-h9, i9-i35, head chest legs feet off, c0.. (open container).", s("do")),
      t("inv", "Inventory and any open container.", ""),
      t("key", "Game and mod key actions. q filters the list; run=name triggers it (hold ticks optional).", s("q")+","+s("run")+","+i("hold")),
      t("shot", "Screenshot. Costly; use only when block data is not enough. w width(default 512).", i("w")),
      t("task", "Autonomous jobs; one call does all gathering, crafting, travel and combat. run: get ITEM [n] | gamer (beat the game) | goto x y z|NETHER | follow PLAYER | deposit | stash | food n | meat n | equip ITEM | locate_structure STRUCT | cover_with_blocks | hero | idle. Chain with ;. Empty run waits for the current job. stop=true cancels. Returns a report when done or on an alert.", s("run")+",'stop':{'type':'boolean'}"),
      t("build", "Builds a schematic by hand (walks, places, no fill/setblock). origin x,y,z. palette e.g. P=oak_planks;S=oak_stairs[facing=east];A=air. blocks e.g. P 0,0,0 4,0,4;S 1,1,0 = letter, offset, optional second corner; later entries win. Gathers missing materials itself. Then wait with task. fast=true (creative singleplayer) is much faster and still places each block. Look at the area first. A build never breaks blocks you did not ask it to: A cells are cleared, and replace=true lets it swap out blocks standing where the plan has a different one. Removing chests and other blocks that hold items needs replace=true even for A. Bad plans are refused (err bad build). Otherwise it stops with err blocked: tell the player, fix the plan and call build again.", s("origin")+","+s("palette")+","+s("blocks")+",'fast':{'type':'boolean'},'replace':{'type':'boolean'}"),
      t("mem", "Persistent per-world notes. save name note (at=x,y,z optional), or del name, or nothing to list.", s("save")+","+s("note")+","+s("at")+","+s("del"))
    ) + "]";
    return j.replace((char)39, (char)34);
  }
}
