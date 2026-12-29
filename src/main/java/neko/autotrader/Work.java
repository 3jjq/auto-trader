package neko.autotrader;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** What to do at one stop, one click at a time. */
abstract class Work {
	private static final int LEFT = 0;
	private static final int RIGHT = 1;
	/** Slots that always stay empty in the player's inventory. */
	static final int SPARE_SLOTS = 1;
	private static final String FULL = "Your inventory is full, one slot always stays free.";

	private record Click(int slot, int button, ContainerInput kind) {
	}

	final Trader trader;
	/** Null for work in the player's own inventory. */
	final Target target;
	private final Deque<Click> clicks = new ArrayDeque<>();
	private int pause;

	private Work(Trader trader, Target target) {
		this.trader = trader;
		this.target = target;
	}

	/** Checked before walking there. */
	abstract boolean hasWork(Minecraft mc);

	abstract String describe();

	/** Does the next action. True when there is nothing left to do here. */
	abstract boolean act(Minecraft mc, AbstractContainerMenu menu);

	boolean accepts(AbstractContainerMenu menu) {
		return !(menu instanceof MerchantMenu) && !(menu instanceof AbstractCraftingMenu);
	}

	/** A new menu is empty until the server has sent what is in it. */
	boolean isReady(AbstractContainerMenu menu) {
		return menu.getStateId() != 0;
	}

	final boolean tick(Minecraft mc, AbstractContainerMenu menu) {
		if (!clicks.isEmpty()) {
			Click click = clicks.poll();
			click(mc, menu, click.slot, click.button, click.kind);
			pause = Config.get().clickDelay;
			return false;
		}
		if (pause > 0) {
			pause--;
			return false;
		}
		pause = Config.get().clickDelay - 1;
		return act(mc, menu);
	}

	static void click(Minecraft mc, AbstractContainerMenu menu, int slot, int button, ContainerInput kind) {
		mc.gameMode.handleContainerInput(menu.containerId, slot, button, kind, mc.player);
	}

	/**
	 * Moves exactly {@code amount} items out of the slot to the other side of the container.
	 * Returns how many are on their way, which can be fewer: 0 means that there is no room.
	 */
	final int move(Minecraft mc, AbstractContainerMenu menu, Slot from, int amount, Predicate<Slot> into) {
		ItemStack stack = from.getItem().copy();
		if (amount >= stack.getCount() && Items.isMainSlot(from)) { // the other way round it would fill the hotbar
			click(mc, menu, from.index, LEFT, ContainerInput.QUICK_MOVE);
			return stack.getCount() - (from.getItem().is(stack.getItem()) ? from.getItem().getCount() : 0);
		}
		Slot to = place(menu, stack, into);
		if (to == null) {
			return 0;
		}
		int space = to.getMaxStackSize(stack) - to.getItem().getCount();
		amount = Math.min(Math.min(amount, stack.getCount()), space);
		int rest = stack.getCount() - amount;
		clicks.add(new Click(from.index, LEFT, ContainerInput.PICKUP));
		if (rest == 0 || amount == space) { // as much as fits, so one click puts it down
			clicks.add(new Click(to.index, LEFT, ContainerInput.PICKUP));
			if (rest > 0) {
				clicks.add(new Click(from.index, LEFT, ContainerInput.PICKUP));
			}
			return amount;
		}
		// Drop single items on whichever side needs fewer clicks.
		Slot singles = amount <= rest ? to : from;
		for (int i = 0; i < Math.min(amount, rest); i++) {
			clicks.add(new Click(singles.index, RIGHT, ContainerInput.PICKUP));
		}
		clicks.add(new Click(singles == to ? from.index : to.index, LEFT, ContainerInput.PICKUP));
		return amount;
	}

	/** Where to put the stack: on top of the same item if possible, otherwise into an empty slot. */
	static Slot place(AbstractContainerMenu menu, ItemStack stack, Predicate<Slot> into) {
		Slot empty = null;
		for (Slot slot : menu.slots) {
			if (into.test(slot) && slot.mayPlace(stack)) {
				ItemStack there = slot.getItem();
				if (ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < slot.getMaxStackSize(stack)) {
					return slot;
				}
				if (empty == null && there.isEmpty()) {
					empty = slot;
				}
			}
		}
		return empty;
	}

