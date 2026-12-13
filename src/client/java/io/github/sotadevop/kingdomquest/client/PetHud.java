package io.github.sotadevop.kingdomquest.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * The pets that follow the lord, MMO style (user, 2026-12-13): a box per pet in the top left with its icon, name and
 * health. A fallen pet's box is greyed out and fills back up from the bottom as its minute runs; when it is full the
 * pet is back.
 */
public final class PetHud {
	private record Pet(String type, String name, boolean dead, float back, float health, long at) {
	}

	/** The minute a fallen pet needs (as on the server). */
	private static final float RESPAWN_MS = 60_000f;
	private static final int BOX = 20;
	private static final int ROW = 24;
	private static List<Pet> pets = List.of();

	private PetHud() {
	}

	/** The server's list of following pets (twice a second). */
	public static void update(String json) {
		List<Pet> out = new ArrayList<>();
		long now = System.currentTimeMillis();
		try {
			JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
			for (JsonElement e : arr) {
				JsonObject o = e.getAsJsonObject();
				out.add(new Pet(o.get("type").getAsString(), o.get("name").getAsString(), o.get("dead").getAsBoolean(), o.get("back").getAsFloat(),
						o.get("health").getAsFloat(), now));
			}
		} catch (RuntimeException e) {
			return;
		}
		pets = out;
	}

	public static void forget() {
		pets = List.of();
	}

	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		if (pets.isEmpty() || !ClientConfig.petHud() || mc.options.hideGui || mc.player == null) {
			return;
		}
		long now = System.currentTimeMillis();
		int x = 4;
		int y = 4;
		for (Pet p : pets) {
			// the frame and the pet's icon
			g.fill(x, y, x + BOX, y + BOX, 0xA0000000);
			g.fill(x, y, x + BOX, y + 1, 0x60FFFFFF);
			g.fill(x, y + BOX - 1, x + BOX, y + BOX, 0x60FFFFFF);
			g.fill(x, y, x + 1, y + BOX, 0x60FFFFFF);
			g.fill(x + BOX - 1, y, x + BOX, y + BOX, 0x60FFFFFF);
			g.item(new ItemStack(icon(p.type())), x + 2, y + 2);
			int textColor = 0xFFFFFFFF;
			if (p.dead()) {
				// greyed out; the clear part grows from the bottom as the pet comes back
				float back = Math.min(1f, p.back() + (now - p.at()) / RESPAWN_MS);
				int filled = Math.round((BOX - 2) * back);
				g.fill(x + 1, y + 1, x + BOX - 1, y + BOX - 1 - filled, 0xC0303030);
				g.fill(x + 1, y + BOX - 1 - filled, x + BOX - 1, y + BOX - 1, 0x50707070);
				g.fill(x + 1, y + BOX - 2 - filled, x + BOX - 1, y + BOX - 1 - filled, 0xC0FFFFFF); // the rising edge
				textColor = 0xFF9A9A9A;
			}
			g.text(mc.font, p.name(), x + BOX + 4, y + 2, textColor, true);
			// health under the name
			int bw = 50;
			int by = y + 13;
			g.fill(x + BOX + 4, by, x + BOX + 4 + bw, by + 3, 0xA0000000);
			if (!p.dead()) {
				int hw = Math.round(bw * Math.max(0f, Math.min(1f, p.health())));
				int col = p.health() > 0.5f ? 0xFF4CC24C : p.health() > 0.25f ? 0xFFE0B030 : 0xFFD04040;
				g.fill(x + BOX + 4, by, x + BOX + 4 + hw, by + 3, col);
			}
			y += ROW;
		}
	}

	private static Item icon(String type) {
		Item egg = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(type + "_spawn_egg"));
		return egg == null || egg == Items.AIR ? Items.LEAD : egg;
	}
}
