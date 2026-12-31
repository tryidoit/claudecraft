package dev.claudecraft;

import com.google.gson.JsonObject;
import dev.claudecraft.Shapes.V;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/** Turns an edit script into one block plan, then hands it to the builder. */
final class Edit implements Script.Op {
  /** where a command started: started again after a retry or a recovery walk, it builds in the same place */
  private static String memoRest, memoDim; private static BlockPos memoHome;
  private final boolean again = Script.Run.resuming; private boolean went;
  private static final Map<String, BlockPos> anchors = new HashMap<>();
  private static final Deque<Map<BlockPos, BlockState>> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
  private static Map<BlockPos, BlockState> last;
  private static String world = "";

  private final String rest;
  private Script.Op builder;
  private Map<BlockPos, BlockState> plan, before;
  private final Set<BlockPos> overwrite = new HashSet<>();
  private final List<String> said = new ArrayList<>();
  private int history;
  private int depth;
  private boolean check, dry;
  /** set while this edit belongs to a project: the plan is kept on disk until it is built */
  private java.nio.file.Path keep;

  Edit(String rest) { this.rest = rest; }

  /** where the player stood when the edit began: ~ and ^~ must not move while we walk to see the site */
  private BlockPos home;
  private Script.Op travel;
  private int looks;

  /** an unloaded chunk reads as air, so planning on it would be wrong */
  private static final class Unseen extends IllegalArgumentException {
    final BlockPos at;
    Unseen(BlockPos at) { super("cannot see " + World.rel(at) + ", the parts of this edit are too far apart"); this.at = at; }
  }

  /** one level of the plan being made; reads fall through to the parent, then the world */
  private static final class Layer {
    final Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
    final Layer parent;
    BlockPos at;
    final Map<String, Integer> vars;
    Layer(Layer parent, BlockPos at, Map<String, Integer> vars) { this.parent = parent; this.at = at; this.vars = vars; }
    BlockState read(BlockPos p) {
      for (Layer l = this; l != null; l = l.parent) { BlockState s = l.cells.get(p); if (s != null) return s; }
      if (!Mod.mc().level.getChunkSource().hasChunk(p.getX() >> 4, p.getZ() >> 4)) throw new Unseen(p.immutable());
      return Mod.mc().level.getBlockState(p);
    }
    void set(BlockPos p, BlockState s) {
      cells.put(p.immutable(), s);
      if (cells.size() > Shapes.LIMIT) throw new IllegalArgumentException("edit is over " + Shapes.LIMIT + " blocks");
    }
  }

  @Override public String tick() {
    if (travel != null) {
      String t = travel.tick();
      if (t == null) return null;
      travel = null;
      if (t.startsWith("err")) return "err! edit: could not get near the site (" + t + "), nothing was touched";
    }
    if (builder == null) {
      if (home == null) {
        if (!again || !rest.equals(memoRest)) { memoRest = rest; memoHome = Project.home() != null ? Project.home() : Mod.mc().player.blockPosition().immutable(); memoDim = World.dim(); }
        home = memoHome;
        // a death or a restart must not move a relative shape: the project remembers where it started
        if (Project.running()) {
          var m = Project.anchors();
          BlockPos kept = m.get("~" + rest.hashCode());
          if (kept != null) home = kept;
          else { m.put("~" + rest.hashCode(), home); Project.saveAnchors(m); }
        }
      }
      if (again && !World.dim().equals(memoDim)) {
        if (went) return "err! edit: could not get back to the " + memoDim;
        went = true; travel = Jobs.go(memoDim.replace("the_", "").toUpperCase(java.util.Locale.ROOT)); return null;
      }
      said.clear(); overwrite.clear();
      String key = Mod.memFile().toString() + World.dim();
      if (!key.equals(world)) { world = key; anchors.clear(); undo.clear(); redo.clear(); last = null; }
      if (Project.running()) { anchors.putAll(Project.anchors()); keep = Project.planFile(rest); }
      try { if (keep != null && java.nio.file.Files.exists(keep)) load(); else plan = compile(); }
      catch (Unseen e) {
        if (looks++ < 4) { travel = Jobs.go(e.at.getX() + " " + e.at.getZ()); return null; }
        return "err! edit: " + e.getMessage() + ", nothing was touched";
      }
      catch (IllegalArgumentException | ArithmeticException | IndexOutOfBoundsException e) { return "err! edit: " + e.getMessage() + (said.isEmpty() ? "" : " (" + String.join("; ", said) + ")") + ", nothing was touched"; }
      catch (java.io.IOException e) { return "err! could not save: " + e.getMessage(); }
      if (dry) return "=" + materials() + (said.isEmpty() ? "" : "; " + String.join("; ", said));
      if (keep != null) { Project.saveAnchors(anchors); if (!plan.isEmpty()) store(); }
      if (plan.isEmpty()) return "=" + (said.isEmpty() ? "nothing to change" : String.join("; ", said));
      before = new LinkedHashMap<>();
      missing = new java.util.ArrayList<>(plan.keySet());
      capture();
      List<String> flags = Syntax.words(rest);
      builder = new Builder(plan, flags.contains("replace"), flags.contains("fast"), overwrite);
    }
    capture();
    String r = builder.tick();
    if (r != null && r.startsWith("err")) reached();
    if (r != null) { if (!r.startsWith("err") && Project.running()) { anchors.remove("~" + rest.hashCode()); var m = Project.anchors(); if (m.remove("~" + rest.hashCode()) != null) Project.saveAnchors(m); } record(); if (keep != null && !r.startsWith("err")) try { java.nio.file.Files.deleteIfExists(keep); } catch (java.io.IOException ignored) { } if (check && !r.startsWith("err!")) verify(); if (!said.isEmpty()) r += "; " + String.join("; ", said); }
    return r;
  }

