package io.github.sotadevop.kingdomquest.kingdom;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The land as a map: what the realm screen draws under its settlements, villages and roads. Every chunk a player
 * has been near is remembered as 4x4 colours (one per 4 blocks, shaded by height like a vanilla map), kept in
 * {@code kingdomquest_map.bin} in the world folder, so the map grows as the lord travels. A settlement's plan is
 * read fresh, block by block, when the screen opens. Colours travel as 16-bit RGB (0 = unknown), base64 in the
 * realm's JSON.
 *
 * <p>The settlements' own land is kept in detail too (user, 2026-12-13: the plan was sometimes sharp, sometimes
 * pixelated, and showed a lake where the castle now stands): one colour per block for every chunk of a site, in
 * {@code kingdomquest_detail.bin}. A chunk is drawn again whenever the builders change blocks in it or shape its land
 * (it is marked stale and redrawn as soon as it is loaded), and around the lord when he opens the realm. The plan
 * then covers the whole site, castle and camps, with no size limit; where a chunk was never seen, the remembered
 * 4-block map fills in.
 */
final class WorldMap {
	private WorldMap() {
	}

	private static final Map<Long, short[]> TILES = new HashMap<>();
	/** Chunk -> 16 x 16 colours, one per block (the settlements' land). */
	private static final Map<Long, short[]> DETAIL = new HashMap<>();
	/** Chunks whose blocks the builders changed since they were drawn. */
	private static final Set<Long> STALE = new HashSet<>();
	private static boolean detailDirty;
	private static MinecraftServer owner;
	private static boolean dirty;

