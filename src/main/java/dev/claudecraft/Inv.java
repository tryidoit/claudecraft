package dev.claudecraft;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

final class Inv {
  static String lastPress = "ok";
  static LocalPlayer me() { return Mod.mc().player; }
  static String name(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath(); }
  static String desc(ItemStack s) {
    String d = name(s) + (s.getCount() > 1 ? "*" + s.getCount() : "");
    if (s.isDamageableItem() && s.getDamageValue() > 0) d += "(dur " + (100 - 100 * s.getDamageValue() / s.getMaxDamage()) + "%)";
    if (s.isEnchanted()) d += "(ench)";
    if (s.has(DataComponents.CUSTOM_NAME)) d += "(" + s.getHoverName().getString() + ")";
    return d;
  }

  static String view(boolean slots) {
    var inv = me().getInventory(); StringBuilder b = new StringBuilder("sel=h" + (inv.getSelectedSlot() + 1));
    Map<String, Integer> sum = new LinkedHashMap<>(); int free = 0;
    for (int s = 0; s < 36; s++) {
      ItemStack st = inv.getItem(s);
      if (st.isEmpty()) { free++; continue; }
      if (slots) { b.append(s < 9 ? " h" + (s + 1) : " i" + s).append(':').append(desc(st)); continue; }
      ItemStack one = st.copyWithCount(1);
      sum.merge(desc(one), st.getCount(), Integer::sum);
    }
    sum.forEach((k, v) -> b.append(' ').append(k).append(v > 1 ? "*" + v : ""));
    b.append(" free=").append(free);
    var m = me().inventoryMenu; String[] armor = {"head", "chest", "legs", "feet"};
    for (int s = 0; s < 4; s++) if (m.getSlot(5 + s).hasItem()) b.append(' ').append(armor[s]).append(':').append(desc(m.getSlot(5 + s).getItem()));
    if (m.getSlot(45).hasItem()) b.append(" off:").append(desc(m.getSlot(45).getItem()));
    return b + screenSummary();
  }

  static String screenSummary() {
    Screen sc = Mod.mc().gui.screen(); var menu = me().containerMenu;
    if (sc == null && menu == me().inventoryMenu) return "";
    StringBuilder b = new StringBuilder(Mod.NL + "screen " + (sc == null ? "none" : sc.getTitle().getString()) + ":");
    if (menu != me().inventoryMenu) {
      for (int s = 0; s < menu.slots.size() - 36; s++) if (menu.getSlot(s).hasItem()) b.append(" c").append(s).append(':').append(desc(menu.getSlot(s).getItem()));
      if (menu instanceof MerchantMenu mm) {
        int i = 0;
        for (var o : mm.getOffers()) b.append(Mod.NL).append("trade ").append(i++).append(": ").append(desc(o.getCostA())).append(o.getCostB().isEmpty() ? "" : "+" + desc(o.getCostB())).append("->").append(desc(o.getResult())).append(o.isOutOfStock() ? " (sold out)" : "");
      }
    }
    if (sc != null) {
      List<AbstractWidget> w = widgets(sc); int shown = 0;
      for (int i = 0; i < w.size() && shown < 12; i++) {
        String t = w.get(i).getMessage().getString();
        if (t.isEmpty() || !w.get(i).active || t.equals("ClaudeCraft")) continue;
        b.append(" [").append(i).append(']').append(t); shown++;
      }
    }
    return b.toString();
  }
  private static List<AbstractWidget> widgets(ContainerEventHandler root) {
    List<AbstractWidget> l = new ArrayList<>();
    for (GuiEventListener c : root.children()) {
      if (c instanceof AbstractWidget w) { if (Compat.visible(w)) l.add(w); }
      else if (c instanceof ContainerEventHandler h) l.addAll(widgets(h));
    }
    return l;
  }

  static void close() {
    if (me().containerMenu != me().inventoryMenu) me().closeContainer();
    else if (Mod.mc().gui.screen() != null) Mod.mc().gui.setScreen(null);
  }

