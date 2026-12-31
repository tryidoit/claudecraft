package dev.claudecraft;

import java.util.*;

/** A whole themed base as project stages, so one call is enough. Only blocks a survival bot can gather. No Minecraft imports. */
final class Theme {
  record Stage(String name, String program, boolean optional) {}
  /** W stands for the wood kind */
  private record Palette(String wood, String floor, String wall, String accent, String roof, String path) {}

  private static final Map<String, Palette> THEMES = new TreeMap<>(Map.of(
    "medieval", new Palette("oak", "W_planks", "cobblestone", "W_log", "W_planks", "cobblestone"),
    "nordic", new Palette("spruce", "W_planks", "W_planks", "W_log", "cobblestone", "cobblestone"),
    "desert", new Palette("oak", "cut_sandstone", "sandstone", "cut_sandstone", "cut_sandstone", "sandstone"),
    "volcano", new Palette("oak", "cobbled_deepslate", "gradient(cobbled_deepslate,cobblestone,granite)", "cobbled_deepslate", "granite", "cobblestone")));

  static String names() { return String.join(", ", THEMES.keySet()); }
  static boolean known(String theme) { return THEMES.containsKey(theme); }
  static String wood(String theme) { return THEMES.get(theme).wood; }

  private final Palette p;
  private final List<Stage> out = new ArrayList<>();
  private final List<String> glass = new ArrayList<>(), doors = new ArrayList<>(), torches = new ArrayList<>(), s = new ArrayList<>();

  private Theme(Palette p, String w) {
    this.p = new Palette(w, p.floor.replace("W_", w + "_"), p.wall, p.accent.replace("W_", w + "_"), p.roof.replace("W_", w + "_"), p.path);
  }

  private String wall() { return p.wall.replace("W_", p.wood + "_"); }
  private static String at(int x, int y, int z) { return "site+" + x + "," + y + "," + z; }
  private void box(int x0, int y0, int z0, int x1, int y1, int z1, String b) { s.add("box " + at(x0, y0, z0) + " " + at(x1, y1, z1) + " " + b); }
  private void walls(int x0, int y0, int z0, int x1, int y1, int z1, String b) { s.add("walls " + at(x0, y0, z0) + " " + at(x1, y1, z1) + " " + b); }
  private void set(int x, int y, int z, String b) { s.add("set " + at(x, y, z) + " " + b); }
  /** one stubborn building must not stop the rest of the base: all are optional and tried once more at the end */
  private void done(String name) {
    out.add(new Stage(name, "edit replace {" + String.join("; ", s) + "}", true));
    s.clear();
  }

  /** size: huge is a bigger yard and keep */
  static List<Stage> stages(String theme, String wood, boolean huge) {
    Theme t = new Theme(THEMES.get(theme), wood);
    t.plan(huge ? 27 : 20, huge ? 8 : 6);
    return t.out;
  }

  /** a square yard of side 2r+1 with the keep (half width k) in the middle */
  private void plan(int r, int k) {
    int c = r, n = 2 * r + 1, side = (2 + c - k) / 2;
    out.add(new Stage("tools", "get stone_pickaxe 1; get stone_axe 1; get stone_shovel 1; get stone_sword 1", false));
    out.add(new Stage("food", "food 30", true));
    // no replace here: a chest or anything else holding items stops the levelling
    out.add(new Stage("site", "edit {site " + n + "x" + n + " 40 rough; flatten site+0,-1,0 " + at(2 * r, 9, 2 * r) + "}", false));

    // storehouse west, workshop east, quarters north; doors face the keep
    house(side - 4, c - 5, side + 4, c + 5, side + 4, c);
    for (int z = c - 4; z <= c + 4; z++) {
      set(side - 3, 0, z, "chest");
      if (Math.abs(z - c) > 1) set(side + 3, 0, z, "chest");
    }
    done("storehouse");
    int east = 2 * r - side;
    house(east - 4, c - 5, east + 4, c + 5, east - 4, c);
    set(east + 3, 0, c - 3, "crafting_table");
    for (int z = c - 1; z <= c + 2; z++) set(east + 3, 0, z, "furnace");
    set(east + 3, 0, c + 4, "chest");
    done("workshop");
    house(c - 5, side - 4, c + 5, side + 4, c, side + 4);
    done("quarters");

    keep(c, k);
    done("keep");

    int a = 2, b = 2 * r - 2;
    box(5, 0, a, 2 * r - 5, 3, a, wall());
    box(5, 0, b, 2 * r - 5, 3, b, wall());
    box(a, 0, 5, a, 3, 2 * r - 5, wall());
    box(b, 0, 5, b, 3, 2 * r - 5, wall());
    int merlons = (2 * r - 10) / 2 + 1;
    for (int[] m : new int[][] {{5, a, 2, 0}, {5, b, 2, 0}, {a, 5, 0, 2}, {b, 5, 0, 2}})
      s.add("repeat " + merlons + " " + m[2] + ",0," + m[3] + " {set " + at(m[0], 4, m[1]) + " " + p.accent + "}");
    box(c - 1, 0, b, c + 1, 2, b, "air");
    done("wall");

    int i = 1;
    for (int[] q : new int[][] {{a, a}, {b, a}, {a, b}, {b, b}}) { tower(q[0], q[1], c); done("tower" + i++); }

    box(c - 1, -1, c + k + 1, c + 1, -1, 2 * r, p.path);
    box(side + 5, -1, c - 1, c - k - 1, -1, c + 1, p.path);
    box(c + k + 1, -1, c - 1, east - 5, -1, c + 1, p.path);
    box(c - 1, -1, side + 5, c + 1, -1, c - k - 1, p.path);
    done("paths");

    s.addAll(torches); done("lights");
    s.addAll(glass); done("windows");
    s.addAll(doors); done("doors");
    for (int x = c - 3; x <= c + 3; x += 2) set(x, 0, side - 3, "white_bed");
    done("beds");
  }