	private static long key(int cx, int cz) {
		return (long) cx << 32 | cz & 0xFFFFFFFFL;
	}

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("kingdomquest_map.bin");
	}

	private static void open(MinecraftServer server) {
		if (owner == server) {
			return;
		}
		owner = server;
		TILES.clear();
		DETAIL.clear();
		STALE.clear();
		dirty = false;
		detailDirty = false;
		openDetail(server);
		Path file = file(server);
		if (!Files.exists(file)) {
			return;
		}
		try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
			int n = in.readInt();
			for (int i = 0; i < n; i++) {
				long k = in.readLong();
				short[] t = new short[16];
				for (int j = 0; j < 16; j++) {
					t[j] = in.readShort();
				}
				TILES.put(k, t);
			}
		} catch (IOException e) {
			TILES.clear(); // a broken file: the map is simply drawn again as the lord travels
		}
	}

	private static void save(MinecraftServer server) {
		if (!dirty) {
			return;
		}
		dirty = false;
		try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file(server))))) {
			out.writeInt(TILES.size());
			for (Map.Entry<Long, short[]> e : TILES.entrySet()) {
				out.writeLong(e.getKey());
				for (short v : e.getValue()) {
					out.writeShort(v);
				}
			}
		} catch (IOException e) {
			dirty = true;
		}
	}

	private static Path detailFile(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("kingdomquest_detail.bin");
	}

	private static void openDetail(MinecraftServer server) {
		Path file = detailFile(server);
		if (!Files.exists(file)) {
			return;
		}
		try (DataInputStream in = new DataInputStream(new java.util.zip.InflaterInputStream(new java.io.BufferedInputStream(Files.newInputStream(file))))) {
			int n = in.readInt();
			for (int i = 0; i < n; i++) {
				long k = in.readLong();
				short[] t = new short[256];
				for (int j = 0; j < 256; j++) {
					t[j] = in.readShort();
				}
				DETAIL.put(k, t);
			}
			int stale = in.readInt();
			for (int i = 0; i < stale; i++) {
				STALE.add(in.readLong());
			}
		} catch (IOException e) {
			DETAIL.clear(); // drawn again where the lord goes
			STALE.clear();
		}
	}

	private static void saveDetail(MinecraftServer server) {
		if (!detailDirty) {
			return;
		}
		detailDirty = false;
		try (DataOutputStream out = new DataOutputStream(new java.util.zip.DeflaterOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(detailFile(server)))))) {
			out.writeInt(DETAIL.size());
			for (Map.Entry<Long, short[]> e : DETAIL.entrySet()) {
				out.writeLong(e.getKey());
				for (short v : e.getValue()) {
					out.writeShort(v);
				}
			}
			out.writeInt(STALE.size());
			for (long k : STALE) {
				out.writeLong(k);
			}
		} catch (IOException e) {
			detailDirty = true;
		}
	}

	/** The builders changed a block here (or shaped the land): its chunk is drawn again. Cheap: call it per block. */
	static void touched(int x, int z) {
		if (STALE.add(key(x >> 4, z >> 4))) {
			detailDirty = true;
		}
	}

	/** Draws a loaded chunk block by block (and its 4-block tile with it). False when it isn't loaded. */
	private static boolean sampleDetail(ServerLevel level, int cx, int cz) {
		if (level.getChunkSource().getChunkNow(cx, cz) == null) {
			return false;
		}
		short[] t = new short[256];
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		boolean northLoaded = level.getChunkSource().getChunkNow(cx, cz - 1) != null;
		int[] north = new int[16];
		for (int i = 0; i < 16; i++) {
			north[i] = northLoaded ? column(level, pos, cx * 16 + i, cz * 16 - 1)[0] : Integer.MIN_VALUE;
		}
		for (int j = 0; j < 16; j++) {
			for (int i = 0; i < 16; i++) {
				int[] c = column(level, pos, cx * 16 + i, cz * 16 + j);
				t[j * 16 + i] = pack(c[1], north[i] == Integer.MIN_VALUE ? 220 : shade(c[0], north[i]));
				north[i] = c[0];
			}
		}
		long k = key(cx, cz);
		DETAIL.put(k, t);
		STALE.remove(k);
		detailDirty = true;
		short[] tile = new short[16];
		for (int j = 0; j < 4; j++) {
			for (int i = 0; i < 4; i++) {
				tile[j * 4 + i] = t[(j * 4 + 2) * 16 + i * 4 + 1];
			}
		}
		TILES.put(k, tile);
		dirty = true;
		return true;
	}

	private static short pack(int rgb, int shade) {
		int r = (rgb >> 16 & 255) * shade / 255;
		int g = (rgb >> 8 & 255) * shade / 255;
		int b = (rgb & 255) * shade / 255;
		int v = (r >> 3) << 11 | (g >> 2) << 5 | b >> 3;
		return (short) (v == 0 ? 1 : v);
	}

	/** Height and map colour of the top block of a loaded column: {y, rgb}. */
	private static int[] column(ServerLevel level, BlockPos.MutableBlockPos pos, int x, int z) {
		int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
		pos.set(x, y, z);
		BlockState st = level.getBlockState(pos);
		int col = st.getMapColor(level, pos).col;
		for (int i = 0; i < 8 && col == 0 && y > level.getMinY(); i++) {
			y--;
			pos.set(x, y, z);
			st = level.getBlockState(pos);
			col = st.getMapColor(level, pos).col;
		}
		return new int[] {y, col};
	}

	private static int shade(int y, int north) {
		return y > north ? 255 : y == north ? 220 : 180;
	}

	private static boolean sample(ServerLevel level, int cx, int cz) {
		if (level.getChunkSource().getChunkNow(cx, cz) == null) {
			return false;
		}
		short[] t = new short[16];
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int j = 0; j < 4; j++) {
			for (int i = 0; i < 4; i++) {
				int x = cx * 16 + i * 4 + 1;
				int z = cz * 16 + j * 4 + 2;
				int[] c = column(level, pos, x, z);
				int[] n = column(level, pos, x, z - 1);
				t[j * 4 + i] = pack(c[1], shade(c[0], n[0]));
			}
		}
		TILES.put(key(cx, cz), t);
		dirty = true;
		return true;
	}

	/** Called every tick: now and then the chunks around each player that are not on the map yet are drawn. */
	static void tick(MinecraftServer server) {
		if (server.getTickCount() % 40 != 0) {
			return;
		}
		open(server);
		ServerLevel level = server.overworld();
		int budget = 48;
		for (ServerPlayer p : level.players()) {
			int pcx = p.getBlockX() >> 4;
			int pcz = p.getBlockZ() >> 4;
			for (int r = 0; r <= 9 && budget > 0; r++) {
				for (int dx = -r; dx <= r && budget > 0; dx++) {
					for (int dz = -r; dz <= r && budget > 0; dz++) {
						if (Math.max(Math.abs(dx), Math.abs(dz)) == r && !TILES.containsKey(key(pcx + dx, pcz + dz))
								&& sample(level, pcx + dx, pcz + dz)) {
							budget--;
						}
					}
				}
			}
		}
		// what the builders changed, as soon as it is loaded: a few chunks every two seconds
		int redraw = 12;
		for (java.util.Iterator<Long> it = new ArrayList<>(STALE).iterator(); it.hasNext() && redraw > 0;) {
			long k = it.next();
			if (sampleDetail(level, (int) (k >> 32), (int) k)) {
				redraw--;
			}
		}
		if (server.getTickCount() % 1200 == 0) {
			save(server);
			saveDetail(server);
		}
	}

	/** Draws the loaded chunks around a place again (a settlement changes as it is built). */
	static void refresh(ServerLevel level, BlockPos center, int chunks) {
		open(level.getServer());
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				sample(level, (center.getX() >> 4) + dx, (center.getZ() >> 4) + dz);
			}
		}
		save(level.getServer());
	}

	private static JsonObject json(int x0, int z0, int step, int w, int h, short[] px) {
		return json(x0, z0, step, w, h, px, false);
	}

	private static JsonObject json(int x0, int z0, int step, int w, int h, short[] px, boolean deflate) {
		byte[] bytes = new byte[px.length * 2];
		for (int i = 0; i < px.length; i++) {
			bytes[i * 2] = (byte) (px[i] >> 8);
			bytes[i * 2 + 1] = (byte) px[i];
		}
		if (deflate) {
			java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
			try (java.util.zip.DeflaterOutputStream z = new java.util.zip.DeflaterOutputStream(buf)) {
				z.write(bytes);
			} catch (IOException e) {
				throw new IllegalStateException(e); // in memory: never
			}
			bytes = buf.toByteArray();
		}
		JsonObject j = new JsonObject();
		j.addProperty("x0", x0);
		j.addProperty("z0", z0);
		j.addProperty("step", step);
		j.addProperty("w", w);
		j.addProperty("h", h);
		j.addProperty("data", Base64.getEncoder().encodeToString(bytes));
		if (deflate) {
			j.addProperty("z", true);
		}
		return j;
	}

	/** The remembered map of an area, at 4, 8 or 16 blocks per cell so it stays at most 320 cells wide. */
	static JsonObject layer(MinecraftServer server, int x0, int z0, int x1, int z1) {
		return layer(server, x0, z0, x1, z1, false);
	}

	/** The same, sent deflated when {@code deflate} (the realm's land around every place, many layers at once). */
	static JsonObject layer(MinecraftServer server, int x0, int z0, int x1, int z1, boolean deflate) {
		open(server);
		int step = 4;
		while (Math.max(x1 - x0, z1 - z0) / step > 320 && step < 16) {
			step *= 2;
		}
		x0 = Math.floorDiv(x0, 16) * 16;
		z0 = Math.floorDiv(z0, 16) * 16;
		int w = Math.min(320, (x1 - x0) / step + 1);
		int h = Math.min(320, (z1 - z0) / step + 1);
		short[] px = new short[w * h];
		for (int j = 0; j < h; j++) {
			for (int i = 0; i < w; i++) {
				int x = x0 + i * step;
				int z = z0 + j * step;
				short[] t = TILES.get(key(x >> 4, z >> 4));
				if (t != null) {
					px[j * w + i] = t[((z & 15) >> 2) * 4 + ((x & 15) >> 2)];
				}
			}
		}
		return json(x0, z0, step, w, h, px, deflate);
	}

	/** Largest side of a site's plan in blocks at one block per pixel; a bigger site is drawn at two blocks per pixel. */
	private static final int PLAN_MAX = 768;

	/**
	 * A settlement's whole site from above, one colour per block: the chunks around the lord and the stale ones are
	 * drawn now, the rest come from the remembered detail (or the 4-block map where a chunk was never seen). Sent
	 * deflated ("z"), so a large site still fits in one message.
	 */
	static JsonObject plan(ServerLevel level, int x0, int z0, int x1, int z1, BlockPos lord) {
		open(level.getServer());
		int step = Math.max(x1 - x0, z1 - z0) + 1 > PLAN_MAX ? 2 : 1;
		int w = Math.min(PLAN_MAX, (x1 - x0) / step + 1);
		int h = Math.min(PLAN_MAX, (z1 - z0) / step + 1);
		int lcx = lord == null ? Integer.MIN_VALUE : lord.getX() >> 4, lcz = lord == null ? 0 : lord.getZ() >> 4;
		for (int cx = x0 >> 4; cx <= (x0 + (w - 1) * step) >> 4; cx++) {
			for (int cz = z0 >> 4; cz <= (z0 + (h - 1) * step) >> 4; cz++) {
				long k = key(cx, cz);
				boolean near = Math.abs(cx - lcx) <= 4 && Math.abs(cz - lcz) <= 4; // he may have changed things himself
				if (near || STALE.contains(k) || !DETAIL.containsKey(k)) {
					sampleDetail(level, cx, cz);
				}
			}
		}
		short[] px = new short[w * h];
		for (int j = 0; j < h; j++) {
			for (int i = 0; i < w; i++) {
				int x = x0 + i * step;
				int z = z0 + j * step;
				long k = key(x >> 4, z >> 4);
				short[] d = DETAIL.get(k);
				if (d != null) {
					px[j * w + i] = d[(z & 15) * 16 + (x & 15)];
				} else {
					short[] t = TILES.get(k);
					if (t != null) {
						px[j * w + i] = t[((z & 15) >> 2) * 4 + ((x & 15) >> 2)];
					}
				}
			}
		}
		saveDetail(level.getServer());
		save(level.getServer());
		JsonObject j = json(x0, z0, step, w, h, px, true);
		return j;
	}
}
