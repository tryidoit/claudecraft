package dev.claudecraft;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Creative fast build: flies along and places up to PER_TICK blocks a tick with real use and break actions. */
final class Turbo {
  private static final int PER_TICK = 20;
  private static List<BlockPos> order;
  private static Map<BlockPos, BlockState> plan;
  private static final Map<BlockPos, Integer> tries = new HashMap<>();

  /** Why the last run stopped early, or null. */
  static String blocked;
  private static boolean replace;
  private static Vec3 was;
  private static int still, detours;
  private static boolean lifting;
  private static int top;
  static String describe(BlockPos c) { return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(Mod.mc().level.getBlockState(c).getBlock()).getPath() + " at " + World.rel(c); }
  /** A different solid block sits where the plan wants one. Grass, water and other replaceable blocks do not count. */
  static boolean inTheWay(BlockState now, BlockState want) { return !want.isAir() && !now.isAir() && now.getBlock() != want.getBlock() && !now.canBeReplaced(); }
  private static void block(String why) { blocked = why; stop(); }
  static boolean done() { return order == null; }
  static void stop() { order = null; var p = Mod.mc().player; if (p != null) p.setDeltaMovement(Vec3.ZERO); }

  static void start(Map<BlockPos, BlockState> cells, boolean mayReplace) {
    replace = mayReplace; blocked = null; was = null; still = 0; detours = 0; lifting = false;
    top = cells.keySet().stream().mapToInt(BlockPos::getY).max().orElse(0) + 4;
    plan = cells; tries.clear();
    order = new ArrayList<>(cells.keySet());
    order.sort(Comparator.<BlockPos>comparingInt(p -> p.getY()).thenComparingInt(p -> p.getZ())
      .thenComparingInt(p -> (p.getZ() & 1) == 0 ? p.getX() : -p.getX()));
  }

  private static boolean ok(BlockPos p) {
    BlockState now = Mod.mc().level.getBlockState(p), want = plan.get(p);
    return want.isAir() ? now.isAir() : now.getBlock() == want.getBlock();
  }

  static void tick() {
    if (order == null) return;
    var mc = Mod.mc(); var p = mc.player;
    if (!p.getAbilities().instabuild) { stop(); return; }
    order.removeIf(c -> ok(c) || tries.getOrDefault(c, 0) >= 6);
    if (order.isEmpty()) { stop(); return; }
    BlockPos first = order.get(0);
    Vec3 to = new Vec3(first.getX() + 0.5, first.getY() + 2.5, first.getZ() + 0.5).subtract(p.position());
    // after a snag: climb above the build, cross over, then come down
    if (lifting) {
      Vec3 over = new Vec3(first.getX() + 0.5 - p.getX(), 0, first.getZ() + 0.5 - p.getZ());
      if (p.getY() < top) to = new Vec3(0, 1, 0);
      else if (over.lengthSqr() > 1) to = over;
      else lifting = false;
    }
    p.getAbilities().flying = true; p.onUpdateAbilities();
    p.setDeltaMovement(to.length() > 1 ? to.normalize() : to.scale(0.6));
    int n = 0;
    BlockPos last = null;
    for (BlockPos c : order) {
      if (n >= PER_TICK) break;
      if (p.getEyePosition().distanceToSqr(Vec3.atCenterOf(c)) > 23) continue;
      BlockState want = plan.get(c), now = mc.level.getBlockState(c);
      if (!replace && inTheWay(now, want)) { block(describe(c) + " is where the plan has another block"); return; }
      if (!now.isAir() && (want.isAir() || !now.canBeReplaced())) { mc.gameMode.startDestroyBlock(c, Direction.UP); n++; last = c; if (want.isAir()) tries.merge(c, 1, Integer::sum); continue; }
      if (!want.isAir() && !new AABB(c).intersects(p.getBoundingBox())) { place(c, want); tries.merge(c, 1, Integer::sum); n++; last = c; }
    }
    still = n == 0 && was != null && was.distanceToSqr(p.position()) < 0.0025 ? still + 1 : 0;
    was = p.position();
    if (still >= 40) {
      if (detours++ < 3) { lifting = true; still = 0; return; }
      String what = BlockPos.betweenClosedStream(p.getBoundingBox().expandTowards(to.normalize().scale(0.6)))
        .filter(c -> !mc.level.getBlockState(c).getCollisionShape(mc.level, c).isEmpty()).findFirst().map(c -> describe(c) + " blocks the flight path").orElse("cannot place at " + World.rel(first));
      block(what); return;
    }
    if (last != null) { Bot.look(Vec3.atCenterOf(last)); p.swing(InteractionHand.MAIN_HAND, p.getMainHandItem().getAttackAnimation(), false); }
  }

  private static <T extends Comparable<T>> String valueName(BlockState s, Property<T> property) { return property.getName(s.getValue(property)); }
  private static void place(BlockPos c, BlockState want) {
    var mc = Mod.mc(); var p = mc.player;
    var item = want.getBlock().asItem();
    var stack = new ItemStack(item);
    if (stack.isEmpty()) { tries.put(c, 6); return; }
    Map<String, String> props = new HashMap<>();
    Direction face = Direction.UP;
    for (Property<?> raw : want.getProperties()) {
      props.put(raw.getName(), valueName(want, raw));
      Object v = want.getValue(raw);
      if (raw.getName().equals("facing") && want.getBlock().getDescriptionId().contains("wall_") && v instanceof Direction d) face = d;
    }
    if (!props.isEmpty()) stack.set(DataComponents.BLOCK_STATE, new BlockItemStateProperties(props));
    p.inventoryMenu.getSlot(44).set(stack);
    mc.gameMode.handleCreativeModeItemAdd(stack, 44);
    p.getInventory().setSelectedSlot(8);
    mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(c), face, c, false));
  }
}
