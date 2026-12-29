package neko.autotrader;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plays the mod in a real client and world. -Ponly=a,b picks scenarios. */
public final class AutoTraderTest implements FabricClientGameTest {
	private static final int PACE = 15;
	private static final BlockPos SUPPLY = new BlockPos(-6, 61, 0);
	private static final BlockPos TABLE = new BlockPos(6, 61, 0);
	private static final BlockPos STORE_1 = new BlockPos(6, 61, 6);
	private static final BlockPos STORE_2 = new BlockPos(9, 61, 6);
	private static final BlockPos VILLAGER = new BlockPos(0, 61, 8);
	private static final String STICKS = "{buy:{id:stick,count:32},sell:{id:emerald,count:1},maxUses:99}";

	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	private Minecraft client;
	private boolean watchSlots;
	private int lowestFree;
	private boolean hotbarTouched;

	@Override
	public void runTest(ClientGameTestContext ctx) {
		context = ctx;
		Map<String, Runnable> all = new LinkedHashMap<>();
		all.put("loop", this::loop);
		all.put("fill", this::fill);
		all.put("keep", this::keep);
		all.put("small", this::smallRecipes);
		all.put("amounts", this::amounts);
		all.put("overflow", this::overflow);
		all.put("freeslot", this::freeSlot);
		all.put("fullstart", this::fullStart);
		all.put("prices", this::prices);
		all.put("walking", this::walkingVillager);
		all.put("blocked", this::blocked);
		all.put("controls", this::controls);
		all.put("menu", this::menu);
		String wanted = System.getProperty("autotrader.scenarios", "");
		List<String> failed = new ArrayList<>();
		ctx.getInput().resizeWindow(1280, 720);
		try (TestSingleplayerContext w = ctx.worldBuilder().create()) {
			world = w;
			ctx.runOnClient(mc -> {
				client = mc;
				mc.options.framerateLimit().set(30);
				mc.options.pauseOnLostFocus = false;
			});
			ctx.waitTicks(40);
			all.forEach((name, scenario) -> {
				if (!wanted.isEmpty() && !List.of(wanted.split(",")).contains(name)) {
					return;
				}
				long start = System.currentTimeMillis();
				try {
					reset();
					scenario.run();
					log("PASS " + name + " (" + (System.currentTimeMillis() - start) / 1000 + "s)");
				} catch (AssertionError | RuntimeException error) {
					failed.add(name);
					log("FAIL " + name + ": " + error + " | " + status());
					ctx.takeScreenshot("fail-" + name);
				}
				ctx.runOnClient(mc -> trader().stop(mc, ""));
			});
		}
		if (!failed.isEmpty()) {
			throw new AssertionError("Failed scenarios: " + failed);
		}
	}

	// ---- Scenarios ----