  @Override public void cancel() { if (travel != null) travel.cancel(); if (builder != null) { reached(); builder.cancel(); record(); } }

  /** tells the project how far this build got, so an attempt that moved it on costs no retry */
  private void reached() {
    if (builder instanceof Builder b && Project.running()) Project.reached(Integer.toHexString(rest.hashCode()), b.progress());
  }

  private java.util.List<BlockPos> missing = new java.util.ArrayList<>();
  /** what stood there before, read as soon as the chunk is in: an unloaded one would read as air */
  private void capture() {
    if (before == null || missing.isEmpty()) return;
    var level = Mod.mc().level;
    missing.removeIf(p -> { if (!level.getChunkSource().hasChunk(p.getX() >> 4, p.getZ() >> 4)) return false; before.put(p, level.getBlockState(p)); return true; });
  }
  private void record() {
    if (before == null || before.entrySet().stream().allMatch(e -> Mod.mc().level.getBlockState(e.getKey()) == e.getValue())) return;
    if (history == 1) { undo.pollFirst(); redo.push(before); }
    else if (history == 2) { redo.pollFirst(); undo.push(before); }
    else { undo.push(before); redo.clear(); if (undo.size() > 20) undo.removeLast(); last = plan; }
    before = null;
  }

  private String materials() {
    StringBuilder b = new StringBuilder("materials for " + plan.size() + " blocks:");
    Builder.materials(plan).forEach((item, n) -> {
      int have = Jobs.count(item) + Builder.stored(item);
      b.append(' ').append(item).append(' ').append(n);
      if (have > 0) b.append(" (have ").append(Math.min(have, n)).append(')');
      if (have < n && !Builder.gatherable(item)) b.append(" (CANNOT GATHER)");
      b.append(',');
    });
    return b.substring(0, b.length() - 1);
  }

  /** one block per line: x y z state-id overwrite */
  private void store() {
    if (java.nio.file.Files.exists(keep)) return;
    StringBuilder b = new StringBuilder();
    plan.forEach((p, s) -> b.append(p.getX()).append(' ').append(p.getY()).append(' ').append(p.getZ()).append(' ').append(net.minecraft.world.level.block.Block.getId(s)).append(' ').append(overwrite.contains(p) ? 1 : 0).append((char) 10));
    try { java.nio.file.Files.createDirectories(keep.getParent()); Mod.write(keep, b); } catch (java.io.IOException e) { e.printStackTrace(); }
  }

