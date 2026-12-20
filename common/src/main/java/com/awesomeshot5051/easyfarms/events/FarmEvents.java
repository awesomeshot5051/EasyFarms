package com.awesomeshot5051.easyfarms.events;

import com.awesomeshot5051.easyfarms.farm.FarmBlock;
import com.awesomeshot5051.easyfarms.farm.FarmBlockEntity;
import com.awesomeshot5051.easyfarms.tier.FarmUpgrade;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.Holder;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.DropItemDispenseBehavior;
import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;

/**
 * The old farms' special interactions: shift-use with a card or dye, and dispensers with dye.
 * The loaders hook {@link #allowsSneakUse} into their right-click event and call {@link #patchDyeDispensing}.
 */
public final class FarmEvents {
    private FarmEvents() {
    }

    /**
     * Vanilla skips a block's use when you sneak with an item in hand. Cards, dyes and the Memory Card should still work while sneaking,
     * so the farm is allowed to handle them (the old farms did the same for an empty hand).
     */
    public static boolean allowsSneakUse(Level level, BlockPos pos, ItemStack held) {
        if (!(level.getBlockState(pos).getBlock() instanceof FarmBlock)) return false;
        return held.has(DataComponents.DYE) || FarmUpgrade.isCard(level.registryAccess(), held)
                || held.is(com.awesomeshot5051.easyfarms.registry.ModItems.MEMORY_CARD.get());   // sneak-click copies; without this vanilla never calls the block
    }

    /** Registered under {@code easy_farms:dye_farm} so the behaviour is a proper dispense behaviour type. */
    public static final MapCodec<DyeDispenseBehavior> DYE_CODEC = MapCodec.unit(DyeDispenseBehavior::new);

    /** True for a dye item (also other mods' dyes, which extend {@link net.minecraft.world.item.DyeItem}). */
    public static boolean isDye(net.minecraft.world.item.Item item) {
        return item instanceof net.minecraft.world.item.DyeItem;
    }

    /**
     * Dispensing is data in 26.4 (a component on the item). The loaders call this from their "modify default components" event for every
     * dye, so the dispenser first tries to recolour a farm and otherwise drops the dye as before.
     */
    public static void patchDyeDispensing(DataComponentMap.Builder components) {
        components.set(DataComponents.DISPENSE_BEHAVIOR, Holder.direct(List.<DispenseBehavior>of(new DyeDispenseBehavior(), DropItemDispenseBehavior.INSTANCE)));
    }

    /** A dispenser facing a farm with dye in it recolours the farm. Otherwise it does nothing, and the next behaviour (dropping the dye) runs. */
    public static class DyeDispenseBehavior implements DispenseBehavior {
        @Override
        public DispenseResult execute(BlockSource source, ItemStack stack) {
            Direction facing = source.state().getValue(DispenserBlock.FACING);
            BlockPos target = source.pos().relative(facing);
            DyeColor dye = stack.get(DataComponents.DYE);
            if (dye != null && source.level().getBlockEntity(target) instanceof FarmBlockEntity farm && farm.canDye()) {
                farm.setColor(dye);
                stack.shrink(1);
                return DispenseResult.success(stack);
            }
            return DispenseResult.failure();
        }

        @Override
        public MapCodec<? extends DispenseBehavior> codec() {
            return DYE_CODEC;
        }
    }
}
