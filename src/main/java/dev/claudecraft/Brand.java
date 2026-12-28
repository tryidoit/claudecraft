package dev.claudecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Makes every bundled part speak as ClaudeCraft. */
public final class Brand {
  public static String clean(String s) {
    return s.replaceAll("(?i)\\[?alto ?clef\\]?", "ClaudeCraft Tasks").replaceAll("(?i)\\[?union ?clef\\]?", "ClaudeCraft")
      .replaceAll("(?i)\\[?baritone\\]?", "ClaudeCraft Movement").replaceAll("(?i)\\[?tungsten\\]?", "ClaudeCraft Combat")
      .replaceAll("(?i)\\[?shredder\\]?", "ClaudeCraft Movement");
  }
  /** An existing settings file stops the movement engine announcing that it has none. */
  static void quietStartup() {
    try {
      Path f = FabricLoader.getInstance().getGameDir().resolve("baritone").resolve("settings.txt");
      if (!Files.exists(f)) { Files.createDirectories(f.getParent()); Files.writeString(f, ""); }
    } catch (Exception e) { e.printStackTrace(); }
  }
  private static boolean routed;
  static void route() {
    if (routed) return;
    routed = true;
    var s = baritone.api.BaritoneAPI.getSettings();
    s.chatControl.value = false; s.prefixControl.value = false; s.chatDebug.value = false; s.desktopNotifications.value = false;
    s.logger.value = c -> System.out.println("[ClaudeCraft Movement] " + clean(c.getString()));
  }
}
