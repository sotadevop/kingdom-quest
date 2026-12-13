package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client, twice a second: the pets following the lord for the pet HUD, as a JSON list (see Pets). */
public record PetHudPayload(String json) implements CustomPacketPayload {
	public static final Type<PetHudPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KingdomQuest.MOD_ID, "pet_hud"));
	public static final StreamCodec<RegistryFriendlyByteBuf, PetHudPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.stringUtf8(1 << 14), PetHudPayload::json, PetHudPayload::new);

	@Override
	public Type<PetHudPayload> type() {
		return TYPE;
	}
}
