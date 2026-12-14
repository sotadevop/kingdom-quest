package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.building.Layout;
import io.github.sotadevop.kingdomquest.building.Template;
import io.github.sotadevop.kingdomquest.npc.KingdomNpc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The kingdom's animals (19.11, 19.9), all vanilla and all coming back after a while:
 * <ul>
 * <li>the animals of the buildings' templates (farm animals in their pens, bees, horses in the stables) are topped up
 * every few minutes;</li>
 * <li>war dogs (Town): armoured wolves sitting inside the gate, two and one more per barracks level;</li>
 * <li>cats (Town): at the storehouse door and in the square;</li>
 * <li>mounted knights (Castle): guards in iron on armoured horses riding the main street between the gate and the
 * square, two, four at the Citadel;</li>
 * <li>caravans: a pack donkey and a llama walk the goods in from the gate to the storehouse now and then;</li>
 * </ul>
 * Animals are tagged with their settlement (role "animal|id|kind", knights "knight|id"), so they show in the realm
 * register and can be counted.
 */
public final class Animals {
	private static final Map<UUID, Long> CARAVAN = new HashMap<>();

	private Animals() {
	}

	static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			int t = server.getTickCount();
			if (t % 200 != 91) {
				return;
			}
			ServerLevel level = server.overworld();
			for (Settlement s : Settlements.all(server)) {
				ServerPlayer owner = server.getPlayerList().getPlayer(s.owner());
				if (owner == null || owner.level() != level || owner.distanceToSqr(Vec3.atCenterOf(s.heart())) > 160 * 160 || !level.isLoaded(s.heart())) {
					continue;
				}
				dogs(level, s, owner);
				cats(level, s, owner);
				knights(level, s);
				templates(level, s, t % 6000 == 91);
				caravan(level, s);
			}
		});
	}

	// ---- helpers ----

	/**
	 * Whether a spot lies in a field: crops at the feet or farmland under them (user, 2026-12-14: animals and a soldier
	 * walked over the wheat).
	 */
	public static boolean inField(net.minecraft.world.level.Level level, BlockPos feet) {
		if (!level.isLoaded(feet)) {
			return false;
		}
		net.minecraft.world.level.block.state.BlockState at = level.getBlockState(feet);
		return at.getBlock() instanceof net.minecraft.world.level.block.CropBlock || at.getBlock() instanceof net.minecraft.world.level.block.StemBlock
				|| at.getBlock() instanceof net.minecraft.world.level.block.FarmBlock
				|| level.getBlockState(feet.below()).getBlock() instanceof net.minecraft.world.level.block.FarmBlock;
	}

	/**
	 * The buildings' animals stay with their building: one standing in a field, or more than 24 blocks from every spot
	 * its kind was given, is put back at one of those spots (every 10 seconds while the lord is near).
	 */
	private static void herd(ServerLevel level, Settlement s, Map<Identifier, List<BlockPos>> spots) {
		for (Map.Entry<Identifier, List<BlockPos>> e : spots.entrySet()) {
			if (e.getValue().isEmpty()) {
				continue;
			}
			for (Entity a : tagged(level, s, "animal|" + s.id() + "|" + e.getKey().getPath())) {
				if (!(a instanceof Mob m) || m.isLeashed() || m.isVehicle() || m.isPassenger()) {
					continue; // one the lord leads or rides is his business
				}
				double near = Double.MAX_VALUE;
				for (BlockPos p : e.getValue()) {
					near = Math.min(near, a.distanceToSqr(Vec3.atBottomCenterOf(p)));
				}
				if (near > 24 * 24 || inField(level, a.blockPosition())) {
					BlockPos home = e.getValue().get(level.getRandom().nextInt(e.getValue().size()));
					BlockPos p = floor(level, home, home.getY());
					if (p != null && !inField(level, p)) {
						m.getNavigation().stop();
						m.snapTo(Vec3.atBottomCenterOf(p), m.getYRot(), 0);
					}
				}
			}
		}
	}

	private static BlockPos at(Settlement s, int bx, int bz) {
		return s.heart().offset(Layout.rel(Rotation.values()[s.rotation()], bx, 0, bz));
	}

	/** The first spot to stand on in a column, from below the heart up. */
	static BlockPos floor(ServerLevel level, BlockPos col, int y0) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		for (int y = y0 - 12; y < y0 + 30; y++) {
			p.set(col.getX(), y, col.getZ());
			if (level.getBlockState(p.below()).isCollisionShapeFullBlock(level, p.below()) && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
					&& level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) {
				return p.immutable();
			}
		}
		return null;
	}

	private static List<Entity> tagged(ServerLevel level, Settlement s, String role) {
		return level.getEntitiesOfClass(Entity.class, new AABB(s.heart()).inflate(220, 64, 220), e -> e.isAlive() && role.equals(e.getAttached(People.ROLE)));
	}

	private static Mob spawn(ServerLevel level, Settlement s, String type, String role, BlockPos pos) {
		if (!level.isPositionEntityTicking(pos)) {
			return null; // its place isn't running: the one there may just be unseen
		}
		EntityType<?> et = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(type));
		Entity e = et == null ? null : et.create(level, EntitySpawnReason.MOB_SUMMONED);
		if (!(e instanceof Mob m)) {
			return null;
		}
		m.snapTo(Vec3.atBottomCenterOf(pos), level.getRandom().nextFloat() * 360, 0);
		m.setPersistenceRequired();
		m.setAttached(People.ROLE, role);
		level.addFreshEntity(m);
		return m;
	}

	// ---- the kinds ----

	/** War dogs at the gate: armoured wolves, tame to the lord and told to sit. */
	private static void dogs(ServerLevel level, Settlement s, ServerPlayer owner) {
		if (s.level(Settlement.MAIN) < 8 || s.level(Progression.GATE) < 1) {
			return;
		}
		int want = Math.min(5, 2 + s.level(Progression.BARRACKS));
		String role = "animal|" + s.id() + "|war_dog";
		List<Entity> have = tagged(level, s, role);
		int gz = Layout.gateZ(Settlements.round(s));
		int gx = Layout.gateX();
		for (int i = have.size(); i < want; i++) {
			int side = i % 2 == 0 ? -1 : 1;
			BlockPos p = floor(level, at(s, gx + side * (3 + i / 2 * 2), gz - 6), s.heart().getY());
			if (p == null) {
				continue;
			}
			Mob m = spawn(level, s, "wolf", role, p);
			if (m instanceof TamableAnimal t) {
				t.tame(owner);
				t.setOrderedToSit(true);
				t.setInSittingPose(true);
				t.setItemSlot(EquipmentSlot.BODY, new ItemStack(Items.WOLF_ARMOR));
				t.setCustomName(Component.translatable("kingdomquest.animal.war_dog"));
			}
		}
	}

	/** Cats at the storehouse door (the mice!) and one in the square. */
	private static void cats(ServerLevel level, Settlement s, ServerPlayer owner) {
		if (s.level(Settlement.MAIN) < 8) {
			return;
		}
		String role = "animal|" + s.id() + "|cat";
		List<Entity> have = tagged(level, s, role);
		int[][] spots = s.level(Progression.STOREHOUSE) > 0 ? new int[][] {{-24, 64}, {-29, 64}, {3, 21}} : new int[][] {{3, 21}};
		for (int i = have.size(); i < spots.length; i++) {
			BlockPos p = floor(level, at(s, spots[i][0], spots[i][1]), s.heart().getY());
			if (p == null) {
				continue;
			}
			Mob m = spawn(level, s, "cat", role, p);
			if (m instanceof TamableAnimal t) {
				t.tame(owner);
				t.setOrderedToSit(i < 2);
				t.setInSittingPose(i < 2);
			}
		}
	}

	/** Mounted knights riding the main street between the gate and the square. */
	private static void knights(ServerLevel level, Settlement s) {
		int main = s.level(Settlement.MAIN);
		if (main < 9) {
			return;
		}
		int want = main >= 11 ? 4 : 2;
		String role = "knight|" + s.id();
		List<Entity> riders = tagged(level, s, role);
		int gz = Layout.gateZ(Settlements.round(s));
		BlockPos gateEnd = at(s, Layout.gateX(), gz - 12);
		BlockPos squareEnd = at(s, Layout.gateX(), 30);
		for (int i = riders.size(); i < want; i++) {
			BlockPos p = floor(level, at(s, Layout.gateX() + (i % 2 == 0 ? -2 : 2), 34 + i * 6), s.heart().getY());
			if (p == null) {
				continue;
			}
			Mob horse = spawn(level, s, "horse", "animal|" + s.id() + "|knight_horse", p);
			if (horse == null) {
				continue;
			}
			// the horse's armour grows with the barracks: leather in the kingdom colour, then iron, then diamond (user,
			// 2026-11-26: real horse armour, the colour only on leather)
			int barracks = Math.max(1, Math.min(4, s.level(Progression.BARRACKS)));
			int rgb = net.minecraft.world.item.DyeColor.byId(s.color()).getTextureDiffuseColor() & 0xFFFFFF;
			horse.setItemSlot(EquipmentSlot.BODY, horseArmor(barracks, rgb));
			KingdomNpc knight = People.visitor(level, s, "knight", p);
			if (knight == null) {
				horse.discard();
				continue;
			}
			// a mounted guard: the garrison's look (coloured helmet, armour of the barracks), a lance (spear) and a shield
			knight.dressGuard(s.style(), barracks, false, s.color(), "Knight", People.namesInUse(level, s));
			knight.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(barracks >= 3 ? Items.DIAMOND_SPEAR : Items.IRON_SPEAR));
			knight.setItemSlot(EquipmentSlot.OFFHAND, knight.shield(s.color()));
			knight.setNoAi(true);
			knight.startRiding(horse);
		}
		// the ride: each horse heads for the far end of the street, then turns back, in its own lane and at its own
		// distance from the ends (user, 2026-11-25: the knights stood bunched in one spot, all riding to the same block)
		for (int i = 0; i < riders.size(); i++) {
			Entity e = riders.get(i);
			if (!(e.getVehicle() instanceof Mob horse)) {
				e.discard(); // a knight without his horse goes back to the barracks
				continue;
			}
			int bl = Math.max(1, Math.min(4, s.level(Progression.BARRACKS)));
			net.minecraft.world.item.component.DyedItemColor kd = e instanceof KingdomNpc kk
					? kk.getItemBySlot(EquipmentSlot.HEAD).get(net.minecraft.core.component.DataComponents.DYED_COLOR) : null;
			int kingdomRgb = net.minecraft.world.item.DyeColor.byId(s.color()).getTextureDiffuseColor() & 0xFFFFFF;
			if (e instanceof KingdomNpc k && (k.guardArmor() != bl || !k.getItemBySlot(EquipmentSlot.HEAD).is(Items.LEATHER_HELMET)
					|| kd == null || kd.rgb() != kingdomRgb)) {
				// knights from before (all iron) and after a barracks upgrade get the garrison's look
				k.dressGuard(s.style(), bl, false, s.color(), "Knight");
				k.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(bl >= 3 ? Items.DIAMOND_SPEAR : Items.IRON_SPEAR));
				k.setItemSlot(EquipmentSlot.OFFHAND, k.shield(s.color()));
				int rgb = net.minecraft.world.item.DyeColor.byId(s.color()).getTextureDiffuseColor() & 0xFFFFFF;
				horse.setItemSlot(EquipmentSlot.BODY, horseArmor(bl, rgb));
			}
			int lane = i % 2 == 0 ? -2 : 2;
			BlockPos a = floorOr(level, at(s, Layout.gateX() + lane, gz - 12 - (i / 2) * 6), gateEnd);
			BlockPos b = floorOr(level, at(s, Layout.gateX() + lane, 30 + (i / 2) * 6), squareEnd);
			BlockPos target = horse.distanceToSqr(Vec3.atCenterOf(a)) < 9 ? b
					: horse.distanceToSqr(Vec3.atCenterOf(b)) < 9 ? a
					: horse.getNavigation().isDone() ? (horse.distanceToSqr(Vec3.atCenterOf(a)) < horse.distanceToSqr(Vec3.atCenterOf(b)) ? b : a) : null;
			if (target != null) {
				horse.getNavigation().moveTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 1.0);
			}
		}
		// never two knights in one spot: one that stands on another rides on
		for (int i = 0; i < riders.size(); i++) {
			for (int j = i + 1; j < riders.size(); j++) {
				if (riders.get(i).getVehicle() instanceof Mob h1 && riders.get(j).getVehicle() instanceof Mob h2 && h1.distanceToSqr(h2) < 4) {
					h2.getNavigation().stop();
				}
			}
		}
	}

	private static BlockPos floorOr(ServerLevel level, BlockPos p, BlockPos fallback) {
		BlockPos f = floor(level, p, p.getY());
		return f != null ? f : fallback;
	}

	/**
	 * The animals the buildings came with: whatever went missing comes back. Every level the building went through
	 * counts, not only the current one (field test 2026-12-13: Farm 3 brings no animals of its own, so the cows,
	 * sheep and chickens of Farm 2 stopped coming back). Per kind the highest count of any level is kept, so an
	 * upgrade that repeats an animal doesn't double it. They come back at the spots the current building gives that
	 * kind, else at the spots of the level that brought it.
	 */
	private static void templates(ServerLevel level, Settlement s, boolean respawn) {
		Map<Identifier, List<BlockPos>> all = new HashMap<>();
		Rotation rot = Rotation.values()[s.rotation()];
		for (String track : Progression.ORDER) {
			List<Progression.Step> steps = Progression.steps(track);
			int lv = s.level(track);
			if (steps == null || lv <= 0) {
				continue;
			}
			String job = Settlements.template(s, steps.get(Math.min(lv, steps.size()) - 1).building());
			int lift = Settlements.lift(s, job);
			Map<Identifier, Integer> want = new HashMap<>();
			Map<Identifier, List<BlockPos>> spots = new HashMap<>();
			Map<Identifier, Integer> from = new HashMap<>();
			for (int i = Math.min(lv, steps.size()) - 1; i >= 0; i--) { // the current level first: its spots win
				final int level0 = i;
				Template t = Template.get(Settlements.template(s, steps.get(i).building()));
				if (t == null || t.animals.isEmpty()) {
					continue;
				}
				Map<Identifier, Integer> here = new HashMap<>();
				for (Template.Animal a : t.animals) {
					here.merge(a.type(), 1, Integer::sum);
				}
				for (Map.Entry<Identifier, Integer> h : here.entrySet()) {
					want.merge(h.getKey(), h.getValue(), Math::max);
				}
				for (Template.Animal a : t.animals) {
					// the newest level that has this kind gives its spots
					if (from.computeIfAbsent(a.type(), k -> level0) == level0) {
						spots.computeIfAbsent(a.type(), k -> new ArrayList<>()).add(s.heart().offset(t.offset(a.pos(), rot)).above(lift));
					}
				}
			}
			spots.forEach((k, v) -> all.computeIfAbsent(k, x -> new ArrayList<>()).addAll(v));
			for (Map.Entry<Identifier, Integer> w : respawn ? want.entrySet() : java.util.Set.<Map.Entry<Identifier, Integer>>of()) {
				String role = "animal|" + s.id() + "|" + w.getKey().getPath();
				int have = tagged(level, s, role).size();
				List<BlockPos> at = spots.getOrDefault(w.getKey(), List.of());
				for (int i = 0; have < w.getValue() && !at.isEmpty() && i < w.getValue() * 2; i++) {
					BlockPos pos = at.get(i % at.size());
					BlockPos p = floor(level, pos, pos.getY());
					if (p != null && spawn(level, s, w.getKey().getPath(), role, p) != null) {
						have++;
					}
				}
			}
		}
		herd(level, s, all);
	}

	/** Now and then a pack donkey and a llama bring goods in from the gate to the storehouse, then go back out. */
	private static void caravan(ServerLevel level, Settlement s) {
		if (s.level(Progression.STOREHOUSE) <= 0 || s.level(Progression.WOOD) <= 0 && s.level("mine") <= 0) {
			return;
		}
		String role = "animal|" + s.id() + "|caravan";
		List<Entity> have = tagged(level, s, role);
		long now = level.getGameTime();
		BlockPos store = at(s, -26, 62);
		if (!have.isEmpty()) {
			for (Entity e : have) {
				Mob m = (Mob) e;
				if (m.distanceToSqr(Vec3.atCenterOf(store)) < 16 || now - CARAVAN.getOrDefault(s.id(), now) > 6000) {
					m.discard();
				} else if (m.getNavigation().isDone()) {
					m.getNavigation().moveTo(store.getX() + 0.5, store.getY(), store.getZ() + 0.5, 0.9);
				}
			}
			return;
		}
		if (now - CARAVAN.getOrDefault(s.id(), now - 12000) < 12000) {
			return;
		}
		CARAVAN.put(s.id(), now);
		int gz = Layout.gateZ(Settlements.round(s));
		BlockPos in = floor(level, at(s, Layout.gateX(), gz - 4), s.heart().getY());
		if (in == null) {
			return;
		}
		for (String type : new String[] {"donkey", "llama"}) {
			Mob m = spawn(level, s, type, role, in);
			if (m != null) {
				m.setCustomName(Component.translatable("kingdomquest.animal.caravan"));
				BlockPos target = store.atY(in.getY());
				m.getNavigation().moveTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 0.9);
			}
		}
	}

	/** A knight's horse armour by barracks level: leather in the kingdom colour, copper, iron, diamond. */
	static ItemStack horseArmor(int barracks, int rgb) {
		return switch (barracks) {
			case 1 -> KingdomNpc.dyed(Items.LEATHER_HORSE_ARMOR, rgb);
			case 2 -> new ItemStack(Items.COPPER_HORSE_ARMOR);
			case 3 -> new ItemStack(Items.IRON_HORSE_ARMOR);
			default -> new ItemStack(Items.DIAMOND_HORSE_ARMOR);
		};
	}
}
