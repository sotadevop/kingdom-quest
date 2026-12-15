package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.building.Layout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Signs in the town (user, 2026-11-25: signs inside the castle and at the buildings): every building's own sign (the
 * hanging sign by its door) shows its name, and once the streets are paved (roads level 2) a signpost stands at each
 * crossing of the town's streets with arrows to the gate, the square, the castle and the buildings that stand that way.
 */
final class TownSigns {
	private static final String POST = "townsign|";
	private static final int NO_DROPS = Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS;
	/** Tracks whose blocks are no single building: no name sign, never a signpost's destination. */
	private static final List<String> NOT_BUILDINGS = List.of(Settlement.MAIN, Progression.WALLS, Progression.GATE, Progression.ROADS,
			Progression.LAMPS, Progression.POSTERN, Progression.TRAM, Progression.DOCK, Progression.CELLAR, "tourney", "quarry", "lumbercamp", "minecamp");

	private TownSigns() {
	}

	/** A job is done: its signs get the building's name, and the town's signposts are put up or brought up to date. */
	static void built(MinecraftServer server, Settlement s, String track) {
		if (s == null) {
			return;
		}
		ServerLevel level = server.overworld();
		if (!NOT_BUILDINGS.contains(track)) {
			Component name = Component.translatable("kingdomquest.track." + track);
			for (long at : s.built().getOrDefault(track, List.of())) {
				BlockPos p = BlockPos.of(at);
				if (level.isLoaded(p) && level.getBlockState(p).getBlock() instanceof SignBlock) {
					write(level, p, List.of(Component.empty(), name, Component.empty(), Component.empty()));
				}
			}
		}
		if (s.level(Progression.ROADS) >= 2) {
			posts(server, s);
		}
		Greenery.grow(server, s, 48);
	}

	private record Place(Component name, int bx, int bz, int rank) {
	}

	/** Where a signpost can point: the gate, the square and the castle, and every building that stands. */
	private static List<Place> places(Settlement s) {
		List<Place> out = new ArrayList<>();
		int[] sq = Layout.square();
		int[] keep = Layout.keep();
		out.add(new Place(Component.translatable("kingdomquest.tram.stop.gate"), Layout.gateX(), Layout.gateZ(Settlements.round(s)) - 4, 0));
		out.add(new Place(Component.translatable("kingdomquest.tram.stop.square"), (sq[0] + sq[2]) / 2, (sq[1] + sq[3]) / 2, 0));
		out.add(new Place(Component.translatable("kingdomquest.tram.stop.castle"), (keep[0] + keep[2]) / 2, (keep[1] + keep[3]) / 2, 0));
		Map<String, int[]> plots = new java.util.HashMap<>(Layout.plots());
		Layout.reserved().forEach(plots::putIfAbsent);
		for (Map.Entry<String, int[]> e : plots.entrySet()) {
			String track = e.getKey();
			if (NOT_BUILDINGS.contains(track) || s.level(track) <= 0) {
				continue;
			}
			int[] p = e.getValue();
			int rank = List.of(Progression.CHURCH, Progression.TOWNHALL, Progression.MARKETHALL, "tavern", Progression.BARRACKS, Progression.STOREHOUSE)
					.contains(track) ? 1 : 2;
			out.add(new Place(Component.translatable("kingdomquest.track." + track), (p[0] + p[2]) / 2, (p[1] + p[3]) / 2, rank));
		}
		return out;
	}

	/**
	 * A fingerpost at every crossing of two streets (user, 2026-12-13: the old signs were confusing; "name and arrow,
	 * something a real human could use to find everything in the castle"). Like a real fingerpost, each arm points
	 * down the street to take: the way to every place is found along the streets (not the compass direction, which
	 * sends one into a wall), and the places reached by the same street share that street's arm. An arm is a hanging
	 * sign sticking out from the post toward that street, readable from both sides with the arrow turned for each
	 * reader; up to three places per arm, a second arm below for more. No distances.
	 */
	private static void posts(MinecraftServer server, Settlement s) {
		ServerLevel level = server.overworld();
		StreetPlan streets = StreetPlan.of(server, s);
		if (streets == null) {
			return;
		}
		Rotation r = Rotation.values()[s.rotation()];
		List<int[]> all = Layout.streets(Settlements.round(s));
		List<Place> places = places(s);
		Set<Long> street = streets.columns();
		// per place, the street column nearest to it: where the way along the streets ends
		Map<Place, Long> ends = new HashMap<>();
		for (Place p : places) {
			BlockPos w = s.heart().offset(Layout.rel(r, p.bx(), 0, p.bz()));
			long best = Long.MIN_VALUE;
			long bestD = Long.MAX_VALUE;
			for (long c : street) {
				long dx = BlockPos.getX(c) - w.getX(), dz = BlockPos.getZ(c) - w.getZ();
				if (dx * dx + dz * dz < bestD) {
					bestD = dx * dx + dz * dz;
					best = c;
				}
			}
			if (best != Long.MIN_VALUE) {
				ends.put(p, best);
			}
		}
		String style = Style.forBiome(level.getBiome(s.heart()).getRegisteredName());
		for (int[] a : all) {
			for (int[] b : all) {
				if (a[4] != 0 || b[4] != 1) {
					continue;
				}
				int x0 = Math.max(a[0], b[0]), x1 = Math.min(a[2], b[2]), z0 = Math.max(a[1], b[1]), z1 = Math.min(a[3], b[3]);
				if (x0 > x1 || z0 > z1) {
					continue;
				}
				int cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
				BlockPos col = s.heart().offset(Layout.rel(r, cx, 0, cz));
				Integer f = streets.feetAt(BlockPos.asLong(col.getX(), 0, col.getZ()));
				if (f == null || !level.isLoaded(col)) {
					continue;
				}
				BlockPos centre = col.atY(s.heart().getY() + f - 1);
				post(server, s, level, centre, cx, cz, places, ends, street, style, r);
			}
		}
	}

