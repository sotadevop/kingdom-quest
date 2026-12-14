package io.github.sotadevop.kingdomquest.kingdom;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.sotadevop.kingdomquest.npc.KingdomNpc;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The realm: all of a lord's settlements under one empire name, the villages he knows and the roads between
 * them, plus a register of one settlement's buildings, people and animals. Names live in the settlements'
 * {@code names} map: "empire" (on each settlement), "village|x,z" (villages found from that settlement),
 * "link|target" (roads, see {@link RoadLink}), "vassal|x,z" (villages sworn in the Fealty Ceremony, see {@link Fealty}).
 */
final class Realm {
	private Realm() {
	}

	private static List<Settlement> owned(MinecraftServer server, UUID owner) {
		return Settlements.all(server).stream().filter(o -> o.owner().equals(owner)).toList();
	}

	static String empire(MinecraftServer server, ServerPlayer player) {
		for (Settlement o : owned(server, player.getUUID())) {
			String e = o.names().get("empire");
			if (e != null) {
				return e;
			}
		}
		return player.getName().getString() + "'s Realm";
	}

	/** Land shown around each place on the realm map, and the largest piece one layer covers at full detail. */
	private static final int LAND_AROUND = 384;
	/** Blocks of land drawn one by one around the castle's walls and buildings. */
	private static final int PLAN_AROUND = 64;
	private static final int LAND_MAX = 1280;

	/** Who shows the realm, and so which parts of it (user, 2026-12-13): see RealmScreen. */
	static final String ARCHITECT = "architect";
	static final String STEWARD = "steward";
	static final String ITEM = "item";
	/** The Pet Keeper: only the animals, on the pets, with the kinds to adopt. */
	static final String KEEPER = "keeper";

	static void send(ServerPlayer player, Settlement here) {
		send(player, here, ITEM);
	}

