package io.github.sotadevop.kingdomquest.client;

import io.github.sotadevop.kingdomquest.building.Layout;
import io.github.sotadevop.kingdomquest.building.Template;
import io.github.sotadevop.kingdomquest.charter.CharterData;
import io.github.sotadevop.kingdomquest.charter.RoyalCharter;
import io.github.sotadevop.kingdomquest.kingdom.SiteWork;
import io.github.sotadevop.kingdomquest.kingdom.Style;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The charter's preview, worked out for a spot (wall line and moat edge on the real ground, gate side, region style)
 * and handed to {@link CharterHologram}, which draws the ghost of the first camp, the glowing wall line and the table
 * model of the finished castle. Two stages (user, 2026-12-13: the preview followed the crosshair and was gone when he
 * looked up at the model):
 * <ol>
 * <li>aiming a sealed charter at the ground shows where the blueprint would go, the gate toward the player;</li>
 * <li>once placed (the server says so) the blueprint stays where it is, whatever he looks at, until it is founded or
 * removed.</li>
 * </ol>
 * The action bar sums it up: name, region style, gate side, what the ground is like and what a click does. A red ring
 * where it can't go.
 */
public final class PlacementPreview {
	private static final int RED = 0xE03C3C;
	private static int ticks;
	/** The placed blueprint (null: none) and the charter it was placed with. */
	private static volatile BlockPos pinHeart;
	private static volatile Rotation pinRotation = Rotation.NONE;
	private static volatile CharterData pinData;

	private PlacementPreview() {
	}

	/** The server placed or removed the blueprint. */
	public static void pin(io.github.sotadevop.kingdomquest.charter.CharterPinPayload p) {
		Minecraft mc = Minecraft.getInstance();
		if (p.on()) {
			pinData = mc.player == null ? null : held(mc);
			pinRotation = Rotation.values()[Math.floorMod(p.rotation(), 4)];
			pinHeart = p.heart();
		} else {
			pinHeart = null;
			CharterHologram.hide();
		}
	}

	/** Whether a blueprint is placed (the charter's next use founds or removes it, the menu stays shut). */
	public static boolean pinned() {
		return pinHeart != null;
	}

	/** Leaving the world: the blueprint is gone (the server forgets it too). */
	public static void forget() {
		pinHeart = null;
		pinData = null;
		CharterHologram.hide();
	}

	private static CharterData held(Minecraft mc) {
		ItemStack held = mc.player.getMainHandItem().is(RoyalCharter.ITEM) ? mc.player.getMainHandItem() : mc.player.getOffhandItem();
		return held.is(RoyalCharter.ITEM) ? held.get(RoyalCharter.DATA) : null;
	}

