package dev.claudecraft;

import baritone.api.BaritoneAPI;
import baritone.api.schematic.AbstractSchematic;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Places a set of blocks the way a player would: walking builder, or Turbo in creative singleplayer. */
final class Builder implements Script.Op {
  private final Map<BlockPos, BlockState> plan;
  private final boolean replace, fast;
  private Set<BlockPos> overwrite = Set.of();
  private Iterator<Map.Entry<BlockPos, BlockState>> instant;
  private int settle, retries;
  private boolean noTurbo;
  /** survival: the slice of the plan being supplied and built now */
  private Map<BlockPos, BlockState> batch;
  private int batchStart, stalls;
  private Script.Op travel;
  /** inventory stacks of material one slice may need, leaving room for tools, food and scaffolding */
  private static final int SLOTS = Integer.getInteger("cc.slots", 20);
  private Script.Op gather;
  private boolean started, building;
  private long startAt;
  private BlockPos min;

  Builder(Map<BlockPos, BlockState> plan, boolean replace, boolean fast) { this.plan = plan; this.replace = replace; this.fast = fast; }

  Builder(Map<BlockPos, BlockState> plan, boolean replace, boolean fast, Set<BlockPos> overwrite) { this(plan, replace, fast); this.overwrite = overwrite; }
  static String key(BlockState s) { return BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath(); }

  static boolean matches(BlockState now, BlockState want) { return want.isAir() ? now.isAir() : now.getBlock() == want.getBlock(); }

  /** Catches plans that cannot work or would destroy more than was asked, before anything is touched. */
  static String invalid(Map<BlockPos, BlockState> cells, boolean replace) { return invalid(cells, replace, Set.of()); }
  static String invalid(Map<BlockPos, BlockState> cells, boolean replace, Set<BlockPos> overwrite) {
    var level = Mod.mc().level;
    for (var e : cells.entrySet()) {
      BlockPos p = e.getKey(); BlockState want = e.getValue();
      if (level.isOutsideBuildHeight(p)) return "y " + p.getY() + " is outside the world height";
      if (!level.getWorldBorder().isWithinBounds(p)) return World.rel(p) + " is outside the world border";
      if (!level.getChunkSource().hasChunk(p.getX() >> 4, p.getZ() >> 4)) { if (farLater) continue; return World.rel(p) + " is too far away to see, travel closer first"; }
      BlockState now = level.getBlockState(p);
      boolean removes = want.isAir() ? !now.isAir() : Turbo.inTheWay(now, want);
      if (!removes) continue;
      if (!replace && overwrite.contains(p) && !now.hasBlockEntity()) continue;
      if (!replace && now.hasBlockEntity()) return Turbo.describe(p) + " may hold items or data, set replace to remove it";
      if ((want.isAir() || replace) && !Mod.mc().player.getAbilities().instabuild && now.getDestroySpeed(level, p) < 0) return Turbo.describe(p) + " cannot be broken";
    }
    return null;
  }

