package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.building.Layout;
import io.github.sotadevop.kingdomquest.building.Template;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Set;

/**
 * The lord's own plot (user, 2026-11-29): a piece of the inner ward that is his to build on. It is reserved at its
 * biggest size (48 x 48) from the founding and levelled with the plateau once; then nothing the mod does touches it,
 * from bedrock to the sky: no builder, no land shaping, no tree planting, no repair or undo, no raider. Townspeople and
 * guards keep out of it. He buys it and makes it bigger like an add-on; each level is only the garden wall around it.
 * A lectern without a book inside it opens the storehouse.
 */
public final class LordPlot {
	public static final String TRACK = "lordplot";

	private LordPlot() {
	}

	/** The base-frame column {x, z} of a world position in a settlement. */
	static int[] base(Settlement s, BlockPos pos) {
		Rotation r = Rotation.values()[s.rotation()];
		Rotation back = switch (r) {
			case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
			case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
			default -> r;
		};
		BlockPos rel = Template.rotate(new BlockPos(pos.getX() - s.heart().getX(), 0, pos.getZ() - s.heart().getZ()), back);
		return new int[] {rel.getX() + Layout.HX, rel.getZ() + Layout.HZ};
	}

	private static boolean in(int[] r, int[] c) {
		return r != null && c[0] >= r[0] && c[0] <= r[2] && c[1] >= r[1] && c[1] <= r[3];
	}

	/** The whole reserved plot (its biggest size): nothing but the plot's own wall is ever built there. */
	public static boolean protects(Settlement s, BlockPos pos) {
		if (s.level(Settlement.MAIN) <= 0) {
			return false;
		}
		return in(Layout.reserved().get("lord"), base(s, pos));
	}

	/** Inside the part he has bought (within its garden wall). */
	static boolean owned(Settlement s, BlockPos pos) {
		int lv = s.level(TRACK);
		return lv > 0 && in(Layout.lordPlot(lv), base(s, pos));
	}

	/** The settlement whose reserved plot holds this position, or null. */
	public static Settlement at(MinecraftServer server, BlockPos pos) {
		for (Settlement s : Settlements.all(server)) {
			if (Math.abs(pos.getX() - s.heart().getX()) <= 260 && Math.abs(pos.getZ() - s.heart().getZ()) <= 260 && protects(s, pos)) {
				return s;
			}
		}
		return null;
	}

	/** True if the position lies in any lord's plot of the overworld. */
	public static boolean inAnyPlot(ServerLevel level, BlockPos pos) {
		return level.dimension() == Level.OVERWORLD && at(level.getServer(), pos) != null;
	}

	/** Where someone put out of the plot stands: on the inner street in front of its gate. */
	public static BlockPos outside(ServerLevel level, Settlement s) {
		int[] r = Layout.reserved().get("lord");
		int gx = (r[0] + r[2]) / 2;
		BlockPos p = s.heart().offset(Layout.rel(Rotation.values()[s.rotation()], gx, 0, r[3] + 4));
		return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p);
	}

	/**
	 * Levels the piece of ground a level adds, before its wall goes up: the land's own top block at the plot's height,
	 * nothing natural above it (trees whole), earth below it down to firm ground (a pond or a hollow is filled). The
	 * part he already had is not touched. (Field test 2026-11-29: a lake inside the plot stayed, and the grading plan
	 * leaves water to the building that stands there; here no building does.)
	 */
	static void levelPiece(ServerLevel level, Settlement s, int lv, BlockPos base, Set<Long> built) {
		int[] r = Layout.lordPlot(lv);
		int[] old = lv > 1 ? Layout.lordPlot(lv - 1) : null;
		if (r == null) {
			return;
		}
		BlockState surface = SiteWork.surface(level, s.heart());
		BlockState under = SiteWork.subsoil(surface);
		Rotation rot = Rotation.values()[s.rotation()];
		int top = base.getY() - 1;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = r[0]; x <= r[2]; x++) {
			for (int z = r[1]; z <= r[3]; z++) {
				if (old != null && x >= old[0] && x <= old[2] && z >= old[1] && z <= old[3]) {
					continue;
				}
				BlockPos col = s.heart().offset(Layout.rel(rot, x, 0, z));
				for (int y = top + 1; y <= top + 32; y++) {
					BlockState st = level.getBlockState(pos.set(col.getX(), y, col.getZ()));
					if (st.isAir() || built.contains(pos.asLong())) {
						continue;
					}
					if (st.is(net.minecraft.tags.BlockTags.LOGS)) {
						SiteWork.removeTreeAt(level, pos.immutable(), built);
					} else if (SiteWork.natural(st) || st.canBeReplaced() || st.is(net.minecraft.tags.BlockTags.LEAVES)) {
						level.setBlock(pos, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
					}
				}
				level.setBlock(pos.set(col.getX(), top, col.getZ()), surface, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
				for (int y = top - 1; y >= top - 24; y--) {
					BlockState st = level.getBlockState(pos.set(col.getX(), y, col.getZ()));
					boolean firm = !st.isAir() && st.getFluidState().isEmpty() && !st.canBeReplaced() && !st.is(net.minecraft.tags.BlockTags.LEAVES);
					if (firm && y < top - 2) {
						break;
					}
					if (!firm || !built.contains(pos.asLong())) {
						level.setBlock(pos, under, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
					}
				}
			}
		}
	}

	/** The settlement whose stores a lectern in the lord's own plot opens: his, if the storehouse stands. */
	static Settlement ledger(ServerPlayer player, BlockPos pos) {
		Settlement s = at(player.level().getServer(), pos);
		if (s == null || !s.owner().equals(player.getUUID()) || s.level(Progression.STOREHOUSE) <= 0 || !owned(s, pos)) {
			return null;
		}
		return s;
	}
}
