package adris.altoclef.tasks.construction;

import adris.altoclef.AltoClef;
import adris.altoclef.TaskCatalogue;
import adris.altoclef.tasks.movement.GetToBlockTask;
import adris.altoclef.tasksystem.Task;
import adris.altoclef.util.helpers.LookHelper;
import adris.altoclef.util.helpers.ItemHelper;
import adris.altoclef.util.ItemTarget;
import kaptainwutax.tungsten.path.movements.Input;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/** Blocks too slow to mine on one breath (obsidian): a door holds back water, so stand inside one and dig dry. */
final class AirPocket {
    private BlockPos spot;
    private long lastUse;

    private static boolean tooSlow(AltoClef mod, BlockPos pos) {
        BlockState state = mod.getWorld().getBlockState(pos);
        float hardness = state.getDestroySpeed(mod.getWorld(), pos), speed = 1;
        for (ItemStack s : mod.getItemStorage().getItemStacksPlayerInventory(true)) speed = Math.max(speed, s.getDestroySpeed(state));
        // ticks on dry ground, times five under water, against six tenths of a breath
        return hardness > 0 && hardness * 30 / speed * 5 > mod.getPlayer().getMaxAirSupply() * 0.6f;
    }

    private static boolean wet(AltoClef mod, BlockPos p) {
        return !mod.getWorld().getFluidState(p).isEmpty();
    }

    private static boolean open(AltoClef mod, BlockPos p) {
        return mod.getWorld().getBlockState(p).getCollisionShape(mod.getWorld(), p).isEmpty();
    }

    /** Returns the preparation still to do, or null when mining may go ahead. */
    Task step(AltoClef mod, BlockPos target) {
        boolean placed = spot != null && mod.getWorld().getBlockState(spot).getBlock() instanceof DoorBlock;
        if (!placed) {
            if (!tooSlow(mod, target)) return null;
            spot = find(mod, target);
            if (spot == null) return null;
            Item[] doors = ItemHelper.WOOD_DOOR;
            if (!mod.getItemStorage().hasItem(doors)) return TaskCatalogue.getItemTask("wooden_door", 1);
            if (!mod.getWorld().getBlockState(spot.below()).isFaceSturdy(mod.getWorld(), spot.below(), Direction.UP))
                return new PlaceStructureBlockTask(spot.below());
            return new PlaceBlockTask(spot, Arrays.stream(doors).map(Block::byItem).toArray(Block[]::new));
        }
        if (!mod.getPlayer().blockPosition().equals(spot)) return new GetToBlockTask(spot);
        // the door panel can hide the target: swing it out of the way
        if (LookHelper.getReach(target).isEmpty() && System.currentTimeMillis() - lastUse > 2000) {
            lastUse = System.currentTimeMillis();
            LookHelper.lookAt(mod, spot);
            mod.getInputControls().tryPress(Input.CLICK_RIGHT);
        }
        return null;
    }

    private static BlockPos find(AltoClef mod, BlockPos target) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(target.offset(-2, 0, -2), target.offset(2, 1, 2))) {
            if (p.equals(target) || p.below().equals(target) || p.above().equals(target)) continue;
            if (!wet(mod, p.above()) || !open(mod, p) || !open(mod, p.above())) continue;
            double d = p.distSqr(target);
            if (d <= 9 && d < bestDist) {
                best = p.immutable();
                bestDist = d;
            }
        }
        return best;
    }
}
