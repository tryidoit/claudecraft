package dev.claudecraft;

import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

public class BackupScreen extends Screen {
  /** Run on the next tick, outside the click that asked for it. */
  static Runnable pending;
  private final Screen parent;
  private String note, armed = "";
  private int page;

  BackupScreen(Screen parent) { this(parent, "Kept per world: 5 newest backups and 5 (undo) copies."); }
  private BackupScreen(Screen parent, String note) { super(Component.literal("ClaudeCraft world backups")); this.parent = parent; this.note = note; }

  private void button(int x, int y, int w, String id, String label, Runnable action) {
    addRenderableWidget(Button.builder(Component.literal(armed.equals(id) ? "Sure?" : label), b -> {
      if (armed.equals(id)) { armed = ""; action.run(); } else armed = id;
      rebuildWidgets();
    }).bounds(x, y, w, 20).build());
  }

  @Override protected void init() {
    List<Path> all = Backup.list();
    int l = width / 2 - 154, rows = Math.max(1, (height - 80) / 22);
    page = Math.min(page, Math.max(0, (all.size() - 1) / rows));
    addRenderableWidget(new net.minecraft.client.gui.components.MultiLineTextWidget(l, 4, Component.literal(note), font).setMaxWidth(308).setMaxRows(2));
    if (all.isEmpty()) addRenderableWidget(new StringWidget(l, 30, 308, 12, Component.literal("No backups yet."), font));
    for (int i = 0; i < rows && page * rows + i < all.size(); i++) {
      Path b = all.get(page * rows + i);
      String world = b.getParent().getFileName().toString(), time = b.getFileName().toString();
      String text = (time.endsWith("_before-revert") ? "(undo) " : "") + time.substring(5, 16).replace('_', ' ') + "  " + world;
      int y = 24 + 22 * i;
      addRenderableWidget(new StringWidget(l, y + 5, 170, 12, Component.literal(font.plainSubstrByWidth(text, 168)), font));
      button(l + 174, y, 62, "w" + i, "World", () -> pending = () -> revert(b));
      button(l + 240, y, 68, "i" + i, "Inventory", () -> note = Backup.revertInventory(b));
    }
    int y = height - 28;
    addRenderableWidget(Button.builder(Component.literal("Older"), x -> { page++; rebuildWidgets(); }).bounds(l, y, 100, 20).build()).active = (page + 1) * rows < all.size();
    addRenderableWidget(Button.builder(Component.literal("Newer"), x -> { page--; rebuildWidgets(); }).bounds(l + 104, y, 100, 20).build()).active = page > 0;
    addRenderableWidget(Button.builder(Component.literal("Done"), x -> onClose()).bounds(l + 208, y, 100, 20).build());
  }

  /** Closes the world if one is open, then puts the backup back. */
  static void revert(Path backup) {
    var mc = Minecraft.getInstance();
    boolean leave = mc.level != null;
    if (leave) { Auto.stop("reverting the world"); Bot.stop("reverting the world"); Backup.release(); mc.disconnect(new TitleScreen(), false); }
    String said = Backup.revert(backup);
    mc.gui.setScreen(new BackupScreen(new TitleScreen(), said));
  }

  @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
}
