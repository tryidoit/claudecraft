package dev.claudecraft;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;

/** A long job made of named stages, saved per world so it carries on without the AI and after a restart. */
final class Project {
  private static final long[] RETRY_MS = {60_000, 300_000, 900_000};
  private static JsonObject data;
  private static Path loaded;
  private static long waitUntil;

  private static Path file() { Path m = Mod.memFile(); return m.resolveSibling(m.getFileName().toString().replace(".json", ".project.json")); }

  private static JsonObject data() {
    Path f = file();
    if (!f.equals(loaded)) {
      loaded = f; waitUntil = System.currentTimeMillis() + 10_000;
      try { data = JsonParser.parseString(Files.readString(f)).getAsJsonObject(); } catch (Exception e) { data = null; }
      if (data != null && state().equals("running")) Mod.say("Resuming project " + data.get("name").getAsString() + ". /cc stop pauses it.");
    }
    return data;
  }

  private static void save() {
    try {
      Files.createDirectories(loaded.getParent());
      Path tmp = loaded.resolveSibling(loaded.getFileName() + ".tmp");
      Files.writeString(tmp, Mod.GSON.toJson(data));
      Files.move(tmp, loaded, StandardCopyOption.REPLACE_EXISTING);
    } catch (Exception e) { e.printStackTrace(); }
  }

  private static String state() { return data.get("state").getAsString(); }
  private static JsonArray stages() { return data.getAsJsonArray("stages"); }
  static boolean running() { return data() != null && state().equals("running"); }

  /** a built in themed base: the stages are written here, so the AI sends one short call */
  static String template(String name, String theme, String size) {
    theme = theme.toLowerCase(java.util.Locale.ROOT);
    if (!Theme.known(theme)) return "err themes: " + Theme.names() + "; for another one send your own stages";
    // the wood that grows here beats the theme's favourite, or gathering walks for ever
    String wood = Theme.wood(theme);
    if (!Work.treeNear(wood)) for (String kind : new String[] {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "cherry"}) if (Work.treeNear(kind)) { wood = kind; break; }
    JsonArray list = new JsonArray();
    boolean creative = Mod.mc().player != null && Mod.mc().player.getAbilities().instabuild;
    for (var t : Theme.stages(theme, wood, "huge".equals(size))) {
      // breaking drops nothing in creative, so there is nothing to gather and no need to eat
      if (creative && (t.name().equals("tools") || t.name().equals("food"))) continue;
      JsonObject s = new JsonObject(); s.addProperty("name", t.name()); s.addProperty("do", t.program()); s.addProperty("optional", t.optional()); list.add(s);
    }
    return start(name.equals("project") ? theme + "-base" : name, list) + " Wood: " + wood + ".";
  }

  static String start(String name, JsonArray stages) {
    if (stages == null || stages.isEmpty()) return "err give stages: [{name, do, optional}]";
    JsonArray list = new JsonArray();
    for (var e : stages) {
      JsonObject in = e.getAsJsonObject(), s = new JsonObject();
      if (!in.has("do")) return "err every stage needs a do program";
      String program = in.get("do").getAsString();
      try { Script.parse(program); } catch (RuntimeException x) { return "err stage " + (list.size() + 1) + ": " + x.getMessage() + ", nothing was started"; }
      // a name the catalogue lacks would only fail later, four times over, and block the project
      for (var m = java.util.regex.Pattern.compile("(^|[;{}]) *get +([a-z0-9_]+)").matcher(program); m.find(); )
        if (!adris.altoclef.TaskCatalogue.taskExists(m.group(2))) return "err stage " + (list.size() + 1) + ": cannot get '" + m.group(2) + "'" + (m.group(2).equals("food") ? ", the command is: food 40" : ", use a real item id") + ", nothing was started";
      s.addProperty("name", in.has("name") ? in.get("name").getAsString() : "stage" + (list.size() + 1));
      s.addProperty("do", program);
      s.addProperty("optional", in.has("optional") && in.get("optional").getAsBoolean());
      s.addProperty("status", "todo"); s.addProperty("tries", 0);
      list.add(s);
    }
    if (running()) Auto.stop("replaced");
    clear();
    data = new JsonObject(); data.addProperty("name", name); data.addProperty("state", "running"); data.add("stages", list);
    var me = Mod.mc().player;
    if (me != null) data.addProperty("home", me.blockPosition().getX() + " " + me.blockPosition().getY() + " " + me.blockPosition().getZ() + " " + World.dim()); data.add("anchors", new JsonObject());
    waitUntil = 0; save();
    return "started project " + name + ", " + list.size() + " stages. It runs on its own and resumes after a restart once the world is open again; no need to wait or poll.";
  }

