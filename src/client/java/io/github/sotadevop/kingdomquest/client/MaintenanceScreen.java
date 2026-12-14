package io.github.sotadevop.kingdomquest.client;

import io.github.sotadevop.kingdomquest.kingdom.ActionPayload;
import io.github.sotadevop.kingdomquest.kingdom.KingdomInfoPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The architect's maintenance (user, 2026-12-13): repair, and in red the two steps that can't be undone, Rebuild all
 * and Undo my changes, each behind a confirmation that says what happens and to back up the world first.
 */
public class MaintenanceScreen extends RowsScreen {
	private final KingdomInfoPayload info;

	public MaintenanceScreen(KingdomInfoPayload info, Screen parent) {
		super(Component.translatable("kingdomquest.maintenance.title"), parent);
		this.info = info;
	}

	private void send(String action) {
		ClientPlayNetworking.send(new ActionPayload(this.info.heart(), action));
		this.minecraft.setScreenAndShow(null);
	}

	/** Asks first: what happens, and to back up the world. Yes does it, No comes back here. */
	private void confirm(String key, String action, Object... args) {
		this.minecraft.setScreenAndShow(new ConfirmScreen(yes -> {
			if (yes) {
				send(action);
			} else {
				this.minecraft.setScreenAndShow(this);
			}
		}, Component.translatable(key + ".title"), Component.translatable(key + ".text", args),
				Ui.red(Component.translatable(key + ".yes")), Component.translatable("gui.cancel")));
	}

	@Override
	protected List<Row> rows() {
		boolean idle = this.info.percent() < 0;
		return List.of(
				new Row(Component.translatable("kingdomquest.menu.repair", this.info.damaged()), () -> send("repair"), this.info.damaged() > 0,
						Component.translatable("kingdomquest.maintenance.repair_hint")),
				new Row(Ui.red(Component.translatable("kingdomquest.menu.rebuild")), () -> confirm("kingdomquest.confirm.rebuild", "rebuild"), idle,
						idle ? null : Component.translatable("kingdomquest.maintenance.busy")),
				new Row(Ui.red(Component.translatable("kingdomquest.menu.undo", this.info.changed())),
						() -> confirm("kingdomquest.confirm.undo", "undo_changes", this.info.changed()), idle && this.info.changed() > 0,
						this.info.changed() > 0 ? null : Component.translatable("kingdomquest.maintenance.no_changes")),
				// the kingdom's items made new (user, 2026-12-14: with the other upkeep, not at the steward)
				new Row(Component.translatable("kingdomquest.kit.replace"), () -> send("replace_items"), true,
						Component.translatable("kingdomquest.kit.replace_hint")),
				// the castle gone and its land natural again (user, 2026-12-14)
				new Row(Ui.red(Component.translatable("kingdomquest.menu.remove")), () -> confirm("kingdomquest.confirm.remove", "remove_castle", this.info.name()),
						idle, idle ? Component.translatable("kingdomquest.maintenance.remove_hint") : Component.translatable("kingdomquest.maintenance.busy")));
	}
}
