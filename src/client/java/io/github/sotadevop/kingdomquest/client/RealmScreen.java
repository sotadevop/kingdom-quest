package io.github.sotadevop.kingdomquest.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.sotadevop.kingdomquest.kingdom.ActionPayload;
import io.github.sotadevop.kingdomquest.kingdom.RealmPayload;
import io.github.sotadevop.kingdomquest.kingdom.AnimalLooks;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import io.github.sotadevop.kingdomquest.npc.KingdomNpc;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.DyeColor;

import java.util.ArrayList;
import java.util.List;

/**
 * The realm: a map of the land as the lord has seen it, with his settlements, the known villages and the roads
 * between them (drag to move, scroll to zoom, select two places and connect them, rename them, name the empire),
 * and a register of the current settlement: its plan from above, block by block, with every building marked
 * (the newest one highlighted) and its people and animals where they stand; then the lists of people (with a
 * button to change how they look) and animals.
 */
public class RealmScreen extends Screen {
	private static final int W = 440;
	private static final int H = 280;
	private static final String[] TABS = {"kingdomquest.realm.map", "kingdomquest.realm.buildings", "kingdomquest.realm.people",
			"kingdomquest.realm.animals"};
	private static int lastTab;

	/** {@code liege}: for a village sworn in the Fealty Ceremony, the settlement it is sworn to, else null. */
	private record Node(String key, String name, int x, int z, boolean settlement, int color, String liege, String about) {
	}

	/** A picture of the land from above: w x h cells of {@code step} blocks from (x0, z0), 16-bit colours, 0 = unknown. */
	private record Layer(int x0, int z0, int step, int w, int h, short[] px) {
	}

	private static Layer layer(JsonObject data, String key) {
		return data.has(key) ? layerOf(data.getAsJsonObject(key)) : null;
	}

