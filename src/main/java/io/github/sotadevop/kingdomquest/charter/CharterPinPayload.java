package io.github.sotadevop.kingdomquest.charter;

import io.github.sotadevop.kingdomquest.KingdomQuest;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server -> client: the charter's blueprint was placed ({@code on}) or taken away. With it the land the first camp
 * will stand on, as the founding will shape it. {@code foundation} is the block he clicked: only it founds the kingdom.
 * {@code heart} is where the camp goes (the plan may move it onto its
 * plateau), and for every column of the square {@code radius} around it the natural top and the shaped top, relative
 * to the heart's y ({@link #SAME}: nothing changes there). Columns go x-major: index (dx + radius) * size + (dz + radius).
 */
public record CharterPinPayload(boolean on, BlockPos heart, BlockPos foundation, int rotation, int radius, byte[] natural, byte[] shaped)
		implements CustomPacketPayload {
	/** A column the founding leaves as it is (or one under water, or unknown). */
	public static final byte SAME = Byte.MIN_VALUE;

	public static final Type<CharterPinPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KingdomQuest.MOD_ID, "charter_pin"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CharterPinPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, CharterPinPayload::on, BlockPos.STREAM_CODEC, CharterPinPayload::heart, BlockPos.STREAM_CODEC,
			CharterPinPayload::foundation, ByteBufCodecs.VAR_INT, CharterPinPayload::rotation,
			ByteBufCodecs.VAR_INT, CharterPinPayload::radius, ByteBufCodecs.BYTE_ARRAY, CharterPinPayload::natural, ByteBufCodecs.BYTE_ARRAY,
			CharterPinPayload::shaped, CharterPinPayload::new);

	/** The blueprint is gone. */
	public static CharterPinPayload off() {
		return new CharterPinPayload(false, BlockPos.ZERO, BlockPos.ZERO, 0, 0, new byte[0], new byte[0]);
	}

	@Override
	public Type<CharterPinPayload> type() {
		return TYPE;
	}
}
