package io.github.sotadevop.kingdomquest;

import io.github.sotadevop.kingdomquest.charter.RoyalCharterItem;
import io.github.sotadevop.kingdomquest.client.FoundingScreen;
import io.github.sotadevop.kingdomquest.client.KingdomScreen;
import io.github.sotadevop.kingdomquest.client.PlacementPreview;
import io.github.sotadevop.kingdomquest.kingdom.KingdomInfoPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.resources.Identifier;

/** Client entry point: item screens, the kingdom menu and the placement preview. */
public class KingdomQuestClient implements ClientModInitializer {
	/** One toast slot for the kingdom's notices: a new one replaces the one showing. */
	private static final net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId NOTICE =
			new net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId(6000L);

	@Override
	public void onInitializeClient() {
		io.github.sotadevop.kingdomquest.client.ClientConfig.load();
		RoyalCharterItem.openScreen = FoundingScreen::open;
		RoyalCharterItem.blueprintShown = PlacementPreview::pinned;
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.charter.CharterPinPayload.TYPE,
				(payload, context) -> PlacementPreview.pin(payload));
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> PlacementPreview.forget());
		net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(io.github.sotadevop.kingdomquest.npc.KingdomNpc.TYPE,
				io.github.sotadevop.kingdomquest.client.NpcRenderer::new);
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.NoticePayload.TYPE,
				(payload, context) -> net.minecraft.client.gui.components.toasts.SystemToast.addOrUpdate(context.client().gui.toastManager(), NOTICE,
						payload.title(), payload.text()));
		ClientPlayNetworking.registerGlobalReceiver(KingdomInfoPayload.TYPE, (payload, context) -> KingdomScreen.open(payload));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.RealmPayload.TYPE,
				(payload, context) -> io.github.sotadevop.kingdomquest.client.RealmScreen.open(payload));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.NamePayload.TYPE,
				(payload, context) -> context.client().setScreenAndShow(new io.github.sotadevop.kingdomquest.client.NameScreen(payload)));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.StorePayload.TYPE,
				(payload, context) -> io.github.sotadevop.kingdomquest.client.StorehouseScreen.open(payload));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.FealtyPayload.TYPE,
				(payload, context) -> io.github.sotadevop.kingdomquest.client.FealtyScreen.open(payload));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.TramPayload.TYPE,
				(payload, context) -> context.client().setScreenAndShow(new io.github.sotadevop.kingdomquest.client.TramScreen(payload)));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.ChroniclePayload.TYPE,
				(payload, context) -> context.client().setScreenAndShow(new io.github.sotadevop.kingdomquest.client.ChronicleScreen(payload, io.github.sotadevop.kingdomquest.client.Nav.take())));
		ClientPlayNetworking.registerGlobalReceiver(io.github.sotadevop.kingdomquest.kingdom.PetHudPayload.TYPE,
				(payload, context) -> io.github.sotadevop.kingdomquest.client.PetHud.update(payload.json()));
		net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("kingdomquest", "pets"),
				io.github.sotadevop.kingdomquest.client.PetHud::render);
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
				io.github.sotadevop.kingdomquest.client.PetHud.forget());
		ClientTickEvents.END_CLIENT_TICK.register(PlacementPreview::tick);
		io.github.sotadevop.kingdomquest.client.CharterHologram.register();
	}
}
