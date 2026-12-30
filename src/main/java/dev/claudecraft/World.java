package dev.claudecraft;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

final class World {
  static int ox, oz;
  private static java.nio.file.Path anchored;
  /** Chosen once per world and kept, so coordinates in saved projects, rules and macros keep meaning the same place. */
  static void anchor() {
    var m = Mod.memFile(); var f = m.resolveSibling(m.getFileName().toString().replace(".json", ".origin"));
    if (f.equals(anchored)) return;
    try {
      String[] a = java.nio.file.Files.readString(f).trim().split(",");
      ox = Integer.parseInt(a[0]); oz = Integer.parseInt(a[1]); anchored = f; return;
    } catch (java.nio.file.NoSuchFileException e) { } catch (Exception e) { e.printStackTrace(); }
    var p = Mod.mc().player;
    ox = Math.abs(p.getX()) > 200 ? (int) Math.round(p.getX() / 100) * 100 : 0;
    oz = Math.abs(p.getZ()) > 200 ? (int) Math.round(p.getZ() / 100) * 100 : 0;
    try { java.nio.file.Files.createDirectories(f.getParent()); java.nio.file.Files.writeString(f, ox + "," + oz); anchored = f; } catch (Exception e) { e.printStackTrace(); }
  }
  static BlockPos pos(String s) {
    String[] a = s.split(",");
    return new BlockPos(Integer.parseInt(a[0].trim()) + ox, Integer.parseInt(a[1].trim()), Integer.parseInt(a[2].trim()) + oz);
  }
  static String rel(BlockPos p) { return (p.getX() - ox) + "," + p.getY() + "," + (p.getZ() - oz); }
  static String dim() { return Mod.mc().level.dimension().identifier().getPath(); }
  static String id(BlockState s) { return BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath(); }
  static String id(Entity e) { return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(); }
  static boolean exposed(BlockPos p) {
    for (Direction d : Direction.values()) if (!Mod.mc().level.getBlockState(p.relative(d)).isSolidRender()) return true;
    return false;
  }

  static String brief() {
    var p = Mod.mc().player;
    if (p == null) return "";
    return "hp=" + Math.round(p.getHealth()) + " food=" + p.getFoodData().getFoodLevel() + " at=" + rel(p.blockPosition());
  }
  private static final Map<String, String> sent = new HashMap<>();
  /** Only the status values that changed since they were last sent. */
  static String delta() {
    var p = Mod.mc().player;
    if (p == null) return "";
    var held = p.getMainHandItem();
    String[][] now = {{"hp", "" + Math.round(p.getHealth())}, {"food", "" + p.getFoodData().getFoodLevel()}, {"at", rel(p.blockPosition())},
      {"gm", Mod.mc().gameMode.getPlayerMode().getName()}, {"held", held.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(held.getItem()).getPath()}, {"dim", dim()}};
    StringBuilder b = new StringBuilder();
    for (String[] v : now) if (!v[1].equals(sent.put(v[0], v[1]))) b.append(b.length() == 0 ? "" : " ").append(v[0]).append('=').append(v[1]);
    return b.toString();
  }
  static String status() {
    sent.clear(); delta();
    var mc = Mod.mc(); var p = mc.player;
    long t = mc.level.getOverworldClockTime() % 24000;
    String[] dirs = {"S", "W", "N", "E"};
    var held = p.getMainHandItem();
    return "gm=" + mc.gameMode.getPlayerMode().getName() + " " + brief() + " o=" + ox + "," + oz + " facing=" + dirs[Math.floorMod(Math.round(p.getYRot() / 90), 4)]
      + " dim=" + dim() + (t > 12500 && t < 23500 ? " night" : " day") + (mc.level.isRaining() ? " rain" : "") + " xp=" + p.experienceLevel
      + " held=" + (held.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(held.getItem()).getPath() + "*" + held.getCount())
      + (Mod.cfg.commands ? " commands=on" : " commands=off") + Mod.NL + "near: " + entities(32);
  }
  static String entities(double r) {
    var p = Mod.mc().player; List<Entity> l = new ArrayList<>();
    for (Entity e : Mod.mc().level.entitiesForRendering()) if (e != p && e.distanceTo(p) <= r && (e instanceof LivingEntity || e instanceof ItemEntity)) l.add(e);
    l.sort(Comparator.comparingDouble(e -> e.distanceTo(p)));
    StringBuilder b = new StringBuilder(); int n = 0;
    for (Entity e : l) {
      if (n++ == 20) { b.append(" +").append(l.size() - 20).append(" more"); break; }
      b.append(e instanceof Enemy ? "!" : "").append(e instanceof ItemEntity i ? "item:" + BuiltInRegistries.ITEM.getKey(i.getItem().getItem()).getPath() + "*" + i.getItem().getCount() : id(e))
        .append("#").append(e.getId()).append("@").append(rel(e.blockPosition())).append(" ");
    }
    return l.isEmpty() ? "nothing" : b.toString().trim();
  }

