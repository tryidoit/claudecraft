package dev.claudecraft;

import java.util.*;

/** The language of the do tool: parser and tick-driven interpreter. No Minecraft imports, so it can be tested alone. */
final class Script {
  /** A running command. tick() returns null while running, else the result: err... retries, err!... does not, =text is shown to the AI. */
  interface Op { String tick(); default void cancel() {} }

  interface Host {
    Op start(String command);
    double value(String name, String arg);
    /** the macro of this name as {params, body}, or null */
    default String[] macro(String name) { return null; }
    /** a standing rule that wants to run now, or null */
    default String pending() { return null; }
    /** false while a retry should wait, for example while fleeing */
    default boolean ready() { return true; }
    default long now() { return System.currentTimeMillis(); }
    default long timeout(String command) { return 600_000; }
  }

  static final class Node {
    final String kind, arg; final List<Node> body, other;
    Node(String kind, String arg, List<Node> body, List<Node> other) { this.kind = kind; this.arg = arg; this.body = body; this.other = other; }
    public String toString() { return kind + (arg.isEmpty() ? "" : " " + arg) + (body == null ? "" : body.toString()) + (other == null ? "" : " else " + other); }
  }

  // ---------- parser ----------

  private final String src; private int at;
  private Script(String src) { this.src = src; }

  static List<Node> parse(String src) {
    Script p = new Script(src);
    List<Node> out = p.statements();
    if (p.at < src.length()) throw new IllegalArgumentException("unmatched }");
    return out;
  }

  private List<Node> statements() {
    List<Node> out = new ArrayList<>();
    while (true) {
      while (at < src.length() && (src.charAt(at) == ';' || Character.isWhitespace(src.charAt(at)))) at++;
      if (at >= src.length() || src.charAt(at) == '}') return out;
      out.add(statement());
    }
  }

  private String head() {
    int from = at;
    while (at < src.length() && ";{}".indexOf(src.charAt(at)) < 0 && src.charAt(at) != 10) at++;
    return src.substring(from, at).trim();
  }

  /** the source between braces, without parsing it */
  private String raw() {
    if (at >= src.length() || src.charAt(at) != '{') throw new IllegalArgumentException("expected {");
    int depth = 0, from = at + 1;
    for (; at < src.length(); at++) {
      if (src.charAt(at) == '{') depth++;
      else if (src.charAt(at) == '}' && --depth == 0) return src.substring(from, at++).trim();
    }
    throw new IllegalArgumentException("missing }");
  }

  private List<Node> block() {
    if (at >= src.length() || src.charAt(at) != '{') throw new IllegalArgumentException("expected {");
    at++;
    List<Node> out = statements();
    if (at >= src.length()) throw new IllegalArgumentException("missing }");
    at++;
    return out;
  }

  private List<Node> elseBlock() {
    int back = at;
    while (at < src.length() && (src.charAt(at) == ';' || Character.isWhitespace(src.charAt(at)))) at++;
    if (src.startsWith("else", at)) {
      at += 4;
      while (at < src.length() && Character.isWhitespace(src.charAt(at))) at++;
      if (src.startsWith("if ", at)) return new ArrayList<>(List.of(statement()));
      return block();
    }
    at = back;
    return null;
  }

  private Node statement() {
    int from = at;
    String head = head();
    boolean braced = at < src.length() && src.charAt(at) == '{';
    String[] w = head.split(" +", 2);
    String kind = w[0], rest = w.length > 1 ? w[1].trim() : "";
    if (!braced) {
      if (head.isEmpty()) throw new IllegalArgumentException("unexpected text at " + src.substring(from));
      return new Node("cmd", head, null, null);
    }
    switch (kind) {
      case "edit" -> { String body = raw(); return new Node("cmd", "edit " + (rest.isEmpty() ? "" : rest + " ") + "{" + body + "}", null, null); }
      case "def", "rule" -> {
        if (rest.isEmpty()) throw new IllegalArgumentException(kind + " needs a name");
        String body = raw(); parse(body);
        return new Node(kind, rest + (char) 10 + body, null, null);
      }
      case "repeat" -> {
        if (rest.startsWith("until ")) { check(rest.substring(6)); return new Node("until", rest.substring(6).trim(), block(), null); }
        if (rest.isEmpty()) throw new IllegalArgumentException("repeat needs a count or until");
        return new Node("repeat", rest, block(), null);
      }
      case "until", "while" -> { check(rest); return new Node(kind, rest, block(), null); }
      case "if" -> { check(rest); List<Node> body = block(); return new Node("if", rest, body, elseBlock()); }
      case "try" -> { List<Node> body = block(); return new Node("try", "", body, elseBlock()); }
      case "timeout" -> { Double.parseDouble(rest); return new Node("timeout", rest, block(), null); }
      default -> throw new IllegalArgumentException("unknown block " + kind);
    }
  }

