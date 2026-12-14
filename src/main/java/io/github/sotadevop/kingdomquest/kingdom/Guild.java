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
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(Guild::train);
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(Guild::ride);
	}

	// ---- on horseback outside the kingdoms (user, 2026-12-14) ----

	/** Role tag of a guild horse: the ally who rides it after the "-" (no settlement: never taken for an orphan). */
	private static final String HORSE = "guildhorse|-|";
	/** Checks (half a second each) an ally has had nothing to fight; he mounts again after a short calm. */
	private static final java.util.Map<java.util.UUID, Integer> CALM = new java.util.HashMap<>();
	private static final int CALM_TO_MOUNT = 6;

	/** The lord's kingdom he stands in (the same box the war horn uses), or null outside them all. */
	static Settlement kingdomAt(ServerPlayer player) {
		if (player.level() != player.level().getServer().overworld()) {
			return null;
		}
		Settlement here = null;
		for (Settlement s : Settlements.all(player.level().getServer())) {
			if (s.owner().equals(player.getUUID()) && Math.abs(player.getX() - s.heart().getX()) <= 200 && Math.abs(player.getZ() - s.heart().getZ()) <= 170
					&& (here == null || player.distanceToSqr(Vec3.atCenterOf(s.heart())) < player.distanceToSqr(Vec3.atCenterOf(here.heart())))) {
				here = s;
			}
		}
		return here;
	}

	private static net.minecraft.world.entity.Mob newHorse(ServerLevel level, KingdomNpc ally, ServerPlayer lord) {
		net.minecraft.world.entity.EntityType<?> type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(
				net.minecraft.resources.Identifier.withDefaultNamespace("horse"));
		net.minecraft.world.entity.Entity e = type == null ? null : type.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (!(e instanceof net.minecraft.world.entity.Mob m)) {
			return null;
		}
		m.snapTo(ally.getX(), ally.getY(), ally.getZ(), ally.getYRot(), 0);
		m.setPersistenceRequired();
		m.setAttached(People.ROLE, HORSE + ally.getUUID());
		if (m instanceof net.minecraft.world.entity.animal.equine.AbstractHorse h) {
			h.tameWithName(lord);
		}
		m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
		m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.BODY, new ItemStack(ally.tier() >= 1 ? Items.DIAMOND_HORSE_ARMOR : Items.IRON_HORSE_ARMOR));
		level.addFreshEntity(m);
		level.sendParticles(ParticleTypes.CLOUD, ally.getX(), ally.getY() + 1, ally.getZ(), 8, 0.4, 0.4, 0.4, 0.02);
		return m;
	}

	/** The ally's own horse close by and free, or null. */
	private static net.minecraft.world.entity.Mob ownHorse(ServerLevel level, KingdomNpc ally) {
		String tag = HORSE + ally.getUUID();
		for (net.minecraft.world.entity.Mob m : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, ally.getBoundingBox().inflate(16),
				m -> m.isAlive() && tag.equals(m.getAttached(People.ROLE)) && m.getPassengers().isEmpty())) {
			return m;
		}
		return null;
	}

	/** Off the horse, and the horse goes (back in a kingdom, or home to the hall). */
	private static void unhorse(ServerLevel level, KingdomNpc ally) {
		net.minecraft.world.entity.Mob h = ally.getVehicle() instanceof net.minecraft.world.entity.Mob m ? m : ownHorse(level, ally);
		ally.stopRiding();
		if (h != null) {
			level.sendParticles(ParticleTypes.POOF, h.getX(), h.getY() + 1, h.getZ(), 8, 0.4, 0.5, 0.4, 0.02);
			h.discard();
		}
	}

	/**
	 * Twice a second: outside his kingdoms the lord's guard rides; in a fight they jump off and fight on foot, and
	 * after a short calm they mount again. Back in a kingdom the horses go.
	 */
	private static void ride(net.minecraft.server.MinecraftServer server) {
		if (server.getTickCount() % 10 != 3) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			ServerLevel level = (ServerLevel) p.level();
			boolean outside = kingdomAt(p) == null;
			for (KingdomNpc ally : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && isAlly(e) && p.getUUID().equals(e.lord()) && e.post() == 0)) {
				net.minecraft.world.entity.Mob horse = ally.getVehicle() instanceof net.minecraft.world.entity.Mob m ? m : null;
				if (!outside) {
					if (horse != null || ownHorse(level, ally) != null) {
						unhorse(level, ally);
					}
					continue;
				}
				if (ally.getTarget() != null && ally.getTarget().isAlive()) {
					CALM.put(ally.getUUID(), 0);
					if (horse != null) {
						ally.stopRiding(); // off the horse to fight
						horse.getNavigation().stop();
					}
					continue;
				}
				int calm = CALM.merge(ally.getUUID(), 1, Integer::sum);
				if (horse == null) {
					if (calm >= CALM_TO_MOUNT) {
						net.minecraft.world.entity.Mob h = ownHorse(level, ally);
						if (h == null) {
							h = newHorse(level, ally, p);
						} else {
							h.snapTo(ally.getX(), ally.getY(), ally.getZ(), h.getYRot(), 0);
						}
						if (h != null) {
							ally.getNavigation().stop();
							ally.startRiding(h);
						}
					}
					continue;
				}
				double d = horse.distanceToSqr(p);
				if (d > 32 * 32) {
					// left far behind: horse and rider come up beside him
					int i = List.of(ROLES).indexOf(ally.role());
					double ox = p.getX() + (i - 1) * 2.5, oz = p.getZ() - 2.5;
					ally.stopRiding();
					horse.teleportTo(ox, p.getY(), oz);
					ally.teleportTo(ox, p.getY(), oz);
					ally.startRiding(horse);
				} else if (d > 6 * 6) {
					horse.getNavigation().moveTo(p, 1.8);
				} else {
					horse.getNavigation().stop();
				}
			}
		}
		if (server.getTickCount() % 100 == 3) {
			// horses whose rider went home, fell or left this world go too
			for (ServerLevel level : server.getAllLevels()) {
				List<net.minecraft.world.entity.Mob> horses = new ArrayList<>();
				for (net.minecraft.world.entity.Entity h : level.getAllEntities()) {
					if (h instanceof net.minecraft.world.entity.Mob hm && hm.isAlive() && hm.getPassengers().isEmpty() && hm.getAttached(People.ROLE) != null
							&& hm.getAttached(People.ROLE).startsWith(HORSE)) {
						horses.add(hm);
					}
				}
				for (net.minecraft.world.entity.Mob m : horses) {
					String rider = m.getAttached(People.ROLE).substring(HORSE.length());
					boolean near = !level.getEntities(KingdomNpc.TYPE, m.getBoundingBox().inflate(24),
							e -> e.isAlive() && e.getUUID().toString().equals(rider) && e.post() == 0).isEmpty();
					if (!near) {
						m.discard();
					}
				}
			}
		}
	}

	// ---- the guild hall: where the fighters live and train (user, 2026-12-14) ----

	/** Per guild hall (settlement, level): the block each fighter trains at, sword / archer / mage; null where none. */
	private static final java.util.Map<String, net.minecraft.core.BlockPos[]> FOCUS = new java.util.HashMap<>();

	/** The guild hall nearest the lord (user, 2026-12-14: "nearest hall to you"), or null when no castle has one. */
	static Settlement nearestHall(ServerPlayer player) {
		Settlement best = null;
		for (Settlement s : Settlements.all(player.level().getServer())) {
			if (s.owner().equals(player.getUUID()) && s.level(Progression.GUILD) >= 1
					&& (best == null || player.distanceToSqr(Vec3.atCenterOf(s.heart())) < player.distanceToSqr(Vec3.atCenterOf(best.heart())))) {
				best = s;
			}
		}
		return best;
	}

	/** The training blocks of a hall: the straw dummy's head, a target of the range, the brewing stand. */
	private static net.minecraft.core.BlockPos[] focus(Settlement s) {
		Progression.Step step = Progression.current(s, Progression.GUILD);
		if (step == null) {
			return new net.minecraft.core.BlockPos[3];
		}
		String job = Settlements.template(s, step.building());
		return FOCUS.computeIfAbsent(s.id() + "|" + job + "|" + s.heart().asLong() + "|" + s.rotation(), k -> {
			net.minecraft.core.BlockPos[] out = new net.minecraft.core.BlockPos[3];
			long sx = 0, sz = 0;
			int n = 0;
			for (io.github.sotadevop.kingdomquest.building.Template.Placement p : Settlements.placements(s, job)) {
				net.minecraft.core.BlockPos at = s.heart().offset(p.offset());
				if (!p.state().isAir()) {
					sx += at.getX();
					sz += at.getZ();
					n++;
				}
				if (out[0] == null && p.state().is(net.minecraft.world.level.block.Blocks.CARVED_PUMPKIN)) {
					out[0] = at;
				} else if (out[1] == null && p.state().is(net.minecraft.world.level.block.Blocks.TARGET)) {
					out[1] = at;
				} else if (out[2] == null && p.state().is(net.minecraft.world.level.block.Blocks.BREWING_STAND)) {
					out[2] = at;
				}
			}
			// the hall's middle stands in for what a level hasn't got yet (no range before level 2, no tower before 3)
			net.minecraft.core.BlockPos mid = n == 0 ? s.heart() : new net.minecraft.core.BlockPos((int) (sx / n), s.heart().getY(), (int) (sz / n));
			for (int i = 0; i < 3; i++) {
				if (out[i] == null) {
					out[i] = mid;
				}
			}
			return out;
		});
	}

	/** Where a fighter stands to train: by the dummy, a few steps back from the targets, at the brewing stand. */
	private static net.minecraft.core.BlockPos trainingSpot(ServerLevel level, Settlement s, int role) {
		net.minecraft.core.BlockPos f = focus(s)[role];
		if (role == 1) {
			net.minecraft.core.BlockPos mid = focus(s)[2];
			double dx = mid.getX() - f.getX(), dz = mid.getZ() - f.getZ();
			double len = Math.max(1, Math.sqrt(dx * dx + dz * dz));
			f = f.offset((int) Math.round(dx / len * 6), 0, (int) Math.round(dz / len * 6));
		}
		level.getChunk(f.getX() >> 4, f.getZ() >> 4);
		net.minecraft.core.BlockPos stand = Workers.floorNear(level, f);
		return stand != null ? stand : f.above();
	}

	/** One fighter goes home to the hall nearest the lord, takes up his training spot and stays there till called. */
	private static void sendHome(ServerPlayer player, KingdomNpc npc) {
		ServerLevel from = (ServerLevel) npc.level();
		from.sendParticles(ParticleTypes.POOF, npc.getX(), npc.getY() + 1, npc.getZ(), 8, 0.3, 0.5, 0.3, 0.02);
		unhorse(from, npc);
		Settlement hall = nearestHall(player);
		int role = List.of(ROLES).indexOf(npc.role());
		ServerLevel home = player.level().getServer().overworld();
		if (hall == null || role < 0 || from != home) {
			npc.discard(); // no hall (or another world): the horn calls a new one
			return;
		}
		net.minecraft.core.BlockPos spot = trainingSpot(home, hall, role);
		npc.setTarget(null);
		npc.getNavigation().stop();
		npc.setPost(spot);
		npc.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
	}

	/** Every two seconds the fighters at home face their training blocks; sword and staff swing now and then. */
	private static void train(net.minecraft.server.MinecraftServer server) {
		if (server.getTickCount() % 40 != 7) {
			return;
		}
		ServerLevel level = server.overworld();
		for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && isAlly(e) && e.post() != 0 && e.getTarget() == null)) {
			net.minecraft.core.BlockPos post = net.minecraft.core.BlockPos.of(npc.post());
			if (npc.distanceToSqr(Vec3.atBottomCenterOf(post)) > 3 * 3) {
				continue; // still walking back
			}
			int role = List.of(ROLES).indexOf(npc.role());
			net.minecraft.core.BlockPos f = null;
			for (Settlement s : Settlements.all(server)) {
				if (s.owner().equals(npc.lord()) && s.level(Progression.GUILD) >= 1 && s.heart().distSqr(post) < 120 * 120) {
					f = focus(s)[role];
				}
			}
			if (f != null) {
				npc.getLookControl().setLookAt(f.getX() + 0.5, f.getY() + 0.5, f.getZ() + 0.5);
				if (role != 1 && npc.getRandom().nextInt(2) == 0) {
					npc.swingArm();
				}
			}
		}
	}

	static boolean isAlly(KingdomNpc npc) {
		String r = npc.role();
		return r.equals("sword") || r.equals("archer") || r.equals("mage");
	}

	/**
	 * Talking to one of his allies: sneaking sends the guild home to the nearest guild hall (user, 2026-12-14), they
	 * come again at the next blow of the horn; without sneaking he only answers.
	 */
	static void talk(ServerPlayer player, KingdomNpc npc) {
		String who = NAMES[List.of(ROLES).indexOf(npc.role())];
		if (!player.getUUID().equals(npc.lord())) {
			People.say(player, who, "I only serve my own lord.");
			return;
		}
		if (!player.isShiftKeyDown()) {
			People.say(player, who, npc.post() != 0 ? "Training hard, my lord. Blow the horn and we come."
					: "At your side, my lord. Sneak and talk to us to send us back to the guild hall.");
			return;
		}
		dismiss(player);
		Settlement hall = nearestHall(player);
		People.say(player, who, hall == null ? "As you wish, my lord. Blow the horn when you need us again."
				: "Back to the guild hall of " + hall.name() + ", my lord. Blow the horn when you need us.");
	}

	/** The lord's allies go home to the guild hall nearest him and train there until the horn calls them again. */
	static void dismiss(ServerPlayer player) {
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && isAlly(e) && e.post() == 0)) {
				sendHome(player, npc);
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
		Settlement here = kingdomAt(player);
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
				ally.clearPost(); // from the training ground to his lord
				ally.teleportTo(ox, player.getY(), oz);
				ally.setTier(unlocked(player) >= 4 + i ? 1 : 0);
			}
			here.sendParticles(ParticleTypes.CLOUD, ox, player.getY() + 1, oz, 12, 0.3, 0.6, 0.3, 0.02);
			CALM.put(ally.getUUID(), CALM_TO_MOUNT); // outside the kingdoms they come riding (see ride)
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

	/** One ally goes back to the guild hall nearest the lord (he comes again when called). */
	static void dismiss(ServerPlayer player, String role) {
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			for (KingdomNpc npc : level.getEntities(KingdomNpc.TYPE, e -> e.isAlive() && player.getUUID().equals(e.lord()) && e.role().equals(role)
					&& e.post() == 0)) {
				sendHome(player, npc);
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
