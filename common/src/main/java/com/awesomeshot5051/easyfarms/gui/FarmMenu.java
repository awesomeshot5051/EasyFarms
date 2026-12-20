package com.awesomeshot5051.easyfarms.gui;

import com.awesomeshot5051.easyfarms.farm.FarmBlock;
import com.awesomeshot5051.easyfarms.farm.FarmBlockEntity;
import com.awesomeshot5051.easyfarms.farm.FarmKind;
import com.awesomeshot5051.easyfarms.registry.ModItems;
import com.awesomeshot5051.easyfarms.tier.FarmTier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import com.awesomeshot5051.easyfarms.util.HandlerSlot;
import com.awesomeshot5051.easyfarms.util.ItemStackHandler;

/** Main farm GUI: three input slots, the tool slot, four take-only output slots, and a button to the Upgrades screen. */
public class FarmMenu extends AbstractContainerMenu {
    public static final int INPUT_X = 52, INPUT_Y = 20, OUTPUT_Y = 51;
    /** The Potion Bottler side screen, right of the farm screen (slot positions relative to the farm screen). */
    public static final int BOTTLER_X = 176 + 4 + 6, BOTTLER_Y = 5 + 24, BOTTLER_OUT_Y = 5 + 58;
    private static final int TOOL_SLOT = FarmBlockEntity.INPUTS;
    private final int firstPlayer;
    private final FarmKind kind;

    private final BlockPos pos;
    private final FarmBlockEntity farm;
    private final ContainerData data;
    private final net.minecraft.world.level.Level level;

