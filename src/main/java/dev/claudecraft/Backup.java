package dev.claudecraft;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.*;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** World copies made before the AI acts, and the inventory and position held during a creative build. */
final class Backup {
  static final Path ROOT = FabricLoader.getInstance().getGameDir().resolve("claudecraft-backups");
  private static final long IDLE = 10 * 60_000;
  private static final int KEEP = 5;
  private static String lastWorld;
  private static long lastUse;
  private static boolean saving;
  private static final List<Consumer<String>> queue = new ArrayList<>();

  static String world() {
    return Minecraft.getInstance().getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
  }

  /** memory, project and the rest are filed by folder name: a new world in a reused folder must not inherit them */
  static void claim() {
    if (!Minecraft.getInstance().hasSingleplayerServer()) return;
    try {
      Path mark = Minecraft.getInstance().getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("claudecraft-id");
      if (!java.nio.file.Files.exists(mark)) java.nio.file.Files.writeString(mark, java.util.UUID.randomUUID().toString().substring(0, 8));
      String id = java.nio.file.Files.readString(mark).trim();
      Path mem = Mod.memFile(), dir = mem.getParent();
      String base = mem.getFileName().toString().replace(".json", "");
      Path known = dir.resolve(base + ".id");
      java.nio.file.Files.createDirectories(dir);
      if (java.nio.file.Files.exists(known)) {
        String old = java.nio.file.Files.readString(known).trim();
        if (old.equals(id)) return;
        List<Path> mine;
        try (var s = java.nio.file.Files.list(dir)) {
          mine = s.filter(p -> { String n = p.getFileName().toString(); return n.startsWith(base + ".plan-") || List.of(".json", ".project.json", ".stock.json", ".origin").stream().anyMatch(x -> n.equals(base + x)); }).toList();
        }
        for (Path p : mine) java.nio.file.Files.move(p, dir.resolve(base + "~" + old + p.getFileName().toString().substring(base.length())), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Project.forget();
      }
      java.nio.file.Files.writeString(known, id);  // a world seen for the first time keeps what is filed
    } catch (Exception e) { e.printStackTrace(); }
  }

  /** True when the AI is taking over and there is no fresh copy yet. */
  static boolean needed() {
    if (!Minecraft.getInstance().hasSingleplayerServer()) return false;
    // a project waiting to retry is still the same session, or each retry would rotate out the copy from before it
    if (Auto.active() || (world().equals(lastWorld) && (System.currentTimeMillis() - lastUse < IDLE || Project.running()))) { touch(); return false; }
    return true;
  }

  static void touch() { lastUse = System.currentTimeMillis(); }
  static void forget() { lastWorld = null; }

  /** Saves the open world, copies it, then calls done with null, or with what went wrong. */
  static void make(Consumer<String> done) {
    queue.add(done);
    if (saving) return;
    saving = true;
    var mc = Minecraft.getInstance();
    var server = mc.getSingleplayerServer();
    String name = world();
    Mod.say("Saving a backup of your world before the AI takes over...");
    server.execute(() -> {
      String error = null;
      Path dir = ROOT.resolve(name).resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")));
      try {
        server.saveEverything(true, true, true);
        Path from = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        if (size(from) + (500L << 20) > Files.getFileStore(dir).getUsableSpace()) throw new IOException("not enough disk space");
        copy(from, dir.resolve("world"));
        Files.createFile(dir.resolve("complete"));
        try { prune(name); } catch (Exception e) { e.printStackTrace(); }  // a failed tidy-up must not delete the new backup
      } catch (Exception e) {
        e.printStackTrace();
        error = String.valueOf(e.getMessage());
        try { delete(dir); } catch (IOException ignored) { }
      }
      String result = error;
      mc.execute(() -> {
        saving = false;
        if (result == null) { lastWorld = name; touch(); Mod.say("Backup saved. Revert any time: Options > ClaudeCraft > World backups."); }
        else Mod.say("Backup failed, so the AI will not act: " + result);
        var waiting = new ArrayList<>(queue); queue.clear();
        waiting.forEach(c -> c.accept(result));
      });
    });
  }

  /** Finished backups, newest first. */
  static List<Path> list() {
    List<Path> out = new ArrayList<>();
    try (Stream<Path> worlds = Files.list(ROOT)) {
      for (Path w : worlds.filter(Files::isDirectory).toList())
        try (Stream<Path> b = Files.list(w)) { b.filter(p -> Files.exists(p.resolve("complete"))).forEach(out::add); }
    } catch (IOException ignored) { }
    out.sort(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed());
    return out;
  }

  /** Keeps the newest backups and, counted separately, the newest (undo) copies of one world. */
  private static void prune(String name) throws IOException {
    int auto = 0, undo = 0;
    for (Path p : list()) {
      if (!p.getParent().getFileName().toString().equals(name)) continue;
      if ((p.getFileName().toString().endsWith("_before-revert") ? ++undo : ++auto) <= KEEP) continue;
      Files.delete(p.resolve("complete"));  // first, so a half-deleted copy is never offered
      delete(p);
    }
  }

  /** Puts a backup back. The world must be closed. The current state is kept as a backup too. */
  static String revert(Path backup) {
    var mc = Minecraft.getInstance();
    if (mc.hasSingleplayerServer()) return "Leave the world first.";
    String name = backup.getParent().getFileName().toString();
    Path live = mc.getLevelSource().getBaseDir().resolve(name);
    Path aside = backup.getParent().resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + "_before-revert");
    boolean moved = false, existed = Files.exists(live);
    try {
      if (existed) {
        Files.createDirectories(aside);
        Files.move(live, aside.resolve("world"));
        moved = true;
        Files.createFile(aside.resolve("complete"));
      }
      copy(backup.resolve("world"), live);
      forget();
      Files.deleteIfExists(backup.getParent().resolve("pending-inventory.txt"));
      try { prune(name); } catch (IOException e) { e.printStackTrace(); }  // after the copy: the source may be the oldest one
      return "Reverted " + name;
    } catch (Exception e) {
      e.printStackTrace();
      try { if (moved) { delete(live); Files.move(aside.resolve("world"), live); delete(aside); } else if (!existed) delete(live); } catch (IOException again) { again.printStackTrace(); return "Failed. Your world is safe in " + aside; }
      return "Failed, nothing changed: " + e.getMessage();
    }
  }

