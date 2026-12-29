package dev.claudecraft;

import dev.claudecraft.Shapes.V;
import java.util.*;

/** Characters / 4 for one build request: the old build tool (palette and boxes) against an edit script. */
public class Benchmark {
  static void add(Map<V, String> into, Map<V, String> shape, String block) {
    shape.forEach((v, face) -> into.put(v, face.isEmpty() ? block : block + "[facing=" + face + "]"));
  }

  /** the old format, packed as well as a careful model could: greedy boxes, one letter per block state */
  static String old(Map<V, String> cells) {
    Map<String, Character> palette = new LinkedHashMap<>();
    StringBuilder blocks = new StringBuilder();
    Set<V> used = new HashSet<>();
    List<V> order = cells.keySet().stream().sorted(Comparator.<V>comparingInt(V::y).thenComparingInt(V::z).thenComparingInt(V::x)).toList();
    for (V p : order) {
      if (used.contains(p)) continue;
      String k = cells.get(p);
      int x = p.x(), y = p.y(), z = p.z();
      while (free(cells, used, k, x + 1, x + 1, p.y(), p.y(), p.z(), p.z())) x++;
      while (free(cells, used, k, p.x(), x, p.y(), p.y(), z + 1, z + 1)) z++;
      while (free(cells, used, k, p.x(), x, y + 1, y + 1, p.z(), z)) y++;
      used.addAll(Shapes.box(p, new V(x, y, z)).keySet());
      blocks.append(palette.computeIfAbsent(k, n -> (char) ('B' + palette.size()))).append(' ').append(p.x()).append(',').append(p.y()).append(',').append(p.z());
      if (x != p.x() || y != p.y() || z != p.z()) blocks.append(' ').append(x).append(',').append(y).append(',').append(z);
      blocks.append(';');
    }
    StringBuilder b = new StringBuilder("origin 100,64,100 palette ");
    palette.forEach((name, letter) -> b.append(letter).append('=').append(name).append(';'));
    return b.append(" blocks ").append(blocks).toString();
  }

  static boolean free(Map<V, String> cells, Set<V> used, String k, int x1, int x2, int y1, int y2, int z1, int z2) {
    for (V v : Shapes.box(new V(x1, y1, z1), new V(x2, y2, z2)).keySet()) if (used.contains(v) || !k.equals(cells.get(v))) return false;
    return true;
  }

  static void row(String job, Map<V, String> cells, String script) {
    int before = old(cells).length() / 4, after = script.length() / 4;
    System.out.println("| " + job + " | " + cells.size() + " | " + before + " | " + after + " |");
  }

  public static void main(String[] args) {
    System.out.println("| Build (one request each) | Blocks | Old build tool | edit |");
    System.out.println("| --- | --- | --- | --- |");
    Map<V, String> m = new LinkedHashMap<>();
    add(m, Shapes.walls(new V(0, 0, 0), new V(6, 3, 6)), "oak_planks"); add(m, Shapes.roof(new V(0, 4, 0), new V(6, 4, 6)), "spruce_stairs");
    row("small house", m, "walls ~0,0,0 ~6,3,6 oak_planks as h; roof h+0,4,0 h.max+0,1,0 spruce_stairs");
    m = new LinkedHashMap<>();
    add(m, Shapes.shell(Shapes.cylinder(new V(0, 0, 0), 4, 12)), "stone_bricks"); add(m, Shapes.cone(new V(0, 12, 0), 5, 5), "spruce_planks");
    row("tower with cone roof", m, "cylinder ~0,0,0 4 12 stone_bricks hollow; cone ~0,12,0 5 5 spruce_planks");
    m = new LinkedHashMap<>(); add(m, Shapes.shell(Shapes.dome(new V(0, 0, 0), 8)), "glass");
    row("glass dome r=8", m, "dome ~0,0,0 8 glass hollow");
    m = new LinkedHashMap<>(); add(m, Shapes.shell(Shapes.pyramid(new V(0, 0, 0), 10)), "sandstone");
    row("hollow pyramid r=10", m, "pyramid ~0,0,0 10 sandstone hollow");
    m = new LinkedHashMap<>(); add(m, Shapes.box(new V(0, 0, 0), new V(20, 0, 20)), "oak_planks");
    row("flat 21x21 floor", m, "box ~0,0,0 ~20,0,20 oak_planks");
  }
}