	/** Everything together: sticks out of a double chest, emeralds from the villager, blocks into the barrel. */
	private void loop() {
		cmd("setblock -6 61 0 chest[type=left,facing=east]");
		cmd("setblock -6 61 1 chest[type=right,facing=east]");
		for (int i = 0; i < 18; i++) {
			cmd("item replace block -6 61 " + i / 9 + " container." + i % 9 + " with stick 64");
		}
		cmd("fill -3 61 -4 -3 63 5 stone"); // a wall to walk around
		villager(STICKS, "{buy:{id:emerald,count:1},sell:{id:arrow,count:16},maxUses:99}");
		select(Selector.Kind.SUPPLY, SUPPLY);
		select(Selector.Kind.SUPPLY, SUPPLY.south());
		check(setup().supplySpots.isEmpty(), "both halves of a double chest are the same container");
		select(Selector.Kind.SUPPLY, SUPPLY);
		select(Selector.Kind.STORE, STORE_1);
		select(Selector.Kind.TABLE, TABLE);
		selectVillager();
		check(setup().villagers.getFirst().trades.size() == 2, "trades were read: " + Selector.message());
		client(mc -> {
			setup().villagers.getFirst().trades.getFirst().on = true;
			setup().supplies.add(new Setup.Supply(net.minecraft.world.item.Items.STICK));
		});
		recipe("emerald_block", "minecraft:emerald_block");
		start();
		until("sold everything", 6000, () -> stored(STORE_1, "emerald_block") == 4);
		tick(10);
		check(stored(STORE_1, "emerald_block") == 4, "4 emerald blocks stored, got " + stored(STORE_1, "emerald_block"));
		check(count("emerald") == 0 && count("stick") == 0 && count("arrow") == 0, "nothing left over");
		check(trader().done.get(Trader.Step.TRADE) == 36, "36 trades counted: " + trader().done);
		check(trader().done.get(Trader.Step.CRAFT) == 4 && trader().done.get(Trader.Step.STORE) == 4, "crafted and stored are counted: " + trader().done);
		// More sticks turn up while it waits.
		cmd("item replace block -6 61 0 container.0 with stick 32");
		until("noticed the new sticks", 1500, () -> count("emerald") == 1);
	}

	/** With no amounts set: fills all but one slot and the hotbar, sells everything at an uneven price, stores the result. */
	private void fill() {
		cmd("setblock -6 61 0 chest[type=left,facing=east]");
		cmd("setblock -6 61 1 chest[type=right,facing=east]");
		for (int i = 0; i < 30; i++) {
			cmd("item replace block -6 61 " + i / 15 + " container." + i % 15 + " with tripwire_hook 64");
		}
		cmd("item replace entity @p container.0 with diamond_sword");
		villager("{buy:{id:tripwire_hook,count:7},sell:{id:emerald,count:1},maxUses:999}");
		select(Selector.Kind.SUPPLY, SUPPLY);
		select(Selector.Kind.STORE, STORE_1);
		select(Selector.Kind.TABLE, TABLE);
		selectVillager();
		recipe("emerald_block", "minecraft:emerald_block");
		client(mc -> {
			setup().villagers.getFirst().trades.getFirst().on = true;
			setup().supplies.add(new Setup.Supply(net.minecraft.world.item.Items.TRIPWIRE_HOOK));
		});
		watchSlots = true;
		oneRound();
		watchSlots = false;
		check(trader().done.get(Trader.Step.PICK_UP) == 26 * 64, "filled 26 slots: " + trader().done);
		check(count("tripwire_hook") == 5 && trader().done.get(Trader.Step.TRADE) == 237, "sold everything: " + count("tripwire_hook") + " left, " + trader().done);
		check(stored(STORE_1, "emerald_block") == 26 && count("emerald") == 3, "stored the blocks: " + stored(STORE_1, "emerald_block") + ", " + count("emerald"));
		check(lowestFree >= 1, "one slot stayed free, lowest was " + lowestFree);
		check(!hotbarTouched, "nothing went into the hotbar");
	}

	private void keep() {
		cmd("give @p emerald 100");
		cmd("give @p iron_ingot 7");
		select(Selector.Kind.TABLE, TABLE);
		recipe("emerald_block", "minecraft:emerald_block");
		client(mc -> setup().crafts.getFirst().keep = 20);
		oneRound();
		check(count("emerald_block") == 8 && count("emerald") == 28, "8 blocks and 28 emeralds: " + count("emerald_block") + ", " + count("emerald"));
	}

	/** Planks into sticks without a table, then sticks and coal into torches: one recipe feeds the next. */
	private void smallRecipes() {
		cmd("give @p oak_planks 8");
		cmd("give @p coal 64");
		recipe("stick", "minecraft:stick");
		recipe("torch", "minecraft:torch");
		select(Selector.Kind.STORE, STORE_1);
		oneRound();
		check(stored(STORE_1, "torch") == 64 && count("stick") == 0, "64 torches stored, sticks used: " + stored(STORE_1, "torch") + ", " + count("stick"));
	}

