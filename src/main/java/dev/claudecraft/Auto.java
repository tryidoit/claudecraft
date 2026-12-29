package dev.claudecraft;

import adris.altoclef.AltoClef;
import baritone.api.BaritoneAPI;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;

/** Runs one do program at a time: watches it, and reports as little as possible. */
final class Auto {
  private static Script.Run run;
  private static Jobs host;
  private static String lastReport = "no job yet", alert, rule;
  private static final ArrayDeque<String> log = new ArrayDeque<>();
  private static Consumer<String> waiter;
  private static long start, deadline, progressAt, alertAt;
  /** how long the current call asked to wait, in seconds; 0 means the setting */
  static int callWait;
  private static net.minecraft.core.BlockPos lastPos;
  private static Map<String, Integer> startInv, sentInv, lastInv;
  private static int ticks;
  /** changes made by builders and edits, so they count as progress */
  static int placedCount;
  private static int lastPlaced;

  static boolean active() { return run != null; }
  /** the task chain now running, so a stall can be told apart from slow work */
  static String doing() {
    var c = AltoClef.getInstance() == null || AltoClef.getInstance().getTaskRunner() == null ? null : AltoClef.getInstance().getTaskRunner().getCurrentTaskChain();
    if (c == null || c.getTasks().isEmpty()) return "";
    var t = c.getTasks(); String a = String.valueOf(t.get(t.size() - 1));
    return ": " + (a.length() > 120 ? a.substring(0, 120) : a);
  }
  static boolean fighting() { return run != null && isFight(run.command()); }

  static {
    adris.altoclef.Debug.sink = m -> {
      m = Brand.clean(m);
      synchronized (log) { if (!m.equals(log.peekLast())) log.add(m.length() > 100 ? m.substring(0, 100) : m); while (log.size() > 6) log.poll(); }
    };
  }

  static String log() { synchronized (log) { return log.isEmpty() ? "no log" : String.join(" | ", log); } }