  private void window(int x, int y, int z) {
    set(x, y, z, "air");
    glass.add("set " + at(x, y, z) + " glass");
  }

  private void doorway(int x, int z) {
    box(x, 0, z, x, 1, z, "air");
    doors.add("set " + at(x, 0, z) + " " + p.wood + "_door");
  }

  private void torch(int x, int y, int z) { torches.add("set " + at(x, y, z) + " torch"); }

  /** a hall with corner posts and a pitched roof whose ridge runs north to south */
  private void house(int x0, int z0, int x1, int z1, int doorX, int doorZ) {
    int cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
    box(x0, -1, z0, x1, -1, z1, p.floor);
    box(x0, 0, z0, x1, 3, z1, "air");
    walls(x0, 0, z0, x1, 3, z1, wall());
    for (int[] q : new int[][] {{x0, z0}, {x1, z0}, {x0, z1}, {x1, z1}}) box(q[0], 0, q[1], q[0], 3, q[1], p.accent);
    for (int j = 0; x0 + j <= x1 - j; j++) {
      int y = 4 + j, lo = x0 + j, hi = x1 - j;
      box(lo, y, z0, Math.min(lo + 1, hi), y, z1, p.roof);
      box(Math.max(hi - 1, lo), y, z0, hi, y, z1, p.roof);
      if (hi - lo > 3) for (int z : new int[] {z0, z1}) box(lo + 2, y, z, hi - 2, y, z, wall());
    }
    doorway(doorX, doorZ);
    if (doorX != cx) for (int z : new int[] {z0, z1}) window(cx, 1, z);
    else for (int x : new int[] {x0, x1}) window(x, 1, cz);
    torch(cx, 0, cz);
  }

  private void keep(int c, int k) {
    int x0 = c - k, x1 = c + k, h = 6;
    box(x0, -1, x0, x1, -1, x1, p.floor);
    box(x0, 0, x0, x1, h, x1, "air");
    walls(x0, 0, x0, x1, h, x1, wall());
    for (int x : new int[] {x0, x1}) for (int z : new int[] {x0, x1}) box(x, 0, z, x, h, z, p.accent);
    for (int x : new int[] {c - 3, c + 3}) for (int z : new int[] {c - 3, c + 3}) box(x, 0, z, x, h, z, p.accent);
    // a stepped roof: each ring is two wide, so the next one up has something to stand on
    for (int j = 0; j <= k; j++) {
      int w = k - j, y = h + 1 + j;
      walls(c - w, y, c - w, c + w, y, c + w, p.roof);
      if (w > 0) walls(c - w + 1, y, c - w + 1, c + w - 1, y, c + w - 1, p.roof);
    }
    for (int d : new int[] {-3, 0, 3}) {
      window(c + d, 3, x0); window(x0, 3, c + d); window(x1, 3, c + d);
    }
    for (int d : new int[] {-1, 0, 1}) box(c + d, 0, x1, c + d, 2, x1, "air");
    torch(c - 3, 0, c); torch(c + 3, 0, c); torch(c, 0, c - 3); torch(c, h + k + 2, c);
  }

  private void tower(int x, int z, int c) {
    box(x - 2, -1, z - 2, x + 2, -1, z + 2, p.floor);
    box(x - 2, 0, z - 2, x + 2, 7, z + 2, "air");
    walls(x - 2, 0, z - 2, x + 2, 7, z + 2, wall());
    for (int dx : new int[] {-2, 2}) for (int dz : new int[] {-2, 2}) box(x + dx, 0, z + dz, x + dx, 7, z + dz, p.accent);
    box(x - 2, 8, z - 2, x + 2, 8, z + 2, p.roof);
    for (int dx : new int[] {-2, 0, 2}) for (int dz : new int[] {-2, 0, 2}) if (dx != 0 || dz != 0) set(x + dx, 9, z + dz, p.accent);
    box(x, 0, z + (z < c ? 2 : -2), x, 1, z + (z < c ? 2 : -2), "air");
    torch(x, 9, z); torch(x, 0, z);
  }
}