	private void amounts() {
		cmd("item replace block -6 61 0 container.5 with stick 64");
		cmd("item replace block -6 61 0 container.7 with paper 64");
		cmd("item replace entity @p container.9 with dirt 64");
		select(Selector.Kind.SUPPLY, SUPPLY);
		select(Selector.Kind.STORE, STORE_1);
		client(mc -> {
			supply(net.minecraft.world.item.Items.STICK, 10, 10);
			supply(net.minecraft.world.item.Items.PAPER, 50, 5);
			Setup.Store dirt = new Setup.Store(net.minecraft.world.item.Items.DIRT);
			dirt.keep = 13;
			setup().stores.add(dirt);
		});
		oneRound();
		check(count("stick") == 10 && count("paper") == 50, "exact amounts: " + count("stick") + ", " + count("paper"));
		check(count("dirt") == 13 && stored(STORE_1, "dirt") == 51, "13 dirt kept: " + count("dirt"));
		cmd("clear @p paper 20");
		oneRound();
		check(count("paper") == 30, "30 paper is not below 5, so nothing is picked up: " + count("paper"));
	}

	private void overflow() {
		for (int i = 0; i < 27; i++) {
			cmd("item replace block 6 61 6 container." + i + " with " + (i == 4 ? "dirt 60" : "cobblestone 64"));
			cmd("item replace block 9 61 6 container." + i + " with " + (i == 4 ? "dirt 60" : "cobblestone 64"));
		}
		cmd("item replace entity @p container.9 with dirt 7");
		select(Selector.Kind.STORE, STORE_1);
		select(Selector.Kind.STORE, STORE_2);
		client(mc -> setup().stores.add(new Setup.Store(net.minecraft.world.item.Items.DIRT)));
		oneRound();
		check(stored(STORE_1, "dirt") == 64 && stored(STORE_2, "dirt") == 63, "fills the first, then the second");
		cmd("item replace entity @p container.9 with dirt 10");
		oneRound();
		check(count("dirt") == 9 && trader().message().contains("full"), "says that everything is full: " + trader().message());
	}

	/** Fills all but a few slots, then does everything that could fill the rest. One slot has to stay empty all the time. */
	private void freeSlot() {
		villager("{buy:{id:emerald,count:1},sell:{id:arrow,count:16},maxUses:99}");
		for (int i = 0; i < 32; i++) {
			cmd("item replace entity @p container." + i + " with cobblestone 64");
		}
		cmd("item replace entity @p container.9 with emerald_block 3");
		cmd("item replace entity @p container.10 with emerald 30");
		for (int i = 0; i < 9; i++) {
			cmd("item replace block -6 61 0 container." + i + " with stick 64");
		}
		select(Selector.Kind.SUPPLY, SUPPLY);
		selectVillager();
		recipe("emerald", "minecraft:emerald");
		client(mc -> {
			supply(net.minecraft.world.item.Items.STICK, 100, 100);
			setup().villagers.getFirst().trades.getFirst().on = true;
		});
		watchSlots = true;
		oneRound();
		watchSlots = false;
		check(count("stick") == 100, "100 sticks: " + count("stick"));
		check(count("arrow") == 64, "bought one stack, which is all that fits: " + count("arrow"));
		check(lowestFree >= 1, "one slot stayed free, lowest was " + lowestFree);
		check(trader().message().contains("free"), "says why it stopped: " + trader().message());
	}

	/** Only one slot free from the start: using up a stack makes the room for what it turns into. */
	private void fullStart() {
		villager(STICKS);
		for (int i = 0; i < 35; i++) {
			cmd("item replace entity @p container." + i + " with cobblestone 64");
		}
		cmd("item replace entity @p container.9 with stick 64");
		selectVillager();
		client(mc -> setup().villagers.getFirst().trades.getFirst().on = true);
		watchSlots = true;
		oneRound();
		watchSlots = false;
		check(count("emerald") == 2 && lowestFree >= 1, "sold the sticks: " + count("emerald") + " emeralds, lowest free " + lowestFree);
	}

