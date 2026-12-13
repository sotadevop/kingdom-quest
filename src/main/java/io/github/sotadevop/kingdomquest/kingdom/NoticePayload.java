package io.github.sotadevop.kingdomquest.kingdom;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server -> client: a short toast in the corner instead of a chat line (user, 2026-12-13: no chat spam), e.g.
 * "Tent I ready" / "6 blocks south-west".
 */
public record NoticePayload(Component title, Component text) implements CustomPacketPayload {
	public static final Type<NoticePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KingdomQuest.MOD_ID, "notice"));
	public static final StreamCodec<RegistryFriendlyByteBuf, NoticePayload> CODEC = StreamCodec.composite(ComponentSerialization.STREAM_CODEC,
			NoticePayload::title, ComponentSerialization.STREAM_CODEC, NoticePayload::text, NoticePayload::new);

	@Override
	public Type<NoticePayload> type() {
		return TYPE;
	}
}
