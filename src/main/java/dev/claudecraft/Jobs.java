package dev.claudecraft;

import adris.altoclef.AltoClef;
import adris.altoclef.tasksystem.Task;
import baritone.api.BaritoneAPI;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;

/** What each command of the do language does. */
final class Jobs implements Script.Host {
  private static final Set<String> BOT = Set.of("mine", "place", "use", "useitem", "attack", "eat", "hold", "mv", "shift", "drop", "craft", "close", "gui", "press", "type", "enter", "trade", "button", "jump", "sneak", "sprint", "respawn", "chat", "cmd", "wait");
  static final Set<String> UNION = Set.of("get", "follow", "deposit", "stash", "food", "meat", "equip", "locate_structure", "hero", "gamer", "selfcare", "idle", "wander", "give", "avoid", "combat", "pursue", "shoot", "punk");
  private static final Map<String, long[]> GOALS = new HashMap<>();
  private final Map<String, Long> cooldown = new HashMap<>();

  // ---------- generic ops ----------

  static final class Done implements Script.Op {
    final String result; Done(String result) { this.result = result; }
    public String tick() { return result; }
  }

  interface Gen { Script.Op next(String last); }

  /** runs the ops a generator hands out, until it hands out a Done */
  static Script.Op seq(Gen g) {
    return new Script.Op() {
      Script.Op op; String last = "";
      public String tick() {
        if (op == null) { op = g.next(last); if (op instanceof Done d) return d.result; }
        String r = op.tick();
        if (r != null) { last = r; op = null; }
        return null;
      }
      public void cancel() { if (op != null) op.cancel(); }
    };
  }

  /** one low-level action */
  static Script.Op bot(String cmd) {
    return new Script.Op() {
      String result; boolean started;
      public String tick() {
        if (!started) { started = true; Bot.act(cmd, r -> result = r); return null; }
        if (result == null) return null;
        String r = result.trim();
        int i = r.indexOf("err ");
        if (i >= 0) return (r.contains("no ") && !r.contains("no path") || r.contains("blocked outside") || r.contains("unknown") || r.contains("bad ") ? "err! " : "err ") + r.substring(i + 4);
        return r.contains("screen ") || r.startsWith("ok sent") && cmd.startsWith("cmd") ? "=" + r.replaceFirst("ok ?", "") : r;
      }
      public void cancel() { if (started && result == null) Bot.stop("cancelled"); }
    };
  }

  static AltoClef union() { return Auto.union(); }

  private static abstract class UnionOp implements Script.Op {
    boolean started, done; String error;
    abstract void start(AltoClef a);
    String check() { return "ok"; }
    public String tick() {
      if (!started) { started = true; Bot.stop("task started"); Backup.touch(); start(union()); return null; }
      if (error != null) return "err! " + error;
      return done ? check() : null;
    }
    public void cancel() {
      if (!started || done) return;
      AltoClef.getInstance().cancelUserTask();
      BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
    }
  }

  static Script.Op task(Task t) {
    return new UnionOp() { void start(AltoClef a) { a.runUserTask(t, () -> done = true); } };
  }

  static int count(String item) {
    var inv = Mod.mc().player.getInventory(); int n = 0;
    for (int i = 0; i < inv.getContainerSize(); i++) {
      var s = inv.getItem(i);
      if (!s.isEmpty() && matches(Inv.name(s), item)) n += s.getCount();
    }
    return n;
  }

  /** log matches oak_log, planks matches birch_planks */
  static boolean matches(String name, String want) { return name.equals(want) || (want.equals("log") || want.equals("planks") || want.equals("wool") || want.equals("bed")) && name.endsWith("_" + want); }

