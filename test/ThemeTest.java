package dev.claudecraft;

import java.util.*;

/** Plays every themed template into an empty flat world: it must parse, stay in the yard and never place a block in mid air. */
public class ThemeTest {
  static Shapes.V at(String s) {
    String[] a = s.substring(5).split(",");
    return new Shapes.V(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]));
  }

  static void run(List<String> statements, Map<Shapes.V, String> cells, int dx, int dz) {
    for (String st : statements) {
      List<String> w = Syntax.words(st);
      switch (w.get(0)) {
        case "box", "walls" -> {
          var shape = w.get(0).equals("box") ? Shapes.box(at(w.get(1)), at(w.get(2))) : Shapes.walls(at(w.get(1)), at(w.get(2)));
          for (var v : shape.keySet()) cells.put(v.add(dx, 0, dz), w.get(3));
        }
        case "set" -> cells.put(at(w.get(1)).add(dx, 0, dz), w.get(2));
        case "repeat" -> {
          String[] d = w.get(2).split(",");
          for (int i = 0; i < Integer.parseInt(w.get(1)); i++) run(Syntax.statements(Syntax.inner(w.get(3))), cells, Integer.parseInt(d[0]) * i, Integer.parseInt(d[2]) * i);
        }
        default -> throw new AssertionError("template uses an untested word: " + st);
      }
    }
  }

  static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

  public static void main(String[] args) {
    int total = 0;
    for (String theme : Theme.names().split(", ")) for (boolean huge : new boolean[] {false, true}) {
      int max = huge ? 54 : 40;
      Map<Shapes.V, String> world = new HashMap<>();
      for (var stage : Theme.stages(theme, Theme.wood(theme), huge)) {
        Script.parse(stage.program());
        check(!stage.program().contains("W_"), "wood not filled in: " + stage.name());
        if (!stage.program().startsWith("edit replace")) continue;
        Map<Shapes.V, String> cells = new LinkedHashMap<>();
        run(Syntax.statements(Syntax.inner(stage.program().substring(stage.program().indexOf('{')))), cells, 0, 0);
        check(!cells.isEmpty() && cells.size() < Shapes.LIMIT, "size of " + stage.name());
        for (var v : cells.keySet()) check(v.x() >= 0 && v.x() <= max && v.z() >= 0 && v.z() <= max, stage.name() + " leaves the yard at " + v);
        cells.forEach((v, b) -> { if (b.equals("air")) world.remove(v); else world.put(v, b); });
        // every block must be reachable from the ground through touching faces
        Set<Shapes.V> held = new HashSet<>();
        Deque<Shapes.V> todo = new ArrayDeque<>();
        for (var v : world.keySet()) if (v.y() <= 0) { held.add(v); todo.add(v); }
        while (!todo.isEmpty()) {
          var v = todo.poll();
          for (var n : new Shapes.V[] {v.add(1, 0, 0), v.add(-1, 0, 0), v.add(0, 1, 0), v.add(0, -1, 0), v.add(0, 0, 1), v.add(0, 0, -1)})
            if (world.containsKey(n) && held.add(n)) todo.add(n);
        }
        for (var v : world.keySet()) check(held.contains(v), theme + " " + stage.name() + " floats at " + v + " " + world.get(v));
        // torches, doors and beds need something under them
        world.forEach((v, b) -> { if (v.y() > 0 && (b.equals("torch") || b.endsWith("_door") || b.endsWith("_bed"))) check(world.containsKey(v.add(0, -1, 0)), theme + " nothing under " + b + " at " + v); });
      }
      check(world.values().stream().filter("chest"::equals).count() >= 10, "storage");
      total = Math.max(total, world.size());
    }
    System.out.println("theme templates ok, largest " + total + " blocks");
  }
}
