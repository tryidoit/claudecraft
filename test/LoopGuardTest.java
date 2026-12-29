package dev.claudecraft;

public class LoopGuardTest {
  static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
  public static void main(String[] args) {
    var g = new LoopGuard();
    // pacing between two cells escalates 1, 2, 3, 4
    int next = 1;
    for (int s = 0; s < 400 && next <= 4; s++) {
      int l = g.sample(s * 1000L, s % 2, false, false);
      if (l != 0) { check(l == next, "level " + l); next++; }
    }
    check(next == 5, "escalation stopped at " + next);
    var w = new LoopGuard();
    for (int s = 0; s < 1000; s++) check(w.sample(s * 1000L, 1, false, true) == 0, "waiting");
    var m = new LoopGuard();
    for (int s = 0; s < 1000; s++) check(m.sample(s * 1000L, 1, s % 30 == 0, false) == 0, "long mining");
    var t = new LoopGuard();
    for (int s = 0; s < 1000; s++) check(t.sample(s * 1000L, s, false, false) == 0, "travel");
    var a = new LoopGuard();
    check(a.abandonedBreak(0, 7) == 0 && a.abandonedBreak(1, 7) == 0 && a.abandonedBreak(2, 7) == 1, "abandoned");
    System.out.println("LoopGuard ok");
  }
}