  /** where the project was started, in that dimension: "~" in every stage counts from here, wherever gathering left the bot */
  static BlockPos home() {
    if (!running() || !data.has("home")) return null;
    String[] h = data.get("home").getAsString().split(" ");
    return h[3].equals(World.dim()) ? new BlockPos(Integer.parseInt(h[0]), Integer.parseInt(h[1]), Integer.parseInt(h[2])) : null;
  }
  static String status() {
    if (data() == null) return "no project";
    int done = 0; StringBuilder b = new StringBuilder();
    for (var e : stages()) {
      JsonObject s = e.getAsJsonObject(); String st = s.get("status").getAsString();
      if (st.equals("done")) { done++; continue; }
      if (st.equals("todo") && !s.has("error")) continue;
      b.append(Mod.NL).append(s.get("name").getAsString()).append(' ').append(st);
      if (s.has("error")) b.append(": ").append(s.get("error").getAsString());
    }
    return "project " + data.get("name").getAsString() + " " + state() + ", " + done + "/" + stages().size() + " stages done" + b;
  }

  static String pause() {
    if (data() == null) return "no project";
    if (state().equals("running")) { data.addProperty("state", "paused"); save(); Auto.stop("stopped"); }
    return status();
  }

  static String resume() {
    if (data() == null) return "no project";
    for (var e : stages()) { JsonObject s = e.getAsJsonObject(); if (!s.get("status").getAsString().equals("done")) { s.addProperty("status", "todo"); s.addProperty("tries", 0); s.remove("error"); } }
    data.remove("secondPass"); data.addProperty("state", "running"); waitUntil = 0; save();
    return status();
  }

  static void forget() { data = null; loaded = null; }
  static String clear() {
    if (data() == null) return "no project";
    if (state().equals("running")) { data.addProperty("state", "paused"); Auto.stop("stopped"); }
    try { Files.deleteIfExists(loaded); for (Path p : plans()) Files.deleteIfExists(p); } catch (Exception e) { e.printStackTrace(); }
    data = null;
    return "project cleared";
  }

  /** called a few times a second while nothing else runs */
  static void tick() {
    if (!running() || System.currentTimeMillis() < waitUntil) return;
    if (Backup.needed()) { waitUntil = System.currentTimeMillis() + 5000; Backup.make(err -> { if (err != null && data != null) { data.addProperty("state", "paused"); save(); Mod.event("project paused, no world backup: " + err); Mod.say("Project paused: the world backup failed (" + err + "). Fix that, then resume it."); } }); return; }
    for (var e : stages()) {
      JsonObject s = e.getAsJsonObject();
      if (!s.get("status").getAsString().equals("todo")) continue;
      World.anchor();
      if (Mod.mc().player == null || Mod.mc().player.isDeadOrDying()) return;
      if (data.has("grave")) {
        // kept until fetched, two attempts at most
        int n = data.has("graveTries") ? data.get("graveTries").getAsInt() : 0;
        if (n < 2) {
          String at = data.get("grave").getAsString(); data.addProperty("graveTries", n + 1); save();
          Auto.start("recover " + at, "recover", null);
          return;
        }
        data.remove("grave"); save();
      }
      if (data.has("lost")) {
        // whatever the walk back did not bring is made again
        data.remove("lost"); save();
        StringBuilder again = new StringBuilder();
        if (data.has("kit")) for (var k : data.getAsJsonArray("kit"))
          if (Jobs.count(k.getAsString()) == 0) again.append(again.length() == 0 ? "" : "; ").append("get ").append(k.getAsString()).append(" 1");
        if (again.length() > 0) { Auto.start(again.toString(), "kit", null); return; }
      }
      kit();
      Auto.start(s.get("do").getAsString(), "project:" + s.get("name").getAsString(), null);
      return;
    }
    boolean failed = false;
    for (var e : stages()) failed |= e.getAsJsonObject().get("status").getAsString().equals("failed");
    if (failed && !data.has("secondPass")) {
      // what was skipped gets one more round: later stages often bring what it lacked
      data.addProperty("secondPass", true);
      for (var e : stages()) { JsonObject s = e.getAsJsonObject(); if (s.get("status").getAsString().equals("failed")) { s.addProperty("status", "todo"); s.addProperty("tries", 0); } }
      save(); return;
    }
    data.addProperty("state", "done"); save();
    String end = "project " + data.get("name").getAsString() + (failed ? " finished with skipped stages" : " finished");
    Mod.event(end); Mod.say(end);
  }

