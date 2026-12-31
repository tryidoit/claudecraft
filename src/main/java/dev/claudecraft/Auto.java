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
  private static long start, deadline, alertAt;
  /** how long the current call asked to wait, in seconds; 0 means the setting */
  static int callWait;
  private static Map<String, Integer> startInv, sentInv;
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
    World.anchor();
    Jobs jobs = host == null ? host = new Jobs() : host;
    Script.Run next;
    try { next = new Script.Run(program, jobs); }
    catch (RuntimeException e) { if (cb != null) cb.accept("err bad program: " + e.getMessage()); return; }
    if (active()) stop("replaced");
    Bot.stop("job started");
    if (Mod.mc().player.getAbilities().instabuild) Backup.hold(false);
    unpause();
    run = next; rule = ruleName; alert = null;
    loop = new LoopGuard(); crumbs.clear(); broken.clear(); most.clear(); most.putAll(inv()); stubborn = cracking = null; achieved = false;
    synchronized (log) { log.clear(); }
    start = System.currentTimeMillis();
    startInv = sentInv = inv();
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
    unpause();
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

  /** altoclef's gamer handles its own deaths; everything else fails, so a project recovers and retries */
  static void died() {
    if (run == null || run.command().startsWith("gamer")) return;
    var at = Mod.mc().player.blockPosition();
    if (Project.running()) Project.grave(at, World.dim(), run.command().startsWith("recover "));
    run.cancel(); Bot.stop("you died"); finish("err! died at " + World.rel(at) + " " + World.dim() + ", drops last 5 minutes");
  }

  static void stop(String why) {
    if (run == null) { unpause(); return; }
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
  // ---------- anti-stuck ----------
  private static LoopGuard loop = new LoopGuard();
  private static net.minecraft.core.BlockPos cracking, stubborn;
  private static double cracked;
  private static boolean achieved;
  /** real work that leaves no new item or block behind: a harvest, a kill */
  static void worked() { achieved = produced = true; }
  /** crafted or gathered goods: putting them away may count again */
  static void made() { produced = true; }
  private static boolean produced;
  /** what was put away may be gathered again and still count */
  static void stored() {
    if (!produced) return;  // moving the same things out and back is not work
    produced = false; most.clear(); most.putAll(inv()); broken.clear(); achieved = true;
  }
  private static final Set<Long> broken = new HashSet<>();
  private static final Map<String, Integer> most = new HashMap<>();
  private static final ArrayDeque<net.minecraft.core.BlockPos> crumbs = new ArrayDeque<>();

  private static void watchBreaking(long t) {
    var x = AltoClef.getInstance().getControllerExtras();
    var now = x == null ? null : x.getBreakingBlockPos();
    if (cracking != null && !cracking.equals(now)) {
      // breaking the same cell again and again (place, break, place) is not an achievement
      if (Nav.state(cracking).isAir()) { if (broken.add(cracking.asLong())) achieved = produced = true; }
      else if (cracked > 0.25 && !Mod.mc().player.isInWater()) { /* not in water: coming up for air is not giving up */ System.out.println("[ClaudeCraft] break dropped " + cracking.toShortString() + " at " + Math.round(cracked * 100) + "%" + doing()); stubborn = cracking; recover(loop.abandonedBreak(t, cracking.asLong())); stubborn = null; }
      cracked = 0;
    }
    cracking = now == null ? null : now.immutable();
    if (cracking != null) cracked = Math.max(cracked, x.getBreakingBlockProgress());
  }

  private static double lastCrack;
  private static net.minecraft.core.BlockPos lastCrackPos;

  private static void guard(long t) {
    if (run == null) return;
    var p = Mod.mc().player;
    var now = inv();
    boolean progressed = achieved || placedCount != lastPlaced;
    // only more of something than ever before counts, so putting down and picking up is not progress
    for (var e : now.entrySet()) if (e.getValue() > most.getOrDefault(e.getKey(), 0)) { most.put(e.getKey(), e.getValue()); progressed = true; }
    // a long dig counts as long as the cracks keep growing
    if (cracking != null && cracking.equals(lastCrackPos) && cracked > lastCrack + 0.01) progressed = true;
    lastCrack = cracked; lastCrackPos = cracking;
    achieved = false; lastPlaced = placedCount;
    var at = p.blockPosition();
    if (progressed && p.onGround() && !p.isInWater() && (crumbs.isEmpty() || crumbs.peekLast().distSqr(at) > 36)) {
      crumbs.add(at.immutable()); if (crumbs.size() > 12) crumbs.poll();
    }
    String cmd = run.command().split(" +")[0];
    var b = AltoClef.getInstance();
    boolean exempt = surviving || Set.of("wait", "sleep", "follow", "idle").contains(cmd) || p.isSleeping() || fighting()
        || adris.altoclef.tasks.movement.NightShelterTask.holding()
        || p.containerMenu instanceof net.minecraft.world.inventory.AbstractFurnaceMenu f && f.isLit()
        || b.getFoodChain().isTryingToEat()
        || b.getTaskRunner().getCurrentTaskChain() == b.getMobDefenseChain() && b.getTaskRunner().isActive();
    long cell = net.minecraft.core.BlockPos.asLong(at.getX() >> 1, at.getY() >> 1, at.getZ() >> 1);
    recover(loop.sample(t, cell, progressed, exempt));
  }

  private static void recover(int level) {
    if (level == LoopGuard.NONE || run == null) return;
    var p = Mod.mc().player;
    var at = p.blockPosition();
    var b = AltoClef.getInstance();
    // a drop lying this close through a whole quiet window cannot be picked up; the restarted task must not chase it again
    for (var e : Mod.mc().level.entitiesForRendering())
      if (e instanceof net.minecraft.world.entity.item.ItemEntity && e.tickCount > 600 && e.distanceTo(p) < 8) b.getEntityTracker().requestEntityUnreachableNow(e);
    if (level == LoopGuard.TELL_AI) {
      adris.altoclef.control.Nav.cancelAll();
      run.fail("err! stuck at " + World.rel(at) + ": repeating without progress (tried solid ground, another action, going back)");
      return;
    }
    net.minecraft.core.BlockPos to = null;
    if (level == LoopGuard.SOLID_GROUND) to = dryGround(at);
    else if (level == LoopGuard.GO_BACK) {
      for (var it = crumbs.descendingIterator(); it.hasNext();) { var c = it.next(); if (c.distSqr(at) > 64) { to = c; break; } }
    } else if (stubborn != null) b.getBlockScanner().requestBlockUnreachable(stubborn, 0);
    String note = "anti-stuck " + level + " at " + at.toShortString() + (to == null ? "" : " to " + to.toShortString()) + (stubborn == null ? "" : " block " + stubborn.toShortString());
    log.add(note); System.out.println("[ClaudeCraft] " + note + doing());
    adris.altoclef.control.Nav.cancelAll();
    boolean union = b.getTaskRunner().isActive() && b.getUserTaskChain().isActive();
    if (union) {
      b.getRecoveryChain().recover(to != null ? new adris.altoclef.tasks.movement.GetToBlockTask(to, false)
          : new adris.altoclef.tasks.movement.TimeoutWanderTask(6), 20);
    } else {
      if (to == null) to = dryGround(at.offset(at.getX() % 2 == 0 ? 6 : -6, 0, at.getZ() % 2 == 0 ? 6 : -6));
      if (to != null) run.interrupt(walkTo(to));
    }
  }

  /** a best-effort walk: it always ends ok so the interrupted command runs again */
  private static Script.Op walkTo(net.minecraft.core.BlockPos to) {
    var walk = new Bot.Go(q -> q.distSqr(to) <= 2, q -> Math.sqrt(q.distSqr(to)), false, false);
    return new Script.Op() {
      int left = 300;
      public String tick() {
        if (--left > 0 && walk.tick() == null) return null;
        Bot.walk(false, false, false); return "ok";
      }
      public void cancel() { Bot.walk(false, false, false); }
    };
  }

  /** nearest dry cell with something solid under it, other than where we already are */
  private static net.minecraft.core.BlockPos dryGround(net.minecraft.core.BlockPos at) {
    net.minecraft.core.BlockPos best = null; double d = 1e9;
    for (var q : net.minecraft.core.BlockPos.betweenClosed(at.offset(-8, -4, -8), at.offset(8, 6, 8))) {
      double e = q.distSqr(at);
      if (e < 1 || e >= d) continue;
      if (Nav.passable(q) && Nav.passable(q.above()) && !Nav.water(q) && !Nav.water(q.below()) && Nav.floor(q.below())) { best = q.immutable(); d = e; }
    }
    return best;
  }

  private static boolean surviving; private static long nextSurvive, nextNight, nextHunt, held; private static int strikes;
  enum Hold { DEFEND, HUNT, NIGHT }
  static boolean dark() {
    var l = Mod.mc().level; long t = l.getOverworldClockTime() % 24000;
    return World.dim().equals("overworld") && t >= 13000 && t < 23000;
  }
  static boolean bed() {
    var p = Mod.mc().player; var inv = p.getInventory();
    for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty() && Inv.name(inv.getItem(i)).endsWith("_bed")) return true;
    for (var q : net.minecraft.core.BlockPos.betweenClosed(p.blockPosition().offset(-12, -3, -12), p.blockPosition().offset(12, 3, 12)))
      if (Mod.mc().level.getBlockState(q).getBlock() instanceof net.minecraft.world.level.block.BedBlock) return true;
    return false;
  }
  static boolean canShelter() { return adris.altoclef.tasks.movement.NightShelterTask.hasBlock(AltoClef.getInstance()); }
  private static boolean threat() {
    var p = Mod.mc().player;
    for (var e : Mod.mc().level.entitiesForRendering())
      if (e instanceof net.minecraft.world.entity.monster.Enemy && e.isAlive() && e.distanceTo(p) < (e instanceof net.minecraft.world.entity.monster.RangedAttackMob ? 16 : 6) && e instanceof net.minecraft.world.entity.LivingEntity l && p.hasLineOfSight(l)
          && !e.getType().getDescriptionId().endsWith("enderman") && !e.getType().getDescriptionId().endsWith("zombified_piglin")) return true;
    return p.hurtTime > 0 || p.isOnFire() || p.isInLava() || p.getAirSupply() < p.getMaxAirSupply() / 3;
  }
  private static boolean hasFood() {
    var inv = Mod.mc().player.getInventory();
    for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).has(net.minecraft.core.component.DataComponents.FOOD)) return true;
    return false;
  }

  /* the food chain only knows what it carries while it runs, so ask here */
  private static boolean hungry() {
    var p = Mod.mc().player; int food = p.getFoodData().getFoodLevel();
    return (food < 10 || food < 18 && p.getHealth() < p.getMaxHealth()) && hasFood();
  }

  /** builds and plain jobs run no AltoClef task, so nothing would eat or fight: hold the job and lend them one until it is safe */
  private static Script.Op pause;
  static void unpause() { if (pause != null) { pause.cancel(); pause = null; Bot.drop(); } surviving = false; }
  /** a running project is watched over between its stages too; true while it is being held */
  static boolean idleGuard() { return Bot.idle() && survive(System.currentTimeMillis()); }
  /** true while the job is held */
  private static boolean survive(long t) {
    var p = Mod.mc().player; var b = AltoClef.getInstance();
    if (pause != null) {
      if (p.isDeadOrDying()) { unpause(); return false; }
      if (pause.tick() != null) {
        pause = null; surviving = false; Bot.walk(false, false, false); Bot.back();
        if (run != null) { run.shift(t - held); loop.sample(t, 0, false, true); }
      }
      return true;
    }
    String cmd = run == null ? "" : run.command().split(" +")[0];
    if (surviving || p.getAbilities().instabuild || p.isSpectator() || p.isSleeping() || p.isDeadOrDying() || fighting() || cmd.equals("idle") || cmd.equals("sleep") || cmd.equals("gamer")) return false;
    boolean night = t >= nextNight && dark() && Mod.mc().level.canSeeSky(p.blockPosition().above()) && (canShelter() || bed());
    if (b.getTaskRunner().isActive() && b.getUserTaskChain().isActive()) {
      // AltoClef tasks eat and fight by themselves, but work through the night
      if (night && run != null && Jobs.UNION.contains(cmd)) { log.add("sheltering for the night"); run.interrupt(watch(Hold.NIGHT)); surviving = true; }
      return false;
    }
    Hold kind = t >= nextSurvive && (threat() || hungry()) ? Hold.DEFEND : night ? Hold.NIGHT
        : t >= nextHunt && p.getFoodData().getFoodLevel() < 14 && !hasFood() ? Hold.HUNT : null;
    if (kind == null) return false;
    held = t;
    log.add("stopped to " + kind.name().toLowerCase(java.util.Locale.ROOT) + " at " + p.blockPosition().toShortString()); System.out.println("[ClaudeCraft] survival pause " + kind + " at " + p.blockPosition().toShortString());
    Builder.suspend(); Bot.aside(); adris.altoclef.control.Nav.cancelAll(); Bot.walk(false, false, false);
    pause = watch(kind); surviving = true;
    return true;
  }
  /** eats, fights, hunts or sits out the night, then goes back to the spot */
  static Script.Op watch(Hold kind) {
    var b = AltoClef.getInstance();
    var from = Mod.mc().player.blockPosition();
    Script.Op main = kind == Hold.DEFEND ? Jobs.union("idle") : kind == Hold.HUNT ? Jobs.union("food 20")
        : Jobs.task(bed() ? new adris.altoclef.tasks.misc.SleepThroughNightTask() : new adris.altoclef.tasks.movement.NightShelterTask());
    var near = new Bot.Go(q -> q.equals(from), q -> Math.sqrt(q.distSqr(from)), false, false);
    // a shaft or a long hunt needs a path that may dig and pillar
    Script.Op far = kind == Hold.DEFEND ? null : Jobs.go(from.getX() + " " + from.getY() + " " + from.getZ());
    return new Script.Op() {
      int ticks; boolean safe;
      public String tick() {
        surviving = true;
        if (!safe) {
          String r = main.tick(); ++ticks;
          boolean done = kind == Hold.DEFEND ? ticks > 60 && !threat() && !b.getFoodChain().isTryingToEat() && !hungry() : kind == Hold.NIGHT && !dark();
          int cap = kind == Hold.DEFEND ? 1200 : kind == Hold.HUNT ? 6000 : 15000;
          if (r == null && !done && ticks < cap) return null;
          main.cancel(); safe = true;
          long now = System.currentTimeMillis();
          // pauses that only ever end by the clock would hide a hang for ever
          if (kind == Hold.DEFEND) { strikes = ticks >= cap ? strikes + 1 : 0; nextSurvive = now + (strikes >= 2 ? 300_000 : 5000); if (strikes >= 2) strikes = 0; }
          else if (kind == Hold.HUNT) nextHunt = now + (hasFood() ? 5000 : 600_000);
          else nextNight = now + 60_000;
          ticks = 0; return null;
        }
        String r = ++ticks < 2400 ? far != null ? far.tick() : ticks < 300 ? near.tick() : "ok" : "ok";
        if (r == null) return null;
        surviving = false; return "ok";
      }
      public void cancel() { surviving = false; if (!safe) main.cancel(); else if (far != null) far.cancel(); Bot.walk(false, false, false); }
    };
  }

  static void tick() {
    var p = Mod.mc().player;
    if (p == null) { run = null; reply("left the world"); return; }
    long t = System.currentTimeMillis();
    if (survive(t)) { if (++ticks % 20 == 0 && p.getHealth() <= 6) alert("low health"); if (waiter != null && t > deadline) reply(progress()); return; }
    String end = run.step();
    adris.altoclef.chains.MobDefenseChain.fightOrdered = end == null && isFight(run.command());
    if (end != null) { finish(end); return; }
    Pvp.gear(false);
    watchBreaking(t);
    if (++ticks % 20 != 0) { if (waiter != null && t > deadline) reply(progress()); return; }
    if (ticks % 200 == 0) Project.kit();
    if (p.isDeadOrDying()) { alert("player died"); if (!Mod.cfg.respawn) return; }
    else if (!Mod.cfg.defend && !Mod.mc().level.getEntities(p, p.getBoundingBox().inflate(6), e -> e instanceof Enemy && e.isAlive()).isEmpty()) alert("hostiles close and auto-defense is off");
    else if (p.getHealth() <= 6) alert("low health");
    guard(t);
    if (waiter != null && t > deadline) reply(progress());
  }
}
