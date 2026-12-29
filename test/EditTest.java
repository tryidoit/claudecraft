package dev.claudecraft;

import dev.claudecraft.Shapes.V;
import java.util.*;

public class EditTest {
  static int n;
  static void eq(Object got, Object want, String what) { n++; if (!Objects.equals(got, want)) throw new AssertionError(what + ": got " + got + " want " + want); }
  static void fails(Runnable r, String what) { n++; try { r.run(); } catch (IllegalArgumentException e) { return; } throw new AssertionError(what + " should fail"); }

  public static void main(String[] args) {
    V o = new V(0, 0, 0);
    eq(Shapes.box(o, new V(2, 2, 2)).size(), 27, "box");
    eq(Shapes.shell(Shapes.box(o, new V(2, 2, 2))).size(), 26, "hollow box");
    eq(Shapes.walls(o, new V(4, 2, 4)).size(), 48, "walls");
    eq(Shapes.line(o, new V(5, 2, 0)).size(), 6, "line");
    eq(Shapes.disc(o, 1).size(), 9, "disc");
    eq(Shapes.circle(o, 1).size(), 8, "circle");
    eq(Shapes.cylinder(o, 1, 3).size(), 27, "cylinder");
    eq(Shapes.cone(o, 2, 3).containsKey(new V(0, 2, 0)), true, "cone tip");
    eq(Shapes.pyramid(o, 2).size(), 35, "pyramid");
    eq(Shapes.ellipsoid(o, 2, 2, 2).containsKey(new V(2, 0, 0)), true, "sphere edge");
    eq(Shapes.ellipsoid(o, 2, 2, 2).containsKey(new V(2, 2, 2)), false, "sphere corner");
    eq(Shapes.dome(o, 3).keySet().stream().allMatch(v -> v.y() >= 0), true, "dome");
    eq(Shapes.torus(o, 4, 1).containsKey(o), false, "torus hole");
    eq(Shapes.arch(o, new V(8, 0, 0), 4).containsKey(new V(4, 4, 0)), true, "arch top");
    eq(Shapes.stairs(o, 3, "east").get(new V(2, 2, 0)), "east", "stairs");
    eq(Shapes.roof(o, new V(6, 0, 4)).size(), 35, "roof size");
    eq(Shapes.roof(o, new V(6, 0, 4)).get(new V(0, 0, 0)), "south", "roof facing");
    eq(Shapes.curve(o, new V(5, 0, 5), new V(10, 0, 0)).containsKey(new V(10, 0, 0)), true, "curve end");
    eq(Shapes.spiral(o, 3, 5).containsKey(new V(0, 4, 0)), true, "spiral");
    fails(() -> Shapes.box(o, new V(100, 100, 100)), "huge box");
    eq(Syntax.statements("a; b {c; d}; e").size(), 3, "statements");
    eq(Syntax.words("box 1,2,3 mix(a, b) x[y=z] {p q}").size(), 5, "words");
    eq(Syntax.eval("$r*2+(1-4)/3", Map.of("r", 5)), 9, "eval");
    eq(Syntax.mix("stone*3,andesite"), Map.of("stone", 3, "andesite", 1), "mix");
    eq(Syntax.inner(" { x } "), " x ", "inner");
    fails(() -> Syntax.statements("a {"), "open brace");
    fails(() -> Syntax.eval("$nope", Map.of()), "unknown variable");
    int chars = Tools.HELP.length() + Tools.list().length();
    System.out.println("tool definitions plus instructions: " + chars + " chars, about " + chars / 4 + " tokens");
    eq(chars / 4 < 2000, true, "definitions under 2000 tokens");
    eq(Shapes.NAMES.contains("hollow") || Shapes.NAMES.contains("disc"), false, "redundant shapes gone");
    System.out.println(n + " checks passed");
  }
}