  // ---------- conditions ----------

  private static void check(String cond) { eval(cond, (n, a) -> 0); }

  interface Values { double of(String name, String arg); }

  /** terms joined by and / or, each [not] value [op value] */
  static boolean eval(String cond, Values v) {
    boolean any = false;
    for (String or : cond.split(" +or +")) {
      boolean all = true;
      for (String and : or.split(" +and +")) all &= term(and.trim(), v);
      any |= all;
    }
    return any;
  }

  private static boolean term(String t, Values v) {
    if (t.startsWith("not ")) return !term(t.substring(4).trim(), v);
    for (String op : new String[] {">=", "<=", "==", "!=", ">", "<", "="}) {
      int i = t.indexOf(op);
      if (i < 0) continue;
      double a = value(t.substring(0, i).trim(), v), b = value(t.substring(i + op.length()).trim(), v);
      return switch (op) { case ">=" -> a >= b; case "<=" -> a <= b; case "!=" -> a != b; case ">" -> a > b; case "<" -> a < b; default -> a == b; };
    }
    return value(t, v) != 0;
  }

  private static double value(String s, Values v) {
    if (s.isEmpty()) throw new IllegalArgumentException("empty condition");
    char c = s.charAt(0);
    if (Character.isDigit(c) || c == '-') return Double.parseDouble(s);
    int open = s.indexOf('(');
    if (open < 0) {
      if (s.indexOf(' ') >= 0) throw new IllegalArgumentException("bad condition " + s);
      return v.of(s, "");
    }
    if (!s.endsWith(")")) throw new IllegalArgumentException("bad condition " + s);
    return v.of(s.substring(0, open), s.substring(open + 1, s.length() - 1).trim());
  }

  // ---------- interpreter ----------

  private static final class Frame {
    final List<Node> body; final Node loop; int i, done, total; long until; Map<String, String> saved; boolean rule; double base, goal;
    Frame(List<Node> body, Node loop) { this.body = body; this.loop = loop; }
  }

  static final class Run {
    private final Host host;
    private final Deque<Frame> stack = new ArrayDeque<>();
    private final Map<String, String> vars = new HashMap<>();
    final StringBuilder said = new StringBuilder();
    /** set while a command is started again after a recovery walk, so it goes on counting instead of starting over */
    static boolean resuming;
    private Op op; private String command = ""; private long opStart, loopStart; private int tries, idleLoops;
    int steps, failures;

    Run(String src, Host host) { this.host = host; stack.push(new Frame(parse(src), null)); }

    String command() { return command; }

    /** ,progress of the innermost counted loop as {done, total, seconds left}, or null */
    long[] progress() {
      for (Frame f : stack) {
        if (f.total > 0) {
          long eta = f.done > 0 ? (host.now() - f.until) / f.done * (f.total - f.done) / 1000 : -1;
          return new long[] {f.done, f.total, eta};
        }
        if (f.goal > 0) {
          String lhs = f.loop.arg.substring(0, f.loop.arg.indexOf(">=")).trim();
          int open = lhs.indexOf('(');
          double cur = open < 0 ? host.value(lhs, "") : host.value(lhs.substring(0, open), lhs.substring(open + 1, lhs.length() - 1).trim());
          long eta = cur > f.base ? (long) ((host.now() - f.until) / (cur - f.base) * Math.max(0, f.goal - cur) / 1000) : -1;
          return new long[] {(long) cur, (long) f.goal, eta};
        }
      }
      return null;
    }

    void cancel() { if (op != null) op.cancel(); op = null; stack.clear(); }

    /** ends the current command as failed, for a watchdog outside */
    void fail(String why) { if (op != null) { op.cancel(); op = () -> why; } }