  /** where the kit was dropped, so the next turn goes and gets it before going on */
  static void grave(BlockPos at, String dim, boolean again) {
    if (data() == null) return;
    data.addProperty("lost", true); save();
    // dying on the way back leaves the first spot: that is where the kit is
    if (again && data.has("grave")) return;
    data.addProperty("graveTries", 0);
    if (at.getY() < Mod.mc().level.getMinY()) data.remove("grave");
    else data.addProperty("grave", at.getX() + " " + at.getY() + " " + at.getZ() + " " + dim);
    save();
  }
  /** the tools carried now, to know what to make again after a death */
  static void kit() {
    var p = Mod.mc().player;
    if (!running() || data.has("lost") || p.isDeadOrDying()) return;
    var have = new java.util.TreeSet<String>();
    var inv = p.getInventory();
    for (int i = 0; i < inv.getContainerSize(); i++) {
      if (inv.getItem(i).isEmpty()) continue;
      String n = Inv.name(inv.getItem(i)).replace("water_bucket", "bucket");
      if (n.matches(".*_(pickaxe|sword|axe|shovel)|shield|bucket|flint_and_steel") && adris.altoclef.TaskCatalogue.taskExists(n)) have.add(n);
    }
    if (have.isEmpty()) return;
    JsonArray a = new JsonArray(); have.forEach(a::add);
    if (!a.equals(data.get("kit"))) { data.add("kit", a); save(); }
  }
  /** a new high for one edit of the current stage */
  static void reached(String edit, int n) {
    if (!running()) return;
    for (var e : stages()) {
      JsonObject s = e.getAsJsonObject();
      if (!s.get("status").getAsString().equals("todo")) continue;
      if (n > (s.has("best" + edit) ? s.get("best" + edit).getAsInt() : 0)) { s.addProperty("best" + edit, n); s.addProperty("moved", true); save(); }
      return;
    }
  }

  static void recovered() { if (data() != null && data.has("grave")) { data.remove("grave"); save(); } }
  /** the outcome of a stage, from Auto */
  static void finished(String stage, String head) {
    if (data() == null || head.startsWith("replaced") || head.startsWith("left world")) return;
    for (var e : stages()) {
      JsonObject s = e.getAsJsonObject();
      if (!s.get("name").getAsString().equals(stage) || !s.get("status").getAsString().equals("todo")) continue;
      boolean moved = s.remove("moved") != null;
      if (head.startsWith("ok")) { s.addProperty("status", "done"); s.remove("error"); }
      else if (head.startsWith("stopped")) data.addProperty("state", "paused");
      else if (head.startsWith("err! died") && (s.has("deaths") ? s.get("deaths").getAsInt() : 0) < 3) {
        // a death is not the stage failing: fetch the kit and try again at once
        s.addProperty("deaths", (s.has("deaths") ? s.get("deaths").getAsInt() : 0) + 1); s.addProperty("error", head); waitUntil = 0;
      }
      else if (moved) {
        // the build got further than ever before: carry on soon, this does not count against the stage
        s.addProperty("tries", 0); s.addProperty("error", head.length() > 200 ? head.substring(0, 200) : head);
        waitUntil = System.currentTimeMillis() + 5000;
      }
      else {
        int tries = s.get("tries").getAsInt();
        s.addProperty("tries", tries + 1);
        s.addProperty("error", head.length() > 200 ? head.substring(0, 200) : head);
        if (tries < RETRY_MS.length) waitUntil = System.currentTimeMillis() + RETRY_MS[tries];
        else {
          s.addProperty("status", "failed");
          if (!s.get("optional").getAsBoolean()) { data.addProperty("state", "blocked"); Mod.say("Project blocked at " + stage + "."); }
        }
        Mod.event("project stage " + stage + " " + head);
      }
      save();
      return;
    }
  }

  // ---------- what an edit needs to carry on after a restart ----------

  static void saveAnchors(Map<String, BlockPos> anchors) {
    if (data() == null) return;
    JsonObject a = new JsonObject();
    anchors.forEach((k, p) -> { JsonArray v = new JsonArray(); v.add(p.getX()); v.add(p.getY()); v.add(p.getZ()); a.add(k, v); });
    data.add("anchors", a); save();
  }

  static Map<String, BlockPos> anchors() {
    Map<String, BlockPos> out = new HashMap<>();
    if (data() != null && data.has("anchors")) for (var e : data.getAsJsonObject("anchors").entrySet()) {
      var v = e.getValue().getAsJsonArray(); out.put(e.getKey(), new BlockPos(v.get(0).getAsInt(), v.get(1).getAsInt(), v.get(2).getAsInt()));
    }
    return out;
  }

  private static List<Path> plans() throws java.io.IOException {
    String prefix = loaded.getFileName().toString().replace(".project.json", ".plan-");
    if (!Files.isDirectory(loaded.getParent())) return List.of();
    try (var s = Files.list(loaded.getParent())) { return s.filter(p -> p.getFileName().toString().startsWith(prefix)).toList(); }
  }

  static Path planFile(String edit) {
    data();
    return loaded.resolveSibling(loaded.getFileName().toString().replace(".project.json", ".plan-") + Integer.toHexString((World.dim() + edit).hashCode()));
  }
}
