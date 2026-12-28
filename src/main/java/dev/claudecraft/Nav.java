package dev.claudecraft;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A* over block positions: walk, step up, drop, swim, and optionally dig, bridge and pillar. */
final class Nav {
  private static final class Node { final BlockPos p; Node from; double g, f; boolean done; Node(BlockPos p) { this.p = p; } }

  static BlockState state(BlockPos p) { return Mod.mc().level.getBlockState(p); }
  static boolean water(BlockPos p) { return state(p).getFluidState().is(net.minecraft.tags.FluidTags.WATER); }
  static boolean lava(BlockPos p) { return state(p).getFluidState().is(net.minecraft.tags.FluidTags.LAVA); }
  static boolean hazard(BlockPos p) {
    BlockState s = state(p);
    return lava(p) || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.COBWEB) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.CAMPFIRE);
  }
  static boolean woodDoor(BlockPos p) { BlockState s = state(p); return s.getBlock() instanceof DoorBlock && !s.is(Blocks.IRON_DOOR); }
  static boolean open(BlockPos p) { return state(p).getCollisionShape(Mod.mc().level, p).isEmpty() || woodDoor(p); }
  static boolean passable(BlockPos p) { return open(p) && !hazard(p); }
  static boolean floor(BlockPos p) { return (!state(p).getCollisionShape(Mod.mc().level, p).isEmpty() && !hazard(p)) || water(p); }
  static boolean loaded(BlockPos p) { return Mod.mc().level.hasChunk(p.getX() >> 4, p.getZ() >> 4); }
  static boolean breakable(BlockPos p) {
    if (state(p).getDestroySpeed(Mod.mc().level, p) < 0) return false;
    for (Direction d : Direction.values()) if (d != Direction.DOWN && (lava(p.relative(d)))) return false;
    return true;
  }

  /** extra cost to clear a body cell, or -1 if impossible */
  private static double clear(BlockPos p, boolean dig) {
    if (passable(p)) return 0;
    return dig && !hazard(p) && breakable(p) ? 4 + Math.min(20, state(p).getDestroySpeed(Mod.mc().level, p)) : -1;
  }

  static List<BlockPos> find(BlockPos start, Predicate<BlockPos> goal, ToDoubleFunction<BlockPos> h, boolean dig, boolean bridge, List<Entity> avoid) {
    Map<BlockPos, Node> seen = new HashMap<>();
    PriorityQueue<Object[]> q = new PriorityQueue<>(Comparator.comparingDouble(o -> (double) o[1]));
    Node first = new Node(start); seen.put(start, first); q.add(new Object[]{first, 0.0});
    Node best = first; double bestH = h.applyAsDouble(start);
    int n = 0;
    while (!q.isEmpty() && n < 24000) {
      Node cur = (Node) q.poll()[0];
      if (cur.done) continue;
      cur.done = true; n++;
      if (goal.test(cur.p)) { best = cur; break; }
      double ch = h.applyAsDouble(cur.p);
      if (ch < bestH) { bestH = ch; best = cur; }
      BlockPos p = cur.p;
      for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
        if (dx == 0 && dz == 0) {
          if (water(p)) { add(seen, q, cur, p.above(), 1.5, h, avoid); if (water(p.below())) add(seen, q, cur, p.below(), 1.5, h, avoid); }
          if (bridge && !water(p)) { double a = clear(p.above(2), dig); if (a >= 0) add(seen, q, cur, p.above(), 8 + a, h, avoid); }
          if (dig && breakable(p.below()) && floor(p.below(2))) add(seen, q, cur, p.below(), 6, h, avoid);
          continue;
        }
        BlockPos t = p.offset(dx, 0, dz);
        if (!loaded(t)) continue;
        if (dx != 0 && dz != 0) {
          if (passable(p.offset(dx, 0, 0)) && passable(p.offset(dx, 1, 0)) && passable(p.offset(0, 0, dz)) && passable(p.offset(0, 1, dz)) && passable(t) && passable(t.above()) && floor(t.below()))
            add(seen, q, cur, t, water(t) ? 3.5 : 1.414, h, avoid);
          continue;
        }
        double feet = clear(t, dig), head = clear(t.above(), dig);
        boolean flat = false;
        if (feet >= 0 && head >= 0) {
          if (floor(t.below())) { add(seen, q, cur, t, 1 + feet + head + (water(t) ? 2 : 0), h, avoid); flat = true; }
          else {
            for (int d = 1; d <= 3; d++) {
              BlockPos low = t.below(d);
              if (!passable(low)) break;
              if (floor(low.below())) { add(seen, q, cur, low, 1 + d * 0.4 + feet + head, h, avoid); break; }
            }
            if (bridge && !hazard(t.below())) add(seen, q, cur, t, 7 + feet + head, h, avoid);
          }
        }
        BlockPos up = t.above();
        if (!flat && floor(up.below())) {
          double a = clear(up, dig), b = clear(up.above(), dig), c = clear(p.above(2), dig);
          if (a >= 0 && b >= 0 && c >= 0) add(seen, q, cur, up, 1.6 + a + b + c, h, avoid);
        }
      }
    }
    LinkedList<BlockPos> out = new LinkedList<>();
    for (Node c = best; c != null && c != first; c = c.from) out.addFirst(c.p);
    return out;
  }

  private static void add(Map<BlockPos, Node> seen, PriorityQueue<Object[]> q, Node from, BlockPos p, double cost, ToDoubleFunction<BlockPos> h, List<Entity> avoid) {
    Node n = seen.computeIfAbsent(p, Node::new);
    if (n.done) return;
    for (Entity e : avoid) { double d = Math.sqrt(p.distToCenterSqr(e.position())); if (d < 8) cost += (8 - d) * 2; }
    for (Direction d : Direction.Plane.HORIZONTAL) if (hazard(p.relative(d))) { cost += 3; break; }
    double g = from.g + cost;
    if (n.from != null && g >= n.g) return;
    n.g = g; n.from = from; n.f = g + h.applyAsDouble(p);
    q.add(new Object[]{n, n.f});
  }
}
