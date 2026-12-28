package dev.claudecraft.mixin;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(KeyMapping.class)
public interface KeyAccess {
  @Accessor("clickCount") int cc$clicks();
  @Accessor("clickCount") void cc$setClicks(int n);
}