  static AltoClef union() {
    AltoClef b = AltoClef.getInstance(); b.ensureInitialized();
    var s = b.getModSettings(); var c = Mod.cfg;
    s.setAutoEat(c.autoEat); s.setMobDefense(c.defend); s.setAutoMLGBucket(c.mlg); s.setDodgeProjectiles(c.dodge); s.setAutoRespawn(c.respawn);
    // the bundled default stops everything to hoard 220 food points; a player keeps a few meals
    s.setMinimumFoodAllowed(6); s.setFoodUnitsToCollect(20);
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

  private static void await(Consumer<String> cb) {
    if (waiter != null) waiter.accept("superseded");
    waiter = cb; deadline = System.currentTimeMillis() + Math.max(10, Math.min(170, callWait > 0 ? callWait : Mod.cfg.wait)) * 1000L;
  }

  private static void reply(String s) { if (waiter != null) { var w = waiter; waiter = null; w.accept(s); } }

  /** the do tool: empty program waits for the running one */
  static void task(String program, boolean stop, Consumer<String> cb) {
    if (stop) { boolean was = active(); stop("stopped"); cb.accept(was ? lastReport : "nothing running"); return; }
    if (program.isBlank()) { if (active()) await(cb); else cb.accept(lastReport); return; }
    start(program, null, cb);
  }

  static void start(String program, String ruleName, Consumer<String> cb) {
    Jobs jobs = host == null ? host = new Jobs() : host;
    Script.Run next;
    try { next = new Script.Run(program, jobs); }
    catch (RuntimeException e) { if (cb != null) cb.accept("err bad program: " + e.getMessage()); return; }
    if (active()) stop("replaced");
    Bot.stop("job started");
    if (Mod.mc().player.getAbilities().instabuild) Backup.hold(false);
    run = next; rule = ruleName; alert = null;
    synchronized (log) { log.clear(); }
    start = progressAt = System.currentTimeMillis();
    lastPos = Mod.mc().player.blockPosition(); startInv = sentInv = lastInv = inv();
    if (cb != null) await(cb);
  }

  private static String changes(Map<String, Integer> from, Map<String, Integer> to) {
    Map<String, Integer> diff = new TreeMap<>(to);
    from.forEach((k, v) -> diff.merge(k, -v, Integer::sum));
    StringBuilder b = new StringBuilder(); int n = 0;
    for (var e : diff.entrySet()) if (e.getValue() != 0) {
      if (n++ == 8) { b.append(" .."); break; }
      b.append(e.getValue() > 0 ? " +" : " ").append(e.getValue()).append(' ').append(e.getKey());
    }
    return b.toString();
  }

  /** one line with only what changed since the last one, and an ETA when a loop gives one */
  private static String progress() {
    var now = inv();
    StringBuilder b = new StringBuilder("running ");
    String c = run.command(); int nl = c.indexOf((char) 10); if (nl >= 0) c = c.substring(0, nl);
    b.append(c.length() > 40 ? c.substring(0, 40) : c);
    long[] p = run.progress();
    if (p != null) b.append(' ').append(p[0]).append('/').append(p[1]);
    b.append(changes(sentInv, now));
    String d = World.delta(); if (!d.isEmpty()) b.append(" | ").append(d);
    if (p != null && p[2] >= 0) b.append(" eta ").append(p[2]).append('s');
    sentInv = now;
    return b.toString();
  }

  private static void finish(String head) {
    if (run == null) return;
    boolean bad = head.startsWith("err") || head.startsWith("stopped") || head.startsWith("replaced");
    StringBuilder b = new StringBuilder(head).append(' ').append((System.currentTimeMillis() - start) / 1000).append('s');
    b.append(changes(startInv, inv()));
    if (run.said.length() > 0) b.append(Mod.NL).append(run.said);
    String d = World.delta(); if (!d.isEmpty()) b.append(" | ").append(d);
    if (bad && head.startsWith("err")) b.append(Mod.NL).append("log: ").append(log());
    lastReport = b.toString();
    String name = rule; run = null;
    adris.altoclef.chains.MobDefenseChain.fightOrdered = false;
    Backup.releaseSoon();
    if (name != null && name.startsWith("project:")) Project.finished(name.substring(8), head);
    if (waiter != null) reply(lastReport);
    else if (name != null && name.startsWith("project:")) { }
    else if (bad) Mod.event((name == null ? "job " : "rule " + name + " ") + lastReport);
    else if (name == null) Mod.event("job " + lastReport);
  }

  static void stop(String why) {
    if (run == null) return;
    run.cancel();
    Bot.stop(why);
    finish(why);
  }

  private static void alert(String what) {
    long t = System.currentTimeMillis();
    if (what.equals(alert) && t - alertAt < 60000) return;
    alert = what; alertAt = t;
    if (waiter == null) { Mod.event("ALERT " + what); Mod.say("Alert: " + what + ". /cc stop to cancel."); }
    else reply("ALERT " + what + " (still running) " + World.brief());
  }

  private static final Set<String> MOB_DROPS = Set.of("rotten_flesh", "bone", "string", "spider_eye", "gunpowder", "blaze_rod", "ender_pearl", "slime_ball", "phantom_membrane", "ghast_tear", "magma_cream");
  /** commands where running away would undo what was asked */
  static boolean isFight(String command) {
    String[] w = command.trim().split("[^a-z0-9_]+");
    if (w.length == 0) return false;
    if (Set.of("hero", "kill", "punk", "pvp", "attack").contains(w[0])) return true;
    return w[0].equals("get") && Arrays.stream(w).anyMatch(MOB_DROPS::contains);
  }
  static void tick() {
    var p = Mod.mc().player;
    if (p == null) { run = null; reply("left the world"); return; }
    long t = System.currentTimeMillis();
    String end = run.step();
    adris.altoclef.chains.MobDefenseChain.fightOrdered = end == null && isFight(run.command());
    if (end != null) { finish(end); return; }
    Pvp.gear(false);
    if (++ticks % 10 != 0) return;
    if (p.isDeadOrDying()) { alert("player died"); if (!Mod.cfg.respawn) return; }
    else if (!Mod.cfg.defend && !Mod.mc().level.getEntities(p, p.getBoundingBox().inflate(6), e -> e instanceof Enemy && e.isAlive()).isEmpty()) alert("hostiles close and auto-defense is off");
    else if (p.getHealth() <= 6) alert("low health");
    var now = inv();
    String cmd = run.command().split(" +")[0];
    boolean patient = Set.of("wait", "sleep", "follow", "idle", "gamer", "edit", "get", "smelt", "cook", "food").contains(cmd);
    if (p.blockPosition().distSqr(lastPos) > 4 || !now.equals(lastInv) || placedCount != lastPlaced || Bot.mining || p.isSleeping() || adris.altoclef.tasks.movement.NightShelterTask.holding()) { progressAt = t; lastPos = p.blockPosition(); lastInv = now; lastPlaced = placedCount; }
    else if (t - progressAt > (patient ? 240_000 : 60_000)) { adris.altoclef.control.Nav.cancelAll(); run.fail("err stuck: no progress"); progressAt = t; }
    if (waiter != null && t > deadline) reply(progress());
  }
}
