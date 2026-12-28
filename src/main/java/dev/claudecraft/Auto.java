package dev.claudecraft;

import adris.altoclef.AltoClef;
import baritone.api.BaritoneAPI;
import baritone.api.schematic.AbstractSchematic;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Long autonomous jobs (bot tasks and schematic builds): run, watch, report. */
final class Auto {
  private static boolean active, building, turbo, replace;
  private static String name = "", lastReport = "no job yet", alert;
  private static final ArrayDeque<String> log = new ArrayDeque<>();
  private static Consumer<String> waiter;
  private static long start, deadline, progressAt, alertAt;
  private static BlockPos startPos, lastPos;
  private static float startHp, lastHp, lost;
  private static Map<String, Integer> startInv, lastInv;
  private static Map<BlockPos, BlockState> plan;
  private static BlockPos min;
  private static int ticks, lastPlaced, run;

  static boolean active() { return active; }

  static {
    adris.altoclef.Debug.sink = m -> {
      m = Brand.clean(m);
      synchronized (log) { if (!m.equals(log.peekLast())) log.add(m.length() > 100 ? m.substring(0, 100) : m); while (log.size() > 6) log.poll(); }
    };
  }

  private static AltoClef bot() {
    AltoClef b = AltoClef.getInstance(); b.ensureInitialized();
    var s = b.getModSettings(); var c = Mod.cfg;
    s.setAutoEat(c.autoEat); s.setMobDefense(c.defend); s.setAutoMLGBucket(c.mlg); s.setDodgeProjectiles(c.dodge); s.setAutoRespawn(c.respawn);
    var bs = BaritoneAPI.getSettings(); bs.chatControl.value = false; bs.prefixControl.value = false; bs.allowInventory.value = true; bs.buildInLayers.value = true; bs.allowPlace.value = true; bs.allowBreak.value = true;
    return b;
  }

