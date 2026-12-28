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
  public static final class Cfg { public boolean autoEat = true, defend = true, mlg = true, dodge = true, respawn = true, gather = true, enabled = true, multiplayer = false, flee = true, commands = true; public int vertical = 8, port = 25599, wait = 55; public String token; }
  static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
  static final String NL = String.valueOf((char)10);
  public static Cfg cfg = new Cfg();
  static final Path CFG = FabricLoader.getInstance().getConfigDir().resolve("claudecraft.json");
  static final Path HOME = Path.of(System.getProperty("user.home"), ".claudecraft");
  static final ArrayDeque<String> events = new ArrayDeque<>();
  static long lastCall = 0;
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
  public static void save() { try { Files.writeString(CFG, GSON.toJson(cfg)); } catch (IOException e) { e.printStackTrace(); } }
  private static Boolean focus;
  static void say(String s) { if (mc().player != null) mc().player.sendSystemMessage(Component.literal("[ClaudeCraft] " + s)); }

  @Override public void onInitializeClient() {
    try { if (Files.exists(CFG)) cfg = GSON.fromJson(Files.readString(CFG), Cfg.class); } catch (Exception e) { e.printStackTrace(); }
    if (cfg.token == null) cfg.token = UUID.randomUUID().toString();
    save();
    panic = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.claudecraft.stop", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, KeyMapping.Category.MISC));
    Brand.quietStartup();
    ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> Commands.register(dispatcher));
    ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> { Backup.leave(); Backup.forget(); if (focus != null) { client.options.pauseOnLostFocus = focus; focus = null; } }));
    net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
      if (screen instanceof net.minecraft.client.gui.screens.options.OptionsScreen)
        net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(net.minecraft.client.gui.components.Button.builder(Component.literal("ClaudeCraft"), b -> client.gui.setScreen(new SettingsScreen(screen))).bounds(4, 4, 80, 20).build());
    });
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
      if (Auto.active()) Auto.tick(); else Bot.tick();
    });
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
      boolean changes = tool.equals("act") || tool.equals("go") || tool.equals("key") || tool.equals("build") || tool.equals("task") && !str(a, "run", "").isBlank() && !(a.has("stop") && a.get("stop").getAsBoolean());
      if (changes && Backup.needed()) { Backup.make(err -> { if (f.isDone()) return; if (err == null) dispatch(tool, a, fresh, f); else f.complete(text("err no world backup, so nothing was done: " + err)); }); return; }
      if (focus == null) focus = mc().options.pauseOnLostFocus;
      mc().options.pauseOnLostFocus = false;
      if (mc().gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) mc().gui.setScreen(null);
      World.anchor();
      String pre = fresh && !tool.equals("status") ? World.status() + memory() + NL : "";
      if (Auto.active() && (tool.equals("go") || tool.equals("act") || tool.equals("key"))) Auto.stop("replaced by " + tool);
      if (changes && !tool.equals("build") && !tool.equals("task")) Backup.hold(false);
      switch (tool) {
        case "status" -> f.complete(text(World.status() + memory() + drain()));
        case "look" -> f.complete(text(pre + (a.has("far") ? World.far(num(a, "far", 25)) : World.look(Math.min(32, num(a, "r", 8)), num(a, "up", cfg.vertical), num(a, "down", cfg.vertical))) + drain()));
        case "find" -> f.complete(text(pre + World.find(str(a, "q", ""), num(a, "n", 8)) + drain()));
        case "inv" -> f.complete(text(pre + Inv.view(a.has("slots") && a.get("slots").getAsBoolean()) + drain()));
        case "go" -> Bot.go(str(a, "to", ""), str(a, "mode", "auto"), a.has("dig") && a.get("dig").getAsBoolean(), num(a, "near", 1), r -> { Backup.releaseSoon(); f.complete(text(pre + r + changed() + drain())); });
        case "act" -> Bot.act(str(a, "do", ""), r -> { Backup.releaseSoon(); f.complete(text(pre + r + changed() + drain())); });
        case "key" -> Bot.key(str(a, "q", ""), str(a, "run", null), num(a, "hold", 1), r -> { Backup.releaseSoon(); f.complete(text(pre + r + drain())); });
        case "shot" -> Inv.shot(Math.max(160, Math.min(1280, num(a, "w", 512))), f);
        case "mem" -> f.complete(text(pre + mem(a)));
        case "task" -> Auto.task(str(a, "run", ""), a.has("stop") && a.get("stop").getAsBoolean(), r -> f.complete(text(pre + r + drain())));
        case "build" -> Auto.build(str(a, "origin", ""), str(a, "palette", ""), str(a, "blocks", ""), a.has("fast") && a.get("fast").getAsBoolean(), a.has("replace") && a.get("replace").getAsBoolean(), r -> f.complete(text(pre + r + drain())));
        default -> f.complete(text("unknown tool"));
      }
    } catch (Exception e) { e.printStackTrace(); f.complete(text("error: " + e.getMessage() + drain())); }
  }

  static String changed() { String d = World.delta(); return d.isEmpty() ? "" : NL + d; }
  static Path memFile() {
    String k = mc().hasSingleplayerServer() ? mc().getSingleplayerServer().getWorldData().getLevelName() : mc().getCurrentServer() != null ? mc().getCurrentServer().ip : "server";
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
      b.append(NL).append(e.getKey());
      if (v.has("x")) b.append(" @").append(v.get("x").getAsInt() - World.ox).append(',').append(v.get("y").getAsInt()).append(',').append(v.get("z").getAsInt() - World.oz).append(' ').append(v.get("dim").getAsString());
      if (v.has("note")) b.append(" ").append(v.get("note").getAsString());
    }
    return b.toString();
  }
  static String mem(JsonObject a) throws IOException {
    JsonObject m = memLoad();
    if (a.has("del")) m.remove(a.get("del").getAsString());
    else if (a.has("save")) {
      JsonObject v = new JsonObject();
      if (a.has("note")) v.add("note", a.get("note"));
      if (a.has("at")) { var p = World.pos(a.get("at").getAsString()); v.addProperty("x", p.getX()); v.addProperty("y", p.getY()); v.addProperty("z", p.getZ()); v.addProperty("dim", World.dim()); }
      m.add(a.get("save").getAsString(), v);
    } else return m.size() == 0 ? "no memory" : memory().trim();
    Files.createDirectories(memFile().getParent());
    Files.writeString(memFile(), GSON.toJson(m));
    return "ok";
  }
}