	private static Layer layerOf(JsonObject o) {
		byte[] bytes = java.util.Base64.getDecoder().decode(o.get("data").getAsString());
		if (o.has("z")) {
			// the site's plan comes deflated (it covers the whole site, block by block)
			try (java.util.zip.InflaterInputStream in = new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(bytes))) {
				bytes = in.readAllBytes();
			} catch (java.io.IOException e) {
				return null;
			}
		}
		short[] px = new short[bytes.length / 2];
		for (int i = 0; i < px.length; i++) {
			px[i] = (short) ((bytes[i * 2] & 255) << 8 | bytes[i * 2 + 1] & 255);
		}
		return new Layer(o.get("x0").getAsInt(), o.get("z0").getAsInt(), o.get("step").getAsInt(), o.get("w").getAsInt(), o.get("h").getAsInt(), px);
	}

	private final JsonObject data;
	private final BlockPos heart;
	private final List<Node> nodes = new ArrayList<>();
	private final List<Button> themed = new ArrayList<>();
	/** The land around each place of the realm (user, 2026-12-14: castles can lie very far apart; the rest stays dark). */
	private final List<Layer> lands = new ArrayList<>();
	private final List<Identifier> landTexs = new ArrayList<>();
	private boolean painted;
	private final Layer plan;
	/** The two layers painted once into textures (user, 2026-11-18: the map was laggy when drawn cell by cell every frame). */
	private Identifier planTex;
	private static int serial;
	/** What the two maps show: {pixels per block, centre x, centre z} for the realm map and the settlement plan. */
	private final double[][] view = new double[2][];
	private int tab = lastTab;
	/** First row (or row of cards) shown in the people and animal lists; the mouse wheel moves it. */
	private int scroll;
	/** People as cards with their 3D figure instead of rows (user, 2026-11-18; the default since 2026-11-25); remembered while the game runs. */
	private static boolean cards = true;
	/** The Animals tab shows his pets instead of the castle's animals (user, 2026-12-13); remembered while the game runs. */
	private static boolean petsView;
	/** The People tab shows his guild fighters instead of the castle's people (user, 2026-12-13). */
	private static boolean guardView;
	/** The person whose look is being chosen (the skin picker is shown over the list), or null. */
	private String picking;
	/** The animal whose look is being chosen, and which part of it (coat, collar). */
	private String pickingAnimal;
	private int pickPart;
	private int pickScroll;
	/** Arms for the chosen look: 0 as the skin is made, 1 wide, 2 slim. */
	private int pickArms;
	private String status;
	/** Stand-in figures for the 3D views, one per look (not in the world). */
	private final java.util.Map<Integer, KingdomNpc> models = new java.util.HashMap<>();
	private String selA;
	private String selB;
	private EditBox empire;
	private EditBox rename;
	private int left;
	private int top;
	/**
	 * Who shows the realm (user, 2026-12-13): the architect (map to connect roads, buildings), the steward (map with
	 * travel, names and finding villages, people, animals) or the kingdom map item (everything but building roads and
	 * finding villages). The same layout everywhere, so the hands know where things are.
	 */
	private String mode;
	/** The screen to go back to (the architect's book, the steward), or null when the realm is the top screen. */
	private Screen parent;

	public RealmScreen(RealmPayload payload, BlockPos heart) {
		super(Component.translatable("kingdomquest.realm.title"));
		this.data = JsonParser.parseString(payload.json()).getAsJsonObject();
		// the kingdom the map shows, as the server sent it: the realm opened with the map item before any kingdom menu
		// knew no heart (0, 0, 0), so the server found no kingdom and every travel and visit did nothing (user,
		// 2026-12-13: "teleport only works later or after a restart")
		this.heart = this.data.has("hy") ? new BlockPos(this.data.get("hx").getAsInt(), this.data.get("hy").getAsInt(), this.data.get("hz").getAsInt())
				: heart;
		this.mode = this.data.has("mode") ? this.data.get("mode").getAsString() : "item";
		for (JsonElement e : arr("pets")) {
			// a pet in the lists: known by its kind, named by its kind until adopted
			JsonObject o = e.getAsJsonObject();
			String type = o.get("type").getAsString();
			o.addProperty("uuid", "pet:" + type);
			o.addProperty("pet", true);
			if (o.get("name").getAsString().isEmpty()) {
				o.addProperty("name", kindName(type));
			}
		}
		for (JsonElement e : arr("guard")) {
			JsonObject o = e.getAsJsonObject();
			o.addProperty("uuid", "guard:" + o.get("ally").getAsString());
		}
		if (this.data.has("lands")) {
			for (JsonElement e : this.data.getAsJsonArray("lands")) {
				Layer l = layerOf(e.getAsJsonObject());
				if (l != null) {
					this.lands.add(l);
				}
			}
		} else if (layer(this.data, "map") != null) {
			this.lands.add(layer(this.data, "map"));
		}
		this.plan = layer(this.data, "plan");
		for (JsonElement e : arr("settlements")) {
			JsonObject o = e.getAsJsonObject();
			this.nodes.add(new Node(o.get("id").getAsString(), o.get("name").getAsString(), o.get("x").getAsInt(), o.get("z").getAsInt(), true,
					o.get("color").getAsInt(), null, null));
		}
		for (JsonElement e : arr("villages")) {
			JsonObject o = e.getAsJsonObject();
			String liege = o.has("liege") ? o.get("liege").getAsString() : null;
			this.nodes.add(new Node(o.get("key").getAsString(), o.get("name").getAsString(), o.get("x").getAsInt(), o.get("z").getAsInt(), false,
					liege == null ? -1 : o.get("color").getAsInt(), liege, liege == null ? null : Component.translatable("kingdomquest.realm.vassal_of", liege,
							o.get("day").getAsInt(), o.get("villagers").getAsInt()).getString()));
		}
	}

	/** Opens (or refreshes) the screen; the heart is the settlement whose menu it came from. */
	public static void open(RealmPayload payload) {
		Minecraft mc = Minecraft.getInstance();
		RealmScreen r = shown;
		BlockPos heart = r != null ? r.heart : KingdomScreen.lastHeart();
		RealmScreen next = new RealmScreen(payload, heart);
		next.parent = r != null ? r.parent : Nav.take();
		if (r == null && "keeper".equals(next.mode)) {
			petsView = true; // the Pet Keeper shows the pets
		}
		if (r != null) {
			next.mode = r.mode; // a refresh after an action: the same view
			next.tab = r.tab;
			next.scroll = r.scroll;
			next.placeScroll = r.placeScroll;
			if (next.hereId().equals(r.hereId())) {
				next.selA = r.selA;
				next.selB = r.selB;
				next.view[0] = r.view[0];
				next.view[1] = r.view[1];
				next.whole = r.whole;
				next.pickedTrack = r.pickedTrack;
				next.listScroll = r.listScroll;
			}
		}
		mc.setScreenAndShow(next);
	}

	private JsonArray arr(String key) {
		return this.data.has(key) ? this.data.getAsJsonArray(key) : new JsonArray();
	}

	private void send(String action) {
		ClientPlayNetworking.send(new ActionPayload(this.heart, action));
	}

	private Node node(String key) {
		return this.nodes.stream().filter(n -> n.key().equals(key)).findFirst().orElse(null);
	}

	/** The realm screen on display (refreshed in place when the server answers an action). */
	private static RealmScreen shown;

	static void forget() {
		shown = null;
	}

	@Override
	public void onClose() {
		shown = null;
		super.onClose();
	}

	/** Back one level: to the architect or the steward the realm was opened from. */
	private void back() {
		shown = null;
		this.minecraft.setScreenAndShow(this.parent);
	}

	/** The tabs this view shows: 0 map, 1 buildings, 2 people, 3 animals. */
	private int[] tabs() {
		return switch (this.mode) {
			case "architect" -> new int[] {0, 1};
			case "steward" -> new int[] {0, 2, 3};
			case "keeper" -> new int[] {3};
			default -> new int[] {0, 1, 2, 3};
		};
	}

	private boolean architect() {
		return "architect".equals(this.mode);
	}

	private boolean steward() {
		return "steward".equals(this.mode);
	}

	@Override
	public void removed() {
		super.removed();
		TextureManager tm = Minecraft.getInstance().getTextureManager();
		List<Identifier> all = new ArrayList<>(this.landTexs);
		all.add(this.planTex);
		for (Identifier id : all) {
			if (id != null) {
				tm.release(id);
			}
		}
		this.landTexs.clear();
		this.planTex = null;
		this.painted = false;
	}

	/** The layers' textures, painted when first needed (again after another screen was shown over this one). */
	private void paintLayers() {
		if (!this.painted) {
			this.painted = true;
			int n = ++serial; // each screen its own textures: a refreshed screen is built before the old one goes
			for (int i = 0; i < this.lands.size(); i++) {
				this.landTexs.add(paint(this.lands.get(i), "realm/land_" + n + "_" + i));
			}
			this.planTex = paint(this.plan, "realm/plan_" + n);
		}
	}

	/** Paints a layer into a texture once: a pixel per cell, unknown land transparent. */
	private static int colourAt(Layer l, int i, int j) {
		int c = l.px()[Math.clamp(j, 0, l.h() - 1) * l.w() + Math.clamp(i, 0, l.w() - 1)] & 0xFFFF;
		return c == 0 ? 0 : argb(c);
	}

	/** The colour between four known pixels, weighted by nearness; unknown (dark) ones don't count. */
	private static int smooth(Layer l, double x, double y) {
		int i0 = (int) Math.floor(x), j0 = (int) Math.floor(y);
		double fx = x - i0, fy = y - j0;
		double a = 0, r = 0, g = 0, b = 0, wsum = 0;
		for (int dj = 0; dj <= 1; dj++) {
			for (int di = 0; di <= 1; di++) {
				int c = colourAt(l, i0 + di, j0 + dj);
				if (c == 0) {
					continue;
				}
				double wt = (di == 0 ? 1 - fx : fx) * (dj == 0 ? 1 - fy : fy);
				a += wt * (c >>> 24);
				r += wt * (c >> 16 & 0xFF);
				g += wt * (c >> 8 & 0xFF);
				b += wt * (c & 0xFF);
				wsum += wt;
			}
		}
		if (wsum < 1e-6) {
			return 0;
		}
		return (int) Math.round(a / wsum) << 24 | (int) Math.round(r / wsum) << 16 | (int) Math.round(g / wsum) << 8 | (int) Math.round(b / wsum);
	}

	private static Identifier paint(Layer l, String path) {
		if (l == null || l.w() <= 0 || l.h() <= 0) {
			return null;
		}
		// the land far from the castle is known only every 4 blocks: drawn smooth, like a painted map, instead of in
		// big squares (user, 2026-12-14); the castle's own plan (one pixel per block) stays sharp
		int up = l.step() >= 4 ? 4 : 1;
		while (up > 1 && Math.max(l.w(), l.h()) * up > 1024) {
			up /= 2;
		}
		int w = l.w() * up, h = l.h() * up;
		NativeImage img = new NativeImage(w, h, true);
		for (int j = 0; j < h; j++) {
			for (int i = 0; i < w; i++) {
				img.setPixel(i, j, up == 1 ? colourAt(l, i, j) : smooth(l, (i + 0.5) / up - 0.5, (j + 0.5) / up - 0.5));
			}
		}
		Identifier id = Identifier.fromNamespaceAndPath("kingdomquest", path);
		DynamicTexture tex = new DynamicTexture(() -> "kingdomquest " + path, img);
		tex.upload();
		Minecraft.getInstance().getTextureManager().register(id, tex);
		return id;
	}

	@Override
	protected void init() {
		shown = this;
		this.left = (this.width - W) / 2;
		this.top = (this.height - H) / 2;
		this.themed.clear();
		int[] shownTabs = tabs();
		if (java.util.Arrays.stream(shownTabs).noneMatch(t -> t == this.tab)) {
			this.tab = shownTabs[0];
		}
		int tabW = (W - 16 - (shownTabs.length - 1) * 2) / shownTabs.length;
		for (int k = 0; k < shownTabs.length; k++) {
			int index = shownTabs[k];
			Button b = Button.builder(Component.translatable(TABS[index]), btn -> {
				this.tab = index;
				lastTab = index;
				this.scroll = 0;
				this.picking = null;
				this.pickingAnimal = null;
				this.rebuildWidgets();
			}).bounds(this.left + 8 + k * (tabW + 2), this.top + 22, tabW, 18).build();
			b.active = index != this.tab && (!this.whole || index == 0);
			if (this.whole && index != 0) {
				b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("kingdomquest.realm.pick_castle")));
			}
			this.themed.add(this.addRenderableWidget(b));
		}
		if (this.whole && this.tab != 0) {
			this.tab = 0;
		}
		// the castle selector (user, 2026-12-14): which castle the map, Buildings, People and Animals show
		if (!"keeper".equals(this.mode)) {
			int sx = this.left + 8 + this.font.width(this.title) + 10;
			this.themed.add(this.addRenderableWidget(Button.builder(Component.literal(Text.fit(this.font, selectorLabel(), SELECTOR_W - 16) + " \u25BE"),
					b -> this.selectorOpen = !this.selectorOpen).bounds(sx, this.top + 3, SELECTOR_W, 16).build()));
		}
		int fy = this.top + H - 24;
		if (this.tab <= 1) {
			// zoom and "back to me" in the map's corner
			int bx = mapX0() + mapW() - 16;
			this.themed.add(this.addRenderableWidget(Button.builder(Component.literal("+"), b -> zoom(1.5, mapX0() + mapW() / 2.0, mapY0() + mapH() / 2.0))
					.bounds(bx, mapY0(), 16, 16).build()));
			this.themed.add(this.addRenderableWidget(Button.builder(Component.literal("-"), b -> zoom(1 / 1.5, mapX0() + mapW() / 2.0, mapY0() + mapH() / 2.0))
					.bounds(bx, mapY0() + 18, 16, 16).build()));
			this.themed.add(this.addRenderableWidget(Button.builder(Component.literal("o"), b -> this.view[this.tab] = null)
					.bounds(bx, mapY0() + 36, 16, 16).build()));
		}
		if (this.tab == 0 && architect()) {
			// the architect's map: pick two places and connect them with a road
			Node a = this.selA == null ? null : node(this.selA);
			Node b2 = this.selB == null ? null : node(this.selB);
			this.themed.add(this.addRenderableWidget(connectButton(a, b2, this.left + 8, fy)));
		} else if (this.tab == 0) {
			this.empire = new EditBox(this.font, this.left + W - 8 - 150, this.top + 4, 150, 14, Component.translatable("kingdomquest.realm.empire"));
			this.empire.setMaxLength(32);
			this.empire.setValue(this.data.get("empire").getAsString());
			this.addRenderableWidget(this.empire);
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable("kingdomquest.realm.save_empire"),
					b -> send("realm_empire|" + this.empire.getValue())).bounds(this.left + W - 8 - 150 - 44, this.top + 3, 40, 16).build()));
			Node a = this.selA == null ? null : node(this.selA);
			Node b2 = this.selB == null ? null : node(this.selB);
			int rx = this.left + 8;
			// finding villages and building roads are the map's (user, 2026-12-14), around the castle picked above
			Button find = Button.builder(Component.translatable("kingdomquest.realm.find"), b -> send("realm_find")).bounds(rx, fy, 76, 18).build();
			find.active = !this.whole;
			if (this.whole) {
				find.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("kingdomquest.realm.pick_castle")));
			}
			this.themed.add(this.addRenderableWidget(find));
			rx += 80;
			this.rename = new EditBox(this.font, rx, fy + 2, 90, 14, Component.translatable("kingdomquest.realm.name"));
			this.rename.setMaxLength(32);
			Node sel = this.selB != null ? b2 : a;
			this.rename.setValue(sel == null ? "" : sel.name());
			this.rename.active = sel != null;
			this.addRenderableWidget(this.rename);
			Button save = Button.builder(Component.translatable("kingdomquest.realm.rename"), b -> {
				Node n = this.selB != null ? node(this.selB) : node(this.selA);
				if (n != null) {
					send(n.settlement() ? "realm_rename|" + n.key() + "|" + this.rename.getValue()
							: "realm_vname|" + n.key().substring(2) + "|" + this.rename.getValue());
				}
			}).bounds(rx + 94, fy, 44, 18).build();
			save.active = sel != null;
			this.themed.add(this.addRenderableWidget(save));
			// fast travel with the Dimension Globe of Sota Tweaks (the server checks the globe is carried)
			if (this.data.has("globe") && this.data.get("globe").getAsBoolean()) {
				Button travel = Button.builder(Component.translatable("kingdomquest.realm.travel"), b -> {
					Node n = this.selB != null ? node(this.selB) : node(this.selA);
					if (n != null) {
						send("realm_travel|" + n.key());
						this.onClose();
					}
				}).bounds(rx + 142, fy, 54, 18).build();
				travel.active = sel != null;
				this.themed.add(this.addRenderableWidget(travel));
			}
			this.themed.add(this.addRenderableWidget(connectButton(a, b2, rx + 200, fy)));
		} else if (this.tab == 1) {
			// the yellow (people) and pink (animal) dots on the plan, each on or off
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable(ClientConfig.peopleDots()
					? "kingdomquest.realm.people_dots_on" : "kingdomquest.realm.people_dots_off"), b -> {
				ClientConfig.setPeopleDots(!ClientConfig.peopleDots());
				this.rebuildWidgets();
			}).bounds(this.left + 8, fy, 100, 18).build()));
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable(ClientConfig.soldierDots()
					? "kingdomquest.realm.soldier_dots_on" : "kingdomquest.realm.soldier_dots_off"), b -> {
				ClientConfig.setSoldierDots(!ClientConfig.soldierDots());
				this.rebuildWidgets();
			}).bounds(this.left + 112, fy, 100, 18).build()));
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable(ClientConfig.animalDots()
					? "kingdomquest.realm.animal_dots_on" : "kingdomquest.realm.animal_dots_off"), b -> {
				ClientConfig.setAnimalDots(!ClientConfig.animalDots());
				this.rebuildWidgets();
			}).bounds(this.left + 216, fy, 100, 18).build()));
		} else if (this.tab == 2 && this.picking != null) {
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> {
				this.picking = null;
				this.status = null;
				this.rebuildWidgets();
			}).bounds(this.left + 8, fy, 50, 18).build()));
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable("kingdomquest.realm.arms." + this.pickArms), b -> {
				this.pickArms = (this.pickArms + 1) % 3;
				this.rebuildWidgets();
			}).bounds(this.left + 62, fy, 96, 18).tooltip(net.minecraft.client.gui.components.Tooltip.create(
					Component.translatable("kingdomquest.realm.arms_hint"))).build()));
			if (solo()) {
				this.themed.add(this.addRenderableWidget(Button.builder(Component.literal("+"), b -> openSkinFolder())
						.bounds(this.left + 162, fy, 20, 18).tooltip(net.minecraft.client.gui.components.Tooltip.create(
								Component.translatable("kingdomquest.realm.add_skins"))).build()));
			}
		} else if (this.tab == 3 && this.pickingAnimal != null) {
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> {
				this.pickingAnimal = null;
				this.rebuildWidgets();
			}).bounds(this.left + 8, fy, 50, 18).build()));
			JsonObject an = animalById(this.pickingAnimal);
			JsonArray parts = an == null ? new JsonArray() : an.getAsJsonArray("looks");
			if (parts.size() > 1) {
				// coat or collar: which part the figures show
				this.themed.add(this.addRenderableWidget(Button.builder(partName(parts.get(this.pickPart % parts.size()).getAsJsonObject()
						.get("part").getAsString()), b -> {
					this.pickPart = (this.pickPart + 1) % parts.size();
					this.pickScroll = 0;
					this.rebuildWidgets();
				}).bounds(this.left + 62, fy, 96, 18).build()));
			}
		} else if (this.tab == 2 || this.tab == 3) {
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable(cards ? "kingdomquest.realm.as_list" : "kingdomquest.realm.as_cards"), b -> {
				cards = !cards;
				this.scroll = 0;
				this.rebuildWidgets();
			}).bounds(this.left + 8, fy, 70, 18).build()));
			if (this.tab == 2) {
				// the castle's people or his own guard (the guild's fighters)
				Button castle = Button.builder(Component.translatable("kingdomquest.realm.castle_people"), b -> {
					guardView = false;
					this.scroll = 0;
					this.rebuildWidgets();
				}).bounds(this.left + 82, fy, 84, 18).build();
				castle.active = guardView;
				this.themed.add(this.addRenderableWidget(castle));
				Button guard = Button.builder(Component.translatable("kingdomquest.realm.my_guard"), b -> {
					guardView = true;
					this.scroll = 0;
					this.rebuildWidgets();
				}).bounds(this.left + 168, fy, 64, 18).build();
				guard.active = !guardView;
				this.themed.add(this.addRenderableWidget(guard));
			}
			if (this.tab == 3) {
				// the castle's animals or his own pets, side by side like tabs
				Button castle = Button.builder(Component.translatable("kingdomquest.realm.castle_animals"), b -> {
					petsView = false;
					this.scroll = 0;
					this.rebuildWidgets();
				}).bounds(this.left + 82, fy, 84, 18).build();
				castle.active = petsView;
				this.themed.add(this.addRenderableWidget(castle));
				Button pets = Button.builder(Component.translatable("kingdomquest.realm.my_pets"), b -> {
					petsView = true;
					this.scroll = 0;
					this.rebuildWidgets();
				}).bounds(this.left + 168, fy, 64, 18).build();
				pets.active = !petsView;
				this.themed.add(this.addRenderableWidget(pets));
			}
		}
		// Done closes; Back goes to where the realm was opened from (user, 2026-12-13)
		this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> this.onClose())
				.bounds(this.left + W - 8 - 60, fy, 60, 18).build()));
		if (this.parent != null) {
			this.themed.add(this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> back())
					.bounds(this.left + W - 8 - 60 - 4 - 50, fy, 50, 18).build()));
		}
	}

	/** Connect the two places picked on the map with a road (the architect's). */
	private Button connectButton(Node a, Node b2, int x, int fy) {
		Button connect = Button.builder(Component.translatable("kingdomquest.realm.connect"), b -> {
			Node from = node(this.selA);
			Node to = node(this.selB);
			if (from != null && to != null && !from.settlement() && to.settlement()) {
				Node t = from;
				from = to;
				to = t;
			}
			if (from != null && to != null) {
				send("realm_link|" + from.key() + "|" + to.key());
			}
		}).bounds(x, fy, 80, 18).build();
		connect.active = a != null && b2 != null && (a.settlement() || b2.settlement());
		if (a != null && b2 != null && !a.settlement() && !b2.settlement()) {
			connect.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("kingdomquest.realm.road_castle")));
		}
		return connect;
	}

	private static final String[] LOOKS = {"Steve", "Alex", "Ari", "Efe", "Kai", "Makena", "Noor", "Sunny", "Zuri"};
	private static final int ROW_H = 16;
	private static final int CARD_GAP = 4;
	// room for two rows of buttons (user, 2026-11-26: three in one row were cut off), and two rows of cards on the page
	// (user, 2026-11-29: at 112 only one row fitted, so the list looked like five people)
	private static final int CARD_H = 98;
	private static final int CELL_W = 58;
	private static final int CELL_H = 82;

	private boolean lord() {
		return this.data.has("lord") && this.data.get("lord").getAsBoolean();
	}

	private boolean solo() {
		return this.data.has("solo") && this.data.get("solo").getAsBoolean();
	}

	/** Guards all wear the same face and armor: their look is not changed one by one. */
	private static boolean fixedLook(JsonObject person) {
		return person.has("guard") && person.get("guard").getAsBoolean() || "Guard".equals(person.get("role").getAsString());
	}

	private boolean canChange(JsonObject person) {
		return lord() && !fixedLook(person);
	}

	/** The actions on a person or animal for the lord: a new look (not guards), a new name, go there. */
	private List<String> actions(JsonObject o, boolean people) {
		List<String> out = new ArrayList<>();
		if (!lord()) {
			return out;
		}
		if (o.has("ally")) {
			// one of his guild fighters: call him, or send him back to the hall and go to him
			if (o.get("here").getAsBoolean()) {
				out.add("home");
				out.add("go");
			} else {
				out.add("call");
			}
			return out;
		}
		if (o.has("pet")) {
			// a pet: first row call or send home, armour; then look, name, go
			if (!o.get("adopted").getAsBoolean()) {
				if (o.get("open").getAsBoolean() && "keeper".equals(this.mode)) {
					out.add("adopt");
				}
				return out;
			}
			boolean here = o.get("here").getAsBoolean();
			out.add("follow".equals(o.get("mode").getAsString()) ? "home" : "call");
			if (o.get("armour").getAsBoolean()) {
				out.add("armour");
			}
			if (here && o.has("looks") && !o.getAsJsonArray("looks").isEmpty()) {
				out.add("look");
			}
			out.add("name");
			if (here) {
				out.add("go");
			}
			return out;
		}
		if (people && canChange(o) || !people && o.has("looks") && !o.getAsJsonArray("looks").isEmpty()) {
			out.add("look");
		}
		if (o.has("uuid")) {
			out.add("name");
			out.add("go");
		}
		return out;
	}

	/** Draws the action buttons of one person or animal side by side in {@code x0..x1}. */
	private void drawActions(GuiGraphicsExtractor g, List<String> acts, int x0, int x1, int y, int h, int mouseX, int mouseY, boolean rowOver, Theme t) {
		if (acts.isEmpty()) {
			return;
		}
		int w = (x1 - x0) / acts.size();
		for (int i = 0; i < acts.size(); i++) {
			int bx = x0 + i * w;
			boolean on = rowOver && mouseX >= bx && mouseX < bx + w - 2 && mouseY >= y && mouseY < y + h;
			Ui.roundedFill(g, bx, y, w - 2, h, 2, on ? 0x70FFFFFF : 0x38FFFFFF);
			String label = Component.translatable("kingdomquest.realm.act_" + acts.get(i)).getString();
			g.text(this.font, Text.fit(this.font, label, w - 6), bx + (w - 2 - Math.min(this.font.width(label), w - 6)) / 2, y + (h - 8) / 2, t.text(), false);
		}
	}

	/** A card's buttons: with three, the first gets the upper row to itself and the others share the lower one. */
	private static int[][] cardBoxes(int n, int x0, int x1, int yLast) {
		int[][] out = new int[n][];
		// three: one on top and two below; four or five (a pet's): two on top, the rest below
		int first = n == 3 ? 1 : n >= 4 ? 2 : 0;
		for (int i = 0; i < first; i++) {
			int w = (x1 - x0) / first;
			out[i] = new int[] {x0 + i * w, yLast - 14, w - 2, 12};
		}
		int m = n - first;
		for (int i = 0; i < m; i++) {
			int w = (x1 - x0) / Math.max(1, m);
			out[first + i] = new int[] {x0 + i * w, yLast, w - 2, 12};
		}
		return out;
	}

	private void drawCardActions(GuiGraphicsExtractor g, List<String> acts, int x0, int x1, int yLast, int mouseX, int mouseY, boolean over, Theme t) {
		int[][] boxes = cardBoxes(acts.size(), x0, x1, yLast);
		for (int i = 0; i < acts.size(); i++) {
			int[] b = boxes[i];
			boolean on = over && mouseX >= b[0] && mouseX < b[0] + b[2] && mouseY >= b[1] && mouseY < b[1] + b[3];
			Ui.roundedFill(g, b[0], b[1], b[2], b[3], 2, on ? 0x70FFFFFF : 0x38FFFFFF);
			String label = Component.translatable("kingdomquest.realm.act_" + acts.get(i)).getString();
			int tw = Math.min(this.font.width(label), b[2] - 4);
			g.text(this.font, Text.fit(this.font, label, b[2] - 4), b[0] + (b[2] - tw) / 2, b[1] + 2, t.text(), false);
		}
	}

	private static String cardActionAt(List<String> acts, int x0, int x1, int yLast, double mx, double my) {
		int[][] boxes = cardBoxes(acts.size(), x0, x1, yLast);
		for (int i = 0; i < acts.size(); i++) {
			int[] b = boxes[i];
			if (mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3]) {
				return acts.get(i);
			}
		}
		return null;
	}

	/** Which action sits at {@code mx} in {@code x0..x1}, or null. */
	private static String actionAt(List<String> acts, int x0, int x1, double mx) {
		if (acts.isEmpty() || mx < x0 || mx >= x1) {
			return null;
		}
		int i = (int) ((mx - x0) / ((x1 - x0) / acts.size()));
		return i >= 0 && i < acts.size() ? acts.get(i) : null;
	}

	/** Runs an action of a person or animal from the lists. */
	private void act(String action, JsonObject o, boolean people) {
		if (o.has("ally")) {
			send("realm_guard|" + action + "|" + o.get("ally").getAsString());
			if (action.equals("go")) {
				this.onClose();
			}
			return;
		}
		if (o.has("pet")) {
			String type = o.get("type").getAsString();
			switch (action) {
				case "name" -> this.minecraft.setScreenAndShow(new NameScreen(new io.github.sotadevop.kingdomquest.kingdom.NamePayload(this.heart,
						"pet_" + type, o.get("name").getAsString())));
				case "go" -> {
					send("realm_pet|go|" + type);
					this.onClose();
				}
				case "look" -> {
					this.pickingAnimal = "pet:" + type;
					this.pickPart = 0;
					this.pickScroll = 0;
					this.rebuildWidgets();
				}
				default -> send("realm_pet|" + action + "|" + type);
			}
			return;
		}
		switch (action) {
			case "look" -> {
				if (!people) {
					this.pickingAnimal = o.get("uuid").getAsString();
					this.pickPart = 0;
					this.pickScroll = 0;
					this.rebuildWidgets();
					return;
				}
				this.picking = o.get("uuid").getAsString();
				this.pickScroll = 0;
				int arms = KingdomNpc.skinArms(o.get("skin").getAsInt());
				this.pickArms = arms == 3 ? 0 : arms;
				this.status = null;
				CustomSkins.rescan();
				this.rebuildWidgets();
			}
			case "name" -> this.minecraft.setScreenAndShow(new NameScreen(new io.github.sotadevop.kingdomquest.kingdom.NamePayload(this.heart,
					(people ? "npc|" : "mob|") + o.get("uuid").getAsString(), o.get("name").getAsString())));
			case "go" -> {
				send("realm_goto|" + o.get("uuid").getAsString() + "|" + o.get("x").getAsInt() + "|" + o.get("z").getAsInt());
				this.onClose();
			}
			default -> {
			}
		}
	}

	/** Rows of the list that fit under its header. */
	private int listRows() {
		return (mapH() - 14) / ROW_H;
	}

	private int rowTop(int i) {
		return mapY0() + 14 + i * ROW_H;
	}

	private int cardCols() {
		return Math.max(1, (mapW() + CARD_GAP) / (76 + CARD_GAP));
	}

	private int cardW() {
		return (mapW() - (cardCols() - 1) * CARD_GAP) / cardCols();
	}

	private int cardRows() {
		return Math.max(1, (mapH() + CARD_GAP) / (CARD_H + CARD_GAP));
	}

	/** Column edges of the list: name, role, where, look (the look column only for the lord's people). */
	private int[] columns(boolean people) {
		int lookW = lord() ? (!people && petsView ? 170 : 96) : 0; // the actions: look, name, go (a pet's up to five)
		int whereW = 74;
		int rest = mapW() - lookW - whereW - 12;
		int nameW = rest * 11 / 20;
		int x = mapX0() + 3;
		return new int[] {x, x + nameW + 4, mapX0() + mapW() - lookW - whereW, mapX0() + mapW() - lookW, mapX0() + mapW()};
	}

	private final java.util.Map<String, net.minecraft.world.entity.LivingEntity> animals = new java.util.HashMap<>();

	/** An animal's figure for its card (user, 2026-11-25: the animals as cards like the people). */
	private net.minecraft.world.entity.LivingEntity animal(String type) {
		return this.animals.computeIfAbsent(type, k -> {
			Minecraft mc = Minecraft.getInstance();
			net.minecraft.world.entity.EntityType<?> et = mc.level == null ? null
					: net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(k));
			net.minecraft.world.entity.Entity e = et == null ? null : et.create(mc.level, net.minecraft.world.entity.EntitySpawnReason.LOAD);
			if (e instanceof net.minecraft.world.entity.LivingEntity le) {
				le.setId(-2_000_000 - this.animals.size());
				return le;
			}
			return null;
		});
	}

	private KingdomNpc model(int skin) {
		return this.models.computeIfAbsent(skin, k -> {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) {
				return null;
			}
			KingdomNpc n = new KingdomNpc(KingdomNpc.TYPE, mc.level);
			n.setId(-1_000_000 - this.models.size()); // the renderer reads the id (held items); never one of the world's
			n.setSkin(k);
			return n;
		});
	}

	/** The looks to choose from: the nine vanilla skins and (single player) the skins in the folder. */
	private List<int[]> looks() {
		List<int[]> out = new ArrayList<>();
		// first the region's own people of the same sex as the one being changed (the generated skins), then the
		// nine vanilla skins and the folder's
		JsonObject p = this.picking == null ? null : person(this.picking);
		int now = p == null ? -1 : KingdomNpc.skinBase(p.get("skin").getAsInt());
		if (io.github.sotadevop.kingdomquest.npc.Folk.generated(now)) {
			int region = io.github.sotadevop.kingdomquest.npc.Folk.regionOf(now);
			boolean female = io.github.sotadevop.kingdomquest.npc.Folk.female(io.github.sotadevop.kingdomquest.npc.Folk.outfitOf(now));
			for (int o = 0; o < io.github.sotadevop.kingdomquest.npc.Folk.OUTFITS; o++) {
				if (io.github.sotadevop.kingdomquest.npc.Folk.female(o) != female || o == io.github.sotadevop.kingdomquest.npc.Folk.GUARD) {
					continue;
				}
				for (int v = 0; v < io.github.sotadevop.kingdomquest.npc.Folk.VARIANTS; v++) {
					out.add(new int[] {io.github.sotadevop.kingdomquest.npc.Folk.skin(region, o, v)});
				}
			}
		}
		for (int i = 0; i < LOOKS.length; i++) {
			out.add(new int[] {i});
		}
		if (solo()) {
			for (CustomSkins.Skin sk : CustomSkins.all()) {
				out.add(new int[] {sk.id()});
			}
		}
		return out;
	}

	private static final String[] OUTFIT_NAMES = {"Guard", "Peasant", "Smith", "Burgher", "Scholar", "Craftsman", "Captain", "Housewife",
			"Working woman", "Cook"};

	private String lookName(int base) {
		if (base < LOOKS.length) {
			return LOOKS[base];
		}
		if (io.github.sotadevop.kingdomquest.npc.Folk.generated(base)) {
			return OUTFIT_NAMES[io.github.sotadevop.kingdomquest.npc.Folk.outfitOf(base)] + " " + (base % io.github.sotadevop.kingdomquest.npc.Folk.VARIANTS + 1);
		}
		CustomSkins.Skin sk = CustomSkins.get(base);
		return sk == null ? "?" : sk.name();
	}

	private int pickCols() {
		return Math.max(1, (mapW() - 8) / CELL_W);
	}

	private int pickRows() {
		return Math.max(1, (mapH() - 16) / CELL_H);
	}

	private void openSkinFolder() {
		try {
			java.nio.file.Files.createDirectories(CustomSkins.folder());
			com.mojang.blaze3d.Blaze3D.openPath(CustomSkins.folder());
		} catch (java.io.IOException | RuntimeException e) {
			this.status = Component.translatable("kingdomquest.realm.folder_failed", CustomSkins.folder().toString()).getString();
		}
	}

	@Override
	public void onFilesDrop(List<java.nio.file.Path> files) {
		if (this.tab == 2 && solo()) {
			int n = CustomSkins.add(files);
			this.status = Component.translatable("kingdomquest.realm.skins_added", n).getString();
		}
	}

	/** His pets; at the Pet Keeper also the kinds he can adopt and those still to come. */
	private JsonArray pets() {
		if ("keeper".equals(this.mode)) {
			return arr("pets");
		}
		JsonArray out = new JsonArray();
		for (JsonElement e : arr("pets")) {
			if (e.getAsJsonObject().get("adopted").getAsBoolean()) {
				out.add(e);
			}
		}
		return out;
	}

	/** A pet kind's name: "Dog" for the wolf, else the game's own name of the animal. */
	private static String kindName(String type) {
		String own = "kingdomquest.pet.kind." + type;
		return net.minecraft.locale.Language.getInstance().has(own) ? Component.translatable(own).getString()
				: Component.translatable("entity.minecraft." + type).getString();
	}

	/** Where an animal is; for a pet whether it follows, is at home, is coming back, or can be adopted. */
	private String whereNow(JsonObject o) {
		if (o.has("ally")) {
			return Component.translatable(o.get("here").getAsBoolean() ? "kingdomquest.realm.guard_with_you" : "kingdomquest.realm.guard_at_hall").getString();
		}
		if (!o.has("pet")) {
			return direction(o.get("x").getAsInt(), o.get("z").getAsInt());
		}
		if (!o.get("adopted").getAsBoolean()) {
			return o.get("open").getAsBoolean() ? Component.translatable("kingdomquest.realm.pet_adopt").getString()
					: Component.translatable("kingdomquest.realm.pet_locked", o.get("level").getAsInt()).getString();
		}
		if (o.get("left").getAsInt() > 0) {
			return Component.translatable("kingdomquest.realm.pet_back_in", o.get("left").getAsInt()).getString();
		}
		return Component.translatable("follow".equals(o.get("mode").getAsString()) ? "kingdomquest.realm.pet_follows" : "kingdomquest.realm.pet_home").getString();
	}

	private JsonObject animalById(String uuid) {
		for (JsonElement e : arr(uuid.startsWith("pet:") ? "pets" : "animals")) {
			if (e.getAsJsonObject().get("uuid").getAsString().equals(uuid)) {
				return e.getAsJsonObject();
			}
		}
		return null;
	}

	/** A look part's name for the button: the coat (variant or colour) or the collar. */
	private static Component partName(String id) {
		String last = id.substring(id.lastIndexOf('/') + 1);
		return Component.translatable("kingdomquest.realm.look_part." + last);
	}

	/** Stand-in animals for the look picker, one per choice shown (not in the world). */
	private final java.util.Map<String, net.minecraft.world.entity.LivingEntity> lookModels = new java.util.HashMap<>();

	/** The part being picked for the animal being changed and how many choices it has; null if it has none (any more). */
	private int[] animalPick() {
		JsonObject an = this.pickingAnimal == null ? null : animalById(this.pickingAnimal);
		net.minecraft.world.entity.LivingEntity base = an == null ? null : lookModel(an, -1, -1);
		JsonArray parts = an == null ? null : an.getAsJsonArray("looks");
		if (base == null || parts == null || parts.isEmpty()) {
			return null;
		}
		int pi = this.pickPart % parts.size();
		AnimalLooks.Part part = AnimalLooks.part(base, parts.get(pi).getAsJsonObject().get("part").getAsString());
		return part == null ? null : new int[] {pi, part.options().size()};
	}

	/**
	 * The animal's figure wearing its own looks, with choice {@code choice} of part {@code partIndex} (-1: none
	 * changed). Tame animals show their collar.
	 */
	private net.minecraft.world.entity.LivingEntity lookModel(JsonObject an, int partIndex, int choice) {
		String key = an.get("uuid").getAsString() + "|" + an.get("looks") + "|" + partIndex + "|" + choice;
		return this.lookModels.computeIfAbsent(key, k -> {
			Minecraft mc = Minecraft.getInstance();
			net.minecraft.world.entity.EntityType<?> et = mc.level == null ? null
					: net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(an.get("type").getAsString()));
			net.minecraft.world.entity.Entity e = et == null ? null : et.create(mc.level, net.minecraft.world.entity.EntitySpawnReason.LOAD);
			if (!(e instanceof net.minecraft.world.entity.LivingEntity le)) {
				return null;
			}
			le.setId(-3_000_000 - this.lookModels.size());
			if (le instanceof net.minecraft.world.entity.TamableAnimal ta) {
				ta.setTame(true, false);
			}
			JsonArray parts = an.getAsJsonArray("looks");
			for (int i = 0; i < parts.size(); i++) {
				JsonObject p = parts.get(i).getAsJsonObject();
				AnimalLooks.Part part = AnimalLooks.part(le, p.get("part").getAsString());
				if (part != null) {
					AnimalLooks.apply(le, part, i == partIndex ? choice : p.get("now").getAsInt());
				}
			}
			return le;
		});
	}

	/** The look picker over the animal list: every choice of one part as a 3D figure; a click gives it to the animal. */
	private void drawAnimalPicker(GuiGraphicsExtractor g, Theme t, int mouseX, int mouseY) {
		JsonObject an = animalById(this.pickingAnimal);
		int[] pick = animalPick();
		if (an == null || pick == null) {
			this.pickingAnimal = null;
			return;
		}
		g.text(this.font, Text.fit(this.font, Component.translatable("kingdomquest.realm.pick_for", an.get("name").getAsString()).getString(), mapW() - 6),
				mapX0() + 3, mapY0() + 3, t.heading(), false);
		JsonObject partJson = an.getAsJsonArray("looks").get(pick[0]).getAsJsonObject();
		int current = partJson.get("now").getAsInt();
		int cols = pickCols(), rows = pickRows();
		int totalRows = (pick[1] + cols - 1) / cols;
		this.pickScroll = Math.max(0, Math.min(this.pickScroll, totalRows - rows));
		for (int r = 0; r < rows; r++) {
			for (int col = 0; col < cols; col++) {
				int idx = (this.pickScroll + r) * cols + col;
				if (idx >= pick[1]) {
					break;
				}
				int x = mapX0() + 4 + col * CELL_W;
				int y = mapY0() + 16 + r * CELL_H;
				boolean over = mouseX >= x && mouseX < x + CELL_W - 4 && mouseY >= y && mouseY < y + CELL_H - 4;
				Ui.roundedFill(g, x, y, CELL_W - 4, CELL_H - 4, 3, idx == current ? 0x50FFD040 : over ? 0x40FFFFFF : 0x22FFFFFF);
				net.minecraft.world.entity.LivingEntity m = lookModel(an, pick[0], idx);
				if (m != null) {
					int size = (int) Math.max(8, Math.min(30, 46 / Math.max(m.getBbHeight(), m.getBbWidth() * 1.2f)));
					InventoryScreen.extractEntityInInventoryFollowsMouse(g, x + 2, y + 2, x + CELL_W - 6, y + CELL_H - 18, size, 0.0625f, mouseX, mouseY, m);
					AnimalLooks.Part part = AnimalLooks.part(m, partJson.get("part").getAsString());
					if (part != null) {
						g.text(this.font, Text.fit(this.font, part.label(idx), CELL_W - 8), x + 2, y + CELL_H - 15, t.text(), false);
					}
				}
			}
		}
		scrollBar(g, totalRows, rows, this.pickScroll);
	}

	private JsonObject person(String uuid) {
		for (JsonElement e : arr("people")) {
			if (e.getAsJsonObject().get("uuid").getAsString().equals(uuid)) {
				return e.getAsJsonObject();
			}
		}
		return null;
	}

	// ---- map geometry ----

	private int mapX0() {
		return this.left + 12;
	}

	private int mapY0() {
		return this.top + 46;
	}

	private int mapW() {
		return W - 24 - (this.tab <= 1 ? LIST_W + 6 : 0); // the Map and Buildings tabs keep their list right of the map
	}

	/** Blocks around the picked castle the realm map shows when it opens. */
	private static final int CASTLE_AROUND = 450;
	private static final int SELECTOR_W = 150;
	/** The whole realm instead of one castle: the castle tabs wait until a castle is picked. */
	private boolean whole;
	private boolean selectorOpen;
	private int placeScroll;

	private String hereId() {
		return this.data.has("here") ? this.data.get("here").getAsString() : "";
	}

	private String selectorLabel() {
		if (this.whole) {
			return Component.translatable("kingdomquest.realm.whole").getString();
		}
		Node n = node(hereId());
		return n == null ? Component.translatable("kingdomquest.realm.title").getString() : n.name();
	}

	/** The selector's entries: each castle (its id), then the whole realm ("*"). */
	private List<String[]> selectorEntries() {
		List<String[]> out = new ArrayList<>();
		this.nodes.stream().filter(Node::settlement).sorted(java.util.Comparator.comparing(Node::name, String.CASE_INSENSITIVE_ORDER))
				.forEach(n -> out.add(new String[] {n.key(), n.name()}));
		out.add(new String[] {"*", Component.translatable("kingdomquest.realm.whole").getString()});
		return out;
	}

	private int selectorX() {
		return this.left + 8 + this.font.width(this.title) + 10;
	}

	private void drawSelector(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		if (!this.selectorOpen) {
			return;
		}
		List<String[]> entries = selectorEntries();
		int x = selectorX(), y = this.top + 20;
		g.fill(x - 1, y - 1, x + SELECTOR_W + 1, y + entries.size() * LIST_ROW + 1, 0xFF000000);
		g.fill(x, y, x + SELECTOR_W, y + entries.size() * LIST_ROW, 0xF0202428);
		for (int i = 0; i < entries.size(); i++) {
			int ry = y + i * LIST_ROW;
			String[] e = entries.get(i);
			boolean current = e[0].equals("*") ? this.whole : !this.whole && e[0].equals(hereId());
			if (mouseX >= x && mouseX < x + SELECTOR_W && mouseY >= ry && mouseY < ry + LIST_ROW) {
				g.fill(x, ry, x + SELECTOR_W, ry + LIST_ROW, 0x40FFFFFF);
			}
			label(g, Text.fit(this.font, e[1], SELECTOR_W - 8), x + 4, ry + 2, current ? PICKED : 0xFFFFFFFF);
		}
	}

	/** A click while the selector is open: an entry picks a castle (or the whole realm); anywhere else closes it. */
	private boolean selectorClick(double mx, double my) {
		if (!this.selectorOpen) {
			return false;
		}
		this.selectorOpen = false;
		List<String[]> entries = selectorEntries();
		int x = selectorX(), y = this.top + 20;
		int i = (int) Math.floor((my - y) / LIST_ROW);
		if (mx >= x && mx < x + SELECTOR_W && my >= y && i >= 0 && i < entries.size()) {
			String id = entries.get(i)[0];
			if (id.equals("*")) {
				this.whole = true;
				this.tab = 0;
				this.view[0] = null;
			} else if (id.equals(hereId())) {
				this.whole = false;
				this.view[0] = null;
			} else {
				send("realm_focus|" + id); // the server sends that castle's realm: map, buildings, people, animals
				return true;
			}
			this.rebuildWidgets();
		}
		return true;
	}

	/** The Map tab's list (user, 2026-12-14): the castles, then the villages, each with the castles its roads join. */
	private List<Node> placeRows() {
		List<Node> out = new ArrayList<>();
		out.add(null); // "Castles"
		this.nodes.stream().filter(Node::settlement).sorted(java.util.Comparator.comparing(Node::name, String.CASE_INSENSITIVE_ORDER)).forEach(out::add);
		out.add(null); // "Villages"
		this.nodes.stream().filter(n -> !n.settlement()).sorted(java.util.Comparator.comparing(Node::name, String.CASE_INSENSITIVE_ORDER)).forEach(out::add);
		return out;
	}

	/** The castles a village's roads join, by name. */
	private List<String> joins(Node v) {
		List<String> out = new ArrayList<>();
		for (JsonElement e : arr("links")) {
			JsonObject l = e.getAsJsonObject();
			Node from = node(l.get("from").getAsString());
			if (from != null && l.get("to").getAsString().equals(v.key()) && !out.contains(from.name())) {
				out.add(from.name());
			}
		}
		return out;
	}

	private int placeRowAt(double mx, double my) {
		int row = (int) Math.floor((my - (mapY0() + 2)) / LIST_ROW);
		int idx = this.placeScroll + row;
		return mx >= listX() && mx < listX() + LIST_W && my >= mapY0() + 2 && row >= 0 && row < (mapH() - 4) / LIST_ROW && idx < placeRows().size() ? idx : -1;
	}

	private void drawPlaceList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		int x = listX(), y = mapY0();
		g.fill(x, y, x + LIST_W, y + mapH(), 0xC0101418);
		List<Node> rows = placeRows();
		int visible = (mapH() - 4) / LIST_ROW;
		this.placeScroll = Math.max(0, Math.min(this.placeScroll, Math.max(0, rows.size() - visible)));
		int over = placeRowAt(mouseX, mouseY);
		boolean castles = true;
		for (int i = 0; i < this.placeScroll; i++) {
			if (rows.get(i) == null) {
				castles = i == 0;
			}
		}
		Node tip = null;
		for (int r = 0; r < visible && this.placeScroll + r < rows.size(); r++) {
			Node n = rows.get(this.placeScroll + r);
			int ry = y + 2 + r * LIST_ROW;
			if (n == null) {
				boolean first = this.placeScroll + r == 0;
				listText(g, Component.translatable(first ? "kingdomquest.realm.castles" : "kingdomquest.realm.villages").getString(), x + 4, ry + 2, 0xFFF0C070);
				continue;
			}
			boolean sel = n.key().equals(this.selA) || n.key().equals(this.selB);
			if (sel) {
				g.fill(x + 1, ry, x + LIST_W - 1, ry + LIST_ROW, 0x8030E0FF);
			} else if (this.placeScroll + r == over) {
				g.fill(x + 1, ry, x + LIST_W - 1, ry + LIST_ROW, 0x40FFFFFF);
			}
			if (this.placeScroll + r == over) {
				tip = n;
			}
			int c = n.color() >= 0 ? 0xFF000000 | DyeColor.byId(n.color()).getTextureDiffuseColor() : 0xFF4CAF50;
			g.fill(x + 4, ry + 3, x + 9, ry + 8, c);
			listText(g, Text.fit(this.font, n.name(), LIST_W - 18), x + 12, ry + 2, !n.settlement() || !n.key().equals(hereId()) ? 0xFFE0E0E0 : PICKED);
		}
		if (tip != null) {
			List<Component> lines = new ArrayList<>(List.of(Component.literal(tip.name())));
			if (!tip.settlement()) {
				List<String> j = joins(tip);
				lines.add(j.isEmpty() ? Component.translatable("kingdomquest.realm.no_road")
						: j.size() == 1 ? Component.translatable("kingdomquest.realm.joined_to", j.get(0))
						: Component.translatable("kingdomquest.realm.between", String.join(", ", j.subList(0, j.size() - 1)), j.get(j.size() - 1)));
			}
			if (tip.about() != null) {
				lines.add(Component.literal(tip.about()));
			}
			g.setComponentTooltipForNextFrame(this.font, lines, mouseX, mouseY);
		}
	}

	/** Width of the building list beside the plan (user, 2026-12-14). */
	private static final int LIST_W = 112;
	private static final int LIST_ROW = 12;
	/** The building picked in the list: its border lights up, all others are drawn black. */
	private String pickedTrack;
	private int listScroll;

	/** The buildings the plan draws as boxes, A to Z by their names. */
	private List<JsonObject> plotBuildings() {
		List<JsonObject> out = new ArrayList<>();
		for (JsonElement e : arr("buildings")) {
			JsonObject b = e.getAsJsonObject();
			String track = b.get("track").getAsString();
			if (!(track.equals("roads") || track.equals("lamps") || track.equals("walls") || track.equals("cellar") || track.equals("gate"))) {
				out.add(b);
			}
		}
		out.sort(java.util.Comparator.comparing((JsonObject b) -> trackName(b), String.CASE_INSENSITIVE_ORDER));
		return out;
	}

	private static String trackName(JsonObject b) {
		return Component.translatable("kingdomquest.track." + b.get("track").getAsString()).getString();
	}

	private int listX() {
		return mapX0() + mapW() + 6;
	}

	private int bListRows() {
		return (mapH() - 14) / LIST_ROW;
	}

	/** Index into {@link #plotBuildings()} of the list row under the mouse, or -1. */
	private int listRowAt(double mx, double my) {
		int row = (int) Math.floor((my - (mapY0() + 14)) / LIST_ROW);
		int idx = this.listScroll + row;
		return mx >= listX() && mx < listX() + LIST_W && my >= mapY0() + 14 && row >= 0 && row < bListRows() && idx < plotBuildings().size() ? idx : -1;
	}

	private void drawBuildingList(GuiGraphicsExtractor g, int mouseX, int mouseY, Theme t) {
		int x = listX(), y = mapY0();
		g.fill(x, y, x + LIST_W, y + mapH(), 0xC0101418);
		listText(g, Component.translatable("kingdomquest.realm.buildings").getString(), x + 4, y + 3, 0xFFFFFFFF);
		List<JsonObject> list = plotBuildings();
		this.listScroll = Math.max(0, Math.min(this.listScroll, Math.max(0, list.size() - bListRows())));
		int over = listRowAt(mouseX, mouseY);
		for (int r = 0; r < bListRows() && this.listScroll + r < list.size(); r++) {
			JsonObject b = list.get(this.listScroll + r);
			int ry = y + 14 + r * LIST_ROW;
			boolean picked = b.get("track").getAsString().equals(this.pickedTrack);
			if (picked) {
				g.fill(x + 1, ry, x + LIST_W - 1, ry + LIST_ROW, 0x8030E0FF);
			} else if (this.listScroll + r == over) {
				g.fill(x + 1, ry, x + LIST_W - 1, ry + LIST_ROW, 0x40FFFFFF);
			}
			String name = this.font.plainSubstrByWidth(trackName(b), LIST_W - 8);
			listText(g, name, x + 4, ry + 2, picked ? 0xFFFFFFFF : 0xFFE0E0E0);
		}
		if (list.size() > bListRows()) {
			int barH = Math.max(10, (mapH() - 14) * bListRows() / list.size());
			int barY = y + 14 + (mapH() - 14 - barH) * this.listScroll / Math.max(1, list.size() - bListRows());
			g.fill(x + LIST_W - 3, barY, x + LIST_W - 1, barY + barH, 0xA0FFFFFF);
		}
	}

	private int mapH() {
		return H - 46 - 32;
	}

	/** Scale and origin so every point of the list fits the map area, with a margin. */
	private double[] fit(List<int[]> pts) {
		int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
		for (int[] p : pts) {
			x0 = Math.min(x0, p[0]);
			z0 = Math.min(z0, p[1]);
			x1 = Math.max(x1, p[0]);
			z1 = Math.max(z1, p[1]);
		}
		double span = Math.max(Math.max(x1 - x0, z1 - z0), 64);
		double scale = Math.min((mapW() - 40) / span, (mapH() - 30) / span);
		double cx = (x0 + x1) / 2.0;
		double cz = (z0 + z1) / 2.0;
		return new double[] {scale, cx, cz};
	}

	private int sx(double[] f, double x) {
		return (int) Math.round(mapX0() + mapW() / 2.0 + (x - f[1]) * f[0]);
	}

	private int sy(double[] f, double z) {
		return (int) Math.round(mapY0() + mapH() / 2.0 + (z - f[2]) * f[0]);
	}

	private double[] realmFit() {
		if (!this.whole) {
			// the castle picked and its surroundings (user, 2026-12-14)
			int hx = this.data.get("hx").getAsInt(), hz = this.data.get("hz").getAsInt();
			return fit(List.of(new int[] {hx - CASTLE_AROUND, hz - CASTLE_AROUND}, new int[] {hx + CASTLE_AROUND, hz + CASTLE_AROUND}));
		}
		List<int[]> pts = new ArrayList<>();
		this.nodes.forEach(n -> pts.add(new int[] {n.x(), n.z()}));
		int px = this.data.get("px").getAsInt();
		int pz = this.data.get("pz").getAsInt();
		pts.add(new int[] {px - 96, pz - 96});
		pts.add(new int[] {px + 96, pz + 96});
		return fit(pts);
	}

	private double[] plotFit() {
		List<int[]> pts = new ArrayList<>();
		for (JsonElement e : arr("buildings")) {
			JsonObject b = e.getAsJsonObject();
			pts.add(new int[] {b.get("x0").getAsInt(), b.get("z0").getAsInt()});
			pts.add(new int[] {b.get("x1").getAsInt(), b.get("z1").getAsInt()});
		}
		int hx = this.data.get("hx").getAsInt();
		int hz = this.data.get("hz").getAsInt();
		pts.add(new int[] {hx - 24, hz - 24});
		pts.add(new int[] {hx + 24, hz + 24});
		return fit(pts);
	}

	/** The view of a map tab; it starts fitted to what there is to see and then follows the mouse. */
	private double[] view(int which) {
		if (this.view[which] == null) {
			this.view[which] = which == 0 ? realmFit() : plotFit();
		}
		return this.view[which];
	}

	private boolean inMap(double x, double y) {
		return x >= mapX0() && x < mapX0() + mapW() && y >= mapY0() && y < mapY0() + mapH();
	}

	/** Zooms the shown map, keeping the block under (px, py) where it is. */
	private void zoom(double factor, double px, double py) {
		double[] f = view(this.tab);
		double wx = f[1] + (px - (mapX0() + mapW() / 2.0)) / f[0];
		double wz = f[2] + (py - (mapY0() + mapH() / 2.0)) / f[0];
		f[0] = Math.max(0.04, Math.min(8, f[0] * factor));
		f[1] = wx - (px - (mapX0() + mapW() / 2.0)) / f[0];
		f[2] = wz - (py - (mapY0() + mapH() / 2.0)) / f[0];
	}

	private static int argb(int c) {
		int r = (c >> 11 & 31) * 255 / 31;
		int gr = (c >> 5 & 63) * 255 / 63;
		int b = (c & 31) * 255 / 31;
		return 0xFF000000 | r << 16 | gr << 8 | b;
	}

	/** Draws a layer's texture where its land lies, cut to the map area. */
	private void drawLayer(GuiGraphicsExtractor g, Layer l, Identifier tex, double[] f) {
		if (l == null || tex == null) {
			return;
		}
		int x0 = sx(f, l.x0()), y0 = sy(f, l.z0());
		int x1 = sx(f, l.x0() + (double) l.w() * l.step()), y1 = sy(f, l.z0() + (double) l.h() * l.step());
		if (x1 <= x0 || y1 <= y0) {
			return;
		}
		g.enableScissor(mapX0(), mapY0(), mapX0() + mapW(), mapY0() + mapH());
		g.blit(tex, x0, y0, x1, y1, 0f, 1f, 0f, 1f);
		g.disableScissor();
	}

	/**
	 * The Buildings tab is about the castle: the land around it is greyed (user, 2026-12-14), the castle with its walls
	 * and camps stays bright.
	 */
	private void dimAround(GuiGraphicsExtractor g, double[] f) {
		if (this.data == null || !this.data.has("site")) {
			return;
		}
		JsonObject b = this.data.getAsJsonObject("site");
		int x0 = sx(f, b.get("x0").getAsInt()), y0 = sy(f, b.get("z0").getAsInt());
		int x1 = sx(f, b.get("x1").getAsInt() + 1), y1 = sy(f, b.get("z1").getAsInt() + 1);
		int mx0 = mapX0(), my0 = mapY0(), mx1 = mapX0() + mapW(), my1 = mapY0() + mapH();
		int dim = 0x90303030;
		g.enableScissor(mx0, my0, mx1, my1);
		g.fill(mx0, my0, mx1, Math.max(my0, y0), dim);                                  // above
		g.fill(mx0, Math.min(my1, y1), mx1, my1, dim);                                  // below
		g.fill(mx0, Math.max(my0, y0), Math.max(mx0, x0), Math.min(my1, y1), dim);      // left
		g.fill(Math.min(mx1, x1), Math.max(my0, y0), mx1, Math.min(my1, y1), dim);      // right
		g.disableScissor();
	}

	/**
	 * Text in a list beside the map: {@link #label} only draws inside the map area, so the lists' names never showed
	 * (user, 2026-12-14: "the text is not visible").
	 */
	private void listText(GuiGraphicsExtractor g, String text, int x, int y, int color) {
		g.text(this.font, text, x, y, color, true);
	}

	/** Text on the map with a dark plate behind it, only if it lies inside the map area. */
	private void label(GuiGraphicsExtractor g, String text, int x, int y, int color) {
		int w = this.font.width(text);
		if (x < mapX0() || y < mapY0() || x + w + 2 > mapX0() + mapW() || y + 10 > mapY0() + mapH()) {
			return;
		}
		g.fill(x - 1, y - 1, x + w + 1, y + 9, 0xB0101010);
		g.text(this.font, text, x, y, color, false);
	}

	/** A bar in the corner that says how far it is. */
	private void scaleBar(GuiGraphicsExtractor g, double[] f) {
		int[] lengths = {8, 16, 32, 64, 128, 256, 512, 1024, 2048};
		int blocks = lengths[0];
		for (int len : lengths) {
			if (len * f[0] <= 90) {
				blocks = len;
			}
		}
		int w = (int) Math.round(blocks * f[0]);
		int x = mapX0() + 4;
		int y = mapY0() + 4;
		g.fill(x - 2, y - 2, x + w + 2 + this.font.width(blocks + " blocks") + 6, y + 10, 0xB0101010);
		g.fill(x, y + 6, x + w, y + 8, 0xFFFFFFFF);
		g.fill(x, y + 2, x + 1, y + 8, 0xFFFFFFFF);
		g.fill(x + w - 1, y + 2, x + w, y + 8, 0xFFFFFFFF);
		g.text(this.font, blocks + " blocks", x + w + 4, y, 0xFFFFFFFF, false);
		g.text(this.font, "N", mapX0() + mapW() - 30, mapY0() + 4, 0xFFFFFFFF, false);
		g.fill(mapX0() + mapW() - 28, mapY0() + 13, mapX0() + mapW() - 26, mapY0() + 22, 0xFFFFFFFF);
	}

	private void line(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
		int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
		if (steps > 4000) {
			return;
		}
		for (int i = 0; i <= steps; i += 2) {
			int x = x0 + (x1 - x0) * i / Math.max(1, steps);
			int y = y0 + (y1 - y0) * i / Math.max(1, steps);
			if (inMap(x, y) && inMap(x + 2, y + 2)) {
				g.fill(x, y, x + 2, y + 2, color);
			}
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractBackground(g, mouseX, mouseY, partialTick);
		Theme t = ClientConfig.colors();
		Ui.panel(g, this.left, this.top, W, H, t);
		Ui.sunken(g, mapX0() - 4, mapY0() - 4, mapW() + 8, mapH() + 8, t);
		// the land itself lies under the buttons and markers
		if (this.tab <= 1) {
			g.fill(mapX0(), mapY0(), mapX0() + mapW(), mapY0() + mapH(), 0xFF14181C);
			double[] f = view(this.tab);
			paintLayers();
			for (int i = 0; i < this.lands.size() && i < this.landTexs.size(); i++) {
				drawLayer(g, this.lands.get(i), this.landTexs.get(i), f);
			}
			if (this.tab == 1) {
				drawLayer(g, this.plan, this.planTex, f);
				dimAround(g, f);
			}
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
		Theme t = ClientConfig.colors();
		for (Button b : this.themed) {
			Ui.modernButton(g, this.font, b, t);
		}
		g.text(this.font, this.title, this.left + 8, this.top + 8, t.heading(), false);
		switch (this.tab) {
			case 0 -> drawMap(g, mouseX, mouseY, t);
			case 1 -> drawPlot(g, mouseX, mouseY, t);
			case 2 -> drawList(g, arr(guardView ? "guard" : "people"), true, t, mouseX, mouseY);
			default -> drawList(g, petsView ? pets() : arr("animals"), false, t, mouseX, mouseY);
		}
		drawSelector(g, mouseX, mouseY);
	}

	private void drawMap(GuiGraphicsExtractor g, int mouseX, int mouseY, Theme t) {
		double[] f = view(0);
		for (JsonElement e : arr("links")) {
			JsonObject l = e.getAsJsonObject();
			Node a = node(l.get("from").getAsString());
			if (a == null) {
				continue;
			}
			JsonArray path = l.has("path") ? l.getAsJsonArray("path") : null;
			if (path != null && path.size() >= 4) { // the road's own course, out of the gate and around the walls
				for (int k = 0; k + 3 < path.size(); k += 2) {
					line(g, sx(f, path.get(k).getAsInt()), sy(f, path.get(k + 1).getAsInt()), sx(f, path.get(k + 2).getAsInt()),
							sy(f, path.get(k + 3).getAsInt()), 0xFFF0C070);
				}
			} else {
				line(g, sx(f, a.x()), sy(f, a.z()), sx(f, l.get("x").getAsInt()), sy(f, l.get("z").getAsInt()), 0xFFF0C070);
			}
		}
		Node hover = null;
		for (Node n : this.nodes) {
			int x = sx(f, n.x());
			int y = sy(f, n.z());
			if (!inMap(x - 7, y - 7) || !inMap(x + 7, y + 7)) {
				continue;
			}
			int c = n.color() >= 0 ? 0xFF000000 | DyeColor.byId(n.color()).getTextureDiffuseColor() : 0xFF4CAF50;
			boolean sel = n.key().equals(this.selA) || n.key().equals(this.selB);
			Ui.roundedFill(g, x - 6, y - 6, 12, 12, 3, sel ? 0xFFFFFFFF : 0xFF101010);
			Ui.roundedFill(g, x - 4, y - 4, 8, 8, n.settlement() ? 1 : 4, c);
			if (n.liege() != null) { // a vassal village: its liege's color with a light heart, like a banner
				g.fill(x - 1, y - 1, x + 1, y + 1, 0xFFF0E0B0);
			}
			label(g, n.name(), x + 9, y - 4, n.settlement() || n.liege() != null ? 0xFFFFFFFF : 0xFFC8E6C9);
			if (Math.abs(mouseX - x) <= 6 && Math.abs(mouseY - y) <= 6) {
				hover = n;
			}
		}
		you(g, f);
		scaleBar(g, f);
		drawPlaceList(g, mouseX, mouseY);
		label(g, Component.translatable("kingdomquest.realm.map_hint").getString(), mapX0() + 3, mapY0() + mapH() - 11, 0xFFE0E0E0);
		if (hover != null) {
			List<Component> lines = new ArrayList<>(List.of(Component.literal(hover.name() + "  (" + hover.x() + ", " + hover.z() + ")")));
			if (hover.about() != null) {
				lines.add(Component.literal(hover.about()));
			}
			g.setComponentTooltipForNextFrame(this.font, lines, mouseX, mouseY);
		} else if (inMap(mouseX, mouseY) && mouseX < mapX0() + mapW() - 18) {
			int wx = (int) Math.floor(f[1] + (mouseX - (mapX0() + mapW() / 2.0)) / f[0]);
			int wz = (int) Math.floor(f[2] + (mouseY - (mapY0() + mapH() / 2.0)) / f[0]);
			g.setTooltipForNextFrame(this.font, Component.literal(wx + ", " + wz + "  (" + direction(wx, wz) + ")"), mouseX, mouseY);
		}
	}

	/** The realm's vassal villages, listed in the map's top left corner. */
	private void vassalList(GuiGraphicsExtractor g) {
		List<Node> vassals = this.nodes.stream().filter(n -> n.liege() != null).toList();
		if (vassals.isEmpty()) {
			return;
		}
		int shown = Math.min(vassals.size(), Math.max(1, (mapH() - 40) / 10 - 1));
		String head = Component.translatable("kingdomquest.realm.vassals", vassals.size()).getString();
		int w = this.font.width(head);
		for (Node n : vassals.subList(0, shown)) {
			w = Math.max(w, this.font.width(n.name() + "  " + n.liege()) + 8);
		}
		w = Math.min(mapW() / 2, w + 8);
		int x = mapX0() + 3;
		int y = mapY0() + 3;
		g.fill(x, y, x + w, y + 14 + shown * 10, 0xB0101010);
		g.text(this.font, head, x + 4, y + 3, 0xFFF0C070, false);
		for (int i = 0; i < shown; i++) {
			Node n = vassals.get(i);
			int ly = y + 14 + i * 10;
			g.fill(x + 4, ly + 1, x + 9, ly + 7, 0xFF000000 | DyeColor.byId(n.color()).getTextureDiffuseColor());
			String line = i == shown - 1 && shown < vassals.size() ? Component.translatable("kingdomquest.realm.more", vassals.size() - shown + 1).getString()
					: n.name() + "  " + n.liege();
			g.text(this.font, Text.fit(this.font, line, w - 16), x + 12, ly, 0xFFE0E0E0, false);
		}
	}

	/** The building under the mouse on the plan (a click without dragging visits it), and where the press began. */
	private String hoverTrack;
	private double pressX = -1, pressY = -1;

	/** The highlight of the building picked in the list, and the soldiers' dots. */
	private static final int PICKED = 0xFF30E0FF;
	private static final int SOLDIER = 0xFF5090FF;

	private void drawPlot(GuiGraphicsExtractor g, int mouseX, int mouseY, Theme t) {
		double[] f = view(1);
		this.hoverTrack = null;
		JsonObject hover = null;
		JsonObject latest = null;
		for (JsonElement e : arr("buildings")) {
			JsonObject b = e.getAsJsonObject();
			String track = b.get("track").getAsString();
			if (track.equals("roads") || track.equals("lamps") || track.equals("walls") || track.equals("cellar") || track.equals("gate")) {
				continue; // they show on the plan itself
			}
			int x0 = Math.max(mapX0(), sx(f, b.get("x0").getAsInt()));
			int y0 = Math.max(mapY0(), sy(f, b.get("z0").getAsInt()));
			int x1 = Math.min(mapX0() + mapW(), sx(f, b.get("x1").getAsInt() + 1));
			int y1 = Math.min(mapY0() + mapH(), sy(f, b.get("z1").getAsInt() + 1));
			if (x1 - x0 < 3 || y1 - y0 < 3) {
				continue;
			}
			boolean last = b.get("last").getAsBoolean();
			boolean over = mouseX >= x0 && mouseX < x1 && mouseY >= y0 && mouseY < y1;
			if (last) {
				latest = b;
			}
			if (over) {
				g.fill(x0, y0, x1, y1, 0x50FFFFFF);
				if (hover == null || (x1 - x0) * (y1 - y0) < area(f, hover)) {
					hover = b; // the smallest building under the mouse
				}
			}
			if (this.pickedTrack != null) {
				// one building picked in the list: its border lights up, every other one is black (user, 2026-12-14)
				boolean picked = track.equals(this.pickedTrack);
				Ui.boxOutline(g, x0, y0, x1 - x0, y1 - y0, picked ? PICKED : 0xE0101010);
				if (picked) {
					Ui.boxOutline(g, x0 - 1, y0 - 1, x1 - x0 + 2, y1 - y0 + 2, PICKED);
				}
			} else {
				Ui.boxOutline(g, x0, y0, x1 - x0, y1 - y0, last ? 0xFFFFD040 : over ? 0xFFFFFFFF : 0xC0101010);
			}
			String name = Component.translatable("kingdomquest.track." + track).getString();
			if (this.font.width(name) + 4 <= x1 - x0 && y1 - y0 >= 12) {
				label(g, name, x0 + (x1 - x0 - this.font.width(name)) / 2, y0 + (y1 - y0 - 8) / 2,
						this.pickedTrack != null ? track.equals(this.pickedTrack) ? PICKED : 0xFFFFFFFF : last ? 0xFFFFD040 : 0xFFFFFFFF);
			}
		}
		// each kind of dot can be hidden (user, 2026-12-13), remembered in the settings
		if (ClientConfig.animalDots()) {
			for (JsonElement e : arr("animals")) {
				dot(g, f, e.getAsJsonObject(), 0xFFFF80C0);
			}
		}
		// workers yellow, soldiers blue (user, 2026-12-14: a third button and colour for the soldiers)
		for (JsonElement e : arr("people")) {
			JsonObject o = e.getAsJsonObject();
			boolean soldier = o.has("guard") && o.get("guard").getAsBoolean();
			if (soldier ? ClientConfig.soldierDots() : ClientConfig.peopleDots()) {
				dot(g, f, o, soldier ? SOLDIER : 0xFFFFE040);
			}
		}
		int hx = sx(f, this.data.get("hx").getAsInt());
		int hy = sy(f, this.data.get("hz").getAsInt());
		if (inMap(hx - 4, hy - 4) && inMap(hx + 4, hy + 4)) {
			Ui.roundedFill(g, hx - 4, hy - 4, 8, 8, 4, 0xFF101010);
			Ui.roundedFill(g, hx - 3, hy - 3, 6, 6, 3, 0xFFFF7020);
		}
		you(g, f);
		scaleBar(g, f);
		drawBuildingList(g, mouseX, mouseY, t);
		if (latest != null && this.pickedTrack == null) {
			label(g, Component.translatable("kingdomquest.realm.latest", Component.translatable(latest.get("title").getAsString()), where(latest)).getString(),
					mapX0() + 3, mapY0() + mapH() - 22, 0xFFFFD040);
		}
		label(g, Component.translatable("kingdomquest.realm.plan_hint").getString(), mapX0() + 3, mapY0() + mapH() - 11, 0xFFE0E0E0);
		if (hover != null) {
			this.hoverTrack = hover.get("track").getAsString();
			List<Component> lines = new ArrayList<>();
			lines.add(Component.translatable(hover.get("title").getAsString()));
			lines.add(Component.translatable("kingdomquest.realm.at", where(hover)));
			lines.add(Component.translatable("kingdomquest.realm.visit_hint").withStyle(net.minecraft.ChatFormatting.YELLOW));
			g.setComponentTooltipForNextFrame(this.font, lines, mouseX, mouseY);
		} else if (inMap(mouseX, mouseY) && mouseX < mapX0() + mapW() - 18) {
			int wx = (int) Math.floor(f[1] + (mouseX - (mapX0() + mapW() / 2.0)) / f[0]);
			int wz = (int) Math.floor(f[2] + (mouseY - (mapY0() + mapH() / 2.0)) / f[0]);
			g.setTooltipForNextFrame(this.font, Component.literal(wx + ", " + wz + "  (" + direction(wx, wz) + ")"), mouseX, mouseY);
		}
	}

	private int area(double[] f, JsonObject b) {
		return (sx(f, b.get("x1").getAsInt() + 1) - sx(f, b.get("x0").getAsInt())) * (sy(f, b.get("z1").getAsInt() + 1) - sy(f, b.get("z0").getAsInt()));
	}

	private void dot(GuiGraphicsExtractor g, double[] f, JsonObject o, int color) {
		int x = sx(f, o.get("x").getAsInt() + 0.5);
		int y = sy(f, o.get("z").getAsInt() + 0.5);
		if (inMap(x - 2, y - 2) && inMap(x + 2, y + 2)) {
			g.fill(x - 2, y - 2, x + 2, y + 2, 0xFF101010);
			g.fill(x - 1, y - 1, x + 1, y + 1, color);
		}
	}

	/**
	 * The lord on the map: an arrow pointing where he looks (user, 2026-12-13), north up like the map. Drawn from the
	 * player as he is now; the position the server sent is the fallback.
	 */
	private void you(GuiGraphicsExtractor g, double[] f) {
		var p = Minecraft.getInstance().player;
		double wx = p != null ? p.getX() : this.data.get("px").getAsInt();
		double wz = p != null ? p.getZ() : this.data.get("pz").getAsInt();
		int cx = sx(f, wx);
		int cy = sy(f, wz);
		if (!inMap(cx - 7, cy - 7) || !inMap(cx + 7, cy + 7)) {
			return;
		}
		// Minecraft's yaw: 0 looks south (+z, down on the map), 90 west (-x, left)
		double yaw = Math.toRadians(p != null ? p.getYRot() : 180);
		double dx = -Math.sin(yaw), dy = Math.cos(yaw);
		arrow(g, cx, cy, dx, dy, 7.5, 0xFF101010); // a dark rim
		arrow(g, cx, cy, dx, dy, 5.5, 0xFFFFFFFF);
		label(g, Component.translatable("kingdomquest.realm.you").getString(), cx + 8, cy - 4, 0xFFFFFFFF);
	}

	/** A filled arrowhead of size r around (cx, cy) pointing along (dx, dy), drawn pixel by pixel (the GUI has no triangles). */
	private static void arrow(GuiGraphicsExtractor g, int cx, int cy, double dx, double dy, double r, int color) {
		// tip ahead, two back corners, and a notch at the back so it reads as an arrow, not a triangle
		double[] tip = {cx + dx * r, cy + dy * r};
		double[] left = {cx - dx * r * 0.7 + dy * r * 0.75, cy - dy * r * 0.7 - dx * r * 0.75};
		double[] right = {cx - dx * r * 0.7 - dy * r * 0.75, cy - dy * r * 0.7 + dx * r * 0.75};
		double[] notch = {cx - dx * r * 0.25, cy - dy * r * 0.25};
		int n = (int) Math.ceil(r);
		for (int y = cy - n; y <= cy + n; y++) {
			for (int x = cx - n; x <= cx + n; x++) {
				double qx = x + 0.5, qy = y + 0.5;
				if (inside(qx, qy, tip, left, notch) || inside(qx, qy, tip, notch, right)) {
					g.fill(x, y, x + 1, y + 1, color);
				}
			}
		}
	}

	private static boolean inside(double x, double y, double[] a, double[] b, double[] c) {
		double d1 = (x - b[0]) * (a[1] - b[1]) - (a[0] - b[0]) * (y - b[1]);
		double d2 = (x - c[0]) * (b[1] - c[1]) - (b[0] - c[0]) * (y - c[1]);
		double d3 = (x - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (y - a[1]);
		boolean neg = d1 < 0 || d2 < 0 || d3 < 0;
		boolean pos = d1 > 0 || d2 > 0 || d3 > 0;
		return !(neg && pos);
	}

	private String where(JsonObject b) {
		int x = (b.get("x0").getAsInt() + b.get("x1").getAsInt()) / 2;
		int z = (b.get("z0").getAsInt() + b.get("z1").getAsInt()) / 2;
		return x + ", " + z + " (" + direction(x, z) + ")";
	}

	private String direction(int x, int z) {
		var p = Minecraft.getInstance().player;
		if (p == null) {
			return "";
		}
		double dx = x + 0.5 - p.getX();
		double dz = z + 0.5 - p.getZ();
		int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
		String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
		int i = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-dx, dz)) / 45.0), 8);
		return dist + "m " + names[i];
	}

	private void drawList(GuiGraphicsExtractor g, JsonArray list, boolean people, Theme t, int mouseX, int mouseY) {
		if (people && this.picking != null) {
			drawPicker(g, t, mouseX, mouseY);
			return;
		}
		if (!people && this.pickingAnimal != null) {
			drawAnimalPicker(g, t, mouseX, mouseY);
			return;
		}
		if (list.isEmpty()) {
			String empty = people ? guardView ? "kingdomquest.realm.no_guard" : "kingdomquest.realm.no_people" : !petsView ? "kingdomquest.realm.no_animals"
					: this.data.has("pets_level") && this.data.get("pets_level").getAsInt() > 0 ? "kingdomquest.realm.no_pets" : "kingdomquest.realm.no_pets_unlocked";
			g.text(this.font, Text.fit(this.font, Component.translatable(empty).getString(), mapW() - 6), mapX0() + 3, mapY0() + 3, t.secondary(), false);
			return;
		}
		if (cards) {
			drawCards(g, list, people, t, mouseX, mouseY);
			return;
		}
		int[] c = columns(people);
		g.text(this.font, Component.translatable("kingdomquest.realm.col_name"), c[0], mapY0() + 3, t.heading(), false);
		g.text(this.font, Component.translatable(people ? "kingdomquest.realm.col_role" : "kingdomquest.realm.col_kind"), c[1], mapY0() + 3, t.heading(), false);
		g.text(this.font, Component.translatable("kingdomquest.realm.col_where"), c[2], mapY0() + 3, t.heading(), false);
		int rows = listRows();
		this.scroll = Math.max(0, Math.min(this.scroll, list.size() - rows));
		JsonObject hover = null;
		for (int i = 0; i < rows; i++) {
			int idx = this.scroll + i;
			if (idx >= list.size()) {
				break;
			}
			JsonObject o = list.get(idx).getAsJsonObject();
			int y = rowTop(i);
			boolean over = mouseX >= mapX0() && mouseX < mapX0() + mapW() && mouseY >= y && mouseY < y + ROW_H;
			if (over) {
				hover = o;
			}
			g.fill(mapX0(), y, mapX0() + mapW(), y + ROW_H - 1, over ? 0x30FFFFFF : (idx % 2 == 0 ? 0x10FFFFFF : 0));
			int ty = y + 4;
			g.text(this.font, Text.fit(this.font, o.get("name").getAsString(), c[1] - c[0] - 6), c[0], ty, t.text(), false);
			g.text(this.font, Text.fit(this.font, people ? o.get("role").getAsString() : o.has("pet") ? kindName(o.get("type").getAsString())
					: o.get("type").getAsString(), c[2] - c[1] - 6), c[1], ty, t.secondary(), false);
			g.text(this.font, Text.fit(this.font, whereNow(o), c[3] - c[2] - 4), c[2], ty, t.secondary(), false);
			drawActions(g, actions(o, people), c[3], c[4], y + 1, ROW_H - 3, mouseX, mouseY, over, t);
		}
		scrollBar(g, list.size(), rows, this.scroll);
		if (hover != null && hover.has("x")) {
			g.setTooltipForNextFrame(this.font, Component.literal(hover.get("x").getAsInt() + " " + hover.get("y").getAsInt() + " " + hover.get("z").getAsInt()),
					mouseX, mouseY);
		}
	}

	private void scrollBar(GuiGraphicsExtractor g, int total, int shown, int first) {
		if (total <= shown) {
			return;
		}
		int x = mapX0() + mapW() + 1;
		int h = mapH();
		int barH = Math.max(10, h * shown / total);
		int y = mapY0() + (h - barH) * first / Math.max(1, total - shown);
		g.fill(x, mapY0(), x + 2, mapY0() + h, 0x30FFFFFF);
		g.fill(x, y, x + 2, y + barH, 0xC0FFFFFF);
	}

	/** People as cards: their figure (turning to the mouse), name, work and the button for a new look. */
	private void drawCards(GuiGraphicsExtractor g, JsonArray list, boolean people, Theme t, int mouseX, int mouseY) {
		int cols = cardCols(), rows = cardRows(), w = cardW();
		int totalRows = (list.size() + cols - 1) / cols;
		this.scroll = Math.max(0, Math.min(this.scroll, totalRows - rows));
		for (int r = 0; r < rows; r++) {
			for (int col = 0; col < cols; col++) {
				int idx = (this.scroll + r) * cols + col;
				if (idx >= list.size()) {
					break;
				}
				JsonObject o = list.get(idx).getAsJsonObject();
				int x = mapX0() + col * (w + CARD_GAP);
				int y = mapY0() + r * (CARD_H + CARD_GAP);
				boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + CARD_H;
				Ui.roundedFill(g, x, y, w, CARD_H, 3, over ? 0x40FFFFFF : 0x22FFFFFF);
				// an animal in its own looks (the coat he picked)
				List<String> acts = actions(o, people);
				int figBottom = acts.size() > 3 ? 36 : 48; // a pet's two rows of buttons take room from its figure
				net.minecraft.world.entity.LivingEntity m = people ? model(o.get("skin").getAsInt())
						: o.has("looks") && !o.getAsJsonArray("looks").isEmpty() ? lookModel(o, -1, -1) : animal(o.get("type").getAsString());
				if (m != null) {
					// an animal's figure is scaled to fit the card (a horse is bigger than a cat)
					int size = people ? 21 : (int) Math.max(7, Math.min(23, 34 / Math.max(m.getBbHeight(), m.getBbWidth() * 1.2f)));
					InventoryScreen.extractEntityInInventoryFollowsMouse(g, x + 2, y + 2, x + w - 2, y + figBottom, figBottom == 48 ? size : size * 3 / 4, 0.0625f,
							mouseX, mouseY, m);
				}
				g.text(this.font, Text.fit(this.font, o.get("name").getAsString(), w - 6), x + 3, y + figBottom + 2, t.text(), false);
				g.text(this.font, Text.fit(this.font, people ? o.get("role").getAsString() : whereNow(o), w - 6), x + 3, y + figBottom + 12, t.secondary(), false);
				drawCardActions(g, acts, x + 2, x + w - 2, y + CARD_H - 14, mouseX, mouseY, over, t);
			}
		}
		scrollBar(g, totalRows, rows, this.scroll);
	}

	/** The skin picker over the people list: every look as a 3D figure; a click gives it to the person. */
	private void drawPicker(GuiGraphicsExtractor g, Theme t, int mouseX, int mouseY) {
		JsonObject p = person(this.picking);
		String who = p == null ? "" : p.get("name").getAsString();
		g.text(this.font, Text.fit(this.font, Component.translatable("kingdomquest.realm.pick_for", who).getString(), mapW() - 6), mapX0() + 3, mapY0() + 3,
				t.heading(), false);
		List<int[]> looks = looks();
		int cols = pickCols(), rows = pickRows();
		int totalRows = (looks.size() + cols - 1) / cols;
		this.pickScroll = Math.max(0, Math.min(this.pickScroll, totalRows - rows));
		int current = p == null ? -1 : KingdomNpc.skinBase(p.get("skin").getAsInt());
		for (int r = 0; r < rows; r++) {
			for (int col = 0; col < cols; col++) {
				int idx = (this.pickScroll + r) * cols + col;
				if (idx >= looks.size()) {
					break;
				}
				int base = looks.get(idx)[0];
				int x = mapX0() + 4 + col * CELL_W;
				int y = mapY0() + 16 + r * CELL_H;
				boolean over = mouseX >= x && mouseX < x + CELL_W - 4 && mouseY >= y && mouseY < y + CELL_H - 4;
				Ui.roundedFill(g, x, y, CELL_W - 4, CELL_H - 4, 3, base == current ? 0x50FFD040 : over ? 0x40FFFFFF : 0x22FFFFFF);
				KingdomNpc m = model(base | this.pickArms << 24);
				if (m != null) {
					InventoryScreen.extractEntityInInventoryFollowsMouse(g, x + 2, y + 2, x + CELL_W - 6, y + CELL_H - 18, 30, 0.0625f, mouseX, mouseY, m);
				}
				g.text(this.font, Text.fit(this.font, lookName(base), CELL_W - 8), x + 2, y + CELL_H - 15, t.text(), false);
			}
		}
		scrollBar(g, totalRows, rows, this.pickScroll);
		String hint = this.status != null ? this.status
				: solo() ? Component.translatable("kingdomquest.realm.drop_hint").getString() : Component.translatable("kingdomquest.realm.solo_only").getString();
		g.text(this.font, Text.fit(this.font, hint, W - 260), this.left + 188, this.top + H - 19, t.secondary(), false);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x(), my = event.y();
		if (selectorClick(mx, my)) {
			return true;
		}
		if (this.tab == 0 && placeRowAt(mx, my) >= 0) {
			// a place picked in the list: picked as on the map, and the map moves to it
			Node n = placeRows().get(placeRowAt(mx, my));
			if (n != null) {
				if (this.selA == null || this.selB != null || n.key().equals(this.selA)) {
					this.selA = n.key();
					this.selB = null;
				} else {
					this.selB = n.key();
				}
				double[] f = view(0);
				f[1] = n.x();
				f[2] = n.z();
				this.rebuildWidgets();
			}
			return true;
		}
		if (this.tab == 2 && this.picking != null && inMap(mx, my)) {
			List<int[]> looks = looks();
			int col = (int) Math.floor((mx - mapX0() - 4) / CELL_W);
			int row = (int) Math.floor((my - mapY0() - 16) / CELL_H);
			int idx = (this.pickScroll + row) * pickCols() + col;
			if (col >= 0 && col < pickCols() && row >= 0 && row < pickRows() && idx < looks.size() && my >= mapY0() + 16) {
				send("realm_skin|" + this.picking + "|" + (looks.get(idx)[0] | this.pickArms << 24));
				this.picking = null;
				this.status = null;
				this.rebuildWidgets();
				return true;
			}
		} else if (this.tab == 3 && this.pickingAnimal != null && inMap(mx, my)) {
			int[] pick = animalPick();
			int col = (int) Math.floor((mx - mapX0() - 4) / CELL_W);
			int row = (int) Math.floor((my - mapY0() - 16) / CELL_H);
			int idx = (this.pickScroll + row) * pickCols() + col;
			if (pick != null && col >= 0 && col < pickCols() && row >= 0 && row < pickRows() && idx < pick[1] && my >= mapY0() + 16) {
				JsonObject part = animalById(this.pickingAnimal).getAsJsonArray("looks").get(pick[0]).getAsJsonObject();
				send(this.pickingAnimal.startsWith("pet:")
						? "realm_pet|look|" + this.pickingAnimal.substring(4) + "|" + part.get("part").getAsString() + "|" + idx
						: "realm_look|" + this.pickingAnimal + "|" + part.get("part").getAsString() + "|" + idx);
				this.pickingAnimal = null;
				this.rebuildWidgets();
				return true;
			}
		} else if ((this.tab == 2 || this.tab == 3) && inMap(mx, my)) {
			boolean people = this.tab == 2;
			JsonArray list = people ? arr(guardView ? "guard" : "people") : petsView ? pets() : arr("animals");
			JsonObject hit = null;
			String action = null;
			if (cards) {
				int w = cardW();
				int col = (int) Math.floor((mx - mapX0()) / (w + CARD_GAP));
				int row = (int) Math.floor((my - mapY0()) / (CARD_H + CARD_GAP));
				int y = mapY0() + row * (CARD_H + CARD_GAP);
				int idx = (this.scroll + row) * cardCols() + col;
				if (col >= 0 && col < cardCols() && row >= 0 && row < cardRows() && idx < list.size() && my >= y + CARD_H - 28 && my < y + CARD_H) {
					hit = list.get(idx).getAsJsonObject();
					int x = mapX0() + col * (w + CARD_GAP);
					action = cardActionAt(actions(hit, people), x + 2, x + w - 2, y + CARD_H - 14, mx, my);
				}
			} else {
				int[] c = columns(people);
				int row = (int) Math.floor((my - rowTop(0)) / ROW_H);
				int idx = this.scroll + row;
				if (mx >= c[3] && row >= 0 && row < listRows() && idx < list.size()) {
					hit = list.get(idx).getAsJsonObject();
					action = actionAt(actions(hit, people), c[3], c[4], mx);
				}
			}
			if (hit != null && action != null) {
				act(action, hit, people);
				return true;
			}
		}
		if (this.tab == 1 && listRowAt(mx, my) >= 0) {
			// a building picked in the list lights up on the plan, and the plan moves to it; a second click lets go
			JsonObject b = plotBuildings().get(listRowAt(mx, my));
			String track = b.get("track").getAsString();
			this.pickedTrack = track.equals(this.pickedTrack) ? null : track;
			if (this.pickedTrack != null) {
				double[] f = view(1);
				f[1] = (b.get("x0").getAsInt() + b.get("x1").getAsInt() + 1) / 2.0;
				f[2] = (b.get("z0").getAsInt() + b.get("z1").getAsInt() + 1) / 2.0;
			}
			return true;
		}
		if (this.tab == 1 && inMap(event.x(), event.y())) {
			this.pressX = event.x();
			this.pressY = event.y();
		}
		if (this.tab == 0 && inMap(event.x(), event.y())) {
			double[] f = view(0);
			for (Node n : this.nodes) {
				if (Math.abs(event.x() - sx(f, n.x())) <= 6 && Math.abs(event.y() - sy(f, n.z())) <= 6) {
					if (this.selA == null || this.selB != null || n.key().equals(this.selA)) {
						this.selA = n.key();
						this.selB = null;
					} else {
						this.selB = n.key();
					}
					this.rebuildWidgets();
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		// a click on a building of the plan (not the end of a drag): the lord goes there (user, 2026-11-25)
		if (this.tab == 1 && this.pressX >= 0 && Math.abs(event.x() - this.pressX) < 3 && Math.abs(event.y() - this.pressY) < 3 && this.hoverTrack != null) {
			send("realm_visit|" + this.hoverTrack);
			this.pressX = -1;
			this.onClose();
			return true;
		}
		this.pressX = -1;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (this.tab <= 1 && inMap(event.x(), event.y())) {
			double[] f = view(this.tab);
			f[1] -= dx / f[0];
			f[2] -= dy / f[0];
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.tab == 0 && scrollY != 0 && mouseX >= listX() && mouseX < listX() + LIST_W && mouseY >= mapY0() && mouseY < mapY0() + mapH()) {
			this.placeScroll = Math.max(0, this.placeScroll + (scrollY > 0 ? -1 : 1));
			return true;
		}
		if (this.tab == 1 && scrollY != 0 && mouseX >= listX() && mouseX < listX() + LIST_W && mouseY >= mapY0() && mouseY < mapY0() + mapH()) {
			this.listScroll = Math.max(0, this.listScroll + (scrollY > 0 ? -1 : 1));
			return true;
		}
		if (this.tab <= 1 && inMap(mouseX, mouseY) && scrollY != 0) {
			zoom(scrollY > 0 ? 1.25 : 0.8, mouseX, mouseY);
			return true;
		}
		if (this.tab >= 2 && inMap(mouseX, mouseY) && scrollY != 0) {
			if (this.picking != null || this.pickingAnimal != null) {
				this.pickScroll += scrollY > 0 ? -1 : 1;
			} else {
				this.scroll += (scrollY > 0 ? -1 : 1) * (cards && (this.tab == 2 || this.tab == 3) ? 1 : 3);
			}
			this.scroll = Math.max(0, this.scroll);
			this.pickScroll = Math.max(0, this.pickScroll);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