  static Script.Op union(String line) {
    String[] w = line.split(" +");
    boolean counted = w[0].equals("get") && w.length <= 3 && w.length > 1;
    int wanted = counted && w.length > 2 ? Integer.parseInt(w[2]) : 1;
    return new UnionOp() {
      int before, want = wanted;
      Task main;
      void start(AltoClef a) {
        if (counted) before = count(w[1]);
        String run = line;
        if (counted) {
          // ClaudeCraft: get N means N more, so a retry asks only for what the first try did not bring
          long now = System.currentTimeMillis();
          long[] old = GOALS.get(line);
          if (old != null && now - old[1] < 1_800_000) {
            want = (int) Math.max(0, old[0] - before);
            if (want == 0) { GOALS.remove(line); done = true; return; }
            run = w[0] + " " + w[1] + " " + want;
          }
          GOALS.put(line, new long[]{before + want, now});
        }
        AltoClef.getCommandExecutor().execute("@" + run, () -> done = true, e -> error = e.getMessage());
        if (line.equals("gamer")) main = a.getUserTaskChain().getCurrentTask();
      }
      String check() {
        if (counted && BuiltInRegistries.ITEM.containsKey(net.minecraft.resources.Identifier.withDefaultNamespace(w[1])) && count(w[1]) < before + want)
          return "err got only " + (count(w[1]) - before) + " of " + want + " " + w[1];
        if (main != null && !main.isFinished()) return "err the game is not beaten yet";
        if (counted) Auto.made();
        GOALS.remove(line);
        return "ok";
      }
    };
  }

  // ---------- travel ----------

  static Script.Op go(String to) {
    // space separated numbers are world coordinates, as players type them in /cc goto
    if (to.trim().matches("-?[0-9]+( +-?[0-9]+){1,2}")) return union("goto " + to.trim());
    String t = to.trim();
    String dim = t.toUpperCase(Locale.ROOT);
    if (dim.equals("NETHER") || dim.equals("OVERWORLD") || dim.equals("END")) return union("goto " + dim);
    BlockPos p; boolean flat = false; String saved = null;
    if (t.startsWith("#")) return bot0(t);
    if (t.indexOf(',') < 0) {
      var m = Mod.memLoad().getAsJsonObject(to);
      if (m == null || !m.has("x")) return new Done("err! unknown place " + to);
      p = new BlockPos(m.get("x").getAsInt(), m.get("y").getAsInt(), m.get("z").getAsInt());
      String d = m.get("dim").getAsString();
      if (!d.equals(World.dim())) saved = d.replace("the_", "").toUpperCase(Locale.ROOT);
    } else {
      String[] a = t.split(",");
      if (a.length == 2) { flat = true; p = new BlockPos(Integer.parseInt(a[0]) + World.ox, 0, Integer.parseInt(a[1]) + World.oz); }
      else p = World.pos(t);
    }
    BlockPos goal = p; boolean xz = flat; String dimension = saved;
    String far = "goto " + goal.getX() + (xz ? "" : " " + goal.getY()) + " " + goal.getZ() + (dimension == null ? "" : " " + dimension);
    int[] stage = {0};
    return seq(last -> {
      var me = Mod.mc().player.blockPosition();
      double dist = Math.hypot(me.getX() - goal.getX(), me.getZ() - goal.getZ());
      boolean there = dimension == null && dist <= 3 && (xz || Math.abs(me.getY() - goal.getY()) <= 3);
      if (stage[0] > 0 && there) return new Done("ok");
      if (stage[0] == 0 && dimension == null && dist <= 32 && !xz) { stage[0] = 1; return walk(goal); }
      if (stage[0] < 2) { stage[0] = 2; return union(far); }
      return new Done(last.startsWith("err") ? last : there ? "ok" : "err did not reach " + World.rel(goal));
    });
  }

  private static Script.Op walk(BlockPos p) {
    return new Script.Op() {
      String result; boolean started;
      public String tick() {
        if (!started) { started = true; Bot.go(World.rel(p), "auto", false, 1, r -> result = r); return null; }
        return result == null ? null : result.trim();
      }
      public void cancel() { if (started && result == null) Bot.stop("cancelled"); }
    };
  }

  private static Script.Op bot0(String entity) {
    return new Script.Op() {
      String result; boolean started;
      public String tick() {
        if (!started) { started = true; Bot.go(entity, "auto", false, 2, r -> result = r); return null; }
        return result == null ? null : result.trim();
      }
      public void cancel() { if (started && result == null) Bot.stop("cancelled"); }
    };
  }

