package dev.claudecraft;

import adris.altoclef.tasks.construction.ClearRegionTask;
import adris.altoclef.tasks.misc.SleepThroughNightTask;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** Everyday jobs, each written as a stream of ordinary commands. */
final class Work {
  static final Set<String> VERBS = Set.of("sleep", "kill", "farm", "breed", "light", "stripmine", "vein", "chop", "clear", "take", "put", "where", "fetch", "restock", "sort", "recover");

  static Script.Op op(String[] w) {
    return switch (w[0]) {
      case "sleep" -> {
        long t = Mod.mc().level.getOverworldClockTime() % 24000;
        boolean thunder = Mod.mc().level.isThundering();
        if (t < 13000 && !thunder) yield new Jobs.Done("=already day");
        if (Auto.bed()) yield Jobs.task(new SleepThroughNightTask());
        // no bed: hunting wool in the dark kills, so sit the night out instead
        yield !Auto.canShelter() ? new Jobs.Done("err no bed and no blocks to shelter with, get a bed by day") : Auto.watch(Auto.Hold.NIGHT);
      }
      case "clear" -> Jobs.task(new ClearRegionTask(World.pos(w[1]), World.pos(w[2])));
      case "kill" -> kill(w[1], arg(w, 2, 1), String.join(" ", w));
      case "farm" -> farm(arg(w, 1, 16));
      case "breed" -> breed(w[1], arg(w, 2, 1));
      case "light" -> light(Math.min(32, arg(w, 1, 16)));
      case "stripmine" -> stripmine(arg(w, 1, 32), w.length > 2 ? Direction.byName(w[2]) : Mod.mc().player.getDirection());
      case "vein" -> vein(w[1]);
      case "chop" -> chop(arg(w, 1, 1), null, 0);
      case "take", "put" -> transfer(World.pos(w[1]), w[0].equals("take"), w.length > 2 ? w[2] : null, arg(w, 3, 0));
      case "where" -> { String r = Stock.where(w[1]); yield new Jobs.Done("=" + (r.isEmpty() ? "no opened container has " + w[1] : r)); }
      case "fetch" -> fetch(w[1], arg(w, 2, 1), String.join(" ", w));
      case "recover" -> recover(new BlockPos(Integer.parseInt(w[1]), Integer.parseInt(w[2]), Integer.parseInt(w[3])), w[4]);
      case "restock" -> {
        int[] i = {1};
        yield Jobs.seq(last -> {
          if (last.startsWith("err")) return new Jobs.Done(last);
          while (i[0] + 1 < w.length) {
            String item = w[i[0]]; int n = Integer.parseInt(w[i[0] + 1]); i[0] += 2;
            int need = n - Jobs.count(item);
            if (need <= 0) continue;
            return Stock.find(item, true).isEmpty() ? Jobs.union("get " + item + " " + need) : fetch(item, need, "restock " + item + " " + need);
          }
          return new Jobs.Done("ok");
        });
      }
      case "sort" -> sort(arg(w, 1, 16));
      default -> new Jobs.Done("err! unknown command " + w[0]);
    };
  }

  private static int arg(String[] w, int i, int d) { return w.length > i ? Integer.parseInt(w[i]) : d; }
  private static BlockState at(BlockPos p) { return Mod.mc().level.getBlockState(p); }
  private static BlockPos me() { return Mod.mc().player.blockPosition(); }
  private static Script.Op cmd(String c) { return Jobs.bot(c); }
  private static Script.Op mine(BlockPos p) { return cmd("mine " + World.rel(p)); }
  private static Script.Op walk(BlockPos p) { return Jobs.go(World.rel(p)); }

