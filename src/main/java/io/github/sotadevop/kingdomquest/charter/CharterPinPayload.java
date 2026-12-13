package io.github.sotadevop.kingdomquest.charter;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server -> client: the charter's blueprint was placed ({@code on}, with the heart and the settlement rotation the
 * gate gets) or taken away. The client draws it there until it is founded or removed.
 */
public record CharterPinPayload(boolean on, BlockPos heart, int rotation) implements CustomPacketPayload {
	public static final Type<CharterPinPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KingdomQuest.MOD_ID, "charter_pin"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CharterPinPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, CharterPinPayload::on, BlockPos.STREAM_CODEC, CharterPinPayload::heart, ByteBufCodecs.VAR_INT, CharterPinPayload::rotation,
			CharterPinPayload::new);

	@Override
	public Type<CharterPinPayload> type() {
		return TYPE;
	}
}
