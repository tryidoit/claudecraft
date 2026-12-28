package dev.claudecraft;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;

/** Calls that differ between Minecraft 26.3 and 26.4, written so one source compiles on both. */
public final class Shim {
  public static int clamp(int v, int lo, int hi) { return v < lo ? lo : Math.min(v, hi); }
  public static long clamp(long v, long lo, long hi) { return v < lo ? lo : Math.min(v, hi); }
  public static float clamp(float v, float lo, float hi) { return v < lo ? lo : Math.min(v, hi); }
  public static double clamp(double v, double lo, double hi) { return v < lo ? lo : Math.min(v, hi); }

  public static CompletableFuture<Suggestions> suggest(Iterable<String> all, SuggestionsBuilder b) {
    String typed = b.getRemainingLowerCase();
    for (String s : all) if (s.toLowerCase().startsWith(typed)) b.suggest(s);
    return b.buildFuture();
  }
  public static CompletableFuture<Suggestions> suggest(Stream<String> all, SuggestionsBuilder b) { return suggest(all.toList(), b); }

  public static MapColor mapColor(DyeColor c) {
    return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(c.getSerializedName() + "_wool")).defaultMapColor();
  }

  public static ClipContext.Block fallClip() {
    for (ClipContext.Block b : ClipContext.Block.values()) if (b.name().startsWith("FALL")) return b;
    return ClipContext.Block.COLLIDER;
  }

  @SuppressWarnings("deprecation")
  public static boolean isWater(Fluid f) { return f.builtInRegistryHolder().is(FluidTags.WATER); }
  @SuppressWarnings("deprecation")
  public static boolean isLava(Fluid f) { return f.builtInRegistryHolder().is(FluidTags.LAVA); }
  public static boolean same(Fluid a, Fluid b) { return a == b || isWater(a) && isWater(b) || isLava(a) && isLava(b); }
  public static boolean flowingWater(FluidState s) { return isWater(s.getType()) && !s.isSource(); }
}
