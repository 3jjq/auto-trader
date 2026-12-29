package neko.autotrader;

import neko.autotrader.Trader.State;
import neko.autotrader.Trader.Step;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

final class MenuScreen extends Panel {
	private static final int ROWS = 5;
	private static final int ROW = 22;
	private static final int LIST_Y = 82;
	private static final int FOOTER_Y = 216;
	private static final int MAX_AMOUNT = 2304;

	enum Tab {
		OVERVIEW("Overview", null), PICK_UP("Pick Up", Step.PICK_UP), TRADE("Trade", Step.TRADE), CRAFT("Craft", Step.CRAFT),
		STORE("Store", Step.STORE), SETTINGS("Settings", null);

		final String label;
		final Step step;

		Tab(String label, Step step) {
			this.label = label;
			this.step = step;
		}
	}

	private static Tab tab = Tab.OVERVIEW;
	/** Pick Up and Store: shows the containers instead of the items. */
	private static boolean containers;
	private static int page;
	private static int villagerIndex;

	private final Trader trader = AutoTrader.TRADER;
	private final Config config = Config.get();
	private Setup setup;
	private int tradesShown;

	MenuScreen() {
		super("Auto Trader");
	}

	@Override
	protected void init() {
		super.init();
		setup = config.setup(minecraft);
		int spare = INNER - 4 * (Tab.values().length - 1);
		for (Tab t : Tab.values()) {
			spare -= font.width(t.label);
		}
		int x = 0;
		for (Tab t : Tab.values()) {
			int w = t == Tab.SETTINGS ? INNER - x : font.width(t.label) + spare / Tab.values().length;
			add(x, 24, w, 16, t.label, () -> open(t), () -> true, () -> tab == t);
			x += w + 4;
		}
		switch (tab) {
			case OVERVIEW -> initOverview();
			case PICK_UP -> {
				initPlaces(setup.supplies.size(), setup.supplySpots, Selector.Kind.SUPPLY, "Add Items", this::pickSupplies);
				if (!containers) {
					initSupplies();
				}
			}
			case TRADE -> initTrades();
			case CRAFT -> initCrafts();
			case STORE -> {
				initPlaces(setup.stores.size(), setup.storeSpots, Selector.Kind.STORE, "Add Items", this::pickStores);
				if (!containers) {
					initStores();
				}
			}
			case SETTINGS -> initSettings();
		}
	}

	private void open(Tab next) {
		tab = next;
		page = 0;
		containers = false;
		rebuildWidgets();
	}

	private boolean canEdit() {
		return trader.state() != State.RUNNING;
	}

	// ---- Overview ----

	private void initOverview() {
		int w = (INNER - 18) / 4;
		for (Step step : Step.values()) {
			int x = step.ordinal() * (w + 6);
			addRenderableWidget(new FlatButton(left + PAD + x, top + 46, w, 40, (step.ordinal() + 1) + "  " + step.label,
					() -> open(Tab.values()[step.ordinal() + 1]), () -> true, () -> trader.step() == step) {
				@Override
				void drawLabel(GuiGraphicsExtractor g, int color) {
					g.centeredText(font, getMessage(), getX() + getWidth() / 2, getY() + 9, WHITE);
					String missing = Checks.missing(setup, step);
					String state = missing == null ? "not used" : missing.isEmpty() ? "ready" : "no " + missing.replaceFirst("^a ", "");
					g.centeredText(font, state, getX() + getWidth() / 2, getY() + 23, missing == null ? GRAY : missing.isEmpty() ? GREEN : YELLOW);
				}
			});
		}
		int third = (INNER - 12) / 3;
		add(0, 92, third, 20, "Start", () -> trader.start(minecraft), () -> trader.state() != State.RUNNING, () -> false);
		add(third + 6, 92, third, 20, "Pause", () -> trader.pause(minecraft, "Paused. Press Start to go on."), () -> trader.state() == State.RUNNING, () -> false);
		add(2 * (third + 6), 92, INNER - 2 * (third + 6), 20, "Stop", () -> trader.stop(minecraft, "Stopped."), () -> trader.state() != State.IDLE, () -> false);
	}