	private void prices() {
		villager("{buy:{id:stick,count:32},sell:{id:emerald,count:1},maxUses:99}",
				"{buy:{id:emerald,count:5},buyB:{id:book,count:1},sell:{id:enchanted_book,count:1,components:{stored_enchantments:{mending:1}}},maxUses:2}");
		cmd("give @p stick 64");
		cmd("give @p emerald 64");
		cmd("give @p book 5");
		selectVillager();
		client(mc -> {
			Setup.Trade sticks = setup().villagers.getFirst().trades.getFirst();
			sticks.on = true;
			sticks.maxPrice = 20;
		});
		check(setup().villagers.getFirst().trades.getLast().label.startsWith("Mending"), "books are named: " + setup().villagers.getFirst().trades.getLast().label);
		oneRound();
		check(count("stick") == 64 && trader().message().contains("limit"), "too expensive: " + trader().message());
		client(mc -> {
			setup().villagers.getFirst().trades.getFirst().on = false;
			setup().villagers.getFirst().trades.getLast().on = true;
		});
		oneRound();
		check(count("enchanted_book") == 2 && count("emerald") == 54 && count("book") == 3, "two books bought: " + count("enchanted_book") + ", " + count("emerald"));
		check(trader().message().contains("sold out"), "sold out: " + trader().message());
	}

	private void walkingVillager() {
		cmd("fill -4 61 4 4 61 12 oak_fence");
		cmd("fill -3 61 5 3 61 11 air");
		villager(STICKS);
		cmd("data merge entity @e[type=villager,limit=1] {NoAI:0b}");
		cmd("give @p stick 320");
		tp(0, 9);
		selectVillager();
		client(mc -> setup().villagers.getFirst().trades.getFirst().on = true);
		cmd("setblock 0 61 4 air");
		cmd("setblock 0 61 4 oak_fence_gate[facing=north]");
		tp(0, -4);
		oneRound();
		check(count("emerald") == 10, "traded through the gate: " + count("emerald"));
	}

	/** Things that do not work are skipped with a reason, and the rest goes on. */
	private void blocked() {
		cmd("item replace block -6 61 0 container.0 with stick 64");
		cmd("item replace entity @p container.9 with dirt 5");
		select(Selector.Kind.SUPPLY, SUPPLY);
		select(Selector.Kind.STORE, STORE_2);
		select(Selector.Kind.STORE, STORE_1);
		cmd("fill -8 60 -2 -4 63 2 stone keep");
		cmd("setblock 9 61 6 air");
		client(mc -> {
			supply(net.minecraft.world.item.Items.STICK, 64, 64);
			setup().stores.add(new Setup.Store(net.minecraft.world.item.Items.DIRT));
		});
		oneRound();
		check(trader().message().contains("cannot be reached") && trader().message().contains("is gone"), "says why: " + trader().message());
		check(stored(STORE_1, "dirt") == 5, "the working container was still used");
	}

