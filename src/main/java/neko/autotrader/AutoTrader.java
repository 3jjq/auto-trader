package neko.autotrader;

import baritone.api.BaritoneAPI;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class AutoTrader implements ClientModInitializer {
	static final String ID = "auto-trader";
	public static final Trader TRADER = new Trader();

	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
	static final KeyMapping MENU_KEY = new KeyMapping("key.auto-trader.menu", InputConstants.KEY_J, CATEGORY);
	static final KeyMapping STOP_KEY = new KeyMapping("key.auto-trader.stop", InputConstants.KEY_DELETE, CATEGORY);

	private static final int SUPPLY_COLOR = 0xFF35E0FF;
	private static final int STORE_COLOR = 0xFF5CFF9D;
	private static final int TABLE_COLOR = 0xFFFFC857;
	private static final int VILLAGER_COLOR = 0xFFB48CFF;
	private static final double MARK_RANGE = 64;

	private static boolean baritoneReady;

	@Override
	public void onInitializeClient() {
		KeyMappingHelper.registerKeyMapping(MENU_KEY);
		KeyMappingHelper.registerKeyMapping(STOP_KEY);
		ClientTickEvents.START_CLIENT_TICK.register(AutoTrader::tick);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "status"), (g, delta) -> drawHud(g));
	}

	private static void tick(Minecraft mc) {
		if (!baritoneReady && mc.player != null) {
			// Without this, bundled Baritone treats plain chat messages such as "stop" as commands.
			BaritoneAPI.getSettings().chatControl.value = false;
			baritoneReady = true;
		}
		while (MENU_KEY.consumeClick()) {
			if (mc.gui.screen() == null && mc.player != null) {
				Selector.finish(mc);
			}
		}
		while (STOP_KEY.consumeClick()) {
			TRADER.stop(mc, "Stopped.");
		}
		TRADER.tick(mc);
		if (mc.player == null) {
			Selector.cancel();
		} else if (Config.get().showMarks || Selector.isActive()) {
			drawMarks(mc, Config.get().setup(mc));
		}
	}

	private static void drawMarks(Minecraft mc, Setup setup) {
		for (int i = 0; i < setup.supplySpots.size(); i++) {
			mark(mc, setup.supplySpots.get(i), "Supply " + (i + 1), SUPPLY_COLOR);
		}
		for (int i = 0; i < setup.storeSpots.size(); i++) {
			mark(mc, setup.storeSpots.get(i), "Storage " + (i + 1), STORE_COLOR);
		}
		if (setup.table != null) {
			mark(mc, setup.table, "Crafting", TABLE_COLOR);
		}
		for (Setup.Villager villager : setup.villagers) {
			Entity entity = new Target.OfVillager(villager).find(mc);
			if (entity != null) {
				Gizmos.cuboid(entity.getBoundingBox().inflate(0.05), GizmoStyle.stroke(VILLAGER_COLOR, 2)).setAlwaysOnTop();
			}
		}
		BlockPos target = Selector.isActive() ? Selector.target(mc) : null;
		if (target != null) {
			Gizmos.cuboid(box(mc, target).inflate(0.03), GizmoStyle.stroke(0xFFFFFFFF, 4)).setAlwaysOnTop();
		}
	}

	private static AABB box(Minecraft mc, BlockPos pos) {
		return new AABB(pos).minmax(new AABB(Target.otherHalf(mc.level, pos)));
	}

	private static void mark(Minecraft mc, Setup.Spot spot, String label, int color) {
		Vec3 eye = mc.player.getEyePosition();
		if (spot.pos().distToCenterSqr(eye) > MARK_RANGE * MARK_RANGE) {
			return;
		}
		Gizmos.cuboid(box(mc, spot.pos()).inflate(0.015), GizmoStyle.strokeAndFill(color, 2, color & 0xFFFFFF | 0x20000000)).setAlwaysOnTop();
		if (spot.pos().distToCenterSqr(eye) < 12 * 12) {
			Gizmos.billboardTextOverBlock(label, spot.pos(), 0, color, 0.32F);
		}
	}

	private static void drawHud(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return;
		}
		if (Selector.isActive()) {
			String title = Selector.title();
			String help = "Right click: add or remove     Left click: done";
			String line = Selector.message().isEmpty() ? help : Selector.message();
			int width = Math.max(mc.font.width(title), Math.max(mc.font.width(help), mc.font.width(line))) + 24;
			int left = (g.guiWidth() - width) / 2;
			int bottom = Selector.message().isEmpty() ? 36 : 48;
			g.fill(left, 6, left + width, bottom, 0xD010141C);
			g.fill(left, 6, left + width, 8, FlatButton.ACCENT);
			g.centeredText(mc.font, title, g.guiWidth() / 2, 13, 0xFFFFFFFF);
			g.centeredText(mc.font, help, g.guiWidth() / 2, 25, 0xFF8B94A7);
			if (!Selector.message().isEmpty()) {
				g.centeredText(mc.font, line, g.guiWidth() / 2, 37, 0xFF5CFF9D);
			}
		} else if (Config.get().showStatus && TRADER.state() != Trader.State.IDLE && !(mc.gui.screen() instanceof MenuScreen)) {
			String text = "Auto Trader  " + TRADER.action();
			int width = mc.font.width(text) + 12;
			g.fill(6, 6, 6 + width, 24, 0xB010141C);
			g.fill(6, 23, 6 + width, 24, FlatButton.ACCENT);
			g.text(mc.font, text, 12, 11, 0xFFFFFFFF, false);
		}
	}
}
