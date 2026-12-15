package io.github.sotadevop.kingdomquest.npc;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.EnumSet;
import java.util.UUID;

/**
 * KingdomQuest's own human NPC: the vanilla player model with one of the default skins. The role decides what it
 * does: "architect" (stands and talks), "builder" (carries a tool and swings it while building), and the three
 * allies of the guild who follow their lord and fight: "sword", "archer", "mage".
 */
public class KingdomNpc extends PathfinderMob implements RangedAttackMob {
	public static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			Identifier.fromNamespaceAndPath(KingdomQuest.MOD_ID, "npc"));
	public static final EntityType<KingdomNpc> TYPE = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
			EntityType.Builder.of(KingdomNpc::new, MobCategory.MISC).sized(0.6f, 1.8f).eyeHeight(1.62f)
					// seated in the saddle like a player (user, 2026-11-26: the knights floated over their horses)
					.ridingOffset(-0.6f).clientTrackingRange(10).build(KEY));
	public static final EntityDataAccessor<Integer> SKIN = SynchedEntityData.defineId(KingdomNpc.class, EntityDataSerializers.INT);
	public static final EntityDataAccessor<String> ROLE = SynchedEntityData.defineId(KingdomNpc.class, EntityDataSerializers.STRING);

	private UUID lord;
	/** Seconds spent standing in a field (see tick). */
	private int fieldTime;
	/** Guards patrol around this point; 0 = none. */
	private long home;
	/** A guard's fixed post (gate, tower, keep door); 0 = none, he patrols. */
	private long post;
	/** Ticks a posted guard has been away from his post with nothing to fight. */
	private int away;
	/** A guard called by his lord's war horn: he follows the lord instead of keeping his post (not saved). */
	private boolean rallied;
	/** False for NPCs saved before skins were fixed per person: they get theirs on the first tick. */
	private boolean skinFixed = true;
	/** The look every guard has. */
	public static final int GUARD_SKIN = 0;

	/** The fixed look of a named person: the same name looks the same in every kingdom and after every respawn. */
	public static int skinFor(String name) {
		return Math.floorMod(name.hashCode() * 31 + 7, 9);
	}

	public long post() {
		return this.post;
	}

	public boolean rallied() {
		return this.rallied;
	}

	/** The war horn calls a guard to his lord ({@code true}) or sends him back to his post or patrol. */
	public void setRallied(boolean rallied) {
		this.rallied = rallied;
		this.away = 0;
		this.getNavigation().stop();
	}

	/** Gives a guard a fixed post; set before {@link #setup}. Tower guards carry a bow and never leave. */
	public void setPost(net.minecraft.core.BlockPos pos) {
		this.post = pos.asLong();
	}

	/** No post any more: a guild fighter leaves his training spot when the horn calls him. */
	public void clearPost() {
		this.post = 0;
		this.away = 0;
	}
	private int tier;
	private int spellCooldown;

	public KingdomNpc(EntityType<? extends KingdomNpc> type, Level level) {
		super(type, level);
		this.setPersistenceRequired();
	}

	public static void register() {
		FabricDefaultAttributeRegistry.register(TYPE, attributes());
	}

	private static AttributeSupplier.Builder attributes() {
		return PathfinderMob.createMobAttributes().add(Attributes.MAX_HEALTH, 40).add(Attributes.MOVEMENT_SPEED, 0.32)
				.add(Attributes.ATTACK_DAMAGE, 6).add(Attributes.FOLLOW_RANGE, 32).add(Attributes.ARMOR, 6);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(SKIN, 0);
		builder.define(ROLE, "");
	}

	public int skin() {
		return this.entityData.get(SKIN);
	}

	public String role() {
		return this.entityData.get(ROLE);
	}

	public UUID lord() {
		return this.lord;
	}

	/** Sets the role and its gear; allies follow and defend {@code lord}. */
	/** Better gear for upgraded allies and guards (0 = base). */
	public void setTier(int tier) {
		this.tier = tier;
		String r = role();
		if (r.equals("sword")) {
			gear(tier >= 1 ? Items.DIAMOND_SWORD : Items.IRON_SWORD, tier >= 1 ? Items.DIAMOND_HELMET : Items.IRON_HELMET,
					tier >= 1 ? Items.DIAMOND_CHESTPLATE : Items.IRON_CHESTPLATE);
			this.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(tier >= 1 ? 9 : 6);
		} else if (r.equals("archer")) {
			this.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(tier >= 1 ? 6 : 3);
			gear(tier >= 1 ? Items.CROSSBOW : Items.BOW, tier >= 1 ? Items.CHAINMAIL_HELMET : null, Items.LEATHER_CHESTPLATE);
		} else if (r.equals("mage")) {
			this.getAttribute(Attributes.MAX_HEALTH).setBaseValue(tier >= 1 ? 60 : 40);
		}
	}

	/**
	 * A look: bits 0-23 the skin (0-8 the vanilla default skins, {@link #CUSTOM_SKIN} and up a PNG from the client's
	 * skins folder, single player only), bits 24-25 the arms (0 as the skin is made, 1 wide, 2 slim).
	 */
	public void setSkin(int skin) {
		int base = skinBase(skin);
		if (base < CUSTOM_SKIN && !Folk.generated(base)) {
			base = Math.floorMod(base, 9);
		}
		int arms = skinArms(skin);
		this.entityData.set(SKIN, base | (arms == 3 ? 0 : arms) << 24);
	}

	/** First id of a skin from the skins folder (1000 + a hash of its file name). */
	public static final int CUSTOM_SKIN = 1000;

	public static int skinBase(int skin) {
		return skin & 0xFFFFFF;
	}

	public static int skinArms(int skin) {
		return skin >>> 24 & 3;
	}

	public int tier() {
		return this.tier;
	}

	public void setHome(net.minecraft.core.BlockPos pos) {
		this.home = pos.asLong();
	}

	/**
	 * Gear for a guard (agreed with the user, 2026-11-26): the helmet is always leather in the kingdom colour, so one
	 * knows his own guards; the body armour grows with the barracks (1 leather in the colour, 2 chainmail, 3 iron).
	 * Weapons as garrisons carried them: most a spear and a shield, some a sword and a shield, a few only a spear;
	 * tower guards a bow. Shields carry the kingdom colour with a border. {@code seed} fixes each guard's weapon.
	 */
	public void guardGear(int barracks, boolean archer, int color, int seed) {
		int rgb = net.minecraft.world.item.DyeColor.byId(color).getTextureDiffuseColor() & 0xFFFFFF;
		int lvl = Math.max(1, Math.min(4, barracks));
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, dyed(Items.LEATHER_HELMET, rgb));
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, lvl == 1 ? dyed(Items.LEATHER_CHESTPLATE, rgb)
				: new ItemStack(lvl == 2 ? Items.CHAINMAIL_CHESTPLATE : lvl == 3 ? Items.IRON_CHESTPLATE : Items.DIAMOND_CHESTPLATE));
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, lvl == 1 ? dyed(Items.LEATHER_LEGGINGS, rgb)
				: new ItemStack(lvl == 2 ? Items.CHAINMAIL_LEGGINGS : lvl == 3 ? Items.IRON_LEGGINGS : Items.DIAMOND_LEGGINGS));
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, lvl == 1 ? dyed(Items.LEATHER_BOOTS, rgb)
				: new ItemStack(lvl == 2 ? Items.CHAINMAIL_BOOTS : lvl == 3 ? Items.IRON_BOOTS : Items.DIAMOND_BOOTS));
		int kind = Math.floorMod(seed, 10); // 0-4 spear and shield, 5-7 sword and shield, 8-9 spear only
		boolean spear = kind <= 4 || kind >= 8;
		boolean shield = kind <= 7;
		net.minecraft.world.item.Item weapon = archer ? Items.BOW : spear ? (lvl >= 3 ? Items.DIAMOND_SPEAR : Items.IRON_SPEAR)
				: (lvl >= 3 ? Items.DIAMOND_SWORD : Items.IRON_SWORD);
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(weapon));
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, !archer && shield ? shield(color) : ItemStack.EMPTY);
		this.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(archer ? 3 + lvl : 5 + lvl);
		for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
			this.setDropChance(slot, 0);
		}
	}

	/**
	 * A guard's whole look, after {@link #setup}: his gear, a face of the region (always a man, as garrisons were)
	 * and a name tag "Name, Role" so one sees who he is and what he does when one looks at him.
	 */
	public void dressGuard(String style, int barracks, boolean archer, int color, String role) {
		this.dressGuard(style, barracks, archer, color, role, java.util.Set.of());
	}

	/** As above; a new name is none of {@code used} (the names already given in the kingdom). */
	public void dressGuard(String style, int barracks, boolean archer, int color, String role, java.util.Set<String> used) {
		int seed = this.getUUID().hashCode();
		int region = Folk.region(style);
		this.guardGear(barracks, archer, color, seed);
		this.setSkin(Folk.skin(region, Folk.GUARD, seed >>> 4));
		// a name the lord gave him stays (only the role is set again)
		String old = this.getCustomName() == null ? "" : this.getCustomName().getString();
		String name = Folk.roleOf(old) != null ? Folk.nameOf(old) : Folk.name(region, false, seed >>> 8, used);
		this.setCustomName(net.minecraft.network.chat.Component.literal(Folk.label(name, role)));
	}

	/** The armour level a guard wears now (1 leather, 2 chainmail, 3 iron, 4 diamond), from his chestplate. */
	public int guardArmor() {
		ItemStack chest = this.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
		return chest.is(Items.DIAMOND_CHESTPLATE) ? 4 : chest.is(Items.IRON_CHESTPLATE) ? 3 : chest.is(Items.CHAINMAIL_CHESTPLATE) ? 2
				: chest.is(Items.LEATHER_CHESTPLATE) ? 1 : 0;
	}

	public static ItemStack dyed(net.minecraft.world.item.Item item, int rgb) {
		ItemStack st = new ItemStack(item);
		st.set(net.minecraft.core.component.DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(rgb));
		return st;
	}

	/** A shield in the kingdom colour with a contrasting border (its heraldry). */
	public ItemStack shield(int color) {
		ItemStack st = new ItemStack(Items.SHIELD);
		net.minecraft.world.item.DyeColor base = net.minecraft.world.item.DyeColor.byId(color);
		st.set(net.minecraft.core.component.DataComponents.BASE_COLOR, base);
		var patterns = this.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BANNER_PATTERN);
		net.minecraft.world.item.DyeColor edge = base == net.minecraft.world.item.DyeColor.WHITE || base == net.minecraft.world.item.DyeColor.YELLOW
				|| base == net.minecraft.world.item.DyeColor.LIGHT_GRAY ? net.minecraft.world.item.DyeColor.BLACK : net.minecraft.world.item.DyeColor.WHITE;
		st.set(net.minecraft.core.component.DataComponents.BANNER_PATTERNS, new net.minecraft.world.level.block.entity.BannerPatternLayers.Builder()
				.addIfRegistered(patterns, net.minecraft.world.level.block.entity.BannerPatterns.BORDER, edge).build());
		return st;
	}

	private void gear(net.minecraft.world.item.Item hand, net.minecraft.world.item.Item head, net.minecraft.world.item.Item chest) {
		this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(hand));
		if (head != null) {
			this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(head));
		}
		if (chest != null) {
			this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(chest));
		}
	}

	public void setup(String role, int skin, UUID lord) {
		this.entityData.set(ROLE, role);
		this.entityData.set(SKIN, skin);
		this.lord = lord;
		switch (role) {
			case "sword" -> {
				this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
				this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
				this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
			}
			case "archer" -> {
				this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
				this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
			}
			case "mage" -> this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.BLAZE_ROD));
			case "builder" -> this.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
			default -> {
			}
		}
		this.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0);
		this.setDropChance(net.minecraft.world.entity.EquipmentSlot.CHEST, 0);
		this.setDropChance(net.minecraft.world.entity.EquipmentSlot.HEAD, 0);
		this.addRoleGoals();
	}

	/** Those who go where the lord goes: his companion and the guild's fighters. */
	private boolean followsLord() {
		String r = role();
		return r.equals("sword") || r.equals("archer") || r.equals("mage") || r.equals("companion");
	}

	private boolean ally() {
		String r = role();
		return r.equals("sword") || r.equals("archer") || r.equals("mage") || r.equals("companion") || r.equals("guard");
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(0, new FloatGoal(this));
		this.goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8f));
		this.goalSelector.addGoal(9, new RandomLookAroundGoal(this));
	}

	private boolean roleGoals;

	private void addRoleGoals() {
		if (this.roleGoals || !ally()) {
			return;
		}
		this.roleGoals = true;
		if (role().equals("archer") || role().equals("guard") && this.getMainHandItem().is(Items.BOW)) {
			this.goalSelector.addGoal(2, new ShootGoal(this));
		} else if (!role().equals("mage")) {
			this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, true));
		}
		if (role().equals("guard")) {
			this.goalSelector.addGoal(3, new PostGoal(this));
			this.goalSelector.addGoal(4, new PatrolGoal(this));
		}
		this.goalSelector.addGoal(3, new FollowLordGoal(this)); // guards only while the war horn has called them
		this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
		this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, net.minecraft.world.entity.Mob.class, 10, true, false,
				(e, level) -> e instanceof Enemy));
	}

	@Override
	public void tick() {
		super.tick();
		if (!this.level().isClientSide() && !this.skinFixed) {
			this.skinFixed = true;
			String r = role();
			// people of the settlement (not the guild's fighters, whose looks are part of their class) get their fixed face
			if (this.getCustomName() != null && !r.equals("sword") && !r.equals("archer") && !r.equals("mage") && !r.equals("companion")
					&& !r.equals("guard") && !r.equals("worker")) {
				this.setSkin(skinFor(this.getCustomName().getString()));
			}
		}
		if (!this.level().isClientSide() && this.tickCount % 40 == 13 && !this.rallied && !this.followsLord()
				&& this.level() instanceof net.minecraft.server.level.ServerLevel sl) {
			// the lord's own plot is private: whoever wandered in is sent back out through its gate (user, 2026-11-29)
			io.github.sotadevop.kingdomquest.kingdom.Settlement plot = io.github.sotadevop.kingdomquest.kingdom.LordPlot.at(sl.getServer(), this.blockPosition());
			if (plot != null) {
				net.minecraft.core.BlockPos out = io.github.sotadevop.kingdomquest.kingdom.LordPlot.outside(sl, plot);
				this.getNavigation().stop();
				this.snapTo(out.getX() + 0.5, out.getY(), out.getZ() + 0.5, this.getYRot(), 0);
			}
		}
		if (!this.level().isClientSide() && this.tickCount % 20 == 7 && role().equals("guard") && this.getTarget() == null && !this.rallied && !this.followsLord()
				&& io.github.sotadevop.kingdomquest.kingdom.Animals.inField(this.level(), this.blockPosition())) {
			// nobody walks through the crops (user, 2026-12-14: a soldier stood in the wheat): back to his post or
			// the middle of his district, a step at a time
			this.fieldTime++;
			long back = this.post != 0 ? this.post : this.home;
			if (back != 0 && this.fieldTime >= 3) {
				this.fieldTime = 0;
				net.minecraft.core.BlockPos b = net.minecraft.core.BlockPos.of(back);
				this.getNavigation().stop();
				this.snapTo(b.getX() + 0.5, b.getY(), b.getZ() + 0.5, this.getYRot(), 0);
			} else if (back != 0) {
				net.minecraft.core.BlockPos b = net.minecraft.core.BlockPos.of(back);
				this.getNavigation().moveTo(b.getX() + 0.5, b.getY(), b.getZ() + 0.5, 0.8);
			}
		} else if (this.tickCount % 20 == 7) {
			this.fieldTime = 0;
		}
		if (!this.level().isClientSide() && this.rallied && this.tickCount % 20 == 0) {
			// a called guard runs to his lord; one who can't get there (a tower top) is put beside him after ten
			// seconds. When the lord leaves the kingdom, his guards go back.
			Player p = this.lord == null ? null : this.level().getPlayerByUUID(this.lord);
			net.minecraft.core.BlockPos h = net.minecraft.core.BlockPos.of(this.home);
			if (p == null || p.distanceToSqr(h.getX() + 0.5, h.getY(), h.getZ() + 0.5) > 100 * 100) {
				this.setRallied(false);
			} else {
				this.away = this.getTarget() == null && p.distanceToSqr(this) > 8 * 8 ? this.away + 1 : 0;
				if (this.away >= 10) {
					this.away = 0;
					this.getNavigation().stop();
					this.snapTo(p.getX() + this.getRandom().nextInt(5) - 2, p.getY(), p.getZ() + this.getRandom().nextInt(5) - 2, this.getYRot(), 0);
				}
			}
		}
		if (!this.level().isClientSide() && this.post != 0 && !this.rallied && this.tickCount % 20 == 0) {
			// a posted guard who is off his post with nobody to fight walks back; if he can't get there (a tower
			// top, a closed gate) he is simply put back after ten seconds
			net.minecraft.core.BlockPos p = net.minecraft.core.BlockPos.of(this.post);
			boolean off = this.getTarget() == null && this.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5) > 3.5 * 3.5;
			this.away = off ? this.away + 1 : 0;
			if (this.away >= 10) {
				this.away = 0;
				this.getNavigation().stop();
				this.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, this.getYRot(), 0);
			}
		}
		if (!this.level().isClientSide() && ally()) {
			this.addRoleGoals();
			if (role().equals("mage") && --this.spellCooldown <= 0) {
				this.spellCooldown = this.tier >= 1 ? 40 : 60;
				castSpell();
			}
		}
	}

	/** The mage heals his lord and strikes the current target with evoker fangs. */
	private void castSpell() {
		ServerLevel level = (ServerLevel) this.level();
		Player p = this.lord == null ? null : level.getPlayerByUUID(this.lord);
		if (p != null && p.getHealth() < p.getMaxHealth() && p.distanceToSqr(this) < 16 * 16) {
			p.heal(this.tier >= 1 ? 8 : 4);
			level.sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 2, p.getZ(), 3, 0.3, 0.3, 0.3, 0);
			this.swingArm();
		}
		LivingEntity target = this.getTarget();
		if (target != null && target.isAlive() && target.distanceToSqr(this) < 14 * 14) {
			for (int i = 0; i < 3; i++) {
				level.addFreshEntity(new net.minecraft.world.entity.projectile.EvokerFangs(level, target.getX() + (i - 1) * 0.8, target.getY(),
						target.getZ(), this.getYRot(), i * 3, this));
			}
			this.swingArm();
		}
	}

	@Override
	public void performRangedAttack(LivingEntity target, float power) {
		ItemStack bow = this.getMainHandItem();
		Arrow arrow = new Arrow(this.level(), this, new ItemStack(Items.ARROW), bow);
		double dx = target.getX() - this.getX();
		double dy = target.getY(0.333) - arrow.getY();
		double dz = target.getZ() - this.getZ();
		arrow.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.2, dz, 1.6f, 4f);
		arrow.pickup = net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.DISALLOWED;
		this.level().addFreshEntity(arrow);
		this.swingArm();
	}

	/** Arm swing seen by everyone nearby (builders at work, attacks, spells). */
	public void swingArm() {
		this.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT);
	}

	@Override
	public boolean removeWhenFarAway(double distance) {
		return false;
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput out) {
		super.addAdditionalSaveData(out);
		out.putInt("Skin", skin());
		out.putInt("Tier", this.tier);
		out.putLong("Home", this.home);
		out.putLong("Post", this.post);
		out.putBoolean("SkinFixed", true);
		out.putString("Role", role());
		if (this.lord != null) {
			out.putString("Lord", this.lord.toString());
		}
	}

	@Override
	protected void readAdditionalSaveData(ValueInput in) {
		super.readAdditionalSaveData(in);
		this.entityData.set(SKIN, in.getIntOr("Skin", 0));
		this.tier = in.getIntOr("Tier", 0);
		this.home = in.getLongOr("Home", 0L);
		this.post = in.getLongOr("Post", 0L);
		this.skinFixed = in.getBooleanOr("SkinFixed", false);
		this.entityData.set(ROLE, in.getStringOr("Role", ""));
		String lord = in.getStringOr("Lord", "");
		this.lord = lord.isEmpty() ? null : UUID.fromString(lord);
	}

	/** The archer keeps his distance and shoots once a second at targets he can see within 16 blocks. */
	static final class ShootGoal extends Goal {
		private final KingdomNpc npc;
		private int cooldown;

		ShootGoal(KingdomNpc npc) {
			this.npc = npc;
			this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			LivingEntity t = this.npc.getTarget();
			return t != null && t.isAlive();
		}

		@Override
		public void tick() {
			LivingEntity t = this.npc.getTarget();
			if (t == null) {
				return;
			}
			this.npc.getLookControl().setLookAt(t, 30, 30);
			double d = this.npc.distanceToSqr(t);
			boolean sees = this.npc.getSensing().hasLineOfSight(t);
			if (this.npc.post != 0) {
				this.npc.getNavigation().stop(); // a tower guard shoots from where he stands
			} else if (d > 14 * 14 || !sees) {
				this.npc.getNavigation().moveTo(t, 1.0);
			} else {
				this.npc.getNavigation().stop();
			}
			if (--this.cooldown <= 0 && sees && d < 16 * 16) {
				this.cooldown = 20;
				this.npc.performRangedAttack(t, 1f);
			}
		}
	}

	/** Allies stay with their lord: walk to him when he is 6+ blocks away, appear next to him beyond 24. */
	/** A posted guard stays at his post: he walks back when he is off it and now and then takes a step or two around it. */
	static final class PostGoal extends Goal {
		private final KingdomNpc npc;

		PostGoal(KingdomNpc npc) {
			this.npc = npc;
			this.setFlags(EnumSet.of(Goal.Flag.MOVE));
		}

		private double off() {
			net.minecraft.core.BlockPos p = net.minecraft.core.BlockPos.of(this.npc.post);
			return this.npc.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
		}

		@Override
		public boolean canUse() {
			if (this.npc.post == 0 || this.npc.rallied || this.npc.getTarget() != null || !this.npc.getNavigation().isDone()) {
				return false;
			}
			return off() > 2.5 * 2.5 || !this.npc.getMainHandItem().is(Items.BOW) && this.npc.getRandom().nextInt(200) == 0;
		}

		@Override
		public void start() {
			net.minecraft.core.BlockPos p = net.minecraft.core.BlockPos.of(this.npc.post);
			int r = off() > 2.5 * 2.5 ? 0 : 1;
			this.npc.getNavigation().moveTo(p.getX() + 0.5 + (r == 0 ? 0 : this.npc.getRandom().nextInt(3) - 1), p.getY(),
					p.getZ() + 0.5 + (r == 0 ? 0 : this.npc.getRandom().nextInt(3) - 1), 0.6);
		}

		@Override
		public boolean canContinueToUse() {
			return this.npc.getTarget() == null && !this.npc.getNavigation().isDone();
		}
	}

	/** Guards walk between random points within 24 blocks of their post. */
	static final class PatrolGoal extends Goal {
		private final KingdomNpc npc;

		PatrolGoal(KingdomNpc npc) {
			this.npc = npc;
			this.setFlags(EnumSet.of(Goal.Flag.MOVE));
		}

		@Override
		public boolean canUse() {
			return this.npc.post == 0 && !this.npc.rallied && this.npc.home != 0 && this.npc.getTarget() == null && this.npc.getNavigation().isDone()
					&& this.npc.getRandom().nextInt(60) == 0;
		}

		@Override
		public void start() {
			net.minecraft.core.BlockPos h = net.minecraft.core.BlockPos.of(this.npc.home);
			net.minecraft.core.BlockPos to = h.offset(this.npc.getRandom().nextInt(49) - 24, 0, this.npc.getRandom().nextInt(49) - 24);
			if (this.npc.level() instanceof net.minecraft.server.level.ServerLevel sl
					&& io.github.sotadevop.kingdomquest.kingdom.LordPlot.inAnyPlot(sl, to)) {
				return; // a patrol never goes through the lord's own plot
			}
			for (int dy = -3; dy <= 3; dy++) {
				if (io.github.sotadevop.kingdomquest.kingdom.Animals.inField(this.npc.level(), to.above(dy))) {
					return; // nor into the fields
				}
			}
			this.npc.getNavigation().moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0.7);
		}
	}

	static final class FollowLordGoal extends Goal {
		private final KingdomNpc npc;

		FollowLordGoal(KingdomNpc npc) {
			this.npc = npc;
			this.setFlags(EnumSet.of(Goal.Flag.MOVE));
		}

		private Player lord() {
			return this.npc.lord == null ? null : this.npc.level().getPlayerByUUID(this.npc.lord);
		}

		@Override
		public boolean canUse() {
			Player p = lord();
			// guards only when the horn called them; the guild's fighters unless they are home at their hall training
			boolean called = this.npc.role().equals("guard") ? this.npc.rallied : this.npc.post == 0;
			// one on horseback is taken along by his horse (Guild steers it)
			return called && !this.npc.isPassenger() && p != null && this.npc.getTarget() == null && p.distanceToSqr(this.npc) > 6 * 6;
		}

		@Override
		public void tick() {
			Player p = lord();
			if (p == null) {
				return;
			}
			if (p.distanceToSqr(this.npc) > 24 * 24 && !this.npc.role().equals("guard")) { // guards run the whole way
				this.npc.teleportTo(p.getX() + 1, p.getY(), p.getZ() + 1);
			} else {
				this.npc.getNavigation().moveTo(p, 1.1);
			}
		}
	}
}
