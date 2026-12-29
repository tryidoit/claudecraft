package dev.claudecraft;

import java.util.function.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Four tabs, two columns, one explanation per button on hover. */
public class SettingsScreen extends Screen {
  private static final String[] TABS = {"Setup", "Claude", "Survival", "Help"};
  private static final String[] ABOUT = {
    "Connect an AI to the game. Press Connect, then restart Claude Desktop.",
    "What Claude is allowed to do. Hover a button to see what it does.",
    "Things the mod does by itself to keep you alive.",
    "How to use it, and how to get a world back.",
  };
  private static int tab;
  private final Screen parent;
  private String note = "";
  private int slot, w;

  public SettingsScreen(Screen parent) { super(Component.literal("ClaudeCraft")); this.parent = parent; }

  private void button(Supplier<String> label, String tip, Runnable action) {
    int half = (w - 4) / 2, x = width / 2 - w / 2 + (slot % 2) * (half + 4), y = 58 + 24 * (slot / 2);
    slot++;
    addRenderableWidget(Button.builder(Component.literal(label.get()), b -> { action.run(); Mod.save(); b.setMessage(Component.literal(label.get())); })
      .bounds(x, y, half, 20).tooltip(Tooltip.create(Component.literal(tip))).build());
  }

  private void text(int y, String s) {
    addRenderableWidget(new MultiLineTextWidget(width / 2 - w / 2, y, Component.literal(s), font).setMaxWidth(w));
  }

  private void toggle(String name, BooleanSupplier value, Runnable flip, String tip) {
    button(() -> name + ": " + (value.getAsBoolean() ? "ON" : "OFF"), tip, flip);
  }

  private void copy(String text, String said) { Minecraft.getInstance().keyboardHandler.setClipboard(text); note = said; rebuildWidgets(); }
  private void open(Screen s) { Minecraft.getInstance().gui.setScreen(s); }

  @Override protected void init() {
    var c = Mod.cfg;
    w = Math.min(320, width - 16); slot = 0;
    int tw = (w - 12) / 4;
    for (int i = 0; i < TABS.length; i++) {
      int n = i;
      addRenderableWidget(Button.builder(Component.literal(TABS[i]), b -> { tab = n; note = ""; rebuildWidgets(); })
        .bounds(width / 2 - w / 2 + i * (tw + 4), 6, tw, 20).build()).active = i != tab;
    }
    text(32, ABOUT[tab]);
    switch (tab) {
      case 0 -> {
        button(() -> "Connect Claude Desktop", "One click setup. Restart Claude Desktop afterwards.", () -> { note = Setup.connectDesktop(); rebuildWidgets(); });
        button(() -> "Copy AI setup prompt", "Paste it to an AI that can use your terminal.", () -> copy(Setup.aiPrompt(), "Copied. Paste it to an AI with terminal access."));
        button(() -> "Copy manual steps", "Set it up yourself.", () -> copy(Setup.manual(), "Copied. Paste into any text editor."));
        button(() -> "Helper API key", "Optional /cc ai helper for plain English. Not the full Claude.", () -> open(new AiScreen(this)));
      }
      case 1 -> {
        toggle("Claude control", () -> c.enabled, () -> c.enabled = !c.enabled, "Master switch. K does the same in game.");
        toggle("Play on servers", () -> c.multiplayer, () -> c.multiplayer = !c.multiplayer, "Server bots can get you banned. Check the rules first.");
        toggle("Commands", () -> c.commands, () -> c.commands = !c.commands, "Let Claude run slash commands.");
        toggle("Instant build", () -> c.instant, () -> c.instant = !c.instant, "Creative singleplayer only: edits set blocks directly, no placing.");
        toggle("Gather materials", () -> c.gather, () -> c.gather = !c.gather, "Collect missing blocks before building.");
        button(() -> "View height: " + c.vertical, "How far above and below Claude looks. Click to change.", () -> c.vertical = c.vertical >= 24 ? 4 : c.vertical + 4);
      }
      case 2 -> {
        toggle("Auto-flee", () -> c.flee, () -> c.flee = !c.flee, "Run from mobs while Claude is thinking. Always pauses during fights.");
        toggle("Task self-defense", () -> c.defend, () -> c.defend = !c.defend, "Fight or avoid mobs during tasks. A fight you order is never run from.");
        toggle("Auto-eat", () -> c.autoEat, () -> c.autoEat = !c.autoEat, "Eat when hungry.");
        toggle("Water bucket", () -> c.mlg, () -> c.mlg = !c.mlg, "Place water to survive falls.");
        toggle("Dodge arrows", () -> c.dodge, () -> c.dodge = !c.dodge, "Step out of the way of projectiles.");
        toggle("Fight back vs players", () -> c.retaliate, () -> c.retaliate = !c.retaliate, "If a player hits you, fight them. Check server rules first.");
        toggle("Auto-equip gear", () -> c.gear, () -> c.gear = !c.gear, "Put on better armor, hold a totem or shield in fights.");
        toggle("Auto-respawn", () -> c.respawn, () -> c.respawn = !c.respawn, "Respawn after dying.");
      }
      default -> {
        button(() -> "Commands", "All /cc commands.", () -> open(new GuideScreen(this, 0, 0)));
        button(() -> "What to ask Claude", "Example requests.", () -> open(new GuideScreen(this, 1, 0)));
        button(() -> "World backups", "Restore a world or inventory from before AI work.", () -> open(new BackupScreen(this)));
      }
    }
    if (!note.isEmpty()) text(58 + 24 * ((slot + 1) / 2) + 4, note);
    addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(width / 2 - 50, height - 26, 100, 20).build());
  }

  @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
}