	/** Puts what is on the cursor into the inventory. What does not fit onto one stack stays for the next click. */
	static void putDown(Minecraft mc, AbstractContainerMenu menu) {
		Slot slot = place(menu, menu.getCarried(), Items::isStorageSlot);
		if (slot == null) {
			slot = place(menu, menu.getCarried(), Items::isMainSlot); // better in the hotbar than dropped
		}
		if (slot != null) {
			click(mc, menu, slot.index, LEFT, ContainerInput.PICKUP);
		}
	}

	// ---- Pick up ----

	static final class PickingUp extends Work {
		private final boolean wanted;

		PickingUp(Trader trader, Target target, boolean wanted) {
			super(trader, target);
			this.wanted = wanted;
		}

		/** True if any item has dropped below its limit. Then everything is filled up in one go. */
		static boolean isNeeded(Player player, Setup setup) {
			return setup.supplies.stream().anyMatch(s -> need(player, setup, s) > 0 && Items.count(player, s.item) < s.below);
		}

		private static int need(Player player, Setup setup, Setup.Supply supply) {
			if (supply.take > 0) {
				return supply.take - Items.count(player, supply.item);
			}
			return fillSlots(player, setup, supply) * Items.get(supply.item).getDefaultMaxStackSize() - Items.count(Items.storage(player), supply.item);
		}

		/**
		 * Slots for an item that fills the inventory. Several of them share the room equally, after the fixed amounts.
		 * shortcut: an item that runs out leaves its share empty, share by price if that ever wastes too many trips.
		 */
		private static int fillSlots(Player player, Setup setup, Setup.Supply supply) {
			List<Setup.Supply> filling = setup.supplies.stream().filter(s -> s.take <= 0).toList();
			int slots = -SPARE_SLOTS;
			for (ItemStack stack : Items.storage(player)) {
				slots += stack.isEmpty() || filling.stream().anyMatch(s -> stack.is(Items.get(s.item))) ? 1 : 0;
			}
			for (Setup.Supply fixed : setup.supplies) {
				if (fixed.take > 0) {
					slots -= Math.ceilDiv(Math.max(0, need(player, setup, fixed)), Items.get(fixed.item).getDefaultMaxStackSize());
				}
			}
			// At least one, so that a full inventory is reported instead of looking like nothing is needed.
			return Math.max(1, (slots + filling.size() - 1 - filling.indexOf(supply)) / filling.size());
		}

		private static int room(Player player, ItemStack stack) {
			return Items.room(player, stack, SPARE_SLOTS);
		}

		static boolean isFull(Player player, Setup setup) {
			return setup.supplies.stream().anyMatch(s -> need(player, setup, s) > 0 && room(player, Items.get(s.item).getDefaultInstance()) <= 0);
		}

		/** The first item that was needed but not found, or null. */
		static String missing(Player player, Setup setup) {
			return setup.supplies.stream().filter(s -> need(player, setup, s) > 0 && room(player, Items.get(s.item).getDefaultInstance()) > 0)
					.findFirst().map(s -> Items.name(s.item)).orElse(null);
		}

		@Override
		boolean hasWork(Minecraft mc) {
			return wanted && missing(mc.player, trader.setup()) != null;
		}

		@Override
		String describe() {
			return "Picking up items";
		}

		@Override
		boolean act(Minecraft mc, AbstractContainerMenu menu) {
			for (Setup.Supply supply : trader.setup().supplies) {
				int need = need(mc.player, trader.setup(), supply);
				Item item = Items.get(supply.item);
				if (need <= 0) {
					continue;
				}
				for (Slot slot : menu.slots) {
					if (!Items.isMainSlot(slot) && slot.getItem().is(item)) {
						int amount = Math.min(Math.min(need, slot.getItem().getCount()), room(mc.player, slot.getItem()));
						int moved = amount <= 0 ? 0 : move(mc, menu, slot, amount, Items::isStorageSlot);
						if (moved == 0) {
							continue;
						}
						trader.count(Trader.Step.PICK_UP, moved);
						return false;
					}
				}
			}
			return true;
		}
	}

