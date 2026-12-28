package dev.claudecraft;

import net.minecraft.client.input.KeyEvent;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

public final class VShim {
  public static boolean canFill(LiquidBlockContainer c, LivingEntity who, BlockGetter level, BlockPos pos, BlockState state) {
    return c.canPlaceLiquid((net.minecraft.world.entity.player.Player) who, level, pos, state, Fluids.WATER);
  }
  public static KeyEvent enter() { return new KeyEvent(257, 36, 0); }
  public static CommandBuildContext registries() { return Commands.createValidationContext(VanillaRegistries.createWorldLookup()); }
}