	private void drawOverview(GuiGraphicsExtractor g) {
		int y = 122;
		row(g, y, "Now", trader.action());
		row(g, y + 12, "Picked up", items(Step.PICK_UP));
		row(g, y + 24, "Trades made", number(Step.TRADE));
		row(g, y + 36, "Crafted", items(Step.CRAFT));
		row(g, y + 48, "Stored", items(Step.STORE));
		long time = trader.secondsRun();
		row(g, y + 60, "Time", String.format(Locale.ROOT, "%d:%02d:%02d, round %d", time / 3600, time / 60 % 60, time % 60,
				trader.rounds() + (trader.state() == State.IDLE ? 0 : 1)));
		g.fill(left + PAD, top + y + 74, left + PAD + INNER, top + y + 75, 0xFF232A38);
		String footer = trader.message().isEmpty() ? "Moving yourself always takes back control." : trader.message();
		g.textWithWordWrap(font, Component.literal(footer), left + PAD, top + y + 80, INNER, trader.message().isEmpty() ? GRAY : YELLOW, false);
	}

	private String number(Step step) {
		return String.format(Locale.ROOT, "%,d", trader.done.getOrDefault(step, 0));
	}

	private String items(Step step) {
		return number(step) + (trader.done.getOrDefault(step, 0) == 1 ? " item" : " items");
	}

	private void row(GuiGraphicsExtractor g, int y, String label, String value) {
		text(g, label, 0, y, GRAY);
		textRight(g, fit(value, INNER - 80), INNER, y, WHITE);
	}

	// ---- Lists ----

	private int pages(int size) {
		return Math.max(1, (size + ROWS - 1) / ROWS);
	}

	/** Runs {@code row} for the entries on this page with their y position, and adds the page buttons if needed. */
	private <T> void initRows(List<T> entries, BiConsumer<T, Integer> row) {
		page = Math.clamp(page, 0, pages(entries.size()) - 1);
		for (int i = 0; i < ROWS && page * ROWS + i < entries.size(); i++) {
			row.accept(entries.get(page * ROWS + i), LIST_Y + i * ROW);
		}
		if (pages(entries.size()) > 1) {
			add(INNER - 44, 194, 20, 16, "<", () -> turn(-1), () -> page > 0, () -> false);
			add(INNER - 20, 194, 20, 16, ">", () -> turn(1), () -> page < pages(entries.size()) - 1, () -> false);
		}
	}

	private void turn(int by) {
		page = Math.max(0, page + by);
		rebuildWidgets();
	}

	private <T> void removeButton(List<T> list, T entry, int y) {
		add(INNER - 18, y + 1, 16, 16, "x", () -> {
			list.remove(entry);
			config.save();
			rebuildWidgets();
		}, this::canEdit, () -> false);
	}

	/** A small box for typing a number, where {@code zero} stands for 0 unless it is null. Nothing is changed while the text in it is not a valid number. */
	private void number(int x, int y, int w, String zero, int min, String name, IntSupplier value, IntConsumer setter) {
		EditBox box = new EditBox(font, left + PAD + x + 4, top + y + 5, w - 8, 10, Component.literal(name));
		box.setMaxLength(4);
		box.setValue(value.getAsInt() == 0 && zero != null ? zero : String.valueOf(value.getAsInt()));
		box.setResponder(text -> {
			Integer typed = text.matches("\\d{1,4}") ? Integer.valueOf(text) : text.isEmpty() || text.equals(zero) ? Integer.valueOf(0) : null;
			boolean valid = typed != null && typed >= min && typed <= MAX_AMOUNT;
			box.setTextColor(valid ? WHITE : 0xFFFF7A85);
			if (valid) {
				setter.accept(typed);
			}
		});
		box.active = canEdit();
		box.setEditable(canEdit());
		addFlat(box);
	}

