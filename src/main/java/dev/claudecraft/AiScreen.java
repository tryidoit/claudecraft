package dev.claudecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class AiScreen extends Screen {
  private final Screen parent;
  private String note = "";
  private EditBox key, model, url;
  AiScreen(Screen parent) { super(Component.literal("ClaudeCraft simple helper")); this.parent = parent; }

  private void text(int y, String s) { addRenderableWidget(new StringWidget(width / 2 - 160, y, 320, 10, Component.literal(s), font)); }
  private EditBox box(int y, String label, String value) {
    text(y, label);
    EditBox e = new EditBox(font, width / 2 - 154, y + 11, 308, 18, Component.literal(label));
    e.setMaxLength(4000); e.setValue(value); return addRenderableWidget(e);
  }

  @Override protected void init() {
    var c = Helper.load();
    text(8, "OPTIONAL EXTRA. This is NOT the full ClaudeCraft experience.");
    text(19, "It only turns plain English into simple commands. No builds.");
    text(30, "For the full mod, use Claude through Connect Claude Desktop.");
    key = box(44, c.key.isBlank() ? "API key, any provider (local servers may need none)" : "API key saved. Leave empty to keep it.", "");
    model = box(77, "Model", c.model);
    url = box(110, "API address (Anthropic or OpenAI-compatible; base URL is fine)", c.url);
    int l = width / 2 - 154;
    addRenderableWidget(Button.builder(Component.literal("Save"), b -> {
      var n = Helper.load();
      if (!key.getValue().isBlank()) n.key = key.getValue().trim();
      n.model = model.getValue().trim(); n.url = url.getValue().trim(); Helper.save(n);
      note = "Saved. In a world, type: /cc ai get me some wood"; rebuildWidgets();
    }).bounds(l, 144, 100, 20).build());
    addRenderableWidget(Button.builder(Component.literal("Remove key"), b -> { var n = Helper.load(); n.key = ""; Helper.save(n); note = "Key removed."; rebuildWidgets(); }).bounds(l + 104, 144, 100, 20).build());
    addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(l + 208, 144, 100, 20).build());
    text(168, note);
  }
  @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
}
