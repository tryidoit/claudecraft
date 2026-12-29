package dev.claudecraft;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Wrapped paragraphs, split into pages that fit the window. */
public class GuideScreen extends Screen {
  private static final String[] ASK = {
    "Say what you want in plain words. Claude gathers, crafts, travels, fights, farms, builds and reports back.",
    "Get me a full set of iron armor and put it on.",
    "Go to x 500 z -200 and tell me what is there.",
    "Build a 7 by 7 oak house next to me, door facing south.",
    "When my inventory is full, deposit it at home.",
    "Beat the game. Tell me if anything goes wrong.",
    "For builds, give the size, materials, place and which way the door faces.",
    "To stop at any time, press K or type /cc stop.",
  };
  private final Screen parent;
  private final int topic, page;

  GuideScreen(Screen parent, int topic, int page) { super(Component.literal("ClaudeCraft help")); this.parent = parent; this.topic = topic; this.page = page; }

  private static List<String> lines(int topic) {
    if (topic == 1) return List.of(ASK);
    List<String> out = new ArrayList<>();
    out.add("Type in chat. /cc and /claudecraft both work.");
    for (String[] e : Commands.LIST) out.add("/cc " + e[0] + (e[2].isEmpty() ? "" : " " + e[2]) + " : " + e[3]);
    out.add("/cc inventory : past inventories");
    out.add("/cc stop (or K) : stop everything");
    out.add("/cc ai <request> : simple helper (needs /cc key)");
    return out;
  }

  private void open(int pg) { Minecraft.getInstance().gui.setScreen(new GuideScreen(parent, topic, pg)); }

  @Override protected void init() {
    int w = Math.min(320, width - 16), x = width / 2 - w / 2, bottom = height - 32;
    List<List<String>> pages = new ArrayList<>();
    List<String> cur = new ArrayList<>(); int y = 8;
    for (String s : lines(topic)) {
      int h = font.split(Component.literal(s), w).size() * 9 + 4;
      if (y + h > bottom && !cur.isEmpty()) { pages.add(cur); cur = new ArrayList<>(); y = 8; }
      cur.add(s); y += h;
    }
    pages.add(cur);
    int pg = Math.max(0, Math.min(page, pages.size() - 1));
    y = 8;
    for (String s : pages.get(pg)) {
      var t = new MultiLineTextWidget(x, y, Component.literal(s), font).setMaxWidth(w);
      addRenderableWidget(t); y += t.getHeight() + 4;
    }
    int bw = (w - 8) / 3, by = height - 26;
    addRenderableWidget(Button.builder(Component.literal("< Back"), b -> open(pg - 1)).bounds(x, by, bw, 20).build()).active = pg > 0;
    addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(x + bw + 4, by, bw, 20).build());
    addRenderableWidget(Button.builder(Component.literal("Next " + (pg + 1) + "/" + pages.size()), b -> open(pg + 1)).bounds(x + 2 * (bw + 4), by, bw, 20).build()).active = pg + 1 < pages.size();
  }

  @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
}
