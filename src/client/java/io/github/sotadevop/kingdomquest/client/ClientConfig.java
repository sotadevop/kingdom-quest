package io.github.sotadevop.kingdomquest.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.sotadevop.kingdomquest.KingdomQuest;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/** Client display settings, saved as config/kingdomquest.json. Same choices and defaults as StoryQuest. */
public final class ClientConfig {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("kingdomquest.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final class Values {
		/** "dark" (default), "light" or "auto" (follow the resource pack's windows). */
		String theme = "dark";
		/** "modern" (rounded, flat) or "vanilla" (square, bevelled). */
		String style = "modern";
		/** Particle preview of the plot while holding a sealed charter. */
		boolean placementPreview = true;
		/** The yellow dots (people) on the realm's plan. */
		boolean peopleDots = true;
		/** The blue dots (soldiers) on the realm's plan. */
		boolean soldierDots = true;
		/** The pink dots (animals) on the realm's plan. */
		boolean animalDots = true;
		/** The boxes of the pets that follow him, top left. */
		boolean petHud = true;
		/** How many blueprints were placed: the controls are shown on screen only the first few times (renamed when they changed). */
		int blueprintHints = 0;
	}

	private static Values values = new Values();

	private ClientConfig() {
	}

	public static void load() {
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			Values loaded = GSON.fromJson(reader, Values.class);
			if (loaded != null) {
				values = loaded;
			}
		} catch (IOException | RuntimeException e) {
			KingdomQuest.LOG.warn("Could not read {}, using defaults", FILE, e);
		}
	}

	private static void save() {
		try (Writer writer = Files.newBufferedWriter(FILE)) {
			GSON.toJson(values, writer);
		} catch (IOException e) {
			KingdomQuest.LOG.warn("Could not save {}", FILE, e);
		}
	}

	public static String theme() {
		return values.theme == null ? "dark" : values.theme;
	}

	public static void setTheme(String theme) {
		values.theme = theme;
		save();
	}

	public static boolean darkMode() {
		return switch (theme()) {
			case "dark" -> true;
			case "light" -> false;
			default -> PackTheme.dark();
		};
	}

	public static Theme colors() {
		return darkMode() ? Theme.DARK : Theme.LIGHT;
	}

	public static boolean modernStyle() {
		return !"vanilla".equals(values.style);
	}

	public static void setModernStyle(boolean modern) {
		values.style = modern ? "modern" : "vanilla";
		save();
	}

	public static boolean placementPreview() {
		return values.placementPreview;
	}

	public static void setPlacementPreview(boolean on) {
		values.placementPreview = on;
		save();
	}

	/** The first few blueprints show the charter's controls on screen; after that, only the info. */
	public static boolean showCharterControls() {
		return values.blueprintHints < 3;
	}

	public static void blueprintPlaced() {
		if (values.blueprintHints < 3) {
			values.blueprintHints++;
			save();
		}
	}

	public static boolean peopleDots() {
		return values.peopleDots;
	}

	public static void setPeopleDots(boolean on) {
		values.peopleDots = on;
		save();
	}

	public static boolean soldierDots() {
		return values.soldierDots;
	}

	public static void setSoldierDots(boolean on) {
		values.soldierDots = on;
		save();
	}

	public static boolean animalDots() {
		return values.animalDots;
	}

	public static void setAnimalDots(boolean on) {
		values.animalDots = on;
		save();
	}

	public static boolean petHud() {
		return values.petHud;
	}

	public static void setPetHud(boolean on) {
		values.petHud = on;
		save();
	}
}
