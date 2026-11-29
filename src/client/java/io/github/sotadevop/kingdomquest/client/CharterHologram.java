package io.github.sotadevop.kingdomquest.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.sotadevop.kingdomquest.building.Layout;
import io.github.sotadevop.kingdomquest.building.Template;
import io.github.sotadevop.kingdomquest.kingdom.Progression;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The charter's preview drawn into the world (user, 2026-11-29: "1 and 2"):
 * <ol>
 * <li>a see-through ghost of the first camp, real block models, where it will stand (white: fine, red: not here);</li>
 * <li>a glowing curtain along the future wall line in the kingdom's colour, the moat's edge on the ground, a gold arrow
 * at the gate and a beam at the heart;</li>
 * <li>a small model of the finished castle floating above the spot, slowly turning, like an architect's table model.</li>
 * </ol>
 * {@link PlacementPreview} decides what is shown every few ticks; this draws it every frame.
 */
public final class CharterHologram {
	/** What to show: everything in world coordinates except the model, which is built from the templates. */
	public record View(BlockPos heart, Rotation rotation, String style, boolean round, int rgb, boolean ok, float[] wall, float[] moat,
			float[] gate) {
	}

	private static final int FULL_BRIGHT = 0xF000F0;
	/** Model cells: 2 x 2 blocks of the site each; the model is 1/16 of the real size. */
	private static final int CELL = 2;
	private static final float MODEL_SCALE = 1f / 16f;
	private static final float MODEL_LIFT = 12f;
	/** Tracks outside the walls (their place is found on the land) are left out of the model. */
	private static final Set<String> AWAY = Set.of("quarry", "lumbercamp", "minecamp", "dock");

	private static volatile View view;
	private static volatile long shownAt;
	private static final Map<String, List<Template.Placement>> GHOSTS = new HashMap<>();
	private static final Map<String, float[]> MODELS = new HashMap<>();
	private static final Map<String, Map<Long, Float>> TOPS = new HashMap<>();
	private static final RandomSource RANDOM = RandomSource.create(42L);

	private CharterHologram() {
	}

	public static void register() {
		LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(CharterHologram::render);
	}

	/** Shows {@code v} for the next moments (it fades if not shown again). */
	public static void show(View v) {
		view = v;
		shownAt = System.currentTimeMillis();
	}

	public static void hide() {
		view = null;
	}

	private static void render(LevelRenderContext ctx) {
		View v = view;
		if (v == null || System.currentTimeMillis() - shownAt > 400 || Minecraft.getInstance().level == null) {
			return;
		}
		Vec3 cam = ctx.levelState().cameraRenderState.pos;
		PoseStack ps = ctx.poseStack();
		SubmitNodeCollector out = ctx.submitNodeCollector();
		float t = (System.currentTimeMillis() % 100_000L) / 1000f;
		ps.pushPose();
		ps.translate(-cam.x, -cam.y, -cam.z);
		// each part on its own: if one fails (new rendering in 26.3, not seen in a game yet), the others still show
		// and the game keeps running; the failure is logged once
		for (int part = 0; part < 3; part++) {
			if (broken[part]) {
				continue;
			}
			try {
				switch (part) {
					case 0 -> ghost(v, ps, out, t);
					case 1 -> lines(v, ps, out, t);
					default -> model(v, ps, out, t);
				}
			} catch (RuntimeException e) {
				broken[part] = true;
				io.github.sotadevop.kingdomquest.KingdomQuest.LOG.error("Charter preview part {} failed, switched off", part, e);
			}
		}
		ps.popPose();
	}

	private static final boolean[] broken = new boolean[3];

	// ------------------------------------------------------------------ the ghost of the first camp

	private static List<Template.Placement> ghostBlocks(View v) {
		String key = v.style() + "|" + v.round() + "|" + v.rotation();
		return GHOSTS.computeIfAbsent(key, k -> {
			List<Progression.Step> steps = Progression.steps(io.github.sotadevop.kingdomquest.kingdom.Settlement.MAIN);
			Template tpl = steps.isEmpty() ? null : template(v.style(), v.round(), steps.get(0).building());
			if (tpl == null) {
				return List.of();
			}
			List<Template.Placement> out = new ArrayList<>();
			for (Template.Placement p : tpl.placements("white", v.rotation())) {
				if (p.state().getRenderShape() == RenderShape.MODEL) {
					out.add(p);
				}
			}
			return out;
		});
	}

