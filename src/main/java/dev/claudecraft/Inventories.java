package dev.claudecraft;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

/** Past inventories from before creative AI work. Nothing is put back unless the player asks. */
final class Inventories {
  private static final int KEEP = 50, PAGE = 8;

  private static Path world() {
    return Backup.ROOT.resolve(Minecraft.getInstance().getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString());
  }
  private static Path file(String id) { return world().resolve("inventories").resolve(id + ".nbt"); }
  private static Path pending() { return world().resolve("pending-inventory.txt"); }
  private static net.minecraft.resources.RegistryOps<Tag> ops() {
    return Minecraft.getInstance().getSingleplayerServer().registryAccess().createSerializationContext(NbtOps.INSTANCE);
  }

  private static List<ItemStack> of(ServerPlayer p) {
    List<ItemStack> out = new ArrayList<>();
    for (int i = 0; i < p.getInventory().getContainerSize(); i++) out.add(p.getInventory().getItem(i).copy());
    return out;
  }
  private static boolean same(List<ItemStack> a, List<ItemStack> b) {
    if (a.size() != b.size()) return false;
    for (int i = 0; i < a.size(); i++) if (!ItemStack.matches(a.get(i), b.get(i))) return false;
    return true;
  }

  /** Writes a snapshot and returns its id, or null if it could not be written. */
  static String save(List<ItemStack> items) {
    try {
      String id = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS"));
      List<ItemStackWithSlot> list = new ArrayList<>();
      for (int i = 0; i < items.size(); i++) if (!items.get(i).isEmpty()) list.add(new ItemStackWithSlot(i, items.get(i)));
      CompoundTag tag = new CompoundTag();
      tag.put("items", ItemStackWithSlot.CODEC.listOf().encodeStart(ops(), list).getOrThrow());
      tag.putInt("size", items.size());
      Files.createDirectories(file(id).getParent());
      NbtIo.writeCompressed(tag, file(id));
      return id;
    } catch (Exception e) { e.printStackTrace(); return null; }
  }

  private static List<ItemStack> read(Path f) throws IOException {
    CompoundTag tag = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
    List<ItemStack> items = new ArrayList<>(Collections.nCopies(tag.getIntOr("size", 0), ItemStack.EMPTY));
    for (var s : ItemStackWithSlot.CODEC.listOf().parse(ops(), tag.get("items")).getOrThrow()) items.set(s.slot(), s.stack());
    return items;
  }

  /** Keeps what the player has now, so a restore can itself be undone. Server thread. */
  static boolean keep(ServerPlayer p) { boolean ok = save(of(p)) != null; prune(); return ok; }

  static void begin(String id) {
    try { Files.writeString(pending(), id); } catch (IOException e) { e.printStackTrace(); }
  }

  /** A creative job ended: offer the old inventory if anything changed. Server thread. */
  static void finished(ServerPlayer p, String id, List<ItemStack> before) {
    try { Files.deleteIfExists(pending()); } catch (IOException e) { e.printStackTrace(); }
    if (id == null) return;
    if (same(before, of(p))) { try { Files.deleteIfExists(file(id)); } catch (IOException e) { e.printStackTrace(); } return; }
    prune();
    Minecraft.getInstance().execute(() -> offer(id, "The AI changed your inventory."));
  }

  /** The player left, or the game closed, in the middle of a job. */
  static void resume() {
    var mc = Minecraft.getInstance();
    if (!mc.hasSingleplayerServer() || !Files.exists(pending())) return;
    try {
      String id = Files.readString(pending()).trim();
      Files.delete(pending());
      Path f = file(id);
      if (!Files.exists(f)) return;
      var server = mc.getSingleplayerServer();
      var who = mc.player.getUUID();
      server.execute(() -> {
        var player = server.getPlayerList().getPlayer(who);
        if (player == null) return;
        try {
          if (same(read(f), of(player))) Files.delete(f);
          else mc.execute(() -> offer(id, "The AI was still working when you left."));
        } catch (IOException e) { e.printStackTrace(); }
      });
    } catch (IOException e) { e.printStackTrace(); }
  }