  private static Map<String, Integer> inv() {
    Map<String, Integer> m = new TreeMap<>();
    var i = Mod.mc().player.getInventory();
    for (int n = 0; n < i.getContainerSize(); n++) {
      ItemStack s = i.getItem(n);
      if (!s.isEmpty()) m.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath(), s.getCount(), Integer::sum);
    }
    return m;
  }

  private static void begin(String what) {
    active = true; building = false; turbo = false; Turbo.stop(); name = what; alert = null; lost = 0; run++;
    synchronized (log) { log.clear(); }
    var p = Mod.mc().player;
    start = progressAt = System.currentTimeMillis();
    startPos = lastPos = p.blockPosition(); startHp = lastHp = p.getHealth(); startInv = lastInv = inv();
  }

  private static void await(Consumer<String> cb) {
    if (waiter != null) waiter.accept("superseded");
    waiter = cb; deadline = System.currentTimeMillis() + 45000;
  }

  private static void reply(String s) { if (waiter != null) { var w = waiter; waiter = null; w.accept(s); } }

  static void task(String cmd, boolean stop, Consumer<String> cb) {
    if (stop) { stop("stopped on request"); cb.accept(lastReport); return; }
    if (cmd.isBlank()) { if (active) await(cb); else cb.accept(lastReport); return; }
    if (active) stop("replaced");
    Bot.stop("task started");
    if (Mod.mc().player.getAbilities().instabuild) Backup.hold(false);
    AltoClef b = bot(); begin(cmd); if (cb != null) await(cb);
    exec(cmd, () -> finish("done"));
  }

  private static void exec(String cmd, Runnable then) {
    int id = run;
    var x = AltoClef.getCommandExecutor();
    x.execute("@" + cmd, () -> { if (active && id == run) then.run(); }, e -> { if (active && id == run) finish("error: " + e.getMessage()); });
  }

  static void build(String origin, String palette, String blocks, boolean fast, boolean mayReplace, Consumer<String> cb) {
    Map<String, BlockState> pal = new HashMap<>();
    Map<BlockPos, BlockState> cells = new HashMap<>();
    try {
      for (String e : palette.split(";")) {
        String[] kv = e.trim().split("=", 2);
        if (kv.length < 2) throw new IllegalArgumentException("palette entry " + e.trim() + " needs the form letter=block");
        String id = kv[1].trim();
        pal.put(kv[0].trim(), BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, id.equals("A") ? "air" : id, false).blockState());
      }
      BlockPos o = World.pos(origin.trim());
      for (String e : blocks.split(";")) {
        if (e.isBlank()) continue;
        String[] w = e.trim().split(" +");
        if (w.length < 2 || w.length > 3) throw new IllegalArgumentException("entry " + e.trim() + " needs a letter and one or two offsets");
        BlockState st = pal.get(w[0]);
        if (st == null) throw new IllegalArgumentException("unknown letter " + w[0]);
        int[] a = xyz(w[1]), c = w.length > 2 ? xyz(w[2]) : a;
        if ((Math.abs((long) c[0] - a[0]) + 1) * (Math.abs((long) c[1] - a[1]) + 1) * (Math.abs((long) c[2] - a[2]) + 1) > 50000) throw new IllegalArgumentException("over 50000 blocks in " + e.trim());
        for (int x = Math.min(a[0], c[0]); x <= Math.max(a[0], c[0]); x++)
          for (int y = Math.min(a[1], c[1]); y <= Math.max(a[1], c[1]); y++)
            for (int z = Math.min(a[2], c[2]); z <= Math.max(a[2], c[2]); z++) {
              cells.put(o.offset(x, y, z), st);
              if (cells.size() > 50000) throw new IllegalArgumentException("over 50000 blocks");
            }
      }
    } catch (Exception e) { cb.accept("err bad schematic: " + e.getMessage()); return; }
    if (cells.isEmpty()) { cb.accept("err empty schematic"); return; }
    replace = mayReplace;
    String bad = invalid(cells);
    if (bad != null) { Mod.say("Build refused: " + bad); cb.accept("err bad build: " + bad + ". Nothing was touched. Fix it and call build again"); return; }
    if (active) stop("replaced");
    Bot.stop("build started");
    bot(); begin("build " + cells.size() + " blocks"); plan = cells; await(cb);

    if (!replace) { String found = obstacles(); if (found != null) { blocked(found + ", nothing was placed"); return; } }
    Map<String, Integer> need = new TreeMap<>();
    for (var e : cells.entrySet())
      if (!e.getValue().isAir() && !Mod.mc().level.getBlockState(e.getKey()).equals(e.getValue()))
        need.merge(BuiltInRegistries.ITEM.getKey(e.getValue().getBlock().asItem()).getPath(), 1, Integer::sum);
    var p = Mod.mc().player;
    if (p.getAbilities().instabuild) Backup.hold(true);
    if (fast) {
      if (!p.getAbilities().instabuild || !Mod.mc().hasSingleplayerServer()) { finish("err fast build needs creative singleplayer"); return; }
      building = true; turbo = true; min = BlockPos.ZERO; lastPlaced = placed(); Turbo.start(plan, replace); return;
    }
    if (p.getAbilities().instabuild) {
      int i = 0;
      List<String> items = new ArrayList<>(need.keySet());
      if (!items.contains("dirt")) items.add("dirt");
      for (String item : items) {
        if (i == 36) break;
        int slot = i < 9 ? 36 + i : i;
        var st = new ItemStack(BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(item)), 64);
        p.inventoryMenu.getSlot(slot).set(st);
        Mod.mc().gameMode.handleCreativeModeItemAdd(st, slot);
        i++;
      }
      startBuilder();
      return;
    }
    var have = inv();
    List<String> gets = new ArrayList<>(), missing = new ArrayList<>();
    for (var e : need.entrySet())
      if (have.getOrDefault(e.getKey(), 0) < e.getValue()) { gets.add("get " + e.getKey() + " " + e.getValue()); missing.add(e.getKey() + " x" + (e.getValue() - have.getOrDefault(e.getKey(), 0))); }
    if (gets.isEmpty()) startBuilder();
    else if (Mod.cfg.gather) exec(String.join(";", gets), Auto::startBuilder);
    else finish("err missing " + String.join(", ", missing));
  }

  private static int[] xyz(String s) {
    String[] a = s.split(",");
    if (a.length != 3) throw new IllegalArgumentException("offset " + s + " needs the form x,y,z");
    return new int[] {Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2])};
  }

  /** Catches plans that cannot work or would destroy more than was asked, before anything is touched. */
  private static String invalid(Map<BlockPos, BlockState> cells) {
    var level = Mod.mc().level;
    for (var e : cells.entrySet()) {
      BlockPos p = e.getKey(); BlockState want = e.getValue();
      if (level.isOutsideBuildHeight(p)) return "y " + p.getY() + " is outside the world height";
      if (!level.getWorldBorder().isWithinBounds(p)) return World.rel(p) + " is outside the world border";
      if (!level.getChunkSource().hasChunk(p.getX() >> 4, p.getZ() >> 4)) return World.rel(p) + " is too far away to see, travel closer first";
      if (!want.isAir() && want.getBlock().asItem() == net.minecraft.world.item.Items.AIR) return BuiltInRegistries.BLOCK.getKey(want.getBlock()).getPath() + " cannot be placed as a block";
      BlockState now = level.getBlockState(p);
      boolean removes = want.isAir() ? !now.isAir() : Turbo.inTheWay(now, want);
      if (!removes) continue;
      if (!replace && now.hasBlockEntity()) return Turbo.describe(p) + " may hold items or data, set replace to remove it";
      if ((want.isAir() || replace) && !Mod.mc().player.getAbilities().instabuild && now.getDestroySpeed(level, p) < 0) return Turbo.describe(p) + " cannot be broken";
    }
    return null;
  }

  private static void startBuilder() {
    int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
    for (BlockPos p : plan.keySet()) {
      x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ());
      x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ());
    }
    min = new BlockPos(x0, y0, z0);
    var cells = plan; var o = min;
    var schematic = new AbstractSchematic(x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1) {
      @Override public boolean inSchematic(int x, int y, int z, BlockState cur) { return cells.containsKey(o.offset(x, y, z)); }
      @Override public BlockState desiredState(int x, int y, int z, BlockState cur, List<BlockState> ok) { return cells.getOrDefault(o.offset(x, y, z), cur); }
    };
    BaritoneAPI.getSettings().allowBreak.value = replace;
    building = true; progressAt = System.currentTimeMillis(); lastPlaced = placed();
    BaritoneAPI.getProvider().getPrimaryBaritone().getBuilderProcess().build("claudecraft", schematic, min);
  }

  private static String obstacles() {
    List<String> found = new ArrayList<>();
    int n = 0;
    for (var e : plan.entrySet())
      if (Turbo.inTheWay(Mod.mc().level.getBlockState(e.getKey()), e.getValue()) && n++ < 6) found.add(Turbo.describe(e.getKey()));
    return n == 0 ? null : n + " blocks in the way: " + String.join(", ", found);
  }

  /** Stops the build, and tells both the player and the AI why. */
  private static void blocked(String why) {
    Mod.say("Build stopped: " + why);
    AltoClef.getInstance().cancelUserTask();
    BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
    finish("err blocked: " + why + ". Nothing else was broken. Fix the plan (move it, leave those cells out, clear them with A, or set replace) and call build again to continue");
  }

  private static int placed() {
    int n = 0;
    for (var e : plan.entrySet()) {
      BlockState now = Mod.mc().level.getBlockState(e.getKey());
      if (e.getValue().isAir() ? now.isAir() : now.getBlock() == e.getValue().getBlock()) n++;
    }
    return n;
  }

  private static String wrong() {
    StringBuilder b = new StringBuilder();
    int n = 0;
    for (var e : plan.entrySet()) {
      var now = Mod.mc().level.getBlockState(e.getKey());
      boolean ok = e.getValue().isAir() ? now.isAir() : now.getBlock() == e.getValue().getBlock();
      if (!ok && n++ < 6) b.append(" ").append(World.rel(e.getKey())).append(" want ").append(BuiltInRegistries.BLOCK.getKey(e.getValue().getBlock()).getPath());
    }
    return n == 0 ? "" : "; wrong:" + b;
  }

  private static String report(String head) {
    var p = Mod.mc().player;
    StringBuilder b = new StringBuilder(head).append(": ").append(name).append(Mod.NL)
      .append((System.currentTimeMillis() - start) / 1000).append("s, at ").append(World.rel(p.blockPosition()))
      .append(" (moved ").append((int) Math.sqrt(startPos.distSqr(p.blockPosition()))).append("), hp ").append((int) p.getHealth())
      .append(", damage taken ").append((int) lost);
    Map<String, Integer> now = inv(), diff = new TreeMap<>(now);
    startInv.forEach((k, v) -> diff.merge(k, -v, Integer::sum));
    diff.values().removeIf(v -> v == 0);
    if (!diff.isEmpty()) b.append(Mod.NL).append("inventory change ").append(diff);
    if (plan != null && building) b.append(Mod.NL).append("blocks correct ").append(placed()).append("/").append(plan.size()).append(wrong());
    synchronized (log) { if (!log.isEmpty()) b.append(Mod.NL).append("log: ").append(String.join(" | ", log)); }
    return b.toString();
  }

  private static void finish(String head) {
    if (!active) return;
    Turbo.stop(); Backup.releaseSoon(); lastReport = report(head); active = false; building = false; plan = null; run++;
    Mod.event("job " + head + ": " + name);
    if (waiter != null) reply(lastReport); else if (!head.startsWith("err blocked")) Mod.say(head + ": " + name);
  }

  static void stop(String why) {
    if (!active) return;
    Turbo.stop(); Backup.releaseSoon(); lastReport = report(why); active = false; building = false; plan = null; run++;
    AltoClef.getInstance().cancelUserTask();
    BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
    reply(lastReport);
  }

  private static void alert(String what) {
    long t = System.currentTimeMillis();
    if (what.equals(alert) && t - alertAt < 60000) return;
    alert = what; alertAt = t;
    Mod.event("ALERT " + what);
    if (waiter == null) Mod.say("Alert: " + what + ". /cc stop to cancel.");
    reply(report("ALERT " + what + " (job still running; task stop=true to cancel, empty task to wait)"));
  }

  static void tick() {
    var p = Mod.mc().player;
    if (p == null) { active = false; reply("left the world"); return; }
    long t = System.currentTimeMillis();
    if (turbo) { Turbo.tick(); if (Turbo.done()) { if (Turbo.blocked != null) blocked(Turbo.blocked); else finish(placed() == plan.size() ? "done" : "build ended incomplete"); return; } }
    if (++ticks % 10 != 0) return;
    float hp = p.getHealth();
    if (hp < lastHp) lost += lastHp - hp;
    lastHp = hp;
    if (p.isDeadOrDying()) alert("player died");
    else if (hp <= 8) alert("low health");
    else {
      var foes = Mod.mc().level.getEntities(p, p.getBoundingBox().inflate(6), e -> e instanceof Enemy && e.isAlive());
      if (foes.stream().anyMatch(e -> World.id(e).contains("creeper"))) alert("creeper close");
      else if (foes.size() >= 3) alert("surrounded by " + foes.size() + " hostiles");
    }
    var now = inv(); int done = building ? placed() : 0;
    if (p.blockPosition().distSqr(lastPos) > 4 || !now.equals(lastInv) || done != lastPlaced) { progressAt = t; lastPos = p.blockPosition(); lastInv = now; lastPlaced = done; }
    else if (t - progressAt > 60000) { alert("stuck: no progress for 60s"); progressAt = t; }
    if (building && !turbo && t - start > 3000) {
      var bp = BaritoneAPI.getProvider().getPrimaryBaritone().getBuilderProcess();
      if (bp.isPaused()) { String found = replace ? null : obstacles(); if (found != null) blocked(found); else alert("build paused: missing materials or unreachable"); }
      else if (!bp.isActive()) finish(done == plan.size() ? "done" : "build ended incomplete");
    }
    if (waiter != null && t > deadline) reply(report("running (call task with empty run to keep waiting)"));
  }
}
