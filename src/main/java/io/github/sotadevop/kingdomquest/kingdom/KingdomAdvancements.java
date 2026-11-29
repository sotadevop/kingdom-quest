package io.github.sotadevop.kingdomquest.kingdom;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Hidden advancements for the kingdom's milestones (data/kingdomquest/advancement/kingdom/*.json, no display, so they
 * never show in the vanilla screen or as toasts). Other mods can check them; StoryQuest's Kingdom tab uses them for
 * its quests (user, 2026-11-29). Granted from the settlements' state every few seconds, so a kingdom founded before
 * this existed gets them too.
 */
public final class KingdomAdvancements {
	/** Milestone -> when a settlement has reached it. Order = the order of the quests. */
	static final Map<String, Predicate<Settlement>> MILESTONES = new LinkedHashMap<>();

	static {
		MILESTONES.put("founded", s -> s.level(Settlement.MAIN) >= 1);
		MILESTONES.put("hamlet", s -> s.level(Settlement.MAIN) >= 4);
		MILESTONES.put("village", s -> s.level(Settlement.MAIN) >= 7);
		MILESTONES.put("town", s -> s.level(Settlement.MAIN) >= 8);
		MILESTONES.put("castle", s -> s.level(Settlement.MAIN) >= 9);
		MILESTONES.put("citadel", s -> s.level(Settlement.MAIN) >= 11);
		MILESTONES.put("walls", s -> s.level(Progression.WALLS) >= 1);
		MILESTONES.put("gatehouse", s -> s.level(Progression.GATE) >= 2);
		MILESTONES.put("drawbridge", s -> s.level(Progression.GATE) >= 3);
		MILESTONES.put("barracks", s -> s.level(Progression.BARRACKS) >= 1);
		MILESTONES.put("diamond_guard", s -> s.level(Progression.BARRACKS) >= 4);
		MILESTONES.put("guild", s -> s.level(Progression.GUILD) >= 1);
		MILESTONES.put("royal_house", s -> s.level(Progression.ROYAL) >= 1);
		MILESTONES.put("pet", s -> s.level(Progression.KENNEL) >= 1);
		MILESTONES.put("stables", s -> s.level(Progression.STABLES) >= 1);
		MILESTONES.put("farm", s -> s.level(Progression.FARM) >= 1);
		MILESTONES.put("smith", s -> s.level(Progression.SMITH) >= 1);
		MILESTONES.put("storehouse", s -> s.level(Progression.STOREHOUSE) >= 1);
		MILESTONES.put("roads", s -> s.level(Progression.ROADS) >= 1);
		MILESTONES.put("church", s -> s.level(Progression.CHURCH) >= 1);
		MILESTONES.put("tram", s -> s.level(Progression.TRAM) >= 1);
	}

	private KingdomAdvancements() {
	}

	/** Every few seconds: each online lord gets the milestones his settlements have reached (and vassal, if any). */
	static void tick(MinecraftServer server, List<Settlement> all) {
		if (server.getTickCount() % 100 != 37) {
			return;
		}
		List<Fealty.Vassal> vassals = new ArrayList<>();
		try {
			vassals = Fealty.vassals(server);
		} catch (RuntimeException ignored) {
			// no vassals yet
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			for (Settlement s : all) {
				if (!s.owner().equals(p.getUUID())) {
					continue;
				}
				MILESTONES.forEach((key, reached) -> {
					if (reached.test(s)) {
						award(server, p, key);
					}
				});
				for (Fealty.Vassal v : vassals) {
					if (v.liege().id().equals(s.id())) {
						award(server, p, "vassal");
						break;
					}
				}
			}
		}
	}

	static void award(MinecraftServer server, ServerPlayer player, String key) {
		AdvancementHolder a = server.getAdvancements().get(Identifier.fromNamespaceAndPath("kingdomquest", "kingdom/" + key));
		if (a != null && !player.getAdvancements().getOrStartProgress(a).isDone()) {
			player.getAdvancements().award(a, "done");
		}
	}
}