  private static MutableComponent link(String label, ChatFormatting color, String command, String hover) {
    return Component.literal("[" + label + "]").withStyle(s -> s.withColor(color)
      .withClickEvent(new ClickEvent.RunCommand(command)).withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
  }
  private static void send(Component c) { var p = Minecraft.getInstance().player; if (p != null) p.sendSystemMessage(c); }

  private static void offer(String id, String why) {
    send(Component.literal("[ClaudeCraft] " + why + " Restore how it was before? ")
      .append(link("Yes", ChatFormatting.GREEN, "/cc inventory restore " + id, "Restore that inventory")).append(" ")
      .append(link("No", ChatFormatting.RED, "/cc inventory keep", "Keep what you have now")));
  }

  static void restore(String id) {
    var mc = Minecraft.getInstance();
    if (!mc.hasSingleplayerServer() || !id.matches("[0-9_-]+") || !Files.exists(file(id))) { Mod.say("No such saved inventory in this world."); return; }
    var server = mc.getSingleplayerServer();
    var who = mc.player.getUUID();
    Path f = file(id);
    server.execute(() -> {
      var player = server.getPlayerList().getPlayer(who);
      if (player == null) return;
      try {
        var items = read(f);
        if (same(items, of(player))) { mc.execute(() -> Mod.say("You already have that inventory.")); return; }
        if (!keep(player)) { mc.execute(() -> Mod.say("Not restored: your current inventory could not be backed up first.")); return; }
        for (int i = 0; i < items.size(); i++) player.getInventory().setItem(i, items.get(i));
        player.inventoryMenu.broadcastFullState();
        mc.execute(() -> Mod.say("Inventory restored. The one you just had is in /cc inventory."));
      } catch (Exception e) {
        e.printStackTrace();
        mc.execute(() -> Mod.say("Could not restore the inventory: " + e.getMessage()));
      }
    });
  }

  private static List<Path> all() {
    try (Stream<Path> s = Files.list(world().resolve("inventories"))) {
      return s.filter(p -> p.toString().endsWith(".nbt")).sorted(Comparator.reverseOrder()).toList();
    } catch (IOException e) { return List.of(); }
  }
  private static void prune() {
    var all = all();
    for (int i = KEEP; i < all.size(); i++) try { Files.delete(all.get(i)); } catch (IOException e) { e.printStackTrace(); }
  }

  static void list(int page) {
    if (!Minecraft.getInstance().hasSingleplayerServer()) { Mod.say("Saved inventories are for singleplayer worlds."); return; }
    var all = all();
    if (all.isEmpty()) { Mod.say("No saved inventories in this world yet."); return; }
    page = Math.max(0, Math.min(page, (all.size() - 1) / PAGE));
    Mod.say("Past inventories, newest first (page " + (page + 1) + " of " + ((all.size() - 1) / PAGE + 1) + "):");
    for (Path f : all.subList(page * PAGE, Math.min(all.size(), (page + 1) * PAGE))) {
      String id = f.getFileName().toString().replace(".nbt", "");
      String when = id.substring(5, 10) + " " + id.substring(11, 19).replace('-', ':');
      try {
        Map<String, Integer> count = new LinkedHashMap<>();
        for (ItemStack st : read(f)) if (!st.isEmpty()) count.merge(st.getHoverName().getString(), st.getCount(), Integer::sum);
        List<String> parts = count.entrySet().stream().map(e -> e.getKey() + " x" + e.getValue()).toList();
        String brief = parts.isEmpty() ? "empty" : String.join(", ", parts.subList(0, Math.min(3, parts.size()))) + (parts.size() > 3 ? ", +" + (parts.size() - 3) + " more" : "");
        send(Component.literal(when + "  " + brief + "  ").append(link("Restore", ChatFormatting.GREEN, "/cc inventory restore " + id, parts.isEmpty() ? "empty" : String.join(", ", parts))));
      } catch (Exception e) { send(Component.literal(when + "  (unreadable)")); }
    }
    MutableComponent nav = Component.empty();
    if (page > 0) nav.append(link("Newer", ChatFormatting.AQUA, "/cc inventory page " + page, "Newer")).append(" ");
    if ((page + 1) * PAGE < all.size()) nav.append(link("Older", ChatFormatting.AQUA, "/cc inventory page " + (page + 2), "Older"));
    if (!nav.getSiblings().isEmpty()) send(nav);
  }
}