  private static Script.Op reflex(String[] w) {
    var c = Mod.cfg;
    if (w.length != 3 || !w[2].equals("on") && !w[2].equals("off")) return new Done("=retaliate=" + c.retaliate + " gear=" + c.gear + " flee=" + c.flee + " defend=" + c.defend);
    boolean on = w[2].equals("on");
    switch (w[1]) {
      case "retaliate" -> c.retaliate = on;
      case "gear" -> c.gear = on;
      case "flee" -> c.flee = on;
      case "defend" -> c.defend = on;
      default -> { return new Done("err! reflexes: retaliate gear flee defend"); }
    }
    Mod.save();
    return new Done("ok");
  }

  // ---------- host ----------

  public Script.Op start(String cmd) {
    String[] w = cmd.split(" +");
    String verb = w[0], rest = cmd.substring(verb.length()).trim();
    try {
      if (BOT.contains(verb)) return bot(cmd);
      if (verb.equals("goto") || verb.equals("go")) return go(rest);
      if (verb.equals("edit")) return new Edit(rest);
      if (verb.equals("pvp")) return w.length < 2 ? new Done("err! pvp PLAYER|nearest [seconds]") : new Pvp(w[1], w.length > 2 ? Integer.parseInt(w[2]) : 0);
      if (verb.equals("reflex")) return reflex(w);
      if (Work.VERBS.contains(verb)) return Work.op(w);
      if (verb.equals("locate")) return union("locate_structure " + rest);
      if (verb.equals("smelt") || verb.equals("cook")) return union("get " + rest);
      if (UNION.contains(verb)) return union(cmd);
      return switch (verb) {
        case "save" -> {
          JsonObject v = new JsonObject();
          BlockPos at = w.length > 2 && w[2].contains(",") ? World.pos(w[2]) : Mod.mc().player.blockPosition();
          v.addProperty("x", at.getX()); v.addProperty("y", at.getY()); v.addProperty("z", at.getZ()); v.addProperty("dim", World.dim());
          int from = w.length > 2 && w[2].contains(",") ? 3 : 2;
          if (w.length > from) v.addProperty("note", String.join(" ", Arrays.copyOfRange(w, from, w.length)));
          Mod.memPut(null, w[1], v); yield new Done("ok");
        }
        case "forget" -> { Mod.memPut(null, w[1], null); yield new Done("ok"); }
        case "def" -> {
          String[] p = cmd.split(String.valueOf((char) 10), 2);
          String[] head = p[0].substring(4).trim().split(" +", 2);
          JsonObject v = new JsonObject(); v.addProperty("args", head.length > 1 ? head[1] : ""); v.addProperty("do", p[1]);
          Mod.memPut("_macros", head[0], v); yield new Done("=saved macro " + head[0]);
        }
        case "rule" -> {
          String[] p = cmd.split(String.valueOf((char) 10), 2);
          String[] head = p[0].substring(5).trim().split(" +when +", 2);
          if (head.length < 2) yield new Done("err! rule NAME when CONDITION {commands}");
          Script.eval(head[1], (n, a) -> 0);
          JsonObject v = new JsonObject(); v.addProperty("when", head[1].trim()); v.addProperty("do", p[1]);
          Mod.memPut("_rules", head[0].trim(), v); yield new Done("=saved rule " + head[0].trim());
        }
        case "unrule" -> { Mod.memPut("_rules", rest, null); yield new Done("ok"); }
        case "undef" -> { Mod.memPut("_macros", rest, null); yield new Done("ok"); }
        case "rules", "macros" -> new Done("=" + Mod.memGroup("_" + verb));
        case "log" -> new Done("=" + Auto.log());
        case "keys" -> { String[] out = {""}; Bot.key(rest, null, 1, r -> out[0] = r); yield new Done("=" + out[0]); }
        case "key" -> {
          String[] out = {null}; boolean[] started = {false};
          yield () -> {
            if (!started[0]) { started[0] = true; Bot.key("", w[1], w.length > 2 ? Integer.parseInt(w[2]) : 1, r -> out[0] = r); }
            return out[0] == null ? null : out[0].startsWith("err") ? "err! " + out[0].substring(4) : "ok";
          };
        }
        default -> new Done("err! unknown command " + verb + " (do help=commands)");
      };
    } catch (ArrayIndexOutOfBoundsException e) { return new Done("err! " + verb + " is missing arguments"); }
    catch (Exception e) { return new Done("err! " + e.getMessage()); }
  }

