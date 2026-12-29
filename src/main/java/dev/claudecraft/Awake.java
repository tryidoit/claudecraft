package dev.claudecraft;

/** Keeps a Mac from idle sleeping while work is running, so overnight jobs finish. */
final class Awake {
  private static Process held;

  static void set(boolean on) {
    if (!System.getProperty("os.name", "").startsWith("Mac")) return;
    try {
      if (on && (held == null || !held.isAlive())) held = new ProcessBuilder("/usr/bin/caffeinate", "-i", "-w", "" + ProcessHandle.current().pid()).start();
      else if (!on && held != null) { held.destroy(); held = null; }
    } catch (java.io.IOException e) { e.printStackTrace(); }
  }
}