	// ---- Store ----

	static final class Storing extends Work {
		/** Kinds that do not fit into this container. */
		private final Set<Item> refused = new HashSet<>();

		Storing(Trader trader, Target target) {
			super(trader, target);
		}

		/** How many of the item to put away. */
		private static int surplus(Player player, Setup setup, Set<String> stillNeeded, String item) {
			int count = Items.count(Items.storage(player), item);
			for (Setup.Store store : setup.stores) {
				if (store.item.equals(item)) {
					return Math.max(0, count - store.keep);
				}
			}
			return setup.storeCrafted && setup.made().contains(item) && !stillNeeded.contains(item) ? count : 0;
		}

		/** Items that pay for a trade, go into a recipe or are picked up. */
		private static Set<String> stillNeeded(Setup setup) {
			Set<String> needed = new HashSet<>();
			setup.supplies.forEach(s -> needed.add(s.item));
			for (Setup.Villager villager : setup.villagers) {
				for (Setup.Trade trade : villager.trades) {
					if (trade.on) {
						needed.add(trade.costA);
						if (trade.costB != null) {
							needed.add(trade.costB);
						}
					}
				}
			}
			Map<String, Recipes.Known> known = Recipes.known(Minecraft.getInstance());
			for (Setup.Craft craft : setup.crafts) {
				Recipes.Known recipe = known.get(craft.recipe);
				if (recipe != null) {
					setup.made().stream().filter(item -> recipe.uses(Items.get(item))).forEach(needed::add);
				}
			}
			return needed;
		}

		static boolean hasSurplus(Player player, Setup setup) {
			Set<String> needed = stillNeeded(setup);
			return Items.storage(player).stream()
					.anyMatch(stack -> !stack.isEmpty() && surplus(player, setup, needed, Items.id(stack.getItem())) > 0);
		}

		private Set<String> needed;

		@Override
		boolean hasWork(Minecraft mc) {
			return hasSurplus(mc.player, trader.setup());
		}

		@Override
		String describe() {
			return "Storing items";
		}

		@Override
		boolean act(Minecraft mc, AbstractContainerMenu menu) {
			if (needed == null) {
				needed = stillNeeded(trader.setup());
			}
			for (Slot slot : menu.slots) {
				ItemStack stack = slot.getItem();
				if (!Items.isStorageSlot(slot) || stack.isEmpty() || refused.contains(stack.getItem())) {
					continue;
				}
				Item item = stack.getItem();
				int amount = Math.min(stack.getCount(), surplus(mc.player, trader.setup(), needed, Items.id(item)));
				if (amount > 0) {
					int moved = move(mc, menu, slot, amount, other -> !Items.isMainSlot(other));
					if (moved == 0) {
						refused.add(item);
						continue;
					}
					trader.count(Trader.Step.STORE, moved);
					return false;
				}
			}
			return true;
		}
	}

	// ---- Trade ----

	static final class Trading extends Work {
		private static final int MAX_MISSES = 3;

		private final Setup.Villager villager;
		private boolean learned;
		private int next;
		private boolean selected;
		private int misses;

		Trading(Trader trader, Target.OfVillager target) {
			super(trader, target);
			villager = target.villager();
		}

		/** Updates the saved trades. Trades that are still the same keep their switch and price limit. */
		static void learn(Setup.Villager villager, MerchantOffers offers) {
			List<Setup.Trade> trades = new ArrayList<>();
			for (int i = 0; i < offers.size(); i++) {
				Setup.Trade trade = Setup.Trade.of(i, offers.get(i));
				villager.trades.stream().filter(trade::isSameAs).findFirst().ifPresent(old -> {
					trade.on = old.on;
					trade.maxPrice = old.maxPrice;
				});
				trades.add(trade);
			}
			villager.trades = trades;
		}