	private <T> void drawRows(GuiGraphicsExtractor g, List<T> entries, BiConsumer<T, Integer> row, String empty) {
		for (int i = 0; i < ROWS && page * ROWS + i < entries.size(); i++) {
			int y = LIST_Y + i * ROW;
			g.fill(left + PAD, top + y - 1, left + PAD + INNER, top + y + ROW - 3, 0xFF171C27);
			row.accept(entries.get(page * ROWS + i), y);
		}
		if (entries.isEmpty()) {
			g.textWithWordWrap(font, Component.literal(empty), left + PAD, top + LIST_Y + 6, INNER, GRAY, false);
		}
		if (pages(entries.size()) > 1) {
			textRight(g, (page + 1) + " / " + pages(entries.size()), INNER - 50, 198, GRAY);
		}
	}

	private void icon(GuiGraphicsExtractor g, String id, int count, int x, int y) {
		ItemStack stack = new ItemStack(Items.get(id), Math.max(1, count));
		g.item(stack, left + PAD + x, top + y + 1);
		g.itemDecorations(font, stack, left + PAD + x, top + y + 1);
	}

	private void footer(GuiGraphicsExtractor g, String text) {
		text(g, trader.state() == State.RUNNING ? "Pause or stop to change this." : text, 0, FOOTER_Y, INNER, trader.state() == State.RUNNING ? YELLOW : GRAY);
	}

	// ---- Pick Up and Store ----

	private void initPlaces(int items, List<Setup.Spot> spots, Selector.Kind kind, String addLabel, Runnable pick) {
		add(0, 46, 70, 20, "Items (" + items + ")", () -> show(false), () -> true, () -> !containers);
		add(74, 46, 94, 20, "Containers (" + spots.size() + ")", () -> show(true), () -> true, () -> containers);
		if (!containers) {
			add(INNER - 110, 46, 110, 20, addLabel, pick, this::canEdit, () -> false);
			return;
		}
		add(INNER - 110, 46, 110, 20, "Select in World", () -> Selector.begin(minecraft, kind), this::canEdit, () -> false);
		initRows(spots, (spot, y) -> removeButton(spots, spot, y));
	}

	private void show(boolean what) {
		containers = what;
		page = 0;
		rebuildWidgets();
	}

	private void drawContainers(GuiGraphicsExtractor g, List<Setup.Spot> spots, String empty) {
		drawRows(g, spots, (spot, y) -> {
			BlockPos pos = spot.pos();
			boolean loaded = minecraft.level.getChunkSource().hasChunk(spot.x() >> 4, spot.z() >> 4);
			Item item = minecraft.level.getBlockState(pos).getBlock().asItem();
			icon(g, loaded && Target.isContainer(minecraft.level, pos) ? Items.id(item) : "minecraft:barrier", 1, 3, y);
			String name = !loaded ? "Far away" : Target.isContainer(minecraft.level, pos) ? Target.blockName(minecraft.level, pos) : "Gone";
			text(g, name, 24, y + 6, 100, WHITE);
			text(g, spot.toString(), 130, y + 6, 90, GRAY);
			textRight(g, (int) Math.sqrt(pos.distToCenterSqr(minecraft.player.position())) + "m", INNER - 26, y + 6, GRAY);
		}, empty);
		footer(g, "They are used in this order.");
	}

	private void pickSupplies() {
		pickItems("Items to pick up", setup.supplies, s -> s.item, Setup.Supply::new);
	}

	private void pickStores() {
		pickItems("Items to store", setup.stores, s -> s.item, Setup.Store::new);
	}

	private <T> void pickItems(String title, List<T> list, Function<T, String> id, Function<Item, T> create) {
		List<PickScreen.Entry> entries = PickScreen.items(minecraft.player).stream().map(item -> {
			String wanted = Items.id(item);
			return new PickScreen.Entry(item.getDefaultInstance(), List.of(), () -> list.stream().anyMatch(e -> id.apply(e).equals(wanted)), () -> {
				if (!list.removeIf(e -> id.apply(e).equals(wanted))) {
					list.add(create.apply(item));
				}
			});
		}).toList();
		minecraft.gui.setScreen(new PickScreen(title, entries, ""));
	}

