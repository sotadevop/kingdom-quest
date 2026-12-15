package io.github.sotadevop.kingdomquest.kingdom;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The lord's pets (user, 2026-12-13): the Pets add-on (the kennel) unlocks kinds, the Pet Keeper there lets him adopt
 * one of each, and every pet either stays at home in the kennel or follows him, MMO style, wherever he goes (other
 * dimensions too). A pet that dies comes back after {@link #RESPAWN} ticks, with its name, look and armour; the HUD
 * shows it greyed out and filling up again until then. What a pet does is vanilla: a dog fights, a cat scares
 * creepers, an allay fetches.
 *
 * <p>Kept in the settlement's names: "petmode|kind" (follow or home; there iff adopted), "petuuid|kind" (the one
 * living copy; any other copy that loads is removed, so a pet left in an unloaded chunk never doubles), "petdied|kind"
 * (game time of its death) and "petsnap|kind" (its saved data, to bring it back as it was).
 */
final class Pets {
	/** A kind of pet: its entity, the Pets level that unlocks it, and its first name. */
	record Kind(String type, int level, String name) {
		/** Vanilla tames these and they follow and sit by themselves. */
		boolean tame() {
			return this.type.equals("wolf") || this.type.equals("cat");
		}

		boolean armour() {
			return this.type.equals("wolf") || this.type.equals("horse");
		}
	}

	// Parrots are not tamed: a tame parrot jumps on the shoulder and is gone from the world while it sits there, which
	// would count as lost. Foxes sleep the day through and won't follow.
	static final List<Kind> KINDS = List.of(new Kind("wolf", 1, "Rex"), new Kind("cat", 1, "Luna"), new Kind("parrot", 2, "Kiwi"),
			new Kind("rabbit", 2, "Hops"), new Kind("frog", 2, "Fritz"), new Kind("bee", 3, "Bumble"), new Kind("allay", 3, "Pip"),
			new Kind("horse", 3, "Rolli"));
	/** A fallen pet is back after a minute. */
	static final int RESPAWN = 60 * 20;
	static final String FOLLOW = "follow";
	static final String HOME = "home";
	private static final String MODE = "petmode|";
	private static final String ID = "petuuid|";
	private static final String DIED = "petdied|";
	private static final String SNAP = "petsnap|";
	/** Saved data that is about the moment, not the pet: left out of the copy that brings it back. */
	private static final String[] MOMENT = {"Pos", "Motion", "Rotation", "UUID", "Health", "FallDistance", "fall_distance", "Fire", "Air", "OnGround",
			"HurtTime", "HurtByTimestamp", "DeathTime", "AbsorptionAmount", "Brain", "active_effects", "PortalCooldown", "Leash", "leash",
			"InLove", "LoveCause", "Inventory", "HivePos", "hive_pos", "flower_pos", "FlowerPos", "listener", "vibration_listener", "sleeping_pos"};
	private static final Item[] HORSE_ARMOUR = armours("netherite_horse_armor", "diamond_horse_armor", "golden_horse_armor", "iron_horse_armor",
			"copper_horse_armor", "leather_horse_armor");

	/** Since when a pet that should be out wasn't found (a short grace while chunks load). */
	private static final Map<String, Long> MISSING = new HashMap<>();
	/** When each pet's saved copy was last refreshed. */
	private static final Map<String, Long> SNAPPED = new HashMap<>();
	/** Owners who had something on their pet HUD last time (they get one empty update when it goes). */
	private static final java.util.Set<UUID> HUD_SHOWN = new java.util.HashSet<>();

	private Pets() {
	}