		@Override
		boolean hasWork(Minecraft mc) {
			// A price that went up falls again after a while, so having enough for the normal price is worth a visit.
			return villager.trades.stream().anyMatch(t -> t.on && Items.count(mc.player, t.costA) >= Math.min(t.countA, t.baseCountA)
					&& (t.costB == null || Items.count(mc.player, t.costB) >= t.countB));
		}

		@Override
		String describe() {
			return "Trading with " + villager.name;
		}

		@Override
		boolean accepts(AbstractContainerMenu menu) {
			return menu instanceof MerchantMenu;
		}

		@Override
		boolean isReady(AbstractContainerMenu menu) {
			return super.isReady(menu) && !((MerchantMenu) menu).getOffers().isEmpty();
		}

		@Override
		boolean act(Minecraft mc, AbstractContainerMenu open) {
			MerchantMenu menu = (MerchantMenu) open;
			if (!learned) {
				learn(villager, menu.getOffers());
				learned = true;
			}
			if (!menu.getCarried().isEmpty()) {
				putDown(mc, menu);
				return false;
			}
			if (selected) { // second half of a trade: take the result
				selected = false;
				misses = take(mc, menu, menu.getOffers().get(next)) ? 0 : misses + 1;
				if (misses >= MAX_MISSES) {
					misses = 0;
					next++;
				}
				return false;
			}
			while (next < villager.trades.size()) {
				Setup.Trade trade = villager.trades.get(next);
				if (trade.on && next < menu.getOffers().size() && canTrade(mc.player, menu, menu.getOffers().get(next), trade)) {
					menu.setSelectionHint(next);
					menu.tryMoveItems(next);
					mc.player.connection.send(new ServerboundSelectTradePacket(next));
					selected = true;
					return false;
				}
				next++;
			}
			for (int i = 0; i < 2; i++) { // left to the server, it would go into the hotbar
				if (menu.getSlot(i).hasItem()) {
					click(mc, menu, i, LEFT, ContainerInput.QUICK_MOVE);
				}
			}
			learn(villager, menu.getOffers()); // the prices may have changed, and new trades appear when it levels up
			return true;
		}

		private boolean canTrade(Player player, MerchantMenu menu, MerchantOffer offer, Setup.Trade trade) {
			if (offer.isOutOfStock()) {
				trader.problem(villager.name + " is sold out of " + trade.label + ".");
				return false;
			}
			if (trade.maxPrice > 0 && offer.getCostA().getCount() > trade.maxPrice) {
				trader.problem(trade.label + " costs more than your limit.");
				return false;
			}
			if (have(player, menu, offer.getCostA()) < offer.getCostA().getCount()
					|| !offer.getCostB().isEmpty() && have(player, menu, offer.getCostB()) < offer.getCostB().getCount()) {
				return false;
			}
			return true;
		}

		/** Trades as often as the payment allows, or only once if the results would not leave a slot free. */
		private boolean take(Minecraft mc, MerchantMenu menu, MerchantOffer offer) {
			ItemStack result = menu.getSlot(2).getItem().copy();
			if (result.isEmpty()) {
				return false;
			}
			int times = Math.min(offer.getMaxUses() - offer.getUses(), menu.getSlot(0).getItem().getCount() / Math.max(1, offer.getCostA().getCount()));
			if (!offer.getCostB().isEmpty()) {
				times = Math.min(times, menu.getSlot(1).getItem().getCount() / offer.getCostB().getCount());
			}
			int total = times * result.getCount();
			boolean all = total <= Items.room(mc.player, result, spare(mc.player, menu, offer, times))
					&& Items.quickMoveSparesHotbar(mc.player, result, total);
			if (!all && result.getCount() > Items.room(mc.player, result, spare(mc.player, menu, offer, 1))) {
				trader.problem(FULL);
				misses = MAX_MISSES; // no use trying this trade again
				return false;
			}
			int uses = offer.getUses();
			click(mc, menu, 2, LEFT, all ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP);
			trader.count(Trader.Step.TRADE, offer.getUses() - uses);
			return offer.getUses() > uses;
		}

