package io.github.sotadevop.kingdomquest.kingdom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Things the kingdom keeps: trophies in the trophy hall (one pedestal per milestone advancement) and the dragon egg;
 * renaming a pet (the pets themselves are in {@link Pets}).
 */
final class Collections {
	private record Trophy(int x, int y, int z, String advancement, Block block) {
	}

	private static final List<Trophy> TROPHIES = List.of(
			new Trophy(-33, 2, 9, "end/kill_dragon", Blocks.DRAGON_HEAD),
			new Trophy(-31, 2, 9, "end/dragon_egg", Blocks.DRAGON_EGG),
			new Trophy(-29, 2, 9, "nether/summon_wither", Blocks.WITHER_SKELETON_SKULL),
			new Trophy(-27, 2, 9, "nether/create_beacon", Blocks.BEACON),
			new Trophy(-33, 2, 15, "nether/netherite_armor", Blocks.NETHERITE_BLOCK),
			new Trophy(-31, 2, 15, "story/mine_diamond", Blocks.DIAMOND_BLOCK),
			new Trophy(-29, 2, 15, "husbandry/obtain_sniffer_egg", Blocks.SNIFFER_EGG),
			new Trophy(-27, 2, 15, "adventure/hero_of_the_village", Blocks.BELL),
			new Trophy(-33, 2, 12, "adventure/avoid_vibration", Blocks.SCULK_SENSOR),
			new Trophy(-30, 2, 12, "adventure/kill_all_mobs", Blocks.ZOMBIE_HEAD));

	private Collections() {
	}

	/** A spot of {@code track} in the base frame of tools/buildings.py, moved with its plot and lifted to its level. */
	private static BlockPos at(Settlement s, String track, int bx, int by, int bz) {
		return io.github.sotadevop.kingdomquest.building.Layout.at(s.heart(), Rotation.values()[s.rotation()], track, bx, by + Settlements.liftAt(s, track, bx, bz), bz);
	}

	/** Gives a living pet its new name. */
	static void rename(MinecraftServer server, Settlement s, String kind, String name) {
		String tag = "pet|" + s.id() + "|" + kind;
		EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(kind));
		for (ServerLevel level : server.getAllLevels()) {
			level.getEntities(type, e -> tag.equals(e.getAttached(People.ROLE))).forEach(e -> e.setCustomName(Component.literal(name)));
		}
	}

	/** The dragon egg comes home to the lair's nest once the lord has collected it. */
	static void lair(MinecraftServer server, Settlement s) {
		ServerPlayer owner = server.getPlayerList().getPlayer(s.owner());
		ServerLevel level = server.overworld();
		if (s.level(Progression.LAIR) < 2 || owner == null || !level.isLoaded(s.heart())) {
			return;
		}
		var holder = server.getAdvancements().get(Identifier.withDefaultNamespace("end/dragon_egg"));
		BlockPos nest = at(s, Progression.LAIR, 9, 1, -32);
		if (holder != null && owner.getAdvancements().getOrStartProgress(holder).isDone() && level.getBlockState(nest).isAir()) {
			level.setBlock(nest, Blocks.DRAGON_EGG.defaultBlockState(), Block.UPDATE_ALL);
			level.sendParticles(ParticleTypes.PORTAL, nest.getX() + 0.5, nest.getY() + 0.5, nest.getZ() + 0.5, 60, 0.6, 0.6, 0.6, 0.4);
		}
	}

	/** Every minute: trophies of reached milestones appear on their pedestals. */
	static void trophies(MinecraftServer server, Settlement s) {
		ServerPlayer owner = server.getPlayerList().getPlayer(s.owner());
		ServerLevel level = server.overworld();
		if (s.level(Progression.TROPHY) == 0 || owner == null || !level.isLoaded(s.heart()) || Progression.TROPHY.equals(s.jobTrack())) {
			return;
		}
		for (Trophy t : TROPHIES) {
			var holder = server.getAdvancements().get(Identifier.withDefaultNamespace(t.advancement()));
			if (holder == null || !owner.getAdvancements().getOrStartProgress(holder).isDone()) {
				continue;
			}
			BlockPos pos = at(s, Progression.TROPHY, t.x(), t.y(), t.z());
			BlockState now = level.getBlockState(pos);
			if (now.isAir()) {
				level.setBlock(pos, t.block().defaultBlockState(), Block.UPDATE_ALL);
				level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 20, 0.3, 0.4, 0.3, 0.1);
			}
		}
	}
}
