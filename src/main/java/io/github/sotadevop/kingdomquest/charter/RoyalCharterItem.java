package io.github.sotadevop.kingdomquest.charter;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Right-click opens the founding menu. Sealed (user, 2026-12-13): right-click the ground places the kingdom's
 * blueprint, the gate toward the lord; right-click again founds it; sneak + right-click removes it (or, with none
 * placed, opens the menu to change the charter).
 */
public class RoyalCharterItem extends Item {
	/** Opens the founding menu for the charter in the given hand; replaced by the client. */
	public static BiConsumer<ItemStack, Boolean> openScreen = (stack, offhand) -> {
	};
	/** Whether this client shows a placed blueprint; replaced by the client. */
	public static BooleanSupplier blueprintShown = () -> false;

	public RoyalCharterItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		CharterData data = stack.get(RoyalCharter.DATA);
		if (level.isClientSide()) {
			// with a blueprint placed the server founds it or (sneaking) takes it away; the menu stays shut
			if (data == null || !blueprintShown.getAsBoolean()) {
				openScreen.accept(stack, hand == InteractionHand.OFF_HAND);
			}
		} else if (data != null && player instanceof net.minecraft.server.level.ServerPlayer sp
				&& io.github.sotadevop.kingdomquest.kingdom.Settlements.hasBlueprint(sp.getUUID())
				&& io.github.sotadevop.kingdomquest.kingdom.Settlements.useCharter(sp, data, null)) {
			stack.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	/** Sealed charter on a block: the blueprint on the top of it, or (one placed) founding it, or (sneaking) removing it. */
	@Override
	public InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
		ItemStack stack = context.getItemInHand();
		CharterData data = stack.get(RoyalCharter.DATA);
		Player player = context.getPlayer();
		if (data == null || player == null) {
			return use(context.getLevel(), player, context.getHand());
		}
		boolean placed = context.getLevel().isClientSide() ? blueprintShown.getAsBoolean()
				: io.github.sotadevop.kingdomquest.kingdom.Settlements.hasBlueprint(player.getUUID());
		boolean top = context.getClickedFace() == net.minecraft.core.Direction.UP;
		if (!placed && (player.isShiftKeyDown() || !top)) {
			return use(context.getLevel(), player, context.getHand());
		}
		if (player instanceof net.minecraft.server.level.ServerPlayer sp
				&& io.github.sotadevop.kingdomquest.kingdom.Settlements.useCharter(sp, data, placed || top ? context.getClickedPos() : null)) {
			stack.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
		CharterData d = stack.get(RoyalCharter.DATA);
		if (d == null) {
			lines.accept(Component.translatable("item.kingdomquest.royal_charter.tooltip").withStyle(ChatFormatting.GRAY));
			return;
		}
		lines.accept(Component.literal(d.name()).withStyle(ChatFormatting.GOLD));
		lines.accept(Component.translatable("item.kingdomquest.royal_charter.sealed").withStyle(ChatFormatting.GRAY));
		lines.accept(Component.translatable("kingdomquest.founding.color").append(": ")
				.append(Component.translatable("color.minecraft." + DyeColor.byId(d.color()).getName())).withStyle(ChatFormatting.GRAY));
	}
}
