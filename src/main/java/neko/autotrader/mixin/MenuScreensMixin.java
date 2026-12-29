package neko.autotrader.mixin;

import neko.autotrader.AutoTrader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MenuScreens.class)
abstract class MenuScreensMixin {
	/** Containers opened by the mod work in the background, so no screen flashes up and the mod's menu can stay open. */
	@Inject(method = "create", at = @At("HEAD"), cancellable = true)
	private static void autoTrader$inBackground(MenuType<?> type, Minecraft mc, int id, Component title, CallbackInfo ci) {
		if (AutoTrader.TRADER.takeMenu(mc, type, id)) {
			ci.cancel();
		}
	}
}
