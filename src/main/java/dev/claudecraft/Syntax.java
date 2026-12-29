package dev.claudecraft;

import java.util.*;

/** Text handling for edit scripts, with no game imports so it can be tested. */
final class Syntax {
  /** split on any of the separators, ignoring those inside brackets */
  static List<String> split(String s, String separators) {
    List<String> out = new ArrayList<>();
    int depth = 0, from = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if ("([{".indexOf(c) >= 0) depth++;
      else if (")]}".indexOf(c) >= 0) { if (--depth < 0) throw new IllegalArgumentException("unbalanced brackets"); }
      else if (depth == 0 && separators.indexOf(c) >= 0) { out.add(s.substring(from, i)); from = i + 1; }
    }
    if (depth != 0) throw new IllegalArgumentException("unbalanced brackets");
    out.add(s.substring(from));
    out.replaceAll(String::trim);
    out.removeIf(String::isEmpty);
    return out;
  }

  static List<String> statements(String s) { return split(s, ";" + (char) 10); }
  static List<String> words(String s) { return split(s, " " + (char) 9 + (char) 13 + (char) 10); }
  static String inner(String block) { String b = block.trim(); return b.startsWith("{") && b.endsWith("}") ? b.substring(1, b.length() - 1) : b; }

  /** whole-number arithmetic with + - * / ( ) and $variables */
  static int eval(String text, Map<String, Integer> vars) {
    var p = new Object() {
      int i;
      int sum() { int v = product(); while (i < text.length() && (text.charAt(i) == '+' || text.charAt(i) == '-')) v = text.charAt(i++) == '+' ? v + product() : v - product(); return v; }
      int product() { int v = atom(); while (i < text.length() && (text.charAt(i) == '*' || text.charAt(i) == '/')) v = text.charAt(i++) == '*' ? v * atom() : v / atom(); return v; }
      int atom() {
        if (i >= text.length()) throw new IllegalArgumentException("bad number " + text);
        char c = text.charAt(i);
        if (c == '-') { i++; return -atom(); }
        if (c == '+') { i++; return atom(); }
        if (c == '(') { i++; int v = sum(); i++; return v; }
        int from = i;
        if (c == '$') {
          i++;
          while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_')) i++;
          Integer v = vars.get(text.substring(from + 1, i));
          if (v == null) throw new IllegalArgumentException("unknown variable " + text.substring(from, i));
          return v;
        }
        while (i < text.length() && Character.isDigit(text.charAt(i))) i++;
        if (i == from) throw new IllegalArgumentException("bad number " + text);
        return Integer.parseInt(text.substring(from, i));
      }
    };
    int v = p.sum();
    if (p.i != text.length()) throw new IllegalArgumentException("bad number " + text);
    return v;
  }

  /** stone*3,andesite -> block names with weights */
  static Map<String, Integer> mix(String spec) {
    Map<String, Integer> m = new LinkedHashMap<>();
    for (String part : split(spec, ",")) {
      int star = part.lastIndexOf('*');
      m.merge(star < 0 ? part : part.substring(0, star), star < 0 ? 1 : Integer.parseInt(part.substring(star + 1)), Integer::sum);
    }
    return m;
  }
}
