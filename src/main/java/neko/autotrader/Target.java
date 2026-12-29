package neko.autotrader;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Something to walk to and click: a block or a villager. It is only clicked when it can really be seen. */
interface Target {
	double EYE_HEIGHT = 1.62;

	String name();

	/** Where it is, or was when last seen. */
	BlockPos pos();

	/** False as soon as it is clear that there is nothing to click any more. */
	boolean exists(Minecraft mc);

	/** False while it is too far away to look at it closely. */
	boolean isLoaded(Minecraft mc);

	double reach(LocalPlayer player);

	/** Where to click from this eye position, or null if it is out of reach or hidden. */
	HitResult aim(Minecraft mc, Vec3 eye, double reach);

	/** All places nearby to stand and click from. */
	default LongOpenHashSet standingCells(Minecraft mc) {
		LongOpenHashSet cells = new LongOpenHashSet();
		double reach = reach(mc.player) - 0.5; // the player stops anywhere in the block, not just in its middle
		for (BlockPos p : BlockPos.betweenClosed(pos().offset(-5, -5, -5), pos().offset(5, 4, 5))) {
			if (canStand(mc.level, p) && aim(mc, new Vec3(p.getX() + 0.5, p.getY() + EYE_HEIGHT, p.getZ() + 0.5), reach) != null) {
				cells.add(p.asLong());
			}
		}
		return cells;
	}

	private static boolean canStand(ClientLevel level, BlockPos p) {
		BlockPos below = p.below();
		double floor = top(level, below);
		return floor > 0.4 && floor <= 1 && top(level, p) < 0.2 && top(level, p.above()) <= 0
				&& level.getFluidState(p).isEmpty() && level.getFluidState(p.above()).isEmpty();
	}

	private static double top(ClientLevel level, BlockPos p) {
		VoxelShape shape = level.getBlockState(p).getCollisionShape(level, p);
		return shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y);
	}

	private static BlockHitResult look(Minecraft mc, Vec3 from, Vec3 to) {
		return mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
	}

	static boolean isContainer(ClientLevel level, BlockPos pos) {
		BlockEntity entity = level.getBlockEntity(pos);
		return entity instanceof EnderChestBlockEntity || entity instanceof BaseContainerBlockEntity
				&& !(entity instanceof AbstractFurnaceBlockEntity || entity instanceof BrewingStandBlockEntity || entity instanceof CrafterBlockEntity);
	}

	static boolean isTable(ClientLevel level, BlockPos pos) {
		return level.getBlockState(pos).getBlock() instanceof CraftingTableBlock;
	}

	/** The other half of a double chest, or the block itself. */
	static BlockPos otherHalf(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
				? pos.relative(ChestBlock.getConnectedDirection(state)) : pos;
	}

	record OfBlock(Setup.Spot spot, boolean table) implements Target {
		@Override
		public String name() {
			return (table ? "Crafting table at " : "Container at ") + spot;
		}

		@Override
		public BlockPos pos() {
			return spot.pos();
		}

		@Override
		public boolean exists(Minecraft mc) {
			return !isLoaded(mc) || (table ? isTable(mc.level, pos()) : isContainer(mc.level, pos()));
		}

		@Override
		public boolean isLoaded(Minecraft mc) {
			return mc.level.getChunkSource().hasChunk(spot.x() >> 4, spot.z() >> 4);
		}

		@Override
		public double reach(LocalPlayer player) {
			return player.blockInteractionRange() - 0.2;
		}

		@Override
		public HitResult aim(Minecraft mc, Vec3 eye, double reach) {
			BlockPos other = otherHalf(mc.level, pos());
			HitResult hit = aimAt(mc, pos(), other, eye, reach);
			return hit != null || other.equals(pos()) ? hit : aimAt(mc, other, pos(), eye, reach);
		}

		private static HitResult aimAt(Minecraft mc, BlockPos pos, BlockPos other, Vec3 eye, double reach) {
			VoxelShape shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
			if (shape.isEmpty()) {
				return null;
			}
			Vec3 middle = shape.bounds().getCenter().add(pos.getX(), pos.getY(), pos.getZ());
			List<Vec3> points = new ArrayList<>(List.of(middle));
			for (Direction side : Direction.values()) {
				double half = side.getAxis().choose(shape.bounds().getXsize(), shape.bounds().getYsize(), shape.bounds().getZsize()) / 2;
				points.add(middle.add(side.getUnitVec3().scale(half - 0.05)));
			}
			for (Vec3 point : points) {
				if (eye.distanceTo(point) <= reach) {
					BlockHitResult hit = look(mc, eye, point);
					if (hit.getType() == HitResult.Type.BLOCK && (hit.getBlockPos().equals(pos) || hit.getBlockPos().equals(other))) {
						return hit;
					}
				}
			}
			return null;
		}
	}

	record OfVillager(Setup.Villager villager) implements Target {
		Entity find(Minecraft mc) {
			for (Entity entity : mc.level.entitiesForRendering()) {
				if (entity instanceof AbstractVillager && entity.isAlive() && entity.getStringUUID().equals(villager.uuid)) {
					return entity;
				}
			}
			return null;
		}

		@Override
		public String name() {
			return villager.name + " at " + Setup.Spot.of(pos());
		}

		@Override
		public BlockPos pos() {
			return villager.spot.pos();
		}

		@Override
		public boolean exists(Minecraft mc) {
			Entity entity = find(mc);
			if (entity != null) {
				villager.spot = Setup.Spot.of(entity.blockPosition()); // it may have walked off
			}
			return entity != null || mc.player.blockPosition().distSqr(pos()) > 12 * 12;
		}

		@Override
		public boolean isLoaded(Minecraft mc) {
			return find(mc) != null;
		}

		@Override
		public double reach(LocalPlayer player) {
			return player.entityInteractionRange() - 0.1;
		}

		@Override
		public HitResult aim(Minecraft mc, Vec3 eye, double reach) {
			Entity entity = find(mc);
			if (entity == null) {
				return null;
			}
			Vec3 middle = entity.getBoundingBox().getCenter();
			for (Vec3 point : List.of(entity.getEyePosition(), middle, middle.add(0, -0.5, 0))) {
				if (eye.distanceTo(point) <= reach && look(mc, eye, point).getType() == HitResult.Type.MISS) {
					return new EntityHitResult(entity, point);
				}
			}
			return null;
		}
	}

	static String blockName(ClientLevel level, BlockPos pos) {
		Block block = level.getBlockState(pos).getBlock();
		return block.getName().getString();
	}
}
