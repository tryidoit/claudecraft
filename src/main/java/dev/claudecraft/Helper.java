package dev.claudecraft;

import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/** Optional simple helper: turns one plain-English request into ClaudeCraft commands with the player's own API key. */
final class Helper {
  private static final String MODEL = "claude-haiku-5-5", URL = "https://api.anthropic.com/v1/messages";
  static final class Cfg { String key = "", model = MODEL, url = URL; }
  static final String NOTICE = "Simple helper AI, NOT full Claude: it only turns a short request into basic commands. It cannot design builds, chat or plan.";
  private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("claudecraft-ai.json");
  private static final Set<String> ALLOWED = Set.of("get", "goto", "follow", "deposit", "stash", "food", "meat", "equip", "locate_structure", "hero", "gamer", "stop");
  private static final String PROMPT = "You turn a Minecraft player request into commands. Reply with ONLY the command line, nothing else. Commands: get <item_id> <count> | goto <x> <y> <z> | follow <player> | deposit | stash | food <amount> | meat <amount> | equip <item_id> | locate_structure <stronghold or desert_temple> | hero (kill hostile mobs) | gamer (beat the game) | stop. Join up to 3 with ; . Use lowercase item ids like oak_log. If it needs building, designing, talking or anything else, reply UNSUPPORTED.";

  static Cfg load() {
    try { Cfg c = Mod.GSON.fromJson(Files.readString(FILE), Cfg.class); if (c != null) return c; } catch (Exception e) { }
    return new Cfg();
  }
  static void save(Cfg c) { try { Files.writeString(FILE, Mod.GSON.toJson(c)); } catch (Exception e) { e.printStackTrace(); } }

  /** The full endpoint for whatever was entered: a base address gets the chat path added. */
  static String endpoint(Cfg c) {
    String u = c.url.trim();
    if (u.isEmpty()) u = URL;
    if (u.equals(URL) && c.key.startsWith("freellmapi-")) u = "http://localhost:3001/v1";  // its default local server
    if (!u.contains("://")) u = (u.startsWith("localhost") || u.startsWith("127.") ? "http://" : "https://") + u;
    if (u.contains("?")) return u;
    while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
    if (u.endsWith("/chat/completions") || u.endsWith("/messages")) return u;
    String path = URI.create(u).getPath();
    if (path == null || path.isEmpty()) u += "/v1";
    return u + (u.contains("anthropic.com") ? "/messages" : "/chat/completions");
  }
  static void ask(String request) {
    Cfg c = load();
    String url;
    try { url = endpoint(c); } catch (Exception e) { Mod.say("Bad API address. Check /cc key."); return; }
    boolean own = !url.equals(URL);  // local servers may need no key
    if (c.key.isBlank() && !own) { Mod.say("No API key yet. Use /cc key. " + NOTICE); return; }
    if (!own && !c.key.startsWith("sk-ant-")) { Mod.say("That is not an Anthropic key. In /cc key, also set the API address and model of your provider."); return; }
    if (!Mod.cfg.enabled) { Mod.say("Stopped with K. Press K again to allow actions."); return; }
    Mod.say(NOTICE);
    boolean claude = url.split("[?]")[0].endsWith("/messages");
    JsonObject user = new JsonObject(); user.addProperty("role", "user"); user.addProperty("content", request);
    JsonArray msgs = new JsonArray(); JsonObject body = new JsonObject();
    body.addProperty("model", c.key.startsWith("freellmapi-") && c.model.equals(MODEL) ? "auto" : c.model);
    // max_tokens is required by the Anthropic format; some OpenAI-style models refuse it
    if (claude) { body.addProperty("max_tokens", 500); body.addProperty("system", PROMPT); }
    else { JsonObject sys = new JsonObject(); sys.addProperty("role", "system"); sys.addProperty("content", PROMPT); msgs.add(sys); }
    msgs.add(user); body.add("messages", msgs);
    try {
      var b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("content-type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
      if (claude) b.header("anthropic-version", "2023-06-01");
      if (!c.key.isBlank()) {
        if (claude) b.header("x-api-key", c.key);
        if (!url.contains("anthropic.com")) b.header("authorization", "Bearer " + c.key);
        if (url.contains(".azure.com")) b.header("api-key", c.key);
      }
      // HTTP/1.1: many local servers mishandle the HTTP/2 upgrade request
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build().sendAsync(b.build(), HttpResponse.BodyHandlers.ofString())
        .whenComplete((r, err) -> Mod.mc().execute(() -> answer(r, err, claude)));
    } catch (Exception e) { Mod.say("Bad helper settings: " + e.getMessage()); }
  }
  private static void answer(HttpResponse<String> r, Throwable err, boolean claude) {
    if (err != null) { Mod.say("Could not reach the AI: " + err.getMessage()); return; }
    if (r.statusCode() != 200) { Mod.say("The AI service refused (HTTP " + r.statusCode() + "). Check key, address and model with /cc key."); return; }
    String text = "";
    try {
      JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
      if (claude) { for (JsonElement e : o.getAsJsonArray("content")) if (e.getAsJsonObject().has("text")) text += e.getAsJsonObject().get("text").getAsString(); }
      else text = o.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
    } catch (Exception e) { Mod.say("Unreadable reply from the AI."); return; }
    // reasoning models may think out loud or wrap the line in backticks
    String cmd = text.replaceAll("(?s)<think>.*?</think>", "").replace("`", "").trim().toLowerCase();
    String[] parts = cmd.split(";");
    boolean good = parts.length <= 3 && cmd.length() < 200;
    for (String s : parts) good &= ALLOWED.contains(s.trim().split(" ")[0]);
    if (!good) { Mod.say("The simple helper cannot do that. Try /cc help, or ask full Claude through the desktop app."); return; }
    if (cmd.equals("stop")) { Auto.stop("stopped by player"); return; }
    String run = cmd;
    Runnable go = () -> { if (Mod.mc().player == null || !Mod.cfg.enabled) return; Mod.say("Running: " + run); Auto.task(run, false, null); };
    if (Backup.needed()) Backup.make(failed -> { if (failed == null) go.run(); }); else go.run();
  }
}
