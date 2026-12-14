package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;

/**
 * The Kingdom Map (user, 2026-11-25: a map to carry, and to go from building to building): used anywhere it opens the
 * realm screen of the nearest own kingdom. Given at the founding; made from a map and an emerald. In the realm map's
 * buildings and in the kingdom menu each building can be visited: the lord stands in front of its door at once
 * (in survival too).
 */
public final class KingdomMap {
	public static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(KingdomQuest.MOD_ID, "kingdom_map"));
	public static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, KEY,
			new Item(new Item.Properties().setId(KEY).stacksTo(1).rarity(Rarity.UNCOMMON)) {
				@Override
				public InteractionResult use(Level level, Player player, InteractionHand hand) {
					if (player instanceof ServerPlayer sp) {
						Settlement s = Settlements.nearestOwned(sp);
						if (s == null) {
							sp.sendOverlayMessage(Component.translatable("kingdomquest.map.none"));
						} else {
							Realm.send(sp, s);
						}
					}
					return InteractionResult.SUCCESS;
				}
			});

	private KingdomMap() {
	}

	public static void register() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(output -> output.accept(ITEM));
	}

	/**
	 * Takes the lord to the front of a building, facing its way in (user, 2026-12-13: "always spawn in front of wherever
	 * I wanna go"; the dragon lair put him on a random side, the lord's plot on its wall). The way in is, in order: the
	 * door whose outside is nearest a road (the street door, not a back door); for the cellar, the top of its stairs;
	 * for the lord's plot, the street before its gate; for anything else, the road beside the side of the building that
	 * faces the most road, or the side facing the heart where there is no road.
	 */
	static void visit(ServerPlayer player, Settlement s, String track) {
		if (s == null || !s.owner().equals(player.getUUID()) || player.level().dimension() != Level.OVERWORLD || player.isPassenger()) {
			return;
		}
		ServerLevel level = player.level().getServer().overworld();
		BlockPos[] spot = front(level, s, track);
		if (spot == null) {
			return;
		}
		BlockPos best = spot[0];
		BlockPos look = spot[1];
		level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.PLAYERS, 0.6f, 1.3f);
		float yaw = (float) Math.toDegrees(Math.atan2(-(look.getX() - best.getX()), look.getZ() - best.getZ()));
		player.teleport(new net.minecraft.world.level.portal.TeleportTransition(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(best),
				net.minecraft.world.phys.Vec3.ZERO, yaw, 0, net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
		level.playSound(null, best, net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.PLAYERS, 0.6f, 1.3f);
	}

	/**
	 * In front of a building's way in: {where one stands, what he faces}, or null. Also where the guards of the
	 * important buildings stand (beside it).
	 */
	static BlockPos[] front(ServerLevel level, Settlement s, String track) {
		List<Long> built = s.built().getOrDefault(track, List.of());
		if (built.isEmpty()) {
			return null;
		}
		int[] b = Landmarks.bounds(s, track);
		BlockPos centre = new BlockPos((b[0] + b[2]) / 2, s.heart().getY(), (b[1] + b[3]) / 2);
		Map<Long, Integer> roads = roadTops(s);
		BlockPos[] spot = {null, null}; // where he stands, what he looks at
		if (LordPlot.TRACK.equals(track)) {
			BlockPos out = LordPlot.outside(level, s);
			spot[0] = stand(level, out);
			spot[1] = centre;
		}
		Progression.Step step = Progression.current(s, track);
		int[] door = step == null ? null : io.github.sotadevop.kingdomquest.building.Layout.front(s.style(), step.building());
		if (spot[0] == null && door != null) {
			recordedDoor(level, s, track, built, door, spot);
		}
		if (spot[0] == null && Settlement.MAIN.equals(track) && step != null) {
			keepFront(level, s, step, spot);
		}
		if (spot[0] == null) {
			streetDoor(level, built, roads, s.heart(), spot);
		}
		if (spot[0] == null && "cellar".equals(track)) {
			stairTop(level, built, spot);
		}
		if (spot[0] == null) {
			streetSide(level, s, b, roads, spot);
		}
		if (spot[0] == null && Progression.GATE.equals(track)) {
			// the gatehouse: inside the walls on the main street, looking out through the gate (field test 2026-12-14)
			int[] w = io.github.sotadevop.kingdomquest.building.Layout.wall(Settlements.round(s)); // x0, x1, z0, z1
			net.minecraft.world.level.block.Rotation r = net.minecraft.world.level.block.Rotation.values()[s.rotation()];
			for (int d : new int[] {6, 8, 10, 4, 12}) {
				BlockPos at = stand(level, s.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r,
						io.github.sotadevop.kingdomquest.building.Layout.HX, 0, w[3] - d)).atY(s.heart().getY()));
				if (at != null) {
					spot[0] = at;
					spot[1] = s.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, io.github.sotadevop.kingdomquest.building.Layout.HX, 0, w[3]))
							.atY(at.getY() + 1);
					break;
				}
			}
		}
		if (spot[0] == null) {
			return null;
		}
		if (spot[1] == null) {
			spot[1] = centre;
		}
		return spot;
	}

	/**
	 * Two blocks out from the door the building plan names as its front (user, 2026-12-14: the tavern sent him to its
	 * back door, the citadel to a house beside it), facing the door. The door's height is taken from what was built.
	 */
	private static void recordedDoor(ServerLevel level, Settlement s, String track, List<Long> built, int[] door, BlockPos[] spot) {
		net.minecraft.world.level.block.Rotation r = net.minecraft.world.level.block.Rotation.values()[s.rotation()];
		BlockPos shift = Settlements.outpostShift(s, track);
		BlockPos col = s.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, door[0], 0, door[1])).offset(shift.getX(), 0, shift.getZ());
		BlockPos o = io.github.sotadevop.kingdomquest.building.Layout.rel(r, io.github.sotadevop.kingdomquest.building.Layout.HX + door[2], 0,
				io.github.sotadevop.kingdomquest.building.Layout.HZ + door[3]);
		Direction out = o.getX() > 0 ? Direction.EAST : o.getX() < 0 ? Direction.WEST : o.getZ() > 0 ? Direction.SOUTH : Direction.NORTH;
		BlockPos found = null;
		for (long l : built) {
			BlockPos p = BlockPos.of(l);
			if (Math.abs(p.getX() - col.getX()) > 1 || Math.abs(p.getZ() - col.getZ()) > 1) {
				continue;
			}
			BlockState st = level.getBlockState(p);
			if (st.getBlock() instanceof DoorBlock && st.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
					&& (found == null || p.distManhattan(col.atY(p.getY())) < found.distManhattan(col.atY(found.getY())))) {
				found = p;
			}
		}
		if (found == null) {
			return; // not built as planned (an old kingdom): the other ways find it
		}
		for (int d : new int[] {2, 3, 1}) {
			BlockPos at = stand(level, found.relative(out, d));
			if (at != null) {
				spot[0] = at;
				spot[1] = found;
				return;
			}
		}
	}

	/** The keep has no door to the sky: before the middle of its side facing the square, looking at it. */
	private static void keepFront(ServerLevel level, Settlement s, Progression.Step step, BlockPos[] spot) {
		int[] o = io.github.sotadevop.kingdomquest.building.Layout.outline(s.style(), step.building());
		if (o == null) {
			o = io.github.sotadevop.kingdomquest.building.Layout.keep();
		}
		net.minecraft.world.level.block.Rotation r = net.minecraft.world.level.block.Rotation.values()[s.rotation()];
		int cx = (o[0] + o[2]) / 2;
		BlockPos face = s.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, cx, 0, o[3]));
		for (int d : new int[] {3, 4, 2, 5}) {
			BlockPos at = stand(level, s.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, cx, 0, o[3] + d)));
			if (at != null) {
				spot[0] = at;
				spot[1] = face.atY(at.getY() + 1);
				return;
			}
		}
	}

	/** Per road column (x, z packed with y 0), the top of the road there. */
	private static Map<Long, Integer> roadTops(Settlement s) {
		Map<Long, Integer> tops = new HashMap<>();
		for (long l : s.built().getOrDefault(Progression.ROADS, List.of())) {
			tops.merge(BlockPos.asLong(BlockPos.getX(l), 0, BlockPos.getZ(l)), BlockPos.getY(l), Math::max);
		}
		return tops;
	}

	/** Squared distance from a column to the nearest road column within {@code r}; MAX_VALUE when there is none. */
	private static int roadDist(Map<Long, Integer> roads, int x, int z, int r) {
		int best = Integer.MAX_VALUE;
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				if (roads.containsKey(BlockPos.asLong(x + dx, 0, z + dz))) {
					best = Math.min(best, dx * dx + dz * dz);
				}
			}
		}
		return best;
	}

	/** The outside of the door nearest a road (nearest the heart where no road is near), two blocks out, facing the door. */
	private static void streetDoor(ServerLevel level, List<Long> built, Map<Long, Integer> roads, BlockPos heart, BlockPos[] spot) {
		double bestScore = Double.MAX_VALUE;
		for (long l : built) {
			BlockPos p = BlockPos.of(l);
			BlockState st = level.getBlockState(p);
			if (!(st.getBlock() instanceof DoorBlock) || st.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) {
				continue;
			}
			Direction f = st.getValue(DoorBlock.FACING);
			for (Direction d : new Direction[] {f, f.getOpposite()}) {
				BlockPos at = stand(level, p.relative(d, 2));
				if (at == null || !level.canSeeSky(at.above())) { // the inside of the door
					continue;
				}
				int road = roadDist(roads, at.getX(), at.getZ(), 8);
				// a door by a road always beats one without; among those, the nearer road, then the nearer heart
				double score = (road == Integer.MAX_VALUE ? 1_000_000 : road * 10_000.0) + at.distSqr(heart) / 1000.0;
				if (score < bestScore) {
					bestScore = score;
					spot[0] = at;
					spot[1] = p;
				}
			}
		}
	}

	/** The ground at the top of the highest flight of stairs, looking down it (the cellar's way in). */
	private static void stairTop(ServerLevel level, List<Long> built, BlockPos[] spot) {
		BlockPos top = null;
		for (long l : built) {
			BlockPos p = BlockPos.of(l);
			BlockState st = level.getBlockState(p);
			if (st.getBlock() instanceof StairBlock && st.getValue(StairBlock.HALF) == Half.BOTTOM && (top == null || p.getY() > top.getY())) {
				top = p;
			}
		}
		if (top == null) {
			return;
		}
		Direction up = level.getBlockState(top).getValue(StairBlock.FACING); // a bottom stair rises toward its facing
		for (int r = 2; r >= 1 && spot[0] == null; r--) {
			spot[0] = stand(level, top.relative(up, r).above());
		}
		spot[1] = top.relative(up.getOpposite(), 2).below(2);
	}

	/**
	 * In front of the side of the building that faces the most road (the street side): on the road column nearest the
	 * middle of that side, or two blocks out from it where no road is near. Without roads, the side facing the heart.
	 */
	private static void streetSide(ServerLevel level, Settlement s, int[] b, Map<Long, Integer> roads, BlockPos[] spot) {
		int cx = (b[0] + b[2]) / 2;
		int cz = (b[1] + b[3]) / 2;
		Direction best = null;
		int bestCount = 0;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			int count = 0;
			for (int[] c : strip(b, d, 10)) {
				if (roads.containsKey(BlockPos.asLong(c[0], 0, c[1]))) {
					count++;
				}
			}
			if (count > bestCount) {
				bestCount = count;
				best = d;
			}
		}
		if (best == null) {
			double dx = s.heart().getX() - cx;
			double dz = s.heart().getZ() - cz;
			best = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
		}
		spot[1] = new BlockPos(cx, s.heart().getY(), cz);
		// the middle of that side, just outside the building
		int mx = best.getAxis() == Direction.Axis.X ? (best == Direction.EAST ? b[2] : b[0]) : cx;
		int mz = best.getAxis() == Direction.Axis.Z ? (best == Direction.SOUTH ? b[3] : b[1]) : cz;
		// the road column nearest that middle, out in front of the side
		int[] road = null;
		int roadD = Integer.MAX_VALUE;
		for (int[] c : strip(b, best, 10)) {
			if (roads.containsKey(BlockPos.asLong(c[0], 0, c[1]))) {
				int dd = (c[0] - mx) * (c[0] - mx) + (c[1] - mz) * (c[1] - mz);
				if (dd < roadD) {
					roadD = dd;
					road = c;
				}
			}
		}
		if (road != null) {
			spot[0] = stand(level, new BlockPos(road[0], roads.get(BlockPos.asLong(road[0], 0, road[1])) + 1, road[1]));
			if (spot[0] != null) {
				return;
			}
		}
		for (int r = 2; r <= 10 && spot[0] == null; r++) {
			int x = mx + best.getStepX() * r;
			int z = mz + best.getStepZ() * r;
			level.getChunk(x >> 4, z >> 4);
			// at the land's own height: the camps 200 blocks out lie far above or below the heart (user, 2026-11-26)
			spot[0] = stand(level, new BlockPos(x, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z));
		}
	}

	/** The columns in a strip {@code depth} wide outside one side of a box (x0, z0, x1, z1), as long as that side. */
	private static List<int[]> strip(int[] b, Direction d, int depth) {
		List<int[]> out = new ArrayList<>();
		for (int r = 1; r <= depth; r++) {
			if (d.getAxis() == Direction.Axis.X) {
				int x = d == Direction.EAST ? b[2] + r : b[0] - r;
				for (int z = b[1]; z <= b[3]; z++) {
					out.add(new int[] {x, z});
				}
			} else {
				int z = d == Direction.SOUTH ? b[3] + r : b[1] - r;
				for (int x = b[0]; x <= b[2]; x++) {
					out.add(new int[] {x, z});
				}
			}
		}
		return out;
	}

	/** Puts the lord on free ground right beside {@code target} (a person or an animal of his). */
	static void goNear(ServerPlayer player, BlockPos target) {
		ServerLevel level = player.level().getServer().overworld();
		BlockPos best = null;
		for (int r = 1; r <= 4 && best == null; r++) {
			for (Direction d : Direction.Plane.HORIZONTAL) {
				BlockPos spot = stand(level, target.relative(d, r));
				if (spot != null) {
					best = spot;
					break;
				}
			}
		}
		if (best == null) {
			best = target;
		}
		level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.PLAYERS, 0.6f, 1.3f);
		float yaw = (float) Math.toDegrees(Math.atan2(-(target.getX() - best.getX()), target.getZ() - best.getZ()));
		player.teleport(new net.minecraft.world.level.portal.TeleportTransition(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(best),
				net.minecraft.world.phys.Vec3.ZERO, yaw, 0, net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
	}

	/** Where one can stand in this column, near the given height: feet and head free, solid below. */
	private static BlockPos stand(ServerLevel level, BlockPos near) {
		level.getChunk(near.getX() >> 4, near.getZ() >> 4);
		for (int dy : new int[] {0, 1, -1, 2, -2, 3, -3}) {
			BlockPos feet = near.above(dy);
			if (level.getBlockState(feet).getCollisionShape(level, feet).isEmpty() && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
					&& level.getFluidState(feet).isEmpty() && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)) {
				return feet;
			}
		}
		return null;
	}
}
