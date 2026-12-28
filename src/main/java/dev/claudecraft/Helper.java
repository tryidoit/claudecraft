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
  static final class Cfg { String key = "", model = "claude-haiku-5-5", url = "https://api.anthropic.com/v1/messages"; }
  static final String NOTICE = "Simple helper AI, NOT full Claude: it only turns a short request into basic commands. It cannot design builds, chat or plan.";
  private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("claudecraft-ai.json");
  private static final Set<String> ALLOWED = Set.of("get", "goto", "follow", "deposit", "stash", "food", "meat", "equip", "locate_structure", "hero", "gamer", "stop");
  private static final String PROMPT = "You turn a Minecraft player request into commands. Reply with ONLY the command line, nothing else. Commands: get <item_id> <count> | goto <x> <y> <z> | follow <player> | deposit | stash | food <amount> | meat <amount> | equip <item_id> | locate_structure <stronghold or desert_temple> | hero (kill hostile mobs) | gamer (beat the game) | stop. Join up to 3 with ; . Use lowercase item ids like oak_log. If it needs building, designing, talking or anything else, reply UNSUPPORTED.";

  static Cfg load() {
    try { Cfg c = Mod.GSON.fromJson(Files.readString(FILE), Cfg.class); if (c != null) return c; } catch (Exception e) { }
    return new Cfg();
  }
  static void save(Cfg c) { try { Files.writeString(FILE, Mod.GSON.toJson(c)); } catch (Exception e) { e.printStackTrace(); } }

  static void ask(String request) {
    Cfg c = load();
    if (c.key.isBlank()) { Mod.say("No API key yet. Use /cc key. " + NOTICE); return; }
    if (!Mod.cfg.enabled) { Mod.say("Stopped with K. Press K again to allow actions."); return; }
    Mod.say(NOTICE);
    boolean claude = c.url.contains("anthropic");
    JsonObject user = new JsonObject(); user.addProperty("role", "user"); user.addProperty("content", request);
    JsonArray msgs = new JsonArray(); JsonObject body = new JsonObject();
    body.addProperty("model", c.model); body.addProperty("max_tokens", 100);
    if (claude) body.addProperty("system", PROMPT);
    else { JsonObject sys = new JsonObject(); sys.addProperty("role", "system"); sys.addProperty("content", PROMPT); msgs.add(sys); }
    msgs.add(user); body.add("messages", msgs);
    try {
      var b = HttpRequest.newBuilder(URI.create(c.url)).timeout(Duration.ofSeconds(30)).header("content-type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
      if (claude) b.header("x-api-key", c.key).header("anthropic-version", "2023-06-01"); else b.header("authorization", "Bearer " + c.key);
      HttpClient.newHttpClient().sendAsync(b.build(), HttpResponse.BodyHandlers.ofString()).whenComplete((r, err) -> Mod.mc().execute(() -> answer(r, err, claude)));
    } catch (Exception e) { Mod.say("Bad helper settings: " + e.getMessage()); }
  }

  private static void answer(HttpResponse<String> r, Throwable err, boolean claude) {
    if (err != null) { Mod.say("Could not reach the AI: " + err.getMessage()); return; }
    if (r.statusCode() != 200) { Mod.say("The AI service refused (HTTP " + r.statusCode() + "). Check key and model with /cc key."); return; }
    String text = "";
    try {
      JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
      if (claude) { for (JsonElement e : o.getAsJsonArray("content")) if (e.getAsJsonObject().has("text")) text += e.getAsJsonObject().get("text").getAsString(); }
      else text = o.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
    } catch (Exception e) { Mod.say("Unreadable reply from the AI."); return; }
    String cmd = text.trim().toLowerCase();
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
