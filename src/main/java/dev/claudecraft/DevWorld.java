package dev.claudecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

final class DevWorld {
  static boolean done;
  static void tick(Minecraft mc) {
    if (done || !(System.getProperty("cc.dev") != null) || !(mc.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen)) return;
    done = true;
    String n = "cctest" + System.currentTimeMillis();
    mc.createWorldOpenFlows().createFreshLevel(n, new LevelSettings(n, GameType.CREATIVE, new LevelSettings.DifficultySettings(Difficulty.EASY, false, false), true, WorldDataConfiguration.DEFAULT),
      new WorldOptions(12345L, true, false), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
  }
}