	private static void ghost(View v, PoseStack ps, SubmitNodeCollector out, float t) {
		var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
		int alpha = 120 + (int) (40 * Math.sin(t * 2.5));
		int tint = alpha << 24 | (v.ok() ? 0xE8F4FF : 0xFF7070);
		int[] tints = {tint, tint, tint, tint, tint, tint, tint, tint};
		List<BlockStateModelPart> parts = new ArrayList<>();
		for (Template.Placement p : ghostBlocks(v)) {
			BlockState state = p.state();
			BlockStateModel model = models.get(state);
			parts.clear();
			RANDOM.setSeed(42L);
			model.collectParts(RANDOM, parts);
			ps.pushPose();
			ps.translate(v.heart().getX() + p.offset().getX(), v.heart().getY() + p.offset().getY(), v.heart().getZ() + p.offset().getZ());
			out.submitBlockModel(ps, RenderTypes.translucentMovingBlock(), parts, tints, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
			ps.popPose();
		}
	}

	// ------------------------------------------------------------------ wall curtain, moat edge, gate, heart

	private static void lines(View v, PoseStack ps, SubmitNodeCollector out, float t) {
		int rgb = v.rgb() & 0xFFFFFF;
		float pulse = 0.75f + 0.25f * (float) Math.sin(t * 2);
		out.submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
			// the wall line: a curtain of light 3 high, strong at the ground and fading upwards
			float[] w = v.wall();
			for (int i = 0; i + 3 < w.length; i += 3) {
				curtain(pose, vc, w[i], w[i + 1], w[i + 2], w[i + 3], w[i + 4], w[i + 5], 3f, rgb, (int) (150 * pulse), 10);
			}
			// the moat's outer edge: a pale band on the ground
			float[] m = v.moat();
			for (int i = 0; i + 3 < m.length; i += 3) {
				band(pose, vc, m[i], m[i + 1] + 0.06f, m[i + 2], m[i + 3], m[i + 4] + 0.06f, m[i + 5], 0.5f, 0x9FC6E8, 120);
			}
			// the gate: a gold arrow on the ground pointing out, and a beam
			float[] g = v.gate();
			if (g.length >= 6) {
				float gx = g[0], gy = g[1] + 0.08f, gz = g[2], dx = g[3], dz = g[5];
				float sx = -dz, sz = dx; // sideways
				int gold = 0xFFC83C;
				band(pose, vc, gx, gy, gz, gx + dx * 5, gy, gz + dz * 5, 1.2f, gold, 200);
				tri(pose, vc, gx + dx * 8, gy, gz + dz * 8, gx + dx * 5 + sx * 2.5f, gy, gz + dz * 5 + sz * 2.5f, gx + dx * 5 - sx * 2.5f, gy,
						gz + dz * 5 - sz * 2.5f, gold, 210);
				beam(pose, vc, gx, gy, gz, 8f, 0.35f, gold, (int) (170 * pulse));
			}
			// the heart: a white beam
			beam(pose, vc, v.heart().getX() + 0.5f, v.heart().getY(), v.heart().getZ() + 0.5f, 6f, 0.25f, 0xFFFFFF, (int) (150 * pulse));
		});
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, int rgb, int a) {
		vc.addVertex(pose, x, y, z).setColor(Math.max(0, Math.min(255, a)) << 24 | rgb);
	}

	/** A quad drawn from both sides (whatever the render type culls). */
	private static void quad(PoseStack.Pose pose, VertexConsumer vc, float[] p, int rgb, int aLow, int aHigh) {
		vertex(pose, vc, p[0], p[1], p[2], rgb, aLow);
		vertex(pose, vc, p[3], p[4], p[5], rgb, aLow);
		vertex(pose, vc, p[6], p[7], p[8], rgb, aHigh);
		vertex(pose, vc, p[9], p[10], p[11], rgb, aHigh);
		vertex(pose, vc, p[9], p[10], p[11], rgb, aHigh);
		vertex(pose, vc, p[6], p[7], p[8], rgb, aHigh);
		vertex(pose, vc, p[3], p[4], p[5], rgb, aLow);
		vertex(pose, vc, p[0], p[1], p[2], rgb, aLow);
	}

	private static void curtain(PoseStack.Pose pose, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, float h,
			int rgb, int aLow, int aHigh) {
		quad(pose, vc, new float[] {x0, y0, z0, x1, y1, z1, x1, y1 + h, z1, x0, y0 + h, z0}, rgb, aLow, aHigh);
	}

	private static void band(PoseStack.Pose pose, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, float width,
			int rgb, int a) {
		float dx = x1 - x0, dz = z1 - z0;
		float len = (float) Math.sqrt(dx * dx + dz * dz);
		if (len < 1e-4f) {
			return;
		}
		float sx = -dz / len * width / 2, sz = dx / len * width / 2;
		quad(pose, vc, new float[] {x0 - sx, y0, z0 - sz, x1 - sx, y1, z1 - sz, x1 + sx, y1, z1 + sz, x0 + sx, y0, z0 + sz}, rgb, a, a);
	}

	private static void tri(PoseStack.Pose pose, VertexConsumer vc, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy,
			float cz, int rgb, int a) {
		quad(pose, vc, new float[] {ax, ay, az, bx, by, bz, cx, cy, cz, cx, cy, cz}, rgb, a, a);
	}

	private static void beam(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, float h, float r, int rgb, int a) {
		curtain(pose, vc, x - r, y, z - r, x + r, y, z - r, h, rgb, a, 0);
		curtain(pose, vc, x + r, y, z - r, x + r, y, z + r, h, rgb, a, 0);
		curtain(pose, vc, x + r, y, z + r, x - r, y, z + r, h, rgb, a, 0);
		curtain(pose, vc, x - r, y, z + r, x - r, y, z - r, h, rgb, a, 0);
	}

	// ------------------------------------------------------------------ the table model of the finished castle

	private static Template template(String style, boolean round, String building) {
		if (round) {
			Template t = Template.get(style + "_round/" + building);
			if (t != null) {
				return t;
			}
		}
		return Template.get(style + "/" + building);
	}

	/**
	 * The finished castle as columns of 2 x 2 blocks, in heart-relative block units (unrotated): per column
	 * {x, z, top, colour}, then for the ground plate the same. Every track at its last level, the camps outside left out.
	 */
	private static float[] modelColumns(String style, boolean round) {
		return MODELS.computeIfAbsent(style + "|" + round, k -> {
			Map<Long, int[]> cells = new HashMap<>(); // cell -> {top y, colour}
			var level = Minecraft.getInstance().level;
			for (String track : Progression.ORDER) {
				if (AWAY.contains(track)) {
					continue;
				}
				List<Progression.Step> steps = Progression.steps(track);
				if (steps.isEmpty()) {
					continue;
				}
				Template tpl = template(style, round, steps.get(steps.size() - 1).building());
				if (tpl == null) {
					continue;
				}
				for (Template.Placement p : tpl.placements("white", Rotation.NONE)) {
					BlockState st = p.state();
					if (st.isAir()) {
						continue;
					}
					int col = st.getMapColor(level, BlockPos.ZERO).col;
					if (col == 0) {
						continue;
					}
					long key = BlockPos.asLong(Math.floorDiv(p.offset().getX(), CELL), 0, Math.floorDiv(p.offset().getZ(), CELL));
					int[] c = cells.get(key);
					if (c == null || p.offset().getY() >= c[0]) {
						cells.put(key, new int[] {p.offset().getY(), col});
					}
				}
			}
			// the ground: inside the wall line and the moat
			int moat = Layout.moat();
			int[] box = Layout.wall(round);
			for (int bx = box[0] - moat - 4; bx <= box[1] + moat + 4; bx += CELL) {
				for (int bz = box[2] - moat - 4; bz <= box[3] + moat + 4; bz += CELL) {
					double in = Layout.inside(round, bx, bz);
					if (in < -moat - 2) {
						continue;
					}
					int rx = bx - Layout.HX, rz = bz - Layout.HZ;
					long key = BlockPos.asLong(Math.floorDiv(rx, CELL), 0, Math.floorDiv(rz, CELL));
					if (!cells.containsKey(key)) {
						// the moat a band of dark earth, the rest grass
						cells.put(key, new int[] {in < 0 && in >= -moat ? -3 : -1, in < 0 && in >= -moat ? 0x6B4F33 : 0x5E8C3A});
					}
				}
			}
			float[] out = new float[cells.size() * 4];
			int i = 0;
			for (var e : cells.entrySet()) {
				out[i++] = BlockPos.getX(e.getKey());
				out[i++] = BlockPos.getZ(e.getKey());
				out[i++] = e.getValue()[0];
				out[i++] = Float.intBitsToFloat(e.getValue()[1]);
			}
			return out;
		});
	}

	private static void model(View v, PoseStack ps, SubmitNodeCollector out, float t) {
		float[] cols = modelColumns(v.style(), v.round());
		if (cols.length == 0) {
			return;
		}
		Map<Long, Float> tops = TOPS.computeIfAbsent(v.style() + "|" + v.round(), k -> {
			Map<Long, Float> m = new HashMap<>(cols.length / 2);
			for (int i = 0; i < cols.length; i += 4) {
				m.put(BlockPos.asLong((int) cols[i], 0, (int) cols[i + 1]), cols[i + 2]);
			}
			return m;
		});
		ps.pushPose();
		ps.translate(v.heart().getX() + 0.5, v.heart().getY() + MODEL_LIFT, v.heart().getZ() + 0.5);
		ps.rotateDegrees(Axis.YP, -90f * v.rotation().ordinal() + t * 12f);
		ps.scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
		out.submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
			float base = -6;
			for (int i = 0; i < cols.length; i += 4) {
				int cx = (int) cols[i], cz = (int) cols[i + 1];
				float top = cols[i + 2] + 1;
				int rgb = Float.floatToRawIntBits(cols[i + 3]) & 0xFFFFFF;
				float x0 = cx * CELL, x1 = x0 + CELL, z0 = cz * CELL, z1 = z0 + CELL;
				face(pose, vc, x0, top, z0, x1, top, z0, x1, top, z1, x0, top, z1, rgb, 1f);
				// sides only where the neighbour is lower
				side(pose, vc, tops, cx, cz - 1, top, base, x0, z0, x1, z0, rgb, 0.78f);
				side(pose, vc, tops, cx, cz + 1, top, base, x1, z1, x0, z1, rgb, 0.78f);
				side(pose, vc, tops, cx - 1, cz, top, base, x0, z1, x0, z0, rgb, 0.65f);
				side(pose, vc, tops, cx + 1, cz, top, base, x1, z0, x1, z1, rgb, 0.65f);
			}
		});
		ps.popPose();
	}

	private static void side(PoseStack.Pose pose, VertexConsumer vc, Map<Long, Float> tops, int nx, int nz, float top, float base, float ax,
			float az, float bx, float bz, int rgb, float shade) {
		Float n = tops.get(BlockPos.asLong(nx, 0, nz));
		float low = n == null ? base : n + 1;
		if (low >= top) {
			return;
		}
		face(pose, vc, ax, low, az, bx, low, bz, bx, top, bz, ax, top, az, rgb, shade);
	}

	private static void face(PoseStack.Pose pose, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2,
			float z2, float x3, float y3, float z3, int rgb, float shade) {
		int r = (int) ((rgb >> 16 & 255) * shade), g = (int) ((rgb >> 8 & 255) * shade), b = (int) ((rgb & 255) * shade);
		int c = 0xF0 << 24 | r << 16 | g << 8 | b;
		vc.addVertex(pose, x0, y0, z0).setColor(c);
		vc.addVertex(pose, x1, y1, z1).setColor(c);
		vc.addVertex(pose, x2, y2, z2).setColor(c);
		vc.addVertex(pose, x3, y3, z3).setColor(c);
		vc.addVertex(pose, x3, y3, z3).setColor(c);
		vc.addVertex(pose, x2, y2, z2).setColor(c);
		vc.addVertex(pose, x1, y1, z1).setColor(c);
		vc.addVertex(pose, x0, y0, z0).setColor(c);
	}
}