	private void controls() {
		cmd("item replace block -6 61 0 container.0 with stick 64");
		select(Selector.Kind.SUPPLY, SUPPLY);
		client(mc -> trader().start(mc));
		check(state() == Trader.State.IDLE && trader().message().equals("Pick Up still needs items."), "explains what is missing: " + trader().message());
		client(mc -> supply(net.minecraft.world.item.Items.STICK, 64, 64));
		tp(6, 3);
		start();
		tick(20);
		context.getInput().holdKeyFor(o -> o.keyUp, 2);
		check(state() == Trader.State.PAUSED, "a movement key pauses");
		tick(10);
		check(context.computeOnClient(mc -> mc.player.getDeltaMovement().horizontalDistance()) < 0.01, "stands still when paused");
		context.getInput().pressKey(AutoTrader.MENU_KEY);
		context.waitForScreen(MenuScreen.class);
		context.clickScreenButton("Start");
		until("got the sticks with the menu open", 1000, () -> count("stick") == 64);
		check(context.computeOnClient(mc -> mc.gui.screen() instanceof MenuScreen), "the menu stays open while it works");
		context.setScreen(() -> null);
		context.getInput().pressKey(AutoTrader.STOP_KEY);
		tick(2);
		check(state() == Trader.State.IDLE, "the stop key stops");
		start();
		cmd("damage @p 12");
		tick(10);
		check(state() == Trader.State.IDLE && trader().message().contains("health"), "stops at low health: " + trader().message());
		// The player's own chests still open normally.
		tp(-4, 0);
		look(Vec3.atCenterOf(SUPPLY));
		context.getInput().pressKey(o -> o.keyUse);
		tick(10);
		check(context.computeOnClient(mc -> mc.gui.screen() != null && !(mc.gui.screen() instanceof MenuScreen)), "containers open normally by hand");
		context.setScreen(() -> null);
	}

	/** Clicks through the whole menu. The pictures are looked at afterwards. */
	private void menu() {
		villager(STICKS, "{buy:{id:emerald,count:1},sell:{id:arrow,count:16},maxUses:99}",
				"{buy:{id:emerald,count:5},buyB:{id:book,count:1},sell:{id:enchanted_book,count:1,components:{stored_enchantments:{mending:1}}},maxUses:2}");
		cmd("give @p stick 64");
		cmd("give @p emerald 20");
		cmd("recipe give @p *");
		tick(10);
		context.getInput().pressKey(AutoTrader.MENU_KEY);
		context.waitForScreen(MenuScreen.class);
		context.clickScreenButton("Pick Up");
		shot("empty");
		context.clickScreenButton("Add Items");
		context.waitForScreen(PickScreen.class);
		clickCell(0);
		clickCell(1);
		check(setup().supplies.size() == 2, "two items added by clicking");
		clickCell(1);
		check(setup().supplies.size() == 1 && setup().supplies.getFirst().item.equals("minecraft:stick"), "clicking again removes it");
		clickCell(1);
		shot("items");
		context.clickScreenButton("Done");
		context.waitForScreen(MenuScreen.class);
		shot("pickup");
		context.clickScreenButton("Containers (0)");
		context.clickScreenButton("Select in World");
		check(Selector.isActive(), "selecting");
		tp(-3, 0);
		look(Vec3.atCenterOf(SUPPLY));
		context.getInput().pressKey(o -> o.keyUse);
		tick(3);
		check(setup().supplySpots.size() == 1, "a real right click selects: " + Selector.message());
		check(context.computeOnClient(mc -> mc.gui.screen() == null), "and does not open the chest");
		shot("select");
		context.getInput().pressKey(o -> o.keyAttack);
		context.waitForScreen(MenuScreen.class);
		shot("containers");
		context.setScreen(() -> null);
		selectVillager();
		context.setScreen(MenuScreen::new);
		context.clickScreenButton("Trade");
		context.clickScreenButton("OFF");
		check(setup().villagers.getFirst().trades.getFirst().on, "trade switched on");
		shot("trade");
		context.clickScreenButton("Craft");
		context.clickScreenButton("Add Recipes");
		context.waitForScreen(PickScreen.class);
		context.getInput().typeChars("block of emerald");
		tick(2);
		clickCell(0);
		shot("recipes");
		check(setup().crafts.size() == 1 && setup().crafts.getFirst().item.equals("minecraft:emerald_block"), "searched and added");
		context.clickScreenButton("Done");
		context.waitForScreen(MenuScreen.class);
		client(mc -> setup().table = Setup.Spot.of(TABLE));
		shot("craft");
		context.clickScreenButton("Store");
		client(mc -> setup().stores.add(new Setup.Store(net.minecraft.world.item.Items.EMERALD)));
		client(mc -> {
			setup().storeSpots.add(Setup.Spot.of(STORE_1));
			setup().storeSpots.add(Setup.Spot.of(STORE_2));
		});
		context.setScreen(MenuScreen::new);
		shot("store");
		context.clickScreenButton("Settings");
		shot("settings");
		context.clickScreenButton("Overview");
		context.clickScreenButton("Start");
		tick(30);
		shot("overview");
		context.setScreen(() -> null);
		tick(5);
		shot("hud");
		client(mc -> trader().stop(mc, "Stopped."));
		context.setScreen(MenuScreen::new);
		context.getInput().resizeWindow(640, 480);
		shot("small");
		context.getInput().resizeWindow(1280, 720);
		context.setScreen(() -> null);
	}

