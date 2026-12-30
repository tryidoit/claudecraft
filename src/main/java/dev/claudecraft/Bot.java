package dev.claudecraft;
import dev.claudecraft.mixin.KeyAccess;
import java.util.*;
import java.util.function.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

public final class Bot {
  /** returns null while running, else the result (starting with "err" on failure) */
  interface Task { String tick(); }
  public static boolean mining = false;
  private static final ArrayDeque<Supplier<Task>> queue = new ArrayDeque<>();
  private static final StringBuilder results = new StringBuilder();
  private static Task current;
  private static Consumer<String> done;
  private static boolean fleeing, sneak, sprint;
  private static long deadline;
  private static int ticks;
  private static float lastHp = 20;
  private static String lastMode = "";
  private static final Set<Integer> known = new HashSet<>();
  private static int dangerCount = 0, nextFlee;

  static LocalPlayer me() { return Mod.mc().player; }
  static boolean fleeing() { return fleeing; }
  static boolean idle() { return current == null && queue.isEmpty() && done == null; }

  private static void start(Consumer<String> cb) {
    if (current != null || !queue.isEmpty()) stop("replaced by new request");
    done = cb; results.setLength(0); deadline = System.currentTimeMillis() + 50000;
  }
  static void stop(String why) {
    queue.clear(); current = null; fleeing = false; sneak = false; sprint = false; release();
    if (done != null) { var d = done; done = null; d.accept(results + "err " + why); }
  }
  private static Object[] aside;
  /** a survival pause holds the running action instead of failing it */
  @SuppressWarnings("unchecked")
  static void aside() {
    if (current == null && done == null && queue.isEmpty()) return;
    aside = new Object[] {current, done, new java.util.ArrayList<>(queue), results.toString(), deadline - System.currentTimeMillis(), fleeing};
    current = null; done = null; queue.clear(); results.setLength(0); fleeing = false; release();
  }
  @SuppressWarnings("unchecked")
  static void back() {
    if (aside == null) return;
    current = (Task) aside[0]; done = (Consumer<String>) aside[1]; queue.clear(); queue.addAll((java.util.List<Supplier<Task>>) aside[2]);
    results.setLength(0); results.append((String) aside[3]); deadline = System.currentTimeMillis() + (Long) aside[4]; fleeing = (Boolean) aside[5]; aside = null;
  }
  static void drop() { aside = null; }
  static void release() {
    var o = Mod.mc().options;
    for (KeyMapping k : new KeyMapping[]{o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keySprint, o.keyUse, o.keyAttack}) k.setDown(false);
    mining = false; o.keyShift.setDown(sneak);
    if (Mod.mc().gameMode != null) Mod.mc().gameMode.stopDestroyBlock();
  }
  static void walk(boolean fwd, boolean jump, boolean run) {
    var o = Mod.mc().options; o.keyUp.setDown(fwd); o.keyJump.setDown(jump); o.keySprint.setDown(run || sprint);
  }
  static void look(Vec3 t) {
    Vec3 e = me().getEyePosition(); double dx = t.x - e.x, dy = t.y - e.y, dz = t.z - e.z;
    me().setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
    me().setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
  }
  static boolean reach(BlockPos p) { return me().isWithinBlockInteractionRange(p, 0); }

  static List<Entity> threats(double r) {
    List<Entity> l = new ArrayList<>();
    var gm = Mod.mc().gameMode.getPlayerMode().getName();
    if (!gm.equals("survival") && !gm.equals("adventure")) return l;
    for (Entity e : Mod.mc().level.entitiesForRendering()) {
      if (!(e instanceof Enemy) || !e.isAlive()) continue;
      String id = World.id(e);
      if (id.equals("enderman") || id.equals("zombified_piglin")) continue;
      if (e.distanceTo(me()) <= (id.equals("creeper") ? r + 3 : r) && me().hasLineOfSight(e)) l.add(e);
    }
    return l;
  }