  static String look(int r, int up, int down) {
    var level = Mod.mc().level; BlockPos c = Mod.mc().player.blockPosition();
    up = Math.min(32, up); down = Math.min(32, down);
    int w = 2 * r + 1, h = up + down + 1;
    String[][][] g = new String[h][w][w]; boolean[][][] used = new boolean[h][w][w], hidden = new boolean[h][w][w];
    BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
    for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) for (int x = 0; x < w; x++) {
      m.set(c.getX() - r + x, c.getY() - down + y, c.getZ() - r + z);
      BlockState s = level.getBlockState(m);
      if (s.isAir()) continue;
      if (!exposed(m)) { hidden[y][z][x] = true; continue; }
      g[y][z][x] = id(s) + (s.getBlock() instanceof CropBlock cr ? (cr.isMaxAge(s) ? "(ripe)" : "(young)") : "");
    }
    Map<String, StringBuilder> out = new LinkedHashMap<>();
    for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) for (int x = 0; x < w; x++) {
      String k = g[y][z][x];
      if (k == null || used[y][z][x]) continue;
      int x2 = x, z2 = z, y2 = y;
      while (x2 + 1 < w && fits(g, used, hidden, k, y, y, z, z, x2 + 1, x2 + 1)) x2++;
      while (z2 + 1 < w && fits(g, used, hidden, k, y, y, z2 + 1, z2 + 1, x, x2)) z2++;
      while (y2 + 1 < h && fits(g, used, hidden, k, y2 + 1, y2 + 1, z, z2, x, x2)) y2++;
      for (int b = y; b <= y2; b++) for (int d = z; d <= z2; d++) for (int a = x; a <= x2; a++) used[b][d][a] = true;
      BlockPos lo = c.offset(x - r, y - down, z - r), hi = c.offset(x2 - r, y2 - down, z2 - r);
      out.computeIfAbsent(k, q -> new StringBuilder()).append(' ').append(rel(lo)).append(lo.equals(hi) ? "" : ">" + rel(hi));
    }
    StringBuilder b = new StringBuilder("o=" + ox + "," + oz + " me=" + rel(c) + " (unlisted=air; boxes may include buried cells)");
    for (var e : out.entrySet()) {
      if (b.length() > 6000) { b.append(Mod.NL).append("cut off: use smaller r/up/down"); break; }
      b.append(Mod.NL).append(e.getKey()).append(':').append(e.getValue());
    }
    return b.toString();
  }
  private static boolean fits(String[][][] g, boolean[][][] used, boolean[][][] hidden, String k, int y1, int y2, int z1, int z2, int x1, int x2) {
    boolean real = false;
    for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) for (int x = x1; x <= x2; x++) {
      if (hidden[y][z][x]) continue;
      if (used[y][z][x] || !k.equals(g[y][z][x])) return false;
      real = true;
    }
    return real;
  }

  static String far(int pct) {
    var level = Mod.mc().level; BlockPos c = Mod.mc().player.blockPosition();
    int radius = Mod.mc().options.getEffectiveRenderDistance() * 16 * Math.max(10, Math.min(100, pct)) / 100;
    int s = Math.max(2, (2 * radius + 31) / 32), n = 2 * radius / s;
    String[][] g = new String[n][n]; boolean dark = level.dimensionType().hasCeiling();
    if (dark) return "no surface map in a ceiling dimension; use look or find";
    for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
      int wx = c.getX() - radius + x * s + s / 2, wz = c.getZ() - radius + z * s + s / 2;
      if (!level.hasChunk(wx >> 4, wz >> 4)) continue;
      int hy = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
      g[z][x] = id(level.getBlockState(new BlockPos(wx, hy, wz))) + " y" + (Math.floorDiv(hy + 2, 5) * 5);
    }
    Map<String, StringBuilder> out = new LinkedHashMap<>();
    for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
      String k = g[z][x]; if (k == null) continue;
      int x2 = x, z2 = z;
      while (x2 + 1 < n && k.equals(g[z][x2 + 1])) x2++;
      outer: while (z2 + 1 < n) { for (int a = x; a <= x2; a++) if (!k.equals(g[z2 + 1][a])) break outer; z2++; }
      for (int d = z; d <= z2; d++) for (int a = x; a <= x2; a++) g[d][a] = null;
      int ax = c.getX() - radius + x * s - ox, az = c.getZ() - radius + z * s - oz;
      out.computeIfAbsent(k, q -> new StringBuilder()).append(' ').append(ax).append(',').append(az).append('>').append(ax + (x2 - x + 1) * s - 1).append(',').append(az + (z2 - z + 1) * s - 1);
    }
    StringBuilder b = new StringBuilder("surface x,z boxes (cell " + s + ", radius " + radius + ", y ~5) o=" + ox + "," + oz + " me=" + rel(c));
    for (var e : out.entrySet()) { if (b.length() > 6000) { b.append(Mod.NL).append("cut off: lower far"); break; } b.append(Mod.NL).append(e.getKey()).append(':').append(e.getValue()); }
    return b.toString();
  }

  static String find(String q, int n) {
    if (q.isEmpty()) return "need q";
    var level = Mod.mc().level; BlockPos c = Mod.mc().player.blockPosition(); n = Math.min(n, 30);
    StringBuilder b = new StringBuilder();
    for (Entity e : level.entitiesForRendering()) if (e != Mod.mc().player && id(e).contains(q) && b.length() < 600) b.append(id(e)).append("#").append(e.getId()).append("@").append(rel(e.blockPosition())).append(' ');
    record Hit(BlockPos p, String id, double d) {}
    List<Hit> hits = new ArrayList<>();
    BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
    for (int x = -64; x <= 64; x++) for (int z = -64; z <= 64; z++) {
      if (!level.hasChunk((c.getX() + x) >> 4, (c.getZ() + z) >> 4)) continue;
      for (int y = -32; y <= 32; y++) {
        m.set(c.getX() + x, c.getY() + y, c.getZ() + z);
        BlockState s = level.getBlockState(m);
        if (s.isAir()) continue;
        String k = id(s);
        if (k.contains(q) && exposed(m)) hits.add(new Hit(m.immutable(), k, m.distSqr(c)));
      }
    }
    hits.sort(Comparator.comparingDouble(Hit::d));
    for (int i = 0; i < Math.min(n, hits.size()); i++) b.append(hits.get(i).id).append("@").append(rel(hits.get(i).p)).append(' ');
    if (hits.size() > n) b.append("(").append(hits.size()).append(" blocks total)");
    return b.length() == 0 ? "none within 64" : b.toString().trim();
  }
}
