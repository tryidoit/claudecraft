package adris.altoclef.tasks.construction;

import net.minecraft.world.phys.Vec3;
import adris.altoclef.tasks.movement.GetWithinRangeOfBlockTask;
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
public final class AirPocket {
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
    /** Set while the pocket is steering the player itself. */
    boolean busy;
    /** Last time the pocket held keys, so the swim-up reflex leaves them alone. */
    public static long steeringMs;

    void release(AltoClef mod) {
        if (!busy) return;
        busy = false;
        mod.getInputControls().release(Input.SNEAK);
        mod.getInputControls().release(Input.MOVE_FORWARD);
        mod.getInputControls().release(Input.JUMP);
    }

    /** The middle of the cell, shifted off a door's panel so the player drops past it instead of standing on it. */
    private static Vec3 aim(AltoClef mod, BlockPos p) {
        double x = p.getX() + 0.5, z = p.getZ() + 0.5;
        var shape = mod.getWorld().getBlockState(p).getCollisionShape(mod.getWorld(), p);
        if (mod.getWorld().getBlockState(p).getBlock() instanceof DoorBlock && !shape.isEmpty()) {
            x -= (shape.bounds().getCenter().x - 0.5) * 0.3;
            z -= (shape.bounds().getCenter().z - 0.5) * 0.3;
        }
        return new Vec3(x, p.getY(), z);
    }

    private static double horizontal(AltoClef mod, BlockPos p) {
        Vec3 a = aim(mod, p);
        return Math.hypot(mod.getPlayer().getX() - a.x, mod.getPlayer().getZ() - a.z);
    }

    Task step(AltoClef mod, BlockPos target) {
        if (mod.getPlayer().getAirSupply() < mod.getPlayer().getMaxAirSupply() / 4) {
            release(mod);
            return null;
        }
        boolean placed = spot != null && mod.getWorld().getBlockState(spot).getBlock() instanceof DoorBlock;
        if (!placed) {
            // every way out of here but sinkAndPlace must let go of the keys
            release(mod);
            for (BlockPos p : BlockPos.betweenClosed(target.offset(-2, 0, -2), target.offset(2, 1, 2))) {
                BlockState door = mod.getWorld().getBlockState(p);
                if (door.getBlock() instanceof DoorBlock && door.getValue(DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
                        && p.distSqr(target) <= 9) {
                    spot = p.immutable();
                    return null;
                }
            }
            if (!tooSlow(mod, target)) return null;
            spot = find(mod, target);
            if (spot == null) return null;
            Item[] doors = ItemHelper.WOOD_DOOR;
            if (!mod.getItemStorage().hasItem(doors)) return TaskCatalogue.getItemTask("wooden_door", 1);
            if (!mod.getWorld().getBlockState(spot.below()).isFaceSturdy(mod.getWorld(), spot.below(), Direction.UP))
                return new PlaceStructureBlockTask(spot.below());
            return sinkAndPlace(mod, doors);
        }
        if (!mod.getPlayer().blockPosition().equals(spot) || !mod.getPlayer().onGround()) {
            double far = horizontal(mod, spot);
            if (far > 3) return new GetWithinRangeOfBlockTask(spot.above(3), 2);
            moveOver(mod, far);
            return null;
        }
        release(mod);
        if (LookHelper.getReach(target).isEmpty() && System.currentTimeMillis() - lastUse > 2000) {
            lastUse = System.currentTimeMillis();
            LookHelper.lookAt(mod, spot);
            mod.getInputControls().tryPress(Input.CLICK_RIGHT);
        }
        return null;
    }

    /** Walk over the column, then sneak to sink down it. */
    private void moveOver(AltoClef mod, double far) {
        busy = true;
        steeringMs = System.currentTimeMillis();
        mod.getInputControls().release(Input.JUMP);
        if (far > 0.08) {
            LookHelper.lookAt(mod, new Vec3(aim(mod, spot).x, mod.getPlayer().getEyeY(), aim(mod, spot).z));
            mod.getInputControls().hold(Input.MOVE_FORWARD);
        } else {
            mod.getInputControls().release(Input.MOVE_FORWARD);
        }
        if (mod.getPlayer().isInWater() && !mod.getPlayer().onGround()) mod.getInputControls().hold(Input.SNEAK);
        else mod.getInputControls().release(Input.SNEAK);
    }

    private Task sinkAndPlace(AltoClef mod, Item[] doors) {
        double far = horizontal(mod, spot);
        if (far > 3) return new GetWithinRangeOfBlockTask(spot.above(3), 2);
        boolean below = mod.getPlayer().getY() < spot.getY() + 2;
        if (!below && LookHelper.getReach(spot.below(), Direction.UP).isPresent() && mod.getSlotHandler().forceEquipItem(doors)) {
            release(mod);
            busy = true;
            LookHelper.lookAt(mod, spot.below(), Direction.UP);
            if (System.currentTimeMillis() - lastUse > 500) {
                lastUse = System.currentTimeMillis();
                mod.getInputControls().tryPress(Input.CLICK_RIGHT);
            }
            return null;
        }
        moveOver(mod, far);
        if (below && far < 0.9) {
            mod.getInputControls().release(Input.SNEAK);
            mod.getInputControls().hold(Input.JUMP);
        } else {
            mod.getInputControls().release(Input.JUMP);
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
