package neko.autotrader;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;

/** Picks containers, villagers and the crafting table in the world: right click selects, left click is done. */
public final class Selector {
	enum Kind {
		SUPPLY("supply containers"), STORE("storage containers"), TABLE("a crafting table"), VILLAGER("villagers");

		final String label;

		Kind(String label) {
			this.label = label;
		}
	}

	private static final double BLOCK_RANGE = 32;

	private static Kind kind;
	private static String message = "";

	private Selector() {
	}

	static void begin(Minecraft mc, Kind what) {
		kind = what;
		message = "";
		mc.gui.setScreen(null);
	}

	public static boolean isActive() {
		return kind != null;
	}

	static void cancel() {
		kind = null;
	}

	static String message() {
		return message;
	}

	static void say(String text) {
		message = text;
	}

	static String title() {
		return "Select " + kind.label;
	}

	public static void finish(Minecraft mc) {
		kind = null;
		mc.gui.setScreen(new MenuScreen());
	}

	/** The block that would be selected now, or null. Blocks can be selected from far away. */
	static BlockPos target(Minecraft mc) {
		if (kind == Kind.VILLAGER || !(mc.player.pick(BLOCK_RANGE, 1, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
			return null;
		}
		BlockPos pos = hit.getBlockPos();
		if (kind == Kind.TABLE ? !Target.isTable(mc.level, pos) : !Target.isContainer(mc.level, pos)) {
			return null;
		}
		return BlockPos.min(pos, Target.otherHalf(mc.level, pos)); // both halves of a double chest are one container
	}

	public static void click(Minecraft mc) {
		Config config = Config.get();
		Setup setup = config.setup(mc);
		if (kind == Kind.VILLAGER) {
			clickVillager(mc, setup);
		} else {
			BlockPos pos = target(mc);
			if (pos == null) {
				message = kind == Kind.TABLE ? "That is not a crafting table." : "That is not a container it can use.";
				return;
			}
			Setup.Spot spot = Setup.Spot.of(pos);
			String name = Target.blockName(mc.level, pos) + " at " + spot;
			if (kind == Kind.TABLE) {
				setup.table = spot;
				message = name + " selected.";
			} else {
				List<Setup.Spot> spots = kind == Kind.SUPPLY ? setup.supplySpots : setup.storeSpots;
				if (spots.remove(spot)) {
					message = name + " removed.";
				} else {
					spots.add(spot);
					message = name + " added.";
				}
			}
		}
		config.save();
	}

	private static void clickVillager(Minecraft mc, Setup setup) {
		if (!(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof AbstractVillager entity)) {
			message = "Go up to a villager and right click it.";
			return;
		}
		String name = entity.getName().getString();
		if (setup.villagers.removeIf(v -> v.uuid.equals(entity.getStringUUID()))) {
			message = name + " removed.";
			return;
		}
		Setup.Villager villager = new Setup.Villager();
		villager.uuid = entity.getStringUUID();
		villager.name = name;
		villager.spot = Setup.Spot.of(entity.blockPosition());
		setup.villagers.add(villager);
		message = name + " added. Reading its trades...";
		AutoTrader.TRADER.readTrades(mc, hit, villager);
	}
}
