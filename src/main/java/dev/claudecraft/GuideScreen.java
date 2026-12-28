package dev.claudecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class GuideScreen extends Screen {
  private static final String[] SHORT = {
    "WHAT CLAUDE CAN DO",
    "Gather and craft anything, travel, fight, follow, beat the game,",
    "build from its own design, and report back. Just say what you want.",
    "",
    "Get me a full set of iron armor and put it on.",
    "Go to x 500 z -200 and tell me what is there.",
    "Build a small oak house next to me by hand.",
    "Beat the game. Tell me if anything goes wrong.",
    "Stop. (or press K)",
  };
  private static final String[] COMMANDS = {
    "COMMANDS (type in chat; /cc and /claudecraft both work)",
    "/cc get oak_log 20       collect or craft items",
    "/cc goto 100 64 -200     travel",
    "/cc follow Alex          follow a player",
    "/cc deposit   /cc food 20   /cc meat 10   /cc equip iron_helmet",
    "/cc find stronghold      /cc fight      /cc beatgame",
    "/cc run get log 10;get crafting_table 1",
    "/cc stop (or K)          /cc help",
    "",
    "PLAIN ENGLISH (optional simple helper, NOT full Claude)",
    "1. /cc key, paste your own API key (usage is billed to you).",
    "2. /cc ai get me some wood",
    "It only picks basic commands. It cannot design builds or plan.",
  };
  private static final String[] LONG = {
    "AUTONOMOUS JOBS (task)",
    "One call runs gathering, crafting, smelting, travel and combat.",
    "Get 3 diamonds, then make a diamond pickaxe.",
    "Collect 20 units of food, then deposit my spare items.",
    "Follow the player Alex. / Find a village. / Beat the game.",
    "Goals can be chained: ask for several in one sentence.",
    "",
    "BUILDING BY HAND (build)",
    "Creative: say fast build for about 100x speed.",
    "Claude designs a schematic; the mod walks and places every block.",
    "Missing materials are gathered first (creative: supplied).",
    "Build a 7 by 7 oak house at my position, 4 blocks high, with a",
    "door, glass windows and a flat roof. Do it manually with build,",
    "no fill or setblock commands.",
    "Tip: give size, materials, place and which side the door faces.",
    "",
    "QUICK ACTIONS (act, go, look, find, inv)",
    "Open that chest and move the diamonds to my hotbar.",
    "Find the nearest lava and remember where it is.",
    "",
    "REPORTS AND SAFETY",
    "Small path problems are fixed automatically. Claude is alerted",
    "for low health, creepers, mobs, death or no progress for 60s,",
    "and gets a summary when a job ends.",
    "Keep waiting on the job and tell me if there is an alert.",
    "K stops everything. /claudecraft task get oak_log 10 also works.",
  };
  private final Screen parent;
  private final boolean full;
  private final int page;

  GuideScreen(Screen parent, boolean full, int page) { super(Component.literal("ClaudeCraft prompting guide")); this.parent = parent; this.full = full; this.page = page; }

  private void open(boolean f, int pg) { Minecraft.getInstance().gui.setScreen(new GuideScreen(parent, f, pg)); }

  private void button(int x, String label, Runnable r) {
    addRenderableWidget(Button.builder(Component.literal(label), b -> r.run()).bounds(x, height - 26, 74, 20).build());
  }

  @Override protected void init() {
    String[] lines = SHORT;
    if (!full && page < 0) lines = COMMANDS;
    if (full) {
      lines = new String[SHORT.length + 1 + LONG.length];
      System.arraycopy(SHORT, 0, lines, 0, SHORT.length); lines[SHORT.length] = "";
      System.arraycopy(LONG, 0, lines, SHORT.length + 1, LONG.length);
    }
    boolean cmds = !full && page < 0;
    int per = cmds ? lines.length : Math.max(5, (height - 48) / 11), pages = (lines.length + per - 1) / per, pg = Math.max(0, Math.min(page, pages - 1));
    for (int i = 0; i < per && pg * per + i < lines.length; i++)
      addRenderableWidget(new StringWidget(width / 2 - 160, 10 + 11 * i, 320, 10, Component.literal(lines[pg * per + i]), font));
    int l = width / 2 - 156;
    button(l, full ? "Short" : "Long", () -> open(!full, 0));
    button(l + 79, "< Back page", () -> open(full, Math.max(0, pg - 1)));
    addRenderableWidget(Button.builder(Component.literal("Commands"), b -> open(false, -1)).bounds(width / 2 - 37, height - 48, 74, 20).build());
    button(l + 158, "Next " + (pg + 1) + "/" + pages, () -> open(full, Math.min(pages - 1, pg + 1)));
    button(l + 237, "Done", this::onClose);
  }

  @Override public void onClose() { Minecraft.getInstance().gui.setScreen(parent); }
}