  static void tick() {
    var mc = Mod.mc();
    if (mc.player == null || mc.level == null || mc.gameMode == null) { if (done != null || current != null) stop("left world"); known.clear(); return; }
    ticks++;
    boolean hurt = me().getHealth() < lastHp - 0.4f;
    boolean active = Mod.cfg.enabled && System.currentTimeMillis() - Mod.lastCall < 600000;
    if (active) {
      if (hurt) {
        dangerCount++;
        // only what auto-defense cannot handle is worth the AI's attention
        if (me().getHealth() <= 8 && !threats(8).isEmpty()) Mod.event("danger hp=" + Math.round(me().getHealth()) + " " + World.id(threats(8).get(0)) + " close");
      }
      if (ticks % 10 == 0) {
        String gm = mc.gameMode.getPlayerMode().getName();
        if (!gm.equals(lastMode)) { if (!lastMode.isEmpty()) Mod.event("gamemode now " + gm); lastMode = gm; }
        for (Entity e : threats(8)) if (known.add(e.getId())) dangerCount++;
        if (me().isDeadOrDying() && lastHp > 0) Mod.event("you died; act respawn");
      }
    }
    lastHp = me().getHealth();
    if (!Mod.cfg.enabled) { if (current != null) stop("disabled"); return; }
    if (me().isDeadOrDying() && current != null) { stop("you died"); return; }

    if (hurt && Mod.cfg.flee && !fleeing && done != null && current != null && !(current instanceof Attack) && !threats(5).isEmpty()) stop("interrupted: mob attacking");
    // the player swinging is a fight of their own: don't walk them away from it
    if (mc.options.keyAttack.isDown()) nextFlee = Math.max(nextFlee, ticks + 100);
    if (current == null && queue.isEmpty() && done == null && active && !Auto.active() && Mod.cfg.flee && !me().isDeadOrDying() && ticks >= nextFlee && ticks % 5 == 0 && !mc.options.keyUp.isDown()) {
      List<Entity> t = threats(6);
      if (!t.isEmpty()) flee(t);
    }
    // cornered, or caught while fleeing: hit back rather than stand and take it
    if (active && !Auto.active() && Mod.cfg.flee && (current == null && done == null || fleeing) && !mc.options.keyAttack.isDown() && me().getAttackStrengthScale(0.5f) >= 0.99f)
      for (Entity e : threats(5)) if (!World.id(e).equals("creeper") && me().isWithinEntityInteractionRange(e, -0.2)) {
        Inv.weapon(); look(e.getEyePosition()); mc.gameMode.attack(me(), e);
        me().swing(InteractionHand.MAIN_HAND, me().getMainHandItem().getAttackAnimation(), false);
        break;
      }
    if (current == null) {
      if (queue.isEmpty()) {
        if (done != null) { release(); var d = done; done = null; d.accept(results.length() == 0 ? "ok" : results.toString().trim()); }
        return;
      }
      try { current = queue.poll().get(); } catch (Exception e) { results.append("err bad action: ").append(e.getMessage()); queue.clear(); return; }
    }
    String r;
    try { r = System.currentTimeMillis() > deadline && !fleeing ? "err time limit (50s); call again to continue" : current.tick(); }
    catch (Exception e) { e.printStackTrace(); r = "err " + e; }
    if (r != null) {
      current = null; mining = false; walk(false, false, false);
      results.append(r).append(Mod.NL);
      if (r.startsWith("err")) { queue.clear(); }
      if (fleeing) { fleeing = false; nextFlee = ticks + 60; if (r.startsWith("err")) Mod.event("flee failed (cornered?), at " + World.rel(me().blockPosition())); }
    }
    mc.options.keyShift.setDown(sneak);
  }

  private static void flee(List<Entity> t) {
    fleeing = true; Inv.close(); deadline = System.currentTimeMillis() + 15000; results.setLength(0);
    Predicate<BlockPos> safe = p -> t.stream().allMatch(e -> p.distToCenterSqr(e.position()) > 256) && Nav.floor(p.below());
    ToDoubleFunction<BlockPos> h = p -> { double m = 1000; for (Entity e : t) m = Math.min(m, Math.sqrt(p.distToCenterSqr(e.position()))); return Math.max(0, 17 - m); };
    queue.add(() -> new Go(safe, h, false, true));
  }

  // ---------- travel ----------
  static boolean baritone(BlockPos g) {
    if (!FabricLoader.getInstance().isModLoaded("baritone")) return false;
    try {
      Object provider = Class.forName("baritone.api.BaritoneAPI").getMethod("getProvider").invoke(null);
      Object b = Class.forName("baritone.api.IBaritoneProvider").getMethod("getPrimaryBaritone").invoke(provider);
      Object cm = Class.forName("baritone.api.IBaritone").getMethod("getCommandManager").invoke(b);
      return (Boolean) Class.forName("baritone.api.command.manager.ICommandManager").getMethod("execute", String.class).invoke(cm, g == null ? "cancel" : "goto " + g.getX() + " " + g.getY() + " " + g.getZ());
    } catch (Exception e) { return false; }
  }