	private void initSupplies() {
		initRows(setup.supplies, (supply, y) -> {
			number(INNER - 116, y + 1, 40, "max", 0, "Take up to", () -> supply.take, v -> supply.take = v);
			number(INNER - 68, y + 1, 40, null, 1, "When below", () -> supply.below, v -> supply.below = v);
			removeButton(setup.supplies, supply, y);
		});
	}

	private void drawSupplies(GuiGraphicsExtractor g) {
		if (!setup.supplies.isEmpty()) {
			textRight(g, "Take up to", INNER - 76, 71, GRAY);
			text(g, "If below", INNER - 66, 71, GRAY);
		}
		drawRows(g, setup.supplies, (supply, y) -> {
			icon(g, supply.item, 1, 3, y);
			text(g, Items.name(supply.item), 24, y + 6, INNER - 146, WHITE);
		}, "Add the items it should carry, for example sticks to sell. Then select the containers they are in.");
		footer(g, "max: fills your inventory, not the hotbar.");
	}

	private void initStores() {
		initRows(setup.stores, (store, y) -> {
			number(INNER - 68, y + 1, 40, null, 0, "Keep", () -> store.keep, v -> store.keep = v);
			removeButton(setup.stores, store, y);
		});
		toggle(0, 194, 150, 16, "Store Results", () -> setup.storeCrafted, v -> setup.storeCrafted = v);
	}

	private void drawStores(GuiGraphicsExtractor g) {
		if (!setup.stores.isEmpty()) {
			text(g, "Keep", INNER - 66, 71, GRAY);
		}
		drawRows(g, setup.stores, (store, y) -> {
			icon(g, store.item, 1, 3, y);
			text(g, Items.name(store.item), 24, y + 6, INNER - 100, WHITE);
		}, "What it buys and crafts is stored by itself. Add other items to store here.");
		footer(g, "Results: what it buys or crafts and no longer needs.");
	}

	// ---- Trade ----

	private Setup.Villager villager() {
		villagerIndex = Math.clamp(villagerIndex, 0, Math.max(0, setup.villagers.size() - 1));
		return setup.villagers.isEmpty() ? null : setup.villagers.get(villagerIndex);
	}

	private void initTrades() {
		Setup.Villager villager = villager();
		add(INNER - 100, 46, 100, 20, "Select Villagers", () -> Selector.begin(minecraft, Selector.Kind.VILLAGER), this::canEdit, () -> false);
		if (villager == null) {
			return;
		}
		tradesShown = villager.trades.size();
		if (setup.villagers.size() > 1) {
			add(0, 46, 16, 20, "<", () -> turnVillager(-1));
			add(INNER - 150, 46, 16, 20, ">", () -> turnVillager(1));
		}
		add(INNER - 124, 46, 20, 20, "x", () -> {
			setup.villagers.remove(villager);
			config.save();
			rebuildWidgets();
		}, this::canEdit, () -> false);
		initRows(villager.trades, (trade, y) -> {
			number(INNER - 82, y + 1, 34, "any", 0, "Max price", () -> trade.maxPrice, v -> trade.maxPrice = v);
			add(INNER - 42, y + 1, 40, 16, trade.on ? "ON" : "OFF", () -> {
				trade.on = !trade.on;
				config.save();
				rebuildWidgets();
			}, this::canEdit, () -> trade.on);
		});
	}

	private void turnVillager(int by) {
		villagerIndex = Math.floorMod(villagerIndex + by, setup.villagers.size());
		page = 0;
		rebuildWidgets();
	}

