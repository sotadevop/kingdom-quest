package io.github.sotadevop.kingdomquest.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.sotadevop.kingdomquest.building.Template;
import io.github.sotadevop.kingdomquest.charter.CharterPinPayload;
import io.github.sotadevop.kingdomquest.kingdom.Progression;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The charter's preview drawn into the world (user, 2026-12-13): the finished first camp at real size, and only a
 * ghost of the future wall and gate so the size reads, without showing the castle. Three parts:
 * <ol>
 * <li>the first tent as see-through blocks in each block's own colour, where it will stand;</li>
 * <li>the land the founding shapes around it: green-topped earth where ground is added, red where it is dug away;</li>
 * <li>a pale ghost wall along the wall line with a gap and two gold towers at the gate;</li>
 * <li>the foundation block, glowing gold with a beam over it: right-clicking exactly it founds the kingdom.</li>
 * </ol>
 * Plain coloured quads only: real block models came out tilted and stretched in 26.3. {@link PlacementPreview}
 * decides what is shown every few ticks; this draws it every frame.
 */
public final class CharterHologram {
	/**
	 * What to show, in world coordinates: wall as x, y, z ground points along the line; gate as x, y, z, out x, 0, out z
	 * (empty: no gate); land from the server once the blueprint is placed (null while aiming).
	 */
	public record View(BlockPos heart, Rotation rotation, String style, boolean round, int rgb, boolean ok, float[] wall, float[] gate,
			CharterPinPayload land) {
	}

	private static final int GOLD = 0xFFC83C;
	private static final int CUT = 0xE04040;
	private static final int EARTH = 0x8B6A45;
	private static final int GRASS = 0x6DAA45;
	private static final int WALL_GHOST = 0xD8D8E0;
	private static final int WALL_HEIGHT = 6;
	/** Deeper fills and cuts are drawn only this far from the new ground: the shape reads, the screen isn't flooded. */
	private static final int MAX_DEPTH = 12;
	/** Faces sit this far outside the block, so they don't flicker against the real terrain. */
	private static final float E = 0.02f;

	private static volatile View view;
	private static volatile long shownAt;
	/** The first tent's blocks relative to the heart, with their map colour, per style, shape and rotation. */
	private static final Map<String, Map<Long, Integer>> TENTS = new HashMap<>();

	private CharterHologram() {
	}

	public static void register() {
		LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(CharterHologram::render);
	}

	/** Shows {@code v} for the next moments (it goes if not shown again). */
	public static void show(View v) {
		view = v;
		shownAt = System.currentTimeMillis();
	}

	public static void hide() {
		view = null;
	}

	private static final boolean[] broken = new boolean[4];

	private static void render(LevelRenderContext ctx) {
		View v = view;
		if (v == null || System.currentTimeMillis() - shownAt > 400 || Minecraft.getInstance().level == null) {
			return;
		}
		Vec3 cam = ctx.levelState().cameraRenderState.pos;
		PoseStack ps = ctx.poseStack();
		SubmitNodeCollector out = ctx.submitNodeCollector();
		ps.pushPose();
		ps.translate(-cam.x, -cam.y, -cam.z);
		// each part on its own: if one fails, the others still show and the game keeps running; logged once
		for (int part = 0; part < broken.length; part++) {
			if (broken[part]) {
				continue;
			}
			try {
				switch (part) {
					case 0 -> camp(v, ps, out);
					case 1 -> land(v, ps, out);
					case 2 -> wall(v, ps, out);
					default -> foundation(v, ps, out);
				}
			} catch (RuntimeException e) {
				broken[part] = true;
				io.github.sotadevop.kingdomquest.KingdomQuest.LOG.error("Charter preview part {} failed, switched off", part, e);
			}
		}
		ps.popPose();
	}

	// ------------------------------------------------------------------ the first tent, as see-through blocks

	private static Map<Long, Integer> tentBlocks(View v) {
		return TENTS.computeIfAbsent(v.style() + "|" + v.round() + "|" + v.rotation(), k -> {
			List<Progression.Step> steps = Progression.steps(io.github.sotadevop.kingdomquest.kingdom.Settlement.MAIN);
			Template tpl = steps.isEmpty() ? null : template(v.style(), v.round(), steps.get(0).building());
			Map<Long, Integer> out = new HashMap<>();
			if (tpl == null) {
				return out;
			}
			for (Template.Placement p : tpl.placements("white", v.rotation())) {
				// what stands above the ground: the tent itself, not the turf and path it lays
				if (!p.state().isAir() && p.offset().getY() >= 0) {
					int col = p.state().getMapColor(Minecraft.getInstance().level, BlockPos.ZERO).col;
					out.put(p.offset().asLong(), col == 0 ? 0xB0B0B0 : col);
				}
			}
			return out;
		});
	}

	private static Template template(String style, boolean round, String building) {
		if (round) {
			Template t = Template.get(style + "_round/" + building);
			if (t != null) {
				return t;
			}
		}
		return Template.get(style + "/" + building);
	}

