package io.github.sotadevop.kingdomquest.kingdom;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The items the kingdom's features are used with (user, 2026-12-13: "the mod gives you every item you can use when
 * unlocking that feature"): each comes with its unlock, into the inventory or, when that is full, at his feet; the
 * steward replaces the lost ones. He never gets a second one he already carries (in the inventory or the ender
 * chest). A new feature with an item adds one entry here and calls {@link #grant} where it unlocks.
 */
public final class Kit {
	/** One item: its name key, when he has earned it (any of his kingdoms), the stack and what counts as having it. */
	public record Entry(String key, Predicate<List<Settlement>> earned, Supplier<ItemStack> stack, Predicate<ItemStack> is) {
	}

	/** The kingdom map: from the first founding. */
	public static final Entry MAP = new Entry("item.kingdomquest.kingdom_map", owned -> !owned.isEmpty(),
			() -> new ItemStack(KingdomMap.ITEM), st -> st.is(KingdomMap.ITEM));
	/**
	 * The goat horn that calls the guild's fighters: from Guild 1. Marked as the kingdom's (user, 2026-12-14: a goat
	 * horn of his own is never taken when the kingdom's items are renewed).
	 */
	public static final Entry HORN = new Entry("item.minecraft.goat_horn",
			owned -> owned.stream().anyMatch(s -> s.level(Progression.GUILD) >= 1), () -> marked(new ItemStack(Items.GOAT_HORN), "horn"),
			st -> st.is(Items.GOAT_HORN) && isMarked(st, "horn"));
	private static final String MARK = "kingdomquest_kit";

	private static ItemStack marked(ItemStack st, String what) {
		net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
		tag.putString(MARK, what);
		st.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
		return st;
	}

	private static boolean isMarked(ItemStack st, String what) {
		net.minecraft.world.item.component.CustomData d = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
		return d != null && what.equals(d.copyTag().getStringOr(MARK, ""));
	}

	public static final List<Entry> ALL = List.of(MAP, HORN);

	private Kit() {
	}

	static boolean has(ServerPlayer player, Entry e) {
		return holds(player.getInventory(), e) || holds(player.getEnderChestInventory(), e);
	}

	private static boolean holds(Container c, Entry e) {
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack st = c.getItem(i);
			if (!st.isEmpty() && e.is().test(st)) {
				return true;
			}
		}
		return false;
	}

	/** Gives him the item unless he has it; true when he got one. A small notice says what came, no chat. */
	static boolean grant(ServerPlayer player, Entry e) {
		if (has(player, e)) {
			return false;
		}
		ItemStack st = e.stack().get();
		if (!player.getInventory().add(st)) {
			player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), st));
		}
		Settlements.notice(player, Component.translatable("kingdomquest.kit.got", Component.translatable(e.key())),
				Component.translatable("kingdomquest.kit." + e.key().substring(e.key().lastIndexOf('.') + 1)));
		return true;
	}

	/**
	 * "Get castle items" (user, 2026-12-14): the kingdom's own items he carries (inventory and ender chest) are taken
	 * and new ones given, one of each he has earned. Only the kingdom's: a goat horn or map of his own stays. Returns
	 * how many came.
	 */
	static int replace(MinecraftServer server, ServerPlayer player) {
		List<Settlement> owned = Settlements.all(server).stream().filter(s -> s.owner().equals(player.getUUID())).toList();
		for (Entry e : ALL) {
			take(player.getInventory(), e);
			take(player.getEnderChestInventory(), e);
		}
		int n = 0;
		for (Entry e : ALL) {
			if (e.earned().test(owned) && grant(player, e)) {
				n++;
			}
		}
		if (n == 0) {
			player.sendOverlayMessage(Component.translatable("kingdomquest.kit.none_missing"));
		}
		return n;
	}

	/** Takes every kingdom item from him (his last castle was removed); his own maps and horns stay. */
	static void takeAll(ServerPlayer player) {
		for (Entry e : ALL) {
			take(player.getInventory(), e);
			take(player.getEnderChestInventory(), e);
		}
	}

	private static void take(Container c, Entry e) {
		for (int i = 0; i < c.getContainerSize(); i++) {
			if (!c.getItem(i).isEmpty() && e.is().test(c.getItem(i))) {
				c.setItem(i, ItemStack.EMPTY);
			}
		}
	}

	/**
	 * Every 5 seconds: an item he has earned and was never given comes now, however it was earned (user, 2026-12-14:
	 * the horn didn't come when the kingdom was maxed by command). Remembered per item on his kingdoms, so a lost one
	 * only comes back through "Get castle items".
	 */
	static void tick(MinecraftServer server) {
		if (server.getTickCount() % 100 != 0) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			List<Settlement> owned = Settlements.all(server).stream().filter(s -> s.owner().equals(player.getUUID())).toList();
			if (owned.isEmpty()) {
				continue;
			}
			for (Entry e : ALL) {
				String flag = "kit|" + e.key();
				if (e.earned().test(owned) && owned.stream().noneMatch(s -> s.names().containsKey(flag))) {
					grant(player, e);
					Settlements.putState(server, owned.get(0).withName(flag, "1"));
				}
			}
		}
	}
}