	private void drawTrades(GuiGraphicsExtractor g) {
		Setup.Villager villager = villager();
		if (villager == null) {
			drawRows(g, List.of(), (none, y) -> { }, "Press Select Villagers, then right click every villager it should trade with. You can pick the trades here afterwards.");
			return;
		}
		boolean several = setup.villagers.size() > 1;
		int x = several ? 22 : 0;
		String count = several ? " (" + (villagerIndex + 1) + "/" + setup.villagers.size() + ")" : "";
		int width = INNER - 128 - x - (several ? 26 : 0);
		text(g, fit(villager.name, width - font.width(count)) + count, x, 48, WHITE);
		text(g, villager.spot.toString(), x, 58, width, GRAY);
		if (!villager.trades.isEmpty()) {
			textRight(g, "Max price", INNER - 42, 71, GRAY);
		}
		drawRows(g, villager.trades, (trade, y) -> {
			icon(g, trade.costA, trade.countA, 3, y);
			if (trade.costB != null) {
				icon(g, trade.costB, trade.countB, 23, y);
			}
			text(g, "->", 44, y + 6, GRAY);
			icon(g, trade.result, trade.resultCount, 58, y);
			text(g, trade.label, 80, y + 6, INNER - 82 - 84, trade.on ? WHITE : GRAY);
		}, "This villager had nothing to trade. Remove it and select it again later.");
		footer(g, "Max price: skips the trade if it costs more.");
	}

	// ---- Craft ----

	private void initCrafts() {
		add(0, 46, 100, 20, "Add Recipes", this::pickRecipes, this::canEdit, () -> false);
		add(INNER - 100, 46, 100, 20, "Select Table", () -> Selector.begin(minecraft, Selector.Kind.TABLE), this::canEdit, () -> false);
		initRows(setup.crafts, (craft, y) -> {
			number(INNER - 82, y + 1, 40, null, 0, "Keep", () -> craft.keep, v -> craft.keep = v);
			add(INNER - 38, y + 1, 16, 16, "^", () -> {
				int i = setup.crafts.indexOf(craft);
				Collections.swap(setup.crafts, i, i - 1);
				config.save();
				rebuildWidgets();
			}, () -> canEdit() && setup.crafts.indexOf(craft) > 0, () -> false);
			removeButton(setup.crafts, craft, y);
		});
	}

	private void pickRecipes() {
		List<PickScreen.Entry> entries = new ArrayList<>();
		for (Recipes.Known recipe : Recipes.known(minecraft).values()) {
			entries.add(new PickScreen.Entry(recipe.result(), recipe.toCraft().from,
					() -> setup.crafts.stream().anyMatch(c -> c.recipe.equals(recipe.key())), () -> {
				if (!setup.crafts.removeIf(c -> c.recipe.equals(recipe.key()))) {
					setup.crafts.add(recipe.toCraft());
				}
			}));
		}
		minecraft.gui.setScreen(new PickScreen("Recipes to craft", entries,
				"Your recipe book is empty. Minecraft unlocks a recipe once you have held one of its ingredients."));
	}

	private void drawCrafts(GuiGraphicsExtractor g) {
		text(g, "Table", 108, 48, GRAY);
		text(g, setup.table == null ? "not set" : setup.table.toString(), 108, 58, 80, setup.table == null ? YELLOW : WHITE);
		if (!setup.crafts.isEmpty()) {
			text(g, "Keep", INNER - 80, 71, GRAY);
		}
		drawRows(g, setup.crafts, (craft, y) -> {
			icon(g, craft.item, 1, 3, y);
			text(g, Items.name(craft.item), 24, y + 6, 100, WHITE);
			List<String> kinds = craft.from.stream().distinct().limit(4).toList();
			for (int i = 0; i < kinds.size(); i++) {
				icon(g, kinds.get(i), Collections.frequency(craft.from, kinds.get(i)), 128 + i * 19, y);
			}
		}, "Add what it should craft, for example emerald blocks. Recipes come from your recipe book.");
		footer(g, "Keep: this many of each ingredient are not used up.");
	}

	// ---- Settings ----