  /** every block within r (and dy up and down) that passes, nearest first */
  private static List<BlockPos> scan(int r, int dy, Predicate<BlockPos> ok) {
    List<BlockPos> out = new ArrayList<>(); BlockPos c = me();
    for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -dy, -r), c.offset(r, dy, r))) if (ok.test(p)) out.add(p.immutable());
    out.sort(Comparator.comparingDouble(p -> p.distSqr(c)));
    return out;
  }

  private static Entity nearest(double r, Predicate<Entity> ok) {
    var me = Mod.mc().player; Entity best = null;
    for (Entity e : Mod.mc().level.entitiesForRendering()) if (e != me && e.isAlive() && e.distanceTo(me) <= r && ok.test(e) && (best == null || e.distanceTo(me) < best.distanceTo(me))) best = e;
    return best;
  }

  /** walks over dropped items near a spot, a few at most */
  /** go back to where the bot died and pick up what lies there */
  private static Script.Op recover(BlockPos at, String dim) {
    int[] step = {0};
    return Jobs.seq(last -> {
      if (last.startsWith("err")) return new Jobs.Done(last);
      return switch (step[0]++) {
        case 0 -> World.dim().equals(dim) ? () -> "ok" : Jobs.go(dim.replace("the_", "").toUpperCase(java.util.Locale.ROOT));
        case 1 -> Jobs.go(at.getX() + " " + at.getY() + " " + at.getZ());
        case 2 -> pickup(at, 16);  // drops slide and fall
        default -> { Project.recovered(); yield new Jobs.Done("ok"); }
      };
    });
  }
  private static Script.Op onto(BlockPos p, int near) {
    return new Script.Op() {
      String result; boolean started; int wait;
      public String tick() {
        if (!started) { started = true; Bot.go(World.rel(p), "auto", false, near, r -> result = r); return null; }
        return result == null || ++wait < 10 ? null : result.trim();
      }
      public void cancel() { if (started && result == null) Bot.stop("cancelled"); }
    };
  }
  private static Script.Op pickup(BlockPos around, int r) {
    Set<Integer> tried = new HashSet<>(), exact = new HashSet<>();
    int[] wait = {0};
    return Jobs.seq(last -> {
      // a fresh drop takes a few ticks to show up
      if (wait[0] == 0) return () -> ++wait[0] < 10 ? null : "ok";
      Entity e = nearest(r * 2, x -> x instanceof ItemEntity && !tried.contains(x.getId()) && x.blockPosition().distSqr(around) <= r * r);
      if (e == null || tried.size() >= (r >= 8 ? 48 : 12)) return new Jobs.Done("ok");
      // onto the drop's own block first: a block beside it can be out of pickup range
      int near = exact.add(e.getId()) ? 0 : 1;
      if (near == 1) tried.add(e.getId());  // second and last try, from beside it
      if (near == 0 && e.blockPosition().distSqr(Mod.mc().player.blockPosition()) > 1024) return walk(e.blockPosition());
      return onto(e.blockPosition(), near);
    });
  }

  /** progress of kill and fetch, by command, for a restart after a recovery walk */
  private static final java.util.Map<String, Integer> CARRIED = new java.util.HashMap<>();

  private static Script.Op kill(String mob, int n, String key) {
    if (!Script.Run.resuming) CARRIED.remove(key);
    int[] killed = {CARRIED.getOrDefault(key, 0)}; Entity[] last = {null}; int[] stage = {0}, at = {0}; Set<Integer> skip = new HashSet<>();
    return Jobs.seq(r -> {
      if (stage[0] == 1) {
        // one mob we cannot get at is no reason to give up on the rest
        if (r.startsWith("err")) { stage[0] = 0; skip.add(at[0]); if (r.contains("low health") || skip.size() > 4) return new Jobs.Done(r + " (killed " + killed[0] + ")"); return () -> "ok"; }
        CARRIED.put(key, ++killed[0]); stage[0] = 0; Auto.worked();
        return pickup(last[0].blockPosition(), 5);  // where it died, not where it was first seen
      }
      if (killed[0] >= n) return new Jobs.Done("=killed " + killed[0] + " " + mob);
      Entity e = nearest(48, x -> x.isAlive() && !skip.contains(x.getId()) && World.id(x).equals(mob));
      if (e == null) return new Jobs.Done(killed[0] == 0 ? "err! no " + mob + " within 48" : "=killed " + killed[0] + " " + mob + ", no more near");
      stage[0] = 1; last[0] = e; at[0] = e.getId();
      return cmd("attack #" + e.getId());
    });
  }

  private static String seed(Block b) {
    if (b == Blocks.WHEAT) return "wheat_seeds";
    if (b == Blocks.CARROTS) return "carrot";
    if (b == Blocks.POTATOES) return "potato";
    if (b == Blocks.BEETROOTS) return "beetroot_seeds";
    if (b == Blocks.NETHER_WART) return "nether_wart";
    if (b == Blocks.TORCHFLOWER_CROP) return "torchflower_seeds";
    return null;
  }

  private static boolean ripe(BlockState s) {
    if (s.getBlock() instanceof CropBlock c) return c.isMaxAge(s);
    return s.getBlock() == Blocks.NETHER_WART && s.getValue(NetherWartBlock.AGE) == 3;
  }

  private static Script.Op farm(int r) {
    List<BlockPos> todo = scan(r, 4, p -> ripe(at(p)) && seed(at(p).getBlock()) != null);
    if (todo.isEmpty()) return new Jobs.Done("=nothing ripe within " + r);
    int total = todo.size(); BlockPos centre = me();
    int[] i = {0, 0, 0}; String[] seed = {null};
    return Jobs.seq(last -> {
      if (i[1] == 1) { i[1] = 0; i[0]++; if (!last.startsWith("err")) { i[2]++; Auto.worked(); } return cmd("place " + seed[0] + " " + World.rel(todo.get(i[0] - 1))); }
      while (i[0] < total) {
        BlockPos p = todo.get(i[0]);
        if (!ripe(at(p))) { i[0]++; continue; }
        seed[0] = seed(at(p).getBlock()); i[1] = 1;
        return mine(p);
      }
      if (i[1] == 0) { i[1] = 2; return pickup(centre, r); }
      int planted = 0; for (BlockPos p : todo) if (!at(p).isAir()) planted++;
      return new Jobs.Done("=harvested " + i[2] + ", replanted " + planted + "/" + total);
    });
  }

  private static Script.Op breed(String animal, int pairs) {
    String food = switch (animal) {
      case "cow", "sheep", "mooshroom", "goat" -> "wheat";
      case "pig", "rabbit" -> "carrot";
      case "chicken" -> "wheat_seeds";
      case "wolf" -> "cooked_beef";
      case "cat" -> "cod";
      case "horse", "donkey" -> "golden_carrot";
      default -> null;
    };
    if (food == null) return new Jobs.Done("err! cannot breed " + animal);
    Set<Integer> fed = new HashSet<>(); int[] step = {0};
    return Jobs.seq(last -> {
      if (last.startsWith("err")) return new Jobs.Done(last);
      if (step[0]++ == 0 && Jobs.count(food) < pairs * 2) return Jobs.union("get " + food + " " + (pairs * 2 - Jobs.count(food)));
      if (fed.size() >= pairs * 2) return new Jobs.Done("=fed " + fed.size() + " " + animal);
      Entity e = nearest(24, x -> World.id(x).equals(animal) && x instanceof LivingEntity l && !l.isBaby() && !fed.contains(x.getId()));
      if (e == null) return new Jobs.Done(fed.size() < 2 ? "err! fewer than 2 adult " + animal + " within 24" : "=fed " + fed.size() + " " + animal);
      fed.add(e.getId());
      if (!Inv.hold(food)) return new Jobs.Done("err! no " + food);
      return cmd("use #" + e.getId());
    });
  }

  private static Script.Op light(int r) {
    Set<BlockPos> tried = new HashSet<>(); int[] placed = {0}; boolean[] placing = {false};
    return Jobs.seq(last -> {
      if (last.startsWith("err") && last.contains("no torch")) return new Jobs.Done("err! out of torches after " + placed[0]);
      if (placing[0] && last.startsWith("ok")) placed[0]++;
      placing[0] = false;
      var level = Mod.mc().level;
      List<BlockPos> dark = scan(r, 6, p -> !tried.contains(p) && at(p).isAir() && at(p.above()).isAir() && at(p.below()).isSolidRender() && level.getBrightness(LightLayer.BLOCK, p) == 0);
      if (dark.isEmpty() || tried.size() >= 80) return new Jobs.Done("=placed " + placed[0] + " torches");
      if (Jobs.count("torch") == 0) return placed[0] == 0 && tried.isEmpty() ? (tried.add(me()) ? Jobs.union("get torch 32") : new Jobs.Done("err! no torches")) : new Jobs.Done("err! out of torches after " + placed[0]);
      tried.add(dark.get(0)); placing[0] = true;
      return cmd("place torch " + World.rel(dark.get(0)));
    });
  }

  private static boolean ore(BlockState s) { String id = World.id(s); return id.endsWith("_ore") || id.equals("ancient_debris"); }

  private static boolean wet(BlockPos p) {
    if (!at(p).getFluidState().isEmpty()) return true;
    for (Direction d : Direction.values()) if (!at(p.relative(d)).getFluidState().isEmpty()) return true;
    return false;
  }

  private static Script.Op stripmine(int length, Direction dir) {
    if (dir == null || dir.getAxis() == Direction.Axis.Y) return new Jobs.Done("err! direction is north, south, east or west");
    BlockPos from = me();
    int[] i = {1, 0, 0};
    Deque<BlockPos> ores = new ArrayDeque<>();
    return Jobs.seq(last -> {
      var inv = Mod.mc().player.getInventory();
      boolean pick = false; for (int s = 0; s < 36; s++) pick |= Inv.name(inv.getItem(s)).endsWith("_pickaxe");
      if (!pick) return new Jobs.Done("err! no pickaxe");
      if (!ores.isEmpty()) { i[2]++; return mine(ores.poll()); }
      if (i[0] > length) return new Jobs.Done("=tunnel " + length + ", ores mined " + i[2]);
      BlockPos a = from.relative(dir, i[0]), b = a.above();
      switch (i[1]) {
        case 0 -> {
          if (wet(a) || wet(b) || !at(a.below()).isSolidRender() && at(a.below()).getCollisionShape(Mod.mc().level, a.below()).isEmpty()) return new Jobs.Done("err! lava, water or a drop ahead at " + World.rel(a) + " after " + (i[0] - 1));
          i[1] = 1; return cmd("mine " + World.rel(a) + " " + World.rel(b));
        }
        case 1 -> {
          if (last.startsWith("err")) return new Jobs.Done(last);
          if (!at(b).isAir()) return mine(b);  // gravel that fell in
          for (BlockPos c : new BlockPos[] {a, b}) for (Direction d : Direction.values()) if (ore(at(c.relative(d))) && !ores.contains(c.relative(d)) && !wet(c.relative(d))) ores.add(c.relative(d).immutable());
          i[1] = 2; if (!ores.isEmpty()) { i[2]++; return mine(ores.poll()); }
          return walk(a);
        }
        case 2 -> { i[1] = 3; return walk(a); }
        default -> {
          i[1] = 0;
          if (i[0]++ % 8 == 0 && Jobs.count("torch") > 0) return cmd("place torch " + World.rel(a));
          return () -> "ok";
        }
      }
    });
  }

  private static List<BlockPos> cluster(BlockPos start, Predicate<BlockState> same, int max) {
    List<BlockPos> out = new ArrayList<>(); Set<BlockPos> seen = new HashSet<>(); Deque<BlockPos> q = new ArrayDeque<>();
    q.add(start); seen.add(start);
    while (!q.isEmpty() && out.size() < max) {
      BlockPos p = q.poll(); out.add(p);
      for (BlockPos n : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) if (same.test(at(n)) && seen.add(n.immutable())) q.add(n.immutable());
    }
    return out;
  }

  private static Script.Op vein(String what) {
    BlockPos start;
    if (what.contains(",")) start = World.pos(what);
    else {
      var found = scan(16, 8, p -> World.id(at(p)).equals(what) && World.exposed(p));
      if (found.isEmpty()) return new Jobs.Done("err! no exposed " + what + " within 16");
      start = found.get(0);
    }
    Block block = at(start).getBlock();
    if (at(start).isAir()) return new Jobs.Done("err! nothing there");
    List<BlockPos> todo = cluster(start, s -> s.getBlock() == block, 64);
    int total = todo.size(); boolean[] picked = {false};
    return Jobs.seq(last -> {
      todo.removeIf(p -> at(p).getBlock() != block);
      if (!todo.isEmpty() && !last.startsWith("err")) {
        todo.sort(Comparator.comparingDouble(p -> p.distSqr(me())));
        return mine(todo.get(0));
      }
      if (!picked[0]) { picked[0] = true; return pickup(start, 8); }
      return new Jobs.Done(todo.size() == total ? "err! could not reach the vein" : "=mined " + (total - todo.size()) + "/" + total);
    });
  }

  /** a trunk counts as a tree only with natural leaves, so log walls of a house are left alone */
  private static boolean tree(List<BlockPos> logs) {
    for (BlockPos p : logs) for (Direction d : Direction.values()) {
      BlockState s = at(p.relative(d));
      if (s.is(BlockTags.LEAVES) && s.hasProperty(LeavesBlock.PERSISTENT) && !s.getValue(LeavesBlock.PERSISTENT)) return true;
    }
    return false;
  }

  static boolean treeNear(String kind) {
    Set<BlockPos> seen = new HashSet<>();
    for (BlockPos p : scan(32, 8, q -> at(q).is(BlockTags.LOGS))) {
      if (seen.contains(p) || !World.id(at(p)).equals(kind + "_log")) continue;
      List<BlockPos> c = cluster(p, s -> World.id(s).equals(kind + "_log"), 80);
      if (tree(c)) return true;
      seen.addAll(c);
    }
    return false;
  }
  /** kind: only trees of this wood, until that many of its logs are carried, and never an error so a gather can fall back to get */
  static Script.Op chop(int trees, String kind, int want) {
    int[] done = {0, 0};
    List<BlockPos> logs = new ArrayList<>(); BlockPos[] base = {null}; String[] sapling = {null};
    Set<BlockPos> skip = new HashSet<>();
    return Jobs.seq(last -> {
      if (done[1] == 1) {  // felling
        logs.removeIf(p -> !at(p).is(BlockTags.LOGS));
        if (!logs.isEmpty() && !last.startsWith("err")) return mine(logs.get(0));
        skip.addAll(logs); done[1] = 2; return pickup(base[0], 6);
      }
      if (done[1] == 2) {
        done[1] = 0; if (!at(base[0]).is(BlockTags.LOGS)) done[0]++;  // a tree still standing was not felled
        if (at(base[0]).isAir() && Jobs.count(sapling[0]) > 0) return cmd("place " + sapling[0] + " " + World.rel(base[0]));
      }
      if (kind != null && Jobs.count(kind + "_log") >= want) return new Jobs.Done("ok");
      if (done[0] >= trees) return new Jobs.Done("=felled " + done[0] + " trees");
      for (BlockPos p : scan(32, 8, q -> !skip.contains(q) && at(q).is(BlockTags.LOGS))) {
        if (skip.contains(p)) continue;
        String id = World.id(at(p));
        if (kind != null && !id.equals(kind + "_log")) continue;
        List<BlockPos> c = cluster(p, s -> World.id(s).equals(id), 80);
        if (!tree(c)) { skip.addAll(c); continue; }
        c.sort(Comparator.<BlockPos>comparingInt(q -> q.getY()));
        logs.clear(); logs.addAll(c); base[0] = c.get(0);
        String type = id.replace("_log", "").replace("stripped_", "");
        sapling[0] = type.equals("mangrove") ? "mangrove_propagule" : type + "_sapling";
        done[1] = 1; return mine(logs.get(0));
      }
      return new Jobs.Done(kind != null ? "ok" : done[0] == 0 ? "err! no tree within 32" : "=felled " + done[0] + " trees, no more near");
    });
  }

  private static boolean tool(String n) { return n.matches(".*(_sword|_pickaxe|_axe|_shovel|_hoe|_helmet|_chestplate|_leggings|_boots)") || n.equals("shield") || n.equals("bow"); }

  /** what a "store everything" leaves on the bot so it can still survive and work */
  private static boolean kit(String n) {
    return tool(n) || n.matches("cooked_.*|bread|golden_carrot|(enchanted_)?golden_apple|torch|water_bucket|.*_bed|totem_of_undying|flint_and_steel");
  }
  /** clicks items between the open container and the inventory; count 0 means all of them */
  private static int move(boolean take, String item, int count, int[] mine) {
    var p = Mod.mc().player; var menu = p.containerMenu;
    int size = menu.slots.size(), own = size - 36, moved = 0;
    for (int s = take ? 0 : own; s < (take ? own : size); s++) {
      var st = menu.getSlot(s).getItem();
      if (st.isEmpty() || (count > 0 && moved >= count)) continue;
      String n = Inv.name(st);
      if (item != null ? !Jobs.matches(n, item) : !take && kit(n)) continue;
      int have = st.getCount() - (!take && mine != null ? mine[menu.getSlot(s).getContainerSlot()] : 0);
      if (have <= 0) continue;
      // a stack that also holds the bot's own cannot be shifted whole
      if (count > 0 && (have > count - moved || !take && mine != null && mine[menu.getSlot(s).getContainerSlot()] > 0)) {
        for (int to = take ? own : 0; to < (take ? size : own) && moved < count && !menu.getSlot(s).getItem().isEmpty(); to++) {
          var there = menu.getSlot(to).getItem();
          int room = there.isEmpty() ? st.getMaxStackSize() : net.minecraft.world.item.ItemStack.isSameItemSameComponents(there, st) ? there.getMaxStackSize() - there.getCount() : 0;
          int give = Math.min(room, Math.min(count - moved, menu.getSlot(s).getItem().getCount() - (!take && mine != null ? mine[menu.getSlot(s).getContainerSlot()] : 0)));
          if (give <= 0) continue;
          String from = s < own ? "c" + s : s < size - 9 ? "i" + (s - own + 9) : "h" + (s - size + 10);
          String dest = to < own ? "c" + to : to < size - 9 ? "i" + (to - own + 9) : "h" + (to - size + 10);
          Inv.move(from, dest, give); moved += give;
        }
      } else {
        Inv.shift(s < own ? "c" + s : s < size - 9 ? "i" + (s - own + 9) : "h" + (s - size + 10));
        moved += have - menu.getSlot(s).getItem().getCount();
      }
    }
    return moved;
  }

  static Script.Op transfer(BlockPos p, boolean take, String item, int count) { return transfer(p, take, item, count, null); }
  /** own: how many of each inventory slot to leave alone when putting, or null */
  private static Script.Op transfer(BlockPos p, boolean take, String item, int count, int[] mine) {
    int[] step = {0, 0};
    return Jobs.seq(last -> {
      if (last.startsWith("err")) return new Jobs.Done(last);
      return switch (step[0]++) {
        case 0 -> me().distSqr(p) > 400 ? walk(p) : () -> "ok";
        case 1 -> cmd("use " + World.rel(p));
        case 2 -> () -> {
          var pl = Mod.mc().player;
          if (pl.containerMenu == pl.inventoryMenu) return "err no container opened at " + World.rel(p);
          Stock.clicked(p); step[1] = move(take, item, count, mine); Stock.tick();
          boolean left = false;
          int size = pl.containerMenu.slots.size(), own = size - 36;
          if (count == 0 ? step[1] == 0 : step[1] < count) for (int s = take ? 0 : own; s < (take ? own : size); s++) {
            var st = pl.containerMenu.getSlot(s).getItem();
            left |= !st.isEmpty() && (item != null ? Jobs.matches(Inv.name(st), item) : !take && !kit(Inv.name(st)));
          }
          Inv.close();
          if (!take && step[1] > 0) Auto.stored();
          return left ? "err " + (take ? "inventory" : "container") + " full at " + World.rel(p) + ", " + (take ? "took " : "stored ") + step[1] : "ok";
        };
        case 3 -> cmd("close");
        default -> new Jobs.Done("=" + (take ? "took " : "stored ") + step[1] + (item == null ? "" : " " + item));
      };
    });
  }

  private static Script.Op fetch(String item, int count, String key) {
    if (!Script.Run.resuming) CARRIED.remove(key);
    int before = CARRIED.computeIfAbsent(key, k -> Jobs.count(item));
    Set<BlockPos> tried = new HashSet<>();
    return Jobs.seq(last -> {
      int got = Jobs.count(item) - before;
      if (got >= count) return new Jobs.Done("=fetched " + got + " " + item);
      for (var h : Stock.find(item, true)) if (tried.add(h.pos())) return transfer(h.pos(), true, item, count - got);
      return new Jobs.Done("err! only " + got + " of " + count + " " + item + " in opened containers");
    });
  }

  /** puts each item type into the one chest that already holds most of it */
  private static Script.Op sort(int r) {
    var level = Mod.mc().level;
    List<BlockPos> boxes = scan(Math.min(32, r), 5, p -> at(p).getBlock() instanceof ChestBlock || at(p).getBlock() instanceof BarrelBlock);
    if (boxes.size() < 2) return new Jobs.Done("err! fewer than 2 chests or barrels within " + r);
    Deque<Supplier<Script.Op>> plan = new ArrayDeque<>();
    for (BlockPos p : boxes) plan.add(() -> transfer(p, true, "-", 0));
    boolean[] planned = {false}; int[] moves = {0, 0}, held = {0}, mine = new int[36];
    return Jobs.seq(last -> {
      if (planned[0] && last.startsWith("err")) moves[1]++;
      if (plan.isEmpty() && !planned[0]) {
        planned[0] = true;
        Map<String, List<Stock.Hit>> by = new TreeMap<>();
        for (var h : Stock.find("", false)) if (boxes.contains(h.pos())) by.computeIfAbsent(h.item(), k -> new ArrayList<>()).add(h);
        for (var e : by.entrySet()) {
          var home = Collections.max(e.getValue(), Comparator.comparingInt(Stock.Hit::count));
          for (var h : e.getValue()) if (!h.pos().equals(home.pos())) {
            moves[0]++;
            // put back only what came out of this chest, never the bot's own of the same kind
            plan.add(() -> { held[0] = Jobs.count(e.getKey()); var inv = Mod.mc().player.getInventory(); for (int i = 0; i < 36; i++) mine[i] = inv.getItem(i).getCount(); return transfer(h.pos(), true, e.getKey(), 0); });
            plan.add(() -> { int n = Jobs.count(e.getKey()) - held[0]; return n > 0 ? transfer(home.pos(), false, e.getKey(), n, mine) : () -> "ok"; });
          }
        }
      }
      return plan.isEmpty() ? new Jobs.Done((moves[1] > 0 ? "err! sorted with " + moves[1] + " failed steps, " : "=sorted, ") + moves[0] + " moves in " + boxes.size() + " containers") : plan.poll().get();
    });
  }
}
