package neko.autotrader.mixin;

import neko.autotrader.Selector;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While selecting, the mouse buttons select instead of opening or breaking things. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void autoTrader$select(CallbackInfo ci) {
		if (Selector.isActive()) {
			Selector.click((Minecraft) (Object) this);
			ci.cancel();
		}
	}

	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void autoTrader$doneSelecting(CallbackInfoReturnable<Boolean> cir) {
		if (Selector.isActive()) {
			Selector.finish((Minecraft) (Object) this);
			cir.setReturnValue(false);
		}
	}
}
