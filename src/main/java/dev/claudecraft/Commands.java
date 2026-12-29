package dev.claudecraft;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

final class Commands {
  static final String[][] LIST = {
    {"get", "get", "<item> [count]", "collect or craft an item"},
    {"goto", "goto", "<x> <y> <z>", "travel there"},
    {"follow", "follow", "<player>", "follow a player"},
    {"deposit", "deposit", "", "put items in a chest"},
    {"stash", "stash", "<x y z x y z>", "store items inside an area"},
    {"food", "food", "<amount>", "collect food"},
    {"meat", "meat", "<amount>", "collect meat"},
    {"equip", "equip", "<item>", "wear or hold an item"},
    {"find", "locate_structure", "<structure>", "locate a structure"},
    {"fight", "hero", "", "hunt hostile mobs"},
    {"pvp", "pvp", "<player|nearest>", "fight a player"},
    {"beatgame", "gamer", "", "play through to the end"},
    {"run", "", "<commands>", "several at once, joined with ;"},
  };

  static void register(CommandDispatcher<FabricClientCommandSource> d) {
    for (String name : new String[] {"claudecraft", "cc"}) {
      var root = ClientCommands.literal(name).executes(c -> { Mod.openMenu = true; return 1; });
      for (String[] e : LIST) {
        var node = ClientCommands.literal(e[0]);
        if (!e[1].isEmpty()) node.executes(c -> run(e[1]));
        if (!e[2].isEmpty()) node.then(ClientCommands.argument("args", StringArgumentType.greedyString())
          .suggests((c, b) -> e[0].equals("get") || e[0].equals("equip")
            ? Shim.suggest(net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream().map(i -> i.getPath()), b) : b.buildFuture())
          .executes(c -> run((e[1] + " " + args(e[0], StringArgumentType.getString(c, "args"))).trim())));
        root.then(node);
      }
      root.then(ClientCommands.literal("stop").executes(c -> { Mod.mc().execute(() -> { Project.pause(); Auto.stop("stopped by player"); Bot.stop("stopped by player"); Mod.say("Stopped."); }); return 1; }));
      root.then(ClientCommands.literal("project").executes(c -> { Mod.mc().execute(() -> Mod.say(Project.status())); return 1; })
        .then(ClientCommands.literal("resume").executes(c -> { Mod.mc().execute(() -> Mod.say(Project.resume())); return 1; }))
        .then(ClientCommands.literal("clear").executes(c -> { Mod.mc().execute(() -> Mod.say(Project.clear())); return 1; })));
      root.then(ClientCommands.literal("inventory").executes(c -> { Mod.mc().execute(() -> Inventories.list(0)); return 1; })
        .then(ClientCommands.literal("page").then(ClientCommands.argument("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
          .executes(c -> { int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "n"); Mod.mc().execute(() -> Inventories.list(n - 1)); return 1; })))
        .then(ClientCommands.literal("restore").then(ClientCommands.argument("id", StringArgumentType.word())
          .executes(c -> { String id = StringArgumentType.getString(c, "id"); Mod.mc().execute(() -> Inventories.restore(id)); return 1; })))
        .then(ClientCommands.literal("keep").executes(c -> { Mod.mc().execute(() -> Mod.say("Kept. The old one stays in /cc inventory.")); return 1; })));
      root.then(ClientCommands.literal("help").executes(c -> { help(); return 1; }));
      root.then(ClientCommands.literal("key").executes(c -> { Mod.openAi = true; return 1; }));
      root.then(ClientCommands.literal("ai").then(ClientCommands.argument("request", StringArgumentType.greedyString())
        .executes(c -> { String q = StringArgumentType.getString(c, "request"); Mod.mc().execute(() -> Helper.ask(q)); return 1; })));
      d.register(root);
    }
  }

  /** get rotten flesh 5 -> get rotten_flesh 5 */
  static String args(String name, String a) {
    if (!name.equals("get") && !name.equals("equip")) return a;
    return a.trim().replaceAll("(?<=[a-z]) +(?=[a-z])", "_");
  }
  private static int run(String cmd) {
    Mod.mc().execute(() -> {
      if (Mod.mc().player == null) return;
      if (!Mod.cfg.enabled) { Mod.say("Stopped with K. Press K again to allow actions."); return; }
      if (!Mod.mc().hasSingleplayerServer() && !Mod.cfg.multiplayer) { Mod.say("Turn on Play on servers in /cc settings first."); return; }
      if (Backup.needed()) { Backup.make(err -> { if (err == null) run(cmd); }); return; }
      Mod.say("Running: " + cmd);
      Auto.task(cmd, false, null);
    });
    return 1;
  }

  static void help() {
    for (String[] e : LIST) Mod.say("/cc " + e[0] + " " + e[2] + " - " + e[3]);
    Mod.say("/cc inventory - past inventories from before creative AI work");
    Mod.say("/cc stop, or press K. /cc ai <plain English> (simple helper, set up with /cc key).");
  }
}