	private static Item[] armours(String... ids) {
		List<Item> out = new ArrayList<>();
		for (String id : ids) {
			Item it = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id));
			if (it != null && it != Items.AIR) {
				out.add(it);
			}
		}
		return out.toArray(Item[]::new);
	}

	static Kind kind(String type) {
		for (Kind k : KINDS) {
			if (k.type().equals(type)) {
				return k;
			}
		}
		return null;
	}

	static String tag(Settlement s, String type) {
		return "pet|" + s.id() + "|" + type;
	}

	static boolean adopted(Settlement s, String type) {
		return s.names().containsKey(MODE + type);
	}

	static String mode(Settlement s, String type) {
		return s.names().getOrDefault(MODE + type, HOME);
	}

	static String name(Settlement s, Kind k) {
		return s.names().getOrDefault("pet_" + k.type(), k.name());
	}

	private static long died(Settlement s, String type) {
		try {
			return Long.parseLong(s.names().getOrDefault(DIED + type, "-1"));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static UUID id(Settlement s, String type) {
		String v = s.names().get(ID + type);
		try {
			return v == null ? null : UUID.fromString(v);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static Settlement fresh(MinecraftServer server, Settlement s) {
		Settlement f = Settlements.byHeart(server, s.heart());
		return f == null ? s : f;
	}

	private static Settlement byId(MinecraftServer server, String id) {
		for (Settlement s : Settlements.all(server)) {
			if (s.id().toString().equals(id)) {
				return s;
			}
		}
		return null;
	}

	/** The living pet, wherever it is loaded, or null. */
	static Entity find(MinecraftServer server, Settlement s, String type) {
		UUID id = id(s, type);
		if (id == null) {
			return null;
		}
		for (ServerLevel level : server.getAllLevels()) {
			Entity e = level.getEntity(id);
			if (e != null && e.isAlive()) {
				return e;
			}
		}
		return null;
	}

	// ---- registration ----

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(PetHudPayload.TYPE, PetHudPayload.CODEC);
		ServerTickEvents.END_SERVER_TICK.register(Pets::tick);
		// a pet keeps its armour and saddle when it falls: they come back with it instead of lying on the ground
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			String role = People.role(entity);
			if (role.startsWith("pet|") && entity.level() instanceof ServerLevel level) {
				Settlement s = byId(level.getServer(), role.split("\\|")[1]);
				String type = role.substring(role.lastIndexOf('|') + 1);
				if (s != null && entity.getUUID().equals(id(s, type))) {
					Settlements.putState(level.getServer(), s.withName(SNAP + type, encode(save(entity))));
					entity.setItemSlot(EquipmentSlot.BODY, ItemStack.EMPTY);
					entity.setItemSlot(EquipmentSlot.SADDLE, ItemStack.EMPTY);
				}
			}
			return true;
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			String role = People.role(entity);
			if (role.startsWith("pet|") && entity.level() instanceof ServerLevel level) {
				Settlement s = byId(level.getServer(), role.split("\\|")[1]);
				String type = role.substring(role.lastIndexOf('|') + 1);
				if (s != null && entity.getUUID().equals(id(s, type))) {
					Settlement f = fresh(level.getServer(), s);
					Settlements.putState(level.getServer(), f.withName(DIED + type, Long.toString(level.getServer().overworld().getGameTime())));
				}
			}
		});
		// one living copy of each pet: an older copy that loads somewhere is taken away; pets from before adoption
		// (the kennel gave them by itself) are adopted as they are
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			String role = People.role(entity);
			if (!role.startsWith("pet|")) {
				return;
			}
			String[] p = role.split("\\|");
			Settlement s = p.length == 3 ? byId(level.getServer(), p[1]) : null;
			if (s == null || kind(p[2]) == null) {
				entity.discard();
				return;
			}
			UUID id = id(s, p[2]);
			if (id == null) {
				Settlement f = s.withName(ID + p[2], entity.getUUID().toString());
				if (!adopted(f, p[2])) {
					f = f.withName(MODE + p[2], HOME);
				}
				Settlements.putState(level.getServer(), f);
			} else if (!id.equals(entity.getUUID())) {
				entity.discard();
			}
		});
	}

	// ---- saved copies ----

	private static CompoundTag save(Entity e) {
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, e.registryAccess());
		e.saveWithoutId(out);
		CompoundTag tag = out.buildResult();
		for (String k : MOMENT) {
			tag.remove(k);
		}
		return tag;
	}

	private static String encode(CompoundTag tag) {
		try {
			ByteArrayOutputStream b = new ByteArrayOutputStream();
			NbtIo.writeCompressed(tag, b);
			return Base64.getEncoder().encodeToString(b.toByteArray());
		} catch (IOException e) {
			return "";
		}
	}

	private static CompoundTag decode(String s) {
		if (s == null || s.isEmpty()) {
			return null;
		}
		try {
			return NbtIo.readCompressed(new ByteArrayInputStream(Base64.getDecoder().decode(s)), NbtAccounter.unlimitedHeap());
		} catch (IOException | IllegalArgumentException e) {
			return null;
		}
	}

	/** Refreshes the pet's saved copy now and then (its look, name tag, armour, collar). */
	private static void snapshot(MinecraftServer server, Settlement s, String type, Entity e, boolean now) {
		String key = s.id() + "|" + type;
		long t = server.overworld().getGameTime();
		if (!now && t - SNAPPED.getOrDefault(key, Long.MIN_VALUE / 2) < 1200) {
			return;
		}
		SNAPPED.put(key, t);
		String data = encode(save(e));
		Settlement f = fresh(server, s);
		if (!data.isEmpty() && !data.equals(f.names().get(SNAP + type))) {
			Settlements.putState(server, f.withName(SNAP + type, data));
		}
	}

	// ---- bringing a pet into the world ----

	/** Which castle's kennel a pet lives at: the one nearest the lord when he last sent it home (user, 2026-12-14). */
	static final String HOME_AT = "pethome|";

	/** The settlement whose kennel is the pet's home: the one it was last sent to, else where it was adopted. */
	private static Settlement kennelOf(ServerLevel level, Settlement s, String type) {
		String id = s.names().get(HOME_AT + type);
		if (id != null) {
			for (Settlement o : Settlements.all(level.getServer())) {
				if (o.id().toString().equals(id) && o.level(Progression.KENNEL) >= 1) {
					return o;
				}
			}
		}
		return s;
	}

	/** The kennel nearest the lord, or null when no castle of his has one. */
	private static Settlement nearestKennel(ServerPlayer player) {
		Settlement best = null;
		for (Settlement o : Settlements.all(player.level().getServer())) {
			if (o.owner().equals(player.getUUID()) && o.level(Progression.KENNEL) >= 1
					&& (best == null || player.distanceToSqr(Vec3.atCenterOf(o.heart())) < player.distanceToSqr(Vec3.atCenterOf(best.heart())))) {
				best = o;
			}
		}
		return best;
	}

	/** The pet's place at home: inside the kennel, each kind on its own spot. */
	static BlockPos homeSpot(ServerLevel level, Settlement owner, String type) {
		Settlement s = kennelOf(level, owner, type);
		int i = Math.max(0, KINDS.indexOf(kind(type)));
		BlockPos spot = io.github.sotadevop.kingdomquest.building.Layout.at(s.heart(), Rotation.values()[s.rotation()], Progression.KENNEL,
				50 + i % 3 * 2, Settlements.liftAt(s, Progression.KENNEL, 50 + i % 3 * 2, 16 + i / 3 * 2), 16 + i / 3 * 2);
		if (level.isLoaded(spot)) {
			BlockPos floor = Workers.floorNear(level, spot);
			if (floor != null) {
				return floor;
			}
		}
		return spot;
	}

	/** A free place beside {@code at} where the pet can stand (or fly), or {@code at} itself. */
	private static Vec3 beside(ServerLevel level, BlockPos at) {
		for (int r = 1; r <= 3; r++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
						continue;
					}
					for (int dy : new int[] {0, 1, -1}) {
						BlockPos feet = at.offset(dx, dy, dz);
						if (level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
								&& level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
								&& !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()
								&& level.getFluidState(feet).isEmpty()) {
							return Vec3.atBottomCenterOf(feet);
						}
					}
				}
			}
		}
		return Vec3.atBottomCenterOf(at);
	}

	/**
	 * Brings the pet into {@code level} at {@code at}: as it was saved, or new from the kennel. It becomes the one
	 * living copy. Returns the pet or null.
	 */
	private static Entity spawn(MinecraftServer server, Settlement s, Kind k, ServerLevel level, Vec3 at, ServerPlayer owner) {
		EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(k.type()));
		Entity e = type.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (!(e instanceof Mob mob)) {
			return null;
		}
		CompoundTag saved = decode(s.names().get(SNAP + k.type()));
		if (saved != null) {
			mob.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
			mob.setUUID(UUID.randomUUID()); // never the uuid of an old copy
		} else if (owner != null) {
			if (mob instanceof TamableAnimal t && k.tame()) {
				t.tame(owner);
			} else if (mob instanceof AbstractHorse h) {
				h.tameWithName(owner);
				h.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
			}
		}
		mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); // what an allay held fell where it died
		mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
		mob.setHealth(mob.getMaxHealth());
		mob.setCustomName(Component.literal(name(s, k)));
		mob.setPersistenceRequired();
		mob.setAttached(People.ROLE, tag(s, k.type()));
		mob.snapTo(at.x, at.y, at.z, level.getRandom().nextFloat() * 360, 0);
		Settlement f = fresh(server, s).withName(ID + k.type(), mob.getUUID().toString()).withName(DIED + k.type(), null);
		Settlements.putState(server, f); // before it is added: the load check knows it as the one copy
		level.addFreshEntity(mob);
		level.sendParticles(ParticleTypes.HEART, at.x, at.y + 0.8, at.z, 5, 0.3, 0.3, 0.3, 0);
		sit(mob, HOME.equals(mode(f, k.type())));
		if (saved == null) {
			snapshot(server, f, k.type(), mob, true);
		}
		return mob;
	}

	private static void sit(Entity e, boolean home) {
		if (e instanceof TamableAnimal t && t.isTame()) {
			t.setOrderedToSit(home);
			t.setInSittingPose(home);
		}
	}

	/** Takes the pet away from where it is (saved first): it comes back elsewhere. */
	private static void lift(MinecraftServer server, Settlement s, String type, Entity e) {
		snapshot(server, s, type, e, true);
		if (e.level() instanceof ServerLevel l) {
			l.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 0.5, e.getZ(), 8, 0.3, 0.3, 0.3, 0.02);
		}
		e.discard();
	}

	/** Puts the pet beside its lord: moved if it is in his world, brought over from another one. */
	private static void bring(MinecraftServer server, Settlement s, Kind k, Entity e, ServerPlayer owner) {
		ServerLevel level = (ServerLevel) owner.level();
		Vec3 at = beside(level, owner.blockPosition());
		if (e != null && e.level() == level) {
			if (e instanceof Mob m) {
				m.getNavigation().stop();
			}
			e.teleportTo(at.x, at.y, at.z);
			level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.5, at.z, 6, 0.3, 0.3, 0.3, 0.02);
			return;
		}
		if (e != null) {
			lift(server, s, k.type(), e);
		}
		spawn(server, fresh(server, s), k, level, at, owner);
	}

	// ---- the lord's orders ----

	/** The Pet Keeper's and the Animals tab's actions: "adopt", "call", "home", "armour" for a kind. */
	static void act(ServerPlayer player, Settlement s, String op, String type) {
		MinecraftServer server = player.level().getServer();
		Kind k = kind(type);
		if (k == null || !player.getUUID().equals(s.owner())) {
			return;
		}
		switch (op) {
			case "adopt" -> {
				if (adopted(s, type) || s.level(Progression.KENNEL) < k.level()) {
					return;
				}
				Settlement f = s.withName(MODE + type, FOLLOW).withName(SNAP + type, null).withName(ID + type, null);
				Settlements.putState(server, f);
				Entity e = spawn(server, f, k, (ServerLevel) player.level(), beside((ServerLevel) player.level(), player.blockPosition()), player);
				Settlements.notice(player, Component.translatable("kingdomquest.pet.adopted_title"),
						Component.translatable("kingdomquest.pet.adopted", e == null ? name(f, k) : e.getCustomName()));
			}
			case "call" -> {
				if (!adopted(s, type)) {
					return;
				}
				Settlement f = s.withName(MODE + type, FOLLOW);
				Settlements.putState(server, f);
				if (died(f, type) >= 0) {
					return; // it comes to him once it is back
				}
				bring(server, f, k, find(server, f, type), player);
				MISSING.remove(f.id() + "|" + type);
			}
			case "home" -> {
				if (!adopted(s, type)) {
					return;
				}
				Settlement f = s.withName(MODE + type, HOME);
				Settlement kennel = nearestKennel(player);
				if (kennel != null) {
					f = f.withName(HOME_AT + type, kennel.id().toString()); // home is the kennel nearest him now
				}
				Settlements.putState(server, f);
				Entity e = find(server, f, type);
				ServerLevel home = server.overworld();
				if (e != null && e.level() == home && home.isPositionEntityTicking(homeSpot(home, f, type))) {
					BlockPos spot = homeSpot(home, f, type);
					e.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
					sit(e, true);
				} else if (e != null) {
					// home is far: it goes there and waits until the kennel is near again
					lift(server, f, type, e);
				}
			}
			case "armour" -> armour(player, s, k);
			default -> {
			}
		}
	}

	/**
	 * Armour: the best armour the lord carries for this pet goes on (the old one back to him); with none on him, the
	 * pet's armour comes off. It keeps the armour when it falls.
	 */
	private static void armour(ServerPlayer player, Settlement s, Kind k) {
		MinecraftServer server = player.level().getServer();
		Entity e = find(server, s, k.type());
		if (!(e instanceof Mob m) || !k.armour()) {
			Settlements.notice(player, Component.translatable("kingdomquest.pet.armour_title"), Component.translatable("kingdomquest.pet.call_first"));
			return;
		}
		Item[] fits = k.type().equals("wolf") ? new Item[] {Items.WOLF_ARMOR} : HORSE_ARMOUR;
		ItemStack worn = m.getItemBySlot(EquipmentSlot.BODY);
		var inv = player.getInventory();
		for (Item it : fits) {
			if (worn.is(it)) {
				break; // nothing better on him than what it wears
			}
			for (int i = 0; i < inv.getContainerSize(); i++) {
				ItemStack st = inv.getItem(i);
				if (st.is(it)) {
					ItemStack one = st.split(1);
					m.setItemSlot(EquipmentSlot.BODY, one);
					if (!worn.isEmpty()) {
						giveBack(player, worn);
					}
					snapshot(server, s, k.type(), m, true);
					Settlements.notice(player, Component.translatable("kingdomquest.pet.armour_title"),
							Component.translatable("kingdomquest.pet.armour_on", m.getCustomName(), one.getHoverName()));
					return;
				}
			}
		}
		if (!worn.isEmpty()) {
			m.setItemSlot(EquipmentSlot.BODY, ItemStack.EMPTY);
			giveBack(player, worn);
			snapshot(server, s, k.type(), m, true);
			Settlements.notice(player, Component.translatable("kingdomquest.pet.armour_title"),
					Component.translatable("kingdomquest.pet.armour_off", m.getCustomName()));
		} else {
			Settlements.notice(player, Component.translatable("kingdomquest.pet.armour_title"),
					Component.translatable(k.type().equals("wolf") ? "kingdomquest.pet.no_wolf_armour" : "kingdomquest.pet.no_horse_armour"));
		}
	}

	private static void giveBack(ServerPlayer player, ItemStack st) {
		if (!player.addItem(st)) {
			player.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), st));
		}
	}

	/** The look picker on a pet (it may be in another dimension). */
	static void look(ServerPlayer player, Settlement s, String type, String part, int choice) {
		Entity e = player.getUUID().equals(s.owner()) ? find(player.level().getServer(), s, type) : null;
		AnimalLooks.Part p = e == null ? null : AnimalLooks.part(e, part);
		if (p != null && AnimalLooks.apply(e, p, choice)) {
			snapshot(player.level().getServer(), s, type, e, true);
		}
	}

	/** Teleports the lord to his pet. */
	static void visit(ServerPlayer player, Settlement s, String type) {
		Entity e = player.getUUID().equals(s.owner()) ? find(player.level().getServer(), s, type) : null;
		if (e != null && e.level() == player.level().getServer().overworld()) {
			KingdomMap.goNear(player, e.blockPosition());
		} else if (e != null && e.level() == player.level()) {
			player.teleportTo(e.getX(), e.getY(), e.getZ());
		}
	}

	// ---- every half second ----

	private static void tick(MinecraftServer server) {
		if (server.getTickCount() % 10 != 0) {
			return;
		}
		long now = server.overworld().getGameTime();
		Map<UUID, JsonArray> hud = new HashMap<>();
		for (Settlement s0 : Settlements.all(server)) {
			for (Kind k : KINDS) {
				try {
					tickPet(server, s0, k, now, hud);
				} catch (RuntimeException ex) {
					// one pet's trouble never stops the server's tick; it is tried again next time
					io.github.sotadevop.kingdomquest.KingdomQuest.LOG.warn("Pet {} of {}: {}", k.type(), s0.name(), ex.toString());
				}
			}
		}
		sendHud(server, hud);
	}

	private static void tickPet(MinecraftServer server, Settlement s0, Kind k, long now, Map<UUID, JsonArray> hud) {
		{
			{
				Settlement s = fresh(server, s0);
				if (!adopted(s, k.type())) {
					return;
				}
				ServerPlayer owner = server.getPlayerList().getPlayer(s.owner());
				boolean out = FOLLOW.equals(mode(s, k.type()));
				boolean ownerReady = owner != null && owner.isAlive() && !owner.isSpectator();
				long died = died(s, k.type());
				Entity e = died >= 0 ? null : find(server, s, k.type());
				if (out && owner != null) {
					JsonObject h = new JsonObject();
					h.addProperty("type", k.type());
					h.addProperty("name", name(s, k));
					h.addProperty("dead", died >= 0);
					h.addProperty("back", died >= 0 ? Math.min(1f, (now - died) / (float) RESPAWN) : 1f);
					h.addProperty("health", e instanceof LivingEntity le ? le.getHealth() / Math.max(1f, le.getMaxHealth()) : 1f);
					hud.computeIfAbsent(owner.getUUID(), u -> new JsonArray()).add(h);
				}
				String key = s.id() + "|" + k.type();
				if (died >= 0) {
					if (now - died < RESPAWN) {
						return;
					}
					if (out && ownerReady) {
						ServerLevel l = (ServerLevel) owner.level();
						spawn(server, s, k, l, beside(l, owner.blockPosition()), owner);
					} else if (!out && server.overworld().isPositionEntityTicking(homeSpot(server.overworld(), s, k.type()))) {
						spawn(server, s, k, server.overworld(), Vec3.atBottomCenterOf(homeSpot(server.overworld(), s, k.type())), owner);
					}
					return;
				}
				if (e == null) {
					long since = MISSING.computeIfAbsent(key, x -> now);
					if (now - since < 100) {
						return; // chunks around him may still be loading
					}
					ServerLevel home = server.overworld();
					if (out && ownerReady) {
						spawn(server, s, k, (ServerLevel) owner.level(), beside((ServerLevel) owner.level(), owner.blockPosition()), owner);
						MISSING.remove(key);
					} else if (!out && home.isPositionEntityTicking(homeSpot(home, s, k.type()))) {
						spawn(server, s, k, home, Vec3.atBottomCenterOf(homeSpot(home, s, k.type())), owner);
						MISSING.remove(key);
					}
					return;
				}
				MISSING.remove(key);
				if (out && ownerReady) {
					follow(server, s, k, e, owner);
				} else if (!out) {
					stayHome(server, s, k, e);
				}
				snapshot(server, s, k.type(), e, false);
			}
		}
	}

	private static void sendHud(MinecraftServer server, Map<UUID, JsonArray> hud) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			JsonArray list = hud.get(p.getUUID());
			if (list != null) {
				ServerPlayNetworking.send(p, new PetHudPayload(list.toString()));
				HUD_SHOWN.add(p.getUUID());
			} else if (HUD_SHOWN.remove(p.getUUID())) {
				ServerPlayNetworking.send(p, new PetHudPayload("[]"));
			}
		}
	}

	/** Keeps up with the lord: vanilla does it for dogs and cats, the others are walked (or flown) after him. */
	private static void follow(MinecraftServer server, Settlement s, Kind k, Entity e, ServerPlayer owner) {
		if (e.level() != owner.level() || e.distanceToSqr(owner) > 24 * 24) {
			if (owner.getVehicle() != e) {
				bring(server, s, k, e, owner);
			}
			return;
		}
		sit(e, false);
		if (!k.tame() && e instanceof TamableAnimal t && t.isTame()) {
			t.setTame(false, true); // a tame parrot (from the old kennel) would hop on his shoulder and be gone from the world
		}
		if (k.tame() || !(e instanceof Mob m) || owner.getVehicle() == e || e.distanceToSqr(owner) < 4 * 4) {
			if (e instanceof net.minecraft.world.entity.animal.allay.Allay a) {
				a.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, owner.getUUID());
			}
			return;
		}
		m.getNavigation().moveTo(owner, 1.25);
		m.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(owner, 1.25f, 2));
	}

	/** At home: dogs and cats sit on their spot, the others stay close to it. */
	private static void stayHome(MinecraftServer server, Settlement s, Kind k, Entity e) {
		ServerLevel home = server.overworld();
		if (e.level() != home) {
			lift(server, s, k.type(), e); // left in another world: it comes back at the kennel
			return;
		}
		BlockPos spot = homeSpot(home, s, k.type());
		if (!home.isPositionEntityTicking(spot)) {
			return;
		}
		double d = e.distanceToSqr(Vec3.atBottomCenterOf(spot));
		if (d > 20 * 20) {
			e.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
		} else if (d > 6 * 6 && e instanceof Mob m && !k.tame()) {
			m.getNavigation().moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 1.0);
		}
		if (e instanceof net.minecraft.world.entity.animal.allay.Allay a) {
			a.getBrain().eraseMemory(MemoryModuleType.LIKED_PLAYER);
		}
		sit(e, true);
	}

	// ---- the lists ----

	/**
	 * The pets for the Animals tab: every adopted pet (alive or not), and with {@code keeper} also the kinds he can
	 * adopt now and those a later Pets level brings.
	 */
	static JsonArray list(MinecraftServer server, Settlement s, boolean keeper) {
		JsonArray out = new JsonArray();
		long now = server.overworld().getGameTime();
		for (Kind k : KINDS) {
			boolean own = adopted(s, k.type());
			if (!own && !keeper) {
				continue;
			}
			JsonObject o = new JsonObject();
			o.addProperty("type", k.type());
			o.addProperty("name", own ? name(s, k) : "");
			o.addProperty("adopted", own);
			o.addProperty("level", k.level());
			o.addProperty("open", s.level(Progression.KENNEL) >= k.level());
			o.addProperty("mode", mode(s, k.type()));
			o.addProperty("armour", k.armour());
			long died = died(s, k.type());
			o.addProperty("left", died < 0 ? 0 : Math.max(0, (int) ((died + RESPAWN - now) / 20)));
			Entity e = own && died < 0 ? find(server, s, k.type()) : null;
			o.addProperty("here", e != null);
			if (e != null) {
				o.addProperty("x", e.getBlockX());
				o.addProperty("y", e.getBlockY());
				o.addProperty("z", e.getBlockZ());
				o.addProperty("dim", e.level().dimension().identifier().getPath());
				JsonArray looks = new JsonArray();
				for (AnimalLooks.Part part : AnimalLooks.parts(e)) {
					JsonObject l = new JsonObject();
					l.addProperty("part", part.id());
					l.addProperty("now", part.index(e));
					looks.add(l);
				}
				o.add("looks", looks);
			}
			out.add(o);
		}
		return out;
	}
}
