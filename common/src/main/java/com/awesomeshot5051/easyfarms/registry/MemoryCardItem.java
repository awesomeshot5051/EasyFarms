package com.awesomeshot5051.easyfarms.registry;

import com.awesomeshot5051.easyfarms.farm.FarmBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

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
            CompoundTag tag = new CompoundTag();
            tag.put("Settings", farm.exportSettings());
            tag.putString("Kind", farm.kind().id());
            net.minecraft.nbt.ListTag cards = new net.minecraft.nbt.ListTag();
            var access = player.level().registryAccess();
            for (ItemStack stack : farm.installedCardStacks()) cards.add(stack.save(access));
            tag.put("Cards", cards);
            card.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            player.displayClientMessage(Component.translatable("message.easy_farms.memory_copied"), true);
            return;
        }
        CompoundTag tag = data(card);
        if (!tag.contains("Settings")) {
            player.displayClientMessage(Component.translatable("message.easy_farms.memory_empty"), true);
            return;
        }
        int missing = 0;
        List<ItemStack> wanted = readCards(tag, player.level().registryAccess());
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
        farm.importSettings(tag.getCompound("Settings"));
        player.displayClientMessage(missing > 0
                ? Component.translatable("message.easy_farms.memory_pasted_missing", missing)
                : Component.translatable("message.easy_farms.memory_pasted"), true);
    }

    private static List<ItemStack> readCards(CompoundTag tag, net.minecraft.core.HolderLookup.Provider access) {
        List<ItemStack> out = new ArrayList<>();
        for (net.minecraft.nbt.Tag t : tag.getList("Cards", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            ItemStack stack = ItemStack.parseOptional(access, (CompoundTag) t);
            if (!stack.isEmpty()) out.add(stack);
        }
        return out;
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
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && hasData(stack)) {
            if (!level.isClientSide()) {
                stack.remove(DataComponents.CUSTOM_DATA);
                player.displayClientMessage(Component.translatable("message.easy_farms.memory_cleared"), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }
        return super.use(level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        CompoundTag tag = data(stack);
        if (tag.contains("Settings")) {
            String kind = tag.getString("Kind");
            tooltip.add(Component.translatable("item.easy_farms.memory_card.holds", kind.isEmpty() ? Component.translatable("item.easy_farms.memory_card.a_farm")
                    : Component.translatable("block.easy_farms." + kind)).withStyle(ChatFormatting.GRAY));
            List<ItemStack> cards = context.registries() == null ? List.of() : readCards(tag, context.registries());
            if (!cards.isEmpty()) {
                List<Component> names = new ArrayList<>();
                for (ItemStack card : cards) names.add(Component.literal(card.getCount() + "x ").append(card.getHoverName()));
                tooltip.add(Component.translatable("item.easy_farms.memory_card.cards", net.minecraft.network.chat.ComponentUtils.formatList(names, Component.literal(", "))).withStyle(ChatFormatting.GRAY));
            }
            tooltip.add(Component.translatable("item.easy_farms.memory_card.paste").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            tooltip.add(Component.translatable("item.easy_farms.memory_card.copy").withStyle(ChatFormatting.DARK_GRAY));
        }
        super.appendHoverText(stack, context, tooltip, flag);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return hasData(stack) || super.isFoil(stack);
    }
}