    public FarmMenu(int id, Inventory inventory, BlockPos pos, FarmBlockEntity farm) {
        super(ModMenus.FARM.get(), id);
        this.pos = pos;
        this.farm = farm;
        this.level = inventory.player.level();
        // The client only gets the position: the kind comes from the block there.
        this.kind = farm != null ? farm.kind()
                : inventory.player.level().getBlockState(pos).getBlock() instanceof FarmBlock block ? block.kind() : FarmKind.RESOURCE;
        if (farm != null && inventory.player instanceof net.minecraft.server.level.ServerPlayer) farm.setLastUser(inventory.player.getUUID());
        ItemStackHandler inputs = farm != null ? farm.inputs() : new ItemStackHandler(FarmBlockEntity.INPUTS);
        ItemStackHandler tool = farm != null ? farm.toolSlot() : new ItemStackHandler(1);
        ItemStackHandler outputs = farm != null ? farm.outputs() : new ItemStackHandler(FarmBlockEntity.OUTPUTS);

        for (int i = 0; i < FarmBlockEntity.INPUTS; i++) addSlot(new HandlerSlot(inputs, i, INPUT_X + i * 18, INPUT_Y));
        addSlot(new HandlerSlot(tool, 0, INPUT_X + FarmBlockEntity.INPUTS * 18, INPUT_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                // Only things that belong to a tool tier: a tool no tier knows about could never run a recipe.
                return FarmTier.find(inventory.player.level().registryAccess(), stack) != null;
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });
        // A Liquid Farm has a tank bar where the output slots are.
        int outputSlots = kind == FarmKind.LIQUID ? 0 : FarmBlockEntity.OUTPUTS;
        for (int i = 0; i < outputSlots; i++) {
            addSlot(new HandlerSlot(outputs, i, INPUT_X + i * 18, OUTPUT_Y) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return false;
                }
            });
        }
        // The Potion Bottler card's side screen (to the right of the farm screen): glass bottles, gunpowder, then the four bottled potions.
        int bottlerSlots = 0;
        if (kind == FarmKind.LIQUID) {
            ItemStackHandler bottler = farm != null ? farm.bottlerSlots() : new ItemStackHandler(2);
            for (int i = 0; i < 2; i++) {
                final int index = i;
                addSlot(new HandlerSlot(bottler, i, BOTTLER_X + i * 18, BOTTLER_Y) {
                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return stack.is(index == 0 ? net.minecraft.world.item.Items.GLASS_BOTTLE : net.minecraft.world.item.Items.GUNPOWDER);
                    }

                    @Override
                    public boolean isActive() {
                        return bottlerActive();
                    }
                });
            }
            for (int i = 0; i < FarmBlockEntity.OUTPUTS; i++) {
                addSlot(new HandlerSlot(outputs, i, BOTTLER_X + i * 18, BOTTLER_OUT_Y) {
                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return false;
                    }

                    @Override
                    public boolean isActive() {
                        return bottlerActive();
                    }
                });
            }
            bottlerSlots = 2 + FarmBlockEntity.OUTPUTS;
        }
        this.firstPlayer = FarmBlockEntity.INPUTS + 1 + outputSlots + bottlerSlots;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 82 + row * 18, Slot.Section.INVENTORY));
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, 140, Slot.Section.HOTBAR));

        this.data = farm != null ? new ContainerData() {
            @Override
            public int get(int index) {
                return switch (index) {
                    // vanilla syncs each data slot as a 16-bit value: scale the progress pair together so the bar's ratio
                    // survives long cycles (the screen only uses progress / cycle)
                    case 0 -> (int) (farm.getTimer() / progressScale(farm));
                    case 1 -> (int) (Math.ceil(farm.cycleTicks()) / progressScale(farm));
                    case 2 -> (int) (farm.lifetimeLeftTicks() / 24000L);
                    case 3 -> farm.hasInfiniteInputs() ? 1 : 0;
                    case 4 -> farm.isRunning() ? 1 : 0;
                    case 6 -> farm.usesTool() ? 1 : 0;
                    case 7 -> farm.catalystMask();
                    case 8 -> (int) (farm.energyStored() & 0xFFFF);
                    case 9 -> (int) ((farm.energyStored() >> 16) & 0xFFFF);
                    case 10 -> (int) (farm.energyCapacity() & 0xFFFF);
                    case 11 -> (int) ((farm.energyCapacity() >> 16) & 0xFFFF);
                    case 12 -> farm.fluidAmount() & 0xFFFF;
                    case 13 -> farm.fluidCapacity() & 0xFFFF;
                    case 14 -> farm.fluidId() == null ? -1 : net.minecraft.core.registries.BuiltInRegistries.FLUID.getId(
                            net.minecraft.core.registries.BuiltInRegistries.FLUID.getValue(farm.fluidId()));
                    case 15 -> (farm.hasFilterCard() ? 1 : 0) | (farm.hasExportCard() ? 2 : 0) | (farm.showsXp() ? 4 : 0) | (farm.hasCraftingCard() ? 8 : 0) | (farm.hasVariantCard() ? 16 : 0) | (farm.hasRedstoneModes() ? 32 : 0) | (farm.hasBottlerCard() ? 64 : 0);
                    case 16 -> farm.packedSideModes();
                    case 17 -> Math.min(32767, farm.xp());
                    case 18 -> (farm.fluidAmount() >> 16) & 0xFFFF;
                    case 19 -> (farm.fluidCapacity() >> 16) & 0xFFFF;
                    case 20 -> farm.blockReason();
                    case 21 -> farm.redstoneMode() | (farm.pulses() << 2);
                    case 22 -> (int) (farm.cyclesDone() & 0xFFFF);
                    case 23 -> (int) ((Math.min(farm.cyclesDone(), 0x7FFFFFFFL) >> 16) & 0xFFFF);
                    case 24 -> (int) (farm.itemsMade() & 0xFFFF);
                    case 25 -> (int) ((Math.min(farm.itemsMade(), 0x7FFFFFFFL) >> 16) & 0xFFFF);
                    default -> farm.environmentOk() ? 1 : 0;
                };
            }

            @Override
            public void set(int index, int value) {
            }

            @Override
            public int getCount() {
                return 26;
            }
        } : new SimpleContainerData(26);
        addDataSlots(data);
    }

    /**
     * The menu slots a recipe's ingredients go into, in the order of the recipe viewers' input list: the recipe's inputs
     * (slots 0-2), then the tool slot when the recipe uses a tool. Used by the JEI / EMI "move items" button.
     */
    public java.util.List<Slot> recipeSlots(com.awesomeshot5051.easyfarms.recipe.FarmRecipe recipe) {
        java.util.List<Slot> list = new java.util.ArrayList<>();
        for (int i = 0; i < recipe.inputs().size(); i++) list.add(slots.get(i));
        if (recipe.tool().isPresent()) list.add(slots.get(TOOL_SLOT));
        return list;
    }

    /** The player's inventory and hotbar slots (what a recipe viewer takes items from). */
    public java.util.List<Slot> inventorySlots() {
        return new java.util.ArrayList<>(slots.subList(firstPlayer, slots.size()));
    }

    public FarmKind kind() {
        return kind;
    }

    /** Stored energy (ME). ContainerData sends 16 bits at a time. */
    public long energy() {
        return (data.get(8) & 0xFFFFL) | ((data.get(9) & 0xFFFFL) << 16);
    }

    public long energyCapacity() {
        return (data.get(10) & 0xFFFFL) | ((data.get(11) & 0xFFFFL) << 16);
    }

    /** True while a Powered card works in the farm (the energy bar is shown). */
    public boolean powered() {
        return energyCapacity() > 0;
    }

    public int fluidAmount() {
        return (data.get(12) & 0xFFFF) | ((data.get(18) & 0xFFFF) << 16);
    }

    public int fluidCapacity() {
        return Math.max(1, (data.get(13) & 0xFFFF) | ((data.get(19) & 0xFFFF) << 16));
    }

    /** The fluid in the tank (a game fluid or a virtual one such as honey), or null when empty. Read from the farm's client copy. */
    public net.minecraft.resources.Identifier fluidKey() {
        return level != null && level.getBlockEntity(pos) instanceof FarmBlockEntity be ? be.fluidId() : null;
    }

    /** The fluid in the tank, or null when empty. */
    public net.minecraft.world.level.material.Fluid fluid() {
        int id = data.get(14);
        return id < 0 ? null : net.minecraft.core.registries.BuiltInRegistries.FLUID.byId(id);
    }

    /** How much to divide the cycle and its progress by so both fit the 16 bits a menu data slot syncs. */
    private static int progressScale(FarmBlockEntity farm) {
        return Math.max(1, (int) Math.ceil(Math.ceil(farm.cycleTicks()) / 32767.0));
    }

    /** Why the farm is stopped (see {@link FarmBlockEntity#blockReason()}); 0 when it is working or idle. */
    public int blockReason() {
        return data.get(20);
    }

    public int progress() {
        return data.get(0);
    }

    public int cycle() {
        return data.get(1);
    }

    public int daysLeft() {
        return data.get(2);
    }

    public boolean usesTool() {
        return data.get(6) == 1;
    }

    public boolean infinite() {
        return data.get(3) == 1;
    }

    public boolean environmentOk() {
        return data.get(5) == 1;
    }

    public boolean running() {
        return data.get(4) == 1;
    }

    /** True while a Filter card is installed (its button is shown). */
    public boolean hasFilterCard() {
        return (data.get(15) & 1) != 0;
    }

    /** True while an Auto-Export card is installed (the side panel is available). */
    public boolean hasExportCard() {
        return (data.get(15) & 2) != 0;
    }

    /** True while a Chisel card is installed (the variant pop-out is available). */
    public boolean hasVariantCard() {
        return (data.get(15) & 16) != 0;
    }

    /** The output items of the farm's recipe that have variants (from the farm's client copy on the client). */
    public java.util.List<net.minecraft.resources.Identifier> variantSources() {
        if (farm != null) return farm.variantSources();
        return level != null && level.getBlockEntity(pos) instanceof FarmBlockEntity be ? be.variantSources() : java.util.List.of();
    }

    /** The variant currently chosen for an output item (the item itself when none). */
    public net.minecraft.resources.Identifier variantChoice(net.minecraft.resources.Identifier source) {
        FarmBlockEntity be = farm != null ? farm : level != null && level.getBlockEntity(pos) instanceof FarmBlockEntity b ? b : null;
        return be == null ? source : be.variantChoice(source);
    }

    /** Variant picker buttons are numbered from here: {@code VARIANT_BUTTON + sourceIndex * VARIANT_STRIDE + variantIndex}. */
    public static final int VARIANT_BUTTON = 1000, VARIANT_STRIDE = 4096;

    /** True while an Experience card is installed (the collect button is shown). */
    public boolean hasExperienceCard() {
        return (data.get(15) & 4) != 0;
    }

    /** True while a Potion Bottler card is installed: the side screen with the bottle, gunpowder and potion slots is shown. */
    public boolean bottlerActive() {
        return kind == FarmKind.LIQUID && (data.get(15) & 64) != 0;
    }

    /** Index in {@link #slots} of the bottle slot (+0), gunpowder slot (+1) and the four potion slots (+2..+5). */
    public int firstBottlerSlot() {
        return FarmBlockEntity.INPUTS + 1;
    }

    /** True while a Redstone card is installed (the redstone mode button is shown). */
    public boolean hasRedstoneModes() {
        return (data.get(15) & 32) != 0;
    }

    /** The Redstone card's mode: 0 works while powered, 1 while unpowered, 2 one cycle per pulse. */
    public int redstoneMode() {
        return data.get(21) & 3;
    }

    public int pulses() {
        return data.get(21) >> 2;
    }

    /** Finished cycles since the farm was placed (the Statistics pop-out). */
    public long cyclesDone() {
        return (data.get(22) & 0xFFFFL) | ((data.get(23) & 0xFFFFL) << 16);
    }

    /** Items the farm has made since it was placed. */
    public long itemsMade() {
        return (data.get(24) & 0xFFFFL) | ((data.get(25) & 0xFFFFL) << 16);
    }

    /** True while a Crafting card is installed (its button is shown). */
    public boolean hasCraftingCard() {
        return (data.get(15) & 8) != 0;
    }

    /** What a relative face does (0 front, 1 back, 2 left, 3 right, 4 top, 5 bottom): both / input / output / off. */
    public int sideMode(int face) {
        return (data.get(16) >> (face * 2)) & 3;
    }

    /** Experience waiting in the farm (shown capped at 32767). */
    public int xp() {
        return data.get(17);
    }

    /** True while an installed card needs a catalyst: the Catalysts button is shown. */
    public boolean hasCatalystCards() {
        return data.get(7) != 0;
    }

    /** Button 0: open the Upgrades screen. Button 1: open the Catalysts screen (only if a card needs one). */
    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (button == 0 && farm != null && player instanceof ServerPlayer server) {
            MenuOpener.openUpgrades(server, pos, farm, Component.translatable("gui.easy_farms.upgrades"));
            return true;
        }
        if (button == 1 && farm != null && farm.catalystMask() != 0 && player instanceof ServerPlayer server) {
            MenuOpener.openCatalysts(server, pos, farm, Component.translatable("gui.easy_farms.catalysts"));
            return true;
        }
        if (button == 2 && farm != null && farm.hasFilterCard() && player instanceof ServerPlayer server) {
            MenuOpener.openFilter(server, pos, farm, Component.translatable("gui.easy_farms.filter"));
            return true;
        }
        if (button == 3 && farm != null && farm.showsXp()) {
            farm.collectXp(player);
            return true;
        }
        if (button == 11 && farm != null && farm.hasRedstoneModes()) {
            farm.cycleRedstoneMode();
            return true;
        }
        if (button == 10 && farm != null && farm.hasCraftingCard() && player instanceof ServerPlayer server) {
            MenuOpener.openCrafting(server, pos, farm, Component.translatable("gui.easy_farms.crafting"));
            return true;
        }
        if (button >= VARIANT_BUTTON && farm != null && farm.hasVariantCard()) {
            int n = button - VARIANT_BUTTON;
            var sources = farm.variantSources();
            int source = n / VARIANT_STRIDE;
            if (source < sources.size()) farm.chooseVariant(sources.get(source), n % VARIANT_STRIDE);
            return true;
        }
        if (button >= 4 && button < 10 && farm != null && farm.hasExportCard()) {
            farm.cycleSideMode(button - 4);
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < firstPlayer) {
            if (!moveItemStackTo(stack, firstPlayer, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            // Try the tool slot first (it only accepts tier tools), then the inputs.
            boolean toBottler = bottlerActive() && moveItemStackTo(stack, firstBottlerSlot(), firstBottlerSlot() + 2, false);
            if (!toBottler && !moveItemStackTo(stack, TOOL_SLOT, TOOL_SLOT + 1, false) && !moveItemStackTo(stack, 0, FarmBlockEntity.INPUTS, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockEntity(pos) instanceof FarmBlockEntity && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64;
    }
}
