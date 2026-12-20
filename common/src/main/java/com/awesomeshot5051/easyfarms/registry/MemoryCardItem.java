package com.awesomeshot5051.easyfarms.registry;

import com.awesomeshot5051.easyfarms.farm.FarmBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Copies a farm and pastes it onto another. Sneak-click a farm to copy its settings (redstone mode, side modes, output filters, crafting targets,
 * variant choices) and which upgrade cards it has; click another farm to paste. Pasting installs the cards the farm lacks that you carry
 * (they are taken from your inventory; creative mode needs none) and says how many were missing. Sneak-use the card in the air to clear it.
 */
public class MemoryCardItem extends Item {
    public MemoryCardItem(Properties properties) {
        super(properties);
    }

    private static CompoundTag data(ItemStack card) {
        CustomData data = card.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    public static boolean hasData(ItemStack card) {
        return data(card).contains("Settings");
    }

    /** Server side: sneaking copies the farm onto the card, otherwise the card is pasted onto the farm. */
    public static void use(Player player, FarmBlockEntity farm, ItemStack card) {
        if (player.isShiftKeyDown()) {
            CompoundTag tag = farm.exportSettings();
            tag.putString("Kind", farm.kind().id());
            tag.store("Cards", ItemStack.CODEC.listOf(), farm.installedCardStacks());
            card.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            player.sendOverlayMessage(Component.translatable("message.easy_farms.memory_copied"));
            return;
        }
        CompoundTag tag = data(card);
        if (!tag.contains("Settings")) {
            player.sendOverlayMessage(Component.translatable("message.easy_farms.memory_empty"));
            return;
        }
        int missing = 0;
        List<ItemStack> wanted = tag.read("Cards", ItemStack.CODEC.listOf()).orElse(List.of());
        for (ItemStack want : wanted) {
            int need = want.getCount() - farm.installedCount(want);
            for (; need > 0; need--) {
                ItemStack source = player.getAbilities().instabuild ? want.copyWithCount(1) : findInInventory(player, want);
                if (source == null || !farm.installCard(source.copyWithCount(1))) {
                    missing += need;
                    break;
                }
                if (!player.getAbilities().instabuild) source.shrink(1);
            }
        }
        farm.importSettings(tag);
        player.sendOverlayMessage(missing > 0
                ? Component.translatable("message.easy_farms.memory_pasted_missing", missing)
                : Component.translatable("message.easy_farms.memory_pasted"));
    }

    private static ItemStack findInInventory(Player player, ItemStack want) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, want.copyWithCount(1))) return stack;
        }
        return null;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && hasData(stack)) {
            if (!level.isClientSide()) {
                stack.remove(DataComponents.CUSTOM_DATA);
                player.sendOverlayMessage(Component.translatable("message.easy_farms.memory_cleared"));
            }
            return InteractionResult.SUCCESS;
        }
        return super.use(level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        CompoundTag tag = data(stack);
        if (tag.contains("Settings")) {
            String kind = tag.getStringOr("Kind", "");
            tooltip.accept(Component.translatable("item.easy_farms.memory_card.holds", kind.isEmpty() ? Component.translatable("item.easy_farms.memory_card.a_farm")
                    : Component.translatable("block.easy_farms." + kind)).withStyle(ChatFormatting.GRAY));
            List<ItemStack> cards = tag.read("Cards", ItemStack.CODEC.listOf()).orElse(List.of());
            if (!cards.isEmpty()) {
                List<Component> names = new ArrayList<>();
                for (ItemStack card : cards) names.add(Component.literal(card.getCount() + "x ").append(card.getHoverName()));
                tooltip.accept(Component.translatable("item.easy_farms.memory_card.cards", net.minecraft.network.chat.ComponentUtils.formatList(names, Component.literal(", "))).withStyle(ChatFormatting.GRAY));
            }
            tooltip.accept(Component.translatable("item.easy_farms.memory_card.paste").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            tooltip.accept(Component.translatable("item.easy_farms.memory_card.copy").withStyle(ChatFormatting.DARK_GRAY));
        }
        super.appendHoverText(stack, context, display, tooltip, flag);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return hasData(stack) || super.isFoil(stack);
    }
}
