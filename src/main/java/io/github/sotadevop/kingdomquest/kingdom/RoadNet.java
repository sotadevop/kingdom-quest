package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.building.Layout;
import io.github.sotadevop.kingdomquest.building.Template;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * One road network per kingdom (user, 2026-12-13, after two bridges were built side by side across the same water
 * again): a new road is found by a route search over the land instead of a straight line, so it joins the roads
 * already there and shares their bridges. Walking on an existing road costs almost nothing, open land its length,
 * steep land much more, and water a lot per block, so a crossing goes where the water is narrowest and a second road
 * prefers the first road's bridge. The castle (ring, moat and a margin) and every building are no-go. The route is
 * searched on a grid of 2 by 2 blocks; the heights come from the loaded land, or the world generator's where a chunk
 * isn't loaded. Laying the road (profile, bridges, banks) stays with {@link RoadLink}.
 */
final class RoadNet {
	private static final int CELL = 2;
	/** Cost factors: per block on an existing road, per block of water, per block of climb squared. */
	private static final double ON_ROAD = 0.15;
	private static final double WATER = 12;
	private static final double CLIMB = 2.5;
	/** The search gives up after this many cells (then the old straight way is used). */
	private static final int MAX_NODES = 250_000;

	private RoadNet() {
	}

	/** What the search knows of a column: {height, 1 if water}. */
	private static final class Land {
		final ServerLevel level;
		final ChunkGenerator gen;
		final RandomState random;
		final Map<Long, int[]> genCache = new HashMap<>();
		final Map<Long, int[]> cache = new HashMap<>();

		Land(ServerLevel level) {
			this.level = level;
			this.gen = level.getChunkSource().getGenerator();
			this.random = level.getChunkSource().randomState();
		}

