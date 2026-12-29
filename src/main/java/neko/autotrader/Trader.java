package neko.autotrader;

import baritone.api.pathing.goals.GoalNear;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Runs the rounds: pick up, trade, craft, store. Every stop is walked to, opened in the background and worked through. */
public final class Trader {
	enum State { IDLE, RUNNING, PAUSED }

	enum Step {
		PICK_UP("Pick Up"), TRADE("Trade"), CRAFT("Craft"), STORE("Store");

		final String label;

		Step(String label) {
			this.label = label;
		}
	}

	private enum Phase { WALK, OPEN, USE, CLOSE }

	private static final int OPEN_TIMEOUT = 60;
	private static final int CONTENT_TIMEOUT = 40;
	private static final int USE_TIMEOUT = 20 * 60 * 3;
	private static final int MAX_WALKS = 4;
	private static final int FAR = 6;

	final Nav nav = new Nav();
	private State state = State.IDLE;
	private String place;
	private Setup setup;
	private Step step = Step.PICK_UP;
	/** Which container, villager or table of the current step comes next. */
	private int cursor;
	private Work work;
	private Phase phase;
	private int timer;
	private int tries;
	private int walks;
	private BlockPos walkingTo;
	private int waiting;
	private boolean progress;
	private boolean pickingUp;
	private final Set<String> problems = new LinkedHashSet<>();
	private String action = "Idle";
	private String message = "";
	private long ticksRun;
	final Map<Step, Integer> done = new HashMap<>();
	private int rounds;

	private Setup.Villager reading;
	private int readTimer;

	State state() {
		return state;
	}

	/** The step it is working on, or null. */
	Step step() {
		return state == State.IDLE || waiting > 0 ? null : step;
	}

	String action() {
		return action;
	}

	String message() {
		return message;
	}

	long secondsRun() {
		return ticksRun / 20;
	}

	int rounds() {
		return rounds;
	}

	// ---- Control ----

	void start(Minecraft mc) {
		if (state == State.RUNNING || mc.player == null) {
			return;
		}
		Setup current = Config.get().setup(mc);
		String problem = Checks.firstProblem(current);
		if (problem != null) {
			message = problem;
			return;
		}
		if (state == State.IDLE) {
			done.clear();
			ticksRun = 0;
			rounds = 0;
			step = Step.PICK_UP;
			cursor = 0;
			progress = false;
			problems.clear();
		}
		endReading(mc);
		setup = current;
		place = Config.place(mc);
		work = null;
		waiting = 0;
		message = "";
		action = "Starting";
		pickingUp = false;
		state = State.RUNNING;
		nav.begin();
	}

	void pause(Minecraft mc, String why) {
		if (state == State.RUNNING) {
			release(mc);
			state = State.PAUSED;
			action = "Paused";
			message = why;
		}
	}

	void stop(Minecraft mc, String why) {
		if (state != State.IDLE) {
			release(mc);
			state = State.IDLE;
			action = "Idle";
			message = why;
			Config.get().save(); // villagers may have moved or changed their prices
		}
	}

	private void release(Minecraft mc) {
		nav.end();
		closeMenu(mc);
		work = null;
		waiting = 0;
	}

	// ---- Menus in the background ----

	/** Called when the server opens a container. True if it was opened by the mod and must not show a screen. */
	public boolean takeMenu(Minecraft mc, MenuType<?> type, int id) {
		boolean expected = reading != null || state == State.RUNNING && work != null && work.target != null && (phase == Phase.OPEN || phase == Phase.USE);
		if (!expected || mc.player == null) {
			return false;
		}
		mc.player.containerMenu = type.create(id, mc.player.getInventory());
		return true;
	}

