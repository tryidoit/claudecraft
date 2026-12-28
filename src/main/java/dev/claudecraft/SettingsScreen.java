package dev.claudecraft;

import java.util.function.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class SettingsScreen extends Screen {
  private final Screen parent;
  private String note = "Press Connect, then restart Claude Desktop.";
  public SettingsScreen(Screen parent) { super(Component.literal("ClaudeCraft")); this.parent = parent; }

  private void button(int x, int row, int w, Supplier<String> label, Runnable action) {
    addRenderableWidget(Button.builder(Component.literal(label.get()), b -> { action.run(); Mod.save(); b.setMessage(Component.literal(label.get())); })
      .bounds(x, 24 + 22 * row, w, 20).build());
  }
  private void copy(String text, String said) { Minecraft.getInstance().keyboardHandler.setClipboard(text); note = said; rebuildWidgets(); }
  private static String on(boolean b) { return b ? "ON" : "OFF"; }

  @Override protected void init() {
    var c = Mod.cfg; int l = width / 2 - 154, r = width / 2 + 4;
    button(l, 0, 308, () -> "Connect Claude Desktop (one click)", () -> { note = Setup.connectDesktop(); rebuildWidgets(); });
    button(l, 1, 150, () -> "Copy AI setup prompt", () -> copy(Setup.aiPrompt(), "Copied. Paste it to an AI with terminal access."));
    button(r, 1, 150, () -> "Copy manual steps", () -> copy(Setup.manual(), "Copied. Paste into any text editor."));
    button(l, 2, 150, () -> "Claude control: " + on(c.enabled), () -> c.enabled = !c.enabled);
    button(r, 2, 150, () -> "Auto-flee: " + on(c.flee), () -> c.flee = !c.flee);
    button(l, 3, 150, () -> "Play on servers: " + on(c.multiplayer), () -> c.multiplayer = !c.multiplayer);
    button(r, 3, 150, () -> "Commands: " + on(c.commands), () -> c.commands = !c.commands);
    button(l, 4, 150, () -> "View height: +/-" + c.vertical, () -> c.vertical = c.vertical >= 24 ? 4 : c.vertical + 4);
    button(r, 4, 150, () -> "Done", this::onClose);
    addRenderableWidget(new StringWidget(l, 24 + 22 * 5 + 4, 308, 12, Component.literal(note), font));
    addRenderableWidget(new StringWidget(l, 24 + 22 * 5 + 18, 308, 12, Component.literal("Server bots can get you banned. Check the rules."), font));
  }
  @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
}
