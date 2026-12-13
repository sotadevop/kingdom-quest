package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.npc.KingdomNpc;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The guild of three allies, unlocked level by level (swordfighter, archer, mage). Blowing a goat horn calls them:
 * they appear next to their lord (or come over from wherever they are) and follow and defend him. The goat horn is
 * also the war horn: blown sneaking inside one of his kingdoms, it calls all of that kingdom's guards to him, and
 * blown sneaking again sends them back to their posts.
 */
final class Guild {
	static final String[] ROLES = {"sword", "archer", "mage"};
	private static final String[] NAMES = {"Swordfighter", "Archer", "Mage"};

	private Guild() {
	}

	static void register() {
		UseItemCallback.EVENT.register((player, world, hand) -> {
			ItemStack horn = player.getItemInHand(hand);
			// only a blow that sounds counts (the horn has a cooldown)
			if (player instanceof ServerPlayer sp && horn.is(Items.GOAT_HORN) && !sp.getCooldowns().isOnCooldown(horn)
					&& !(sp.isShiftKeyDown() && rally(sp))) {
				call(sp);
			}
			return InteractionResult.PASS; // the horn still sounds
		});
	}

	static boolean isAlly(KingdomNpc npc) {
		String r = npc.role();
		return r.equals("sword") || r.equals("archer") || r.equals("mage");
	}

	/** Talking to one of his allies sends the guild home (they come again at the next blow of the horn). */
	static void talk(ServerPlayer player, KingdomNpc npc) {
		String who = NAMES[List.of(ROLES).indexOf(npc.role())];
		if (!player.getUUID().equals(npc.lord())) {
			People.say(player, who, "I only serve my own lord.");
			return;
		}
		dismiss(player);
		People.say(player, who, "As you wish, my lord. Blow the horn when you need us again.");
	}