    /** runs fix in place of the current command, then starts that command again */
    /** time spent held for survival does not count against the command */
    void shift(long ms) { opStart += ms; loopStart += ms; }
    void interrupt(Op fix) {
      if (op == null) { fix.cancel(); return; }
      op.cancel(); String cmd = command;
      op = new Op() {
        Op inner;
        public String tick() {
          if (inner == null) { if (fix.tick() == null || !host.ready()) return null; resuming = true; try { inner = host.start(cmd); } finally { resuming = false; } }
          return inner.tick();
        }
        public void cancel() { if (inner != null) inner.cancel(); else fix.cancel(); }
      };
      opStart = host.now();
    }
    private String fill(String s) {
      if (s.indexOf('$') < 0) return s;
      var names = new ArrayList<>(vars.keySet()); names.sort(Comparator.comparingInt(String::length).reversed());
      for (String k : names) s = s.replace("$" + k, vars.get(k));
      return s;
    }

    private boolean test(String cond) {
      return eval(fill(cond), (n, a) -> vars.containsKey(n) ? Double.parseDouble(vars.get(n)) : host.value(n, a));
    }

    /** null while running, else one line: ok... or err... */
    String step() {
      for (int hops = 0; hops < 64; hops++) {
        long now = host.now();
        for (Frame f : stack) if (f.loop != null && f.loop.kind.equals("timeout") && now > f.until) {
          if (op != null) op.cancel(); op = null;
          while (stack.peek() != f) stack.pop();
          stack.pop();
          String r = unwind("timed out after " + f.loop.arg + "s"); if (r != null) return r;
          break;
        }
        if (op != null) {
          String r = op.tick();
          if (r == null && now - opStart > host.timeout(command)) { op.cancel(); r = "err timed out"; }
          if (r == null) return null;
          op = null;
          if (r.startsWith("err")) {
            failures++;
            boolean fatal = r.startsWith("err!");
            if (lastFail != 0 && host.now() - lastFail > 600_000) tries = 0; // measured between failures, or a stuck command retries for ever
            lastFail = host.now(); // ten minutes of work is not the same failure again
            boolean resume = r.contains("time limit") && now - opStart < host.timeout(command);
            if (!fatal && (resume || tries < 2)) { if (!resume) tries++; if (!begin(command, false)) return null; continue; }
            String end = unwind(r.substring(r.startsWith("err!") ? 4 : 3).trim()); if (end != null) return end;
          } else {
            steps++;
            if (r.startsWith("=")) say(r.substring(1));
          }
          continue;
        }
        if (stack.isEmpty()) return "ok " + steps + (steps == 1 ? " step" : " steps");
        Frame f = stack.peek();
        if (f.i >= f.body.size()) {
          if (again(f)) continue;
          if (stack.isEmpty() || stack.peek() != f) continue;
          String end = unwind("loop ran " + f.done + " times and " + f.loop.arg + " is still " + (f.loop.kind.equals("while") ? "true" : "false")); if (end != null) return end;
          continue;
        }
        Node n = f.body.get(f.i);
        if (n.kind.equals("cmd") && stack.stream().noneMatch(x -> x.rule)) {
          String rule = host.pending();
          if (rule != null) { Frame r = new Frame(parse(rule), null); r.rule = true; stack.push(r); continue; }
        }
        f.i++;
        try {
          String end = enter(n);
          if (end != null) return end;
        } catch (RuntimeException e) {
          String end = unwind(e.getMessage()); if (end != null) return end;
        }
        if (op != null) return null;
      }
      return null;
    }

    private void say(String s) { if (said.length() < 1500) said.append(said.length() == 0 ? "" : "; ").append(s); }

    private long lastFail;

    private boolean begin(String cmd, boolean fresh) {
      if (fresh) { tries = 0; lastFail = 0; }
      command = cmd;
      if (!fresh && !host.ready()) { op = new Op() { Op inner; public String tick() { if (inner == null) { if (!host.ready()) return null; resuming = true; try { inner = host.start(cmd); } finally { resuming = false; } } return inner.tick(); } public void cancel() { if (inner != null) inner.cancel(); } }; opStart = host.now(); return false; }
      if (fresh) opStart = host.now();
      idleLoops = 0;
      resuming = !fresh; try { op = host.start(cmd); } finally { resuming = false; }
      return true;
    }