	/** Also sent for the inventory itself: the server then gives back what is left in its crafting grid. */
	private static void closeMenu(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null) {
			return;
		}
		boolean opened = mc.gui.screen() instanceof AbstractContainerScreen<?> screen && screen.getMenu() == player.containerMenu;
		if (!opened || player.containerMenu == player.inventoryMenu) { // leave a container alone that the player opened
			player.connection.send(new ServerboundContainerClosePacket(player.containerMenu.containerId));
			player.containerMenu.setCarried(ItemStack.EMPTY);
			player.containerMenu = player.inventoryMenu;
		}
	}

	/** Opens a villager that was just selected, only to learn what it sells. */
	void readTrades(Minecraft mc, EntityHitResult hit, Setup.Villager villager) {
		reading = villager;
		readTimer = 0;
		Compat.interact(mc, hit);
	}

	private void endReading(Minecraft mc) {
		if (reading != null) {
			reading = null;
			closeMenu(mc);
		}
	}

	private void tickReading(Minecraft mc) {
		if (mc.player.containerMenu instanceof MerchantMenu menu && !menu.getOffers().isEmpty()) {
			Work.Trading.learn(reading, menu.getOffers());
			Selector.say(reading.name + " added, " + reading.trades.size() + (reading.trades.size() == 1 ? " trade." : " trades."));
			Config.get().save();
			endReading(mc);
		} else if (++readTimer > OPEN_TIMEOUT) {
			Selector.say(reading.name + " does not trade right now. Remove it and try again later.");
			endReading(mc);
		}
	}

	// ---- Every tick ----

	void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null) {
			reading = null;
			if (state != State.IDLE) {
				stop(mc, "Stopped: you left the world.");
			}
			return;
		}
		if (reading != null) {
			tickReading(mc);
		}
		if (state == State.IDLE) {
			return;
		}
		if (!Config.place(mc).equals(place)) {
			stop(mc, "Stopped: you left the world this was set up in.");
			return;
		}
		if (state != State.RUNNING) {
			return;
		}
		if (!mc.player.isAlive()) {
			stop(mc, "Stopped: you died.");
			return;
		}
		if (mc.player.getHealth() <= Config.get().stopAtHearts * 2) {
			stop(mc, "Stopped: your health is low.");
			return;
		}
		if (mc.gui.screen() == null && isMovingByHand(mc) || mc.gui.screen() instanceof AbstractContainerScreen) {
			pause(mc, "Paused, you have control. Press Start to go on.");
			return;
		}
		ticksRun++;
		if (waiting > 0) {
			action = "Looking again in " + (waiting + 19) / 20 + "s";
			if (--waiting == 0) {
				message = "";
			}
			return;
		}
		if (work == null) {
			nextWork(mc);
		}
		if (work != null) {
			tickWork(mc);
		}
	}

	private static boolean isMovingByHand(Minecraft mc) {
		return mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown()
				|| mc.options.keyJump.isDown() || mc.options.keyShift.isDown();
	}

	/** Goes on to the next stop that has something to do, or ends the round. */
	private void nextWork(Minecraft mc) {
		LocalPlayer player = mc.player;
		while (true) {
			Work next = switch (step) {
				case PICK_UP -> {
					if (cursor == 0) {
						pickingUp = Work.PickingUp.isNeeded(player, setup);
					}
					yield cursor < setup.supplySpots.size() ? new Work.PickingUp(this, new Target.OfBlock(setup.supplySpots.get(cursor), false), pickingUp) : null;
				}
				case TRADE -> cursor < setup.villagers.size() ? new Work.Trading(this, new Target.OfVillager(setup.villagers.get(cursor))) : null;
				case CRAFT -> cursor < 2 ? new Work.Crafting(this, cursor == 0 ? null : setup.table == null ? null : new Target.OfBlock(setup.table, true), cursor == 1) : null;
				case STORE -> cursor < setup.storeSpots.size() ? new Work.Storing(this, new Target.OfBlock(setup.storeSpots.get(cursor), false)) : null;
			};
			if (next != null) {
				cursor++;
				if (next.hasWork(mc)) {
					begin(next);
					return;
				}
				continue;
			}
			endStep(mc);
			cursor = 0;
			if (step == Step.STORE) {
				step = Step.PICK_UP;
				endRound(mc);
				return;
			}
			step = Step.values()[step.ordinal() + 1];
		}
	}

	private void endStep(Minecraft mc) {
		if (step == Step.PICK_UP && pickingUp) {
			if (Work.PickingUp.isFull(mc.player, setup)) {
				problem("There is no room to pick up more, one slot always stays free.");
			}
			String missing = Work.PickingUp.missing(mc.player, setup);
			if (missing != null) {
				problem("No more " + missing + " in the supply containers.");
			}
		} else if (step == Step.STORE && !setup.storeSpots.isEmpty() && Work.Storing.hasSurplus(mc.player, setup)) {
			problem("The storage containers are full.");
		}
	}

	private void endRound(Minecraft mc) {
		rounds++;
		String summary = problems.isEmpty() ? "" : String.join(" ", problems);
		if (!Config.get().repeat) {
			stop(mc, ("Round finished. " + summary).trim());
			return;
		}
		message = summary;
		if (!progress) {
			waiting = Config.get().waitSeconds * 20;
			if (message.isEmpty()) {
				message = "Nothing to do right now.";
			}
			Config.get().save();
		}
		progress = false;
		problems.clear();
	}

	void problem(String text) {
		problems.add(text);
		message = text;
	}

	void count(Step what, int amount) {
		if (amount > 0) {
			done.merge(what, amount, Integer::sum);
			progress = true;
		}
	}

	Setup setup() {
		return setup;
	}

	// ---- One stop ----

	private void begin(Work next) {
		work = next;
		timer = 0;
		tries = 0;
		walks = 0;
		phase = next.target == null ? Phase.USE : Phase.WALK;
	}

	private void skip(Minecraft mc, String why) {
		problem(why);
		nav.cancel();
		closeMenu(mc);
		work = null;
	}

	private void tickWork(Minecraft mc) {
		switch (phase) {
			case WALK -> walk(mc);
			case OPEN -> open(mc);
			case USE -> use(mc);
			case CLOSE -> {
				if (++timer >= Config.get().clickDelay) {
					work = null;
				}
			}
		}
	}

	private void walk(Minecraft mc) {
		LocalPlayer player = mc.player;
		Target target = work.target;
		action = "Walking: " + work.target.name();
		if (!target.exists(mc)) {
			skip(mc, target.name() + " is gone.");
			return;
		}
		if (player.onGround() && target.aim(mc, player.getEyePosition(), target.reach(player) - 0.3) != null) {
			nav.cancel();
			enter(Phase.OPEN);
			return;
		}
		boolean moving = nav.isMoving(player.position());
		// Look at the surroundings again from time to time: villagers move, and far away places load on the way.
		if (moving && ++timer % 20 != 0) {
			return;
		}
		if (!moving && ++walks > MAX_WALKS) {
			skip(mc, target.name() + " cannot be reached.");
			return;
		}
		BlockPos pos = target.pos();
		if (!target.isLoaded(mc)) {
			if (!moving) {
				nav.goTo(new GoalNear(pos, FAR));
			}
			return;
		}
		if (moving && walkingTo != null && walkingTo.equals(pos)) {
			return;
		}
		LongOpenHashSet cells = target.standingCells(mc);
		if (cells.isEmpty()) {
			if (!moving) {
				walks = MAX_WALKS;
			}
			return;
		}
		walkingTo = pos;
		nav.goTo(new CellGoal(cells, pos));
	}

	private void enter(Phase next) {
		phase = next;
		timer = 0;
		walkingTo = null;
	}

	/** Turns to the target, clicks it a moment later and waits for its content. */
	private void open(Minecraft mc) {
		LocalPlayer player = mc.player;
		Target target = work.target;
		action = "Opening: " + target.name();
		timer++;
		if (player.containerMenu != player.inventoryMenu) {
			if (!work.accepts(player.containerMenu)) {
				skip(mc, target.name() + " opened something unexpected.");
			} else if (work.isReady(player.containerMenu) || timer > OPEN_TIMEOUT + CONTENT_TIMEOUT) {
				enter(Phase.USE);
			}
			return;
		}
		if (timer > OPEN_TIMEOUT) {
			if (++tries >= 2) {
				skip(mc, target.name() + " does not open.");
			} else {
				enter(Phase.WALK);
			}
			return;
		}
		if (timer > 3) {
			return;
		}
		HitResult hit = target.aim(mc, player.getEyePosition(), target.reach(player));
		if (hit == null) {
			enter(Phase.WALK);
			if (++tries >= 10) {
				skip(mc, target.name() + " keeps moving away.");
			}
			return;
		}
		Vec3 point = hit.getLocation();
		player.lookAt(EntityAnchorArgument.Anchor.EYES, point);
		if (timer == 3) {
			if (hit instanceof BlockHitResult block) {
				mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, block);
			} else if (hit instanceof EntityHitResult entity) {
				Compat.interact(mc, entity);
			}
			player.swing(InteractionHand.MAIN_HAND);
		}
	}

	private void use(Minecraft mc) {
		AbstractContainerMenu menu = mc.player.containerMenu;
		action = work.describe();
		boolean closed = work.target != null && menu == mc.player.inventoryMenu;
		if (closed || ++timer > USE_TIMEOUT || work.tick(mc, menu)) {
			closeMenu(mc);
			enter(Phase.CLOSE);
		}
	}
}
