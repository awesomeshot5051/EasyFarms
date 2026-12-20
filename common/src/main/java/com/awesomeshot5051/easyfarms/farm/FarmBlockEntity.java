package com.awesomeshot5051.easyfarms.farm;

import com.awesomeshot5051.easyfarms.Config;
import com.awesomeshot5051.easyfarms.EasyFarms;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipe;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipeInput;
import com.awesomeshot5051.easyfarms.recipe.ModRecipes;
import com.awesomeshot5051.easyfarms.registry.ModDataComponents;
import com.awesomeshot5051.easyfarms.registry.ModItems;
import com.awesomeshot5051.easyfarms.upgrade.UpgradeEffect;
import com.awesomeshot5051.easyfarms.tier.FarmTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.DyeColor;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import net.minecraft.world.WorldlyContainer;
import com.awesomeshot5051.easyfarms.util.ItemStackHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The block entity behind all four farms (resource, plant, mob and liquid). It holds three input slots, the tool slot, four outputs and the upgrade cards,
 * finds the machine recipe that matches the inputs + tool, and runs it.
 */
public class FarmBlockEntity extends BlockEntity {
    public static final int INPUTS = 3;
    public static final int OUTPUTS = 4;
    public static final int UPGRADE_SLOTS = 18;
    private static final long TICKS_PER_DAY = 24000L;