  static final class Go implements Task {
    final Predicate<BlockPos> goal; final ToDoubleFunction<BlockPos> h; final boolean dig, run;
    List<BlockPos> path; int i, age, replans; Vec3 mark; BlockPos line, bari; Supplier<BlockPos> moving;
    Go(Predicate<BlockPos> goal, ToDoubleFunction<BlockPos> h, boolean dig, boolean run) { this.goal = goal; this.h = h; this.dig = dig; this.run = run; }
    static Go near(BlockPos t, double dist, boolean dig) {
      return new Go(p -> p.distSqr(t) <= dist * dist && Math.abs(p.getY() - t.getY()) <= Math.max(2, dist), p -> Math.sqrt(p.distSqr(t)), dig, false);
    }
    static Go see(BlockPos t) { return new Go(q -> q.distSqr(t) <= 20 && sight(eyeAt(q), t) != null, q -> Math.sqrt(q.distSqr(t)), false, false); }
    public String tick() {
      BlockPos at = me().blockPosition();
      if (bari != null) {
        if (goal.test(at)) { baritone(null); return "ok arrived"; }
        if (++age % 200 == 0) { if (mark != null && mark.distanceTo(me().position()) < 1) { baritone(null); return "err baritone made no progress"; } mark = me().position(); }
        return null;
      }
      if (goal.test(at) && (me().onGround() || me().isInWater() || me().getAbilities().flying)) return "ok arrived";
      if (path == null) {
        if (line != null) path = new ArrayList<>(List.of(line));
        else path = Nav.find(at, goal, h, dig, dig && scaffold() >= 0, threats(16));
        i = 0; age = 0; mark = me().position();
        if (path.isEmpty()) return goal.test(at) ? "ok arrived" : "err no path" + (dig ? "" : " (try dig=true)");
      }
      if (i >= path.size()) { if (goal.test(at)) return "ok arrived"; return replan(); }
      BlockPos n = path.get(i);
      Vec3 c = Vec3.atBottomCenterOf(n);
      double dx = c.x - me().getX(), dz = c.z - me().getZ(), flat = Math.sqrt(dx * dx + dz * dz), dy = n.getY() - me().getY();
      if (flat < 0.4 && Math.abs(dy) < 1.1) { i++; return null; }
      if (dig) {
        for (BlockPos b : new BlockPos[]{dy > 0.6 ? at.above(2) : n, n.above(), n}) {
          if (!Nav.open(b) && reach(b)) { walk(false, false, false); if (!mine(b)) { BlockPos f = ray(me().getEyePosition(), Vec3.atCenterOf(b)).getBlockPos(); if (Nav.breakable(f)) mine(f); else return replan(); } age = 0; return null; }
        }
        mining = false;
        boolean pillar = n.getX() == at.getX() && n.getZ() == at.getZ() && n.getY() > at.getY() && !me().isInWater();
        if (pillar) {
          int slot = scaffold();
          if (slot >= 0) {
            Inv.select(slot); walk(false, true, false);
            BlockPos under = n.below();
            if (me().getY() > under.getY() + 1.0 && Nav.state(under).canBeReplaced()) click(under.below(), Direction.UP);
            if (++age > 60) return replan();
            return null;
          }
        }
        BlockPos under = n.below();
        if (!Nav.floor(under) && Nav.state(under).canBeReplaced() && flat < 1.6 && Math.abs(dy) < 1.2) {
          int slot = scaffold();
          if (slot >= 0) { Inv.select(slot); walk(false, false, false); if (++age % 4 == 0) placeAt(under); if (age > 60) return replan(); return null; }
        }
      }
      if (Nav.woodDoor(n) && !Nav.state(n).getValue(net.minecraft.world.level.block.DoorBlock.OPEN) && reach(n) && ticks % 8 == 0) click(n, Direction.UP);
      float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
      me().setYRot(yaw); me().setXRot(10);
      boolean jump = me().isInWater() ? dy > -0.3 : (dy > 0.6 && flat < 1.6) || (me().horizontalCollision && me().onGround());
      walk(flat > 0.15, jump, run || (path.size() - i > 4 && flat > 0.8));
      if (++age % 30 == 0) { if (mark.distanceTo(me().position()) < 0.5) return replan(); mark = me().position(); }
      return null;
    }
    private String replan() {
      walk(false, false, false);
      if (line != null && replans > 0) return "err straight line blocked (use mode=path)";
      path = null; return ++replans > 8 ? "err stuck at " + World.rel(me().blockPosition()) : null;
    }
  }

  static int scaffold() {
    var inv = me().getInventory();
    for (int s = 0; s < 36; s++) {
      var st = inv.getItem(s); if (st.isEmpty()) continue;
      String id = BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
      if (id.equals("dirt") || id.equals("cobblestone") || id.equals("netherrack") || id.equals("cobbled_deepslate")) return s;
    }
    return -1;
  }