		int[] at(int x, int z) {
			return this.cache.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> {
				if (this.level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
					int[] l = Grade.land(this.level, x, z); // {bed, surface}
					return new int[] {l[1], l[1] > l[0] ? 1 : 0};
				}
				int[] g = Grade.interpolated(this.gen, this.random, this.level, x, z, this.genCache); // {floor, surface}
				return new int[] {Math.max(g[0], g[1]), g[1] > g[0] ? 1 : 0};
			});
		}
	}

	/**
	 * The way for a new road of {@code from} to {@code end}, as 1-block steps at the heart's height, starting where it
	 * leaves the existing network (or at a gate's way out); null when no way was found (the caller falls back).
	 * {@code roads} are the columns of the kingdom's existing roads.
	 */
	static List<BlockPos> route(ServerLevel level, Settlement from, BlockPos end, Set<Long> roads) {
		Rotation turn = Rotation.values()[from.rotation()];
		int[] ring = Layout.ring(Settlements.round(from));
		BlockPos a = from.heart().offset(Template.rotate(new BlockPos(ring[0] - 10, 0, ring[1] - 10), turn));
		BlockPos b = from.heart().offset(Template.rotate(new BlockPos(ring[2] + 10, 0, ring[3] + 10), turn));
		int[] castle = {Math.min(a.getX(), b.getX()), Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), Math.max(a.getZ(), b.getZ())};
		// every building is no-go (camps, waystations, the dock), roads and lamps are not
		Set<Long> blocked = new HashSet<>();
		for (Map.Entry<String, List<Long>> e : from.built().entrySet()) {
			if (e.getKey().equals(Progression.ROADS) || e.getKey().equals(Progression.LAMPS)) {
				continue;
			}
			for (long l : e.getValue()) {
				blocked.add(cellKey(Math.floorDiv(BlockPos.getX(l), CELL), Math.floorDiv(BlockPos.getZ(l), CELL)));
			}
		}
		// the place the road leads to may stand right at its end (a camp's yard): the last cells are always open
		for (int dx = -3; dx <= 3; dx++) {
			for (int dz = -3; dz <= 3; dz++) {
				blocked.remove(cellKey(Math.floorDiv(end.getX(), CELL) + dx, Math.floorDiv(end.getZ(), CELL) + dz));
			}
		}
		Set<Long> roadCells = new HashSet<>();
		for (long r : roads) {
			roadCells.add(cellKey(Math.floorDiv(BlockPos.getX(r), CELL), Math.floorDiv(BlockPos.getZ(r), CELL)));
		}
		// the starts: each way out of the castle, 12 blocks beyond its gate (the main gate unless a side gate is clearly
		// better: 8 blocks' worth of head start)
		List<BlockPos[]> exits = Settlements.exits(from);
		Map<Long, BlockPos[]> leadIn = new HashMap<>();
		Map<Long, Double> cost = new HashMap<>();
		Map<Long, Long> prev = new HashMap<>();
		PriorityQueue<double[]> open = new PriorityQueue<>((p, q) -> Double.compare(p[0], q[0]));
		int ex = Math.floorDiv(end.getX(), CELL), ez = Math.floorDiv(end.getZ(), CELL);
		for (int i = 0; i < exits.size(); i++) {
			BlockPos[] exit = exits.get(i);
			BlockPos first = exit[0].offset(exit[1].getX() * 12, 0, exit[1].getZ() * 12);
			long k = cellKey(Math.floorDiv(first.getX(), CELL), Math.floorDiv(first.getZ(), CELL));
			double c0 = i == 0 ? 0 : 8;
			if (c0 < cost.getOrDefault(k, Double.MAX_VALUE)) {
				cost.put(k, c0);
				leadIn.put(k, new BlockPos[] {exit[0], first});
				open.add(new double[] {c0 + heuristic(k, ex, ez), k});
			}
		}
		Land land = new Land(level);
		long goal = cellKey(ex, ez);
		int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
		Set<Long> closed = new HashSet<>();
		long found = Long.MIN_VALUE;
		while (!open.isEmpty() && closed.size() < MAX_NODES) {
			double[] top = open.poll();
			long k = (long) top[1];
			if (!closed.add(k)) {
				continue;
			}
			int cx = cellX(k), cz = cellZ(k);
			if (Math.abs(cx - ex) <= 1 && Math.abs(cz - ez) <= 1) {
				found = k;
				break;
			}
			double here = cost.get(k);
			int[] h0 = land.at(cx * CELL, cz * CELL);
			for (int[] d : dirs) {
				int nx = cx + d[0], nz = cz + d[1];
				long nk = cellKey(nx, nz);
				if (closed.contains(nk) || nk != goal && (blocked.contains(nk) || inBox(nx * CELL, nz * CELL, castle))) {
					continue;
				}
				double step = (d[0] != 0 && d[1] != 0 ? 1.414 : 1) * CELL;
				int[] h1 = land.at(nx * CELL, nz * CELL);
				double c;
				if (roadCells.contains(nk)) {
					c = step * ON_ROAD; // the road is there: its bridge, its cutting, its height
				} else {
					int climb = h1[1] == 1 || h0[1] == 1 ? 0 : Math.abs(h1[0] - h0[0]);
					c = step + CLIMB * climb * climb + (h1[1] == 1 ? WATER * step : 0);
				}
				double next = here + c;
				if (next < cost.getOrDefault(nk, Double.MAX_VALUE)) {
					cost.put(nk, next);
					prev.put(nk, k);
					open.add(new double[] {next + heuristic(nk, ex, ez), nk});
				}
			}
		}
		if (found == Long.MIN_VALUE) {
			return null;
		}
		List<Long> cells = new ArrayList<>();
		for (Long k = found; k != null; k = prev.get(k)) {
			cells.add(0, k);
		}
		// the road starts where the way leaves the existing roads: the part along them is there already
		int first = 0;
		while (first + 1 < cells.size() && roadCells.contains(cells.get(first + 1))) {
			first++;
		}
		List<BlockPos> points = new ArrayList<>();
		int y = from.heart().getY();
		boolean fromGate = first == 0 && leadIn.containsKey(cells.get(0));
		if (fromGate) {
			points.add(leadIn.get(cells.get(0))[0].atY(y)); // out of the gate first, straight
		}
		for (int i = first; i < cells.size(); i++) {
			points.add(new BlockPos(cellX(cells.get(i)) * CELL, y, cellZ(cells.get(i)) * CELL));
		}
		points.add(end.atY(y));
		return densify(simplify(points, land, blocked, castle, fromGate ? 1 : 0));
	}

	/**
	 * Fewer corners: a point is left out where the straight way past it crosses no more water than the found way, no
	 * building and not the castle, and stays within two blocks of the found way's height changes (the search's zigzag
	 * on a 2-block grid becomes straight runs). The first {@code keep} points stay as they are (the gate's lead-in).
	 */
	private static List<BlockPos> simplify(List<BlockPos> pts, Land land, Set<Long> blocked, int[] castle, int keep) {
		if (pts.size() < 3) {
			return pts;
		}
		List<BlockPos> out = new ArrayList<>(pts.subList(0, keep + 1));
		int i = keep;
		while (i < pts.size() - 1) {
			int j = i + 1;
			while (j + 1 < pts.size() && straightOk(pts, i, j + 1, land, blocked, castle)) {
				j++;
			}
			out.add(pts.get(j));
			i = j;
		}
		return out;
	}

	private static boolean straightOk(List<BlockPos> pts, int i, int j, Land land, Set<Long> blocked, int[] castle) {
		BlockPos a = pts.get(i), b = pts.get(j);
		int wetPath = 0, wetLine = 0;
		for (int k = i; k <= j; k++) {
			wetPath += land.at(pts.get(k).getX(), pts.get(k).getZ())[1];
		}
		int n = Math.max(1, Math.max(Math.abs(b.getX() - a.getX()), Math.abs(b.getZ() - a.getZ())) / CELL);
		int minH = Integer.MAX_VALUE, maxH = Integer.MIN_VALUE;
		for (int k = i; k <= j; k++) {
			int h = land.at(pts.get(k).getX(), pts.get(k).getZ())[0];
			minH = Math.min(minH, h);
			maxH = Math.max(maxH, h);
		}
		for (int s = 0; s <= n; s++) {
			int x = a.getX() + Math.round((float) (b.getX() - a.getX()) * s / n);
			int z = a.getZ() + Math.round((float) (b.getZ() - a.getZ()) * s / n);
			if (blocked.contains(cellKey(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL))) || inBox(x, z, castle)) {
				return false;
			}
			int[] l = land.at(x, z);
			wetLine += l[1];
			if (l[1] == 0 && (l[0] < minH - 2 || l[0] > maxH + 2)) {
				return false; // over a hill or through a hollow the found way went round
			}
		}
		return wetLine * (j - i + 1) <= wetPath * (n + 1) + 1;
	}

	/** The corner points joined by 1-block steps. */
	private static List<BlockPos> densify(List<BlockPos> pts) {
		List<BlockPos> line = new ArrayList<>();
		for (int k = 0; k + 1 < pts.size(); k++) {
			BlockPos a = pts.get(k), b = pts.get(k + 1);
			int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
			int n = Math.max(1, Math.max(Math.abs(dx), Math.abs(dz)));
			for (int i = line.isEmpty() ? 0 : 1; i <= n; i++) {
				line.add(new BlockPos(a.getX() + Math.round((float) dx * i / n), a.getY(), a.getZ() + Math.round((float) dz * i / n)));
			}
		}
		return line;
	}

	private static double heuristic(long k, int ex, int ez) {
		double dx = cellX(k) - ex, dz = cellZ(k) - ez;
		return Math.sqrt(dx * dx + dz * dz) * CELL * 0.8; // not exact (roads are cheaper), but the search stays quick
	}

	private static boolean inBox(int x, int z, int[] box) {
		return x > box[0] && x < box[2] && z > box[1] && z < box[3];
	}

	private static long cellKey(int cx, int cz) {
		return (long) cx << 32 | cz & 0xFFFFFFFFL;
	}

	private static int cellX(long k) {
		return (int) (k >> 32);
	}

	private static int cellZ(long k) {
		return (int) k;
	}
}