	// ---- Helpers ----

	/** Flat stone floor at y=60 with empty containers, no mobs and nothing selected. */
	private void reset() {
		context.setScreen(() -> null);
		context.runOnClient(mc -> {
			Config c = Config.get();
			c.setups.clear();
			c.repeat = true;
			c.waitSeconds = 5;
			c.clickDelay = 2;
			c.stopAtHearts = 5;
			Selector.cancel();
		});
		watchSlots = false;
		lowestFree = 27;
		hotbarTouched = false;
		cmd("gamemode survival @p");
		cmd("difficulty peaceful");
		cmd("gamerule advance_time false");
		cmd("time set noon");
		cmd("kill @e[type=!player]");
		cmd("fill -14 61 -14 14 70 14 air");
		cmd("fill -14 58 -14 14 60 14 stone");
		cmd("setblock -6 61 0 chest[facing=east]");
		cmd("setblock 6 61 0 crafting_table");
		cmd("setblock 6 61 6 barrel");
		cmd("setblock 9 61 6 barrel");
		cmd("kill @e[type=item]");
		cmd("clear @p");
		cmd("recipe take @p *");
		cmd("effect give @p instant_health 1 10 true");
		tp(0, 0);
		tick(10);
	}

	private void villager(String... trades) {
		cmd("summon villager " + VILLAGER.getX() + ".5 61 " + VILLAGER.getZ() + ".5 {NoAI:1b,VillagerData:{profession:fletcher,level:5,type:plains},Xp:250,Offers:{Recipes:["
				+ String.join(",", trades) + "]}}");
		tick(5);
	}

	private void select(Selector.Kind kind, BlockPos pos) {
		tp(pos.getX() + (pos.getX() < 0 ? 3 : 0), pos.getX() < 0 ? pos.getZ() : pos.getZ() - 3);
		look(Vec3.atCenterOf(pos));
		client(mc -> {
			Selector.begin(mc, kind);
			Selector.click(mc);
			Selector.cancel();
		});
	}

	private void selectVillager() {
		tick(2);
		Vec3 eye = context.computeOnClient(mc -> villagerEntity(mc).getEyePosition());
		cmd("tp @p " + eye.x + " 61 " + (eye.z - 2));
		tick(10);
		look(context.computeOnClient(mc -> villagerEntity(mc).getEyePosition()));
		client(mc -> {
			Selector.begin(mc, Selector.Kind.VILLAGER);
			Selector.click(mc);
			Selector.cancel();
		});
		until("trades read", 100, () -> !setup().villagers.isEmpty() && !setup().villagers.getFirst().trades.isEmpty());
		tick(3);
	}