  static Vec3 eyeAt(BlockPos q) { return Vec3.atBottomCenterOf(q).add(0, 1.62, 0); }
  static BlockHitResult ray(Vec3 eye, Vec3 to) { return Mod.mc().level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, me())); }
  /** a hit on block p with nothing in the way, or null */
  static BlockHitResult sight(Vec3 eye, BlockPos p) {
    var shape = Nav.state(p).getShape(Mod.mc().level, p); if (shape.isEmpty()) return null;
    var box = shape.bounds().move(p.getX(), p.getY(), p.getZ()); Vec3 c = box.getCenter();
    BlockHitResult h = ray(eye, c); if (h.getBlockPos().equals(p)) return h;
    for (Direction d : Direction.values()) {
      h = ray(eye, c.add(d.getStepX() * box.getXsize() * 0.45, d.getStepY() * box.getYsize() * 0.45, d.getStepZ() * box.getZsize() * 0.45));
      if (h.getBlockPos().equals(p)) return h;
    }
    return null;
  }
  static BlockHitResult sight(BlockPos p) { return sight(me().getEyePosition(), p); }
  private static BlockPos aimed;
  private static int aim;
  /** best slot of the whole inventory for st: one that gets the drops, not about to break, then fastest */
  private static int toolSlot(net.minecraft.world.level.block.state.BlockState st) {
    var inv = me().getInventory(); int best = inv.getSelectedSlot(); float score = score(inv.getItem(best), st);
    for (int s = 0; s < 36; s++) { float v = score(inv.getItem(s), st); if (v > score) { best = s; score = v; } }
    return best;
  }
  private static float score(net.minecraft.world.item.ItemStack i, net.minecraft.world.level.block.state.BlockState st) {
    boolean drops = !st.requiresCorrectToolForDrops() || i.isCorrectToolForDrops(st);
    boolean worn = i.isDamageableItem() && i.getMaxDamage() - i.getDamageValue() <= 2;
    return (drops ? 10000 : 0) + (worn ? 0 : 5000) + i.getDestroySpeed(st);
  }
  private static void equipFor(net.minecraft.world.level.block.state.BlockState st) {
    var inv = me().getInventory(); int s = toolSlot(st);
    if (s < 9) inv.setSelectedSlot(s);
    else if (me().containerMenu == me().inventoryMenu) Mod.mc().gameMode.handleContainerInput(me().inventoryMenu.containerId, s, inv.getSelectedSlot(), net.minecraft.world.inventory.ContainerInput.SWAP, me());
  }
  /** breaks exactly p; does nothing and returns false if p is hidden */
  static boolean mine(BlockPos p) {
    BlockHitResult h = sight(p);
    if (h == null) { mining = false; return false; }
    if (!mining) {
      equipFor(Nav.state(p));
    }
    look(h.getLocation());
    if (!p.equals(aimed)) { aimed = p.immutable(); aim = 0; }
    if (aim++ < 3) return true;
    mining = true;
    Mod.mc().gameMode.continueDestroyBlock(p, h.getDirection());
    me().swing(InteractionHand.MAIN_HAND, me().getMainHandItem().getAttackAnimation(), false);
    return true;
  }
  static void click(BlockPos p, Direction face) {
    Vec3 hit = Vec3.atCenterOf(p).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
    look(hit);
    Mod.mc().gameMode.useItemOn(me(), InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, p, false));
    me().swing(InteractionHand.MAIN_HAND, me().getMainHandItem().getAttackAnimation(), false);
  }
  static boolean placeAt(BlockPos p) {
    for (Direction d : new Direction[]{Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP}) {
      BlockPos n = p.relative(d);
      if (!Nav.state(n).canBeReplaced()) { click(n, d.getOpposite()); return true; }
    }
    return false;
  }

  /** mine or place every block in a box, walking into reach as needed */
  static final class Area implements Task {
    final List<BlockPos> todo = new ArrayList<>(); final String item; Go go; int wait, tries, walks, ok, skipped, deferred, lost; String hidden = "";
    Area(BlockPos a, BlockPos b, String item) {
      this.item = item;
      for (BlockPos p : BlockPos.betweenClosed(a, b)) { todo.add(p.immutable()); if (todo.size() > 512) throw new IllegalArgumentException("max 512 blocks"); }
      todo.sort(Comparator.<BlockPos>comparingInt(p -> item == null ? -p.getY() : p.getY()).thenComparingDouble(p -> p.distSqr(me().blockPosition())));
      if (item == null) {
        around = net.minecraft.world.phys.AABB.encapsulatingFullBlocks(a, b).inflate(3, 1, 3).expandTowards(0, -4, 0);
        for (var e : drops()) old.add(e.getId());
      }
    }
    /* drops of this job: whatever lies near the box now and did not before */
    private final java.util.Set<Integer> old = new java.util.HashSet<>(); private net.minecraft.world.phys.AABB around;
    private net.minecraft.world.entity.item.ItemEntity want; private boolean side; private int settle, push, chased, left;
    private List<net.minecraft.world.entity.item.ItemEntity> drops() { return Mod.mc().level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, around); }
    private void drop(boolean lost) { if (lost) left++; old.add(want.getId()); want = null; side = false; push = 0; go = null; walk(false, false, false); }
    /** walk onto what was mined; true when nothing more can be fetched */
    private boolean collect() {
      if (settle < 15) { settle++; walk(false, false, false); return false; }
      if (want != null && !want.isAlive()) drop(false);
      if (want == null) {
        for (var e : drops()) if (e.isAlive() && !old.contains(e.getId()) && (want == null || e.distanceTo(me()) < want.distanceTo(me()))) want = e;
        if (want == null) return true;
        if (++chased > 64) { for (var e : drops()) if (e.isAlive() && !old.contains(e.getId())) left++; want = null; return true; }
      }
      if (push > 0) {
        // arrived but not touching it yet: step straight at it
        if (++push > 25 || Math.abs(want.getY() - me().getY()) > 1.5 || want.distanceTo(me()) > 2.5) drop(true);
        else { look(want.position()); walk(true, false, false); }
        return false;
      }
      if (go == null) {
        BlockPos t = want.blockPosition();
        go = new Go(q -> side ? Math.abs(q.getX() - t.getX()) + Math.abs(q.getZ() - t.getZ()) <= 1 && Math.abs(q.getY() - t.getY()) <= 1 : q.equals(t), q -> Math.sqrt(q.distSqr(t)), false, false);
      }
      String r = go.tick();
      if (r == null) return false;
      go = null; walk(false, false, false);
      if (!r.startsWith("err")) push = 1; else if (!side) side = true; else drop(true);
      return false;
    }
    public String tick() {
      if (todo.isEmpty() && item == null && ok > 0 && !me().getAbilities().instabuild && !collect()) return null;
      if (todo.isEmpty() && left > 0 && !hidden.contains("drops")) hidden += " (" + left + (me().getInventory().getFreeSlot() < 0 ? " drops left, inventory full)" : " drops out of reach)");
      if (todo.isEmpty()) return (ok == 0 && skipped > 0 ? "err " : "ok ") + (item == null ? "mined " : "placed ") + ok + (skipped > 0 ? " skipped " + skipped : "") + hidden;
      BlockPos p = todo.get(0);
      var st = Nav.state(p);
      if (item == null) {
        if (st.isAir() || !st.getFluidState().isEmpty() && st.getCollisionShape(Mod.mc().level, p).isEmpty()) { next(tries > 0); return null; }
        if (st.getDestroySpeed(Mod.mc().level, p) < 0) { skipped++; next(false); return null; }
        if (!me().getAbilities().instabuild && st.requiresCorrectToolForDrops() && !me().getInventory().getItem(toolSlot(st)).isCorrectToolForDrops(st))
          return "err need a better tool for " + World.id(st) + " at " + World.rel(p) + " (mined " + ok + ")";
      } else {
        if (!st.canBeReplaced()) { next(tries > 0); return null; }
        if (tries > 3) { skipped++; next(false); return null; }
        if (!Inv.hold(item)) return "err no " + item + " (placed " + ok + ")";
      }
      boolean inside = item != null && me().getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p));
      // bobbing hides the block for a few ticks; keep the swing instead of walking off
      if (item == null && go == null && mining && p.equals(aimed) && reach(p) && sight(p) == null && ++lost < 30) return null;
      lost = 0;
      if (go != null || !reach(p) || inside || (item == null && sight(p) == null)) {
        if (go == null) go = item == null ? Go.see(p) : new Go(q -> q.distSqr(p) < 16 && (item == null || Math.abs(q.getX() - p.getX()) > 1 || Math.abs(q.getZ() - p.getZ()) > 1 || q.getY() > p.getY()), q -> Math.sqrt(q.distSqr(p)), false, false);
        String r = go.tick();
        if (r == null) return null;
        go = null; walk(false, false, false);
        if (r.startsWith("err") || ++walks > 4) giveUp(p);
        return null;
      }
      if (item == null) { if (mine(p)) tries = 1; if (++wait > 1200) { skipped++; next(false); } return null; }
      look(Vec3.atCenterOf(p));
      if (++wait < 3) return null;
      wait = 0; tries++;
      if (!placeAt(p)) { todo.remove(0); if (++skipped < 600) todo.add(p); if (skipped > 40) return "err nothing to place against"; tries = 0; }
      return null;
    }
    /** try other blocks of the box first, since breaking them may uncover this one */
    private void giveUp(BlockPos p) {
      if (item == null && ++deferred <= todo.size() * 2) { todo.remove(0); todo.add(p); walks = 0; wait = 0; return; }
      if (item == null) { BlockPos f = ray(me().getEyePosition(), Vec3.atCenterOf(p)).getBlockPos(); hidden = " (" + World.rel(p) + " unreachable, behind " + World.id(Nav.state(f)) + "@" + World.rel(f) + ")"; }
      skipped++; next(false);
    }
    private void next(boolean counted) { aimed = null; if (counted) ok++; todo.remove(0); mining = false; wait = 0; tries = 0; walks = 0; go = null; }
  }

  static final class Attack implements Task {
    final int id; int age; Go go, away; private Entity seen;
    /** A lit creeper nearby, or one crowding us that is not what we came to hit. */
    private static Entity creeper(Entity target) {
      for (Entity e : Mod.mc().level.entitiesForRendering())
        if (e instanceof net.minecraft.world.entity.monster.Creeper c && c.isAlive()
            && (c.getSwellDir() > 0 && me().distanceTo(c) < 7 || c != target && me().distanceTo(c) < 4.5)) return c;
      return null;
    }
    Attack(int id) { this.id = id; }
    public String tick() {
      Entity e = Mod.mc().level.getEntity(id);
      if (e != null) seen = e;
      if (e == null || !e.isAlive()) {
        if (age == 0) return "err no entity #" + id;
        // a mob that only unloaded or despawned was not killed
        return !(seen instanceof net.minecraft.world.entity.LivingEntity l) || l.isDeadOrDying() ? "ok target dead" : "err lost target #" + id;
      }
      if (++age > 600) return "err attack timeout";
      if (me().getHealth() <= 6) { return "err low health hp=" + Math.round(me().getHealth()) + ": eat or get away, then attack again"; }
      var boom = creeper(e);
      if (boom instanceof net.minecraft.world.entity.monster.Creeper c) {
        go = null;
        // hit and run: each full swing knocks it back, so it dies without getting to swell
        if (me().isWithinEntityInteractionRange(c, -0.1) && me().hasLineOfSight(c) && me().getAttackStrengthScale(0.5f) >= 0.99f) {
          Inv.weapon();
          look(c.getEyePosition());
          Mod.mc().gameMode.attack(me(), c);
          me().swing(InteractionHand.MAIN_HAND, me().getMainHandItem().getAttackAnimation(), false);
        }
        if (c.getSwellDir() <= 0) {
          // let it walk into reach instead of running circles around it
          away = null; walk(false, false, false); look(c.getEyePosition());
          return null;
        }
        Vec3 from = c.position();
        if (away == null) away = new Go(p -> p.distToCenterSqr(from) > 100 && Nav.floor(p.below()), p -> Math.max(0, 11 - Math.sqrt(p.distToCenterSqr(from))), false, true);
        if (away.tick() != null) away = null;
        return null;
      }
      away = null;
      if (!me().isWithinEntityInteractionRange(e, -0.3) || !me().hasLineOfSight(e)) {
        if (go == null || age % 20 == 0) go = Go.near(e.blockPosition(), 2, false);
        String r = go.tick();
        if (r != null) { go = null; if (r.startsWith("err")) return r; }
        return null;
      }
      walk(false, false, false);
      if (age % 10 == 1) Inv.weapon();
      look(e.getEyePosition());
      if (me().getAttackStrengthScale(0.5f) >= 0.99f) { Mod.mc().gameMode.attack(me(), e); me().swing(InteractionHand.MAIN_HAND, me().getMainHandItem().getAttackAnimation(), false); }
      return null;
    }
  }

  private static Task once(Supplier<String> s) { return () -> s.get(); }
  private static Task after(Runnable first, int n, Supplier<String> then) {
    int[] t = {0};
    return () -> { if (t[0] == 0) first.run(); return ++t[0] > n ? then.get() : null; };
  }
  private static Task reachThen(Supplier<Boolean> inReach, Supplier<Go> travel, Task then) {
    Go[] go = {null};
    return () -> {
      if (go[0] != null || !inReach.get()) {
        if (go[0] == null) go[0] = travel.get();
        String r = go[0].tick();
        if (r == null) return null;
        go[0] = null; walk(false, false, false);
        if (r.startsWith("err")) return r;
        if (!inReach.get()) return "err out of reach";
        return null;
      }
      return then.tick();
    };
  }

  private static Task openBlock(BlockPos p) {
    return reachThen(() -> reach(p) && (Nav.state(p).isAir() || sight(p) != null), () -> Go.see(p), after(() -> {
      Inv.close(); BlockHitResult h = sight(p);
      if (h == null) { click(p, Direction.UP); return; }
      look(h.getLocation()); Mod.mc().gameMode.useItemOn(me(), InteractionHand.MAIN_HAND, h);
    }, 8, () -> "ok" + Inv.screenSummary()));
  }
  /** crafts, finding, opening and closing a nearby table by itself when the recipe needs one */
  private static Task craftAuto(String item, int want) {
    Task[] t = {Inv.craft(item, want), null};
    boolean[] opened = {false};
    return () -> {
      if (t[1] != null) { String o = t[1].tick(); if (o == null) return null; t[1] = null; if (o.startsWith("err")) return o; t[0] = Inv.craft(item, want); return null; }
      String r = t[0].tick(); if (r == null) return null;
      boolean atTable = me().containerMenu instanceof CraftingMenu;
      if (r.startsWith("err cannot craft") && !atTable && !opened[0]) {
        BlockPos at = me().blockPosition(), best = null;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-16, -4, -16), at.offset(16, 4, 16)))
          if (Nav.state(q).is(Blocks.CRAFTING_TABLE) && (best == null || q.distSqr(at) < best.distSqr(at))) best = q.immutable();
        if (best == null) return r + " (no table within 16)";
        opened[0] = true; Inv.close(); t[1] = openBlock(best); return null;
      }
      if (atTable) Inv.close();
      return r;
    };
  }
  static void go(String to, String mode, boolean dig, int near, Consumer<String> cb) {
    start(cb);
    queue.add(() -> {
      Inv.close();
      BlockPos t;
      if (to.startsWith("#")) { Entity e = Mod.mc().level.getEntity(Integer.parseInt(to.substring(1))); if (e == null) return once(() -> "err no entity"); t = e.blockPosition(); }
      else if (to.contains(",")) {
        String[] a = to.split(",");
        t = a.length == 2 ? new BlockPos(Integer.parseInt(a[0].trim()) + World.ox, me().blockPosition().getY(), Integer.parseInt(a[1].trim()) + World.oz) : World.pos(to);
      } else {
        var m = Mod.memLoad().getAsJsonObject(to);
        if (m == null || !m.has("x")) return once(() -> "err unknown place");
        t = new BlockPos(m.get("x").getAsInt(), m.get("y").getAsInt(), m.get("z").getAsInt());
      }
      boolean flatGoal = to.split(",").length == 2;
      Go g = flatGoal ? new Go(p -> Math.abs(p.getX() - t.getX()) <= near && Math.abs(p.getZ() - t.getZ()) <= near, p -> Math.hypot(p.getX() - t.getX(), p.getZ() - t.getZ()), dig, false) : Go.near(t, near, dig);
      double d = Math.sqrt(me().blockPosition().distSqr(t));
      boolean useLine = mode.equals("line") || (mode.equals("auto") && !dig && d < 6 && Math.abs(t.getY() - me().blockPosition().getY()) <= 1);
      if (useLine) g.line = t;
      else if (mode.equals("baritone") || (mode.equals("auto") && !dig && d > 64 && threats(24).isEmpty())) {
        if (!flatGoal && baritone(t)) g.bari = t;
        else if (mode.equals("baritone")) return once(() -> "err baritone unavailable (needs x,y,z and the mod)");
      }
      return g;
    });
  }

  private static final Set<String> SURVIVAL_COMMANDS = Set.of("gamemode", "msg", "tell", "w", "me", "say", "teammsg", "tm", "trigger", "help", "list");
  private static final Set<String> KEEP_SCREEN = Set.of("craft", "mv", "shift", "drop", "gui", "press", "type", "enter", "trade", "button", "close", "cmd", "chat", "wait", "respawn", "sneak", "sprint");
  static void act(String script, Consumer<String> cb) {
    start(cb);
    for (String raw : script.split(";")) {
      String cmd = raw.trim(); if (cmd.isEmpty()) continue;
      String[] a = cmd.split(" +");
      String rest = cmd.substring(a[0].length()).trim();
      queue.add(() -> { if (!KEEP_SCREEN.contains(a[0])) Inv.close(); return parse(a, rest); });
    }
    if (queue.isEmpty()) results.append("err empty");
  }

  private static Task parse(String[] a, String rest) {
    var mc = Mod.mc(); var gm = mc.gameMode;
    if (me().getAbilities().instabuild) Backup.hold(false);
    switch (a[0]) {
      case "mine" -> { BlockPos p = World.pos(a[1]); return new Area(p, a.length > 2 ? World.pos(a[2]) : p, null); }
      case "place" -> { BlockPos p = World.pos(a[2]); return new Area(p, a.length > 3 ? World.pos(a[3]) : p, a[1]); }
      case "use" -> {
        if (a[1].startsWith("#")) {
          Entity e = mc.level.getEntity(Integer.parseInt(a[1].substring(1)));
          if (e == null) return once(() -> "err no entity");
          return reachThen(() -> me().isWithinEntityInteractionRange(e, -0.3) && me().hasLineOfSight(e), () -> Go.near(e.blockPosition(), 2, false), after(() -> { Inv.close(); look(e.getEyePosition()); gm.interact(me(), e, new EntityHitResult(e), InteractionHand.MAIN_HAND); }, 8, () -> "ok" + Inv.screenSummary()));
        }
        BlockPos p = World.pos(a[1]);
        return openBlock(p);
      }
      case "useitem" -> { int n = a.length > 1 ? Integer.parseInt(a[1]) : 2; if (a.length > 2) { Entity e = a[2].startsWith("#") ? mc.level.getEntity(Integer.parseInt(a[2].substring(1))) : null; look(e != null ? e.getEyePosition() : Vec3.atCenterOf(World.pos(a[2]))); } return after(() -> { gm.useItem(me(), InteractionHand.MAIN_HAND); mc.options.keyUse.setDown(true); }, Math.min(200, n), () -> { mc.options.keyUse.setDown(false); return "ok"; }); }
      case "eat" -> {
        if (a.length > 1) { if (!Inv.hold(a[1])) return once(() -> "err no " + a[1]); }
        else if (!Inv.holdFood()) return once(() -> "err no food");
        me().setXRot(-60);
        return after(() -> { gm.useItem(me(), InteractionHand.MAIN_HAND); mc.options.keyUse.setDown(true); }, 40, () -> { mc.options.keyUse.setDown(false); return "ok food=" + me().getFoodData().getFoodLevel(); });
      }
      case "attack" -> { return new Attack(Integer.parseInt(a[1].replace("#", ""))); }
      case "hold" -> { return once(() -> Inv.hold(a[1]) ? "ok" : "err no " + a[1]); }
      case "mv" -> { return once(() -> Inv.move(a[1], a[2], a.length > 3 ? Integer.parseInt(a[3]) : 0)); }
      case "shift" -> { return once(() -> Inv.shift(a[1])); }
      case "drop" -> { return once(() -> Inv.drop(a[1], a.length > 2)); }
      case "craft" -> { return craftAuto(a[1], a.length > 2 ? Integer.parseInt(a[2]) : 1); }
      case "close" -> { return once(() -> { Inv.close(); return "ok"; }); }
      case "gui" -> { return once(() -> "ok" + Inv.screenSummary()); }
      case "press" -> { return after(() -> Inv.press(rest), 6, () -> Inv.lastPress + Inv.screenSummary()); }
      case "type" -> { return once(() -> Inv.type(rest)); }
      case "enter" -> { return after(Inv::enter, 4, () -> "ok"); }
      case "trade" -> { return after(() -> Inv.trade(Integer.parseInt(a[1])), 8, () -> Inv.lastPress); }
      case "button" -> { return after(() -> gm.handleInventoryButtonClick(me().containerMenu.containerId, Integer.parseInt(a[1])), 6, () -> "ok" + Inv.screenSummary()); }
      case "jump" -> { return after(() -> mc.options.keyJump.setDown(true), 4, () -> { mc.options.keyJump.setDown(false); return "ok"; }); }
      case "sneak" -> { return once(() -> { sneak = !a[1].equals("off"); return "ok"; }); }
      case "sprint" -> { return once(() -> { sprint = !a[1].equals("off"); return "ok"; }); }
      case "respawn" -> { return after(() -> { me().respawn(); mc.gui.setScreen(null); }, 20, () -> "ok"); }
      case "chat" -> { return once(() -> { if (rest.startsWith("/")) return "err use cmd"; me().connection.sendChat(rest); return "ok"; }); }
      case "cmd" -> {
        if (!Mod.cfg.commands) return once(() -> "err commands disabled by player");
        String line = rest.startsWith("/") ? rest.substring(1) : rest;
        String name = line.split(" ")[0].toLowerCase(java.util.Locale.ROOT).replace("minecraft:", "");
        if (name.equals("cc") || name.equals("claudecraft")) return once(() -> "err ClaudeCraft commands are for the player only");
        if (!me().getAbilities().instabuild && !SURVIVAL_COMMANDS.contains(name)) return once(() -> "err /" + name + " is blocked outside creative. Only if the user asked for it: cmd gamemode creative, run it, then switch back");
        return after(() -> me().connection.sendCommand(line), 10, () -> "ok sent");
      }
      case "wait" -> {
        int n = (int) (Math.min(45, Double.parseDouble(a[1])) * 20); int[] t = {0}; int seen = dangerCount;
        return () -> dangerCount != seen ? "ok woke: danger" : ++t[0] >= n ? "ok" : null;
      }
      default -> { return once(() -> "err unknown action " + a[0]); }
    }
  }

  // ---------- keybinds ----------
  static void key(String q, String run, int hold, Consumer<String> cb) {
    KeyMapping[] all = Mod.mc().options.keyMappings;
    if (run == null) {
      StringBuilder b = new StringBuilder();
      for (KeyMapping k : all) {
        String n = k.getName().replace("key.", ""), label = net.minecraft.network.chat.Component.translatable(k.getName()).getString();
        if (q.isEmpty() || (n + " " + label).toLowerCase().contains(q.toLowerCase())) b.append(n).append(q.isEmpty() ? "" : "(" + label + ")").append(' ');
      }
      cb.accept(b.length() == 0 ? "no match" : b.toString().trim()); return;
    }
    for (KeyMapping k : all) {
      if (!k.getName().equals(run) && !k.getName().equals("key." + run)) continue;
      if (k == Mod.panic) break;
      start(cb);
      queue.add(() -> after(() -> { Inv.close(); k.setDown(true); ((KeyAccess) k).cc$setClicks(((KeyAccess) k).cc$clicks() + 1); }, Math.max(1, Math.min(200, hold)), () -> { k.setDown(false); return "ok" + Inv.screenSummary(); }));
      return;
    }
    cb.accept("err no such key");
  }
}