	private void initSettings() {
		toggle(0, 46, INNER, 20, "Repeat", () -> config.repeat, v -> config.repeat = v);
		slider(70, (config.waitSeconds - 5) / (Config.MAX_WAIT - 5.0),
				v -> config.waitSeconds = 5 + (int) Math.round(v * (Config.MAX_WAIT - 5) / 5) * 5,
				() -> "Look Again After: " + (config.waitSeconds < 60 ? config.waitSeconds + " seconds"
						: String.format(Locale.ROOT, "%d:%02d minutes", config.waitSeconds / 60, config.waitSeconds % 60)));
		slider(94, (config.clickDelay - 1) / (Config.MAX_DELAY - 1.0),
				v -> config.clickDelay = 1 + (int) Math.round(v * (Config.MAX_DELAY - 1)),
				() -> String.format(Locale.ROOT, "Time Between Clicks: %.2f seconds", config.clickDelay / 20.0));
		slider(118, config.stopAtHearts / Config.MAX_HEARTS,
				v -> config.stopAtHearts = Math.round(v * Config.MAX_HEARTS * 2) / 2.0,
				() -> "Stop at Low Health: " + (config.stopAtHearts == 0 ? "OFF" : String.format(Locale.ROOT, "%.1f hearts", config.stopAtHearts)));
		int half = (INNER - 6) / 2;
		toggle(0, 142, half, 20, "Show Marks", () -> config.showMarks, v -> config.showMarks = v);
		toggle(half + 6, 142, INNER - half - 6, 20, "Status on Screen", () -> config.showStatus, v -> config.showStatus = v);
	}

	private void drawSettings(GuiGraphicsExtractor g) {
		g.textWithWordWrap(font, Component.literal("Look Again: how long it waits when there is nothing to do, for example until the villagers restock. "
				+ "Raise the time between clicks if a server is slow or complains. It only walks: it never breaks or places a block."),
				left + PAD, top + 170, INNER, GRAY, false);
	}

	private void toggle(int x, int y, int w, int h, String label, BooleanSupplier value, Consumer<Boolean> setter) {
		add(x, y, w, h, label + ": " + (value.getAsBoolean() ? "ON" : "OFF"), () -> {
			setter.accept(!value.getAsBoolean());
			config.save();
			rebuildWidgets();
		}, () -> true, value);
	}

	private void slider(int y, double value, DoubleConsumer apply, Supplier<String> label) {
		addRenderableWidget(new FlatSlider(left + PAD, top + y, INNER, 20, value, apply, label));
	}

	// ---- Screen ----

	@Override
	void drawContent(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		String state = switch (trader.state()) {
			case IDLE -> "Idle";
			case RUNNING -> trader.step() == null ? "Waiting" : "Running";
			case PAUSED -> "Paused";
		};
		textRight(g, state, INNER, 10, trader.state() == State.RUNNING ? GREEN : trader.state() == State.PAUSED ? YELLOW : GRAY);
		switch (tab) {
			case OVERVIEW -> drawOverview(g);
			case PICK_UP -> {
				if (containers) {
					drawContainers(g, setup.supplySpots, "Press Select in World, then right click the containers with the items to pick up.");
				} else {
					drawSupplies(g);
				}
			}
			case TRADE -> drawTrades(g);
			case CRAFT -> drawCrafts(g);
			case STORE -> {
				if (containers) {
					drawContainers(g, setup.storeSpots, "Press Select in World, then right click every container to fill. When one is full it goes on to the next.");
				} else {
					drawStores(g);
				}
			}
			case SETTINGS -> drawSettings(g);
		}
	}

	@Override
	public void tick() {
		// A villager was read or levelled up while the list is open.
		if (tab == Tab.TRADE && villager() != null && villager().trades.size() != tradesShown) {
			rebuildWidgets();
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double sideways, double amount) {
		if (tab != Tab.OVERVIEW && tab != Tab.SETTINGS && amount != 0) {
			turn(amount > 0 ? -1 : 1);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, sideways, amount);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!(getFocused() instanceof EditBox)) { // while typing, the keys belong to the text field
			if (AutoTrader.MENU_KEY.matches(event)) {
				onClose();
				return true;
			}
			if (AutoTrader.STOP_KEY.matches(event)) {
				trader.stop(minecraft, "Stopped.");
				return true;
			}
		}
		return super.keyPressed(event);
	}
}