	private static Entity villagerEntity(Minecraft mc) {
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof AbstractVillager) {
				return entity;
			}
		}
		throw new AssertionError("no villager");
	}

	private void look(Vec3 at) {
		client(mc -> mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, at));
		tick(3);
	}

	private void recipe(String id, String item) {
		cmd("recipe give @p " + id);
		tick(5);
		client(mc -> setup().crafts.add(Recipes.known(mc).values().stream().filter(r -> Items.id(r.result().getItem()).equals(item))
				.findFirst().orElseThrow(() -> new AssertionError("no recipe for " + item)).toCraft()));
	}

	private void supply(net.minecraft.world.item.Item item, int take, int below) {
		Setup.Supply supply = new Setup.Supply(item);
		supply.take = take;
		supply.below = below;
		setup().supplies.add(supply);
	}

	private void clickCell(int index) {
		context.runOnClient(mc -> {
			PickScreen screen = (PickScreen) mc.gui.screen();
			double x = screen.left + Panel.PAD + 6 + 9 + index * 20;
			double y = screen.top + 52 + 9;
			screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(0, 0)), false);
		});
	}

	private void oneRound() {
		client(mc -> Config.get().repeat = false);
		tick(2);
		start();
		until("round finished", 4000, () -> state() == Trader.State.IDLE);
		check(trader().message().startsWith("Round finished"), "round finished: " + trader().message());
		tick(5);
	}

	private void start() {
		client(mc -> trader().start(mc));
		check(state() == Trader.State.RUNNING, "started: " + trader().message());
	}

	private void until(String what, int timeout, java.util.function.BooleanSupplier reached) {
		String last = "";
		for (int i = 0; i < timeout; i++) {
			if (reached.getAsBoolean()) {
				return;
			}
			tick(1);
			if (!trader().action().equals(last) && !trader().action().startsWith("Looking")) {
				last = trader().action();
				log("  " + i + " " + status());
			}
		}
		throw new AssertionError("timed out: " + what);
	}

	private void tick(int n) {
		for (int i = 0; i < n; i++) {
			context.waitTick();
			if (watchSlots) {
				lowestFree = Math.min(lowestFree, world.getServer().computeOnServer(server -> (int) Items.storage(server.getPlayerList().getPlayers().getFirst())
						.stream().filter(net.minecraft.world.item.ItemStack::isEmpty).count()));
				hotbarTouched |= world.getServer().computeOnServer(server -> server.getPlayerList().getPlayers().getFirst()
						.getInventory().getNonEquipmentItems().subList(1, 9).stream().anyMatch(stack -> !stack.isEmpty()));
			}
			try {
				Thread.sleep(PACE);
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private void tp(int x, int z) {
		cmd("tp @p " + x + ".5 61 " + z + ".5");
		tick(5);
	}

	private void cmd(String command) {
		world.getServer().runCommand(command);
	}

	private void client(java.util.function.Consumer<Minecraft> action) {
		context.runOnClient(action::accept);
	}

	private void shot(String name) {
		tick(12);
		context.takeScreenshot(name);
	}

	private Setup setup() {
		return Config.get().setup(client);
	}

	private static Trader trader() {
		return AutoTrader.TRADER;
	}

	private static Trader.State state() {
		return trader().state();
	}

	private String status() {
		return state() + " | " + trader().action() + " | " + trader().message() + " | at " + client.player.blockPosition().toShortString() + " | " + trader().done;
	}

	/** Counted on the server, so ghost items on the client do not matter. */
	private int count(String item) {
		return world.getServer().computeOnServer(server -> Items.count(server.getPlayerList().getPlayers().getFirst(), "minecraft:" + item));
	}

	private int stored(BlockPos pos, String item) {
		return world.getServer().computeOnServer(server -> {
			Container container = (Container) server.overworld().getBlockEntity(pos);
			int n = 0;
			for (int i = 0; i < container.getContainerSize(); i++) {
				n += Items.id(container.getItem(i).getItem()).equals("minecraft:" + item) ? container.getItem(i).getCount() : 0;
			}
			return n;
		});
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError("expected: " + what);
		}
	}

	private static void log(String text) {
		System.out.println("[AT-TEST] " + text);
	}
}
