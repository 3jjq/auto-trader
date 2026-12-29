package neko.autotrader;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Thin wrapper around Baritone: walking only, it never breaks or places a block. */
final class Nav {
	private static final int STUCK_TICKS = 200;

	private final List<Runnable> restore = new ArrayList<>();
	private IBaritone baritone;
	private Goal goal;
	private Vec3 lastPos = Vec3.ZERO;
	private int still;

	/** Applies the safe settings this mod needs; {@link #end()} puts the previous values back. */
	void begin() {
		end();
		baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
		Settings s = BaritoneAPI.getSettings();
		set(s.allowBreak, false);
		set(s.allowPlace, false);
		set(s.allowInventory, false);
		set(s.allowSprint, true);
		set(s.allowParkour, false);
		set(s.allowParkourAscend, false);
		set(s.allowParkourPlace, false);
		set(s.allowWaterBucketFall, false);
		set(s.maxFallHeightNoWater, 3);
		set(s.renderGoal, false);
		set(s.chatDebug, false);
		set(s.logger, message -> { });
	}

	void end() {
		cancel();
		restore.forEach(Runnable::run);
		restore.clear();
	}

	private <T> void set(Settings.Setting<T> setting, T value) {
		T before = setting.value;
		restore.add(() -> setting.value = before);
		setting.value = value;
	}

	void goTo(Goal newGoal) {
		goal = newGoal;
		still = 0;
		baritone.getCustomGoalProcess().setGoalAndPath(newGoal);
	}

	/** True while Baritone works on the goal. Gives up when the player has not moved for a while. */
	boolean isMoving(Vec3 playerPos) {
		if (goal == null || !baritone.getCustomGoalProcess().isActive()) {
			return false;
		}
		still = playerPos.distanceToSqr(lastPos) < 0.01 ? still + 1 : 0;
		lastPos = playerPos;
		if (still > STUCK_TICKS) {
			cancel();
			return false;
		}
		return true;
	}

	void cancel() {
		goal = null;
		if (baritone != null) {
			baritone.getPathingBehavior().cancelEverything();
		}
	}
}