		/**
		 * Slots the results must leave empty. While there is more to sell, the change may come back into the free slot:
		 * the next payment takes it out again. Otherwise a full inventory could never start selling.
		 */
		private static int spare(Player player, MerchantMenu menu, MerchantOffer offer, int times) {
			int back = leftOver(menu, offer, times);
			boolean more = Items.count(Items.storage(player), Items.id(offer.getCostA().getItem())) > 0;
			return more ? Math.max(SPARE_SLOTS, back) : SPARE_SLOTS + back;
		}

		/** Slots needed for the part of the payment that comes back afterwards. */
		private static int leftOver(MerchantMenu menu, MerchantOffer offer, int times) {
			return (menu.getSlot(0).getItem().getCount() > times * offer.getCostA().getCount() ? 1 : 0)
					+ (menu.getSlot(1).getItem().getCount() > times * offer.getCostB().getCount() ? 1 : 0);
		}

		private static int have(Player player, MerchantMenu menu, ItemStack cost) {
			int count = Items.count(player, Items.id(cost.getItem()));
			for (int i = 0; i < 2; i++) {
				count += menu.getSlot(i).getItem().is(cost.getItem()) ? menu.getSlot(i).getItem().getCount() : 0;
			}
			return count;
		}
	}

	// ---- Craft ----

	static final class Crafting extends Work {
		private static final int TIMEOUT = 60;
		/** Paper servers drop recipe clicks that come faster than five per second. */
		private static final int PLACE_DELAY = 5;

		private enum Stage { PLACE, WAIT, TAKEN, SINGLES }

		private final boolean atTable;
		private final Set<String> given = new HashSet<>();
		private Map<String, Recipes.Known> known;
		private Stage stage = Stage.PLACE;
		private Setup.Craft craft;
		private int allowed;
		private int before;
		private int waited;

		/** Small recipes are crafted in the inventory first, everything else at the table. */
		Crafting(Trader trader, Target target, boolean atTable) {
			super(trader, target);
			this.atTable = atTable;
		}

		@Override
		boolean hasWork(Minecraft mc) {
			if (atTable && target == null) {
				return false;
			}
			known = Recipes.known(mc);
			return pick(mc, mc.player.inventoryMenu) != null;
		}

		@Override
		String describe() {
			return craft == null ? "Crafting" : "Crafting " + Items.name(craft.item);
		}

		@Override
		boolean accepts(AbstractContainerMenu menu) {
			return menu instanceof CraftingMenu;
		}

		/** The first recipe on the list that can be crafted now. */
		private Setup.Craft pick(Minecraft mc, AbstractCraftingMenu menu) {
			for (Setup.Craft c : trader.setup().crafts) {
				if (given.contains(c.recipe) || !atTable && !c.small) {
					continue;
				}
				Recipes.Known recipe = known.get(c.recipe);
				if (recipe == null) {
					given.add(c.recipe);
					trader.problem("You have not unlocked the recipe for " + Items.name(c.item) + " here.");
					continue;
				}
				allowed = Recipes.craftable(menu, recipe, c.keep);
				if (allowed > 0) {
					return c;
				}
			}
			return null;
		}

		@Override
		boolean act(Minecraft mc, AbstractContainerMenu open) {
			AbstractCraftingMenu menu = (AbstractCraftingMenu) open;
			Slot result = menu.getResultSlot();
			waited += Config.get().clickDelay;
			switch (stage) {
				case PLACE -> {
					if (waited < PLACE_DELAY) {
						return false;
					}
					craft = pick(mc, menu);
					if (craft == null) {
						return true;
					}
					before = count(mc, menu);
					mc.gameMode.handlePlaceRecipe(menu.containerId, known.get(craft.recipe).entry().id(), true);
					go(Stage.WAIT);
				}
				case WAIT -> {
					// The grid arrives a moment after the result.
					if (result.hasItem() && waited > 3 && result.getItem().is(Items.get(craft.item))) {
						int batch = Math.min(allowed, smallestStack(menu));
						int fitting = fitting(mc, menu, result.getItem(), batch);
						if (fitting == 0) {
							giveUp(mc, menu, FULL);
						} else if (batch == smallestStack(menu) && fitting == batch
								&& Items.quickMoveSparesHotbar(mc.player, result.getItem(), batch * result.getItem().getCount())) {
							click(mc, menu, result.index, LEFT, ContainerInput.QUICK_MOVE);
							go(Stage.TAKEN);
						} else {
							allowed = fitting;
							go(Stage.SINGLES);
						}
					} else if (waited > TIMEOUT) {
						giveUp(mc, menu, "The server did not craft " + Items.name(craft.item) + ".");
					}
				}
				case TAKEN -> {
					if (menu.getInputGridSlots().stream().noneMatch(Slot::hasItem) || waited > TIMEOUT) {
						finishBatch(mc, menu);
					}
				}
				case SINGLES -> takeSingles(mc, menu, result);
			}
			return false;
		}

