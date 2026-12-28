package dev.claudecraft;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

/** What was in every container that has been opened, per world, so items can be found without looking again. */
final class Stock {
  private static BlockPos used;

  static void clicked(BlockPos p) { used = p.immutable(); }

  private static Path file() { return Mod.memFile().resolveSibling(Mod.memFile().getFileName().toString().replace(".json", ".stock.json")); }

  static JsonObject load() {
    try { return JsonParser.parseString(Files.readString(file())).getAsJsonObject(); } catch (Exception e) { return new JsonObject(); }
  }

  /** called every few ticks: notes the contents of the open container */
  static void tick() {
    var mc = Mod.mc(); var p = mc.player;
    if (p == null || mc.level == null || used == null || p.containerMenu == p.inventoryMenu) return;
    if (!(mc.level.getBlockEntity(used) instanceof RandomizableContainerBlockEntity)) return;
    BlockPos pos = used;
    var state = mc.level.getBlockState(pos);
    if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
      BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
      if (other.asLong() < pos.asLong()) pos = other;
    }
    var menu = p.containerMenu; JsonObject items = new JsonObject();
    for (int i = 0; i < menu.slots.size() - 36; i++) {
      var s = menu.getSlot(i).getItem();
      if (s.isEmpty()) continue;
      String n = Inv.name(s);
      items.addProperty(n, s.getCount() + (items.has(n) ? items.get(n).getAsInt() : 0));
    }
    JsonObject c = new JsonObject(); c.addProperty("block", World.id(state)); c.add("items", items);
    JsonObject all = load(); String key = World.dim() + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
    if (c.equals(all.get(key))) return;
    all.add(key, c);
    try { Files.createDirectories(file().getParent()); Files.writeString(file(), all.toString()); } catch (Exception e) { e.printStackTrace(); }
  }

  record Hit(BlockPos pos, String item, int count) {}

  /** containers in this dimension holding items whose id contains q (exact: equals it), nearest first */
  static List<Hit> find(String q, boolean exact) {
    List<Hit> out = new ArrayList<>();
    var level = Mod.mc().level; String dim = World.dim();
    for (var e : load().entrySet()) {
      String[] k = e.getKey().split(" ");
      if (!k[0].equals(dim)) continue;
      BlockPos p = new BlockPos(Integer.parseInt(k[1]), Integer.parseInt(k[2]), Integer.parseInt(k[3]));
      if (level.hasChunk(p.getX() >> 4, p.getZ() >> 4) && !(level.getBlockEntity(p) instanceof RandomizableContainerBlockEntity)) continue;
      for (var i : e.getValue().getAsJsonObject().getAsJsonObject("items").entrySet())
        if (exact ? Jobs.matches(i.getKey(), q) : i.getKey().contains(q)) out.add(new Hit(p, i.getKey(), i.getValue().getAsInt()));
    }
    BlockPos me = Mod.mc().player.blockPosition();
    out.sort(Comparator.comparingDouble(h -> h.pos().distSqr(me)));
    return out;
  }

  static String where(String q) {
    var hits = find(q, false);
    if (hits.isEmpty()) return "";
    StringBuilder b = new StringBuilder("stored:");
    for (int i = 0; i < Math.min(8, hits.size()); i++) b.append(' ').append(hits.get(i).item()).append('*').append(hits.get(i).count()).append('@').append(World.rel(hits.get(i).pos()));
    if (hits.size() > 8) b.append(" +").append(hits.size() - 8).append(" more");
    return b.toString();
  }
}