    /** true if the frame goes round again or was left; false if a loop gave up */
    private boolean again(Frame f) {
      Node l = f.loop;
      boolean more = false;
      if (l != null) switch (l.kind) {
        case "repeat" -> { f.done++; more = f.done < f.total; }
        case "until" -> { f.done++; more = !test(l.arg); }
        case "while" -> { f.done++; more = test(l.arg); }
        default -> { }
      }
      if (more) {
        if (f.done >= 100_000 || ++idleLoops > 200) return false;
        f.i = 0; return true;
      }
      stack.pop();
      if (f.saved != null) { vars.clear(); vars.putAll(f.saved); }
      return true;
    }

    private String enter(Node n) {
      switch (n.kind) {
        case "cmd" -> {
          String cmd = fill(n.arg);
          String[] w = cmd.split(" +");
          if (w[0].equals("set") && w.length == 3) { vars.put(w[1], w[2]); return null; }
          if (w[0].equals("stop")) { stack.clear(); return null; }
          if (w[0].equals("fail")) return unwind(cmd.length() > 5 ? cmd.substring(5) : "failed on request");
          String[] m = host.macro(w[0]);
          if (m != null) {
            if (stack.size() > 16) throw new IllegalStateException("macros nested too deep");
            Frame f = new Frame(parse(m[1]), null);
            f.saved = new HashMap<>(vars);
            String[] params = m[0].isBlank() ? new String[0] : m[0].trim().split(" +");
            for (int k = 0; k < params.length; k++) {
              String[] p = params[k].split("=", 2);
              String given = null;
              for (int a = 1; a < w.length; a++) if (w[a].startsWith(p[0] + "=")) given = w[a].substring(p[0].length() + 1);
              if (given == null && k + 1 < w.length && w[k + 1].indexOf('=') < 0) given = w[k + 1];
              if (given == null && p.length > 1) given = p[1];
              if (given == null) throw new IllegalArgumentException(w[0] + " needs " + p[0]);
              vars.put(p[0], given);
            }
            stack.push(f); return null;
          }
          begin(cmd, true);
        }
        case "repeat" -> {
          int times = Integer.parseInt(fill(n.arg).trim());
          if (times > 0) { Frame f = new Frame(n.body, n); f.total = Math.min(times, 100_000); f.until = host.now(); stack.push(f); }
        }
        case "until" -> {
          if (!test(n.arg)) {
            Frame f = new Frame(n.body, n);
            int i = n.arg.indexOf(">=");
            if (i > 0 && !n.arg.contains(" and ") && !n.arg.contains(" or ")) try {
              String lhs = n.arg.substring(0, i).trim();
              int open = lhs.indexOf('(');
              f.base = open < 0 ? host.value(lhs, "") : host.value(lhs.substring(0, open), lhs.substring(open + 1, lhs.length() - 1).trim());
              f.goal = Double.parseDouble(n.arg.substring(i + 2).trim()); f.until = host.now();
            } catch (RuntimeException ignored) { f.goal = 0; }
            stack.push(f);
          }
        }
        case "while" -> { if (test(n.arg)) stack.push(new Frame(n.body, n)); }
        case "if" -> { if (test(n.arg)) stack.push(new Frame(n.body, null)); else if (n.other != null) stack.push(new Frame(n.other, null)); }
        case "try" -> stack.push(new Frame(n.body, n));
        case "timeout" -> { Frame f = new Frame(n.body, n); f.until = host.now() + (long) (Double.parseDouble(n.arg) * 1000); stack.push(f); }
        default -> begin(n.kind + " " + n.arg, true);
      }
      return null;
    }

    /** a failure climbs to the nearest try; without one the whole program ends */
    private String unwind(String why) {
      while (!stack.isEmpty()) {
        Frame f = stack.pop();
        if (f.saved != null) { vars.clear(); vars.putAll(f.saved); }
        if (f.loop != null && f.loop.kind.equals("try")) {
          if (f.loop.other != null) stack.push(new Frame(f.loop.other, null));
          return null;
        }
        if (f.rule) { say("rule failed: " + why); return null; }
      }
      String c = command.length() > 60 ? command.substring(0, 60) + ".." : command;
      return "err after " + steps + " steps, at " + c + ": " + why;
    }
  }
}