  public double value(String name, String arg) {
    var p = Mod.mc().player; var inv = p.getInventory();
    return switch (name) {
      case "count" -> count(arg);
      case "has" -> count(arg) > 0 ? 1 : 0;
      case "free", "full" -> {
        int n = 0; for (int i = 0; i < 36; i++) if (inv.getItem(i).isEmpty()) n++;
        yield name.equals("free") ? n : n == 0 ? 1 : 0;
      }
      case "hp" -> p.getHealth();
      case "food" -> p.getFoodData().getFoodLevel();
      case "x" -> p.getBlockX() - World.ox;
      case "y" -> p.getBlockY();
      case "z" -> p.getBlockZ() - World.oz;
      case "time" -> Mod.mc().level.getOverworldClockTime() % 24000;
      case "night", "day" -> {
        long t = Mod.mc().level.getOverworldClockTime() % 24000; boolean night = t > 12500 && t < 23500;
        yield night == name.equals("night") ? 1 : 0;
      }
      case "rain" -> Mod.mc().level.isRaining() ? 1 : 0;
      case "danger" -> Mod.mc().level.getEntities(p, p.getBoundingBox().inflate(8), e -> e instanceof Enemy && e.isAlive()).size();
      case "near" -> { int n = 0; for (Entity e : Mod.mc().level.entitiesForRendering()) if (e != p && World.id(e).equals(arg) && e.distanceTo(p) < 16) n++; yield n; }
      case "dist" -> {
        var m = Mod.memLoad().getAsJsonObject(arg);
        if (m == null || !m.has("x")) throw new IllegalArgumentException("unknown place " + arg);
        yield Math.sqrt(p.blockPosition().distSqr(new BlockPos(m.get("x").getAsInt(), m.get("y").getAsInt(), m.get("z").getAsInt())));
      }
      default -> throw new IllegalArgumentException("unknown value " + name);
    };
  }

  public String[] macro(String name) {
    var all = Mod.memLoad().getAsJsonObject("_macros");
    if (all == null || !all.has(name)) return null;
    var m = all.getAsJsonObject(name);
    return new String[] {m.get("args").getAsString(), m.get("do").getAsString()};
  }

  /** the first standing rule whose condition holds and that has not just run */
  public String pending() {
    var all = Mod.memLoad().getAsJsonObject("_rules");
    if (all == null) return null;
    long now = System.currentTimeMillis();
    for (var e : all.entrySet()) {
      var r = e.getValue().getAsJsonObject();
      if (now < cooldown.getOrDefault(e.getKey(), 0L)) continue;
      try { if (!Script.eval(r.get("when").getAsString(), this::value)) continue; }
      catch (Exception x) { continue; }
      cooldown.put(e.getKey(), now + 120_000);
      Mod.event("rule " + e.getKey() + " ran");
      var me = Mod.mc().player.blockPosition();
      return r.get("do").getAsString() + "; goto " + World.rel(me);
    }
    return null;
  }

  public boolean ready() { return !Bot.fleeing(); }

  public long timeout(String command) {
    String v = command.split(" +")[0];
    if (v.equals("gamer") || v.equals("follow") || v.equals("idle") || v.equals("edit")) return 24 * 3600_000L;
    if (v.equals("get") || v.equals("smelt") || v.equals("cook") || v.equals("food") || v.equals("restock")) return 2 * 3600_000L;
    return BOT.contains(v) ? 120_000 : 900_000;
  }
}
