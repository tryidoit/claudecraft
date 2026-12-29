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
      if (!level.getChunkSource().hasChunk(p.getX() >> 4, p.getZ() >> 4)) return World.rel(p) + " is too far away to see, travel closer first";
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

  private String obstacles() {
    List<String> found = new ArrayList<>(); int n = 0;
    for (var e : plan.entrySet())
      if (!overwrite.contains(e.getKey()) && Turbo.inTheWay(Mod.mc().level.getBlockState(e.getKey()), e.getValue()) && n++ < 4) found.add(Turbo.describe(e.getKey()));
    return n == 0 ? null : n + " blocks in the way: " + String.join(", ", found);
  }

  private String begin() {
    if (plan.isEmpty()) return "ok";
    String bad = invalid(plan, replace, overwrite);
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
    List<String> missing = new ArrayList<>(), gets = new ArrayList<>();
    need.forEach((item, n) -> { int short_ = n - Jobs.count(item); if (short_ > 0) { missing.add(item + " x" + short_); gets.add("get " + item + " " + short_); } });
    if (gets.isEmpty()) build();
    else if (Mod.cfg.gather) { int[] i = {0}; gather = Jobs.seq(last -> last.startsWith("err") ? new Jobs.Done(last) : i[0] < gets.size() ? Jobs.union(gets.get(i[0]++)) : new Jobs.Done("ok")); }
    else return "err! missing " + String.join(", ", missing);
    return null;
  }

  private void build() {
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
    int done = placed();
    Backup.releaseSoon();
    if (done == plan.size()) return "=built " + done + " blocks";
    StringBuilder b = new StringBuilder("err " + (plan.size() - done) + " of " + plan.size() + " blocks wrong:");
    int n = 0;
    for (var e : plan.entrySet()) if (!matches(Mod.mc().level.getBlockState(e.getKey()), e.getValue()) && n++ < 4) b.append(' ').append(World.rel(e.getKey())).append(" want ").append(key(e.getValue()));
    return b.toString();
  }

  @Override public String tick() {
    if (!started) { started = true; return begin(); }
    if (instant != null) return instantTick();
    if (gather != null) {
      String r = gather.tick();
      if (r == null) return null;
      gather = null;
      if (r.startsWith("err")) return r;
      build(); return null;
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
    if (bp.isPaused()) { String found = replace ? null : obstacles(); cancel(); return found != null ? "err! blocked: " + found : "err! build paused: missing materials or unreachable, " + n + "/" + plan.size() + " placed"; }
    return bp.isActive() ? null : end();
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
    if (gather != null) gather.cancel();
    Turbo.stop();
    BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().cancelEverything();
    Backup.releaseSoon();
  }
}