	static void send(ServerPlayer player, Settlement here, String mode) {
		MinecraftServer server = player.level().getServer();
		ServerLevel level = server.overworld();
		JsonObject j = new JsonObject();
		j.addProperty("mode", List.of(ARCHITECT, STEWARD, ITEM, KEEPER).contains(mode) ? mode : ITEM);
		j.addProperty("empire", empire(server, player));
		j.addProperty("here", here.id().toString());
		j.addProperty("lord", player.getUUID().equals(here.owner())); // only the lord changes how his people look
		j.addProperty("solo", server.isSingleplayer()); // own skins from the skins folder: single player only
		j.addProperty("globe", true); // travel on the map needs no globe any more (user, 2026-11-25: teleport to the villages)
		j.addProperty("hx", here.heart().getX());
		j.addProperty("hy", here.heart().getY());
		j.addProperty("hz", here.heart().getZ());
		j.addProperty("px", (int) player.getX());
		j.addProperty("pz", (int) player.getZ());
		JsonArray settlements = new JsonArray();
		JsonArray villages = new JsonArray();
		JsonArray links = new JsonArray();
		for (Settlement o : owned(server, player.getUUID())) {
			JsonObject e = new JsonObject();
			e.addProperty("id", o.id().toString());
			e.addProperty("name", o.name());
			e.addProperty("x", o.heart().getX());
			e.addProperty("z", o.heart().getZ());
			e.addProperty("color", o.color());
			e.addProperty("level", o.level(Settlement.MAIN));
			settlements.add(e);
			for (Map.Entry<String, String> n : o.names().entrySet()) {
				if (n.getKey().startsWith("village|")) {
					String[] p = n.getKey().substring(8).split(",");
					JsonObject v = new JsonObject();
					v.addProperty("key", "v:" + p[0] + "," + p[1]);
					v.addProperty("name", n.getValue());
					v.addProperty("x", Integer.parseInt(p[0]));
					v.addProperty("z", Integer.parseInt(p[1]));
					String vassal = o.names().get(Fealty.VASSAL + p[0] + "," + p[1]);
					if (vassal != null) { // sworn to this settlement in the Fealty Ceremony
						v.addProperty("liege", o.name());
						v.addProperty("color", o.color());
						v.addProperty("day", Fealty.daySworn(vassal));
						v.addProperty("villagers", Fealty.villagers(vassal));
					}
					villages.add(v);
				} else if (n.getKey().startsWith(RoadLink.PREFIX)) {
					JsonObject l = new JsonObject();
					l.addProperty("from", o.id().toString());
					l.addProperty("to", n.getKey().substring(RoadLink.PREFIX.length()));
					String[] p = n.getValue().split(",");
					l.addProperty("x", Integer.parseInt(p[0]));
					l.addProperty("z", Integer.parseInt(p[2]));
					JsonArray path = new JsonArray();
					for (int[] q : RoadLink.course(o, n.getKey().substring(RoadLink.PREFIX.length()),
							new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])))) {
						path.add(q[0]);
						path.add(q[1]);
					}
					l.add("path", path);
					links.add(l);
				}
			}
		}
		j.add("settlements", settlements);
		j.add("villages", villages);
		j.add("links", links);
		// the land under it all: everything the realm reaches, with room around it
		int minX = Math.min(here.heart().getX(), (int) player.getX());
		int maxX = Math.max(here.heart().getX(), (int) player.getX());
		int minZ = Math.min(here.heart().getZ(), (int) player.getZ());
		int maxZ = Math.max(here.heart().getZ(), (int) player.getZ());
		for (JsonArray list : List.of(settlements, villages, links)) {
			for (com.google.gson.JsonElement e : list) {
				int x = e.getAsJsonObject().get("x").getAsInt();
				int z = e.getAsJsonObject().get("z").getAsInt();
				minX = Math.min(minX, x);
				maxX = Math.max(maxX, x);
				minZ = Math.min(minZ, z);
				maxZ = Math.max(maxZ, z);
			}
		}
		WorldMap.refresh(level, here.heart(), 7);
		// the land only around each place (user, 2026-12-14: castles can lie very far apart): one piece per group of
		// places close together, the rest of the realm stays dark with the roads drawn over it
		List<int[]> boxes = new ArrayList<>();
		List<int[]> spots = new ArrayList<>();
		spots.add(new int[] {(int) player.getX(), (int) player.getZ()});
		for (JsonArray list : List.of(settlements, villages)) {
			for (com.google.gson.JsonElement e : list) {
				spots.add(new int[] {e.getAsJsonObject().get("x").getAsInt(), e.getAsJsonObject().get("z").getAsInt()});
			}
		}
		for (int[] p : spots) {
			boxes.add(new int[] {p[0] - LAND_AROUND, p[1] - LAND_AROUND, p[0] + LAND_AROUND, p[1] + LAND_AROUND});
		}
		for (boolean merged = true; merged; ) { // boxes that overlap become one, while it stays at full detail
			merged = false;
			for (int i = 0; i < boxes.size() && !merged; i++) {
				for (int k = i + 1; k < boxes.size() && !merged; k++) {
					int[] p = boxes.get(i), q = boxes.get(k);
					int[] u = {Math.min(p[0], q[0]), Math.min(p[1], q[1]), Math.max(p[2], q[2]), Math.max(p[3], q[3])};
					boolean overlap = p[0] <= q[2] && q[0] <= p[2] && p[1] <= q[3] && q[1] <= p[3];
					if (overlap && Math.max(u[2] - u[0], u[3] - u[1]) <= LAND_MAX) {
						boxes.set(i, u);
						boxes.remove(k);
						merged = true;
					}
				}
			}
		}
		JsonArray lands = new JsonArray();
		for (int[] b : boxes) {
			lands.add(WorldMap.layer(server, b[0], b[1], b[2], b[3], true));
		}
		j.add("lands", lands);
		// buildings of this settlement
		JsonArray buildings = new JsonArray();
		String last = here.names().getOrDefault("last_built", "");
		for (String track : Progression.ORDER) {
			Progression.Step step = Progression.current(here, track);
			int[] b = Landmarks.bounds(here, track);
			if (step == null || b == null || Progression.POSTERN.equals(track) || Progression.TRAM.equals(track)) {
				continue; // spread around the town: they show on the plan itself
			}
			// the building's own plot, not the box around everything its templates touch (user, 2026-11-25: the side gates'
			// and the citadel's areas covered half the town)
			// the walls and roof the building plan records (user, 2026-12-14: the brewery's and the jail's borders stood a
			// block out, around their steps and yards); the plot for yards and fields
			int[] plot = io.github.sotadevop.kingdomquest.building.Layout.outline(here.style(), step.building());
			if (plot == null) {
				plot = Settlement.MAIN.equals(track) ? io.github.sotadevop.kingdomquest.building.Layout.keep()
						: io.github.sotadevop.kingdomquest.building.Layout.plot(track);
			}
			if (plot != null && !Progression.DOCK.equals(track)) {
				net.minecraft.world.level.block.Rotation r = net.minecraft.world.level.block.Rotation.values()[here.rotation()];
				BlockPos a = here.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, plot[0], 0, plot[1]));
				BlockPos c = here.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, plot[2], 0, plot[3]));
				BlockPos shift = Settlements.outpostShift(here, track);
				b = new int[] {Math.min(a.getX(), c.getX()) + shift.getX(), Math.min(a.getZ(), c.getZ()) + shift.getZ(), Math.max(a.getX(), c.getX()) + shift.getX(),
						Math.max(a.getZ(), c.getZ()) + shift.getZ()};
			}
			JsonObject e = new JsonObject();
			e.addProperty("track", track);
			e.addProperty("title", step.titleKey());
			e.addProperty("level", step.level());
			e.addProperty("x0", b[0]);
			e.addProperty("z0", b[1]);
			e.addProperty("x1", b[2]);
			e.addProperty("z1", b[3]);
			e.addProperty("last", track.equals(last));
			e.addProperty("area", !Settlements.LIFTED.contains(track) && !Progression.LAIR.equals(track) && !Progression.DOCK.equals(track));
			buildings.add(e);
		}
		j.add("buildings", buildings);
		int bx0 = here.heart().getX() - 40;
		int bx1 = here.heart().getX() + 40;
		int bz0 = here.heart().getZ() - 40;
		int bz1 = here.heart().getZ() + 40;
		for (com.google.gson.JsonElement e : buildings) {
			JsonObject b = e.getAsJsonObject();
			String tr = b.get("track").getAsString();
			if (tr.equals(Progression.ROADS) || tr.equals(Progression.LAMPS)) {
				continue; // roads may run to other kingdoms: the site is the buildings
			}
			bx0 = Math.min(bx0, b.get("x0").getAsInt());
			bz0 = Math.min(bz0, b.get("z0").getAsInt());
			bx1 = Math.max(bx1, b.get("x1").getAsInt());
			bz1 = Math.max(bz1, b.get("z1").getAsInt());
		}
		// the wall ring, even before it is built: the land up to 64 blocks past it is part of the castle's picture
		{
			int[] w = io.github.sotadevop.kingdomquest.building.Layout.wall(Settlements.round(here)); // x0, x1, z0, z1
			net.minecraft.world.level.block.Rotation r = net.minecraft.world.level.block.Rotation.values()[here.rotation()];
			BlockPos a = here.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, w[0], 0, w[2]));
			BlockPos c = here.heart().offset(io.github.sotadevop.kingdomquest.building.Layout.rel(r, w[1], 0, w[3]));
			bx0 = Math.min(bx0, Math.min(a.getX(), c.getX()));
			bz0 = Math.min(bz0, Math.min(a.getZ(), c.getZ()));
			bx1 = Math.max(bx1, Math.max(a.getX(), c.getX()));
			bz1 = Math.max(bz1, Math.max(a.getZ(), c.getZ()));
		}
		// the castle itself (walls, buildings, camps): the Buildings tab dims the land around it (user, 2026-12-14)
		JsonObject site = new JsonObject();
		site.addProperty("x0", bx0 - 4);
		site.addProperty("z0", bz0 - 4);
		site.addProperty("x1", bx1 + 4);
		site.addProperty("z1", bz1 + 4);
		j.add("site", site);
		// the whole site, castle and camps, block by block, and 64 blocks around it (user, 2026-12-13: no more
		// 200-block cut-out; 2026-12-14: sharp to 64 past the walls, the land beyond drawn smooth)
		j.add("plan", WorldMap.plan(level, bx0 - PLAN_AROUND, bz0 - PLAN_AROUND, bx1 + PLAN_AROUND, bz1 + PLAN_AROUND, player.blockPosition()));
		// people and animals around it
		JsonArray people = new JsonArray();
		JsonArray animals = new JsonArray();
		String id = here.id().toString();
		AABB box = new AABB(here.heart()).inflate(200, 64, 200);
		for (KingdomNpc npc : level.getEntitiesOfClass(KingdomNpc.class, box, Entity::isAlive)) {
			String role = People.role(npc);
			boolean ours = role.contains(id) || player.getUUID().equals(npc.lord()) && !npc.role().equals("raider");
			if (!ours || role.startsWith("raider") || Guild.isAlly(npc)) {
				continue; // his guild fighters are under "My guard"
			}
			JsonObject e = new JsonObject();
			e.addProperty("uuid", npc.getUUID().toString());
			// "Name, Role" name tags: the name and the role in their own columns (user, 2026-11-26: "Tower Guard Guard")
			String label = npc.getCustomName() == null ? npc.role() : npc.getCustomName().getString();
			String own = io.github.sotadevop.kingdomquest.npc.Folk.roleOf(label);
			e.addProperty("name", io.github.sotadevop.kingdomquest.npc.Folk.nameOf(label));
			e.addProperty("role", own != null ? own : roleName(npc, role));
			e.addProperty("guard", npc.role().equals("guard") || npc.role().equals("knight"));
			e.addProperty("skin", npc.skin());
			e.addProperty("x", npc.getBlockX());
			e.addProperty("y", npc.getBlockY());
			e.addProperty("z", npc.getBlockZ());
			people.add(e);
		}
		for (Mob m : level.getEntitiesOfClass(Mob.class, box, e -> e.isAlive() && !(e instanceof KingdomNpc))) {
			String role = People.role(m);
			boolean tamedHere = m instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame() && t.isOwnedBy(player);
			if (!role.contains(id) && !tamedHere || role.startsWith("pet|")) {
				continue;
			}
			JsonObject e = new JsonObject();
			e.addProperty("uuid", m.getUUID().toString());
			e.addProperty("name", m.getCustomName() == null ? m.getType().getDescription().getString() : m.getCustomName().getString());
			e.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()).getPath());
			e.addProperty("x", m.getBlockX());
			e.addProperty("y", m.getBlockY());
			e.addProperty("z", m.getBlockZ());
			// the looks he can pick (user, 2026-12-13: "a brown horse named Rolli"): per part, how many and which now
			JsonArray looks = new JsonArray();
			for (AnimalLooks.Part part : AnimalLooks.parts(m)) {
				JsonObject l = new JsonObject();
				l.addProperty("part", part.id());
				l.addProperty("now", part.index(m));
				looks.add(l);
			}
			e.add("looks", looks);
			animals.add(e);
		}
		// grouped by kind, A to Z within it, whatever they are named (user, 2026-12-13)
		List<JsonObject> sorted = new java.util.ArrayList<>();
		animals.forEach(e -> sorted.add(e.getAsJsonObject()));
		sorted.sort(java.util.Comparator.<JsonObject, String>comparing(o -> o.get("type").getAsString())
				.thenComparing(o -> o.get("name").getAsString(), String.CASE_INSENSITIVE_ORDER));
		animals = new JsonArray();
		sorted.forEach(animals::add);
		j.add("people", people);
		j.add("animals", animals);
		// his pets, apart from the castle's animals (user, 2026-12-13); the Pet Keeper also lists the kinds to adopt
		j.add("pets", Pets.list(server, here, true)); // the screen shows the kinds to adopt only at the Pet Keeper
		j.add("guard", Guild.list(player));
		j.addProperty("pets_level", here.level(Progression.KENNEL));
		ServerPlayNetworking.send(player, new RealmPayload(j.toString()));
	}

	private static String roleName(KingdomNpc npc, String role) {
		if (role.startsWith("worker|")) {
			int bar = role.lastIndexOf('|');
			String job = bar > 7 && role.indexOf('|', 7) > 0 ? role.substring(bar + 1) : "Builder";
			int hash = job.indexOf('#');
			return hash < 0 ? job : job.substring(0, hash);
		}
		return switch (npc.role()) {
			case "architect" -> "Architect";
			case "guard" -> "Guard";
			case "sword" -> "Swordfighter";
			case "archer" -> "Archer";
			case "mage" -> "Mage";
			case "companion" -> "Companion";
			default -> npc.role();
		};
	}

	/** Realm actions from the screen ("realm_..."); the screen is refreshed afterwards. */
	/**
	 * The realm map table (Castle and up): the cartography table on the lord's floor of the keep opens the realm map
	 * for its lord; sneaking uses it as a vanilla cartography table.
	 */
	static void registerMapTable() {
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!(player instanceof ServerPlayer sp) || player.isShiftKeyDown() || level.dimension() != net.minecraft.world.level.Level.OVERWORLD
					|| !level.getBlockState(hit.getBlockPos()).is(net.minecraft.world.level.block.Blocks.CARTOGRAPHY_TABLE)) {
				return net.minecraft.world.InteractionResult.PASS;
			}
			BlockPos pos = hit.getBlockPos();
			for (Settlement s : owned(sp.level().getServer(), sp.getUUID())) {
				if (s.level(Settlement.MAIN) >= 9 && Math.abs(pos.getX() - s.heart().getX()) <= 30 && Math.abs(pos.getZ() - s.heart().getZ()) <= 30
						&& Math.abs(pos.getY() - s.heart().getY()) <= 30) {
					if (hand == net.minecraft.world.InteractionHand.MAIN_HAND) {
						send(sp, s);
					}
					return net.minecraft.world.InteractionResult.SUCCESS;
				}
			}
			return net.minecraft.world.InteractionResult.PASS;
		});
		// the steward's lectern in the town hall: the kingdom's book (the same menu as at the heart)
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!(player instanceof ServerPlayer sp) || level.dimension() != net.minecraft.world.level.Level.OVERWORLD
					|| !(level.getBlockState(hit.getBlockPos()).getBlock() instanceof net.minecraft.world.level.block.LecternBlock)) {
				return net.minecraft.world.InteractionResult.PASS;
			}
			long at = hit.getBlockPos().asLong();
			for (Settlement s : owned(sp.level().getServer(), sp.getUUID())) {
				if (s.built().getOrDefault(Progression.TOWNHALL, List.of()).contains(at)) {
					if (hand == net.minecraft.world.InteractionHand.MAIN_HAND) {
						Settlements.sendInfo(sp, s);
					}
					return net.minecraft.world.InteractionResult.SUCCESS;
				}
			}
			return net.minecraft.world.InteractionResult.PASS;
		});
	}

	/** The Dimension Globe of Sota Tweaks (soft dependency): fast travel from the realm map works while it is carried. */
	static boolean carriesGlobe(ServerPlayer player) {
		if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sotatweaks")) {
			return false;
		}
		net.minecraft.world.item.Item globe = BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.fromNamespaceAndPath("sotatweaks", "dimension_globe"));
		if (globe == null || globe == net.minecraft.world.item.Items.AIR) {
			return false;
		}
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			if (player.getInventory().getItem(i).is(globe)) {
				return true;
			}
		}
		return false;
	}

	/** Travels to a place on the realm map: one of the lord's kingdoms (its heart) or a known village (its bell). */
	private static void travel(ServerPlayer player, String key) {
		if (player.level().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
			return;
		}
		MinecraftServer server = player.level().getServer();
		net.minecraft.server.level.ServerLevel level = server.overworld();
		int x;
		int z;
		Settlement target = owned(server, player.getUUID()).stream().filter(o -> o.id().toString().equals(key)).findFirst().orElse(null);
		if (target != null) {
			x = target.heart().getX() + 2;
			z = target.heart().getZ() + 2;
		} else if (key.startsWith("v:")) {
			String[] p = key.substring(2).split(",");
			try {
				x = Integer.parseInt(p[0]);
				z = Integer.parseInt(p[1]);
			} catch (NumberFormatException e) {
				return;
			}
		} else {
			return;
		}
		level.getChunk(x >> 4, z >> 4);
		int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.2f);
		player.teleport(new net.minecraft.world.level.portal.TeleportTransition(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(new BlockPos(x, y, z)),
				net.minecraft.world.phys.Vec3.ZERO, player.getYRot(), player.getXRot(), net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
		level.playSound(null, new BlockPos(x, y, z), net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.2f);
	}

	static void handle(ServerPlayer player, Settlement here, String action) {
		MinecraftServer server = player.level().getServer();
		String[] a = action.split("\\|", 4);
		switch (a[0]) {
			// a teleport closes the window: it is not sent again afterwards (user, 2026-12-14: the map stayed open)
			case "realm_travel" -> {
				travel(player, a.length > 1 ? a[1] : "");
				return;
			}
			case "realm_visit" -> {
				KingdomMap.visit(player, here, a.length > 1 ? a[1] : "");
				return;
			}
			case "realm_goto" -> {
				// to one of his people or animals (user, 2026-11-26): beside them, where one can stand
				Entity e = a.length > 1 ? server.overworld().getEntity(UUID.fromString(a[1])) : null;
				BlockPos to = e != null ? e.blockPosition() : null;
				if (to == null && a.length > 3) {
					// not loaded now: where the list saw him (within the kingdom's land only)
					BlockPos seen = new BlockPos(Integer.parseInt(a[2]), here.heart().getY(), Integer.parseInt(a[3]));
					if (seen.distSqr(here.heart().atY(seen.getY())) < 400 * 400) {
						server.overworld().getChunk(seen.getX() >> 4, seen.getZ() >> 4);
						to = seen.atY(server.overworld().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
								seen.getX(), seen.getZ()));
					}
				}
				if (to != null && player.getUUID().equals(here.owner()) && !player.isPassenger()) {
					KingdomMap.goNear(player, to); // from any dimension: back to the overworld beside him
				}
				return; // the screen is closed: nothing to refresh
			}
			case "realm_empire" -> {
				String name = clean(a.length > 1 ? a[1] : "");
				if (!name.isEmpty()) {
					for (Settlement o : owned(server, player.getUUID())) {
						Settlements.putState(server, o.withName("empire", name));
					}
				}
			}
			case "realm_rename" -> {
				Settlement o = byId(server, player, a.length > 1 ? a[1] : "");
				String name = clean(a.length > 2 ? a[2] : "");
				if (o != null && !name.isEmpty()) {
					Settlements.putState(server, o.renamed(name));
				}
			}
			case "realm_vname" -> {
				String name = clean(a.length > 2 ? a[2] : "");
				for (Settlement o : owned(server, player.getUUID())) {
					if (!name.isEmpty() && o.names().containsKey("village|" + a[1])) {
						Settlements.putState(server, o.withName("village|" + a[1], name));
					}
				}
			}
			case "realm_find" -> findVillages(server, player, here);
			case "realm_focus" -> {
				// the castle selector (user, 2026-12-14): the map and the castle's tabs show the castle picked
				Settlement target = byId(server, player, a.length > 1 ? a[1] : "");
				send(player, target == null ? here : target);
				return;
			}
			case "realm_link" -> {
				Settlement from = byId(server, player, a.length > 1 ? a[1] : "");
				String to = a.length > 2 ? a[2] : "";
				if (from == null) {
					break;
				}
				if (to.startsWith("v:")) {
					String[] p = to.substring(2).split(",");
					int x = Integer.parseInt(p[0]);
					int z = Integer.parseInt(p[1]);
					int y = server.overworld().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
					String name = "the village";
					for (Settlement o : owned(server, player.getUUID())) {
						name = o.names().getOrDefault("village|" + x + "," + z, name);
					}
					RoadLink.link(server, player, from, to, new BlockPos(x, y, z), name);
				} else {
					Settlement target = byId(server, player, to);
					if (target != null && !target.id().equals(from.id())) {
						RoadLink.link(server, player, from, to, RoadLink.gateExit(target), target.name());
					}
				}
			}
			case "realm_skin" -> {
				Entity e = server.overworld().getEntity(UUID.fromString(a[1]));
				int skin = Integer.parseInt(a[2]);
				boolean own = KingdomNpc.skinBase(skin) >= KingdomNpc.CUSTOM_SKIN;
				if (e instanceof KingdomNpc npc && player.getUUID().equals(here.owner()) && (!own || server.isSingleplayer())
						&& (player.getUUID().equals(npc.lord()) || People.role(npc).contains(here.id().toString()))) {
					npc.setSkin(skin);
					if (!People.role(npc).isEmpty()) {
						// his own choice: the faces kept apart for the steward and the architect leave it alone
						Settlements.putState(server, here.withName("npcskin|" + People.role(npc), "1"));
					}
				}
			}
			case "realm_pet" -> {
				// a pet: "realm_pet|adopt|kind", call, home, armour, go; "realm_pet|look|kind|part|choice"
				String[] p = action.split("\\|");
				if (p.length < 3) {
					break;
				}
				switch (p[1]) {
					case "look" -> {
						if (p.length >= 5) {
							try {
								Pets.look(player, here, p[2], p[3], Integer.parseInt(p[4]));
							} catch (NumberFormatException ex) {
								break;
							}
						}
					}
					case "go" -> {
						Pets.visit(player, here, p[2]);
						return; // the screen is closed
					}
					default -> Pets.act(player, here, p[1], p[2]);
				}
			}
			case "realm_guard" -> {
				// one of his guild fighters: "realm_guard|call|sword", home, go
				String[] p = action.split("\\|");
				if (p.length < 3 || !List.of(Guild.ROLES).contains(p[2])) {
					break;
				}
				switch (p[1]) {
					case "call" -> Guild.call(player, p[2]);
					case "home" -> Guild.dismiss(player, p[2]);
					case "go" -> {
						Guild.visit(player, p[2]);
						return;
					}
					default -> {
					}
				}
			}
			case "realm_look" -> {
				// an animal's vanilla look (user, 2026-12-13); a's: uuid, part, choice
				if (a.length < 4 || !player.getUUID().equals(here.owner())) {
					break;
				}
				Entity e;
				try {
					e = server.overworld().getEntity(UUID.fromString(a[1]));
				} catch (IllegalArgumentException ex) {
					break;
				}
				boolean ours = e != null && (People.role(e).contains(here.id().toString())
						|| e instanceof net.minecraft.world.entity.TamableAnimal t && t.isOwnedBy(player));
				AnimalLooks.Part part = ours ? AnimalLooks.part(e, a[2]) : null;
				if (part != null) {
					try {
						AnimalLooks.apply(e, part, Integer.parseInt(a[3]));
					} catch (NumberFormatException ex) {
						break;
					}
				}
			}
			default -> {
			}
		}
		Settlement fresh = Settlements.byHeart(server, here.heart());
		send(player, fresh == null ? here : fresh); // the screen on display keeps its own mode
	}

	private static String clean(String s) {
		s = s.strip();
		return s.length() > 32 ? s.substring(0, 32) : s;
	}

	private static Settlement byId(MinecraftServer server, ServerPlayer player, String id) {
		for (Settlement o : owned(server, player.getUUID())) {
			if (o.id().toString().equals(id)) {
				return o;
			}
		}
		return null;
	}

	/** Looks for villages around the castle picked in the map (there and 500 blocks out in each direction). */
	private static void findVillages(MinecraftServer server, ServerPlayer player, Settlement here) {
		ServerLevel level = server.overworld();
		List<BlockPos> known = new ArrayList<>();
		List<Settlement> mine = owned(server, player.getUUID());
		for (Settlement o : mine) {
			for (String k : o.names().keySet()) {
				if (k.startsWith("village|")) {
					String[] p = k.substring(8).split(",");
					known.add(new BlockPos(Integer.parseInt(p[0]), 0, Integer.parseInt(p[1])));
				}
			}
		}
		int found = 0;
		for (Settlement o : mine) {
			if (!o.id().equals(here.id())) {
				continue;
			}
			Settlement cur = o;
			for (int[] d : new int[][] {{0, 0}, {500, 0}, {-500, 0}, {0, 500}, {0, -500}}) {
				BlockPos v = level.findNearestMapStructure(StructureTags.VILLAGE, o.heart().offset(d[0], 0, d[1]), 40, false);
				if (v == null || v.distSqr(o.heart()) > 1200 * 1200 || known.stream().anyMatch(k -> Math.abs(k.getX() - v.getX()) < 96
						&& Math.abs(k.getZ() - v.getZ()) < 96)) {
					continue;
				}
				known.add(new BlockPos(v.getX(), 0, v.getZ()));
				found++;
				cur = cur.withName("village|" + v.getX() + "," + v.getZ(), "Village " + known.size());
			}
			Settlements.putState(server, cur);
		}
		People.say(player, "Cartographer", found == 0 ? "No new villages within reach." : "I found " + found + (found == 1 ? " new village." : " new villages."));
	}
}