	/** Each block a see-through cube in its own colour; only faces toward open air, so it reads as one shape. */
	private static void camp(View v, PoseStack ps, SubmitNodeCollector out) {
		Map<Long, Integer> blocks = tentBlocks(v);
		if (blocks.isEmpty()) {
			return;
		}
		BlockPos h = v.heart();
		out.submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
			for (Map.Entry<Long, Integer> b : blocks.entrySet()) {
				long l = b.getKey();
				int x = BlockPos.getX(l), y = BlockPos.getY(l), z = BlockPos.getZ(l);
				int rgb = v.ok() ? b.getValue() : CUT;
				for (Direction d : Direction.values()) {
					if (!blocks.containsKey(BlockPos.asLong(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ()))) {
						float x0 = h.getX() + x, y0 = h.getY() + y, z0 = h.getZ() + z;
						box(pose, vc, x0, y0, z0, x0 + 1, y0 + 1, z0 + 1, d, shade(rgb, d), 150);
					}
				}
			}
		});
	}

	// ------------------------------------------------------------------ the land the founding adds and digs away

	/** A column's change as {lo, hi, fill?1:0} in blocks relative to the heart (hi exclusive), or null: none. */
	private static int[] span(CharterPinPayload land, int i, int k, int size) {
		if (i < 0 || k < 0 || i >= size || k >= size) {
			return null;
		}
		int c = i * size + k;
		byte n = land.natural()[c], s = land.shaped()[c];
		if (n == CharterPinPayload.SAME || s == CharterPinPayload.SAME || n == s) {
			return null;
		}
		// tops are the top block's y: a fill adds n+1..s, a cut takes s+1..n
		return s > n ? new int[] {Math.max(n + 1, s + 1 - MAX_DEPTH), s + 1, 1} : new int[] {s + 1, Math.min(n + 1, s + 1 + MAX_DEPTH), 0};
	}

	private static void land(View v, PoseStack ps, SubmitNodeCollector out) {
		CharterPinPayload land = v.land();
		if (land == null || land.radius() <= 0) {
			return;
		}
		int r = land.radius(), size = 2 * r + 1;
		if (land.natural().length != size * size || land.shaped().length != size * size) {
			return;
		}
		BlockPos h = land.heart();
		out.submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
			for (int i = 0; i < size; i++) {
				for (int k = 0; k < size; k++) {
					int[] sp = span(land, i, k, size);
					if (sp == null) {
						continue;
					}
					boolean fill = sp[2] == 1;
					float x0 = h.getX() + i - r, z0 = h.getZ() + k - r;
					float y0 = h.getY() + sp[0], y1 = h.getY() + sp[1];
					int side = fill ? EARTH : CUT;
					int a = fill ? 120 : 95;
					// the top: new grass on a fill, the red ground that goes on a cut
					box(pose, vc, x0, y0, z0, x0 + 1, y1, z0 + 1, Direction.UP, shade(fill ? GRASS : CUT, Direction.UP), a);
					for (Direction d : Direction.Plane.HORIZONTAL) {
						int[] nb = span(land, i + d.getStepX(), k + d.getStepZ(), size);
						if (nb == null || nb[2] != sp[2]) {
							box(pose, vc, x0, y0, z0, x0 + 1, y1, z0 + 1, d, shade(side, d), a);
							continue;
						}
						// only the part the neighbour doesn't cover: below and above its span
						if (nb[0] > sp[0]) {
							box(pose, vc, x0, y0, z0, x0 + 1, h.getY() + Math.min(nb[0], sp[1]), z0 + 1, d, shade(side, d), a);
						}
						if (nb[1] < sp[1]) {
							box(pose, vc, x0, h.getY() + Math.max(nb[1], sp[0]), z0, x0 + 1, y1, z0 + 1, d, shade(side, d), a);
						}
					}
				}
			}
		});
	}

	// ------------------------------------------------------------------ the future wall and gate, as a ghost

	private static void wall(View v, PoseStack ps, SubmitNodeCollector out) {
		float[] w = v.wall();
		float[] g = v.gate();
		boolean gate = g.length >= 6;
		out.submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
			for (int i = 0; i + 5 < w.length; i += 3) {
				float ax = w[i], ay = w[i + 1], az = w[i + 2], bx = w[i + 3], by = w[i + 4], bz = w[i + 5];
				if (gate) {
					float mx = (ax + bx) / 2 - g[0], mz = (az + bz) / 2 - g[2];
					if (mx * mx + mz * mz < 4.5f * 4.5f) {
						continue; // the gap the gate goes in
					}
				}
				float dx = bx - ax, dz = bz - az;
				float len = (float) Math.sqrt(dx * dx + dz * dz);
				if (len < 1e-4f) {
					continue;
				}
				// a wall one block thick: both faces and the top
				float sx = -dz / len * 0.5f, sz = dx / len * 0.5f;
				int face = shade(WALL_GHOST, 0.8f);
				quad(pose, vc, new float[] {ax + sx, ay, az + sz, bx + sx, by, bz + sz, bx + sx, by + WALL_HEIGHT, bz + sz, ax + sx, ay + WALL_HEIGHT, az + sz},
						face, 90);
				quad(pose, vc, new float[] {ax - sx, ay, az - sz, bx - sx, by, bz - sz, bx - sx, by + WALL_HEIGHT, bz - sz, ax - sx, ay + WALL_HEIGHT, az - sz},
						face, 90);
				quad(pose, vc, new float[] {ax - sx, ay + WALL_HEIGHT, az - sz, bx - sx, by + WALL_HEIGHT, bz - sz, bx + sx, by + WALL_HEIGHT, bz + sz, ax + sx,
						ay + WALL_HEIGHT, az + sz}, WALL_GHOST, 110);
			}
			if (gate) {
				// two gold towers either side of the gap
				float sx = -g[5], sz = g[3];
				for (int s = -1; s <= 1; s += 2) {
					float cx = g[0] + sx * 5.5f * s, cz = g[2] + sz * 5.5f * s;
					float y0 = g[1], y1 = g[1] + WALL_HEIGHT + 3;
					for (Direction d : Direction.values()) {
						if (d != Direction.DOWN) {
							box(pose, vc, cx - 1.5f, y0, cz - 1.5f, cx + 1.5f, y1, cz + 1.5f, d, shade(GOLD, d), 130);
						}
					}
				}
			}
		});
	}

	// ------------------------------------------------------------------ the foundation block

	/**
	 * The block he clicked (while aiming: the one he looks at) as a pulsing gold block with a beam above it, so it is
	 * clear which block founds the kingdom (user, 2026-12-13). Drawn last and stronger than everything else.
	 */
	private static void foundation(View v, PoseStack ps, SubmitNodeCollector out) {
		BlockPos f = v.land() != null ? v.land().foundation() : v.heart().below();
		float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 180.0);
		int a = 120 + (int) (100 * pulse);
		float grow = 0.04f + 0.06f * pulse;
		float x0 = f.getX() - grow, y0 = f.getY() - grow, z0 = f.getZ() - grow;
		float x1 = f.getX() + 1 + grow, y1 = f.getY() + 1 + grow, z1 = f.getZ() + 1 + grow;
		out.submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
			for (Direction d : Direction.values()) {
				box(pose, vc, x0, y0, z0, x1, y1, z1, d, shade(GOLD, d), a);
			}
			// a thin beam straight up, to find the block from anywhere in the camp
			float cx = f.getX() + 0.5f, cz = f.getZ() + 0.5f, r = 0.12f, by = y1, ty = by + 12;
			for (Direction d : Direction.Plane.HORIZONTAL) {
				box(pose, vc, cx - r, by, cz - r, cx + r, ty, cz + r, d, GOLD, 170);
			}
		});
	}

	// ------------------------------------------------------------------ drawing helpers

	/** Light from above: tops brightest, sides by direction, so shapes read. */
	private static int shade(int rgb, Direction d) {
		return shade(rgb, d == Direction.UP ? 1f : d == Direction.DOWN ? 0.5f : d.getAxis() == Direction.Axis.Z ? 0.8f : 0.65f);
	}

	private static int shade(int rgb, float f) {
		return (int) ((rgb >> 16 & 255) * f) << 16 | (int) ((rgb >> 8 & 255) * f) << 8 | (int) ((rgb & 255) * f);
	}

	/** One face of the box, pushed out by {@link #E}. */
	private static void box(PoseStack.Pose pose, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, Direction d, int rgb,
			int a) {
		x0 -= E;
		y0 -= E;
		z0 -= E;
		x1 += E;
		y1 += E;
		z1 += E;
		float[] p = switch (d) {
			case UP -> new float[] {x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1};
			case DOWN -> new float[] {x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1};
			case NORTH -> new float[] {x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0};
			case SOUTH -> new float[] {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1};
			case WEST -> new float[] {x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0};
			case EAST -> new float[] {x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0};
		};
		quad(pose, vc, p, rgb, a);
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, int rgb, int a) {
		vc.addVertex(pose, x, y, z).setColor(Math.max(0, Math.min(255, a)) << 24 | rgb);
	}

	/** A quad drawn from both sides (whatever the render type culls). */
	private static void quad(PoseStack.Pose pose, VertexConsumer vc, float[] p, int rgb, int a) {
		vertex(pose, vc, p[0], p[1], p[2], rgb, a);
		vertex(pose, vc, p[3], p[4], p[5], rgb, a);
		vertex(pose, vc, p[6], p[7], p[8], rgb, a);
		vertex(pose, vc, p[9], p[10], p[11], rgb, a);
		vertex(pose, vc, p[9], p[10], p[11], rgb, a);
		vertex(pose, vc, p[6], p[7], p[8], rgb, a);
		vertex(pose, vc, p[3], p[4], p[5], rgb, a);
		vertex(pose, vc, p[0], p[1], p[2], rgb, a);
	}
}