	/** How far from a crossing's middle the way has left the crossing: which street it took is decided there. */
	private static final int CROSSING = 6;

	/**
	 * From a crossing, along the streets: per street column, the street out of the crossing (N, E, S, W) the way to it
	 * takes, and how long the way is.
	 */
	private static Map<Long, int[]> ways(Set<Long> street, BlockPos centre) {
		Map<Long, int[]> out = new HashMap<>(); // column -> {direction ordinal or -1, steps}
		java.util.ArrayDeque<Long> queue = new java.util.ArrayDeque<>();
		long start = BlockPos.asLong(centre.getX(), 0, centre.getZ());
		out.put(start, new int[] {-1, 0});
		queue.add(start);
		while (!queue.isEmpty()) {
			long c = queue.poll();
			int[] here = out.get(c);
			for (Direction d : Direction.Plane.HORIZONTAL) {
				long n = BlockPos.asLong(BlockPos.getX(c) + d.getStepX(), 0, BlockPos.getZ(c) + d.getStepZ());
				if (!street.contains(n) || out.containsKey(n)) {
					continue;
				}
				int dir = here[0];
				int dx = BlockPos.getX(n) - centre.getX(), dz = BlockPos.getZ(n) - centre.getZ();
				if (dir < 0 && Math.max(Math.abs(dx), Math.abs(dz)) >= CROSSING) {
					dir = Roadside.horizontalDir(dx, dz).get2DDataValue();
				}
				out.put(n, new int[] {dir, here[1] + 1});
				queue.add(n);
			}
		}
		return out;
	}

