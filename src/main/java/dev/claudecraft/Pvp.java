package dev.claudecraft;

import kaptainwutax.tungsten.combat.WeaponSelector;
import kaptainwutax.tungsten.task.PunkPlayerTask;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Player fights: UnionClef hunts and swings; this keeps the fighter geared, healed and breaking shields. */
final class Pvp implements Script.Op {
  private final String wanted;
  private final int seconds;
  private String target;
  private Script.Op hunt;
  private long start, seen, lastHeal;
  private int eating, slotBefore;
  private float charge;
  private static int ticks;

  Pvp(String wanted, int seconds) { this.wanted = wanted; this.seconds = seconds; }

  private static Player find(String name) {
    var me = Mod.mc().player;
    Player best = null;
    for (Player p : Mod.mc().level.players()) {
      if (p == me || p.isSpectator() || p.isCreative()) continue;
      String n = p.getGameProfile().name();
      if (name.equals("nearest")) { if (p.isAlive() && (best == null || p.distanceToSqr(me) < best.distanceToSqr(me))) best = p; }
      else if (n.equalsIgnoreCase(name)) return p;
    }
    return best;
  }

  @Override public String tick() {
    var p = Mod.mc().player;
    long now = System.currentTimeMillis();
    if (hunt == null) {
      if (wanted.equals("nearest")) {
        Player near = find(wanted);
        if (near == null) return "err no other player in sight";
        target = near.getGameProfile().name();
      } else target = wanted;
      start = seen = now;
      hunt = Jobs.union("punk " + target);
    }
    if (p.isDeadOrDying()) { cancel(); return "err killed by " + target; }
    Player enemy = find(target);
    if (enemy != null) {
      seen = now;
      if (enemy.isDeadOrDying()) { cancel(); return "=killed " + target; }
    }
    if (now - seen > 30_000) { cancel(); return "err lost sight of " + target; }
    if (seconds > 0 && now - start > seconds * 1000L) { cancel(); return "=fight time over, " + target + " still alive"; }

    gear(true);
    boolean shielded = enemy != null && enemy.isBlocking();
    if (shielded != WeaponSelector.preferAxe) { WeaponSelector.preferAxe = shielded; WeaponSelector.forceRecheck(); }

    // sprint reset: drop sprint right after a swing so the next hit knocks back again
    float c = p.getAttackStrengthScale(0);
    if (charge > 0.8f && c < 0.3f) p.setSprinting(false);
    charge = c;

    if (eating > 0) { heal(enemy); return null; }
    if (p.getHealth() <= 12 && now - lastHeal > 6000) {
      int apple = hotbar(Items.ENCHANTED_GOLDEN_APPLE, p.getHealth() <= 6);
      if (apple < 0) apple = hotbar(Items.GOLDEN_APPLE, true);
      if (apple >= 0) {
        PunkPlayerTask.stop();
        slotBefore = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(apple);
        eating = 36; lastHeal = now;
        return null;
      }
    }
    String r = hunt.tick();
    if (r != null) { cancel(); return r.startsWith("err") ? r : "=fight with " + target + " ended"; }
    return null;
  }

  /** eat while backing off and watching the enemy */
  private void heal(Player enemy) {
    var mc = Mod.mc(); var p = mc.player;
    if (enemy != null) Bot.look(enemy.getEyePosition());
    mc.options.keyDown.setDown(true);
    mc.options.keyUse.setDown(true);
    if (eating == 34) mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
    if (--eating > 0) return;
    release();
    p.getInventory().setSelectedSlot(slotBefore);
    PunkPlayerTask.start(target);
  }

  private static void release() {
    var o = Mod.mc().options;
    o.keyUse.setDown(false); o.keyDown.setDown(false);
  }

  @Override public void cancel() {
    release(); eating = 0;
    WeaponSelector.preferAxe = false;
    if (hunt != null) hunt.cancel();
    PunkPlayerTask.stop();
  }