  private int placed() {
    int n = 0;
    for (var e : plan.entrySet()) if (matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue())) n++;
    return n;
  }

  /** how far the build has come: solid blocks standing plus materials already carried for the rest. Unloaded ground reads as air, so cleared cells only count where the chunk is in */
  int progress() {
    int n = 0;
    Map<String, Integer> missing = new HashMap<>();
    for (var e : plan.entrySet()) {
      if (e.getValue().isAir()) { BlockPos q = e.getKey(); if (Mod.mc().level.getChunkSource().hasChunk(q.getX() >> 4, q.getZ() >> 4) && Mod.mc().level.getBlockState(q).isAir()) n++; continue; }
      if (matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue())) n++;
      else if (cost(e.getValue()) > 0) missing.merge(item(e.getValue()), cost(e.getValue()), Integer::sum);
    }
    for (var e : missing.entrySet()) n += Math.min(e.getValue(), Jobs.count(e.getKey()));
    return n;
  }

  private String obstacles() {
    List<String> found = new ArrayList<>(); int n = 0;
    for (var e : plan.entrySet())
      if (!overwrite.contains(e.getKey()) && Turbo.inTheWay(Mod.mc().level.getBlockState(e.getKey()), e.getValue()) && n++ < 4) found.add(Turbo.describe(e.getKey()));
    return n == 0 ? null : n + " blocks in the way: " + String.join(", ", found);
  }

  private String begin() {
    if (plan.isEmpty()) return "ok";
    // a walking build checks far cells slice by slice, once it is there
    farLater = !Mod.mc().player.getAbilities().instabuild;
    String bad = invalid(plan, replace, overwrite);
    farLater = false;
    if (bad == null && !replace) bad = obstacles();
    if (bad != null) { Mod.say("Build refused: " + bad); return "err! " + bad + ", nothing was touched"; }
    var p = Mod.mc().player;
    Auto.union();
    startAt = System.currentTimeMillis();
    if (p.getAbilities().instabuild) Backup.hold(true);
    if (Mod.cfg.instant && p.getAbilities().instabuild && Mod.mc().hasSingleplayerServer()) {
      instant = plan.entrySet().stream().sorted(Comparator.comparingInt(e -> e.getKey().getY())).iterator();
      return null;
    }
    if (fast && !noTurbo) {
      if (!p.getAbilities().instabuild || !Mod.mc().hasSingleplayerServer()) return "err! fast needs creative singleplayer";
      building = true; Turbo.start(plan, replace || !overwrite.isEmpty()); return null;
    }
    Map<String, Integer> need = new TreeMap<>();
    for (var e : plan.entrySet())
      if (!e.getValue().isAir() && !matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue()) && e.getValue().getBlock().asItem() != net.minecraft.world.item.Items.AIR)
        need.merge(BuiltInRegistries.ITEM.getKey(e.getValue().getBlock().asItem()).getPath(), 1, Integer::sum);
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
      build(); return null;
    }
    String cannot = cannot(plan);
    if (cannot != null) return "err! cannot gather " + cannot + "; change those blocks or stock them in a chest you have opened, nothing was touched";
    return nextSlice();
  }

  /** items one block costs: the upper half of a door or the head of a bed is free */
  static int cost(BlockState s) {
    if (s.isAir() || s.getBlock().asItem() == net.minecraft.world.item.Items.AIR) return 0;
    var h = net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
    if (s.hasProperty(h) && s.getValue(h) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) return 0;
    var bed = net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART;
    if (s.hasProperty(bed) && s.getValue(bed) == net.minecraft.world.level.block.state.properties.BedPart.HEAD) return 0;
    var slab = net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE;
    return s.hasProperty(slab) && s.getValue(slab) == net.minecraft.world.level.block.state.properties.SlabType.DOUBLE ? 2 : 1;
  }

  static String item(BlockState s) { return BuiltInRegistries.ITEM.getKey(s.getBlock().asItem()).getPath(); }

  /** items still needed to finish the plan */
  static Map<String, Integer> materials(Map<BlockPos, BlockState> cells) {
    Map<String, Integer> need = new TreeMap<>();
    for (var e : cells.entrySet())
      if (cost(e.getValue()) > 0 && !matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue())) need.merge(item(e.getValue()), cost(e.getValue()), Integer::sum);
    return need;
  }

  static int stored(String item) { int n = 0; for (var h : Stock.find(item, true)) n += h.count(); return n; }

  static boolean gatherable(String item) { return adris.altoclef.TaskCatalogue.taskExists(item); }

  /** materials that are neither carried, stored, nor something the bot knows how to get */
  private static String cannot(Map<BlockPos, BlockState> cells) {
    List<String> out = new ArrayList<>();
    materials(cells).forEach((item, n) -> { if (!gatherable(item) && Jobs.count(item) + stored(item) < n) out.add(item + " x" + n); });
    return out.isEmpty() ? null : String.join(", ", out);
  }

  /** picks the next bottom-up slice that fits in the inventory, then supplies and builds it */
  private String nextSlice() {
    List<BlockPos> left = new ArrayList<>();
    for (var e : plan.entrySet()) if (!matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue())) left.add(e.getKey());
    if (left.isEmpty()) return end();
    left.sort(Comparator.<BlockPos>comparingInt(q -> q.getY()).thenComparingInt(q -> q.getX() >> 3).thenComparingInt(q -> q.getZ() >> 3).thenComparingInt(q -> q.getX()));
    batch = new LinkedHashMap<>();
    Map<String, Integer> need = new TreeMap<>();
    int stacks = 0;
    for (BlockPos q : left) {
      BlockState s = plan.get(q);
      int c = cost(s);
      if (c > 0) {
        String item = item(s);
        int max = new ItemStack(s.getBlock().asItem()).getMaxStackSize();
        int had = need.getOrDefault(item, 0);
        int more = (had + c + max - 1) / max - (had + max - 1) / max;
        if (stacks + more > SLOTS && !batch.isEmpty()) break;
        stacks += more;
        need.put(item, had + c);
      }
      batch.put(q, s);
    }
    batchStart = placed();
    adris.altoclef.util.helpers.ItemHelper.KEEP.clear(); adris.altoclef.util.helpers.ItemHelper.KEEP.addAll(need.keySet());
    Deque<String> wants = new ArrayDeque<>(need.keySet());
    Set<String> fetched = new HashSet<>();
    gather = Jobs.seq(last -> {
      if (last.startsWith("err") && !last.contains("opened containers")) return new Jobs.Done(last);
      while (!wants.isEmpty()) {
        String item = wants.peek();
        int lack = need.get(item) - Jobs.count(item);
        if (lack <= 0) { wants.poll(); continue; }
        int have = stored(item);
        if (have > 0 && fetched.add(item)) return Work.op(new String[] {"fetch", item, "" + Math.min(lack, have)});
        wants.poll();
        if (!Mod.cfg.gather) return new Jobs.Done("err! missing " + item + " x" + lack);
        var wood = java.util.regex.Pattern.compile("(oak|spruce|birch|jungle|acacia|dark_oak|cherry|pale_oak)_(planks|log)").matcher(item);
        if (!wood.matches()) return Jobs.union("get " + item + " " + lack);
        return wood("get " + item + " " + lack, item, wood.group(1), need.get(item));
      }
      return new Jobs.Done("ok");
    });
    return null;
  }

  /** get, but whole trees of this wood are felled as soon as one is in range: many times faster than log by log */
  private static Script.Op wood(String get, String item, String kind, int total) {
    return new Script.Op() {
      Script.Op op; boolean chopping; int ticks; BlockPos tried;
      public String tick() {
        if (!chopping && (op == null || ++ticks % 100 == 0)) {
          int logs = item.endsWith("_log") ? total : (total - Jobs.count(item) + 3) / 4;
          var here = Mod.mc().player.blockPosition();
          // once per area, so a tree that cannot be reached is not tried forever
          if (Jobs.count(kind + "_log") < logs && (tried == null || tried.distSqr(here) > 576) && Work.treeNear(kind)) {
            if (op != null) op.cancel();
            tried = here; chopping = true; op = Work.chop(99, kind, logs);
          }
        }
        if (op == null) op = Jobs.union(get);
        String r = op.tick();
        if (r != null && chopping) { chopping = false; op = null; return null; }
        return r;
      }
      public void cancel() { if (op != null) op.cancel(); }
    };
  }

  private void build() {
    Map<BlockPos, BlockState> plan = batch != null ? batch : this.plan;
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
    BaritoneAPI.getSettings().allowBreak.value = replace || !overwrite.isEmpty();
    building = true; startAt = System.currentTimeMillis();
    BaritoneAPI.getProvider().getPrimaryBaritone().getBuilderProcess().build("claudecraft", schematic, min);
  }

  private String end() {
    adris.altoclef.util.helpers.ItemHelper.KEEP.clear();
    int done = placed();
    Backup.releaseSoon();
    if (done == plan.size()) return "=built " + done + " blocks";
    StringBuilder b = new StringBuilder("err " + (plan.size() - done) + " of " + plan.size() + " blocks wrong:");
    int n = 0;
    for (var e : plan.entrySet()) if (!matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue()) && n++ < 4) b.append(' ').append(World.rel(e.getKey())).append(" want ").append(key(e.getValue()));
    return b.toString();
  }

  private boolean returning, otherDim, suspended;
  /** the builder that is placing now; Baritone runs it on its own, so a survival pause must take it away */
  private static Builder current;
  static void suspend() {
    Builder b = current;
    if (b == null || !b.building || b.gather != null || b.travel != null) return;
    Turbo.stop();
    var bp = BaritoneAPI.getProvider().getPrimaryBaritone().getBuilderProcess(); bp.onLostControl();
    BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
    b.building = false; b.suspended = true;
  }
  private String dim;
  /** after gathering: back to the right dimension, then near enough to read the slice, then build */
  private String back() {
    if (!World.dim().equals(dim)) { otherDim = true; travel = Jobs.go(dim.replace("the_", "").toUpperCase(java.util.Locale.ROOT)); return null; }
    for (BlockPos q : (batch != null ? batch : plan).keySet()) if (!Mod.mc().level.getChunkSource().hasChunk(q.getX() >> 4, q.getZ() >> 4)) { returning = true; travel = Jobs.go(q.getX() + " " + q.getZ()); return null; }
    String bad = batch == null ? null : invalid(batch, replace, overwrite);
    if (bad != null) return "err! " + bad;
    build(); return null;
  }
  private static boolean farLater;
  @Override public String tick() {
    current = this;
    if (suspended) { suspended = false; return back(); }
    String r = step();
    if (r != null) current = null;
    if (r != null) adris.altoclef.util.helpers.ItemHelper.KEEP.clear();
    return r;
  }
  private String step() {
    if (!started) {
      started = true; dim = World.dim();
      BlockPos unseen = null;
      for (BlockPos q : plan.keySet()) if (!Mod.mc().level.getChunkSource().hasChunk(q.getX() >> 4, q.getZ() >> 4)) { unseen = q; break; }
      // a resumed or far off build: walk there first so the blocks can be read
      if (unseen != null) { travel = Jobs.go("" + unseen.getX() + " " + unseen.getZ()); return null; }
      return begin();
    }
    if (instant != null) return instantTick();
    if (travel != null) {
      String r = travel.tick();
      if (r == null) return null;
      travel = null;
      if (r.startsWith("err")) return r;
      if (otherDim) { otherDim = false; if (!World.dim().equals(dim)) return "err could not get back to the " + dim; return back(); }
      if (!returning) return begin();
      returning = false; return back();
    }
    if (gather != null) {
      String r = gather.tick();
      if (r == null) return null;
      gather = null;
      if (r.startsWith("err")) return r;
      // gathering can end far off, where the site is unloaded and reads as air: go back first
      return back();
    }
    if (!building) return "err build did not start";
    if (fast && !noTurbo) {
      Turbo.tick(); Auto.placedCount++;
      if (!Turbo.done()) return null;
      // a snag Turbo cannot fly round: let the walking builder finish the job
      if (Turbo.blocked != null) { noTurbo = true; started = false; building = false; return null; }
      return end();
    }
    if (System.currentTimeMillis() - startAt < 3000 || Mod.mc().player.tickCount % 10 != 0) return null;
    var bp = BaritoneAPI.getProvider().getPrimaryBaritone().getBuilderProcess();
    int n = placed(); Auto.placedCount = n;
    if (bp.isPaused() && retries++ < 2) { bp.onLostControl(); build(); return null; }
    if (bp.isPaused() && batch != null && placed() > batchStart) { bp.onLostControl(); retries = 0; building = false; return nextSlice(); }
    if (bp.isPaused()) { String found = replace ? null : obstacles(); cancel(); return found != null ? "err! blocked: " + found : "err! build paused: missing materials or unreachable, " + n + "/" + plan.size() + " placed"; }
    if (bp.isActive()) return null;
    if (batch == null) return end();
    // slice finished: stop if two slices in a row placed nothing
    stalls = placed() > batchStart ? 0 : stalls + 1;
    if (stalls >= 2) return end();
    retries = 0; building = false;
    return nextSlice();
  }

  /** sets blocks on the integrated server, a few thousand a tick */
  private String instantTick() {
    if (!instant.hasNext()) return ++settle < 20 ? null : end();
    var server = Mod.mc().getSingleplayerServer(); var dim = Mod.mc().level.dimension();
    List<Map.Entry<BlockPos, BlockState>> batch = new ArrayList<>();
    while (instant.hasNext() && batch.size() < 4000) batch.add(instant.next());
    server.execute(() -> { var level = server.getLevel(dim); for (var e : batch) level.setBlock(e.getKey(), e.getValue(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE); });
    Auto.placedCount += batch.size();
    return null;
  }

  @Override public void cancel() {
    if (current == this) current = null;
    adris.altoclef.util.helpers.ItemHelper.KEEP.clear();
    if (gather != null) gather.cancel();
    if (travel != null) travel.cancel();
    Turbo.stop();
    BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
    Backup.releaseSoon();
  }
}