		/** Takes one result at a time, so that the items to keep are left in the grid. */
		private void takeSingles(Minecraft mc, AbstractCraftingMenu menu, Slot result) {
			ItemStack carried = menu.getCarried();
			boolean handFull = !carried.isEmpty() && result.hasItem() && carried.getCount() + result.getItem().getCount() > carried.getMaxStackSize();
			boolean finished = allowed <= 0 || waited > TIMEOUT;
			if (!carried.isEmpty() && (finished || handFull) && waited <= 2 * TIMEOUT) {
				putDown(mc, menu);
			} else if (finished) {
				finishBatch(mc, menu);
			} else if (result.hasItem()) {
				click(mc, menu, result.index, LEFT, ContainerInput.PICKUP);
				allowed--;
				waited = 0;
			}
		}

		/** How many of the crafts fit while one slot stays free and the rest of the ingredients can come back. */
		private static int fitting(Minecraft mc, AbstractCraftingMenu menu, ItemStack result, int crafts) {
			while (crafts > 0) {
				Map<Item, Integer> rest = new HashMap<>();
				for (Slot slot : menu.getInputGridSlots()) {
					if (slot.getItem().getCount() > crafts) {
						rest.merge(slot.getItem().getItem(), slot.getItem().getCount() - crafts, Integer::sum);
					}
				}
				int back = 0;
				for (Map.Entry<Item, Integer> entry : rest.entrySet()) {
					back += Math.ceilDiv(entry.getValue(), entry.getKey().getDefaultMaxStackSize());
				}
				if (crafts * result.getCount() <= Items.room(mc.player, result, SPARE_SLOTS + back)) {
					break;
				}
				crafts--;
			}
			return crafts;
		}

		private void finishBatch(Minecraft mc, AbstractCraftingMenu menu) {
			int made = count(mc, menu) - before;
			trader.count(Trader.Step.CRAFT, made);
			if (made <= 0) {
				giveUp(mc, menu, "Crafting " + Items.name(craft.item) + " did not work.");
			}
			clearGrid(mc, menu);
			go(Stage.PLACE);
		}

		private void giveUp(Minecraft mc, AbstractCraftingMenu menu, String why) {
			given.add(craft.recipe);
			trader.problem(why);
			clearGrid(mc, menu);
			go(Stage.PLACE);
		}

		/** Left to the server, the rest of the ingredients would go into the hotbar. */
		private static void clearGrid(Minecraft mc, AbstractCraftingMenu menu) {
			for (Slot slot : menu.getInputGridSlots()) {
				if (slot.hasItem()) {
					click(mc, menu, slot.index, LEFT, ContainerInput.QUICK_MOVE);
				}
			}
		}

		private void go(Stage next) {
			stage = next;
			waited = 0;
		}

		private int count(Minecraft mc, AbstractCraftingMenu menu) {
			return Items.count(mc.player, craft.item) + (menu.getCarried().is(Items.get(craft.item)) ? menu.getCarried().getCount() : 0);
		}

		private static int smallestStack(AbstractCraftingMenu menu) {
			return menu.getInputGridSlots().stream().filter(Slot::hasItem).mapToInt(slot -> slot.getItem().getCount()).min().orElse(0);
		}
	}
}
