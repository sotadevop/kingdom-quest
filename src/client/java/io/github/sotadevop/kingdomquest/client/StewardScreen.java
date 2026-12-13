package io.github.sotadevop.kingdomquest.client;

import io.github.sotadevop.kingdomquest.kingdom.ActionPayload;
import io.github.sotadevop.kingdomquest.kingdom.KingdomInfoPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The steward runs the realm, the architect builds it (user, 2026-12-13): the kingdom's colour, the drawbridge, the
 * realm (map, travel, names, people, animals) and the chronicle. A top-level window: Done closes it.
 */
public class StewardScreen extends RowsScreen {
	private final KingdomInfoPayload info;

	public StewardScreen(KingdomInfoPayload info) {
		super(Component.translatable("kingdomquest.steward.title", info.name()), null);
		this.info = info;
	}

	/** Asks the server for a screen that leads back here. */
	private void ask(String action) {
		Nav.expect(this);
		ClientPlayNetworking.send(new ActionPayload(this.info.heart(), action));
	}

	@Override
	protected List<Row> rows() {
		List<Row> rows = new ArrayList<>();
		rows.add(new Row(Component.translatable("kingdomquest.realm.open"), () -> ask("realm|steward"), true,
				Component.translatable("kingdomquest.steward.realm_hint")));
		rows.add(new Row(Component.translatable("kingdomquest.chronicle.open"), () -> ask("chronicle"), true, null));
		rows.add(new Row(Component.translatable("kingdomquest.kit.replace"), () -> {
			ClientPlayNetworking.send(new ActionPayload(this.info.heart(), "replace_items"));
			this.minecraft.setScreenAndShow(null);
		}, true, Component.translatable("kingdomquest.kit.replace_hint")));
		rows.add(new Row(Component.translatable("kingdomquest.menu.color"),
				() -> this.minecraft.setScreenAndShow(new ColorScreen(this.info.heart(), this.info.color(), this)), this.info.percent() < 0,
				this.info.percent() < 0 ? null : Component.translatable("kingdomquest.maintenance.busy")));
		if (this.info.bridge() >= 0) {
			rows.add(new Row(Component.translatable(this.info.bridge() == 1 ? "kingdomquest.bridge.lower" : "kingdomquest.bridge.raise"), () -> {
				ClientPlayNetworking.send(new ActionPayload(this.info.heart(), "bridge"));
				this.minecraft.setScreenAndShow(null);
			}, true, null));
		}
		return rows;
	}
}
