package neko.autotrader;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.trading.MerchantOffer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Everything selected in one world and dimension. Plain fields, because it is saved as JSON. */
final class Setup {
	List<Supply> supplies = new ArrayList<>();
	List<Spot> supplySpots = new ArrayList<>();
	List<Villager> villagers = new ArrayList<>();
	List<Craft> crafts = new ArrayList<>();
	Spot table;
	boolean storeCrafted = true;
	List<Store> stores = new ArrayList<>();
	List<Spot> storeSpots = new ArrayList<>();

	/** An item to take out of the supply containers whenever there are fewer than {@code below}: up to {@code take}, or 0 to fill the inventory. */
	static final class Supply {
		String item;
		int take;
		int below = 64;

		Supply() {
		}

		Supply(Item item) {
			this.item = Items.id(item);
		}
	}

	/** An item to put away, except for the {@code keep} that stay in the inventory. */
	static final class Store {
		String item;
		int keep;

		Store() {
		}

		Store(Item item) {
			this.item = Items.id(item);
		}
	}

	record Spot(int x, int y, int z) {
		static Spot of(BlockPos pos) {
			return new Spot(pos.getX(), pos.getY(), pos.getZ());
		}

		BlockPos pos() {
			return new BlockPos(x, y, z);
		}

		@Override
		public String toString() {
			return x + ", " + y + ", " + z;
		}
	}

	static final class Villager {
		String uuid;
		String name;
		Spot spot;
		List<Trade> trades = new ArrayList<>();
	}

	static final class Trade {
		int index;
		String costA;
		/** The price when last seen, and what it is without extra demand or discounts. */
		int countA;
		int baseCountA;
		/** Null if the trade has only one price. */
		String costB;
		int countB;
		String result;
		int resultCount;
		String label;
		boolean on;
		/** Highest accepted number of the first item. 0 accepts any price. */
		int maxPrice;

		static Trade of(int index, MerchantOffer offer) {
			Trade trade = new Trade();
			trade.index = index;
			trade.costA = Items.id(offer.getCostA().getItem());
			trade.costB = offer.getCostB().isEmpty() ? null : Items.id(offer.getCostB().getItem());
			trade.countB = offer.getCostB().getCount();
			trade.result = Items.id(offer.getResult().getItem());
			trade.resultCount = offer.getResult().getCount();
			trade.label = Items.describe(offer.getResult());
			trade.countA = offer.getCostA().getCount();
			trade.baseCountA = offer.getBaseCostA().getCount();
			return trade;
		}

		boolean isSameAs(Trade other) {
			return index == other.index && costA.equals(other.costA) && Objects.equals(costB, other.costB)
					&& result.equals(other.result) && label.equals(other.label);
		}
	}

	static final class Craft {
		/** Identifies the recipe, see {@link Recipes}. */
		String recipe;
		String item;
		/** The first possible item of every ingredient, for display. */
		List<String> from = new ArrayList<>();
		/** Fits the 2x2 grid of the inventory, so it needs no crafting table. */
		boolean small;
		/** How many of each ingredient are left alone. */
		int keep;
	}

	/** Drops whatever a hand-edited or outdated file got wrong. */
	void sanitize() {
		supplies = Items.clean(supplies, s -> Items.exists(s.item));
		supplySpots = Items.clean(supplySpots, s -> true);
		villagers = Items.clean(villagers, v -> v.uuid != null && v.spot != null && v.name != null);
		villagers.forEach(v -> v.trades = Items.clean(v.trades, t -> t.label != null && Items.exists(t.costA) && Items.exists(t.result)
				&& (t.costB == null || Items.exists(t.costB))));
		crafts = Items.clean(crafts, c -> c.recipe != null && Items.exists(c.item));
		crafts.forEach(c -> c.from = Items.clean(c.from, Items::exists));
		stores = Items.clean(stores, s -> Items.exists(s.item));
		storeSpots = Items.clean(storeSpots, s -> true);
	}

	/** Everything it buys or crafts. */
	Set<String> made() {
		Set<String> made = new HashSet<>();
		crafts.forEach(c -> made.add(c.item));
		villagers.forEach(v -> v.trades.stream().filter(t -> t.on).forEach(t -> made.add(t.result)));
		return made;
	}
}
