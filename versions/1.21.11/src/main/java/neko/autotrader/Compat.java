package neko.autotrader;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;

/** The one call that differs between the Minecraft versions by more than its name. */
final class Compat {
	private Compat() {
	}

	static void interact(Minecraft mc, EntityHitResult hit) {
		if (!mc.gameMode.interactAt(mc.player, hit.getEntity(), hit, InteractionHand.MAIN_HAND).consumesAction()) {
			mc.gameMode.interact(mc.player, hit.getEntity(), InteractionHand.MAIN_HAND);
		}
	}
}
