package dev.claudecraft.mixin;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Minecraft.class)
public class AttackMixin {
  // stops vanilla from cancelling the bot's mining while the mouse is not held
  @Inject(method="continueAttack", at=@At("HEAD"), cancellable=true)
  private void cc$mining(boolean down, CallbackInfo ci) { if (dev.claudecraft.Bot.mining) ci.cancel(); }
}