	public static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null || mc.isPaused() || ++ticks % 3 != 0) {
			return;
		}
		CharterData data = held(mc);
		BlockPos pinned = pinHeart;
		if (pinned != null) {
			// the placed blueprint: drawn wherever he looks, as long as he is in the Overworld
			CharterData d = data != null ? data : pinData;
			if (d != null && mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
				show(mc, pinned, pinRotation, d, data != null ? "kingdomquest.preview.placed" : null);
			}
			return;
		}
		if (data == null || mc.player.isShiftKeyDown() || !ClientConfig.placementPreview()) {
			return;
		}
		if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP) {
			return;
		}
		BlockPos heart = hit.getBlockPos().above();
		if (!SiteWork.isGround(mc.level.getBlockState(hit.getBlockPos()))) {
			CharterHologram.hide();
			// not natural ground (a tree, a building, water): a red ring at the spot and why
			ring(mc, heart, 1.5, new DustParticleOptions(RED, 1.4f));
			if (ticks % 12 == 0) {
				mc.player.sendOverlayMessage(Component.translatable("kingdomquest.preview.bad"));
			}
			return;
		}
		// the gate faces the player, as the server will place it (user, 2026-12-13)
		Rotation facing = switch (mc.player.getDirection()) {
			case EAST -> Rotation.CLOCKWISE_90;
			case SOUTH -> Rotation.CLOCKWISE_180;
			case WEST -> Rotation.COUNTERCLOCKWISE_90;
			default -> Rotation.NONE;
		};
		show(mc, heart, facing, data, "kingdomquest.preview.aim");
	}

	/** Works out the view for a heart and a rotation and shows it; {@code hint} (a lang key) goes on the action bar. */
	private static void show(Minecraft mc, BlockPos heart, Rotation rotation, CharterData data, String hint) {
		boolean round = data.shape() == 1;
		int color = DyeColor.byId(data.color()).getTextureDiffuseColor() & 0xFFFFFF;
		String style = Style.forBiome(mc.level.getBiome(heart).getRegisteredName());
		int moat = Layout.moat();
		// the wall line and the moat's outer edge, one point per block, on the ground (base frame: x0, x1, z0, z1)
		java.util.List<double[]> ring = new java.util.ArrayList<>();
		java.util.List<double[]> edge = new java.util.ArrayList<>();
		int[] w = Layout.wall(round);
		if (round) {
			int[] e = Layout.ellipse();
			int steps = (int) (Math.PI * (e[2] + e[3]));
			for (int i = 0; i <= steps; i++) {
				double a = 2 * Math.PI * i / steps;
				ring.add(new double[] {e[0] + e[2] * Math.cos(a), e[1] + e[3] * Math.sin(a)});
				edge.add(new double[] {e[0] + (e[2] + moat) * Math.cos(a), e[1] + (e[3] + moat) * Math.sin(a)});
			}
		} else {
			int[][] corners = {{w[0], w[2]}, {w[1], w[2]}, {w[1], w[3]}, {w[0], w[3]}, {w[0], w[2]}};
			int[][] out = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}, {-1, -1}};
			for (int c = 0; c < 4; c++) {
				int len = Math.max(Math.abs(corners[c + 1][0] - corners[c][0]), Math.abs(corners[c + 1][1] - corners[c][1]));
				for (int i = 0; i < len; i++) {
					double f = (double) i / len;
					double bx = corners[c][0] + (corners[c + 1][0] - corners[c][0]) * f, bz = corners[c][1] + (corners[c + 1][1] - corners[c][1]) * f;
					double ox = out[c][0] + (out[c + 1][0] - out[c][0]) * f, oz = out[c][1] + (out[c + 1][1] - out[c][1]) * f;
					ring.add(new double[] {bx, bz});
					edge.add(new double[] {bx + Math.signum(ox) * moat, bz + Math.signum(oz) * moat});
				}
			}
			ring.add(new double[] {w[0], w[2]});
			edge.add(new double[] {w[0] - moat, w[2] - moat});
		}
		int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
		boolean wet = false;
		float[] wall = new float[ring.size() * 3];
		for (int i = 0; i < ring.size(); i++) {
			int[] g = ground(mc, heart, rotation, ring.get(i)[0], ring.get(i)[1], wall, i * 3);
			if (g != null) {
				lo = Math.min(lo, g[0]);
				hi = Math.max(hi, g[0]);
				wet |= g[1] == 1;
			}
		}
		float[] moatEdge = new float[edge.size() * 3];
		for (int i = 0; i < edge.size(); i++) {
			ground(mc, heart, rotation, edge.get(i)[0], edge.get(i)[1], moatEdge, i * 3);
		}
		// the gate: its middle on the wall line and the way out (+z of the base frame, turned)
		float[] gate = new float[6];
		int[] gg = ground(mc, heart, rotation, Layout.gateX(), Layout.gateZ(round), gate, 0);
		BlockPos out = Template.rotate(new BlockPos(0, 0, 1), rotation);
		gate[3] = out.getX();
		gate[4] = 0;
		gate[5] = out.getZ();
		CharterHologram.show(new CharterHologram.View(heart, rotation, style, round, color, true, wall, moatEdge, gg == null ? new float[0] : gate));
		if (hint != null && ticks % 12 == 0) {
			Component ground = Component.translatable(wet ? "kingdomquest.preview.ground_water"
					: hi - lo > 10 ? "kingdomquest.preview.ground_steep" : "kingdomquest.preview.ground_ok");
			Direction dir = rotation.rotate(Direction.SOUTH);
			mc.player.sendOverlayMessage(Component.translatable("kingdomquest.preview.info", data.name(),
					Component.translatable("kingdomquest.style." + style), Component.translatable("kingdomquest.dir." + dir.getSerializedName()), ground)
					.append("  ·  ").append(Component.translatable(hint)));
		}
	}

	/**
	 * Puts the ground point of a base-frame column into {@code into} at {@code at} (x, y, z in the world; the middle
	 * of the column, on its top). Returns {ground height, 1 if water} or null if the land isn't loaded there.
	 */
	private static int[] ground(Minecraft mc, BlockPos heart, Rotation r, double bx, double bz, float[] into, int at) {
		BlockPos rel = Layout.rel(r, (int) Math.round(bx), 0, (int) Math.round(bz));
		int x = heart.getX() + rel.getX(), z = heart.getZ() + rel.getZ();
		int y = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		boolean loaded = y > mc.level.getMinY() + 1;
		into[at] = x + 0.5f;
		into[at + 1] = loaded ? y : heart.getY();
		into[at + 2] = z + 0.5f;
		if (!loaded) {
			return null;
		}
		boolean water = !mc.level.getFluidState(new BlockPos(x, y - 1, z)).isEmpty();
		return new int[] {y, water ? 1 : 0};
	}

	private static void ring(Minecraft mc, BlockPos at, double r, ParticleOptions p) {
		for (int i = 0; i < 12; i++) {
			double a = Math.PI * 2 * i / 12;
			mc.level.addParticle(p, at.getX() + 0.5 + Math.cos(a) * r, at.getY() + 0.2, at.getZ() + 0.5 + Math.sin(a) * r, 0, 0, 0);
		}
	}
}