  /** slot name to menu slot index in the open menu, or -1 */
  static int slot(String s) {
    var menu = me().containerMenu; boolean own = menu == me().inventoryMenu; int size = menu.slots.size();
    if (s.equals("head")) return own ? 5 : -1;
    if (s.equals("chest")) return own ? 6 : -1;
    if (s.equals("legs")) return own ? 7 : -1;
    if (s.equals("feet")) return own ? 8 : -1;
    if (s.equals("off")) return own ? 45 : -1;
    int n = Integer.parseInt(s.substring(1));
    int idx = switch (s.charAt(0)) {
      case 'h' -> n < 1 || n > 9 ? -1 : (own ? 35 + n : size - 10 + n);
      case 'i' -> n < 9 || n > 35 ? -1 : (own ? n : size - 36 + n - 9);
      case 'c' -> own || n >= size - 36 ? -1 : n;
      default -> -1;
    };
    return idx >= 0 && idx < size ? idx : -1;
  }
  private static void clickSlot(int slot, int button, ContainerInput type) { Mod.mc().gameMode.handleContainerInput(me().containerMenu.containerId, slot, button, type, me()); }

  static String move(String a, String b, int n) {
    int x = slot(a), y = slot(b); if (x < 0 || y < 0) return "err bad slot";
    if (!me().containerMenu.getSlot(x).hasItem()) return "err " + a + " empty";
    var from = me().containerMenu.getSlot(x).getItem(); var to = me().containerMenu.getSlot(y).getItem();
    if (n > 0 && x != y && !to.isEmpty() && !net.minecraft.world.item.ItemStack.isSameItemSameComponents(from, to)) return "err " + b + " holds another item";
    clickSlot(x, 0, ContainerInput.PICKUP);
    if (n > 0) for (int i = 0; i < Math.min(n, 64) && !me().containerMenu.getCarried().isEmpty(); i++) clickSlot(y, 1, ContainerInput.PICKUP);
    else clickSlot(y, 0, ContainerInput.PICKUP);
    if (!me().containerMenu.getCarried().isEmpty()) clickSlot(x, 0, ContainerInput.PICKUP);
    return "ok";
  }
  static String shift(String a) { int x = slot(a); if (x < 0) return "err bad slot"; clickSlot(x, 0, ContainerInput.QUICK_MOVE); return "ok"; }
  static String drop(String a, boolean all) { int x = slot(a); if (x < 0) return "err bad slot"; clickSlot(x, all ? 1 : 0, ContainerInput.THROW); return "ok"; }

  static void select(int s) {
    var inv = me().getInventory();
    if (s < 9) { inv.setSelectedSlot(s); return; }
    close();
    Mod.mc().gameMode.handleContainerInput(me().inventoryMenu.containerId, s, inv.getSelectedSlot(), ContainerInput.SWAP, me());
  }
  static boolean hold(String item) {
    var inv = me().getInventory();
    if (!inv.getItem(inv.getSelectedSlot()).isEmpty() && name(inv.getItem(inv.getSelectedSlot())).equals(item)) return true;
    for (int s = 0; s < 36; s++) if (!inv.getItem(s).isEmpty() && name(inv.getItem(s)).equals(item)) { select(s); return true; }
    if (Mod.mc().gameMode.getPlayerMode().getName().equals("creative")) {
      var found = BuiltInRegistries.ITEM.stream().filter(i -> BuiltInRegistries.ITEM.getKey(i).getPath().equals(item)).findFirst();
      if (found.isPresent()) {
        close();
        ItemStack st = new ItemStack(found.get(), found.get().getDefaultMaxStackSize());
        inv.setItem(inv.getSelectedSlot(), st);
        Mod.mc().gameMode.handleCreativeModeItemAdd(st, 36 + inv.getSelectedSlot());
        return true;
      }
    }
    return false;
  }
  static boolean holdFood() {
    var inv = me().getInventory();
    for (int s = 0; s < 36; s++) {
      var st = inv.getItem(s); String n = name(st);
      if (st.has(DataComponents.FOOD) && !n.equals("rotten_flesh") && !n.equals("spider_eye") && !n.equals("pufferfish") && !n.contains("golden") && !n.equals("chorus_fruit")) { select(s); return true; }
    }
    return false;
  }
  static void weapon() {
    var inv = me().getInventory();
    for (String kind : new String[]{"_sword", "_axe"}) for (int s = 0; s < 9; s++) if (name(inv.getItem(s)).endsWith(kind)) { inv.setSelectedSlot(s); return; }
  }