  private void load() throws java.io.IOException {
    plan = new LinkedHashMap<>();
    for (String line : java.nio.file.Files.readAllLines(keep)) {
      String[] a = line.split(" ");
      BlockPos p = new BlockPos(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]));
      plan.put(p, net.minecraft.world.level.block.Block.stateById(Integer.parseInt(a[3])));
      if (a[4].equals("1")) overwrite.add(p);
    }
  }

  private Map<BlockPos, BlockState> compile() throws java.io.IOException {
    String script = rest.substring(Math.max(0, rest.indexOf('{')));
    List<String> all = Syntax.statements(Syntax.inner(script));
    if (all.size() == 1 && (all.get(0).equals("undo") || all.get(0).equals("redo"))) {
      history = all.get(0).equals("undo") ? 1 : 2;
      Map<BlockPos, BlockState> m = (history == 1 ? undo : redo).peekFirst();
      if (m == null) throw new IllegalArgumentException("nothing to " + all.get(0));
      overwrite.addAll(m.keySet());
      return new LinkedHashMap<>(m);
    }
    Layer root = new Layer(null, home, new HashMap<>());
    run(all, root);
    return root.cells;
  }

  private void run(List<String> statements, Layer l) throws java.io.IOException {
    for (String s : statements) statement(Syntax.words(s), l);
  }

  // ---------- values ----------
  private static boolean solid(BlockState s) { return !s.isAir() && !s.canBeReplaced() && s.getFluidState().isEmpty(); }
  private static BlockPos ground(int x, int z, Layer l) {
    var p = new BlockPos.MutableBlockPos(x, Math.min(Mod.mc().player.getBlockY() + 48, Mod.mc().level.getMaxY()), z);
    while (p.getY() > Mod.mc().level.getMinY()) {
      BlockState s = l.read(p);
      if (solid(s) && !s.is(BlockTags.LEAVES) && !s.is(BlockTags.LOGS)) return p.above().immutable();
      p.move(0, -1, 0);
    }
    throw new IllegalArgumentException("no ground at that spot");
  }

  private static int[] nums(String s, int n, Layer l) {
    int[] out = new int[n];
    if (s.startsWith("+")) s = s.substring(1);
    if (s.isEmpty()) return out;
    List<String> parts = Syntax.split(s, ",");
    if (parts.size() != n) throw new IllegalArgumentException("expected " + n + " numbers in " + s);
    for (int i = 0; i < n; i++) out[i] = Syntax.eval(parts.get(i), l.vars);
    return out;
  }

  private BlockPos pos(String s, Layer l) {
    if (s.startsWith("@")) { int[] d = nums(s.substring(1), 3, l); return l.at.offset(d[0], d[1], d[2]); }
    if (s.startsWith("~")) { int[] d = nums(s.substring(1), 3, l); return home.offset(d[0], d[1], d[2]); }
    if (s.startsWith("^~")) { int[] d = nums(s.substring(2), 2, l); return ground(home.getX() + d[0], home.getZ() + d[1], l); }
    if (s.startsWith("^")) { int[] d = nums(s.substring(1), 2, l); return ground(d[0] + World.ox, d[1] + World.oz, l); }
    if (s.contains(",") && !Character.isLetter(s.charAt(0))) { int[] d = nums(s, 3, l); return new BlockPos(d[0] + World.ox, d[1], d[2] + World.oz); }
    int plus = s.indexOf('+');
    String name = plus < 0 ? s : s.substring(0, plus);
    BlockPos a = anchors.get(name);
    if (a == null) throw new IllegalArgumentException("unknown place " + name);
    if (plus < 0) return a;
    int[] d = nums(s.substring(plus), 3, l);
    return a.offset(d[0], d[1], d[2]);
  }

  private static <T extends Comparable<T>> BlockState with(BlockState s, Property<T> p, String value) {
    return s.setValue(p, p.getValue(value).orElseThrow(() -> new IllegalArgumentException("bad value " + value + " for " + p.getName())));
  }

  private static BlockState state(String spec) {
    int open = spec.indexOf('[');
    String name = open < 0 ? spec : spec.substring(0, open);
    var id = Identifier.tryParse(name);
    if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) throw new IllegalArgumentException("unknown block " + name);
    BlockState s = BuiltInRegistries.BLOCK.getValue(id).defaultBlockState();
    if (open >= 0) for (String kv : spec.substring(open + 1, spec.length() - 1).split(",")) {
      String[] a = kv.split("=");
      Property<?> p = s.getBlock().getStateDefinition().getProperty(a[0].trim());
      if (p == null || a.length != 2) throw new IllegalArgumentException(name + " has no state " + kv);
      s = with(s, p, a[1].trim());
    }
    return s;
  }

  /** a block, a weighted mix, or a bottom-to-top gradient */
  private static Function<BlockPos, BlockState> pick(String spec, int low, int high) {
    boolean gradient = spec.startsWith("gradient(");
    List<BlockState> list = new ArrayList<>();
    if (gradient) for (String b : Syntax.split(spec.substring(9, spec.length() - 1), ",")) list.add(state(b));
    else Syntax.mix(spec).forEach((b, w) -> { BlockState s = state(b); for (int i = 0; i < Math.min(w, 100); i++) list.add(s); });
    if (list.isEmpty()) throw new IllegalArgumentException("no block given");
    if (list.size() == 1) return p -> list.get(0);
    return p -> {
      var r = new Random(p.asLong() * 31 + 7); r.nextInt();
      if (!gradient) return list.get(r.nextInt(list.size()));
      double t = (p.getY() - low + r.nextDouble()) / (high - low + 1);
      return list.get(Math.max(0, Math.min(list.size() - 1, (int) (t * list.size()))));
    };
  }

  private static Predicate<BlockState> matcher(String spec) {
    Set<String> names = new HashSet<>(Syntax.split(spec, ","));
    return s -> names.contains(World.id(s)) || names.contains("solid") && !s.isAir();
  }

  // ---------- statements ----------
  private void statement(List<String> w, Layer l) throws java.io.IOException {
    if (w.isEmpty()) return;
    String head = w.get(0);
    int eq = head.indexOf('=');
    if (eq > 0 && w.size() == 1) { anchors.put(head.substring(0, eq), pos(head.substring(eq + 1), l)); return; }
    if (Shapes.NAMES.contains(head)) { shape(w, l); return; }
    switch (head) {
      case "bp" -> {
        JsonObject v = new JsonObject();
        v.addProperty("params", String.join(" ", w.subList(2, w.size() - 1)));
        v.addProperty("body", Syntax.inner(w.get(w.size() - 1)));
        Mod.memPut("_blueprints", w.get(1), v);
        said.add("saved " + w.get(1));
      }
      case "repeat" -> {
        int n = Syntax.eval(w.get(1), l.vars); int[] d = nums(w.get(2), 3, l);
        for (int i = 0; i < Math.min(n, 64); i++) {
          Layer c = new Layer(l, l.at, l.vars); run(Syntax.statements(Syntax.inner(w.get(3))), c);
          for (var e : c.cells.entrySet()) l.set(e.getKey().offset(d[0] * i, d[1] * i, d[2] * i), e.getValue());
        }
      }
      case "sym" -> {
        boolean x = w.get(1).equals("x");
        int at = Syntax.eval(w.get(2), l.vars) + (x ? World.ox : World.oz);
        Layer c = new Layer(l, l.at, l.vars); run(Syntax.statements(Syntax.inner(w.get(3))), c);
        for (var e : c.cells.entrySet()) {
          BlockPos p = e.getKey();
          l.set(p, e.getValue());
          l.set(x ? new BlockPos(2 * at - p.getX(), p.getY(), p.getZ()) : new BlockPos(p.getX(), p.getY(), 2 * at - p.getZ()), e.getValue().mirror(x ? Mirror.FRONT_BACK : Mirror.LEFT_RIGHT));
        }
      }
      case "set" -> { BlockPos p = pos(w.get(1), l); l.set(p, pick(w.get(2), p.getY(), p.getY()).apply(p)); overwrite.add(p); }
      case "verify" -> { if (l.cells.isEmpty()) verify(); else check = true; }
      case "site" -> site(w, l);
      case "materials" -> dry = true;
      case "undo", "redo" -> throw new IllegalArgumentException(head + " must be the only statement");
      case "replace", "copy", "move", "array", "mirror", "rotate", "shell", "raise", "lower", "smooth", "flatten", "holes", "paint", "noise", "scatter" -> region(w, l);
      default -> blueprint(w, l);
    }
  }

  private void shape(List<String> in, Layer l) {
    List<String> w = new ArrayList<>(in);
    String name = null, mask = null; boolean hollow = false;
    for (int i = w.size() - 1; i > 0; i--) {
      String a = w.get(i);
      if (a.equals("hollow")) { hollow = true; w.remove(i); }
      else if (a.startsWith("mask=")) { mask = a.substring(5); w.remove(i); }
      else if (a.equals("as") && i + 1 < w.size()) { name = w.get(i + 1); w.remove(i + 1); w.remove(i); }
    }
    String kind = w.get(0), block = w.get(w.size() - 1);
    BlockPos p = pos(w.get(1), l);
    IntFunction<Integer> n = i -> { int v = Syntax.eval(w.get(i), l.vars); if (v < 0 || v > 256) throw new IllegalArgumentException("size out of range: " + v); return v; };
    Supplier<V> second = () -> { BlockPos q = pos(w.get(2), l); return new V(q.getX(), q.getY(), q.getZ()); };
    V a = new V(p.getX(), p.getY(), p.getZ());
    int args = switch (kind) {
      case "box", "walls", "line", "roof", "circle", "sphere", "dome", "pyramid" -> 4;
      case "ellipsoid" -> 6;
      default -> 5;
    };
    if (w.size() != args) throw new IllegalArgumentException("wrong arguments for " + kind + ", see help=shapes");
    Map<V, String> cells = switch (kind) {
      case "box" -> Shapes.box(a, second.get());
      case "walls" -> Shapes.walls(a, second.get());
      case "line" -> Shapes.line(a, second.get());
      case "curve" -> { BlockPos q = pos(w.get(3), l); yield Shapes.curve(a, second.get(), new V(q.getX(), q.getY(), q.getZ())); }
      case "circle" -> Shapes.circle(a, n.apply(2));
      case "sphere" -> Shapes.ellipsoid(a, n.apply(2), n.apply(2), n.apply(2));
      case "ellipsoid" -> Shapes.ellipsoid(a, n.apply(2), n.apply(3), n.apply(4));
      case "dome" -> Shapes.dome(a, n.apply(2));
      case "cylinder" -> Shapes.cylinder(a, n.apply(2), n.apply(3));
      case "cone" -> Shapes.cone(a, n.apply(2), n.apply(3));
      case "pyramid" -> Shapes.pyramid(a, n.apply(2));
      case "torus" -> Shapes.torus(a, n.apply(2), n.apply(3));
      case "arch" -> Shapes.arch(a, second.get(), n.apply(3));
      case "stairs" -> Shapes.stairs(a, n.apply(2), w.get(3));
      case "spiral" -> Shapes.spiral(a, n.apply(2), n.apply(3));
      default -> Shapes.roof(a, second.get());
    };
    if (hollow) cells = Shapes.shell(cells);
    if (cells.isEmpty()) return;
    IntSummaryStatistics x = cells.keySet().stream().mapToInt(V::x).summaryStatistics(), y = cells.keySet().stream().mapToInt(V::y).summaryStatistics(), z = cells.keySet().stream().mapToInt(V::z).summaryStatistics();
    var picker = pick(block, y.getMin(), y.getMax());
    Predicate<BlockState> allowed = mask == null ? s -> true : mask.startsWith("!") ? matcher(mask.substring(1)).negate() : matcher(mask);
    boolean faceGiven = block.contains("facing=");
    for (var e : cells.entrySet()) {
      BlockPos at = new BlockPos(e.getKey().x(), e.getKey().y(), e.getKey().z());
      if (mask != null && !allowed.test(l.read(at))) continue;
      BlockState s = picker.apply(at);
      Property<?> facing = s.getBlock().getStateDefinition().getProperty("facing");
      if (!faceGiven && !e.getValue().isEmpty() && facing != null) s = with(s, facing, e.getValue());
      l.set(at, s);
      if (mask != null || s.isAir()) overwrite.add(at);
    }
    if (name != null) {
      int cx = (x.getMin() + x.getMax()) / 2, cy = (y.getMin() + y.getMax()) / 2, cz = (z.getMin() + z.getMax()) / 2;
      anchors.put(name, new BlockPos(x.getMin(), y.getMin(), z.getMin()));
      anchors.put(name + ".max", new BlockPos(x.getMax(), y.getMax(), z.getMax()));
      anchors.put(name + ".center", new BlockPos(cx, cy, cz));
      anchors.put(name + ".top", new BlockPos(cx, y.getMax(), cz));
      anchors.put(name + ".north", new BlockPos(cx, cy, z.getMin()));
      anchors.put(name + ".south", new BlockPos(cx, cy, z.getMax()));
      anchors.put(name + ".west", new BlockPos(x.getMin(), cy, cz));
      anchors.put(name + ".east", new BlockPos(x.getMax(), cy, cz));
    }
  }

  // ---------- region operations ----------
  private void change(Layer l, BlockPos p, BlockState s) { l.set(p, s); overwrite.add(p.immutable()); }

  private void region(List<String> w, Layer l) {
    String op = w.get(0);
    BlockPos a = pos(w.get(1), l), b = pos(w.get(2), l);
    BlockPos lo = BlockPos.min(a, b), hi = BlockPos.max(a, b);
    int sx = hi.getX() - lo.getX() + 1, sy = hi.getY() - lo.getY() + 1, sz = hi.getZ() - lo.getZ() + 1;
    if ((long) sx * sy * sz > Shapes.LIMIT) throw new IllegalArgumentException("area is over " + Shapes.LIMIT + " blocks");
    Map<BlockPos, BlockState> here = new LinkedHashMap<>();
    for (BlockPos p : BlockPos.betweenClosed(lo, hi)) here.put(p.immutable(), l.read(p));
    BlockState air = Blocks.AIR.defaultBlockState();
    switch (op) {
      case "replace" -> {
        var from = matcher(w.get(3)); var to = pick(w.get(4), lo.getY(), hi.getY());
        here.forEach((p, s) -> { if (from.test(s)) change(l, p, to.apply(p)); });
      }
      case "copy", "move" -> {
        BlockPos to = pos(w.get(3), l);
        if (op.equals("move")) here.forEach((p, s) -> { if (!s.isAir()) change(l, p, air); });
        here.forEach((p, s) -> { if (!s.isAir()) l.set(p.subtract(lo).offset(to), s); });
      }
      case "array" -> {
        int n = Math.min(64, Syntax.eval(w.get(3), l.vars));
        int[] d = nums(w.get(4), 3, l);
        for (int i = 1; i <= n; i++) {
          int k = i; int[] step = d;
          here.forEach((p, s) -> { if (!s.isAir()) l.set(p.offset(step[0] * k, step[1] * k, step[2] * k), s); });
        }
      }
      case "mirror" -> {
        boolean x = w.get(3).equals("x");
        int at = w.size() > 4 ? Syntax.eval(w.get(4), l.vars) + (x ? World.ox : World.oz) : x ? hi.getX() : hi.getZ();
        here.forEach((p, s) -> {
          if (!s.isAir()) l.set(x ? new BlockPos(2 * at - p.getX(), p.getY(), p.getZ()) : new BlockPos(p.getX(), p.getY(), 2 * at - p.getZ()), s.mirror(x ? Mirror.FRONT_BACK : Mirror.LEFT_RIGHT));
        });
      }
      case "rotate" -> {
        int deg = Syntax.eval(w.get(3), l.vars);
        Rotation r = switch (deg) {
          case 90 -> Rotation.CLOCKWISE_90;
          case 180 -> Rotation.CLOCKWISE_180;
          case 270 -> Rotation.COUNTERCLOCKWISE_90;
          default -> throw new IllegalArgumentException("rotate by 90, 180 or 270");
        };
        BlockPos to = w.size() > 4 ? pos(w.get(4), l) : lo;
        if (w.size() <= 4) here.forEach((p, s) -> { if (!s.isAir()) change(l, p, air); });
        here.forEach((p, s) -> {
          if (s.isAir()) return;
          int dx = p.getX() - lo.getX(), dz = p.getZ() - lo.getZ();
          BlockPos q = to.offset(deg == 90 ? sz - 1 - dz : deg == 180 ? sx - 1 - dx : dz, p.getY() - lo.getY(), deg == 90 ? dx : deg == 180 ? sz - 1 - dz : sx - 1 - dx);
          if (w.size() <= 4) change(l, q, s.rotate(r)); else l.set(q, s.rotate(r));
        });
      }
      case "shell" -> {
        var to = pick(w.get(3), lo.getY(), hi.getY());
        here.forEach((p, s) -> {
          if (s.isAir()) return;
          for (var d : net.minecraft.core.Direction.values()) if (l.parent == null && Mod.mc().level.getBlockState(p.relative(d)).isAir()) { change(l, p, to.apply(p)); return; }
        });
      }
      case "holes" -> {
        var fill = w.size() > 3 ? pick(w.get(3), lo.getY(), hi.getY()) : null;
        here.forEach((p, s) -> {
          if (!s.isAir()) return;
          int solid = 0; BlockState near = null;
          for (var d : net.minecraft.core.Direction.values()) {
            if (d == net.minecraft.core.Direction.UP) continue;
            BlockState o = here.getOrDefault(p.relative(d), l.read(p.relative(d)));
            if (solid(o)) { solid++; near = o; }
          }
          if (solid >= 4) l.set(p, fill != null ? fill.apply(p) : near);
        });
      }
      default -> columns(w, l, lo, hi);
    }
  }

  /** terrain work, one column at a time */
  private void columns(List<String> w, Layer l, BlockPos lo, BlockPos hi) {
    String op = w.get(0);
    BlockState air = Blocks.AIR.defaultBlockState();
    Map<Long, Integer> tops = new HashMap<>();
    for (int x = lo.getX(); x <= hi.getX(); x++) for (int z = lo.getZ(); z <= hi.getZ(); z++)
      for (int y = hi.getY(); y >= lo.getY(); y--) if (solid(l.read(new BlockPos(x, y, z)))) { tops.put(BlockPos.asLong(x, 0, z), y); break; }
    Map<Long, Integer> heights = new HashMap<>(tops);
    if (op.equals("smooth")) for (int pass = w.size() > 3 ? Math.min(8, Syntax.eval(w.get(3), l.vars)) : 1; pass > 0; pass--) {
      Map<Long, Integer> next = new HashMap<>();
      for (var e : heights.entrySet()) {
        int x = BlockPos.getX(e.getKey()), z = BlockPos.getZ(e.getKey()), sum = 0, n = 0;
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) { Integer h = heights.get(BlockPos.asLong(x + i, 0, z + j)); if (h != null) { sum += h; n++; } }
        next.put(e.getKey(), Math.round(sum / (float) n));
      }
      heights = next;
    }
    Random r = new Random(lo.asLong());
    for (int x = lo.getX(); x <= hi.getX(); x++) for (int z = lo.getZ(); z <= hi.getZ(); z++) {
      Integer top = tops.get(BlockPos.asLong(x, 0, z));
      if (op.equals("flatten")) {
        int level = w.size() > 3 ? Syntax.eval(w.get(3), l.vars) : lo.getY();
        for (int y = level + 1; y <= hi.getY(); y++) { BlockPos p = new BlockPos(x, y, z); if (!l.read(p).isAir()) change(l, p, air); }
        BlockPos p = new BlockPos(x, level, z);
        if (!solid(l.read(p))) change(l, p, Blocks.DIRT.defaultBlockState());
        continue;
      }
      if (top == null) continue;
      BlockPos t = new BlockPos(x, top, z);
      BlockState surface = l.read(t);
      switch (op) {
        case "raise" -> { for (int i = 1; i <= Math.min(64, Syntax.eval(w.get(3), l.vars)); i++) change(l, t.above(i), surface); }
        case "lower" -> { for (int i = 0; i < Math.min(64, Syntax.eval(w.get(3), l.vars)); i++) change(l, t.below(i), air); }
        case "smooth" -> {
          int h = heights.get(BlockPos.asLong(x, 0, z));
          for (int y = top + 1; y <= h; y++) change(l, new BlockPos(x, y, z), surface);
          for (int y = top; y > h; y--) change(l, new BlockPos(x, y, z), air);
          if (h < top) change(l, new BlockPos(x, h, z), surface);
        }
        case "paint" -> {
          var to = pick(w.get(3), lo.getY(), hi.getY());
          for (int i = 0; i < (w.size() > 4 ? Syntax.eval(w.get(4), l.vars) : 1); i++) { BlockPos p = t.below(i); if (solid(l.read(p))) change(l, p, to.apply(p)); }
        }
        case "noise" -> {
          var to = pick(w.get(3), lo.getY(), hi.getY());
          for (int i = 1, h = r.nextInt(Math.min(32, Syntax.eval(w.get(4), l.vars)) + 1); i <= h; i++) l.set(t.above(i), to.apply(t.above(i)));
        }
        case "scatter" -> {
          var to = pick(w.get(3), lo.getY(), hi.getY());
          if (r.nextInt(100) < Syntax.eval(w.get(4), l.vars) && l.read(t.above()).isAir()) l.set(t.above(), to.apply(t.above()));
        }
        default -> {}
      }
    }
  }

  private void blueprint(List<String> w, Layer l) throws java.io.IOException {
    String name = w.get(0);
    JsonObject all = Mod.memLoad().getAsJsonObject("_blueprints");
    if (all == null || !all.has(name)) throw new IllegalArgumentException("unknown edit word " + name);
    if (++depth > 6) throw new IllegalArgumentException("blueprints nested too deeply");
    JsonObject bp = all.getAsJsonObject(name);
    Map<String, Integer> vars = new LinkedHashMap<>();
    for (String kv : Syntax.words(bp.get("params").getAsString())) { String[] a = kv.split("="); vars.put(a[0], a.length > 1 ? Integer.parseInt(a[1]) : 0); }
    List<String> names = new ArrayList<>(vars.keySet());
    BlockPos at = l.at; int next = 0;
    for (String arg : w.subList(1, w.size())) {
      int eq = arg.indexOf('=');
      if (eq > 0) vars.put(arg.substring(0, eq), Syntax.eval(arg.substring(eq + 1), l.vars));
      else if (arg.matches("-?[0-9]+") && next < names.size()) vars.put(names.get(next++), Integer.parseInt(arg));
      else at = pos(arg, l);
    }
    Layer c = new Layer(l, at, vars);
    run(Syntax.statements(bp.get("body").getAsString()), c);
    c.cells.forEach(l::set);
    depth--;
  }

  private void verify() {
    if (last == null) throw new IllegalArgumentException("no edit to verify yet");
    List<String> wrong = new ArrayList<>(); int n = 0;
    for (var e : last.entrySet()) {
      BlockState now = Mod.mc().level.getBlockState(e.getKey());
      if (!Builder.matches(now, e.getValue()) && n++ < 8) wrong.add(World.rel(e.getKey()) + " is " + World.id(now) + " want " + World.id(e.getValue()));
    }
    said.add(n == 0 ? "verified: all " + last.size() + " match" : n + " wrong: " + String.join(", ", wrong));
  }

  /** the flattest dry spot around where the edit began, for a yard that is levelled afterwards */
  private void rough(int sx, int sz, int r, Layer l) {
    var level = Mod.mc().level;
    List<BlockPos> used = new ArrayList<>();
    int cx0 = home.getX() - sx / 2, cz0 = home.getZ() - sz / 2;
    for (int x = (cx0 - r) >> 4; x <= (cx0 + r + sx) >> 4; x++) for (int z = (cz0 - r) >> 4; z <= (cz0 + r + sz) >> 4; z++)
      if (level.getChunkSource().hasChunk(x, z)) used.addAll(level.getChunk(x, z).getBlockEntities().keySet());
    // height of each column, or MIN for water and unloaded ground
    Map<Long, Integer> heights = new HashMap<>();
    BlockPos best = null; long bestCost = Long.MAX_VALUE;
    for (int dx = -r; dx <= r; dx += 4) for (int dz = -r; dz <= r; dz += 4) {
      int x0 = cx0 + dx, z0 = cz0 + dz, wet = 0, n = 0;
      List<Integer> ys = new ArrayList<>();
      for (int x = 0; x < sx; x += 2) for (int z = 0; z < sz; z += 2, n++) {
        int px = x0 + x, pz = z0 + z;
        int y = heights.computeIfAbsent(BlockPos.asLong(px, 0, pz), k -> {
          try { BlockPos g = ground(px, pz, l); return l.read(g).getFluidState().isEmpty() ? g.getY() : Integer.MIN_VALUE; }
          catch (IllegalArgumentException e) { return Integer.MIN_VALUE; }
        });
        if (y == Integer.MIN_VALUE) wet++; else ys.add(y);
      }
      if (ys.isEmpty() || wet * 10 > n) continue;
      Collections.sort(ys);
      int mid = ys.get(ys.size() / 2);
      long cost = wet * 12L + Math.abs(dx) / 4 + Math.abs(dz) / 4;
      for (int y : ys) cost += Math.abs(y - mid);
      if (cost >= bestCost) continue;
      if (used.stream().anyMatch(p -> p.getY() >= mid - 2 && p.getX() >= x0 && p.getX() < x0 + sx && p.getZ() >= z0 && p.getZ() < z0 + sz)) continue;
      bestCost = cost; best = new BlockPos(x0, mid, z0);
    }
    if (best == null) throw new IllegalArgumentException("no dry " + sx + "x" + sz + " spot free of chests within " + r + ", travel somewhere else");
    anchors.put("site", best); said.add("site " + World.rel(best) + " (saved as site)");
  }

  /** nearest flat, dry, clear spot */
  private void site(List<String> w, Layer l) {
    String[] size = w.get(1).split("x");
    int sx = Integer.parseInt(size[0]), sz = Integer.parseInt(size[1]), r = Math.min(64, w.size() > 2 ? Integer.parseInt(w.get(2)) : 24);
    if (w.contains("rough")) { rough(sx, sz, r, l); return; }
    BlockPos me = Mod.mc().player.blockPosition();
    Map<Long, Integer> heights = new HashMap<>();
    BiFunction<Integer, Integer, Integer> height = (x, z) -> heights.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> {
      BlockPos g;
      try { g = ground(x, z, l); } catch (IllegalArgumentException e) { return Integer.MIN_VALUE; }
      for (int up = 0; up < 5; up++) { BlockState s = l.read(g.above(up)); if (solid(s) || !s.getFluidState().isEmpty()) return Integer.MIN_VALUE; }
      return g.getY();
    });
    for (int d = 0; d <= r; d++) for (int dx = -d; dx <= d; dx++) for (int dz = -d; dz <= d; dz++) {
      if (Math.max(Math.abs(dx), Math.abs(dz)) != d) continue;
      int x0 = me.getX() + dx, z0 = me.getZ() + dz, y = height.apply(x0, z0);
      boolean flat = y != Integer.MIN_VALUE;
      for (int x = 0; flat && x < sx; x++) for (int z = 0; flat && z < sz; z++) flat = height.apply(x0 + x, z0 + z) == y;
      if (flat) { BlockPos at = new BlockPos(x0, y, z0); anchors.put("site", at); said.add("site " + World.rel(at) + " (saved as site)"); return; }
    }
    said.add("no flat " + w.get(1) + " spot within " + r);
  }
}