	private static void post(MinecraftServer server, Settlement s, ServerLevel level, BlockPos centre, int cx, int cz, List<Place> places,
			Map<Place, Long> ends, Set<Long> street, String style, Rotation r) {
		String key = POST + cx + "," + cz;
		BlockPos base = null;
		String known = s.names().get(key);
		Block log = style.equals(Style.ARID) ? Blocks.STRIPPED_ACACIA_LOG : style.equals(Style.WILD) ? Blocks.STRIPPED_JUNGLE_LOG : Blocks.STRIPPED_SPRUCE_LOG;
		if (known != null) {
			String[] p = known.split(",");
			base = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
			if (!level.getBlockState(base).is(Roadside.postWood(style))) {
				return; // taken down by the lord (or built over): left so
			}
		} else {
			for (Direction d : new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
				if (base == null) {
					BlockPos b = Roadside.besideRoad(level, centre, d, 4);
					base = b != null && s.built().values().stream().noneMatch(l -> l.contains(b.asLong())) ? b : null;
				}
			}
			if (base == null) {
				return;
			}
			level.setBlock(base, Roadside.postWood(style).defaultBlockState(), NO_DROPS);
			level.setBlock(base.above(3), Blocks.LANTERN.defaultBlockState(), NO_DROPS);
			Settlement fresh = Settlements.byHeart(server, s.heart());
			if (fresh != null) {
				Settlements.putState(server, fresh.withName(key, base.getX() + "," + base.getY() + "," + base.getZ()));
			}
		}
		// the post: a fence foot, two logs the arms hang from, the lantern on top (old posts get their arms renewed).
		// Only where the post itself stands: a road or a building that came later is never cut (field test,
		// 2026-12-13: a renewed post put its log into a paved street)
		Block hanging = hangingSign(style);
		for (int h = 1; h <= 2; h++) {
			BlockState st = level.getBlockState(base.above(h));
			if (!st.is(log) && !st.is(Roadside.postWood(style)) && !st.isAir() && !st.canBeReplaced()) {
				return;
			}
		}
		for (int h = 1; h <= 2; h++) {
			level.setBlock(base.above(h), log.defaultBlockState(), NO_DROPS);
			for (Direction face : Direction.Plane.HORIZONTAL) {
				// the post's own old boards: wall signs of the first posts, and arms of ours that hang from it; never a
				// building's sign that happens to be near (field test: the tavern's sign was taken)
				BlockPos at = base.above(h).relative(face);
				BlockState there = level.getBlockState(at);
				boolean oldBoard = h == 2 && there.getBlock() instanceof WallSignBlock && there.getValue(WallSignBlock.FACING) == face;
				boolean oldArm = there.is(hanging) && there.getValue(WallHangingSignBlock.FACING).getAxis() != face.getAxis();
				if (oldBoard || oldArm) {
					level.setBlock(at, Blocks.AIR.defaultBlockState(), NO_DROPS);
				}
			}
		}
		// every place by the street its way takes
		Map<Long, int[]> ways = ways(street, centre);
		Map<Direction, List<Place>> byStreet = new java.util.EnumMap<>(Direction.class);
		Map<Place, Integer> length = new HashMap<>();
		for (Place p : places) {
			Long end = ends.get(p);
			int[] way = end == null ? null : ways.get(end);
			BlockPos w = s.heart().offset(Layout.rel(r, p.bx(), 0, p.bz()));
			int dx = w.getX() - base.getX(), dz = w.getZ() - base.getZ();
			if (dx * dx + dz * dz < 10 * 10) {
				continue; // it is right here
			}
			Direction d = way == null || way[0] < 0 ? Roadside.horizontalDir(dx, dz) : Direction.from2DDataValue(way[0]);
			byStreet.computeIfAbsent(d, k -> new ArrayList<>()).add(p);
			length.put(p, way == null ? Integer.MAX_VALUE / 2 : way[1]);
		}
		for (Map.Entry<Direction, List<Place>> e : byStreet.entrySet()) {
			Direction d = e.getKey();
			List<Place> shown = e.getValue();
			shown.sort(java.util.Comparator.comparingInt((Place p) -> p.rank()).thenComparingInt(p -> length.get(p)));
			for (int arm = 0; arm < 2 && arm * 3 < shown.size(); arm++) {
				BlockPos at = base.above(2 - arm).relative(d);
				BlockState there = level.getBlockState(at);
				if (!there.isAir() && !there.canBeReplaced()) {
					continue;
				}
				// the board sticks out toward the street; its faces look across it
				Direction front = d.getClockWise();
				level.setBlock(at, hanging.defaultBlockState().setValue(WallHangingSignBlock.FACING, front), NO_DROPS);
				List<Place> names = shown.subList(arm * 3, Math.min(shown.size(), arm * 3 + 3));
				// a reader in front of the board has the street on his right, one behind it on his left
				writeBoth(level, at, armLines("→", names), armLines("←", names));
			}
		}
	}

	private static List<Component> armLines(String arrow, List<Place> names) {
		List<Component> lines = new ArrayList<>();
		lines.add(Component.literal(arrow).withStyle(net.minecraft.ChatFormatting.BOLD));
		for (Place p : names) {
			lines.add(p.name());
		}
		while (lines.size() < 4) {
			lines.add(Component.empty());
		}
		return lines;
	}

	private static Block hangingSign(String style) {
		return switch (style) {
			case Style.ARID -> Blocks.ACACIA_WALL_HANGING_SIGN;
			case Style.WILD -> Blocks.JUNGLE_WALL_HANGING_SIGN;
			case Style.HIGHLAND -> Blocks.DARK_OAK_WALL_HANGING_SIGN;
			default -> Blocks.SPRUCE_WALL_HANGING_SIGN;
		};
	}

	/** Writes a sign's two faces (front, back) and waxes it. */
	private static void writeBoth(ServerLevel level, BlockPos at, List<Component> front, List<Component> back) {
		if (!(level.getBlockEntity(at) instanceof SignBlockEntity be)) {
			return;
		}
		net.minecraft.world.level.block.entity.SignTextSlot[] slots = net.minecraft.world.level.block.entity.SignTextSlot.values();
		for (int i = 0; i < slots.length; i++) {
			List<Component> lines = i == 1 ? back : front;
			be.setText(new SignText(lines, lines, DyeColor.BLACK, false), slots[i]);
		}
		be.setWaxed(true);
		be.setChanged();
		BlockState st = level.getBlockState(at);
		level.sendBlockUpdated(at, st, st, Block.UPDATE_ALL);
	}

	private static void write(ServerLevel level, BlockPos at, List<Component> lines) {
		if (!(level.getBlockEntity(at) instanceof SignBlockEntity be)) {
			return;
		}
		SignText t = new SignText(lines, lines, DyeColor.BLACK, false);
		for (net.minecraft.world.level.block.entity.SignTextSlot slot : net.minecraft.world.level.block.entity.SignTextSlot.values()) {
			be.setText(t, slot);
		}
		be.setWaxed(true);
		be.setChanged();
		BlockState st = level.getBlockState(at);
		level.sendBlockUpdated(at, st, st, Block.UPDATE_ALL);
	}
}