    private final ItemStackHandler inputs = new ItemStackHandler(INPUTS) {
        @Override
        protected void onContentsChanged(int slot) {
            contentsChanged();
        }
    };
    private final ItemStackHandler toolSlot = new ItemStackHandler(1) {
        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            // a different tool starts its own lifetime; a toolless recipe's countdown belongs to its inputs, so
            // swapping the tool must not restart it
            if (recipe == null || !recipe.value().toolless()) operatingTicks = 0;
            toolWear = 0;
            contentsChanged();
        }
    };
    private final ItemStackHandler outputs = new ItemStackHandler(OUTPUTS) {
        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return outputLimit(stack);
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };
    /** The Inscriber card's press (an item in the easy_farms:inscriber_presses tag). Never consumed. */
    private final ItemStackHandler press = new ItemStackHandler(1) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return stack.is(PRESS_TAG);
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            contentsChanged();
        }
    };
    /** The Potion Bottler card's two slots: 0 glass bottles, 1 gunpowder (optional). Shown in the Liquid Farm's side screen while the card is installed. */
    private final ItemStackHandler bottler = new ItemStackHandler(2) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return stack.is(slot == 0 ? Items.GLASS_BOTTLE : Items.GUNPOWDER);
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };
    public static final net.minecraft.tags.TagKey<Item> PRESS_TAG = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
            net.minecraft.resources.Identifier.fromNamespaceAndPath(com.awesomeshot5051.easyfarms.EasyFarms.MODID, "inscriber_presses"));

    /** The farm's 18 catalyst slots, shared out between the installed cards (see {@link #catalystOwners()}). */
    private final ItemStackHandler catalysts = new ItemStackHandler(UPGRADE_SLOTS) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return isCatalystValid(slot, stack);
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };

    private final ItemStackHandler upgrades = new ItemStackHandler(UPGRADE_SLOTS) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return canInstall(stack, slot);
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return cardLimit(stack);
        }

        @Override
        protected void onContentsChanged(int slot) {
            contentsChanged();
            if (catalystSync) catalystDirty = true;
            else reconcileCatalysts();
        }
    };

    /**
     * Outside view for hoppers and pipes. Every side except the back lets inputs accept and outputs only give. The back
     * (the side opposite the way the farm faces) only feeds the catalyst slots, so a hopper or pipe there keeps them stocked.
     * Slots 0-2 are the inputs, 3-6 the outputs, 7-24 the catalysts. Each loader exposes it through its own item-transfer API.
     */
    private final WorldlyContainer automation = new WorldlyContainer() {
        private static final int FIRST_OUTPUT = INPUTS, FIRST_CATALYST = INPUTS + OUTPUTS, FIRST_BOTTLER = INPUTS + OUTPUTS + UPGRADE_SLOTS;
        private final int[] sides = {0, 1, 2, 3, 4, 5, 6};
        private final int[] back = java.util.stream.IntStream.range(FIRST_CATALYST, FIRST_BOTTLER + 2).toArray();

        @Override
        public int[] getSlotsForFace(Direction side) {
            boolean isBack = side == getBlockState().getValue(FarmBlock.FACING).getOpposite();
            if (side != null && anyEffect(UpgradeEffect::exportsOutputs)) {
                switch (sideMode(side)) {
                    case SIDE_OFF -> {
                        return new int[0];
                    }
                    case SIDE_INPUT -> {
                        return isBack ? back : new int[]{0, 1, 2};
                    }
                    case SIDE_OUTPUT -> {
                        return new int[]{3, 4, 5, 6};
                    }
                    default -> {
                    }
                }
            }
            return isBack ? back : sides;
        }

        @Override
        public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
            if (side != null && anyEffect(UpgradeEffect::exportsOutputs) && (sideMode(side) == SIDE_OUTPUT || sideMode(side) == SIDE_OFF)) return false;
            return canPlaceItem(slot, stack);
        }

        @Override
        public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
            if (side != null && anyEffect(UpgradeEffect::exportsOutputs) && (sideMode(side) == SIDE_INPUT || sideMode(side) == SIDE_OFF)) return false;
            return slot >= FIRST_OUTPUT && slot < FIRST_CATALYST;
        }

        @Override
        public int getContainerSize() {
            return FIRST_BOTTLER + 2;
        }

        @Override
        public boolean isEmpty() {
            return inputs.isEmpty() && outputs.isEmpty() && catalysts.isEmpty() && bottler.isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            if (slot < FIRST_OUTPUT) return inputs.getStackInSlot(slot);
            if (slot < FIRST_CATALYST) return outputs.getStackInSlot(slot - FIRST_OUTPUT);
            if (slot >= FIRST_BOTTLER) return bottler.getStackInSlot(slot - FIRST_BOTTLER);
            return catalysts.getStackInSlot(slot - FIRST_CATALYST);
        }

        @Override
        public int getMaxStackSize() {
            return 64;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return canTakeItemThroughFace(slot, ItemStack.EMPTY, null) ? outputs.extractItem(slot - FIRST_OUTPUT, amount, false) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return canTakeItemThroughFace(slot, ItemStack.EMPTY, null) ? outputs.removeItemNoUpdate(slot - FIRST_OUTPUT) : ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot < FIRST_OUTPUT) inputs.setStackInSlot(slot, stack);
            else if (slot < FIRST_CATALYST) outputs.setStackInSlot(slot - FIRST_OUTPUT, stack);
            else if (slot >= FIRST_BOTTLER) bottler.setStackInSlot(slot - FIRST_BOTTLER, stack);
            else catalysts.setStackInSlot(slot - FIRST_CATALYST, stack);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            if (slot < FIRST_OUTPUT) return inputs.isItemValid(slot, stack);
            if (slot < FIRST_CATALYST) return false;
            if (slot >= FIRST_BOTTLER) return hasBottlerCard() && bottler.isItemValid(slot - FIRST_BOTTLER, stack);
            return catalysts.isItemValid(slot - FIRST_CATALYST, stack);
        }

        @Override
        public void setChanged() {
            FarmBlockEntity.this.setChanged();
        }

        @Override
        public boolean stillValid(net.minecraft.world.entity.player.Player player) {
            return false;
        }

        @Override
        public void clearContent() {
        }
    };

    private final FarmKind kind;
    private boolean recipeDirty = true;
    /** Fractions of a durability point owed to the tool; it wears out exactly as the lifetime ends. */
    private double toolWear;
    private final int[] catalystOwner = newCatalystOwners();
    /** Set after loading or restoring a farm without a saved layout: the next tick adopts the canonical layout without moving stacks. */
    private boolean catalystSync;
    private boolean catalystDirty;
    private List<UpgradeEffect> effectCache;
    /** Cards with a block-below rule depend on the world, so their cached effects are rebuilt now and then. */
    private boolean effectsDependOnWorld;
    private long effectCacheTick;
    private java.util.UUID lastUser;
    @Nullable
    private RecipeHolder<FarmRecipe> recipe;
    private DyeColor color = DyeColor.WHITE;
    /** Set while a Silk Touch break is in progress: the contents travel with the item instead of dropping. */
    private boolean keepContents;
    /** Game time keepContents was set: the flag only counts for the break it was set for (a cancelled break must not leave it armed). */
    private long keepContentsAt;
    /** Energy (ME) stored by the Powered card's buffer. */
    private long energy;
    /** Experience points waiting to be collected (Experience card, smelting Resource Farms). */
    private int xp;
    /** Filter card: the outputs blocked for each recipe id (kept per recipe, so changing the inputs shows that recipe's own list). */
    private final java.util.Map<net.minecraft.resources.Identifier, java.util.Set<net.minecraft.resources.Identifier>> blockedOutputs = new java.util.HashMap<>();
    /** Crafting card: the items the farm crafts its outputs into (in order), set on the card's screen. */
    private final List<net.minecraft.resources.Identifier> craftTargets = new ArrayList<>();
    public static final int CRAFT_TARGETS = 6;
    /** Chisel card: for each output item, the variant of it the farm makes instead (a missing entry = the item itself). */
    private final java.util.Map<net.minecraft.resources.Identifier, net.minecraft.resources.Identifier> variantChoice = new java.util.HashMap<>();
    /** Client copy of {@link #variantSources()}: the server writes it into the update tag. */
    private List<net.minecraft.resources.Identifier> clientVariantSources = List.of();
    /** Auto-Export card: what each face does, indexed by relative face (front, back, left, right, top, bottom). */
    private final byte[] sideModes = new byte[6];
    public static final int SIDE_BOTH = 0, SIDE_INPUT = 1, SIDE_OUTPUT = 2, SIDE_OFF = 3;
    private long exportTick;
    /** The Liquid Farm's tank: fluid id (null = empty) and millibuckets. */
    @Nullable
    private net.minecraft.resources.Identifier fluidId;
    private int fluidAmount;
    private long timer;
    /** Lifetime statistics, shown by Jade / The One Probe: finished cycles and the items they made. */
    private long cyclesDone;
    private long itemsMade;
    /** Ticks the recipe has really been running since its inputs were last used up. */
    private long operatingTicks;
    /** Redstone card: what the signal does ({@link #RS_ON}, {@link #RS_OFF}, {@link #RS_PULSE}). */
    private byte redstoneMode;
    public static final int RS_ON = 0, RS_OFF = 1, RS_PULSE = 2, RS_MODES = 3;
    /** Pulse mode: cycles still owed to rising edges that arrived; one is spent per finished cycle. */
    private int pulses;
    public static final int MAX_PULSES = 16;
    private boolean prevSignal;
    /** Tool Restock card: set when the tool broke, until a replacement is found; the broken tool's item and tool tag say what to look for. */
    private boolean restockPending;
    private String restockItem = "", restockTag = "";
    private int restockRank;
    /** Input Feed card: what each input slot held before the farm used up its inputs (empty = nothing owed). */
    private final ItemStack[] feedOwed = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
    /** Fuel card: working ticks the burning fuel item has left. */
    private int fuelBurn;

    // Client copies of what the renderer needs; the server fills them through the update tag.
    @Nullable
    private FarmRecipe.Visual clientVisual;
    private double clientCycleTicks = 1;
    private int clientVisualTicks;

    public FarmBlockEntity(BlockPos pos, BlockState state) {
        super(EasyFarms.FARM_BE.get(), pos, state);
        this.kind = ((FarmBlock) state.getBlock()).kind();
    }

    public FarmKind kind() {
        return kind;
    }

    public ItemStackHandler inputs() {
        return inputs;
    }

    public ItemStackHandler toolSlot() {
        return toolSlot;
    }

    public ItemStackHandler catalysts() {
        return catalysts;
    }

    /**
     * The catalyst items the card in this upgrade slot needs, one entry per distinct catalyst ingredient (so one catalyst
     * slot each); empty if there is no card, or it needs none.
     */
    public List<String> catalystItemsFor(int slot) {
        if (level == null) return List.of();
        com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), upgrades.getStackInSlot(slot));
        return upgrade == null ? List.of() : upgrade.catalystItems();
    }

    /** Bit i is set while the card in upgrade slot i needs a catalyst (shown by the Catalysts button). */
    public int catalystMask() {
        int mask = 0;
        for (int i = 0; i < UPGRADE_SLOTS; i++) if (!catalystItemsFor(i).isEmpty()) mask |= 1 << i;
        return mask;
    }

    // ---- catalyst slots: 18 in all, shared out between the installed cards ----

    /** For each catalyst slot, the upgrade slot whose card owns it, or -1. A card owns one slot per catalyst ingredient. */
    public int[] catalystOwners() {
        return catalystOwner.clone();
    }

    /** The catalyst slots owned by this upgrade slot's card, ascending; the j-th takes the card's j-th catalyst item. */
    public List<Integer> catalystSlotsOf(int upgradeSlot) {
        List<Integer> owned = new ArrayList<>();
        for (int h = 0; h < catalystOwner.length; h++) if (catalystOwner[h] == upgradeSlot) owned.add(h);
        return owned;
    }

    /** Which item the catalyst slot takes: the matching catalyst item of the card that owns it, or null if unowned. */
    @org.jetbrains.annotations.Nullable
    public String catalystItemOf(int catalystSlot) {
        int owner = catalystOwner[catalystSlot];
        if (owner < 0) return null;
        List<String> items = catalystItemsFor(owner);
        int sub = catalystSlotsOf(owner).indexOf(catalystSlot);
        return sub >= 0 && sub < items.size() ? items.get(sub) : null;
    }

    public boolean isCatalystValid(int catalystSlot, ItemStack stack) {
        String item = catalystItemOf(catalystSlot);
        if (item == null) return false;
        if (item.equals(com.awesomeshot5051.easyfarms.upgrade.UpgradeEffects.Fuel.FUEL_SLOT)) return fuelTime(stack) > 0;
        return com.awesomeshot5051.easyfarms.upgrade.UpgradeRules.matchesAny(List.of(item), stack);
    }

    /** The layout the slots should have: each installed card, in slot order, gets the next free catalyst slots. */
    private int[] canonicalCatalystLayout() {
        int[] layout = new int[UPGRADE_SLOTS];
        java.util.Arrays.fill(layout, -1);
        int next = 0;
        for (int i = 0; i < UPGRADE_SLOTS; i++) {
            for (int n = catalystItemsFor(i).size(); n > 0 && next < UPGRADE_SLOTS; n--) layout[next++] = i;
        }
        return layout;
    }

    /**
     * Rebuilds the catalyst layout after the cards changed. Stacks follow their (card, n-th ingredient) to the new slot;
     * a stack that no longer has a home, or no longer fits its slot, goes back into the world.
     */
    private void reconcileCatalysts() {
        if (level == null || level.isClientSide()) return;
        int[] target = canonicalCatalystLayout();
        if (java.util.Arrays.equals(target, catalystOwner) && catalystStacksFit()) return;
        // Key of an old slot: owner * 64 + n-th slot of that owner.
        java.util.Map<Integer, ItemStack> keyed = new java.util.HashMap<>();
        int[] seen = new int[UPGRADE_SLOTS];
        for (int h = 0; h < UPGRADE_SLOTS; h++) {
            ItemStack stack = catalysts.getStackInSlot(h);
            int owner = catalystOwner[h];
            if (owner < 0) {
                dropCatalyst(stack);
            } else if (!stack.isEmpty()) {
                keyed.put(owner * 64 + seen[owner], stack.copy());
            }
            if (owner >= 0) seen[owner]++;
            catalysts.setStackInSlot(h, ItemStack.EMPTY);
        }
        System.arraycopy(target, 0, catalystOwner, 0, UPGRADE_SLOTS);
        int[] placed = new int[UPGRADE_SLOTS];
        for (int h = 0; h < UPGRADE_SLOTS; h++) {
            int owner = catalystOwner[h];
            if (owner < 0) continue;
            int sub = placed[owner]++;
            ItemStack stack = keyed.remove(owner * 64 + sub);
            if (stack == null) continue;
            if (isCatalystValid(h, stack)) catalysts.setStackInSlot(h, stack);
            else dropCatalyst(stack);
        }
        for (ItemStack leftover : keyed.values()) dropCatalyst(leftover);
        setChanged();
    }

    private boolean catalystStacksFit() {
        for (int h = 0; h < UPGRADE_SLOTS; h++) {
            ItemStack stack = catalysts.getStackInSlot(h);
            if (!stack.isEmpty() && !isCatalystValid(h, stack)) return false;
        }
        return true;
    }

    private void dropCatalyst(ItemStack stack) {
        if (!stack.isEmpty()) Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY() + 1, worldPosition.getZ(), stack);
    }

    public ItemStackHandler outputs() {
        return outputs;
    }

    public ItemStackHandler upgrades() {
        return upgrades;
    }

    public WorldlyContainer automation() {
        return automation;
    }

    public ItemStackHandler bottlerSlots() {
        return bottler;
    }

    public ItemStackHandler pressSlot() {
        return press;
    }

    /** True if the named press is installed. */
    public boolean hasPress(net.minecraft.resources.Identifier id) {
        ItemStack stack = press.getStackInSlot(0);
        return !stack.isEmpty() && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id);
    }

    /** Rolls drop entries with this farm's tool enchantments and cards. */
    public void rollInto(List<DropEntry> entries, List<ItemStack> out) {
        if (!(level instanceof ServerLevel server) || recipe == null) return;
        boolean smelter = false;
        for (UpgradeEffect e : effects()) smelter |= e.smelts(recipe.value());
        boolean fortune = enchantLevel(Enchantments.FORTUNE) > 0;
        boolean silk = enchantLevel(Enchantments.SILK_TOUCH) > 0;
        boolean looting = kind == FarmKind.MOB && enchantLevel(Enchantments.LOOTING) > 0;
        boolean fire = enchantLevel(Enchantments.FIRE_ASPECT) > 0;
        for (DropEntry entry : entries) entry.roll(server, this, fortune, looting, silk, smelter, fire, out);
    }

    public ItemStack getTool() {
        return toolSlot.getStackInSlot(0);
    }

    /**
     * Nether recipes run anywhere with the Nether upgrade installed. Without it, a recipe that names an environment
     * (dimension, block under the farm) only runs there; recipes without one always run.
     */
    public boolean environmentOk() {
        if (recipe == null || level == null) return true;
        FarmRecipe r = recipe.value();
        for (UpgradeEffect e : effects()) if (e.waivesEnvironment(r)) return true;
        return r.environment().map(env -> env.satisfiedAt(level, worldPosition)).orElse(true);
    }

    public long getTimer() {
        return timer;
    }

    /** Why a farm with a recipe is not working right now: 0 nothing, 1 wrong environment, 2 paused (redstone or energy), 3 outputs full, 4 missing fluid, 5 out of fuel. */
    public int blockReason() {
        if (recipe == null) return 0;
        if (!environmentOk()) return 1;
        if (isPaused()) return anyEffect(e -> e.outOfFuel(this)) ? 5 : 2;
        if (!hasOutputRoom()) return 3;
        if (!fluidInputOk()) return 4;
        return 0;
    }

    public boolean isRunning() {
        return level != null && level.isClientSide() ? clientVisual != null : recipe != null;
    }

    @Nullable
    public FarmRecipe.Visual getVisual() {
        return level != null && level.isClientSide() ? clientVisual : (recipe == null ? null : resolvedVisual(recipe.value()));
    }

    private FarmRecipe.Visual resolvedVisual(FarmRecipe r) {
        return r.dyeable() ? new FarmRecipe.Visual(r.visual().type(), DyeColors.recolor(r.visual().target(), color), r.visual().input(), r.visual().result()) : r.visual();
    }

    public DyeColor getColor() {
        return color;
    }

    /** Dyeing works while the farm runs a dyeable recipe, or while it is idle (so a colour can be set up front). */
    public boolean canDye() {
        return recipe == null || recipe.value().dyeable();
    }

    public void setColor(DyeColor newColor) {
        if (color == newColor) return;
        color = newColor;
        sync();
    }

    /**
     * True if this farm accepts the card in this slot: it is a registered card for this farm kind, the farm does not
     * hold that card in another slot yet, and the card's restrictions (exclusive / required cards, tool enchantments)
     * allow it next to what is installed. Slot {@code -1} means "any free slot".
     */
    public boolean canInstall(ItemStack card, int slot) {
        return installProblem(card, slot) == null && isInstallable(card, slot);
    }

    private boolean isInstallable(ItemStack card, int slot) {
        if (level == null || card.isEmpty()) return false;
        com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), card);
        if (upgrade == null || !upgrade.kinds().contains(kind) || !upgrade.available()) return false;
        int holder = holderSlot(upgrade, slot);
        if (holder >= 0) {
            // A card lives in one slot; more of the same card stack into it (up to its max_count), but only via "any free slot".
            if (slot != -1) return false;
            return upgrades.getStackInSlot(holder).getCount() < upgrade.allowedCount(kind, installedIds());
        }
        return true;
    }

    /** The slot (other than {@code except}) already holding this card, or -1. */
    private int holderSlot(com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade, int except) {
        for (int i = 0; i < upgrades.getSlots(); i++) {
            if (i != except && upgrade.matches(upgrades.getStackInSlot(i))) return i;
        }
        return -1;
    }

    private List<net.minecraft.resources.Identifier> installedIds() {
        List<net.minecraft.resources.Identifier> ids = new ArrayList<>();
        if (level == null) return ids;
        for (com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade : installedUpgrades(-1)) {
            var id = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.id(level.registryAccess(), upgrade);
            if (id != null) ids.add(id);
        }
        return ids;
    }

    /** How many of this card one upgrade slot may hold right now. */
    private int cardLimit(ItemStack card) {
        if (level == null) return 1;
        com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), card);
        return upgrade == null ? 1 : upgrade.allowedCount(kind, installedIds());
    }

    /** Why the card's restrictions forbid it here (shown to the player), or null if they do not. */
    @Nullable
    public net.minecraft.network.chat.Component installProblem(ItemStack card, int slot) {
        if (!isInstallable(card, slot)) return null;
        com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), card);
        int except = slot >= 0 ? slot : holderSlot(upgrade, -1);
        return com.awesomeshot5051.easyfarms.upgrade.UpgradeRules.installProblem(rulesContext(), upgrade, installedUpgrades(except));
    }

    /** The registered upgrades in the slots, skipping {@code exceptSlot}, in slot order. */
    private List<com.awesomeshot5051.easyfarms.tier.FarmUpgrade> installedUpgrades(int exceptSlot) {
        List<com.awesomeshot5051.easyfarms.tier.FarmUpgrade> list = new ArrayList<>();
        for (int i = 0; i < upgrades.getSlots(); i++) {
            ItemStack stack = upgrades.getStackInSlot(i);
            if (i == exceptSlot || stack.isEmpty()) continue;
            com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), stack);
            if (upgrade != null) list.add(upgrade);
        }
        return list;
    }

    /** What card restrictions look at: the recipe the inputs and tool match right now, and the tool. Works on both sides. */
    public com.awesomeshot5051.easyfarms.upgrade.UpgradeRules.Context rulesContext() {
        FarmRecipe current = null;
        if (level != null) {
            FarmRecipeInput input = new FarmRecipeInput(inputSlots(), getTool());
            var type = ModRecipes.TYPES_BY_KIND.get(kind).get();
            if (level instanceof ServerLevel server) {
                current = server.recipeAccess().getRecipeFor(type, input, server).map(RecipeHolder::value).orElse(null);
            } else {
                // Clients keep the farm recipes the server sent them instead of a recipe manager.
                for (RecipeHolder<FarmRecipe> holder : com.awesomeshot5051.easyfarms.client.ClientRecipes.of(type)) {
                    if (holder.value().matches(input, level)) {
                        current = holder.value();
                        break;
                    }
                }
            }
        }
        return new com.awesomeshot5051.easyfarms.upgrade.UpgradeRules.Context(level.registryAccess(), current, getTool(), level.getBlockState(worldPosition.below()));
    }

    /** Puts an upgrade card into the first free upgrade slot if this farm accepts it and doesn't have it yet. */
    public boolean installCard(ItemStack card) {
        if (!canInstall(card, -1)) return false;
        com.awesomeshot5051.easyfarms.tier.FarmUpgrade wanted = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), card);
        int holder = wanted == null ? -1 : holderSlot(wanted, -1);
        if (holder >= 0) {
            ItemStack stack = upgrades.getStackInSlot(holder);
            stack.grow(1);
            upgrades.setStackInSlot(holder, stack);
            return true;
        }
        for (int i = 0; i < upgrades.getSlots(); i++) {
            if (upgrades.getStackInSlot(i).isEmpty()) {
                upgrades.setStackInSlot(i, card.copyWithCount(1));
                contentsChanged();
                return true;
            }
        }
        return false;
    }

    /** Progress 0..1 through the end-of-cycle visual window (0 before it starts). */
    public float visualProgress() {
        double window = clientVisualTicksOr();
        if (window <= 0) return 0;
        return (float) Math.max(0, Math.min(1, (getTimer() - visualStart()) / window));
    }

    public double visualStart() {
        return (level != null && level.isClientSide() ? clientCycleTicks : cycleTicks()) - clientVisualTicksOr();
    }

    private double clientVisualTicksOr() {
        return level != null && level.isClientSide() ? clientVisualTicks : visualWindow();
    }

    // ---- upgrades ----

    /** The effects of every card installed in this farm (cached; cleared whenever a slot or the farm data changes). */
    public List<UpgradeEffect> effects() {
        List<UpgradeEffect> cached = effectCache;
        if (cached != null && !(effectsDependOnWorld && level != null && level.getGameTime() - effectCacheTick >= 20)) return cached;
        List<UpgradeEffect> list = new ArrayList<>();
        effectsDependOnWorld = false;
        if (level != null) {
            effectCacheTick = level.getGameTime();
            // Cards whose requirements are missing, or that clash with an earlier card or the tool's enchantments, are off.
            for (com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade :
                    com.awesomeshot5051.easyfarms.upgrade.UpgradeRules.working(rulesContext(), installedUpgrades(-1))) {
                int copies = Math.min(stackCountOf(upgrade), upgrade.allowedCount(kind, installedIds()));
                for (int n = 0; n < Math.max(1, copies); n++) list.addAll(upgrade.effects());
            }
            // The tool can give effects by itself (for example a mod's smelter upgrade installed on it): datapack tool_ability files.
            for (var ability : com.awesomeshot5051.easyfarms.tier.ToolAbility.of(level.registryAccess(), kind, toolSlot.getStackInSlot(0))) {
                list.addAll(ability.effects());
            }
            for (com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade : installedUpgrades(-1)) {
                for (var restriction : upgrade.restrictions()) effectsDependOnWorld |= !restriction.requiresBlockBelow().isEmpty();
            }
        }
        if (level == null) return List.copyOf(list);
        return effectCache = List.copyOf(list);
    }

    private int stackCountOf(com.awesomeshot5051.easyfarms.tier.FarmUpgrade upgrade) {
        int total = 0;
        for (int i = 0; i < upgrades.getSlots(); i++) if (upgrade.matches(upgrades.getStackInSlot(i))) total += upgrades.getStackInSlot(i).getCount();
        return total;
    }

    // ---- capacity: output stacks, energy buffer, liquid tank ----

    /** Output slot stack size: the item's own, enlarged by Capacity cards (items that never stack get a base of their own). */
    public int outputLimit(ItemStack stack) {
        double multiplier = 1;
        int unstackable = 0;
        for (UpgradeEffect e : effects()) {
            multiplier *= e.itemStackMultiplier();
            unstackable = Math.max(unstackable, e.unstackableBase());
        }
        int max = stack.getMaxStackSize();
        // Bottled potions (they never stack) get a base of 16 on a Liquid Farm, so the Potion Bottler does not stall after four bottles
        if (max == 1 && kind == FarmKind.LIQUID && stack.has(net.minecraft.core.component.DataComponents.POTION_CONTENTS)) {
            return (int) Math.min(1 << 20, Math.round(16 * Math.max(1, multiplier)));
        }
        if (multiplier <= 1) return max;
        if (max > 1) return (int) Math.min(1 << 20, Math.round(max * multiplier));
        return unstackable > 0 ? (int) Math.min(1 << 20, Math.round(unstackable * multiplier)) : max;
    }

    /** True while a Powered card works in this farm. */
    public boolean isPoweredFarm() {
        return energyCapacity() > 0;
    }

    public long energyCapacity() {
        long base = 0;
        double multiplier = 1;
        for (UpgradeEffect e : effects()) {
            base += e.energyCapacity();
            multiplier *= e.energyCapacityMultiplier();
        }
        return base <= 0 ? 0 : Math.round(base * multiplier);
    }

    public long energyStored() {
        return energy;
    }

    /** Accepts energy from pipes and cables. Returns what was taken. */
    public long receiveEnergy(long max, boolean simulate) {
        long accepted = Math.min(Math.max(0, max), Math.max(0, energyCapacity() - energy));
        if (accepted > 0 && !simulate) {
            energy += accepted;
            setChanged();
        }
        return accepted;
    }

    /** Fractional energy not yet taken (Efficiency cards make the per-tick cost less than a whole ME). */
    private double energyDebt;

    /** Drains {@code amount} ME, carrying fractions over to later ticks so a cost of 0.25 ME/tick still adds up. */
    public void drainEnergy(double amount) {
        energyDebt += Math.max(0, amount);
        long whole = (long) energyDebt;
        if (whole > 0) {
            energyDebt -= whole;
            extractEnergy(whole);
        }
    }

    public long extractEnergy(long amount) {
        long taken = Math.min(Math.max(0, amount), energy);
        if (taken > 0) {
            energy -= taken;
            setChanged();
        }
        return taken;
    }

    /** Fabric transactions roll the energy buffer back with this. */
    public void setEnergy(long value) {
        energy = Math.max(0, value);
        setChanged();
    }

    /** Fabric transactions roll the tank back with this. */
    public void restoreFluid(@Nullable net.minecraft.resources.Identifier id, int amount) {
        fluidId = amount > 0 ? id : null;
        fluidAmount = fluidId == null ? 0 : amount;
        sync();
    }

    /** Tank size in mB; 0 on every farm but the Liquid Farm (so tank displays, Jade included, only show up there). */
    public int fluidCapacity() {
        if (kind != FarmKind.LIQUID && !needsFluidInput() && fluidAmount <= 0) return 0;
        double multiplier = 1;
        for (UpgradeEffect e : effects()) multiplier *= e.fluidCapacityMultiplier();
        return (int) Math.min(Integer.MAX_VALUE / 2, Math.round(Config.LIQUID_BASE_CAPACITY.get() * multiplier));
    }

    public int fluidAmount() {
        return fluidAmount;
    }

    @Nullable
    public net.minecraft.resources.Identifier fluidId() {
        return fluidAmount <= 0 ? null : fluidId;
    }

    /** Takes up to {@code max} mB out of the tank (pipes, bucket). Returns what was (or would be) taken. */
    public int extractFluid(int max, boolean simulate) {
        int taken = Math.min(Math.max(0, max), fluidAmount);
        if (taken > 0 && !simulate) {
            fluidAmount -= taken;
            if (fluidAmount <= 0) fluidId = null;
            sync();
        }
        return taken;
    }

    private boolean tankHasRoom() {
        if (recipe == null || recipe.value().fluid().isEmpty()) return fluidAmount < fluidCapacity();
        var out = recipe.value().fluid().get();
        // A whole cycle's output must fit, so nothing is wasted.
        return fluidAmount + Math.min(out.amount(), fluidCapacity()) <= fluidCapacity() && (fluidAmount <= 0 || out.fluid().equals(fluidId));
    }

    public boolean hasInfiniteInputs() {
        for (UpgradeEffect e : effects()) if (e.infiniteInputs()) return true;
        return false;
    }

    /** The player who last opened this farm; used to credit discoveries (secret recipes). */
    public void setLastUser(java.util.UUID user) {
        this.lastUser = user;
    }

    public boolean isPaused() {
        if (level == null) return false;
        for (UpgradeEffect e : effects()) if (e.pausesFarm(this)) return true;
        return false;
    }

    // ---- redstone modes ----

    public int redstoneMode() {
        return redstoneMode;
    }

    /** True while a Potion Bottler card is installed (the Liquid Farm's side screen with the bottle, gunpowder and potion slots shows). */
    public boolean hasBottlerCard() {
        return anyEffect(e -> e instanceof com.awesomeshot5051.easyfarms.upgrade.UpgradeEffects.PotionBottler);
    }

    /** True while a Redstone card is installed (its mode button shows). */
    public boolean hasRedstoneModes() {
        return anyEffect(UpgradeEffect::controlsRedstone);
    }

    public int pulses() {
        return pulses;
    }

    /** Cycles the Redstone card's mode: works while powered -> works while unpowered -> one cycle per pulse. */
    public void cycleRedstoneMode() {
        redstoneMode = (byte) ((redstoneMode + 1) % RS_MODES);
        pulses = 0;
        sync();
    }

    /** False while the Redstone card's mode says the farm must wait (no signal, a signal, or no pulse left). Works on both sides. */
    public boolean redstoneAllows() {
        if (level == null) return true;
        return switch (redstoneMode) {
            case RS_OFF -> !level.hasNeighborSignal(worldPosition);
            case RS_PULSE -> pulses > 0;
            default -> level.hasNeighborSignal(worldPosition);
        };
    }

    /** Server side, every tick: a rising edge of the signal books one cycle in pulse mode. */
    private void redstoneEdge() {
        boolean signal = level.hasNeighborSignal(worldPosition);
        if (signal && !prevSignal && redstoneMode == RS_PULSE && pulses < MAX_PULSES && anyEffect(UpgradeEffect::controlsRedstone)) {
            pulses++;
            sync();
        }
        prevSignal = signal;
    }

    // ---- neighbouring containers (Tool Restock and Input Feed cards) ----

    /** Takes up to {@code max} items the filter accepts from a container next to the farm (faces set to Off in the Sides panel are skipped). */
    private ItemStack pullFromNeighbours(java.util.function.Predicate<ItemStack> filter, int max) {
        if (!(level instanceof ServerLevel server)) return ItemStack.EMPTY;
        boolean sides = hasExportCard();
        for (Direction dir : Direction.values()) {
            if (sides && sideMode(dir) == SIDE_OFF) continue;
            ItemStack got = com.awesomeshot5051.easyfarms.platform.Services.PLATFORM.extractItem(server, worldPosition.relative(dir), dir.getOpposite(), filter, max);
            if (!got.isEmpty()) return got;
        }
        return ItemStack.EMPTY;
    }

    /** Remembers what the broken tool was, so the Tool Restock card can look for the same item (or one of the same kind and tier). */
    private void rememberBrokenTool(ItemStack tool) {
        if (tool.isEmpty() || !anyEffect(e -> e instanceof com.awesomeshot5051.easyfarms.upgrade.UpgradeEffects.RestockTool)) return;
        restockPending = true;
        restockItem = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(tool.getItem()).toString();
        restockTag = recipe != null && recipe.value().tool().isPresent() ? recipe.value().tool().get().location().toString() : "";
        FarmTier tier = tier(tool);
        restockRank = tier == null ? 0 : tier.rank();
        setChanged();
    }

    @Nullable
    private FarmTier tier(ItemStack stack) {
        return level == null ? null : FarmTier.find(level.registryAccess(), stack);
    }

    /** Tool Restock card, server side, every tick: looks once a second for a replacement after a break. */
    public void restockToolTick() {
        if (!restockPending || !(level instanceof ServerLevel)) return;
        if (!toolSlot.getStackInSlot(0).isEmpty()) {
            restockPending = false;   // someone put a tool in by hand
            setChanged();
            return;
        }
        if (level.getGameTime() % 20 == 0) tryRestock();
    }

    /** Takes a replacement tool from a container next to the farm: the same item first, then any tool of the same kind and at least the same tier. */
    private void tryRestock() {
        ItemStack found = pullFromNeighbours(s -> restockItem.equals(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString()), 1);
        if (found.isEmpty() && !restockTag.isEmpty()) {
            var id = net.minecraft.resources.Identifier.tryParse(restockTag);
            if (id != null) {
                var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, id);
                found = pullFromNeighbours(s -> {
                    if (!s.is(tag)) return false;
                    FarmTier tier = tier(s);
                    return tier != null && tier.rank() >= restockRank;
                }, 1);
            }
        }
        if (found.isEmpty()) return;
        toolSlot.setStackInSlot(0, found.copyWithCount(1));
        restockPending = false;
        toolWear = 0;
        level.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.BLOCKS, 0.5F, 1.0F);
        setChanged();
    }

    /** Input Feed card, server side: refills input slots the farm emptied (or ran down) when it used up its inputs. */
    public void feedInputsTick() {
        if (!(level instanceof ServerLevel) || level.getGameTime() % 20 != 7) return;
        for (int i = 0; i < INPUTS; i++) {
            ItemStack owed = feedOwed[i];
            if (owed.isEmpty()) continue;
            ItemStack have = inputs.getStackInSlot(i);
            if (!have.isEmpty() && !ItemStack.isSameItemSameComponents(have, owed)) {
                feedOwed[i] = ItemStack.EMPTY;   // someone put something else in: nothing is owed any more
                continue;
            }
            int missing = owed.getCount() - have.getCount();
            if (missing <= 0) {
                feedOwed[i] = ItemStack.EMPTY;
                continue;
            }
            ItemStack found = pullFromNeighbours(s -> ItemStack.isSameItemSameComponents(s, owed), missing);
            if (found.isEmpty()) continue;
            ItemStack rest = inputs.insertItem(i, found, false);
            if (!rest.isEmpty()) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, rest);
            if (inputs.getStackInSlot(i).getCount() >= owed.getCount()) feedOwed[i] = ItemStack.EMPTY;
            setChanged();
        }
    }

    // ---- fuel (Fuel card) ----

    /** Working ticks the burning fuel has left (0 = not burning). */
    public int fuelBurn() {
        return fuelBurn;
    }

    /** Furnace burn time of a stack in ticks (0 = not a fuel). */
    public int fuelTime(ItemStack stack) {
        return level instanceof ServerLevel server ? com.awesomeshot5051.easyfarms.platform.Services.PLATFORM.burnTime(server, stack) : clientFuelTime(stack);
    }

    /** On the client the fuel list is read from the level (the server sends it). Used for slot validity in the Catalysts screen. */
    private int clientFuelTime(ItemStack stack) {
        // fuel is a component on the item in 26.4: a fixed burn time reads straight off it, a looked-up one only needs to count as "is a fuel"
        var fuel = stack.isEmpty() ? null : stack.get(net.minecraft.core.component.DataComponents.COOKING_FUEL);
        if (fuel == null) return 0;
        return fuel.burnTime() instanceof net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt.Constant constant ? constant.value() : 200;
    }

    /** The catalyst slot that takes this item, or -1 (the slot a card such as the Fuel or Potion Bottler card owns). */
    public int catalystSlotFor(String item) {
        for (int h = 0; h < UPGRADE_SLOTS; h++) if (item.equals(catalystItemOf(h))) return h;
        return -1;
    }

    /** Lights the next fuel item when nothing burns and the farm has a recipe to run. */
    public void igniteFuel(double multiplier) {
        if (fuelBurn > 0 || recipe == null) return;
        int slot = catalystSlotFor(com.awesomeshot5051.easyfarms.upgrade.UpgradeEffects.Fuel.FUEL_SLOT);
        if (slot < 0) return;
        ItemStack fuel = catalysts.getStackInSlot(slot);
        int time = fuelTime(fuel);
        if (fuel.isEmpty() || time <= 0) return;
        var remainder = fuel.getItem().getCraftingRemainder();
        fuel.shrink(1);
        if (fuel.isEmpty()) catalysts.setStackInSlot(slot, remainder == null ? ItemStack.EMPTY : remainder.create());
        else if (remainder != null) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, remainder.create());
        fuelBurn = (int) Math.max(1, Math.min(Integer.MAX_VALUE / 2, Math.round(time * multiplier)));
        sync();
    }

    private double fuelDebt;

    /** One working tick of burning, {@code rate} burn ticks long (Efficiency cards make it a fraction, carried over like energy). The client hears when the fuel runs out. */
    public void burnFuel(double rate) {
        if (fuelBurn <= 0) return;
        fuelDebt += Math.max(0, rate);
        int whole = (int) fuelDebt;
        fuelDebt -= whole;
        if (whole <= 0) return;
        fuelBurn = Math.max(0, fuelBurn - whole);
        if (fuelBurn == 0) sync();
        else setChanged();
    }

    // ---- potions (Potion Bottler card) ----

    /** Fills one glass bottle from a potion in the tank; makes a splash potion if the gunpowder slot holds gunpowder. */
    public void bottlePotion() {
        var id = fluidId();
        if (!(level instanceof ServerLevel) || id == null || fluidAmount <= 0) return;
        var container = com.awesomeshot5051.easyfarms.tier.FluidContainer.of(level.registryAccess(), id);
        if (container == null || container.potion().isEmpty() || fluidAmount < container.amount()) return;
        if (bottler.getStackInSlot(0).isEmpty()) return;
        boolean splash = !bottler.getStackInSlot(1).isEmpty();
        ItemStack potion = container.filledStack(splash ? Items.SPLASH_POTION : Items.POTION);
        if (potion.isEmpty() || !outputs.insertItem(potion.copy(), true).isEmpty()) return;
        outputs.insertItem(potion, false);
        bottler.extractItem(0, 1, false);
        if (splash) bottler.extractItem(1, 1, false);
        extractFluid(container.amount(), false);
    }

    /** Without a Potion Bottler card a Liquid Farm has no bottle slots and no potion outputs: whatever is in them goes back to the world. */
    private void releaseBottlerItems() {
        if (kind != FarmKind.LIQUID || hasBottlerCard() || (bottler.isEmpty() && outputs.isEmpty())) return;
        for (ItemStackHandler handler : List.of(bottler, outputs)) {
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack stack = handler.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, stack);
                handler.setStackInSlot(i, ItemStack.EMPTY);
            }
        }
    }

    // ---- statistics ----

    /** Credits the finished cycle to the player who last opened the farm (vanilla's Statistics screen, General tab). */
    private void awardStats(ServerLevel server, long made) {
        if (lastUser == null) return;
        var player = server.getServer().getPlayerList().getPlayer(lastUser);
        if (player == null) return;
        com.awesomeshot5051.easyfarms.registry.ModStats.award(player, made);
    }

    // ---- enchantments on the tool ----

    /** Fortune level on the farm's tool (0 if none). */
    public int fortuneLevel() {
        return enchantLevel(Enchantments.FORTUNE);
    }

    private int enchantLevel(ResourceKey<Enchantment> key) {
        if (level == null) return 0;
        Holder<Enchantment> holder = level.registryAccess().getOrThrow(key);
        int level = EnchantmentHelper.getItemEnchantmentLevel(holder, getTool());
        for (UpgradeEffect e : effects()) level += e.bonusEnchantLevel(key.identifier());
        return level;
    }

    // ---- recipe & cycle ----

    private void contentsChanged() {
        recipeDirty = true;
        effectCache = null;
        cycleCacheAt = -1;
        syncVariantSourcesIfChanged();
        setChanged();
        updateFloor();
    }

    /** Plant farms show the soil in the first input slot: farmland (+ water), soul sand, or grass by default. */
    private void updateFloor() {
        if (kind != FarmKind.PLANT || level == null || level.isClientSide()) return;
        ItemStack soil = inputs.getStackInSlot(0);
        FarmFloor wanted = soil.is(Items.FARMLAND) ? FarmFloor.FARMLAND
                : soil.is(Items.SOUL_SAND) ? FarmFloor.SOUL_SAND : FarmFloor.GRASS;
        BlockState state = getBlockState();
        if (state.getValue(FarmBlock.FLOOR) != wanted) level.setBlock(worldPosition, state.setValue(FarmBlock.FLOOR, wanted), 3);
    }

    private List<ItemStack> inputSlots() {
        List<ItemStack> list = new ArrayList<>();
        for (int i = 0; i < INPUTS; i++) list.add(inputs.getStackInSlot(i));
        return list;
    }

    private void refreshRecipe() {
        recipeDirty = false;
        if (!(level instanceof ServerLevel server)) return;
        FarmRecipeInput input = new FarmRecipeInput(inputSlots(), getTool());
        Optional<RecipeHolder<FarmRecipe>> found = server.recipeAccess().getRecipeFor(ModRecipes.TYPES_BY_KIND.get(kind).get(), input, server);
        RecipeHolder<FarmRecipe> next = found.orElse(null);
        boolean changed = (recipe == null) != (next == null) || (recipe != null && next != null && !recipe.id().equals(next.id()));
        recipe = next;
        cycleCacheAt = -1;
        discoverSecrets(server);
        if (changed) {
            timer = 0;
            operatingTicks = 0;
        }
        sync();
    }

    /** Filling the inputs of a secret recipe (tool or not) reveals it to the player who last opened the farm. */
    private void discoverSecrets(ServerLevel server) {
        if (lastUser == null) return;
        var player = server.getServer().getPlayerList().getPlayer(lastUser);
        if (player == null) return;
        List<ItemStack> slots = inputSlots();
        for (RecipeHolder<FarmRecipe> holder : ModRecipes.of(server.recipeAccess(), kind)) {
            if (holder.value().secret() && holder.value().matchesInputs(slots)) {
                com.awesomeshot5051.easyfarms.trigger.SecretRecipes.discover(player, holder.id().identifier());
            }
        }
    }

    /** The last computed cycleTicks and the game time it was computed at: it is recomputed once a second or when the contents change. */
    private double cycleCache;
    private long cycleCacheAt = -1;

    /** Ticks per cycle for the active recipe. It scans tiers, enchantments and effects, so the result is cached for a second. */
    public double cycleTicks() {
        if (level == null) return computeCycleTicks();
        long now = level.getGameTime();
        if (cycleCacheAt < 0 || now - cycleCacheAt >= 20 || now < cycleCacheAt) {
            cycleCache = computeCycleTicks();
            cycleCacheAt = now;
        }
        return cycleCache;
    }

    private double computeCycleTicks() {
        if (recipe == null) return 1;
        FarmRecipe r = recipe.value();
        double ticks = r.baseTicks() * Config.effectiveTimeMultiplier();
        if (r.toolless()) {
        } else {
            FarmTier tier = effectiveTier();
            if (tier != null) ticks = ticks / tier.speedDivisor() + breakTicks(r, tier);
        }
        ticks *= lureFactor(r);
        for (UpgradeEffect e : effects()) ticks = e.modifyCycleTicks(this, r, ticks);
        return Math.max(1, ticks);
    }

    /**
     * The extra "work" time after generation. Pickaxe and shovel recipes use the resource curve; sword, axe and hoe
     * recipes use the mob/plant curve (the old farms differed). Efficiency halves it, or Sharpness for swords.
     */
    private double breakTicks(FarmRecipe r, FarmTier tier) {
        boolean digging = r.tool().map(t -> t.equals(ItemTags.PICKAXES) || t.equals(ItemTags.SHOVELS)).orElse(false);
        boolean sword = r.tool().map(t -> t.equals(ItemTags.SWORDS)).orElse(false);
        // Efficiency / Sharpness halve the work time (divide by 2); a card like Eco scales that multiplier (x2 at 0.5 becomes x1: no effect)
        double unit = enchantLevel(sword ? Enchantments.SHARPNESS : Enchantments.EFFICIENCY) > 0 ? 20 / scaleSpeedup(2, speedupScale()) : 20;
        return unit * (digging ? tier.breakMultiplier() : tier.weaponBreakMultiplier());
    }

    /**
     * Lure on the tool shortens a fishing recipe (one that pulls from a loot table) as it shortens a vanilla bite: the average wait
     * is 17.5 s (350 ticks) and each level takes 5 s (100 ticks) off, never below 1 s. Lure I is 71 %, II 43 %, III 14 % of the time.
     */
    private double lureFactor(FarmRecipe r) {
        boolean fishing = false;
        for (DropEntry d : r.drops()) fishing |= d.lootTable().isPresent();
        if (!fishing) return 1;
        int lure = enchantLevel(Enchantments.LURE);
        if (lure <= 0) return 1;
        double factor = Math.max(20.0, 350.0 - 100.0 * lure) / 350.0;
        return 1.0 / scaleSpeedup(1.0 / factor, speedupScale());
    }

    /** How strongly the farm's speed-ups work (1 = fully; the Eco card makes it 0.5). */
    public double speedupScale() {
        double scale = 1;
        for (UpgradeEffect e : effects()) scale *= e.speedupScale();
        return scale;
    }

    /** A speed-up that divides time by {@code divisor}, scaled by {@code scale}: 8 at 0.5 becomes 4. A speed-up cannot drop below 1 (no effect). */
    public static double scaleSpeedup(double divisor, double scale) {
        if (divisor <= 1 || scale >= 1) return divisor;
        return Math.max(1, divisor * scale);
    }

    public double visualWindow() {
        if (recipe == null) return 0;
        FarmRecipe r = recipe.value();
        if (r.toolless()) return r.visualTicks();
        FarmTier tier = effectiveTier();
        return tier == null ? r.visualTicks() : breakTicks(r, tier);
    }

    /** The tier speed comes from: the tool's, unless a card (Powered) brings a faster one. */
    @Nullable
    private FarmTier effectiveTier() {
        FarmTier tier = tier();
        for (UpgradeEffect e : effects()) tier = e.overrideTier(this, tier);
        return tier;
    }

    @Nullable
    private FarmTier tier() {
        return level == null ? null : FarmTier.find(level.registryAccess(), getTool());
    }

    /** Ticks of operation before the input items are used up: base days (config) x the tool tier's multiplier. */
    public long inputLifetimeTicks() {
        FarmTier tier = recipe != null && !recipe.value().toolless() ? tier() : null;
        long multiplier = tier == null ? 1 : Math.max(1, tier.inputLifetimeMultiplier());
        double extra = 1;
        for (UpgradeEffect e : effects()) extra *= e.inputLifetimeMultiplier();
        return Math.max(1, Math.round(Config.effectiveInputLifetimeDays() * TICKS_PER_DAY * multiplier * extra));
    }

    public long operatingTicks() {
        return operatingTicks;
    }

    /** Whether this farm has told FarmChunkLoaders that it holds its chunk. */
    private boolean loadingChunk;

    /** Server side: keep the chunk loaded while a Chunk Loader card works in this farm. */
    private void updateChunkLoading() {
        boolean want = false;
        for (UpgradeEffect e : effects()) want |= e.loadsChunk();
        if (want != loadingChunk) {
            loadingChunk = want;
            FarmChunkLoaders.update((ServerLevel) level, worldPosition, want);
        }
    }

    /** The farm block was removed from the world (not just unloaded): let go of its chunk. */
    public void releaseChunk() {
        if (level instanceof ServerLevel server) {
            loadingChunk = false;
            FarmChunkLoaders.update(server, worldPosition, false);
        }
    }

    public void tick() {
        if (level == null) return;
        if (level.isClientSide()) {
            clientTick();
            return;
        }
        updateChunkLoading();
        if (catalystDirty) {
            catalystDirty = false;
            catalystSync = false;
            System.arraycopy(canonicalCatalystLayout(), 0, catalystOwner, 0, UPGRADE_SLOTS);
            reconcileCatalysts();
        }
        if (recipeDirty) refreshRecipe();
        long energyCap = energyCapacity();
        if (energy > energyCap) energy = energyCap;
        int fluidCap = fluidCapacity();
        if (fluidAmount > fluidCap) fluidAmount = fluidCap;
        exportTick();
        importTick();
        redstoneEdge();
        releaseBottlerItems();
        for (UpgradeEffect e : effects()) e.onServerTick(this);
        updateComparator();
        if (recipe == null || isPaused() || !hasOutputRoom() || !environmentOk() || !fluidInputOk()) return;

        for (UpgradeEffect e : effects()) e.onWorkTick(this);
        operatingTicks++;
        if (++timer >= cycleTicks()) {
            timer = 0;
            produce((ServerLevel) level);
            if (redstoneMode == RS_PULSE && pulses > 0 && anyEffect(UpgradeEffect::controlsRedstone)) {
                pulses--;
                sync();
            }
        }
        if (!hasInfiniteInputs()) wear();
    }

    private void clientTick() {
        if (clientVisual != null && !isPaused()) {
            timer++;
            if (timer >= clientCycleTicks) timer = 0;
        }
    }

    /** What a comparator reads (0-15), by the comparatorMode config. */
    public int comparatorSignal() {
        switch (Config.COMPARATOR_MODE.get()) {
            case 1 -> {
                if (kind == FarmKind.LIQUID) return 0;
                double fill = 0;
                for (int i = 0; i < outputs.getSlots(); i++) {
                    ItemStack stack = outputs.getStackInSlot(i);
                    if (!stack.isEmpty()) fill += (double) stack.getCount() / Math.max(1, outputLimit(stack));
                }
                return (int) Math.floor(fill / outputs.getSlots() * 14) + (fill > 0 ? 1 : 0);
            }
            case 2 -> {
                int cap = fluidCapacity();
                return cap <= 0 || fluidAmount <= 0 ? 0 : 1 + (int) Math.min(14, 14L * fluidAmount / cap);
            }
            default -> {
                if (recipe == null || !isRunning()) return 0;
                return 1 + (int) Math.min(14, 14 * timer / Math.max(1, cycleTicks()));
            }
        }
    }

    private int lastSignal = -1;

    /** Tells neighbouring comparators when the signal changes. */
    private void updateComparator() {
        int signal = comparatorSignal();
        if (signal != lastSignal) {
            lastSignal = signal;
            level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        }
    }

    /** Copies the settings a Memory Card carries: per-face modes and the blocked outputs of each recipe. */
    public CompoundTag exportSettings() {
        CompoundTag tag = new CompoundTag();
        tag.store("Settings", Settings.CODEC, settings(false));
        return tag;
    }

    /** Applies settings from a Memory Card. */
    public void importSettings(CompoundTag tag) {
        int keepXp = xp;
        tag.read("Settings", Settings.CODEC).ifPresent(this::applySettings);
        xp = keepXp;
        setChanged();
    }

    /** The installed upgrade cards as stacks (one stack per slot), for the Memory Card. */
    public List<ItemStack> installedCardStacks() {
        List<ItemStack> list = new ArrayList<>();
        for (int i = 0; i < upgrades.getSlots(); i++) if (!upgrades.getStackInSlot(i).isEmpty()) list.add(upgrades.getStackInSlot(i).copy());
        return list;
    }

    /** How many of this card (same item and components) are installed. */
    public int installedCount(ItemStack card) {
        int total = 0;
        for (int i = 0; i < upgrades.getSlots(); i++) {
            ItemStack stack = upgrades.getStackInSlot(i);
            if (ItemStack.isSameItemSameComponents(stack, card.copyWithCount(stack.getCount()))) total += stack.getCount();
        }
        return total;
    }

    private boolean anyEffect(java.util.function.Predicate<UpgradeEffect> test) {
        for (UpgradeEffect e : effects()) if (test.test(e)) return true;
        return false;
    }

    /** True if a Filter card is installed. */
    public boolean hasFilterCard() {
        return anyEffect(UpgradeEffect::filtersOutputs);
    }

    /** True if a Crafting card is installed (its targets screen is available). */
    public boolean hasCraftingCard() {
        return anyEffect(UpgradeEffect::craftsOutputs);
    }

    /** The items the Crafting card crafts into, in the order they are tried. */
    public List<net.minecraft.resources.Identifier> craftTargets() {
        return java.util.Collections.unmodifiableList(craftTargets);
    }

    /** Sets the Crafting card's targets (at most {@link #CRAFT_TARGETS}, no duplicates, no air). */
    public void setCraftTargets(List<net.minecraft.resources.Identifier> targets) {
        craftTargets.clear();
        for (var id : targets) {
            if (craftTargets.size() >= CRAFT_TARGETS) break;
            if (id == null || craftTargets.contains(id)) continue;
            if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id) == Items.AIR) continue;
            craftTargets.add(id);
        }
        sync();
    }

    /** True if an Auto-Export card is installed (the side panel shows). */
    public boolean hasExportCard() {
        return anyEffect(UpgradeEffect::exportsOutputs);
    }

    /** True if the farm can produce experience (an Experience card is installed). */
    public boolean hasExperienceCard() {
        return anyEffect(e -> e.grantsExperience(this));
    }

    /**
     * True if this farm can hold experience, so its xp button shows: an Experience card, a Smelter card on a Resource Farm (the
     * farm then works like a furnace), or experience already stored.
     */
    public boolean showsXp() {
        if (xp > 0 || hasExperienceCard()) return true;
        return kind == FarmKind.RESOURCE && Config.XP_ENABLED.get() && anyEffect(e -> recipe != null && e.smelts(recipe.value()) && e.smeltGivesXp());
    }

    /** Luck for loot-table drops (fishing): the tool's Luck of the Sea level, as for a vanilla fishing rod. */
    public float lootLuck() {
        return enchantLevel(Enchantments.LUCK_OF_THE_SEA);
    }

    public int xp() {
        return xp;
    }

    /** Gives all stored experience to the player. */
    public void collectXp(net.minecraft.world.entity.player.Player player) {
        if (xp <= 0) return;
        player.giveExperiencePoints(xp);
        xp = 0;
        setChanged();
    }

    private void addXp(float amount) {
        if (amount <= 0 || !Config.XP_ENABLED.get()) return;
        float scaled = (float) (amount * Config.XP_MULTIPLIER.get());
        int whole = (int) scaled;
        if (level != null && level.getRandom().nextFloat() < scaled - whole) whole++;
        xp = Math.min(1_000_000, xp + whole);
    }

    /** Index into {@link #sideModes} of a world direction: 0 front, 1 back, 2 left, 3 right, 4 top, 5 bottom. */
    private int relativeFace(Direction side) {
        if (side == Direction.UP) return 4;
        if (side == Direction.DOWN) return 5;
        Direction facing = getBlockState().getValue(FarmBlock.FACING);
        if (side == facing) return 0;
        if (side == facing.getOpposite()) return 1;
        return side == facing.getCounterClockWise() ? 2 : 3;
    }

    public int sideMode(Direction side) {
        return sideModes[relativeFace(side)];
    }

    /** What a relative face does, for the screen (0 front .. 5 bottom). */
    public int sideModeOfFace(int face) {
        return sideModes[face];
    }

    /** All six modes packed two bits each (for the menu). */
    public int packedSideModes() {
        int packed = 0;
        for (int i = 0; i < 6; i++) packed |= (sideModes[i] & 3) << (i * 2);
        return packed;
    }

    /** Cycles a face both -> input -> output -> off -> both. */
    public void cycleSideMode(int face) {
        if (face < 0 || face > 5) return;
        sideModes[face] = (byte) ((sideModes[face] + 1) & 3);
        setChanged();
    }

    /** Items this farm's current recipe can output, for the Filter screen (each with the Smelter / Inscriber / convert changes applied). */
    public List<net.minecraft.resources.Identifier> possibleOutputs() {
        List<net.minecraft.resources.Identifier> ids = new ArrayList<>();
        if (recipe == null) return ids;
        FarmRecipe r = recipe.value();
        List<DropEntry> entries = new ArrayList<>(r.drops());
        if (r.inscriber().isPresent()) entries.addAll(r.inscriber().get().drops());
        for (UpgradeEffect e : effects()) entries = new ArrayList<>(e.previewDrops(entries));
        for (DropEntry d : entries) {
            for (net.minecraft.resources.Identifier id : new net.minecraft.resources.Identifier[]{d.item(), d.silkItem().orElse(null), d.smeltItem().orElse(null), d.fireItem().orElse(null)}) {
                if (id == null || ids.contains(id)) continue;
                if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id) == Items.AIR) continue;
                ids.add(id);
            }
        }
        if (hasCraftingCard()) {
            for (var id : craftTargets) if (!ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    @Nullable
    private net.minecraft.resources.Identifier recipeKey() {
        return recipe == null ? null : recipe.id().identifier();
    }

    public boolean isOutputBlocked(net.minecraft.resources.Identifier item) {
        var key = recipeKey();
        var set = key == null ? null : blockedOutputs.get(key);
        return set != null && set.contains(item);
    }

    public void toggleOutputBlocked(net.minecraft.resources.Identifier item) {
        var key = recipeKey();
        if (key == null) return;
        var set = blockedOutputs.computeIfAbsent(key, k -> new java.util.HashSet<>());
        if (!set.remove(item)) set.add(item);
        if (set.isEmpty()) blockedOutputs.remove(key);
        setChanged();
    }

    private long importTick;

    /** Auto Importer cards: push the outputs into the storage network the card names (next to a cable, or via the card's link). */
    private void importTick() {
        if (!(level instanceof ServerLevel server) || !anyEffect(UpgradeEffect::importsToNetwork)) return;
        if (++importTick < Config.AUTO_EXPORT_INTERVAL.get()) return;
        importTick = 0;
        java.util.Set<String> done = new java.util.HashSet<>();
        for (UpgradeEffect effect : effects()) {
            if (!effect.importsToNetwork() || !done.add(effect.networkId())) continue;
            var importer = com.awesomeshot5051.easyfarms.farm.network.NetworkImporters.get(effect.networkId());
            if (importer == null) continue;
            int budget = Config.AUTO_EXPORT_ITEMS.get();
            for (int i = 0; i < outputs.getSlots() && budget > 0; i++) {
                ItemStack stack = outputs.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                ItemStack offer = stack.copyWithCount(Math.min(budget, stack.getCount()));
                ItemStack rest = importer.insert(server, worldPosition, importerCard(effect.networkId()), offer);
                int moved = offer.getCount() - rest.getCount();
                if (moved > 0) {
                    stack.shrink(moved);
                    budget -= moved;
                    setChanged();
                }
            }
        }
    }

    /** The installed Auto Importer card for a network (it carries the card's link or frequency); empty if there is none. */
    private ItemStack importerCard(String network) {
        if (level == null) return ItemStack.EMPTY;
        for (int i = 0; i < upgrades.getSlots(); i++) {
            ItemStack stack = upgrades.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            var upgrade = com.awesomeshot5051.easyfarms.tier.FarmUpgrade.find(level.registryAccess(), stack);
            if (upgrade == null) continue;
            for (UpgradeEffect e : upgrade.effects()) if (e.importsToNetwork() && e.networkId().equals(network)) return stack;
        }
        return ItemStack.EMPTY;
    }

    /** What the clients were last told {@link #variantSources()} is. */
    private List<net.minecraft.resources.Identifier> syncedVariantSources = List.of();

    /** The client copy of the picker's list rides on the block update: resend it when a card change (or a new recipe) changes it. */
    private void syncVariantSourcesIfChanged() {
        if (level == null || level.isClientSide()) return;
        List<net.minecraft.resources.Identifier> now = hasVariantCard() ? variantSources() : List.of();
        if (now.equals(syncedVariantSources)) return;
        syncedVariantSources = now;
        sync();
    }

    /** True if a Chisel card is installed (the variant pop-out shows). */
    public boolean hasVariantCard() {
        return anyEffect(UpgradeEffect::selectsVariants);
    }

    /**
     * The items this farm's recipe makes that have variants, in a stable order (the picker lists variants of each). Server side it is
     * read from the recipe; the client gets the list through the update tag.
     */
    public List<net.minecraft.resources.Identifier> variantSources() {
        if (level != null && level.isClientSide()) return clientVariantSources;
        List<net.minecraft.resources.Identifier> list = new ArrayList<>();
        if (recipe == null) return list;
        for (DropEntry entry : recipe.value().drops()) {
            addVariantSource(list, entry.item());
            entry.smeltItem().ifPresent(id -> addVariantSource(list, id));
            entry.silkItem().ifPresent(id -> addVariantSource(list, id));
        }
        // What the Crafting card makes counts too: logs crafted into planks offer the plank variants. The crafted items join the drops
        // before the choice is applied, so the swap sees them.
        if (hasCraftingCard()) for (var target : craftTargets) addVariantSource(list, target);
        return list;
    }

    private static void addVariantSource(List<net.minecraft.resources.Identifier> list, net.minecraft.resources.Identifier id) {
        if (list.contains(id)) return;
        Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
        if (item != Items.AIR && VariantGroups.hasVariants(item)) list.add(id);
    }

    /** The variant chosen for an output item, or the item itself when none is chosen. */
    public net.minecraft.resources.Identifier variantChoice(net.minecraft.resources.Identifier source) {
        return variantChoice.getOrDefault(source, source);
    }

    /** Picks the {@code index}-th variant of {@code source} (0 = the item itself, which clears the choice). */
    public void chooseVariant(net.minecraft.resources.Identifier source, int index) {
        if (!variantSources().contains(source)) return;
        List<Item> group = VariantGroups.variants(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(source));
        if (index < 0 || index >= group.size()) return;
        if (index == 0) variantChoice.remove(source);
        else variantChoice.put(source, net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(group.get(index)));
        sync();
    }

    /** Pushes outputs (and the tank) into neighbouring containers on faces set to output. */
    private void exportTick() {
        if (!(level instanceof ServerLevel server) || !anyEffect(UpgradeEffect::exportsOutputs)) return;
        if (++exportTick < Config.AUTO_EXPORT_INTERVAL.get()) return;
        exportTick = 0;
        for (Direction dir : Direction.values()) {
            if (sideMode(dir) != SIDE_OUTPUT) continue;
            BlockPos target = worldPosition.relative(dir);
            int budget = Config.AUTO_EXPORT_ITEMS.get();
            for (int i = 0; i < outputs.getSlots() && budget > 0; i++) {
                ItemStack stack = outputs.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                ItemStack offer = stack.copyWithCount(Math.min(budget, stack.getCount()));
                ItemStack rest = com.awesomeshot5051.easyfarms.platform.Services.PLATFORM.insertItem(server, target, dir.getOpposite(), offer);
                int moved = offer.getCount() - rest.getCount();
                if (moved > 0) {
                    stack.shrink(moved);
                    budget -= moved;
                    setChanged();
                }
            }
            var fluid = fluidId();
            if (fluid != null && fluidAmount > 0) {
                int accepted = com.awesomeshot5051.easyfarms.platform.Services.PLATFORM.insertFluid(server, target, dir.getOpposite(), fluid, Math.min(fluidAmount, 1000));
                if (accepted > 0) extractFluid(accepted, false);
            }
        }
    }

    private boolean hasOutputRoom() {
        if (kind == FarmKind.LIQUID) return tankHasRoom() || anyEffect(UpgradeEffect::voidsOverflow);
        if (anyEffect(UpgradeEffect::voidsOverflow)) return true;
        for (int i = 0; i < outputs.getSlots(); i++) {
            ItemStack stack = outputs.getStackInSlot(i);
            if (stack.isEmpty() || stack.getCount() < outputLimit(stack)) return true;
        }
        return false;
    }

    private void produce(ServerLevel server) {
        FarmRecipe r = recipe.value();
        if (r.fluidInput().isPresent()) {
            fluidAmount -= r.fluidInput().get().amount();
            if (fluidAmount <= 0) {
                fluidAmount = 0;
                fluidId = null;
            }
            sync();
        }
        if (r.fluid().isPresent()) {
            var out = r.fluid().get();
            if (fluidAmount <= 0 || out.fluid().equals(fluidId)) {
                fluidId = out.fluid();
                fluidAmount = Math.min(fluidCapacity(), fluidAmount + out.amount());
                sync();
            }
        }
        boolean fortune = enchantLevel(Enchantments.FORTUNE) > 0;
        boolean silk = enchantLevel(Enchantments.SILK_TOUCH) > 0;
        boolean smelter = false, smelterXp = false;
        for (UpgradeEffect e : effects()) {
            boolean smelts = e.smelts(r);
            smelter |= smelts;
            smelterXp |= smelts && e.smeltGivesXp();
        }
        boolean looting = kind == FarmKind.MOB && enchantLevel(Enchantments.LOOTING) > 0;
        boolean fire = enchantLevel(Enchantments.FIRE_ASPECT) > 0;
        List<ItemStack> drops = new ArrayList<>();
        float smeltXp = 0;
        for (DropEntry entry : r.drops()) {
            List<ItemStack> rolled = new ArrayList<>();
            entry.roll(server, this, fortune, looting, silk, smelter, fire, rolled);
            // A smelting Resource Farm is a furnace: it gives the furnace's experience for each smelted item.
            if (smelterXp && kind == FarmKind.RESOURCE && entry.smeltItem().isPresent()) {
                int count = 0;
                for (ItemStack s : rolled) count += s.getCount();
                smeltXp += smeltingExperience(server, entry.item()) * count;
            }
            drops.addAll(rolled);
        }
        if (r.dyeable()) drops = recolorAll(drops);
        for (UpgradeEffect e : effects()) e.modifyDrops(this, server, r, drops);
        if (anyEffect(UpgradeEffect::filtersOutputs)) {
            drops.removeIf(d -> isOutputBlocked(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(d.getItem())));
        }
        if (!variantChoice.isEmpty() && anyEffect(UpgradeEffect::selectsVariants)) {
            for (int i = 0; i < drops.size(); i++) {
                ItemStack drop = drops.get(i);
                var chosen = variantChoice.get(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(drop.getItem()));
                Item variant = chosen == null ? Items.AIR : net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(chosen);
                if (variant != Items.AIR) drops.set(i, new ItemStack(variant, drop.getCount()));
            }
        }
        boolean voidOverflow = anyEffect(UpgradeEffect::voidsOverflow);
        cyclesDone++;
        long madeNow = 0;
        for (ItemStack drop : drops) madeNow += drop.getCount();
        itemsMade += madeNow;
        awardStats(server, madeNow);
        for (ItemStack drop : drops) {
            ItemStack rest = outputs.insertItem(drop, false);
            if (!rest.isEmpty() && !voidOverflow) Containers.dropItemStack(server, worldPosition.getX() + 0.5, worldPosition.getY() + 1, worldPosition.getZ() + 0.5, rest);
        }
        if (r.xp() > 0 && hasExperienceCard()) addXp(r.xp());
        addXp(smeltXp);
        if (Config.CYCLE_PARTICLES.get()) server.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, worldPosition.getX() + 0.5, worldPosition.getY() + 1.05, worldPosition.getZ() + 0.5, 3, 0.25, 0.05, 0.25, 0.0);
        setChanged();
    }

    /** Experience a vanilla furnace gives for smelting one of this item. */
    private float smeltingExperience(ServerLevel server, net.minecraft.resources.Identifier id) {
        Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
        if (item == Items.AIR) return 0;
        return server.recipeAccess().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.SMELTING,
                new net.minecraft.world.item.crafting.SingleRecipeInput(new ItemStack(item)), server).map(h -> h.value().experience()).orElse(0f);
    }

    private boolean fluidInputOk() {
        if (recipe == null || recipe.value().fluidInput().isEmpty()) return true;
        var in = recipe.value().fluidInput().get();
        return fluidAmount >= in.amount() && in.fluid().equals(fluidId);
    }

    /** True if this farm's current recipe uses a fluid, so it needs the fluid it is missing (the screen says so). */
    public boolean needsFluidInput() {
        return recipe != null && recipe.value().fluidInput().isPresent();
    }

    /** Fills the tank from pipes or buckets: only the fluid the current recipe uses. Returns what was (or would be) taken. */
    public int insertFluid(net.minecraft.resources.Identifier id, int amount, boolean simulate) {
        if (recipe == null || recipe.value().fluidInput().isEmpty() || !recipe.value().fluidInput().get().fluid().equals(id)) return 0;
        if (fluidAmount > 0 && !id.equals(fluidId)) return 0;
        int accepted = Math.min(Math.max(0, amount), Math.max(0, fluidCapacity() - fluidAmount));
        if (accepted > 0 && !simulate) {
            fluidId = id;
            fluidAmount += accepted;
            sync();
        }
        return accepted;
    }

    private List<ItemStack> recolorAll(List<ItemStack> drops) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : drops) {
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            Item recolored = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(DyeColors.recolor(id, color)).orElse(Items.AIR);
            out.add(recolored == Items.AIR ? stack : new ItemStack(recolored, stack.getCount()));
        }
        return out;
    }

    /**
     * Ageing. A recipe with a tool wears the tool out (its durability drains evenly so it is gone exactly when the
     * lifetime ends) and keeps its inputs. A toolless recipe uses up its inputs after the lifetime instead.
     */
    private void wear() {
        FarmRecipe r = recipe.value();
        long life = inputLifetimeTicks();
        if (r.toolless()) {
            if (operatingTicks >= life) {
                operatingTicks = 0;
                consumeInputs();
            }
            return;
        }
        ItemStack tool = getTool();
        if (tool.isEmpty()) return;
        if (tool.isDamageableItem()) {
            toolWear += (double) tool.getMaxDamage() / life;
            while (toolWear >= 1) {
                toolWear -= 1;
                int damage = tool.getDamageValue() + 1;
                if (damage >= tool.getMaxDamage()) {
                    breakTool();
                    return;
                }
                tool.setDamageValue(damage);
            }
            setChanged();
        } else if (operatingTicks >= life) {
            breakTool();
        }
    }

    private void breakTool() {
        rememberBrokenTool(getTool());
        toolSlot.setStackInSlot(0, ItemStack.EMPTY);
        level.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.ITEM_BREAK.value(), net.minecraft.sounds.SoundSource.BLOCKS, 0.8F, 0.8F + level.getRandom().nextFloat() * 0.4F);
        if (restockPending) tryRestock();
    }

    /** True if this farm's recipe wears out the tool (as opposed to a toolless recipe, which uses up its inputs). */
    public boolean usesTool() {
        return recipe != null && !recipe.value().toolless();
    }

    /** Finished cycles since the farm was placed. */
    public long cyclesDone() {
        return cyclesDone;
    }

    /** Items the farm has made since it was placed (before the output filter and the Void card). */
    public long itemsMade() {
        return itemsMade;
    }

    /** Ticks until the tool (or, for a toolless recipe, the inputs) is used up. */
    public long lifetimeLeftTicks() {
        long life = inputLifetimeTicks();
        if (usesTool()) {
            ItemStack tool = getTool();
            if (tool.isDamageableItem() && tool.getMaxDamage() > 0) {
                double left = tool.getMaxDamage() - tool.getDamageValue() - toolWear;
                return Math.max(0, (long) (left * life / tool.getMaxDamage()));
            }
        }
        return Math.max(0, life - operatingTicks);
    }

    /** Uses up the recipe's input counts. If the inputs no longer satisfy the recipe, it stops on the next refresh. */
    private void consumeInputs() {
        FarmRecipe r = recipe.value();
        int[] assigned = r.assignInputs(inputSlots());
        if (assigned != null) {
            if (anyEffect(UpgradeEffect::feedsInputs)) {
                for (int i = 0; i < assigned.length; i++) feedOwed[assigned[i]] = inputs.getStackInSlot(assigned[i]).copy();
            }
            for (int i = 0; i < assigned.length; i++) {
                // A Liquid Farm leaves the empty bucket behind when its liquid is used up.
                var remainder = kind == FarmKind.LIQUID ? inputs.getStackInSlot(assigned[i]).getItem().getCraftingRemainder() : null;
                ItemStack leftover = remainder == null ? ItemStack.EMPTY : remainder.create();
                inputs.extractItem(assigned[i], r.inputs().get(i).count(), false);
                if (!leftover.isEmpty() && inputs.getStackInSlot(assigned[i]).isEmpty()) inputs.setStackInSlot(assigned[i], leftover);
            }
        }
        recipeDirty = true;
    }

    private void sync() {
        if (level != null && !level.isClientSide()) {
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    // ---- breaking ----

    public void setKeepContents(boolean keep) {
        this.keepContents = keep;
        this.keepContentsAt = level == null ? 0 : level.getGameTime();
    }

    public void dropContents() {
        if (level == null) return;
        if (keepContents && level.getGameTime() - keepContentsAt <= 2) return;
        for (ItemStackHandler handler : List.of(inputs, toolSlot, outputs, upgrades, press, catalysts, bottler)) {
            for (int i = 0; i < handler.getSlots(); i++) {
                Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), handler.getStackInSlot(i));
            }
        }
    }

    // ---- persistence & client sync ----

    @Override
    protected void saveAdditional(ValueOutput tag) {
        super.saveAdditional(tag);
        inputs.serialize(tag.child("Inputs"));
        toolSlot.serialize(tag.child("Tool"));
        outputs.serialize(tag.child("Outputs"));
        upgrades.serialize(tag.child("Upgrades"));
        press.serialize(tag.child("Press"));
        catalysts.serialize(tag.child("Catalysts"));
        bottler.serialize(tag.child("Bottler"));
        tag.putIntArray("CatalystOwners", catalystOwner);
        tag.putDouble("ToolWear", toolWear);
        tag.putLong("Energy", energy);
        tag.store("Settings", Settings.CODEC, settings(true));
        if (fluidId != null && fluidAmount > 0) {
            tag.putString("FluidId", fluidId.toString());
            tag.putInt("FluidAmount", fluidAmount);
        }
        tag.putLong("Timer", timer);
        tag.putInt("Pulses", pulses);
        tag.putInt("FuelBurn", fuelBurn);
        tag.putBoolean("RestockPending", restockPending);
        tag.putString("RestockItem", restockItem);
        tag.putString("RestockTag", restockTag);
        tag.putInt("RestockRank", restockRank);
        for (int i = 0; i < feedOwed.length; i++) if (!feedOwed[i].isEmpty()) tag.store("FeedOwed" + i, ItemStack.OPTIONAL_CODEC, feedOwed[i]);
        tag.putLong("OperatingTicks", operatingTicks);
        tag.putLong("CyclesDone", cyclesDone);
        tag.putLong("ItemsMade", itemsMade);
        tag.putString("Color", color.getName());
        // What the client renderer needs (harmless extra data when saving to disk).
        if (recipe != null) {
            FarmRecipe r = recipe.value();
            FarmRecipe.Visual visual = resolvedVisual(r);
            tag.putString("VisualType", visual.type());
            tag.putString("VisualTarget", visual.target().toString());
            visual.input().ifPresent(id -> tag.putString("VisualInput", id.toString()));
            visual.result().ifPresent(id -> tag.putString("VisualResult", id.toString()));
            tag.putDouble("CycleTicks", cycleTicks());
            tag.putInt("VisualTicks", (int) Math.round(visualWindow()));
            // only a farm with a variant card has a picker: skip the variant scan (it walks item tags) for every other farm
            tag.store("VariantSources", net.minecraft.resources.Identifier.CODEC.listOf(), hasVariantCard() ? variantSources() : List.of());
        }
    }

    @Override
    protected void loadAdditional(ValueInput tag) {
        super.loadAdditional(tag);
        effectCache = null;
        inputs.deserialize(tag.childOrEmpty("Inputs"));
        toolSlot.deserialize(tag.childOrEmpty("Tool"));
        outputs.deserialize(tag.childOrEmpty("Outputs"));
        upgrades.deserialize(tag.childOrEmpty("Upgrades"));
        if (upgrades.getSlots() < UPGRADE_SLOTS) {
            // A farm saved with fewer upgrade slots: keep its cards and add empty slots.
            List<ItemStack> kept = new ArrayList<>();
            for (int i = 0; i < upgrades.getSlots(); i++) kept.add(upgrades.getStackInSlot(i));
            upgrades.setSize(UPGRADE_SLOTS);
            for (int i = 0; i < kept.size(); i++) upgrades.setStackInSlot(i, kept.get(i));
        }
        press.deserialize(tag.childOrEmpty("Press"));
        catalysts.deserialize(tag.childOrEmpty("Catalysts"));
        if (catalysts.getSlots() < UPGRADE_SLOTS) catalysts.setSize(UPGRADE_SLOTS);
        bottler.deserialize(tag.childOrEmpty("Bottler"));
        if (bottler.getSlots() < 2) bottler.setSize(2);
        int[] savedOwners = tag.getIntArray("CatalystOwners").orElse(new int[0]);
        if (savedOwners.length == UPGRADE_SLOTS) {
            System.arraycopy(savedOwners, 0, catalystOwner, 0, UPGRADE_SLOTS);
        } else {
            java.util.Arrays.fill(catalystOwner, -1);
            catalystSync = true;
            catalystDirty = true;
        }
        toolWear = tag.getDoubleOr("ToolWear", 0);
        energy = tag.getLongOr("Energy", 0);
        tag.read("Settings", Settings.CODEC).ifPresentOrElse(this::applySettings, () -> applySettings(Settings.EMPTY));
        fluidAmount = tag.getIntOr("FluidAmount", 0);
        fluidId = fluidAmount > 0 ? net.minecraft.resources.Identifier.tryParse(tag.getStringOr("FluidId", "")) : null;
        if (fluidId == null) fluidAmount = 0;
        timer = tag.getLongOr("Timer", 0);
        pulses = tag.getIntOr("Pulses", 0);
        fuelBurn = tag.getIntOr("FuelBurn", 0);
        restockPending = tag.getBooleanOr("RestockPending", false);
        restockItem = tag.getStringOr("RestockItem", "");
        restockTag = tag.getStringOr("RestockTag", "");
        restockRank = tag.getIntOr("RestockRank", 0);
        for (int i = 0; i < feedOwed.length; i++) feedOwed[i] = tag.read("FeedOwed" + i, ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
        operatingTicks = tag.getLongOr("OperatingTicks", 0);
        cyclesDone = tag.getLongOr("CyclesDone", 0);
        itemsMade = tag.getLongOr("ItemsMade", 0);
        color = DyeColor.byName(tag.getStringOr("Color", "white"), DyeColor.WHITE);
        clientVariantSources = tag.read("VariantSources", net.minecraft.resources.Identifier.CODEC.listOf()).orElse(List.of());
        var visualType = tag.getString("VisualType");
        if (visualType.isPresent()) {
            clientVisual = new FarmRecipe.Visual(visualType.get(), net.minecraft.resources.Identifier.parse(tag.getStringOr("VisualTarget", "minecraft:air")),
                    tag.getString("VisualInput").map(net.minecraft.resources.Identifier::parse),
                    tag.getString("VisualResult").map(net.minecraft.resources.Identifier::parse));
            clientCycleTicks = Math.max(1, tag.getDoubleOr("CycleTicks", 1));
            clientVisualTicks = tag.getIntOr("VisualTicks", 0);
        } else {
            clientVisual = null;
        }
        recipeDirty = true;
    }

    /** Xp, Filter, side and redstone settings (saved to disk, carried in a Silk Touch pickup and copied by the Memory Card). */
    private record Settings(int xp, List<Integer> sides, java.util.Map<String, List<String>> blocked, List<String> craft, java.util.Map<String, String> variants, int redstone) {
        static final Settings EMPTY = new Settings(0, List.of(), java.util.Map.of(), List.of(), java.util.Map.of(), 0);
        static final com.mojang.serialization.Codec<Settings> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
                com.mojang.serialization.Codec.INT.optionalFieldOf("xp", 0).forGetter(Settings::xp),
                com.mojang.serialization.Codec.INT.listOf().optionalFieldOf("sides", List.of()).forGetter(Settings::sides),
                com.mojang.serialization.Codec.unboundedMap(com.mojang.serialization.Codec.STRING, com.mojang.serialization.Codec.STRING.listOf())
                        .optionalFieldOf("blocked", java.util.Map.of()).forGetter(Settings::blocked),
                com.mojang.serialization.Codec.STRING.listOf().optionalFieldOf("craft", List.of()).forGetter(Settings::craft),
                com.mojang.serialization.Codec.unboundedMap(com.mojang.serialization.Codec.STRING, com.mojang.serialization.Codec.STRING)
                        .optionalFieldOf("variants", java.util.Map.of()).forGetter(Settings::variants),
                com.mojang.serialization.Codec.INT.optionalFieldOf("redstone", 0).forGetter(Settings::redstone)
        ).apply(i, Settings::new));
    }

    private Settings settings(boolean withXp) {
        List<Integer> sides = new ArrayList<>();
        for (byte b : sideModes) sides.add((int) b);
        java.util.Map<String, List<String>> blocked = new java.util.HashMap<>();
        for (var entry : blockedOutputs.entrySet()) {
            List<String> items = new ArrayList<>();
            for (var id : entry.getValue()) items.add(id.toString());
            blocked.put(entry.getKey().toString(), items);
        }
        List<String> craft = new ArrayList<>();
        for (var id : craftTargets) craft.add(id.toString());
        java.util.Map<String, String> variants = new java.util.HashMap<>();
        for (var entry : variantChoice.entrySet()) variants.put(entry.getKey().toString(), entry.getValue().toString());
        return new Settings(withXp ? xp : 0, sides, blocked, craft, variants, redstoneMode);
    }

    private void applySettings(Settings s) {
        xp = s.xp();
        redstoneMode = (byte) Math.max(0, Math.min(RS_MODES - 1, s.redstone()));
        for (int i = 0; i < 6; i++) sideModes[i] = i < s.sides().size() ? (byte) (s.sides().get(i) & 3) : SIDE_BOTH;
        craftTargets.clear();
        for (String item : s.craft()) {
            var id = net.minecraft.resources.Identifier.tryParse(item);
            if (id != null && craftTargets.size() < CRAFT_TARGETS) craftTargets.add(id);
        }
        variantChoice.clear();
        for (var entry : s.variants().entrySet()) {
            var source = net.minecraft.resources.Identifier.tryParse(entry.getKey());
            var chosen = net.minecraft.resources.Identifier.tryParse(entry.getValue());
            if (source != null && chosen != null) variantChoice.put(source, chosen);
        }
        blockedOutputs.clear();
        for (var entry : s.blocked().entrySet()) {
            var key = net.minecraft.resources.Identifier.tryParse(entry.getKey());
            if (key == null) continue;
            java.util.Set<net.minecraft.resources.Identifier> set = new java.util.HashSet<>();
            for (String item : entry.getValue()) {
                var id = net.minecraft.resources.Identifier.tryParse(item);
                if (id != null) set.add(id);
            }
            if (!set.isEmpty()) blockedOutputs.put(key, set);
        }
    }

    // ---- Silk Touch pickup: contents travel in the item ----

    private List<ItemStackHandler> allHandlers() {
        return List.of(inputs, toolSlot, outputs, upgrades, press, catalysts, bottler);
    }

    private FarmContents snapshot() {
        List<ItemStack> stacks = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        boolean big = false;
        for (ItemStackHandler handler : allHandlers()) {
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack stack = handler.getStackInSlot(i);
                big |= stack.getCount() > 99;
                counts.add(stack.getCount());
                stacks.add(stack.copyWithCount(Math.min(stack.getCount(), 99)));
            }
        }
        CompoundTag extra = new CompoundTag();
        // ItemStack's codec stops at 99: keep the real counts beside the stacks.
        if (big) extra.putIntArray("Counts", counts.stream().mapToInt(Integer::intValue).toArray());
        if (energy > 0) extra.putLong("Energy", energy);
        extra.store("Settings", Settings.CODEC, settings(true));
        if (fluidId != null && fluidAmount > 0) {
            extra.putString("FluidId", fluidId.toString());
            extra.putInt("FluidAmount", fluidAmount);
        }
        return new FarmContents(stacks, operatingTicks, color.getName(), extra);
    }

    private void restore(FarmContents contents) {
        int index = 0;
        for (ItemStackHandler handler : allHandlers()) {
            for (int i = 0; i < handler.getSlots(); i++) {
                handler.setStackInSlot(i, index < contents.stacks().size() ? contents.stacks().get(index) : ItemStack.EMPTY);
                index++;
            }
        }
        int[] counts = contents.extra().getIntArray("Counts").orElse(new int[0]);
        if (counts.length > 0) {
            int slot = 0;
            for (ItemStackHandler handler : allHandlers()) {
                for (int i = 0; i < handler.getSlots(); i++, slot++) {
                    ItemStack stack = handler.getStackInSlot(i);
                    if (slot < counts.length && !stack.isEmpty()) stack.setCount(counts[slot]);
                }
            }
        }
        energy = contents.extra().getLongOr("Energy", 0);
        contents.extra().read("Settings", Settings.CODEC).ifPresentOrElse(this::applySettings, () -> applySettings(Settings.EMPTY));
        fluidAmount = contents.extra().getIntOr("FluidAmount", 0);
        fluidId = fluidAmount > 0 ? net.minecraft.resources.Identifier.tryParse(contents.extra().getStringOr("FluidId", "")) : null;
        if (fluidId == null) fluidAmount = 0;
        operatingTicks = contents.operatingTicks();
        color = DyeColor.byName(contents.color(), DyeColor.WHITE);
        recipeDirty = true;
        // The stacks were saved in the canonical layout of the saved cards: adopt it instead of moving them.
        catalystSync = true;
        catalystDirty = true;
    }

    private static int[] newCatalystOwners() {
        int[] owners = new int[UPGRADE_SLOTS];
        java.util.Arrays.fill(owners, -1);
        return owners;
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder builder) {
        super.collectImplicitComponents(builder);
        FarmContents contents = snapshot();
        if (contents.stackCount() > 0 || contents.hasExtra()) builder.set(ModDataComponents.FARM_CONTENTS.get(), contents);
    }

    @Override
    protected void applyImplicitComponents(DataComponentGetter input) {
        super.applyImplicitComponents(input);
        FarmContents contents = input.get(ModDataComponents.FARM_CONTENTS.get());
        if (contents != null) restore(contents);
    }

    @Override
    public void removeComponentsFromTag(ValueOutput tag) {
        for (String key : new String[]{"Inputs", "Tool", "Outputs", "Upgrades", "Catalysts", "Bottler", "CatalystOwners", "OperatingTicks", "Color", "Energy", "FluidId", "FluidAmount", "Settings", "VariantSources", "Pulses", "FuelBurn", "RestockPending", "RestockItem", "RestockTag", "RestockRank", "FeedOwed0", "FeedOwed1", "FeedOwed2"}) tag.discard(key);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        dropContents();
        releaseChunk();
        super.preRemoveSideEffects(pos, state);
    }

    @Override
    public CompoundTag getUpdateTag(net.minecraft.core.HolderGetter.Provider provider) {
        return saveWithoutMetadata(provider);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
