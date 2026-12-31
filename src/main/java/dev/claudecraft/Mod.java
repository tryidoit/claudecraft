package dev.claudecraft;
import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public class Mod implements ClientModInitializer {
  public static final class Cfg { public boolean autoEat = true, defend = true, mlg = true, dodge = true, respawn = true, gather = true, enabled = true, multiplayer = false, flee = true, instant = false, retaliate = false, gear = true, commands = true; public int vertical = 8, port = 25599, wait = 55; public String token; }
  static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
  static final String NL = String.valueOf((char)10);
  public static Cfg cfg = new Cfg();
  static final Path CFG = FabricLoader.getInstance().getConfigDir().resolve("claudecraft.json");
  static final Path HOME = Path.of(System.getProperty("user.home"), ".claudecraft");
  static final ArrayDeque<String> events = new ArrayDeque<>();
  static long lastCall = 0;
  private static int deadTicks;
  static KeyMapping panic;
  static boolean openMenu, openAi, hint;

  static Minecraft mc() { return Minecraft.getInstance(); }
  static synchronized void event(String s) {
    if (s.length() > 140) s = s.substring(0, 140);
    if (s.equals(events.peekLast())) return;
    events.add(s);
    // game messages are mostly noise: keep the last three of them
    int msgs = 0; for (String e : events) if (e.startsWith("msg ")) msgs++;
    for (var it = events.iterator(); msgs > 3 && it.hasNext(); ) if (it.next().startsWith("msg ")) { it.remove(); msgs--; }
    while (events.size() > 8) events.poll();
  }
  static synchronized String drain() {
    if (events.isEmpty()) return "";
    String s = NL + "!" + String.join(NL + "!", events); events.clear(); return s;
  }
  /** all or nothing: a game killed mid-write must not leave half a file behind */
  static void write(Path f, CharSequence text) throws IOException {
    Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
    Files.writeString(tmp, text);
    Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
  }
  public static void save() { try { write(CFG, GSON.toJson(cfg)); } catch (IOException e) { e.printStackTrace(); } }
  private static Boolean focus;
  private static boolean buried;
  private static long backupRetry;
  static void say(String s) { if (mc().player != null) mc().player.sendSystemMessage(Component.literal("[ClaudeCraft] " + s)); }

  @Override public void onInitializeClient() {
    try { if (Files.exists(CFG)) cfg = GSON.fromJson(Files.readString(CFG), Cfg.class); } catch (Exception e) { e.printStackTrace(); }
    if (cfg.token == null) cfg.token = UUID.randomUUID().toString();
    save();
    Setup.refresh();
    panic = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.claudecraft.stop", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, KeyMapping.Category.MISC));
    Brand.quietStartup();
    ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> Commands.register(dispatcher));
    ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> { try { Auto.stop("left world"); } catch (Exception e) { e.printStackTrace(); } Backup.leave(); Backup.forget(); if (focus != null) { client.options.pauseOnLostFocus = focus; focus = null; } }));
    net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
      if (screen instanceof net.minecraft.client.gui.screens.options.OptionsScreen)
        net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(net.minecraft.client.gui.components.Button.builder(Component.literal("ClaudeCraft"), b -> client.gui.setScreen(new SettingsScreen(screen))).bounds(4, 4, 80, 20).build());
    });
    ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(Backup::claim));
    ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(Inventories::resume));
    ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> { if (!Files.exists(Setup.bridge())) hint = true; });
    ClientReceiveMessageEvents.GAME.register((msg, overlay) -> { if (!overlay && !msg.getString().startsWith("[ClaudeCraft]")) event("msg " + msg.getString()); });
    ClientReceiveMessageEvents.CHAT.register((msg, signed, sender, params, time) -> event("chat " + msg.getString()));
    ClientTickEvents.END_CLIENT_TICK.register(client -> {
      DevWorld.tick(client); while (panic.consumeClick()) { cfg.enabled = !cfg.enabled; Bot.stop("stopped by player"); Auto.stop("stopped by player"); save(); say(cfg.enabled ? "Claude enabled" : "Claude stopped. Press again to allow."); }
      if (client.player != null) Brand.route();
      if (openAi) { openAi = false; client.gui.setScreen(new AiScreen(null)); }
      if (openMenu) { openMenu = false; client.gui.setScreen(new SettingsScreen(null)); }
      if (hint && client.player != null) { hint = false; say("Type /claudecraft to connect Claude."); }
      if (BackupScreen.pending != null) { var run = BackupScreen.pending; BackupScreen.pending = null; run.run(); }
      Backup.tick();
      Pvp.reflex();
      if (client.player == null || !client.player.isDeadOrDying()) deadTicks = 0;
      // dying ends the job: carrying on from the respawn point with no kit walks back into what killed it
      if (client.player == null || !client.player.isDeadOrDying()) buried = false;
      else if (!buried && deadTicks == 0) {
        buried = true;
        if (Auto.active()) Auto.died();
        else if (Project.running()) { Auto.unpause(); Project.grave(client.player.blockPosition(), World.dim(), false); }
      }
      // ClaudeCraft: altoclef only respawns while its own task runs, so do it for every other job
      if (cfg.respawn && client.player != null && client.player.isDeadOrDying() && ++deadTicks > 40 && (Auto.active() || Project.running() || System.currentTimeMillis() - lastCall < 600000)) { client.player.respawn(); client.gui.setScreen(null); event("respawned after dying"); }
      if (client.gui.screen() instanceof net.minecraft.client.gui.screens.DeathScreen && client.player != null && !client.player.isDeadOrDying()) client.gui.setScreen(null); // left over after a quick respawn
      if (Auto.active()) Auto.tick(); else if (!(cfg.enabled && client.player != null && Project.running() && Auto.idleGuard())) { project(client); rules(client); }
      if (client.player != null && client.player.tickCount % 40 == 0) Awake.set(Auto.active() || cfg.enabled && Project.running());
      Bot.tick();
    });
    net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
      if (level.isClientSide()) Stock.clicked(hit.getBlockPos());
      return net.minecraft.world.InteractionResult.PASS;
    });
    ClientTickEvents.END_CLIENT_TICK.register(client -> { if (client.player != null && client.player.tickCount % 5 == 0) Stock.tick(); });
    Thread t = new Thread(this::serve, "claudecraft-server"); t.setDaemon(true); t.start();
  }

  void serve() {
    try {
      ServerSocket ss;
      try { ss = new ServerSocket(cfg.port, 8, InetAddress.getLoopbackAddress()); }
      catch (IOException busy) { ss = new ServerSocket(0, 8, InetAddress.getLoopbackAddress()); }
      Files.createDirectories(HOME);
      JsonObject c = new JsonObject(); c.addProperty("port", ss.getLocalPort()); c.addProperty("token", cfg.token);
      Files.writeString(HOME.resolve("conn.json"), c.toString());
      while (true) { Socket s = ss.accept(); Thread t = new Thread(() -> handle(s)); t.setDaemon(true); t.start(); }
    } catch (IOException e) { e.printStackTrace(); }
  }

  void handle(Socket s) {
    try (s) {
      s.setSoTimeout(10000);
      BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
      JsonObject q = JsonParser.parseString(in.readLine()).getAsJsonObject();
      if (!cfg.token.equals(q.get("token").getAsString())) return;
      CompletableFuture<JsonObject> f = new CompletableFuture<>();
      mc().execute(() -> dispatch(q.get("tool").getAsString(), q.getAsJsonObject("args"), q.get("fresh").getAsBoolean(), f));
      JsonObject r;
      try { r = f.get(180, TimeUnit.SECONDS); } catch (Exception e) { mc().execute(() -> Bot.stop("timeout")); r = text("error: " + e); }
      Writer w = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8);
      w.write(r.toString()); w.write(10); w.flush();
    } catch (Exception e) { e.printStackTrace(); }
  }

  static JsonObject text(String s) { JsonObject o = new JsonObject(); o.addProperty("type", "text"); o.addProperty("text", s); return o; }
  static String str(JsonObject a, String k, String d) { return a.has(k) ? a.get(k).getAsString() : d; }
  static int num(JsonObject a, String k, int d) { return a.has(k) ? a.get(k).getAsInt() : d; }

  static void dispatch(String tool, JsonObject a, boolean fresh, CompletableFuture<JsonObject> f) {
    try {
      lastCall = System.currentTimeMillis();
      if (!cfg.enabled) { f.complete(text("The player has stopped Claude (stop key or settings). Wait for them.")); return; }
      if (mc().player == null || mc().level == null) { f.complete(text("Not in a world.")); return; }
      if (!mc().hasSingleplayerServer() && !cfg.multiplayer) { f.complete(text("Multiplayer is off. The player can allow it in Mod Menu > ClaudeCraft.")); return; }
      boolean changes = !a.has("help") && (tool.equals("project") && Set.of("start", "resume").contains(str(a, "action", "")) || tool.equals("do") && !str(a, "run", "").isBlank() || tool.equals("edit"));
      if (changes && Backup.needed()) { Backup.make(err -> { if (f.isDone()) return; if (err == null) dispatch(tool, a, fresh, f); else f.complete(text("err no world backup, so nothing was done: " + err)); }); return; }
      if (focus == null) focus = mc().options.pauseOnLostFocus;
      mc().options.pauseOnLostFocus = false;
      if (mc().gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) mc().gui.setScreen(null);
      World.anchor();
      String pre = fresh && !tool.equals("status") ? World.status() + memory() + NL : "";
      if (a.has("help")) { f.complete(text(Tools.help(str(a, "help", "")))); return; }
      Auto.callWait = num(a, "wait", 0);
      switch (tool) {
        case "project" -> {
          String action = str(a, "action", "status");
          String r = switch (action) {
            case "start" -> a.has("theme") && !a.has("stages") ? Project.template(str(a, "name", "project"), str(a, "theme", ""), str(a, "size", "")) : Project.start(str(a, "name", "project"), a.has("stages") ? a.getAsJsonArray("stages") : null);
            case "pause" -> Project.pause();
            case "resume" -> Project.resume();
            case "clear" -> Project.clear();
            default -> Project.status();
          };
          f.complete(text(pre + r + drain()));
        }
        case "status" -> f.complete(text(World.status() + memory() + (Auto.active() ? NL + "job running (do with empty run waits)" + Auto.doing() : "") + drain()));
        case "look" -> f.complete(text(pre + (region(a) ? region(a, num(a, "r", 8)) + drain() : (a.has("far") ? World.far(num(a, "far", 25)) : World.look(Math.min(32, num(a, "r", 8)), num(a, "up", cfg.vertical), num(a, "down", cfg.vertical))) + drain())));
        case "find" -> { String q = str(a, "q", ""), stored = q.isEmpty() ? "" : Stock.where(q); f.complete(text(pre + World.find(q, num(a, "n", 8)) + (stored.isEmpty() ? "" : NL + stored) + drain())); }
        case "inv" -> f.complete(text(pre + Inv.view(a.has("slots") && a.get("slots").getAsBoolean()) + drain()));
        case "do" -> Auto.task(str(a, "run", ""), a.has("stop") && a.get("stop").getAsBoolean(), r -> f.complete(text(pre + r + drain())));
        case "edit" -> Auto.task("edit " + (a.has("replace") && a.get("replace").getAsBoolean() ? "replace " : "") + (a.has("fast") && a.get("fast").getAsBoolean() ? "fast " : "") + "{" + str(a, "do", "") + "}", false, r -> f.complete(text(pre + r + drain())));
        case "shot" -> Inv.shot(Math.max(160, Math.min(1280, num(a, "w", 512))), f);
        default -> f.complete(text("unknown tool"));
      }
    } catch (Exception e) { e.printStackTrace(); f.complete(text("error: " + e.getMessage() + drain())); }
  }

  private static boolean region(JsonObject a) { return a.has("a") || a.has("states") || a.has("changes"); }
  private static String region(JsonObject a, int r) {
    var me = mc().player.blockPosition(); int d = Math.min(32, r);
    var from = a.has("a") ? World.pos(a.get("a").getAsString()) : me.offset(-d, -d, -d);
    var to = a.has("b") ? World.pos(a.get("b").getAsString()) : a.has("a") ? from : me.offset(d, d, d);
    return Region.look(from, to, a.has("states") && a.get("states").getAsBoolean(), a.has("changes") && a.get("changes").getAsBoolean());
  }
  static String changed() { String d = World.delta(); return d.isEmpty() ? "" : NL + d; }
  static Path memFile() {
    String k = mc().hasSingleplayerServer() ? Backup.world() : mc().getCurrentServer() != null ? mc().getCurrentServer().ip : "server";
    StringBuilder b = new StringBuilder();
    for (char ch : k.toCharArray()) b.append(Character.isLetterOrDigit(ch) || ch == '.' || ch == '-' ? ch : '_');
    return HOME.resolve("memory").resolve(b + ".json");
  }
  static JsonObject memLoad() {
    try { return JsonParser.parseString(Files.readString(memFile())).getAsJsonObject(); } catch (Exception e) { return new JsonObject(); }
  }
  static String memory() {
    JsonObject m = memLoad(); if (m.size() == 0) return "";
    StringBuilder b = new StringBuilder(NL + "memory:");
    for (var e : m.entrySet()) {
      JsonObject v = e.getValue().getAsJsonObject();
      if (e.getKey().startsWith("_")) { if (v.size() > 0) b.append(NL).append(e.getKey().substring(1)).append(": ").append(String.join(" ", v.keySet())); continue; }
      b.append(NL).append(e.getKey());
      if (v.has("x")) b.append(" @").append(v.get("x").getAsInt() - World.ox).append(',').append(v.get("y").getAsInt()).append(',').append(v.get("z").getAsInt() - World.oz).append(' ').append(v.get("dim").getAsString());
      if (v.has("note")) b.append(" ").append(v.get("note").getAsString());
    }
    return b.toString();
  }
  /** stores value under name (null deletes), at the top level or inside a group such as _rules */
  static void memPut(String group, String name, JsonObject value) throws IOException {
    JsonObject m = memLoad(), in = m;
    if (group != null) { if (!m.has(group)) m.add(group, new JsonObject()); in = m.getAsJsonObject(group); }
    if (value == null) in.remove(name); else in.add(name, value);
    Files.createDirectories(memFile().getParent());
    write(memFile(), GSON.toJson(m));
  }
  static String memGroup(String group) {
    JsonObject g = memLoad().getAsJsonObject(group);
    if (g == null || g.size() == 0) return "none";
    StringBuilder b = new StringBuilder();
    for (var e : g.entrySet()) {
      var v = e.getValue().getAsJsonObject();
      b.append(e.getKey()).append(v.has("when") ? " when " + v.get("when").getAsString() : v.has("args") ? " " + v.get("args").getAsString() : "").append(" {").append(v.has("do") ? v.get("do").getAsString() : "").append("} ");
    }
    return b.toString().trim();
  }
  private static int projectTicks;
  /** a saved project carries on by itself, with or without an AI connected */
  static void project(Minecraft client) {
    if (++projectTicks % 20 != 0 || !cfg.enabled || client.player == null || client.level == null || !Bot.idle()) return;
    if (!client.hasSingleplayerServer() && !cfg.multiplayer || !Project.running()) return;
    if (focus == null) focus = client.options.pauseOnLostFocus;
    client.options.pauseOnLostFocus = false;
    Project.tick();
  }

  private static int idleTicks;
  private static Jobs ruleHost;
  /** standing rules run while nothing else does, with or without an AI connected */
  static void rules(Minecraft client) {
    if (++idleTicks % 40 != 0 || !cfg.enabled || client.player == null || client.level == null || client.gui.screen() != null) return;
    if (!Bot.idle() || !client.hasSingleplayerServer() && !cfg.multiplayer || !memLoad().has("_rules")) return;
    World.anchor();
    if (ruleHost == null) ruleHost = new Jobs();
    if (Backup.needed()) { if (System.currentTimeMillis() >= backupRetry) Backup.make(err -> { if (err != null) backupRetry = System.currentTimeMillis() + 600_000; }); return; }
    String body = ruleHost.pending();
    if (body != null) Auto.start(body, "rule", null);
  }
}
