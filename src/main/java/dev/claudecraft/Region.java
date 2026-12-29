package dev.claudecraft;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/** look between two corners: boxes, block states, only what changed, or a summary when large. */
final class Region {
  private static final Map<String, Map<BlockPos, String>> seen = new HashMap<>();

  private static <T extends Comparable<T>> String value(BlockState s, Property<T> p) { return p.getName(s.getValue(p)); }

  private static String name(BlockState s, boolean states) {
    String n = World.id(s);
    if (!states || s.getProperties().isEmpty()) return n;
    StringJoiner j = new StringJoiner(",", n + "[", "]");
    for (Property<?> p : s.getProperties()) j.add(p.getName() + "=" + value(s, p));
    return j.toString();
  }

  static String look(BlockPos a, BlockPos b, boolean states, boolean changes) {
    BlockPos lo = BlockPos.min(a, b), hi = BlockPos.max(a, b);
    long volume = (long) (hi.getX() - lo.getX() + 1) * (hi.getY() - lo.getY() + 1) * (hi.getZ() - lo.getZ() + 1);
    if (volume > 300_000) return "err area too large, ask for less than 300000 blocks";
    Map<BlockPos, String> now = new LinkedHashMap<>();
    for (BlockPos p : BlockPos.betweenClosed(lo, hi)) {
      BlockState s = Mod.mc().level.getBlockState(p);
      if (!s.isAir()) now.put(p.immutable(), name(s, states));
    }
    String head = "o=" + World.ox + "," + World.oz + " " + World.rel(lo) + ">" + World.rel(hi);
    if (changes) {
      Map<BlockPos, String> old = seen.put(lo.asLong() + ":" + hi.asLong() + states, now);
      if (old != null) {
        Set<BlockPos> all = new LinkedHashSet<>(old.keySet()); all.addAll(now.keySet());
        StringBuilder out = new StringBuilder(); int n = 0;
        for (BlockPos p : all) {
          String was = old.getOrDefault(p, "air"), is = now.getOrDefault(p, "air");
          if (!was.equals(is) && n++ < 40) out.append((char) 10).append(World.rel(p)).append(' ').append(was).append('>').append(is);
        }
        return head + (n == 0 ? " unchanged" : " " + n + " changed:" + out);
      }
    }
    // runs along x, then equal runs are joined along z and y
    Map<String, List<int[]>> boxes = new LinkedHashMap<>();
    Set<BlockPos> used = new HashSet<>();
    for (BlockPos p : now.keySet().stream().sorted(Comparator.<BlockPos>comparingInt(q -> q.getY()).thenComparingInt(q -> q.getZ()).thenComparingInt(q -> q.getX())).toList()) {
      if (used.contains(p)) continue;
      String k = now.get(p);
      int x2 = p.getX(), z2 = p.getZ(), y2 = p.getY();
      while (free(now, used, k, x2 + 1, x2 + 1, p.getY(), p.getY(), p.getZ(), p.getZ())) x2++;
      while (free(now, used, k, p.getX(), x2, p.getY(), p.getY(), z2 + 1, z2 + 1)) z2++;
      while (free(now, used, k, p.getX(), x2, y2 + 1, y2 + 1, p.getZ(), z2)) y2++;
      for (BlockPos q : BlockPos.betweenClosed(p, new BlockPos(x2, y2, z2))) used.add(q.immutable());
      boxes.computeIfAbsent(k, q -> new ArrayList<>()).add(new int[] {p.getX(), p.getY(), p.getZ(), x2, y2, z2});
    }
    StringBuilder out = new StringBuilder(head + " (unlisted=air)");
    boxes.forEach((k, list) -> {
      out.append((char) 10).append(k).append(':');
      for (int[] c : list) {
        BlockPos from = new BlockPos(c[0], c[1], c[2]), to = new BlockPos(c[3], c[4], c[5]);
        out.append(' ').append(World.rel(from));
        if (!from.equals(to)) out.append('>').append(World.rel(to));
      }
    });
    if (out.length() <= 3000) return out.toString();
    Map<String, Integer> counts = new HashMap<>();
    now.values().forEach(k -> counts.merge(k, 1, Integer::sum));
    StringBuilder sum = new StringBuilder(head + " summary, " + now.size() + " of " + volume + " filled, top y=" + now.keySet().stream().mapToInt(BlockPos::getY).max().orElse(lo.getY()) + ":");
    counts.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(20).forEach(e -> sum.append(' ').append(e.getKey()).append(' ').append(e.getValue()));
    return sum.toString();
  }

  private static boolean free(Map<BlockPos, String> now, Set<BlockPos> used, String k, int x1, int x2, int y1, int y2, int z1, int z2) {
    for (BlockPos p : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) if (used.contains(p) || !k.equals(now.get(p))) return false;
    return true;
  }
}