  static Bot.Task craft(String item, int want) {
    int[] st = {0, 0, 0, 0};
    return () -> {
      var menu = me().containerMenu;
      if (st[0] == 0) {
        var ctx = SlotDisplayContext.fromLevel(Mod.mc().level);
        for (var coll : me().getRecipeBook().getCollections()) for (var e : coll.getRecipes()) {
          var res = e.resultItems(ctx);
          if (!res.isEmpty() && name(res.get(0)).equals(item)) {
            Mod.mc().gameMode.handlePlaceRecipe(menu.containerId, e.id(), false);
            st[0] = 1; st[2] = e.id().index(); return null;
          }
        }
        return ++st[3] < 20 ? null : "err no unlocked recipe for " + item;
      }
      if (++st[0] < 6) return null;
      if (!menu.getSlot(0).hasItem() || !name(menu.getSlot(0).getItem()).equals(item)) return "err cannot craft (missing ingredients or needs crafting table open); made " + st[1];
      // count what arrived, not what the result slot offered
      int had = Jobs.count(item);
      clickSlot(0, 0, ContainerInput.QUICK_MOVE);
      int got = Jobs.count(item) - had;
      if (got <= 0) return "err no room for " + item + "; made " + st[1];
      st[1] += got; Auto.made();
      if (st[1] >= want) return "ok crafted " + st[1] + " " + item;
      st[0] = 0; return null;
    };
  }

  private static boolean ours(Screen sc) { return sc.getClass().getPackageName().startsWith("dev.claudecraft"); }
  static void press(String target) {
    Screen sc = Mod.mc().gui.screen(); lastPress = "err no screen"; if (sc == null) return;
    if (ours(sc)) { lastPress = "err ClaudeCraft screens are for the player only"; return; }
    List<AbstractWidget> w = widgets(sc); AbstractWidget hit = null;
    for (int i = 0; i < w.size(); i++) if (String.valueOf(i).equals(target) || (hit == null && w.get(i).getMessage().getString().equalsIgnoreCase(target))) { hit = w.get(i); if (String.valueOf(i).equals(target)) break; }
    if (hit == null) { lastPress = "err no such button"; return; }
    sc.mouseClicked(new MouseButtonEvent(hit.getX() + hit.getWidth() / 2.0, hit.getY() + hit.getHeight() / 2.0, new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
    lastPress = "ok";
  }
  static String type(String s) {
    Screen sc = Mod.mc().gui.screen(); if (sc == null) return "err no screen";
    if (sc instanceof net.minecraft.client.gui.screens.ChatScreen) return "err use chat or cmd";
    if (ours(sc)) return "err ClaudeCraft screens are for the player only";
    s.codePoints().forEach(c -> sc.charTyped(new CharacterEvent(c)));
    return "ok";
  }
  static void enter() { Screen sc = Mod.mc().gui.screen(); if (sc instanceof net.minecraft.client.gui.screens.ChatScreen || sc != null && ours(sc)) close(); else if (sc != null) sc.keyPressed(Compat.enterKey()); }
  static void trade(int i) {
    if (!(me().containerMenu instanceof MerchantMenu m) || i < 0 || i >= m.getOffers().size()) { lastPress = "err no such trade"; return; }
    m.setSelectionHint(i); m.tryMoveItems(i);
    me().connection.send(new ServerboundSelectTradePacket(i));
    lastPress = "ok selected; shift c2 to take";
  }

  static void shot(int width, CompletableFuture<JsonObject> f) {
    Screenshot.takeScreenshot(Mod.mc().gameRenderer.mainRenderTarget(), img -> {
      try (img) {
        int w = Math.min(width, img.getWidth()), h = img.getHeight() * w / img.getWidth();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, img.getPixel(x * img.getWidth() / w, y * img.getHeight() / h));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(out, "jpg", bytes);
        JsonObject o = new JsonObject(); o.addProperty("type", "image"); o.addProperty("mimeType", "image/jpeg");
        o.addProperty("data", Base64.getEncoder().encodeToString(bytes.toByteArray()));
        f.complete(o);
      } catch (Exception e) { f.complete(Mod.text("error: " + e)); }
    });
  }
}
