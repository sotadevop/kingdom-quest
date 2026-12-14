package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import io.github.sotadevop.kingdomquest.building.Layout;
import io.github.sotadevop.kingdomquest.building.Template;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.storage.LevelResource;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The grading plan of a site (design 19.10, user 2026-11-23): one height map for the whole site, planned once at the
 * founding for the final layout of every tier and kept with the settlement (in the world folder), never planned again.
 * Everything that needs a height (plots, streets, walls, moat, gate road, stairs, door steps) reads it.
 *
 * Inside the walls the land is one plateau at a height the mod picks (the median of the site, at most {@link #CAP} from
 * where the charter was used, never under the water of the site). Around it the land falls or climbs back to the
 * untouched land like a natural slope: gentle in sand, steeper in earth, steep and bare in rock; the edge wobbles. The
 * hill looks raise natural hills inside the plateau (a motte for the keep, the church and lord's hills of a hill town),
 * every plot on them a level terrace of its own.
 *
 * The whole site is shaped at the founding, but the builders only work where the game runs (near a player): the plan is
 * done in sections of 16 by 16 columns, the ones by the player first, and a building waits for the sections under it.
 * New ground gets the layers of the land it continues (snow, grass, sand, terracotta), and is covered again with the
 * biome's own trees, flowers, grass and stones, placed with the game's own features, so the earthwork can't be seen.
 */
final class Grade {
	static final int FLAT = 0;
	static final int HILL_CASTLE = 1;
	static final int HILL_TOWN = 2;
	/** Settlement level key of the site look (founding menu). */
	static final String LOOK = "site_look";
	/** Settlement level key of the castle shape (founding menu): 0 square, 1 round (not built yet). */
	static final String SHAPE = "castle_shape";
	/** Flat ground beyond the wall line: the moat, its bank and the landing in front of the gate. */
	static final int PAD = 16;
	/** How far beyond the flat ground the plan reaches with its slopes back to the untouched land. */
	static final int MARGIN = 60;
	/** The plateau lies at most this far above or below the ground where the charter was used. */
	static final int CAP = 12;
	/** Caves under made ground are filled this deep. */
	private static final int CAVES = 20;
	static final int SECTION = 16;
	/** Hill castle: the motte with the keep and the upper square stands this high over the bailey. */
	static final int MOUND = 9;
	/** Hill town: the church hill and the lord's hill. */
	static final int CHURCH_HILL = 12;
	static final int LORD_HILL = 9;
	/** Hills inside the walls climb at most this much per block (about 1 in 1.6: a natural hill, not a pyramid). */
	private static final double HILL_SLOPE = 0.62;

	/** Column kinds. */
	private static final byte UNTOUCHED = 0;
	private static final byte PLATEAU = 1;
	private static final byte MADE = 2;
	private static final byte SLOPE = 3;
	/** A hill inside the walls (hill looks), not on a plot: grown over like the land around until a building comes. */
	private static final byte HILL = 4;
	private static final int FORMAT = 0x4B514731; // "KQG1"
	private static final int FORMAT2 = 0x4B514732; // "KQG2": with the staged shaping

	private static final Map<UUID, Grade> GRADES = new HashMap<>();

	final int x0;
	final int z0;
	final int w;
	final int d;
	/** Top block of the plateau (the bailey), world y. */
	final int plateau;
	final int look;
	/** Tree trunks per column of the land as it was found: how densely the slopes are planted again. */
	final float trees;
	/** Planned top block per column, world y. */
	private final short[] top;
	private final byte[] kind;
	/** Sections shaped, and sections whose new ground got its plants. */
	private final BitSet shaped;
	private final BitSet planted;
	private final int sw;
	private final int sd;
	/*
	 * Staged shaping (user, 2026-11-25: founding flattened the whole site at once, as if the castle were maxed; agreed:
	 * the land is shaped as the settlement grows, outward from the middle). The plan stays the one plan; only what is
	 * claimed gets its planned height: a circle around the heart that grows with the tiers, and the ground every building
	 * job stands on. Around what is claimed the land eases back to the natural ground on a soft slope. Once the walls
	 * come, everything is claimed. Plans saved before this have no natural heights: all claimed.
	 */
	/** The natural ground per column as planned (the generator's guess where the chunk wasn't loaded); null: no staging. */
	private final short[] orig;
	/** The real natural ground, read when a column is first worked (origReal). */
	private final short[] real;
	private final BitSet origReal;
	private final BitSet claimed;
	private boolean all;
	private int circle;
	/** Distance (blocks) of each column to the nearest claimed one, up to {@link #BLEND_MAX}. */
	private short[] dist;
	/** Per section, what its columns were last shaped to: a new claim reshapes only what changes. */
	private final int[] sig;
	/** Columns the last shaping of their section changed: only those are planted (no plants twice). */
	private final BitSet fresh = new BitSet();
	private static final int BLEND_MAX = 48;
	/** Sections with anything to shape. */
	private final BitSet need = new BitSet();
	private boolean done;
	private boolean dirty;
	private long savedAt;

	private Grade(int x0, int z0, int w, int d, int plateau, int look, float trees, short[] top, byte[] kind, BitSet shaped, BitSet planted) {
		this(x0, z0, w, d, plateau, look, trees, top, kind, shaped, planted, null, null, null, null, true, 0, null);
	}

	private Grade(int x0, int z0, int w, int d, int plateau, int look, float trees, short[] top, byte[] kind, BitSet shaped, BitSet planted,
			short[] orig, short[] real, BitSet origReal, BitSet claimed, boolean all, int circle, int[] sig) {
		this.x0 = x0;
		this.z0 = z0;
		this.w = w;
		this.d = d;
		this.plateau = plateau;
		this.look = look;
		this.trees = trees;
		this.top = top;
		this.kind = kind;
		this.shaped = shaped;
		this.planted = planted;
		this.sw = (w + SECTION - 1) / SECTION;
		this.sd = (d + SECTION - 1) / SECTION;
		this.orig = orig;
		this.real = orig == null ? null : real != null && real.length == orig.length ? real : orig.clone();
		this.origReal = origReal == null ? new BitSet() : origReal;
		this.claimed = claimed == null ? new BitSet() : claimed;
		this.all = all || orig == null;
		this.circle = circle;
		this.sig = sig != null && sig.length == this.sw * this.sd ? sig : new int[this.sw * this.sd];
		if (!this.all) {
			computeDist();
		}
		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				if (kind[i * d + k] != UNTOUCHED) {
					this.need.set(i / SECTION * this.sd + k / SECTION);
				}
			}
		}
	}

	// ---- reading the plan ----

	private int index(int x, int z) {
		int i = x - this.x0, k = z - this.z0;
		return i < 0 || k < 0 || i >= this.w || k >= this.d ? -1 : i * this.d + k;
	}

	/** Planned top block (world y) of a column; MIN_VALUE outside the plan. */
	int topAt(int x, int z) {
		int i = index(x, z);
		return i < 0 ? Integer.MIN_VALUE : this.top[i];
	}

	/** The top a column gets with the shaping staged so far (world y; MIN_VALUE outside the plan): the charter's preview. */
	int shapedTop(int x, int z) {
		int i = index(x, z);
		return i < 0 ? Integer.MIN_VALUE : effTop(i);
	}

	/**
	 * The top a shaped column was given (world y), for repairs: a crater there is damage to the kingdom's ground.
	 * MIN_VALUE where the land was left as nature made it, or the shaping hasn't reached it yet.
	 */
	int repairTop(int x, int z) {
		int c = index(x, z);
		if (c < 0 || this.kind[c] == UNTOUCHED || !settled(x, z)) {
			return Integer.MIN_VALUE;
		}
		int t = effTop(c);
		byte k = effKind(c, t);
		// the castle's own ground only: the slopes outside keep the land's own dips and screes (field test
		// 2026-12-14: small hollows in a rocky slope counted as damage on a new kingdom)
		return k == UNTOUCHED || k == SLOPE ? Integer.MIN_VALUE : t;
	}

	/** The kind of land a column is now, by name (field test reports). */
	String kindName(int x, int z) {
		int c = index(x, z);
		if (c < 0) {
			return "outside";
		}
		byte k = effKind(c, effTop(c));
		return switch (k) {
			case PLATEAU -> "plateau";
			case MADE -> "made";
			case SLOPE -> "slope";
			case HILL -> "hill";
			default -> "untouched";
		};
	}

	/**
	 * "Remove castle" (user, 2026-12-14: natural land at its old heights): every column the plan shaped goes back to
	 * the land's own height (the one read before the work, else the world generator's), as a natural slope with the
	 * land's layers, and is planted again like the land around it. The work then runs section by section as usual.
	 */
	void returnToNature(ServerLevel level) {
		ChunkGenerator gen = level.getChunkSource().getGenerator();
		RandomState random = level.getChunkSource().randomState();
		Map<Long, int[]> cache = new HashMap<>();
		for (int i = 0; i < this.w; i++) {
			for (int k = 0; k < this.d; k++) {
				int c = i * this.d + k;
				if (this.kind[c] == UNTOUCHED) {
					continue;
				}
				int nat = this.orig != null ? natOf(this, c) : interpolated(gen, random, level, this.x0 + i, this.z0 + k, cache)[0];
				this.top[c] = (short) nat;
				this.kind[c] = SLOPE;
			}
		}
		this.all = true;
		this.shaped.clear();
		this.planted.clear();
		this.fresh.clear();
		java.util.Arrays.fill(this.sig, 0);
		this.done = false;
		this.dirty = true;
	}

	/** True when the column lies on the plateau inside the walls (or its flat band outside them). */
	boolean onPlateau(int x, int z) {
		int i = index(x, z);
		return i >= 0 && (this.kind[i] == PLATEAU || this.kind[i] == MADE || this.kind[i] == HILL);
	}

	/** Share of the site that is shaped, 0..100. */
	int progress() {
		int need = 0, done = 0;
		for (int s = 0; s < this.sw * this.sd; s++) {
			if (needed(s)) {
				need++;
				if (this.shaped.get(s) && this.planted.get(s)) {
					done++;
				}
			}
		}
		return need == 0 ? 100 : done * 100 / need;
	}

	boolean complete() {
		if (!this.done) {
			BitSet left = (BitSet) this.need.clone();
			BitSet both = (BitSet) this.shaped.clone();
			both.and(this.planted);
			left.andNot(both);
			this.done = left.isEmpty();
		}
		return this.done;
	}

	// ---- staged shaping ----

	/** The height a column is shaped to now: its planned height where claimed, easing back to the natural ground around. */
	private int effTop(int c) {
		if (this.all || this.claimed.get(c)) {
			return this.top[c];
		}
		int nat = this.real[c];
		int diff = this.top[c] - nat;
		if (diff == 0) {
			return this.top[c];
		}
		double band = Math.min(BLEND_MAX, 6 + 1.6 * Math.abs(diff)); // never steeper than a natural slope
		double u = this.dist[c] / band;
		if (u >= 1) {
			return nat;
		}
		double wgt = u * u * (3 - 2 * u);
		return (int) Math.round(this.top[c] + (nat - this.top[c]) * wgt);
	}

	/** What kind of land a column is now: its plan's where claimed, else a slope where it moves, untouched where it doesn't. */
	private byte effKind(int c, int t) {
		if (this.all || this.claimed.get(c)) {
			return this.kind[c];
		}
		return t == this.real[c] ? UNTOUCHED : SLOPE;
	}

	/** Chamfer distance of every column to the nearest claimed one (5 straight, 7 diagonal; in blocks, capped). */
	private void computeDist() {
		int n = this.w * this.d;
		int inf = BLEND_MAX * 5 + 5;
		int[] t = new int[n];
		for (int c = 0; c < n; c++) {
			t[c] = this.claimed.get(c) ? 0 : inf;
		}
		for (int i = 0; i < this.w; i++) {
			for (int k = 0; k < this.d; k++) {
				int c = i * this.d + k, v = t[c];
				if (i > 0) {
					v = Math.min(v, t[c - this.d] + 5);
					if (k > 0) {
						v = Math.min(v, t[c - this.d - 1] + 7);
					}
					if (k + 1 < this.d) {
						v = Math.min(v, t[c - this.d + 1] + 7);
					}
				}
				if (k > 0) {
					v = Math.min(v, t[c - 1] + 5);
				}
				t[c] = v;
			}
		}
		for (int i = this.w - 1; i >= 0; i--) {
			for (int k = this.d - 1; k >= 0; k--) {
				int c = i * this.d + k, v = t[c];
				if (i + 1 < this.w) {
					v = Math.min(v, t[c + this.d] + 5);
					if (k + 1 < this.d) {
						v = Math.min(v, t[c + this.d + 1] + 7);
					}
					if (k > 0) {
						v = Math.min(v, t[c + this.d - 1] + 7);
					}
				}
				if (k + 1 < this.d) {
					v = Math.min(v, t[c + 1] + 5);
				}
				t[c] = v;
			}
		}
		this.dist = new short[n];
		for (int c = 0; c < n; c++) {
			this.dist[c] = (short) Math.min(BLEND_MAX, t[c] / 5);
		}
	}

	/** What a section's columns are shaped to now, as one number: when it changes, the section is shaped again. */
	private int signature(int sec) {
		int si = sec / this.sd, sk = sec % this.sd, h = 1;
		for (int i = si * SECTION; i < Math.min(this.w, (si + 1) * SECTION); i++) {
			for (int k = sk * SECTION; k < Math.min(this.d, (sk + 1) * SECTION); k++) {
				int c = i * this.d + k;
				h = h * 31 + effTop(c) * 7 + effKind(c, effTop(c));
			}
		}
		return h;
	}

	/** After a claim: the sections whose heights change are shaped (and planted) again. */
	private void claimsChanged() {
		if (!this.all) {
			computeDist();
		}
		for (int sec = 0; sec < this.sw * this.sd; sec++) {
			if (!needed(sec) || !this.shaped.get(sec)) {
				continue;
			}
			if (signature(sec) != this.sig[sec]) {
				this.shaped.clear(sec);
				this.planted.clear(sec);
			}
		}
		this.done = false;
		this.dirty = true;
	}

	/** The ground of a building job (world columns), with room around it: shaped to the plan before the job. */
	void claim(java.util.Collection<Long> columns, int pad) {
		if (this.all) {
			return;
		}
		boolean changed = false;
		for (long col : columns) {
			int x = BlockPos.getX(col), z = BlockPos.getZ(col);
			for (int a = -pad; a <= pad; a++) {
				for (int b = -pad; b <= pad; b++) {
					int c = index(x + a, z + b);
					if (c >= 0 && !this.claimed.get(c)) {
						this.claimed.set(c);
						changed = true;
					}
				}
			}
		}
		if (changed) {
			claimsChanged();
		}
	}

	/** True when a column has its final height and is shaped: the town's greenery may be planted there. */
	boolean settled(int x, int z) {
		int c = index(x, z);
		if (c < 0) {
			return false;
		}
		int i = c / this.d, k = c % this.d;
		return (this.all || this.claimed.get(c)) && (this.shaped.get(i / SECTION * this.sd + k / SECTION) || !needed(i / SECTION * this.sd + k / SECTION));
	}

	/** Everything to its plan: the walls are coming. */
	void claimAll() {
		if (!this.all) {
			this.all = true;
			claimsChanged();
		}
	}

	/** The tier's yard: a circle around the heart, growing with the settlement; everything once the walls come. */
	void stage(Settlement s) {
		if (this.all) {
			return;
		}
		int main = s.level(Settlement.MAIN);
		if (s.level(Progression.WALLS) > 0 || main >= 9) {
			this.all = true;
			claimsChanged();
			return;
		}
		int r = main <= 1 ? 10 : main <= 3 ? 22 : main <= 6 ? 40 : 64;
		if (r <= this.circle) {
			return;
		}
		this.circle = r;
		int hx = s.heart().getX(), hz = s.heart().getZ();
		for (int i = 0; i < this.w; i++) {
			for (int k = 0; k < this.d; k++) {
				int dx = this.x0 + i - hx, dz = this.z0 + k - hz;
				double wob = noise(this.x0 + i, this.z0 + k, 11) * 4; // a natural edge, not a compass circle
				if (dx * dx + dz * dz <= (r + wob) * (r + wob)) {
					this.claimed.set(i * this.d + k);
				}
			}
		}
		claimsChanged();
	}

	// ---- the settlement's grade ----

	static void forgetAll(MinecraftServer server) {
		if (server != null) {
			for (Map.Entry<UUID, Grade> e : GRADES.entrySet()) {
				if (e.getValue().dirty) {
					e.getValue().save(server, e.getKey());
				}
			}
		}
		GRADES.clear();
	}

	/** A removed castle's plan goes, from memory and from the world folder. */
	static void forget(MinecraftServer server, UUID id) {
		GRADES.remove(id);
		try {
			java.nio.file.Files.deleteIfExists(file(server, id));
		} catch (java.io.IOException e) {
			io.github.sotadevop.kingdomquest.KingdomQuest.LOG.warn("KingdomQuest: could not delete the site plan of {}", id, e);
		}
	}

	private static Path file(MinecraftServer server, UUID id) {
		return server.getWorldPath(LevelResource.ROOT).resolve("kingdomquest_sites").resolve(id + ".grade");
	}

	/**
	 * The settlement's grade: remembered or read from the world folder. A settlement founded before grading existed
	 * gets a plan of its land as it is (nothing to shape), so everything that reads heights still works. Null while
	 * the site of such an old settlement isn't loaded.
	 */
	static Grade of(MinecraftServer server, Settlement s) {
		Grade g = GRADES.get(s.id());
		if (g != null) {
			return g;
		}
		Path file = file(server, s.id());
		if (Files.exists(file)) {
			try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
				int format = in.readInt();
				if (format == FORMAT || format == FORMAT2) {
					int x0 = in.readInt(), z0 = in.readInt(), w = in.readInt(), d = in.readInt();
					int plateau = in.readInt(), look = in.readInt();
					float trees = in.readFloat();
					if (w > 0 && d > 0 && (long) w * d <= 1 << 21) {
						short[] top = new short[w * d];
						for (int i = 0; i < top.length; i++) {
							top[i] = in.readShort();
						}
						byte[] kind = new byte[w * d];
						in.readFully(kind);
						BitSet shaped = BitSet.valueOf(in.readNBytes(in.readInt()));
						BitSet planted = BitSet.valueOf(in.readNBytes(in.readInt()));
						if (format == FORMAT2 && in.readBoolean()) {
							short[] orig = new short[w * d];
							for (int i = 0; i < orig.length; i++) {
								orig[i] = in.readShort();
							}
							short[] real = new short[w * d];
							for (int i = 0; i < real.length; i++) {
								real[i] = in.readShort();
							}
							BitSet origReal = BitSet.valueOf(in.readNBytes(in.readInt()));
							BitSet claimed = BitSet.valueOf(in.readNBytes(in.readInt()));
							boolean all = in.readBoolean();
							int circle = in.readInt();
							int[] sig = new int[in.readInt()];
							for (int i = 0; i < sig.length; i++) {
								sig[i] = in.readInt();
							}
							g = new Grade(x0, z0, w, d, plateau, look, trees, top, kind, shaped, planted, orig, real, origReal, claimed, all, circle, sig);
						} else {
							g = new Grade(x0, z0, w, d, plateau, look, trees, top, kind, shaped, planted);
						}
					}
				}
			} catch (IOException e) {
				g = null;
			}
		}
		if (g == null) {
			g = asFound(server.overworld(), s);
			if (g == null) {
				return null;
			}
			g.save(server, s.id());
		}
		GRADES.put(s.id(), g);
		return g;
	}

	void save(MinecraftServer server, UUID id) {
		Path file = file(server, id);
		try {
			Files.createDirectories(file.getParent());
			try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))) {
				out.writeInt(FORMAT2);
				out.writeInt(this.x0);
				out.writeInt(this.z0);
				out.writeInt(this.w);
				out.writeInt(this.d);
				out.writeInt(this.plateau);
				out.writeInt(this.look);
				out.writeFloat(this.trees);
				for (short t : this.top) {
					out.writeShort(t);
				}
				out.write(this.kind);
				byte[] a = this.shaped.toByteArray();
				out.writeInt(a.length);
				out.write(a);
				byte[] b = this.planted.toByteArray();
				out.writeInt(b.length);
				out.write(b);
				out.writeBoolean(this.orig != null);
				if (this.orig != null) {
					for (short o : this.orig) {
						out.writeShort(o);
					}
					for (short o : this.real) {
						out.writeShort(o);
					}
					byte[] c = this.origReal.toByteArray();
					out.writeInt(c.length);
					out.write(c);
					byte[] e = this.claimed.toByteArray();
					out.writeInt(e.length);
					out.write(e);
					out.writeBoolean(this.all);
					out.writeInt(this.circle);
					out.writeInt(this.sig.length);
					for (int v : this.sig) {
						out.writeInt(v);
					}
				}
			}
			this.dirty = false;
		} catch (IOException e) {
			KingdomQuest.LOG.warn("KingdomQuest: site plan of {} not saved", id, e);
		}
	}

	/** Puts a freshly planned grade in place for a new settlement and saves it. */
	void adopt(MinecraftServer server, UUID id) {
		GRADES.put(id, this);
		save(server, id);
	}

	// ---- planning ----

	/** How far inside the wall line a world column lies (negative outside), for a heart and rotation. */
	static double inside(BlockPos heart, Rotation r, boolean round, int x, int z) {
		BlockPos b = Template.rotate(new BlockPos(x - heart.getX(), 0, z - heart.getZ()), back(r));
		return Layout.inside(round, b.getX() + Layout.HX, b.getZ() + Layout.HZ);
	}

	/** The world rectangle of the wall ring for a heart and rotation: x0, z0, x1, z1. */
	static int[] ringBox(BlockPos heart, Rotation r) {
		return ringBox(heart, r, false);
	}

	/** The world rectangle of a square or round castle's wall ring (the round one's box): x0, z0, x1, z1. */
	static int[] ringBox(BlockPos heart, Rotation r, boolean round) {
		int[] ring = Layout.ring(round);
		BlockPos a = heart.offset(Template.rotate(new BlockPos(ring[0], 0, ring[1]), r));
		BlockPos b = heart.offset(Template.rotate(new BlockPos(ring[2], 0, ring[3]), r));
		return new int[] {Math.min(a.getX(), b.getX()), Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), Math.max(a.getZ(), b.getZ())};
	}

	/** A plan that leaves the land as it is (settlements founded before grading). */
	private static Grade asFound(ServerLevel level, Settlement s) {
		Rotation r = Rotation.values()[s.rotation()];
		int[] box = ringBox(s.heart(), r, Settlements.round(s));
		int x0 = box[0] - PAD - 8, z0 = box[1] - PAD - 8;
		int w = box[2] - box[0] + 1 + 2 * (PAD + 8), d = box[3] - box[1] + 1 + 2 * (PAD + 8);
		for (int i = 0; i < w + 16; i += 16) {
			for (int k = 0; k < d + 16; k += 16) {
				if (!level.hasChunk((x0 + Math.min(i, w - 1)) >> 4, (z0 + Math.min(k, d - 1)) >> 4)) {
					return null;
				}
			}
		}
		Set<Long> built = new HashSet<>();
		s.built().values().forEach(built::addAll);
		short[] top = new short[w * d];
		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				top[i * d + k] = (short) SiteWork.groundDeep(level, x0 + i, z0 + k, s.heart().getY(), built);
			}
		}
		BitSet all = new BitSet();
		Grade g = new Grade(x0, z0, w, d, s.heart().getY() - 1, FLAT, 0, top, new byte[w * d], all, all);
		g.shaped.set(0, g.sw * g.sd);
		g.planted.set(0, g.sw * g.sd);
		return g;
	}

	/** The result of planning: the grade, the heart (moved to the plateau or the motte) and each plot's level. */
	record Planned(Grade grade, BlockPos heart, Map<String, Integer> lifts) {
	}

	/**
	 * Plans the site for a settlement founded at {@code clicked} (the block above the ground where the charter was used),
	 * with its gate side {@code r} and the look chosen in the founding menu. Reads the world where it is loaded and the
	 * world generator's own heights elsewhere.
	 */
	static Planned plan(ServerLevel level, BlockPos clicked, Rotation r, int look, boolean round) {
		return plan(level, clicked, r, look, round, null, null, -1);
	}

	/** The natural land of a column for a new plan of a shaped site: {bed, water surface, material}, or null to read the land. */
	interface Natural {
		int[] at(int x, int z);
	}

	/**
	 * A new plan for a settlement's site, for "Rebuild all" (user, 2026-12-13: an existing kingdom gets the current
	 * generation after an update). The land the old plan shaped is planned from the natural ground the old plan
	 * recorded (where the builders first worked a column, the ground they found; the generator's guess elsewhere),
	 * not from the shaped land; beyond the old plan the land is read as it is. The heart and the plateau's height stay
	 * where they are: everything built, every stored position and the lord's own plot hang on them. Slopes, moat
	 * band, hills and plot heights follow the current rules. The staging (what is claimed) starts over and is grown
	 * again by {@link #stage}, so nothing beyond the tier's yard is shaped before its time.
	 */
	static Planned replan(ServerLevel level, Settlement s) {
		Grade old = of(level.getServer(), s);
		if (old == null) {
			return null;
		}
		ChunkGenerator gen = level.getChunkSource().getGenerator();
		RandomState random = level.getChunkSource().randomState();
		Map<Long, int[]> cache = new HashMap<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		Natural nat = (x, z) -> {
			int c = old.index(x, z);
			if (c < 0) {
				return null; // beyond the old plan: the land as it is
			}
			// inside it, always the recorded ground: even untouched columns may carry camps and roads now
			int[] g = interpolated(gen, random, level, x, z, cache);
			int bed = old.orig == null ? g[0] : natOf(old, c);
			// water stands where the generator has it over its floor (seas, rivers); the bed is the recorded one
			int surf = g[1] > g[0] ? Math.max(bed, g[1]) : bed;
			byte mat = 1;
			if (level.hasChunk(x >> 4, z >> 4)) {
				BlockState st = level.getBlockState(pos.set(x, bed, z));
				mat = st.isAir() ? 1 : material(st);
			}
			return new int[] {bed, surf, mat};
		};
		int forced = old.plateau;
		Planned p = plan(level, s.heart(), Rotation.values()[s.rotation()], s.level(LOOK), s.level(SHAPE) == 1, nat, forced, old.trees);
		// the natural ground the old plan knew counts as read: the shaped land is not natural ground
		for (int i = 0; i < p.grade().w; i++) {
			for (int k = 0; k < p.grade().d; k++) {
				int c = old.index(p.grade().x0 + i, p.grade().z0 + k);
				if (c >= 0) {
					p.grade().origReal.set(i * p.grade().d + k);
				}
			}
		}
		return p;
	}

	/** The natural ground of a column of a staged plan: the real one where it was read, else the planned guess. */
	private static int natOf(Grade g, int c) {
		return g.origReal.get(c) ? g.real[c] : g.orig[c];
	}

	private static Planned plan(ServerLevel level, BlockPos clicked, Rotation r, int look, boolean round, Natural natural, Integer forcedPlateau,
			float forcedTrees) {
		int[] ring = ringBox(clicked, r, round);
		// the places outside the walls that are levelled with the plateau (the tournament field), as world rectangles;
		// the plan reaches far enough around them for their slopes back to the land
		List<int[]> outside = new ArrayList<>();
		for (int[] o : Layout.outside().values()) {
			BlockPos a = clicked.offset(Template.rotate(new BlockPos(o[0] - Layout.HX, 0, o[1] - Layout.HZ), r));
			BlockPos c = clicked.offset(Template.rotate(new BlockPos(o[2] - Layout.HX, 0, o[3] - Layout.HZ), r));
			outside.add(new int[] {Math.min(a.getX(), c.getX()), Math.min(a.getZ(), c.getZ()), Math.max(a.getX(), c.getX()), Math.max(a.getZ(), c.getZ())});
		}
		int bx0 = ring[0] - PAD - MARGIN, bz0 = ring[1] - PAD - MARGIN, bx1 = ring[2] + PAD + MARGIN, bz1 = ring[3] + PAD + MARGIN;
		for (int[] o : outside) {
			bx0 = Math.min(bx0, o[0] - 40);
			bz0 = Math.min(bz0, o[1] - 40);
			bx1 = Math.max(bx1, o[2] + 40);
			bz1 = Math.max(bz1, o[3] + 40);
		}
		int x0 = bx0, z0 = bz0;
		int w = bx1 - bx0 + 1, d = bz1 - bz0 + 1;
		int n = w * d;
		int[] bed = new int[n];
		int[] surf = new int[n];
		byte[] mat = new byte[n]; // 0 loose (sand, gravel, snow), 1 earth, 2 rock
		int trunks = 0, dry = 0;
		ChunkGenerator gen = level.getChunkSource().getGenerator();
		RandomState random = level.getChunkSource().randomState();
		Map<Long, int[]> sampled = new HashMap<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				int x = x0 + i, z = z0 + k, c = i * d + k;
				int[] known = natural == null ? null : natural.at(x, z);
				if (known != null) {
					bed[c] = known[0];
					surf[c] = known[1];
					mat[c] = (byte) known[2];
				} else if (level.hasChunk(x >> 4, z >> 4)) {
					int[] l = land(level, x, z);
					bed[c] = l[0];
					surf[c] = l[1];
					BlockState st = level.getBlockState(pos.set(x, l[0], z));
					mat[c] = material(st);
					if (l[0] == l[1]) {
						dry++;
						if (level.getBlockState(pos.set(x, l[0] + 1, z)).is(BlockTags.LOGS)) {
							trunks++;
						}
					}
				} else {
					// the generator's heights, every 4 blocks and between them interpolated: cheap enough for a whole site
					int[] h = interpolated(gen, random, level, x, z, sampled);
					bed[c] = h[0];
					surf[c] = Math.max(h[0], h[1]);
					mat[c] = 1;
				}
			}
		}
		// the plateau: the median of the land inside the walls (water at its surface), near the charter's spot, dry
		List<Integer> heights = new ArrayList<>();
		int water = Integer.MIN_VALUE;
		for (int x = ring[0] - PAD; x <= ring[2] + PAD; x += 2) {
			for (int z = ring[1] - PAD; z <= ring[3] + PAD; z += 2) {
				int c = (x - x0) * d + (z - z0);
				if (x >= ring[0] && x <= ring[2] && z >= ring[1] && z <= ring[3] && (!round || inside(clicked, r, round, x, z) >= 0)) {
					heights.add(surf[c]);
				}
				if (surf[c] > bed[c]) {
					water = Math.max(water, surf[c]);
				}
			}
		}
		java.util.Collections.sort(heights);
		int ground = clicked.getY() - 1;
		int p = Math.max(ground - CAP, Math.min(ground + CAP, heights.get(heights.size() / 2)));
		if (water != Integer.MIN_VALUE) {
			p = Math.max(p, water + 1); // a castle in the water stands on an island of its own
		}
		if (forcedPlateau != null) {
			p = forcedPlateau; // a new plan of a built site keeps its plateau
		}
		// the relief inside the walls (hill looks), relative to the plateau, and the level of every plot on it
		Rotation back = back(r);
		double[] relief = new double[n];
		boolean[] fixed = new boolean[n];
		Map<String, int[]> plots = new HashMap<>(Layout.plots());
		Layout.reserved().forEach(plots::put);
		List<double[]> hills = hills(look);

		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				BlockPos b = Template.rotate(new BlockPos(x0 + i - clicked.getX(), 0, z0 + k - clicked.getZ()), back);
				int bx = b.getX() + Layout.HX, bz = b.getZ() + Layout.HZ;
				double hgt = 0;
				for (double[] h : hills) {
					double dx = Math.max(0, Math.max(h[0] - bx, bx - h[2]));
					double dz = Math.max(0, Math.max(h[1] - bz, bz - h[3]));
					double dist = Math.sqrt(dx * dx + dz * dz) + noise(x0 + i, z0 + k, 7) * 2.5;
					hgt = Math.max(hgt, h[4] - Math.max(0, dist) * h[5]);
				}
				// the walls and the moat lie on the plateau itself: no hill climbs them (a hill's back may fall steeply to them)
				int inWall = (int) Math.floor(Layout.inside(round, bx, bz));
				hgt = Math.min(hgt, Math.max(0, inWall - 6));
				relief[i * d + k] = Math.max(0, hgt);
				if (inWall < 6) {
					fixed[i * d + k] = true;
				}
			}
		}
		Map<String, Integer> lifts = new HashMap<>();
		boolean[] plot = new boolean[n];
		if (!hills.isEmpty()) {
			// every plot is a level terrace: at the height of the hill where it stands (its median), two blocks around it
			for (Map.Entry<String, int[]> e : plots.entrySet()) {
				int[] pl = e.getValue();
				List<Integer> idx = cells(clicked, r, x0, z0, w, d, pl[0] - 2, pl[1] - 2, pl[2] + 2, pl[3] + 2);
				if (idx.isEmpty()) {
					continue;
				}
				double[] hs = idx.stream().mapToDouble(c -> relief[c]).sorted().toArray();
				int lvl = (int) Math.round(hs[hs.length / 2]);
				for (int c : idx) {
					relief[c] = lvl;
					fixed[c] = true;
					plot[c] = true;
				}
				lifts.put(e.getKey(), lvl);
			}
			// a street is level across its width wherever it crosses a hill: it climbs along, never sideways
			for (int[] st : Layout.streets(round)) {
				boolean alongZ = st[4] == 0;
				for (int a = alongZ ? st[1] : st[0]; a <= (alongZ ? st[3] : st[2]); a++) {
					List<Integer> across = alongZ ? cells(clicked, r, x0, z0, w, d, st[0], a, st[2], a) : cells(clicked, r, x0, z0, w, d, a, st[1], a, st[3]);
					if (across.isEmpty() || across.stream().anyMatch(c -> plot[c])) {
						continue;
					}
					double v = across.stream().mapToDouble(c -> relief[c]).average().orElse(0);
					for (int c : across) {
						relief[c] = v;
						fixed[c] = true;
					}
				}
			}
			smoothRelief(relief, fixed, w, d);
		}
		int heartLevel = look == HILL_CASTLE ? MOUND : 0;
		for (Map.Entry<String, Integer> e : lifts.entrySet()) {
			e.setValue(e.getValue() - heartLevel);
		}
		lifts.put(Progression.GATE, -heartLevel); // the gate stands in the wall, on the plateau

		// what stays flat: the ring and its band, its edge wobbling a little
		float[] cut = new float[n];
		float[] fill = new float[n];
		float[] hi = new float[n];
		float[] lo = new float[n];
		byte[] kind = new byte[n];
		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				int c = i * d + k, x = x0 + i, z = z0 + k;
				// the flat band's edge wanders (never closer than the moat and the landing need) and its corners are round
				double pad = PAD + 3 + noise(x, z, 16) * 6 + noise(x - 71, z + 29, 5) * 1.5;
				// a square castle's platform has wide round corners, like a natural island, not a box (user, 2026-11-25):
				// the distance is taken from the ring drawn in by CORNER with that radius (the wall's corners still lie
				// on the flat band)
				final int corner = 28;
				double ox = Math.max(0, Math.max(ring[0] + corner - x, x - ring[2] + corner)), oz = Math.max(0, Math.max(ring[1] + corner - z, z - ring[3] + corner));
				double out = round ? Math.max(0, -inside(clicked, r, true, x, z)) : Math.max(0, Math.sqrt(ox * ox + oz * oz) - corner);
				boolean flat = out <= Math.max(PAD - 3, pad);
				for (int[] o : outside) {
					flat |= x >= o[0] - 2 && x <= o[2] + 2 && z >= o[1] - 2 && z <= o[3] + 2;
				}
				double vary = 0.65 + 0.7 * (noise(x + 913, z - 377, 9) * 0.5 + 0.5);
				// never steeper than two blocks a block: a rock face, not a cliff
				cut[c] = (float) Math.min(1.9, vary * switch (mat[c]) { case 0 -> 0.7; case 2 -> 1.7; default -> 1.0; });
				fill[c] = (float) Math.min(1.9, vary * switch (mat[c]) { case 0 -> 0.7; case 2 -> 1.4; default -> 1.0; });
				if (flat) {
					hi[c] = lo[c] = (float) (p + relief[c]);
					kind[c] = PLATEAU;
				} else {
					hi[c] = Float.MAX_VALUE;
					lo[c] = -Float.MAX_VALUE;
				}
			}
		}
		envelope(hi, cut, kind, w, d, true);
		envelope(lo, fill, kind, w, d, false);
		short[] top = new short[n];
		for (int c = 0; c < n; c++) {
			int g = bed[c];
			int t;
			if (kind[c] == PLATEAU) {
				t = (int) Math.round(hi[c]);
			} else {
				// a column under water outside the plateau keeps its water: the bank only goes down to the bed
				t = (int) Math.max(Math.ceil(lo[c]), Math.min(Math.floor(hi[c]), g));
			}
			top[c] = (short) t;
			if (kind[c] == PLATEAU) {
				kind[c] = relief[c] >= 1 && !plot[c] ? HILL : t == g && surf[c] == g ? PLATEAU : MADE;
			} else if (t != g) {
				kind[c] = SLOPE;
			}
		}
		// water outside keeps its banks: land beside it is never cut below its surface (or it floods the cut)
		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				int c = i * d + k;
				if (kind[c] != SLOPE || surf[c] > bed[c]) {
					continue;
				}
				for (int a = -2; a <= 2; a++) {
					for (int b = -2; b <= 2; b++) {
						int ni = i + a, nk = k + b;
						if (ni >= 0 && nk >= 0 && ni < w && nk < d) {
							int nc = ni * d + nk;
							if (surf[nc] > bed[nc] && kind[nc] != PLATEAU && kind[nc] != MADE && top[c] < surf[nc]) {
								top[c] = (short) surf[nc];
							}
						}
					}
				}
			}
		}
		// the plan's own edge always meets the land as it is: near it a slope eases back to the land, no step at the edge
		for (int i = 0; i < w; i++) {
			for (int k = 0; k < d; k++) {
				int c = i * d + k, edge = Math.min(Math.min(i, k), Math.min(w - 1 - i, d - 1 - k));
				if (edge == 0) {
					top[c] = (short) bed[c];
					kind[c] = UNTOUCHED;
				} else if (kind[c] == SLOPE) {
					// a cone from the plan's edge back to the land, continuous with the slopes from the plateau
					int reach = (int) Math.floor(edge * (top[c] < bed[c] ? cut[c] : fill[c]));
					int t = Math.max(bed[c] - reach, Math.min(bed[c] + reach, top[c]));
					top[c] = (short) t;
					if (t == bed[c]) {
						kind[c] = UNTOUCHED;
					}
				}
			}
		}
		float trees = forcedTrees >= 0 ? forcedTrees : dry == 0 ? 0 : Math.min(0.08f, (float) trunks / dry);
		short[] orig = new short[n];
		for (int c = 0; c < n; c++) {
			orig[c] = (short) bed[c];
		}
		Grade grade = new Grade(x0, z0, w, d, p, look, trees, top, kind, new BitSet(), new BitSet(), orig, null, new BitSet(), new BitSet(), false, 0, null);
		BlockPos heart = new BlockPos(clicked.getX(), p + heartLevel + 1, clicked.getZ());
		return new Planned(grade, heart, lifts);
	}

	/** Hills of a look in the base frame: x0, z0, x1, z1 of the flat top, its height over the plateau, its flanks' slope. */
	private static List<double[]> hills(int look) {
		List<double[]> out = new ArrayList<>();
		if (look == HILL_CASTLE) {
			// the motte: the keep, the upper square and its houses on top, the bailey around it
			int[] main = Layout.plot(Settlement.MAIN);
			int[] sq = Layout.square();
			if (main != null) {
				// a motte's flanks are steeper than a natural hill's (about 1 in 1.25)
				out.add(new double[] {Math.min(main[0], sq[0]) - 3, Math.min(main[1], sq[1]) - 3, Math.max(main[2], sq[2]) + 3,
						Math.max(main[3], sq[3]) + 3, MOUND, 0.8});
			}
		} else if (look == HILL_TOWN) {
			// Bamberg: the church on the highest hill, the lord's house on the second, the market in the valley between
			int[] church = Layout.reserved().get("church");
			int[] lord = Layout.plot(Progression.ROYAL);
			if (church != null) {
				out.add(new double[] {church[0] - 3, church[1] - 3, church[2] + 3, church[3] + 3, CHURCH_HILL, HILL_SLOPE});
			}
			if (lord != null) {
				out.add(new double[] {lord[0] - 3, lord[1] - 3, lord[2] + 3, lord[3] + 3, LORD_HILL, HILL_SLOPE});
			}
			// two lower hills (user, 2026-11-25: more hills inside the walls): the monastery's in the east, and one in
			// the south-west with the workshop and the herb garden on its top
			int[] abbey = Layout.plot("monastery");
			if (abbey != null) {
				out.add(new double[] {abbey[0] - 3, abbey[1] - 3, abbey[2] + 3, abbey[3] + 3, 8, HILL_SLOPE});
			}
			int[] shop = Layout.plot("workshop"), herbs = Layout.plot("herbs");
			if (shop != null && herbs != null) {
				out.add(new double[] {Math.min(shop[0], herbs[0]) - 3, Math.min(shop[1], herbs[1]) - 3, Math.max(shop[2], herbs[2]) + 3,
						Math.max(shop[3], herbs[3]) + 3, 7, HILL_SLOPE});
			}
		}
		return out;
	}

	/** Plan cells of a base-frame rectangle. */
	private static List<Integer> cells(BlockPos heart, Rotation r, int x0, int z0, int w, int d, int bx0, int bz0, int bx1, int bz1) {
		List<Integer> out = new ArrayList<>();
		for (int bx = bx0; bx <= bx1; bx++) {
			for (int bz = bz0; bz <= bz1; bz++) {
				BlockPos q = heart.offset(Layout.rel(r, bx, 0, bz));
				int i = q.getX() - x0, k = q.getZ() - z0;
				if (i >= 0 && k >= 0 && i < w && k < d) {
					out.add(i * d + k);
				}
			}
		}
		return out;
	}

	/** Free relief between fixed terraces climbs no more than {@link #HILL_SLOPE} per block either way. */
	private static void smoothRelief(double[] h, boolean[] fixed, int w, int d) {
		for (int pass = 0; pass < 3; pass++) {
			for (int dir = 0; dir < 2; dir++) {
				for (int a = 0; a < w; a++) {
					int i = dir == 0 ? a : w - 1 - a;
					for (int b = 0; b < d; b++) {
						int k = dir == 0 ? b : d - 1 - b;
						int c = i * d + k;
						if (fixed[c]) {
							continue;
						}
						double lo = -1e9, hi = 1e9;
						for (int[] o : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
							int ni = i + o[0], nk = k + o[1];
							if (ni < 0 || nk < 0 || ni >= w || nk >= d) {
								continue;
							}
							double v = h[ni * d + nk];
							lo = Math.max(lo, v - HILL_SLOPE * 1.6);
							hi = Math.min(hi, v + HILL_SLOPE * 1.6);
						}
						if (lo <= hi) {
							h[c] = Math.max(lo, Math.min(hi, h[c]));
						}
					}
				}
			}
		}
	}

	/**
	 * The cone of allowed heights from the plateau: up (cut side) at most {@code slope} per block, or down (fill side).
	 * Chamfer sweeps with diagonal steps of 1.41, a few times over.
	 */
	private static void envelope(float[] h, float[] slope, byte[] kind, int w, int d, boolean up) {
		int[][] fwd = {{-1, 0}, {0, -1}, {-1, -1}, {-1, 1}};
		for (int round = 0; round < 3; round++) {
			for (int pass = 0; pass < 2; pass++) {
				int sgn = pass == 0 ? 1 : -1;
				for (int a = 0; a < w; a++) {
					int i = pass == 0 ? a : w - 1 - a;
					for (int b = 0; b < d; b++) {
						int k = pass == 0 ? b : d - 1 - b;
						int c = i * d + k;
						if (kind[c] == PLATEAU) {
							continue; // the plateau and its hills are the source, not shaped by the cone
						}
						for (int[] o : fwd) {
							int ni = i + o[0] * sgn, nk = k + o[1] * sgn;
							if (ni < 0 || nk < 0 || ni >= w || nk >= d) {
								continue;
							}
							float v = h[ni * d + nk];
							if (v == Float.MAX_VALUE || v == -Float.MAX_VALUE) {
								continue;
							}
							float step = slope[c] * (o[0] != 0 && o[1] != 0 ? 1.414f : 1f);
							h[c] = up ? Math.min(h[c], v + step) : Math.max(h[c], v - step);
						}
					}
				}
			}
		}
	}

	private static Rotation back(Rotation r) {
		return switch (r) {
			case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
			case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
			default -> r;
		};
	}

	/** Smooth value noise in -1..1 with features about {@code scale} blocks across. */
	static double noise(int x, int z, int scale) {
		int gx = Math.floorDiv(x, scale), gz = Math.floorDiv(z, scale);
		double fx = (x - gx * scale) / (double) scale, fz = (z - gz * scale) / (double) scale;
		fx = fx * fx * (3 - 2 * fx);
		fz = fz * fz * (3 - 2 * fz);
		double a = hash(gx, gz), b = hash(gx + 1, gz), c = hash(gx, gz + 1), e = hash(gx + 1, gz + 1);
		return (a + (b - a) * fx) * (1 - fz) + (c + (e - c) * fx) * fz;
	}

	private static double hash(int x, int z) {
		long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL;
		h ^= h >>> 29;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 32;
		return (h & 0xFFFF) / 32767.5 - 1;
	}

	static int[] interpolated(ChunkGenerator gen, RandomState random, ServerLevel level, int x, int z, Map<Long, int[]> cache) {
		int gx = Math.floorDiv(x, 4) * 4, gz = Math.floorDiv(z, 4) * 4;
		double fx = (x - gx) / 4.0, fz = (z - gz) / 4.0;
		int[] a = genAt(gen, random, level, gx, gz, cache), b = genAt(gen, random, level, gx + 4, gz, cache);
		int[] c = genAt(gen, random, level, gx, gz + 4, cache), e = genAt(gen, random, level, gx + 4, gz + 4, cache);
		int[] out = new int[2];
		for (int j = 0; j < 2; j++) {
			out[j] = (int) Math.round((a[j] + (b[j] - a[j]) * fx) * (1 - fz) + (c[j] + (e[j] - c[j]) * fx) * fz);
		}
		return out;
	}

	private static int[] genAt(ChunkGenerator gen, RandomState random, ServerLevel level, int x, int z, Map<Long, int[]> cache) {
		return cache.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> new int[] {
				gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random) - 1,
				gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random) - 1});
	}

	/** The natural land in a loaded column: {top of the solid ground, top of the water over it (or the ground)}. */
	static int[] land(ServerLevel level, int x, int z) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
		int min = level.getMinY();
		while (y > min) {
			BlockState st = level.getBlockState(pos.set(x, y, z));
			if (st.isAir() || st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || SiteWork.stalk(st) || st.canBeReplaced() && st.getFluidState().isEmpty()
					|| st.is(Blocks.MANGROVE_ROOTS) || st.is(Blocks.MUDDY_MANGROVE_ROOTS)
					|| st.is(Blocks.BROWN_MUSHROOM_BLOCK) || st.is(Blocks.RED_MUSHROOM_BLOCK) || st.is(Blocks.MUSHROOM_STEM) || st.is(Blocks.BEE_NEST)
					|| RoadLink.iceSpike(level, pos.immutable(), st)) { // ice spikes aren't land (user, 2026-11-25: walls built up and over them)
				y--;
			} else {
				break;
			}
		}
		int surface = y;
		while (y > min && !level.getFluidState(pos.set(x, y, z)).isEmpty()) {
			y--;
		}
		return new int[] {y, surface};
	}

	private static byte material(BlockState st) {
		if (st.is(BlockTags.SAND) || st.is(Blocks.GRAVEL) || st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.POWDER_SNOW)) {
			return 0;
		}
		if (st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(BlockTags.TERRACOTTA) || st.is(Blocks.PACKED_ICE) || st.is(Blocks.CALCITE)
				|| st.is(Blocks.SANDSTONE) || st.is(Blocks.RED_SANDSTONE)) {
			return 2;
		}
		return 1;
	}

	// ---- shaping ----

	private boolean needed(int s) {
		return this.need.get(s);
	}

	private boolean loaded(ServerLevel level, int s) {
		int si = s / this.sd, sk = s % this.sd;
		int ax = this.x0 + si * SECTION, az = this.z0 + sk * SECTION;
		// the section and a ring of chunks around it: features and cut trees reach a little beyond the section
		for (int x = ax - 16; x <= ax + SECTION + 16; x += 16) {
			for (int z = az - 16; z <= az + SECTION + 16; z += 16) {
				if (!level.hasChunk(x >> 4, z >> 4)) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Shapes the sections that cover a world box (and plants those whose neighbours are done) as far as they are loaded,
	 * at most {@code budget} sections now. True when every section of the box is shaped.
	 */
	boolean ready(ServerLevel level, Settlement s, int bx0, int bz0, int bx1, int bz1, int budget) {
		boolean all = true;
		int si0 = Math.max(0, (bx0 - this.x0) / SECTION), si1 = Math.min(this.sw - 1, Math.floorDiv(bx1 - this.x0, SECTION));
		int sk0 = Math.max(0, (bz0 - this.z0) / SECTION), sk1 = Math.min(this.sd - 1, Math.floorDiv(bz1 - this.z0, SECTION));
		for (int si = si0; si <= si1; si++) {
			for (int sk = sk0; sk <= sk1; sk++) {
				int sec = si * this.sd + sk;
				if (this.shaped.get(sec) || !needed(sec)) {
					continue;
				}
				if (budget > 0 && loaded(level, sec)) {
					shape(level, s, sec);
					budget--;
				} else {
					all = false;
				}
			}
		}
		plantReady(level, s, Integer.MAX_VALUE);
		return all;
	}

	/** Loads (or generates) every chunk of the site and a ring around it, now: the test's "max" shapes it all at once. */
	void loadAll(ServerLevel level) {
		for (int cx = (this.x0 - 16) >> 4; cx <= (this.x0 + this.w + 16) >> 4; cx++) {
			for (int cz = (this.z0 - 16) >> 4; cz <= (this.z0 + this.d + 16) >> 4; cz++) {
				level.getChunk(cx, cz);
			}
		}
	}

	/** The whole site at once (field test). */
	void shapeAll(ServerLevel level, Settlement s) {
		for (int sec = 0; sec < this.sw * this.sd; sec++) {
			if (!this.shaped.get(sec) && needed(sec) && loaded(level, sec)) {
				shape(level, s, sec);
			}
		}
		plantReady(level, s, Integer.MAX_VALUE);
	}

	/**
	 * Every other tick: the builders shape the section nearest to the lord (or any player), then plant one. Minecraft
	 * only runs the land around a player, so the rest of the site follows when someone comes near.
	 */
	static void work(MinecraftServer server, Settlement s) {
		Grade g = GRADES.get(s.id());
		if (g == null) {
			if (server.getTickCount() % 100 != 0) {
				return;
			}
			g = of(server, s);
			if (g == null) {
				return;
			}
		}
		boolean leaving = s.names().containsKey(Settlements.REMOVING);
		if (server.getTickCount() % 20 == 0 && !leaving) {
			g.stage(s); // the yard grows with the tiers
		}
		if (server.getTickCount() % 200 == 37 && !leaving) {
			Greenery.grow(server, s, 6); // the town's trees and flowers where the land is done
		}
		ServerPlayer owner = server.getPlayerList().getPlayer(s.owner());
		boolean creative = owner != null && owner.isCreative();
		if (g.complete() || !creative && server.getTickCount() % 2 != 0) {
			return; // a section every other tick: about 10 ms of work, the server keeps its pace (in creative: 3 a tick)
		}
		ServerLevel level = server.overworld();
		List<ServerPlayer> players = level.players();
		int best = -1;
		double bestD = 128 * 128;
		for (int sec = 0; sec < g.sw * g.sd; sec++) {
			if (g.shaped.get(sec) || !g.needed(sec)) {
				continue;
			}
			double cx = g.x0 + (sec / g.sd) * SECTION + SECTION / 2.0, cz = g.z0 + (sec % g.sd) * SECTION + SECTION / 2.0;
			for (ServerPlayer p : players) {
				double dd = (p.getX() - cx) * (p.getX() - cx) + (p.getZ() - cz) * (p.getZ() - cz);
				if (dd < bestD && g.loaded(level, sec)) {
					bestD = dd;
					best = sec;
				}
			}
		}
		if (best >= 0) {
			g.shape(level, s, best);
			for (int extra = 0; creative && extra < 2; extra++) {
				int next = -1;
				double nd = 128 * 128;
				for (int sec = 0; sec < g.sw * g.sd; sec++) {
					if (g.shaped.get(sec) || !g.needed(sec) || !g.loaded(level, sec)) {
						continue;
					}
					double cx = g.x0 + (sec / g.sd) * SECTION + SECTION / 2.0, cz = g.z0 + (sec % g.sd) * SECTION + SECTION / 2.0;
					double dd = (owner.getX() - cx) * (owner.getX() - cx) + (owner.getZ() - cz) * (owner.getZ() - cz);
					if (dd < nd) {
						nd = dd;
						next = sec;
					}
				}
				if (next < 0) {
					break;
				}
				g.shape(level, s, next);
			}
		}
		g.plantReady(level, s, 1);
		if (g.dirty && server.getTickCount() - g.savedAt > 200) {
			g.savedAt = server.getTickCount();
			g.save(server, s.id());
		}
		if (owner != null && server.getTickCount() % 40 == 0 && s.job().isEmpty()
				&& owner.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(s.heart())) < 200 * 200) {
			owner.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(leaving ? "kingdomquest.remove.progress" : "kingdomquest.site.shaping",
					s.name(), g.progress()));
		}
	}

	/** Plants the sections whose neighbours are all shaped (features reach into them). */
	private void plantReady(ServerLevel level, Settlement s, int budget) {
		for (int sec = 0; sec < this.sw * this.sd && budget > 0; sec++) {
			if (this.planted.get(sec) || !this.shaped.get(sec) && needed(sec)) {
				continue;
			}
			if (!needed(sec)) {
				this.planted.set(sec);
				continue;
			}
			int si = sec / this.sd, sk = sec % this.sd;
			boolean ok = true;
			for (int a = -1; a <= 1 && ok; a++) {
				for (int b = -1; b <= 1 && ok; b++) {
					int ni = si + a, nk = sk + b;
					if (ni >= 0 && nk >= 0 && ni < this.sw && nk < this.sd) {
						int n = ni * this.sd + nk;
						ok = this.shaped.get(n) || !needed(n);
					}
				}
			}
			if (ok && loaded(level, sec)) {
				plant(level, s, sec);
				budget--;
			}
		}
	}

	/** Shapes one section: every column to its planned height, with the land's own layers, caves under it filled. */
	private void shape(ServerLevel level, Settlement s, int sec) {
		int si = sec / this.sd, sk = sec % this.sd;
		Set<Long> built = new HashSet<>();
		s.built().values().forEach(built::addAll);
		BlockState surface = SiteWork.surface(level, s.heart());
		List<BlockState> fallback = List.of(surface, SiteWork.subsoil(surface), SiteWork.subsoil(surface), SiteWork.subsoil(surface));
		int ax = this.x0 + si * SECTION, az = this.z0 + sk * SECTION;
		// the realm's plan draws the land again here (a section spans up to four chunks)
		WorldMap.touched(ax, az);
		WorldMap.touched(ax + SECTION - 1, az);
		WorldMap.touched(ax, az + SECTION - 1);
		WorldMap.touched(ax + SECTION - 1, az + SECTION - 1);
		Map<Long, List<BlockState>> nearby = new HashMap<>(); // layers of the nearest dry land, per 8 x 8 cell
		Rotation turn = Rotation.values()[s.rotation()];
		boolean round = Settlements.round(s);
		int changed = 0;
		boolean plot = s.level(LordPlot.TRACK) > 0;
		boolean touchesPlot = false;
		boolean leaving = s.names().containsKey(Settlements.REMOVING);
		this.leaving = leaving;
		int sea = level.getSeaLevel();
		for (int i = si * SECTION; i < Math.min(this.w, (si + 1) * SECTION); i++) {
			for (int k = sk * SECTION; k < Math.min(this.d, (sk + 1) * SECTION); k++) {
				int c = i * this.d + k;
				if (this.kind[c] == UNTOUCHED) {
					continue;
				}
				if (plot && LordPlot.owned(s, new BlockPos(this.x0 + i, 0, this.z0 + k))) {
					touchesPlot = true;
					continue; // the lord's own plot was levelled before he got it: from then on it is his (user, 2026-11-29)
				}
				if (this.orig != null && !this.origReal.get(c)) { // the real natural ground, before anything works it
					this.real[c] = (short) land(level, this.x0 + i, this.z0 + k)[0];
					this.origReal.set(c);
				}
				int t = effTop(c);
				byte kd = effKind(c, t);
				if (kd != UNTOUCHED) {
					int edge = Math.min(Math.min(i, k), Math.min(this.w - 1 - i, this.d - 1 - k));
					boolean outside = inside(s.heart(), turn, round, this.x0 + i, this.z0 + k) < -(PAD - 2);
					if (column(level, this.x0 + i, this.z0 + k, t, kd, edge, outside, built, fallback, nearby)) {
						this.fresh.set(c);
						changed++;
					}
					if (leaving && t < sea - 1) {
						// the land given back below the sea's level was a lake, a river or the sea: its water comes
						// back too (field test 2026-12-14: an island castle left a dry pit 12 deep)
						BlockPos.MutableBlockPos wp = new BlockPos.MutableBlockPos();
						for (int y = t + 1; y <= sea - 1; y++) {
							if (level.getBlockState(wp.set(this.x0 + i, y, this.z0 + k)).isAir()) {
								level.setBlock(wp, Blocks.WATER.defaultBlockState(), SiteWork.FLAGS);
								changed++;
							}
						}
					}
				}
			}
		}
		this.sig[sec] = signature(sec);
		if (changed == 0 && this.orig != null) {
			// nothing moved here yet (the staged shaping hasn't reached it): the land is left exactly as it is
			this.sig[sec] = signature(sec);
			this.shaped.set(sec);
			this.dirty = true;
			return;
		}
		if (!touchesPlot) {
			SiteWork.dropFloating(level, ax - 4, az - 4, ax + SECTION + 3, az + SECTION + 3, built);
			SiteWork.stumps(level, ax, az, ax + SECTION - 1, az + SECTION - 1, built, surface);
		}
		// nobody is left inside new ground; whoever stands where the land was cut away floats down
		for (net.minecraft.world.entity.LivingEntity e : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
				new net.minecraft.world.phys.AABB(ax, level.getMinY(), az, ax + SECTION, level.getMinY() + level.getHeight(), az + SECTION))) {
			BlockPos at = e.blockPosition();
			int t = topAt(at.getX(), at.getZ());
			if (t == Integer.MIN_VALUE) {
				continue;
			}
			if (at.getY() <= t) {
				e.teleportTo(e.getX(), t + 1, e.getZ());
			} else if (at.getY() > t + 4 && e instanceof ServerPlayer p) {
				p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 160));
			}
		}
		this.shaped.set(sec);
		this.dirty = true;
	}

	/** True for what the grading may take away or build over: the land and its plants, never anything built. */
	private static boolean loose(BlockState st, BlockPos p, Set<Long> built) {
		return !built.contains(p.asLong()) && (st.isAir() || SiteWork.natural(st) || SiteWork.earthwork(st));
	}

	/** One column to its planned top {@code t}. */
	private boolean column(ServerLevel level, int x, int z, int t, byte kd, int edge, boolean outside, Set<Long> built, List<BlockState> fallback,
			Map<Long, List<BlockState>> nearby) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int[] l = land(level, x, z);
		int g = l[0], water = l[1];
		boolean wet = water > g;

		// made ground where there was water: inside the walls the site's own ground (a filled lake is no beach), outside
		// the layers of the nearest dry land
		List<BlockState> stack = wet ? kd == SLOPE ? nearby.computeIfAbsent(BlockPos.asLong(x >> 3, 0, z >> 3), c -> reference(level, x, z, fallback)) : fallback
				: layers(level, x, g, z, fallback);
		boolean snowed = !wet && level.getBlockState(pos.set(x, g + 1, z)).is(Blocks.SNOW);
		// trees standing on this column go whole: on the plateau, and wherever the ground under them moves
		if (kd != SLOPE || t != g) {
			for (int y = g + 1; y <= g + 3; y++) {
				BlockState st = level.getBlockState(pos.set(x, y, z));
				if ((SiteWork.trunk(st) || st.is(BlockTags.LEAVES)) && !built.contains(pos.asLong())) {
					SiteWork.removeTreeAt(level, pos.immutable(), built);
				}
			}
		}
		if (kd != SLOPE || t != g) {
			// bamboo, cactus and cane on the old ground go whole (a cut would leave them standing on nothing)
			for (int y = g + 1; y <= g + 24 && SiteWork.stalk(level.getBlockState(pos.set(x, y, z))) && !built.contains(pos.asLong()); y++) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
			}
		}
		for (int y = g + 1; y <= g + 3; y++) {
			BlockState st = level.getBlockState(pos.set(x, y, z));
			if (st.is(Blocks.MUSHROOM_STEM) && !built.contains(pos.asLong())) {
				removeMushroom(level, pos.immutable(), built); // a huge mushroom goes whole, or its cap is left hanging
			}
		}
		// ice spikes on the site go whole: the land under them is what is shaped (user, 2026-11-25: spikes were left
		// standing in and through the wall, and cut ones hung in the air)
		int sky = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		for (int y = sky; y > Math.max(t, g); y--) {
			BlockState st = level.getBlockState(pos.set(x, y, z));
			if (RoadLink.iceSpike(level, pos, st) && !built.contains(pos.asLong())) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
			}
		}
		boolean steep = steepness(x, z) >= 2;
		if (t < g) {
			// cut: everything natural above the new top goes; the top gets the land's layers, bare rock where steep
			for (int y = wet ? g : g + 2; y > t; y--) {
				BlockState st = level.getBlockState(pos.set(x, y, z));
				if (!st.isAir() && st.getFluidState().isEmpty() && loose(st, pos, built) && !(st.is(BlockTags.LEAVES) && y > g)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
				}
			}
			BlockState was = level.getBlockState(pos.set(x, t, z));
			boolean rock = material(was) == 2;
			if (!(steep && rock)) {
				for (int j = 0; j < 3; j++) {
					pos.set(x, t - j, z);
					BlockState st = level.getBlockState(pos);
					if (loose(st, pos, built) && (j > 0 || !rock || !steep)) {
						level.setBlock(pos, stack.get(Math.min(j, stack.size() - 1)), SiteWork.FLAGS);
					}
				}
			}
			if (!(this.leaving && t < level.getSeaLevel() - 1)) {
				// not on a castle going back to nature under the sea's level: its water comes back, and sealing the
				// cut against the neighbour's water left every other column dirt (user, 2026-12-14: a checkerboard)
				sealWater(level, x, z, t, g, stack, built);
			}
		} else if (t > g) {
			// fill: the land's own layers, under water only its bed
			boolean underWater = t < water;
			for (int y = g + 1; y <= t; y++) {
				pos.set(x, y, z);
				BlockState st = level.getBlockState(pos);
				if (!loose(st, pos, built)) {
					continue;
				}
				int depth = t - y;
				BlockState fill = underWater ? bedOf(stack) : stack.get(Math.min(depth, stack.size() - 1));
				level.setBlock(pos, fill, SiteWork.FLAGS);
			}
			if (!underWater) {
				for (int y = t + 1; y <= water; y++) { // the water the fill pushed out of the column
					pos.set(x, y, z);
					if (!level.getFluidState(pos).isEmpty() && !built.contains(pos.asLong())) {
						level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
					}
				}
			}
		} else if (wet && kd != SLOPE) {
			// a plateau column level with a water bed: dry it
			for (int y = g + 1; y <= water; y++) {
				pos.set(x, y, z);
				if (!level.getFluidState(pos).isEmpty() && !built.contains(pos.asLong())) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
				}
			}
			level.setBlock(pos.set(x, t, z), stack.get(0), SiteWork.FLAGS);
		}
		boolean shore = outside && !wet && t >= water && beachy(level, x, z, t);
		if (kd != SLOPE && !shore) {
			// inside the walls one meadow of the site's own ground: no patches of stone, mud, sand or gravel left on it
			// (user, 2026-11-25: on a stone start grass came everywhere but stone patches stayed); only a hill's steep rock
			// face stays rock
			BlockState here = level.getBlockState(pos.set(x, t, z));
			boolean rockFace = kd == HILL && steepness(x, z) >= 2 && material(here) == 2;
			if (!built.contains(pos.asLong()) && here.getBlock() != fallback.get(0).getBlock() && here.getFluidState().isEmpty() && !rockFace
					&& (SiteWork.natural(here) || SiteWork.earthwork(here)) && !here.is(BlockTags.LOGS) && !here.is(BlockTags.LEAVES)) {
				level.setBlock(pos, fallback.get(0), SiteWork.FLAGS);
				BlockState under = level.getBlockState(pos.set(x, t - 1, z));
				if (!built.contains(pos.asLong()) && under.isAir()) {
					level.setBlock(pos, fallback.get(1), SiteWork.FLAGS);
				}
			}
		} else if (shore) {
			// land by the sea or a lake meets it with a real beach, several blocks wide (user, 2026-11-25: one block of sand
			// around the site looked unnatural)
			BlockState sand = Blocks.SAND.defaultBlockState();
			for (int j = 0; j < 3; j++) {
				BlockState st = level.getBlockState(pos.set(x, t - j, z));
				if (!built.contains(pos.asLong()) && (st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.DIRT) || st.is(Blocks.COARSE_DIRT) || st.is(Blocks.PODZOL)
						|| st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.GRAVEL) || st.is(Blocks.MUD))) {
					level.setBlock(pos, j < 2 ? sand : Blocks.SANDSTONE.defaultBlockState(), SiteWork.FLAGS);
				}
			}
			for (int y = t + 1; y <= t + 2; y++) { // no grass or flowers on the sand
				BlockState st = level.getBlockState(pos.set(x, y, z));
				if (!built.contains(pos.asLong()) && !st.isAir() && st.getFluidState().isEmpty() && st.getCollisionShape(level, pos).isEmpty()
						&& !st.is(Blocks.SNOW)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
				}
			}
		} else if (wet && t >= water && t <= water + 1) {
			// land made out of the water outside the walls meets it with a beach, as natural shores do
			BlockState top0 = level.getBlockState(pos.set(x, t, z));
			if (!built.contains(pos.asLong()) && (top0.is(Blocks.GRASS_BLOCK) || top0.is(Blocks.DIRT) || top0.is(Blocks.PODZOL) || top0.is(Blocks.SNOW_BLOCK))) {
				level.setBlock(pos, (fallback.get(0).is(Blocks.SNOW_BLOCK) ? Blocks.GRAVEL : Blocks.SAND).defaultBlockState(), SiteWork.FLAGS);
			}
		}
		if (t != g || kd != SLOPE || shore) {
			// plants and snow that stood on the old ground; on the plateau everything that grew on it (grass, flowers,
			// leaf litter, bushes): the site starts clear, the town's own greenery comes with its buildings
			for (int y = t + 1; y <= t + 3; y++) {
				BlockState st = level.getBlockState(pos.set(x, y, z));
				boolean plant = (kd != SLOPE || shore) && st.getCollisionShape(level, pos).isEmpty() && !st.is(Blocks.SNOW);
				if (!st.isAir() && st.getFluidState().isEmpty() && (plant || SiteWork.natural(st) && !SiteWork.terrain(st) && !st.is(BlockTags.LOGS)
						&& !st.is(BlockTags.LEAVES)) && !built.contains(pos.asLong())) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
				}
			}
			if (snowed && t >= water && level.getBlockState(pos.set(x, t + 1, z)).isAir()) {
				level.setBlock(pos, Blocks.SNOW.defaultBlockState(), SiteWork.FLAGS);
			}
		}
		if (this.leaving) {
			// a castle going back to nature: what is left of it goes too, the foundations of its roads and walls in the
			// top of the ground and the posts, fences and signs standing on it (user, 2026-12-14: "leaves structures
			// floating"; the streets and the wall ring still showed in the land)
			for (int y = t + 1; y <= t + 16; y++) {
				BlockState st = level.getBlockState(pos.set(x, y, z));
				if (!st.isAir() && st.getFluidState().isEmpty() && !built.contains(pos.asLong())
						&& (!SiteWork.natural(st) || SiteWork.earthwork(st)) && !st.is(BlockTags.LOGS) && !st.is(BlockTags.LEAVES)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
				}
			}
			for (int j = 0; j < 4; j++) {
				BlockState st = level.getBlockState(pos.set(x, t - j, z));
				if (!built.contains(pos.asLong()) && st.getFluidState().isEmpty() && (!SiteWork.natural(st) || SiteWork.earthwork(st)
						|| st.is(Blocks.DIRT_PATH) || st.is(Blocks.GRAVEL) && !wet || st.is(Blocks.COARSE_DIRT) && kd == SLOPE && j == 0)) {
					level.setBlock(pos, wet && t < water ? bedOf(stack) : fallback.get(Math.min(j, fallback.size() - 1)), SiteWork.FLAGS);
				}
			}
			// its streets and the wall ring showed as bare dirt and stone lines: dry ground gets the land's own top
			// again, but sand stays sand and a steep rock face rock
			BlockState top = level.getBlockState(pos.set(x, t, z));
			boolean dry = !(wet && t < water) && level.getFluidState(pos.set(x, t + 1, z)).isEmpty();
			if (dry && !built.contains(BlockPos.asLong(x, t, z)) && top.getBlock() != fallback.get(0).getBlock() && SiteWork.terrain(top)
					&& !top.is(BlockTags.SAND) && !(steepness(x, z) >= 2 && material(top) == 2)) {
				level.setBlock(pos.set(x, t, z), fallback.get(0), SiteWork.FLAGS);
			}
		}
		// caves and holes under made ground and the plateau are filled, so nothing caves in or opens later
		{
			BlockState deep = stack.get(stack.size() - 1);
			int depth = kd == SLOPE && t < g ? 6 : CAVES; // a cut slope only closes the cave mouths it opened
			for (int y = t - 1; y >= t - depth; y--) {
				pos.set(x, y, z);
				BlockState st = level.getBlockState(pos);
				if ((st.isAir() || !st.getFluidState().isEmpty() || st.canBeReplaced()) && !built.contains(pos.asLong())) {
					level.setBlock(pos, deep, SiteWork.FLAGS);
				}
			}
		}
		return t != g;
	}

	/** Open water within a few blocks of a low dry column (its surface no more than 3 below the column's top): a shore. */
	private static boolean beachy(ServerLevel level, int x, int z, int t) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		int reach = 4 + (int) Math.round(noise(x + 311, z - 97, 6) * 2); // 2 to 6 wide, wandering
		for (int r = 1; r <= reach; r++) {
			for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}}) {
				int qx = x + d[0] * r, qz = z + d[1] * r;
				int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, qx, qz) - 1;
				if (top <= t && top >= t - 3 && level.getFluidState(p.set(qx, top, qz)).is(net.minecraft.tags.FluidTags.WATER)) {
					return t - top <= 2 + r / 2; // a beach climbs gently from the water
				}
			}
		}
		return false;
	}

	/** Every block of a huge mushroom connected to {@code start} (stem and caps). */
	private static void removeMushroom(ServerLevel level, BlockPos start, Set<Long> built) {
		java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>(List.of(start));
		Set<Long> seen = new HashSet<>(List.of(start.asLong()));
		int n = 0;
		while (!queue.isEmpty() && n++ < 400) {
			BlockPos p = queue.poll();
			BlockState st = level.getBlockState(p);
			if (!(st.is(Blocks.MUSHROOM_STEM) || st.is(Blocks.RED_MUSHROOM_BLOCK) || st.is(Blocks.BROWN_MUSHROOM_BLOCK)) || built.contains(p.asLong())) {
				continue;
			}
			level.setBlock(p, Blocks.AIR.defaultBlockState(), SiteWork.FLAGS);
			for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
				if (seen.add(q.asLong())) {
					queue.add(q.immutable());
				}
			}
		}
	}

	/** Water beside a cut column, standing higher than its new top, is walled off by a bank: nothing floods the cut. */
	/** The shaping now gives a castle's land back to nature (see shape). */
	private boolean leaving;

	private static void sealWater(ServerLevel level, int x, int z, int t, int g, List<BlockState> stack, Set<Long> built) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int y = t + 1; y <= g + 1; y++) {
			for (Direction dir : Direction.Plane.HORIZONTAL) {
				pos.set(x + dir.getStepX(), y, z + dir.getStepZ());
				BlockPos here = new BlockPos(x, y, z);
				if (!level.getFluidState(pos).isEmpty() && !built.contains(pos.asLong()) && !built.contains(here.asLong())) {
					level.setBlock(here, stack.get(Math.min(2, stack.size() - 1)), SiteWork.FLAGS);
				}
			}
		}
	}

	/** How steep the plan is at a column: the biggest step to a neighbour. */
	private int steepness(int x, int z) {
		int t = topAt(x, z), most = 0;
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			int n = topAt(x + dir.getStepX(), z + dir.getStepZ());
			if (n != Integer.MIN_VALUE) {
				most = Math.max(most, Math.abs(n - t));
			}
		}
		return most;
	}

	/** The top layers of a dry natural column, top down (4 blocks; the deepest is what made ground is filled with). */
	private static List<BlockState> layers(ServerLevel level, int x, int g, int z, List<BlockState> fallback) {
		List<BlockState> out = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int j = 0; j < 4; j++) {
			BlockState st = level.getBlockState(pos.set(x, g - j, z));
			if (!SiteWork.isGround(st) || !st.getFluidState().isEmpty()) {
				break;
			}
			// ores and odd blocks in a layer become the plain rock or earth around them
			out.add(plain(st));
		}
		if (out.isEmpty()) {
			return fallback;
		}
		while (out.size() < 4) {
			out.add(out.get(out.size() - 1));
		}
		if (out.get(0).is(Blocks.GRASS_BLOCK) || out.get(0).is(Blocks.PODZOL) || out.get(0).is(Blocks.MYCELIUM)) {
			// turf only on top: what lies under it is earth
			for (int j = 1; j < 4; j++) {
				if (out.get(j).is(out.get(0).getBlock())) {
					out.set(j, Blocks.DIRT.defaultBlockState());
				}
			}
		}
		return out;
	}

	/** The layers of the nearest dry natural column (for ground made where there was water). */
	private static List<BlockState> reference(ServerLevel level, int x, int z, List<BlockState> fallback) {
		for (int r = 2; r <= 14; r += 2) {
			for (int a = -r; a <= r; a += 2) {
				for (int[] c : new int[][] {{x + a, z - r}, {x + a, z + r}, {x - r, z + a}, {x + r, z + a}}) {
					if (!level.hasChunk(c[0] >> 4, c[1] >> 4)) {
						continue;
					}
					int[] l = land(level, c[0], c[1]);
					if (l[0] == l[1]) {
						List<BlockState> st = layers(level, c[0], l[0], c[1], fallback);
						if (st != fallback) {
							return st;
						}
					}
				}
			}
		}
		return fallback;
	}

	/** Under water the ground is no turf: sand, or the earth under the turf. */
	private static BlockState bedOf(List<BlockState> stack) {
		BlockState top = stack.get(0);
		if (top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.PODZOL) || top.is(Blocks.MYCELIUM) || top.is(Blocks.SNOW_BLOCK) || top.is(Blocks.MOSS_BLOCK)) {
			return stack.get(1).is(Blocks.DIRT) ? Blocks.DIRT.defaultBlockState() : stack.get(1);
		}
		return top;
	}

	// ---- planting ----

	/**
	 * Covers the new ground of a section with what grows on the land around: the biome's own features (its trees, flower
	 * patches, grass and bushes, placed by the game itself), as densely as the land around was wooded; stones on rocky
	 * slopes. On the plateau only meadow: free plots stay grass and flowers until they are bought.
	 */
	private void plant(ServerLevel level, Settlement s, int sec) {
		int si = sec / this.sd, sk = sec % this.sd;
		RandomSource random = level.getRandom();
		ChunkGenerator gen = level.getChunkSource().getGenerator();
		Set<Long> built = new HashSet<>();
		s.built().values().forEach(built::addAll);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		Rotation turn = Rotation.values()[s.rotation()];
		boolean round = Settlements.round(s);
		for (int i = si * SECTION; i < Math.min(this.w, (si + 1) * SECTION); i++) {
			for (int k = sk * SECTION; k < Math.min(this.d, (sk + 1) * SECTION); k++) {
				int c = i * this.d + k;
				int t = effTop(c);
				byte kd = effKind(c, t);
				// only what this shaping changed (a section shaped again as the town grows isn't planted twice), and not the
				// plateau's own ground: it starts clear (user, 2026-11-25)
				int x = this.x0 + i, z = this.z0 + k;
				// the flat land around the walls beyond the moat is grown over like the country around, once the walls
				// stand (user, 2026-11-25: no trees or anything outside the castle looked unnatural)
				boolean band = this.all && (kd == PLATEAU || kd == MADE) && inside(s.heart(), turn, round, x, z) < -(Layout.moat() + 5);
				if (band) {
					kd = SLOPE;
				} else if (kd != SLOPE && kd != HILL || !this.fresh.get(c)) {
					continue;
				}
				this.fresh.clear(c);
				if (!this.all && !this.claimed.get(c)) {
					continue; // a slope back to the land that the town will grow over: planted once it has its final height
				}
				BlockState ground = level.getBlockState(pos.set(x, t, z));
				BlockState over = level.getBlockState(pos.set(x, t + 1, z));
				if (!over.isAir() || built.contains(BlockPos.asLong(x, t, z)) || LordPlot.protects(s, pos)) {
					continue;
				}
				BlockPos at = new BlockPos(x, t + 1, z);
				boolean soil = ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL) || ground.is(Blocks.DIRT) || ground.is(Blocks.COARSE_DIRT)
						|| ground.is(Blocks.MYCELIUM) || ground.is(Blocks.MOSS_BLOCK) || ground.is(Blocks.MUD);
				boolean sandy = ground.is(BlockTags.SAND) || ground.is(BlockTags.TERRACOTTA);
				if (band && !(ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL) || ground.is(Blocks.MYCELIUM) || ground.is(BlockTags.SAND)
						|| ground.is(Blocks.SNOW_BLOCK))) {
					continue; // a road, a path or a landing: left free
				}
				double r = random.nextDouble();
				boolean wild = kd == SLOPE || kd == HILL; // free land: trees and stones; on the plateau's plots only meadow
				double woods = kd == HILL ? Math.max(this.trees * 1.1, 0.012) : Math.max(this.trees * 1.1, band ? 0.004 : 0);
				if (wild && (material(ground) == 2 || kd == HILL) && r < (steepness(x, z) >= 2 ? 1 / 70.0 : 1 / 160.0)) {
					boulder(level, at, ground, random, built);
				} else if (wild && soil && r < woods) {
					place(level, gen, random, at, true, s.heart(), false);
				} else if ((soil || sandy) && r < (kd == MADE ? 1 / 90.0 : 1 / 36.0)) {
					place(level, gen, random, at, false, s.heart(), kd == MADE);
				}
			}
		}
		int ax = this.x0 + si * SECTION, az = this.z0 + sk * SECTION;
		SiteWork.snowCover(level, ax, az, ax + SECTION - 1, az + SECTION - 1, built);
		this.planted.set(sec);
		this.dirty = true;
	}

	/** One of the biome's own vegetation features at {@code at}: a tree, or a patch of flowers, grass or bushes. */
	static void place(ServerLevel level, ChunkGenerator gen, RandomSource random, BlockPos at, boolean tree, BlockPos heart, boolean meadow) {
		// the land's biome: a filled river or beach is grown over like the land around the site
		Holder<net.minecraft.world.level.biome.Biome> biome = level.getBiome(at);
		String b = biome.getRegisteredName();
		if (b.contains("river") || b.contains("ocean") || b.contains("beach") || b.contains("shore")) {
			biome = level.getBiome(heart);
		}
		List<HolderSet<PlacedFeature>> steps = biome.value().getGenerationSettings().features();
		int step = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
		if (steps.size() <= step) {
			return;
		}
		// grass, ferns and flowers make up most of a meadow; pumpkins, melons and berries are a rare find, as in the wild
		List<Holder<PlacedFeature>> pick = new ArrayList<>();
		for (Holder<PlacedFeature> h : steps.get(step).stream().toList()) {
			String name = h.getRegisteredName();
			if (name.contains("sea") || name.contains("kelp") || name.contains("sugar_cane") || name.contains("waterlily") || name.contains("lily")
					|| name.contains("bamboo")) {
				continue; // water plants; bamboo groves are left to the land around (placed on slopes they stood on nothing)
			}
			boolean isTree = isTree(h.value().feature(), 0);
			boolean common = name.contains("flower") || name.contains("grass") || name.contains("fern") || name.contains("dead_bush");
			// inside the walls only grass and flowers: no leaf litter, pumpkins or berry bushes on the plots
			boolean ground = !isTree && !name.contains("leaf_litter") && (common || !meadow && (name.contains("bush") || name.contains("patch") || name.contains("berr")));
			if (tree ? isTree : ground) {
				for (int w = tree || common ? 12 : 1; w > 0; w--) {
					pick.add(h);
				}
			}
		}
		if (pick.isEmpty()) {
			return;
		}
		Holder<PlacedFeature> h = pick.get(random.nextInt(pick.size()));
		try {
			h.value().feature().value().place(level, gen, random, at);
		} catch (RuntimeException e) {
			KingdomQuest.LOG.debug("KingdomQuest: feature {} not placed at {}", h.getRegisteredName(), at, e);
		}
	}

	private static boolean isTree(Holder<Feature> f, int depth) {
		if (f.value() instanceof TreeFeature) {
			return true;
		}
		return depth < 3 && f.value().getSubFeatures().anyMatch(sub -> isTree(sub, depth + 1));
	}

	/** A small stone lying on a slope, of the land's own rock, mossy in green land. */
	private static void boulder(ServerLevel level, BlockPos at, BlockState ground, RandomSource random, Set<Long> built) {
		BlockState rock = ground.is(BlockTags.TERRACOTTA) ? ground
				: ground.is(Blocks.SANDSTONE) || ground.is(BlockTags.SAND) ? Blocks.SANDSTONE.defaultBlockState()
				: random.nextInt(3) == 0 ? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
				: random.nextBoolean() ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.ANDESITE.defaultBlockState();
		int size = 1 + random.nextInt(2);
		for (int dx = 0; dx < size; dx++) {
			for (int dz = 0; dz < size; dz++) {
				for (int dy = 0; dy < (dx + dz == 0 ? size : 1); dy++) {
					BlockPos p = at.offset(dx, dy, dz);
					BlockState st = level.getBlockState(p);
					if ((st.isAir() || st.canBeReplaced() && st.getFluidState().isEmpty()) && !built.contains(p.asLong())
							&& !level.getBlockState(p.below()).isAir()) {
						level.setBlock(p, rock, Block.UPDATE_CLIENTS);
					}
				}
			}
		}
	}

	/** Plain blocks for the layers of made ground: ores become the rock around them, clay and mud earth. */
	private static BlockState plain(BlockState st) {
		String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
		if (path.endsWith("_ore")) {
			return path.startsWith("deepslate") ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.STONE.defaultBlockState();
		}
		if (st.is(Blocks.CLAY) || st.is(Blocks.MUD)) {
			return Blocks.DIRT.defaultBlockState();
		}
		return st.getBlock().defaultBlockState();
	}

	/** Every column of the plan, for the map views of the field test: world x, z and planned top. */
	int[] dims() {
		return new int[] {this.x0, this.z0, this.w, this.d};
	}

}
