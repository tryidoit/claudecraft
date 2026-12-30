package dev.claudecraft;

import com.google.gson.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;

/** Everything about hooking an AI app up to the game. */
final class Setup {
  static final String OS = System.getProperty("os.name").toLowerCase();
  static boolean win() { return OS.contains("win"); }
  static Path bridge() { return Mod.HOME.resolve("bridge.jar"); }

  /** copies the bridge out of the game, so the path stays valid whichever launcher or instance is used */
  static void prepare() throws Exception {
    Files.createDirectories(Mod.HOME);
    copy(FabricLoader.getInstance().getModContainer("claudecraft").orElseThrow().getOrigin().getPaths().get(0), bridge());
    copy(Path.of(Gson.class.getProtectionDomain().getCodeSource().getLocation().toURI()), Mod.HOME.resolve("gson.jar"));
  }
  /** an updated mod must not leave an older bridge behind: it offers tools the mod no longer has */
  static void refresh() {
    try {
      Path jar = FabricLoader.getInstance().getModContainer("claudecraft").orElseThrow().getOrigin().getPaths().get(0);
      if (Files.exists(bridge()) && Files.isRegularFile(jar) && Files.mismatch(jar, bridge()) >= 0) prepare();
    } catch (Exception e) { e.printStackTrace(); }
  }
  private static void copy(Path from, Path to) throws Exception {
    try { Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING); }
    catch (java.io.IOException e) { if (!Files.exists(to)) throw e; } // Windows locks a jar in use; the old copy still works
  }

  static String java() { return Path.of(System.getProperty("java.home"), "bin", win() ? "java.exe" : "java").toString(); }
  static List<String> args() {
    return List.of("-cp", bridge() + File.pathSeparator + Mod.HOME.resolve("gson.jar"), "dev.claudecraft.Bridge", Mod.HOME.resolve("conn.json").toString());
  }
  static JsonObject server() {
    JsonObject s = new JsonObject(); s.addProperty("command", java());
    JsonArray a = new JsonArray(); args().forEach(a::add); s.add("args", a);
    return s;
  }

  /** Claude Desktop config files on this machine (Windows can have a second, Store-app one) */
  static List<Path> configs() throws Exception {
    Path user = Path.of(System.getProperty("user.home"));
    String name = "claude_desktop_config.json";
    List<Path> l = new ArrayList<>();
    if (OS.contains("mac")) l.add(user.resolve("Library/Application Support/Claude").resolve(name));
    else if (win()) {
      l.add(Path.of(System.getenv("APPDATA"), "Claude", name));
      Path packages = Path.of(System.getenv("LOCALAPPDATA"), "Packages");
      if (Files.isDirectory(packages)) try (var dirs = Files.newDirectoryStream(packages, "Claude_*")) {
        for (Path p : dirs) l.add(p.resolve("LocalCache/Roaming/Claude").resolve(name));
      }
    } else l.add(user.resolve(".config/Claude").resolve(name));
    return l;
  }

  /** Adds this mod to Claude Desktop, keeping everything already there. */
  static String connectDesktop() {
    try {
      prepare();
      for (Path file : configs()) {
        Files.createDirectories(file.getParent());
        JsonObject root = new JsonObject();
        if (Files.exists(file) && !Files.readString(file).isBlank()) {
          root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
          Files.copy(file, file.resolveSibling("claude_desktop_config.backup.json"), StandardCopyOption.REPLACE_EXISTING);
        }
        if (!root.has("mcpServers")) root.add("mcpServers", new JsonObject());
        root.getAsJsonObject("mcpServers").add("minecraft", server());
        Files.writeString(file, Mod.GSON.toJson(root));
      }
      return "Done. Fully quit and reopen Claude Desktop.";
    } catch (Exception e) { e.printStackTrace(); return "Failed (use manual steps): " + e.getClass().getSimpleName(); }
  }

  private static String snippet() {
    JsonObject servers = new JsonObject(); servers.add("minecraft", server());
    JsonObject root = new JsonObject(); root.add("mcpServers", servers);
    return Mod.GSON.toJson(root);
  }
  private static String q(String s) { return '"' + s + '"'; }
  private static String cli() {
    StringBuilder b = new StringBuilder("claude mcp add --scope user minecraft -- ").append(q(java()));
    for (String a : args()) b.append(' ').append(q(a));
    return b.toString();
  }
  private static String configList() throws Exception {
    StringBuilder b = new StringBuilder();
    for (Path p : configs()) b.append("  ").append(p).append(Mod.NL);
    return b.toString();
  }

  static String manual() {
    try {
      prepare();
      return String.join(Mod.NL,
        "ClaudeCraft manual setup",
        "",
        "Claude Desktop: Settings > Developer > Edit Config, or open:",
        configList() + "Merge this into the file (keep any servers already there):",
        snippet(),
        "Then fully quit and reopen Claude Desktop.",
        "",
        "Claude Code instead:",
        cli(),
        "",
        "Any other MCP app: add a stdio server with the command and args above.",
        "Keep Minecraft open in a world while you use it.");
    } catch (Exception e) { e.printStackTrace(); return "Setup failed: " + e; }
  }

  static String aiPrompt() {
    return String.join(Mod.NL,
      "Set up the ClaudeCraft MCP server (lets an AI play my running Minecraft) on this computer. You have terminal or computer access, so do it yourself.",
      "1. Find the MCP config of the app I use you in. For Claude Desktop it is one of the files listed below; for Claude Code run the claude mcp add command below.",
      "2. Back the config up, then merge in the server entry. Do not remove or change anything else. Check the result is valid JSON.",
      "3. Check that the java path and both jar files exist.",
      "4. Tell me to fully quit and reopen the app. If you are running inside that app, do not quit it yourself.",
      "5. After the restart, with Minecraft open in a world, call the minecraft status tool to confirm it works.",
      "",
      manual());
  }
}