	/** The lord's allies leave (the guild hall keeps them until the horn calls them again). */
	static void dismiss(ServerPlayer player) {
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && isAlly(e))) {
				level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, npc.getX(), npc.getY() + 1, npc.getZ(), 8, 0.3, 0.5, 0.3, 0.02);
				npc.discard();
			}
		}
	}

	/**
	 * The war horn: all guards of the kingdom of his he stands in come to him, or, if they are with him already,
	 * go back to their posts. False outside his kingdoms (the horn calls the guild there).
	 */
	static boolean rally(ServerPlayer player) {
		if (player.level() != player.level().getServer().overworld()) {
			return false;
		}
		ServerLevel level = (ServerLevel) player.level();
		Settlement here = null;
		for (Settlement s : Settlements.all(level.getServer())) {
			if (s.owner().equals(player.getUUID()) && Math.abs(player.getX() - s.heart().getX()) <= 200 && Math.abs(player.getZ() - s.heart().getZ()) <= 170
					&& (here == null || player.distanceToSqr(Vec3.atCenterOf(s.heart())) < player.distanceToSqr(Vec3.atCenterOf(here.heart())))) {
				here = s;
			}
		}
		if (here == null) {
			return false;
		}
		String want = Defense.GUARD + "|" + here.id();
		// those at their posts and those already following him (they may be outside the kingdom's box)
		List<KingdomNpc> guards = new ArrayList<>(level.getEntities(KingdomNpc.TYPE, new AABB(here.heart()).inflate(320, 64, 320),
				g -> g.isAlive() && want.equals(g.getAttached(People.ROLE))));
		for (KingdomNpc g : level.getEntities(KingdomNpc.TYPE, player.getBoundingBox().inflate(48), g -> g.isAlive() && want.equals(g.getAttached(People.ROLE)))) {
			if (!guards.contains(g)) {
				guards.add(g);
			}
		}
		if (guards.isEmpty()) {
			People.say(player, "Warchief", here.name() + " has no guards yet. The barracks train them.");
			return true;
		}
		boolean back = guards.stream().anyMatch(KingdomNpc::rallied);
		guards.forEach(g -> g.setRallied(!back));
		People.say(player, "Warchief", back ? "Guards, back to your posts!" : "The guards of " + here.name() + " answer the war horn!");
		if (!back) {
			player.sendSystemMessage(Component.translatable("kingdomquest.horn.dismiss_hint").withStyle(net.minecraft.ChatFormatting.GRAY));
		}
		return true;
	}

	private static int unlocked(ServerPlayer player) {
		int best = 0;
		for (Settlement s : Settlements.all(player.level().getServer())) {
			if (s.owner().equals(player.getUUID())) {
				best = Math.max(best, s.level(Progression.GUILD));
			}
		}
		return best;
	}

	/** Brings every unlocked ally to the player: existing ones come over, missing ones (fallen) are replaced. */
	static void call(ServerPlayer player) {
		call(player, null);
	}

	/** As {@link #call(ServerPlayer)}, only the ally {@code only} ("sword", "archer", "mage") when not null. */
	static void call(ServerPlayer player, String only) {
		int n = unlocked(player);
		if (n == 0) {
			return;
		}
		ServerLevel here = (ServerLevel) player.level();
		List<KingdomNpc> mine = new ArrayList<>();
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && isAlly(e)
					&& (only == null || e.role().equals(only)))) {
				if (level == here) {
					mine.add(npc);
				} else {
					npc.discard(); // left behind in another dimension: a new one comes instead
				}
			}
		}
		for (int i = 0; i < Math.min(n, ROLES.length); i++) { // levels 4-6 upgrade sword, archer, mage
			String role = ROLES[i];
			if (only != null && !role.equals(only)) {
				continue;
			}
			KingdomNpc ally = mine.stream().filter(m -> m.role().equals(role)).findFirst().orElse(null);
			double ox = player.getX() + (i - 1) * 1.5;
			double oz = player.getZ() + 1.5;
			if (ally == null) {
				ally = KingdomNpc.TYPE.create(here, EntitySpawnReason.MOB_SUMMONED);
				if (ally == null) {
					continue;
				}
				ally.setup(role, 3 + i * 2, player.getUUID());
				ally.setTier(unlocked(player) >= 4 + i ? 1 : 0);
				ally.setCustomName(Component.literal(NAMES[i]));
				ally.snapTo(ox, player.getY(), oz, player.getYRot(), 0);
				here.addFreshEntity(ally);
			} else {
				ally.teleportTo(ox, player.getY(), oz);
				ally.setTier(unlocked(player) >= 4 + i ? 1 : 0);
			}
			here.sendParticles(ParticleTypes.CLOUD, ox, player.getY() + 1, oz, 12, 0.3, 0.6, 0.3, 0.02);
		}
		for (KingdomNpc extra : mine) {
			if (List.of(ROLES).indexOf(extra.role()) >= n) {
				extra.discard();
			}
		}
		if (only == null) {
			People.say(player, NAMES[0], n == 1 ? "You called, my lord!" : "The guild answers your call!");
		}
	}

	/** One ally goes back to the guild hall (he comes again when called). */
	static void dismiss(ServerPlayer player, String role) {
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && e.role().equals(role))) {
				level.sendParticles(ParticleTypes.POOF, npc.getX(), npc.getY() + 1, npc.getZ(), 8, 0.3, 0.5, 0.3, 0.02);
				npc.discard();
			}
		}
	}

	/** Teleports the lord to one of his allies, in the world the ally is in if it is the lord's own. */
	static void visit(ServerPlayer player, String role) {
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && e.role().equals(role))) {
				if (level == player.level()) {
					player.teleportTo(npc.getX() + 1, npc.getY(), npc.getZ());
				} else if (level == level.getServer().overworld()) {
					KingdomMap.goNear(player, npc.blockPosition());
				}
				return;
			}
		}
	}

	/** His guard for the People tab (user, 2026-12-13): every ally the guild has unlocked, with him or at the hall. */
	static com.google.gson.JsonArray list(ServerPlayer player) {
		com.google.gson.JsonArray out = new com.google.gson.JsonArray();
		int n = Math.min(unlocked(player), ROLES.length);
		for (int i = 0; i < n; i++) {
			String role = ROLES[i];
			com.google.gson.JsonObject o = new com.google.gson.JsonObject();
			o.addProperty("ally", role);
			o.addProperty("name", NAMES[i]);
			o.addProperty("role", NAMES[i]);
			o.addProperty("skin", 3 + i * 2);
			o.addProperty("here", false);
			for (ServerLevel level : player.level().getServer().getAllLevels()) {
				for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && e.role().equals(role))) {
					o.addProperty("here", true);
					o.addProperty("skin", npc.skin());
					o.addProperty("x", npc.getBlockX());
					o.addProperty("y", npc.getBlockY());
					o.addProperty("z", npc.getBlockZ());
				}
			}
			out.add(o);
		}
		return out;
	}
}