  private static void click(int slot, int button, ContainerInput type) {
    var p = Mod.mc().player;
    Mod.mc().gameMode.handleContainerInput(p.inventoryMenu.containerId, slot, button, type, p);
  }

  /** menu slot holding the item, or -1 */
  private static int menuSlot(Item item) {
    var menu = Mod.mc().player.inventoryMenu;
    for (int s = 9; s < 45; s++) if (menu.getSlot(s).getItem().is(item)) return s;
    return -1;
  }

  /** hotbar index holding the item, moving it there if needed */
  private static int hotbar(Item item, boolean use) {
    int s = use ? menuSlot(item) : -1;
    if (s < 0) return -1;
    if (s >= 36) return s - 36;
    if (Mod.mc().player.containerMenu != Mod.mc().player.inventoryMenu) return -1;
    click(s, 8, ContainerInput.SWAP);
    return 8;
  }

  private static int rank(ItemStack s) {
    if (s.isEmpty()) return 0;
    String n = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
    String[] order = {"leather", "golden", "copper", "chainmail", "turtle", "iron", "diamond", "netherite"};
    for (int i = order.length - 1; i >= 0; i--) if (n.startsWith(order[i] + "_")) return i + 1;
    return 0;
  }

  /** best armor on; totem in the off hand when hurt, shield otherwise */
  static void gear(boolean offhand) {
    var p = Mod.mc().player;
    if (!Mod.cfg.gear || ++ticks % 10 != 0 || p.containerMenu != p.inventoryMenu || !p.containerMenu.getCarried().isEmpty()) return;
    var menu = p.inventoryMenu;
    var tags = java.util.List.of(ItemTags.HEAD_ARMOR, ItemTags.CHEST_ARMOR, ItemTags.LEG_ARMOR, ItemTags.FOOT_ARMOR);
    var worn = java.util.List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
    for (int a = 0; a < 4; a++) {
      ItemStack on = p.getItemBySlot(worn.get(a));
      if (on.is(Items.ELYTRA)) continue;
      // the one gold piece keeps piglins calm, however weak it is
      if (p.level().dimension() == net.minecraft.world.level.Level.NETHER && rank(on) == 2) continue;
      int best = -1, score = rank(on);
      for (int s = 9; s < 45; s++) { ItemStack it = menu.getSlot(s).getItem(); if (it.is(tags.get(a)) && rank(it) > score) { score = rank(it); best = s; } }
      if (best >= 0) { click(best, 0, ContainerInput.PICKUP); click(5 + a, 0, ContainerInput.PICKUP); click(best, 0, ContainerInput.PICKUP); return; }
    }
    if (!offhand) return;
    ItemStack off = p.getOffhandItem();
    Item want = p.getHealth() <= 10 && menuSlot(Items.TOTEM_OF_UNDYING) >= 0 ? Items.TOTEM_OF_UNDYING : p.getHealth() > 14 || off.isEmpty() ? Items.SHIELD : null;
    if (want == null || off.is(want)) return;
    int s = menuSlot(want);
    if (s >= 0) click(s, 40, ContainerInput.SWAP);
  }

  // ---------- reflex: hit back at players ----------
  private static long retaliatedAt;

  static void reflex() {
    var p = Mod.mc().player;
    if (!Mod.cfg.retaliate || !Mod.cfg.enabled || p == null || p.isDeadOrDying() || p.hurtTime == 0) return;
    if (!Mod.mc().hasSingleplayerServer() && !Mod.cfg.multiplayer) return;
    var source = p.getLastDamageSource();
    if (source == null || !(source.getEntity() instanceof Player other) || other == p) return;
    long now = System.currentTimeMillis();
    if (now - retaliatedAt < 10_000 || Auto.fighting()) return;
    retaliatedAt = now;
    String name = other.getGameProfile().name();
    Mod.event("attacked by " + name + ", fighting back");
    Auto.task("pvp " + name, false, null);
  }
}