  /** Takes only the inventory from a backup and gives it to the player in the open world. */
  static String revertInventory(Path backup) {
    var mc = Minecraft.getInstance();
    if (!mc.hasSingleplayerServer() || !world().equals(backup.getParent().getFileName().toString())) return "Open that world first.";
    var server = mc.getSingleplayerServer();
    var id = mc.player.getUUID();
    server.execute(() -> {
      var player = server.getPlayerList().getPlayer(id);
      try {
        Path data = backup.resolve("world").resolve(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().relativize(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).toAbsolutePath().normalize())).resolve(id + ".dat");
        CompoundTag tag = NbtIo.readCompressed(data, NbtAccounter.unlimitedHeap());
        var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var saved = net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, server.registryAccess(), tag);
        if (!Inventories.keep(player)) throw new java.io.IOException("could not back up the current inventory first");
        player.getInventory().load(saved.listOrEmpty("Inventory", net.minecraft.world.ItemStackWithSlot.CODEC));
        java.util.Optional.of(saved.read("equipment", net.minecraft.world.entity.EntityEquipment.CODEC).orElseGet(net.minecraft.world.entity.EntityEquipment::new)).ifPresent(q -> {
          for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) if (slot != net.minecraft.world.entity.EquipmentSlot.MAINHAND) player.setItemSlot(slot, q.get(slot));
        });
        player.inventoryMenu.broadcastFullState();
        mc.execute(() -> Mod.say("Inventory reverted."));
      } catch (Exception e) {
        e.printStackTrace();
        mc.execute(() -> Mod.say("Could not revert the inventory: " + e.getMessage()));
      }
    });
    return "Reverting inventory...";
  }

  private static List<ItemStack> held;
  private static Vec3 at;
  private static int slot, wait;
  private static boolean flying;
  private static String before;

  /** Notes the inventory (and for builds, the position) before creative work. An unfinished note is kept. */
  static void hold(boolean position) {
    wait = 0;
    var mc = Minecraft.getInstance();
    var p = mc.player;
    if (held != null && !p.getAbilities().instabuild) { release(); return; }
    if (held != null) { at = !position ? null : at != null ? at : p.position(); return; }
    if (!mc.hasSingleplayerServer() || !p.getAbilities().instabuild) return;
    held = new ArrayList<>();
    for (int i = 0; i < p.getInventory().getContainerSize(); i++) held.add(p.getInventory().getItem(i).copy());
    at = position ? p.position() : null; slot = p.getInventory().getSelectedSlot(); flying = p.getAbilities().flying;
    before = Inventories.save(held);
    if (before != null) Inventories.begin(before);
  }

  /** Leaving a world: drop the memory. The saved copy is offered on the next join. */
  static void leave() { held = null; wait = 0; }

  /** Finishes shortly, after the last creative packets have landed. */
  static void releaseSoon() { if (held != null) wait = 10; }

  /** Ends the job: returns a creative builder to where they stood, and offers the old inventory in chat. */
  static void release() {
    wait = 0;
    var mc = Minecraft.getInstance();
    var server = mc.getSingleplayerServer();
    if (held == null || server == null || mc.player == null) return;
    var items = held; var to = at; var copy = before; held = null;
    var id = mc.player.getUUID();
    boolean creative = mc.player.getAbilities().instabuild;
    if (creative) {
      mc.player.getInventory().setSelectedSlot(slot);
      mc.player.getAbilities().flying = flying && mc.player.getAbilities().mayfly; mc.player.onUpdateAbilities();
    }
    boolean move = creative && to != null && mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(to.subtract(mc.player.position())));
    server.execute(() -> {
      var player = server.getPlayerList().getPlayer(id);
      if (player == null) return;
      if (move) player.teleportTo(to.x, to.y, to.z);
      Inventories.finished(player, copy, items);
    });
  }

  static void tick() {
    if (Auto.active()) touch();
    if (wait > 0 && --wait == 0) release();
  }

  private static long size(Path dir) throws IOException {
    try (Stream<Path> s = Files.walk(dir)) { return s.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum(); }
  }

  private static void copy(Path from, Path to) throws IOException {
    Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
      @Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException { Files.createDirectories(to.resolve(from.relativize(d))); return FileVisitResult.CONTINUE; }
      @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
        if (!f.getFileName().toString().equals("session.lock")) Files.copy(f, to.resolve(from.relativize(f)), StandardCopyOption.COPY_ATTRIBUTES);
        return FileVisitResult.CONTINUE;
      }
    });
  }

  private static void delete(Path dir) throws IOException {
    if (!Files.exists(dir)) return;
    try (Stream<Path> s = Files.walk(dir)) { for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); }
  }
}
