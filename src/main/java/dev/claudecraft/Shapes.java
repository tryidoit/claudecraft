package dev.claudecraft;

import java.util.*;

/** Shape maths only, so it can be tested without the game. Each cell maps to a facing hint, or empty. */
final class Shapes {
  record V(int x, int y, int z) {
    V add(int a, int b, int c) { return new V(x + a, y + b, z + c); }
  }
  static final int LIMIT = 40000;
  static final Set<String> NAMES = Set.of("box", "walls", "hollow", "line", "curve", "circle", "disc", "sphere", "ellipsoid", "dome", "cylinder", "cone", "pyramid", "torus", "arch", "stairs", "spiral", "roof");

  private static void put(Map<V, String> m, V v, String face) {
    m.put(v, face);
    if (m.size() > LIMIT) throw new IllegalArgumentException("shape is over " + LIMIT + " blocks");
  }

  static Map<V, String> box(V a, V b) {
    V lo = new V(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z)), hi = new V(Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z));
    if ((long) (hi.x - lo.x + 1) * (hi.y - lo.y + 1) * (hi.z - lo.z + 1) > LIMIT) throw new IllegalArgumentException("area is over " + LIMIT + " blocks");
    Map<V, String> m = new LinkedHashMap<>();
    for (int y = lo.y; y <= hi.y; y++) for (int z = lo.z; z <= hi.z; z++) for (int x = lo.x; x <= hi.x; x++) put(m, new V(x, y, z), "");
    return m;
  }

  static Map<V, String> walls(V a, V b) {
    Map<V, String> m = box(a, b);
    m.keySet().removeIf(v -> v.x != a.x && v.x != b.x && v.z != a.z && v.z != b.z);
    return m;
  }

  /** only the cells with a face open to the outside */
  static Map<V, String> shell(Map<V, String> s) {
    Map<V, String> out = new LinkedHashMap<>();
    int[][] n = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    s.forEach((v, f) -> { for (int[] d : n) if (!s.containsKey(v.add(d[0], d[1], d[2]))) { out.put(v, f); return; } });
    return out;
  }

  static Map<V, String> line(V a, V b) {
    Map<V, String> m = new LinkedHashMap<>();
    int n = Math.max(1, Math.max(Math.abs(b.x - a.x), Math.max(Math.abs(b.y - a.y), Math.abs(b.z - a.z))));
    for (int i = 0; i <= n; i++) put(m, new V(a.x + Math.round((b.x - a.x) * i / (float) n), a.y + Math.round((b.y - a.y) * i / (float) n), a.z + Math.round((b.z - a.z) * i / (float) n)), "");
    return m;
  }

  static Map<V, String> curve(V a, V c, V b) {
    Map<V, String> m = new LinkedHashMap<>();
    int n = 2 * (line(a, c).size() + line(c, b).size());
    V last = a;
    for (int i = 1; i <= n; i++) {
      double t = i / (double) n, u = 1 - t;
      V p = new V((int) Math.round(u * u * a.x + 2 * u * t * c.x + t * t * b.x), (int) Math.round(u * u * a.y + 2 * u * t * c.y + t * t * b.y), (int) Math.round(u * u * a.z + 2 * u * t * c.z + t * t * b.z));
      m.putAll(line(last, p)); last = p;
    }
    return m;
  }

  static Map<V, String> ellipsoid(V c, int rx, int ry, int rz) {
    Map<V, String> m = new LinkedHashMap<>();
    double ax = rx + 0.5, ay = ry + 0.5, az = rz + 0.5;
    for (int y = -ry; y <= ry; y++) for (int z = -rz; z <= rz; z++) for (int x = -rx; x <= rx; x++)
      if (x * x / (ax * ax) + y * y / (ay * ay) + z * z / (az * az) <= 1) put(m, c.add(x, y, z), "");
    return m;
  }

  static Map<V, String> dome(V c, int r) {
    Map<V, String> m = ellipsoid(c, r, r, r);
    m.keySet().removeIf(v -> v.y < c.y);
    return m;
  }

  static Map<V, String> disc(V c, int r) {
    Map<V, String> m = new LinkedHashMap<>();
    double l = (r + 0.5) * (r + 0.5);
    for (int z = -r; z <= r; z++) for (int x = -r; x <= r; x++) if (x * x + z * z <= l) put(m, c.add(x, 0, z), "");
    return m;
  }

  static Map<V, String> circle(V c, int r) {
    Map<V, String> d = disc(c, r), m = new LinkedHashMap<>();
    d.keySet().forEach(v -> { if (!d.containsKey(v.add(1, 0, 0)) || !d.containsKey(v.add(-1, 0, 0)) || !d.containsKey(v.add(0, 0, 1)) || !d.containsKey(v.add(0, 0, -1))) m.put(v, ""); });
    return m;
  }

  static Map<V, String> cylinder(V c, int r, int h) {
    Map<V, String> m = new LinkedHashMap<>();
    for (int y = 0; y < h; y++) for (V v : disc(c.add(0, y, 0), r).keySet()) put(m, v, "");
    return m;
  }

  static Map<V, String> cone(V c, int r, int h) {
    Map<V, String> m = new LinkedHashMap<>();
    for (int y = 0; y < h; y++) for (V v : disc(c.add(0, y, 0), h == 1 ? r : (int) Math.round(r * (1 - y / (double) (h - 1)))).keySet()) put(m, v, "");
    return m;
  }

  static Map<V, String> pyramid(V c, int r) {
    Map<V, String> m = new LinkedHashMap<>();
    for (int y = 0; y <= r; y++) for (V v : box(c.add(y - r, y, y - r), c.add(r - y, y, r - y)).keySet()) put(m, v, "");
    return m;
  }

  static Map<V, String> torus(V c, int big, int r) {
    Map<V, String> m = new LinkedHashMap<>();
    int e = big + r;
    for (int y = -r; y <= r; y++) for (int z = -e; z <= e; z++) for (int x = -e; x <= e; x++) {
      double q = Math.sqrt(x * x + z * z) - big;
      if (q * q + y * y <= (r + 0.5) * (r + 0.5)) put(m, c.add(x, y, z), "");
    }
    return m;
  }

  static Map<V, String> arch(V a, V b, int h) {
    Map<V, String> m = new LinkedHashMap<>();
    int n = Math.max(2, 2 * Math.max(Math.abs(b.x - a.x), Math.abs(b.z - a.z)));
    V last = a;
    for (int i = 1; i <= n; i++) {
      double t = i / (double) n;
      V p = new V((int) Math.round(a.x + (b.x - a.x) * t), (int) Math.round(a.y + (b.y - a.y) * t + 4 * h * t * (1 - t)), (int) Math.round(a.z + (b.z - a.z) * t));
      m.putAll(line(last, p)); last = p;
    }
    return m;
  }

  static int[] step(String dir) {
    return switch (dir) {
      case "north" -> new int[] {0, 0, -1};
      case "south" -> new int[] {0, 0, 1};
      case "east" -> new int[] {1, 0, 0};
      case "west" -> new int[] {-1, 0, 0};
      case "up" -> new int[] {0, 1, 0};
      case "down" -> new int[] {0, -1, 0};
      default -> throw new IllegalArgumentException("unknown direction " + dir);
    };
  }

  static Map<V, String> stairs(V p, int len, String dir) {
    int[] d = step(dir);
    Map<V, String> m = new LinkedHashMap<>();
    for (int i = 0; i < len; i++) put(m, p.add(d[0] * i, i, d[2] * i), dir);
    return m;
  }

  static Map<V, String> spiral(V c, int r, int h) {
    Map<V, String> m = new LinkedHashMap<>();
    int perTurn = Math.max(8, (int) Math.round(2 * Math.PI * r * 0.7));
    for (int y = 0; y < h; y++) {
      put(m, c.add(0, y, 0), "");
      for (int k = 0; k < 3; k++) {
        double g = 2 * Math.PI * (y + k / 3.0) / perTurn;
        for (V v : line(c.add(0, y, 0), c.add((int) Math.round(r * Math.cos(g)), y, (int) Math.round(r * Math.sin(g)))).keySet()) put(m, v, "");
      }
    }
    return m;
  }

  /** gable roof, ridge along the longer side; hints face the stairs inwards */
  static Map<V, String> roof(V a, V b) {
    int x0 = Math.min(a.x, b.x), x1 = Math.max(a.x, b.x), z0 = Math.min(a.z, b.z), z1 = Math.max(a.z, b.z), y = Math.min(a.y, b.y);
    boolean alongX = x1 - x0 >= z1 - z0;
    int lo = alongX ? z0 : x0, hi = alongX ? z1 : x1;
    Map<V, String> m = new LinkedHashMap<>();
    for (int k = 0; lo + k <= hi - k; k++) {
      int l = lo + k, h = hi - k;
      for (int i = alongX ? x0 : z0; i <= (alongX ? x1 : z1); i++) {
        put(m, alongX ? new V(i, y + k, l) : new V(l, y + k, i), l == h ? "" : alongX ? "south" : "east");
        if (h != l) put(m, alongX ? new V(i, y + k, h) : new V(h, y + k, i), alongX ? "north" : "west");
      }
    }
    return m;
  }
}
