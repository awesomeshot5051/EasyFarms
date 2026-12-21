package com.awesomeshot5051.easyfarms.upgrade;

import com.awesomeshot5051.easyfarms.Config;
import com.awesomeshot5051.easyfarms.EasyFarms;
import com.awesomeshot5051.easyfarms.platform.Services;
import com.awesomeshot5051.easyfarms.farm.FarmBlockEntity;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipe;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The effect type registry ({@code easy_farms:upgrade_effect_type}) and the effects that ship with the mod. Another mod
 * registers its own into the registry with key {@link #KEY}; datapacks can then use it by name in farm_upgrade JSON.
 */
public final class UpgradeEffects {
    private UpgradeEffects() {
    }

    public static final ResourceKey<Registry<MapCodec<? extends UpgradeEffect>>> KEY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(EasyFarms.MODID, "upgrade_effect_type"));
    public static final Registry<MapCodec<? extends UpgradeEffect>> REGISTRY = Services.PLATFORM.createSyncedRegistry(KEY);

    /** Divides the "work" part of a cycle (everything except the animation window). Default: only for toolless recipes. */
    public record CycleTime(double divisor, boolean toolessOnly, java.util.Map<com.awesomeshot5051.easyfarms.farm.FarmKind, Double> kindDivisors) implements UpgradeEffect {
        public static final MapCodec<CycleTime> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.doubleRange(0.0001, 1.0E6).fieldOf("divisor").forGetter(CycleTime::divisor),
                Codec.BOOL.optionalFieldOf("toolless_only", true).forGetter(CycleTime::toolessOnly),
                Codec.unboundedMap(com.awesomeshot5051.easyfarms.farm.FarmKind.CODEC, Codec.doubleRange(0.0001, 1.0E6)).optionalFieldOf("kind_divisors", java.util.Map.of()).forGetter(CycleTime::kindDivisors)
        ).apply(i, CycleTime::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public double modifyCycleTicks(FarmBlockEntity farm, FarmRecipe r, double ticks) {
            if (toolessOnly && !r.toolless()) return ticks;
            double d = kindDivisors.getOrDefault(farm.kind(), divisor);
            if (d > 1) d = FarmBlockEntity.scaleSpeedup(d, farm.speedupScale());   // Eco: speed-ups work at part strength
            return (ticks - r.visualTicks()) / d + r.visualTicks();
        }
    }

    /** Drops with a smelted form use it. */
    public record Smelt(boolean xp) implements UpgradeEffect {
        public static final MapCodec<Smelt> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.BOOL.optionalFieldOf("xp", true).forGetter(Smelt::xp)
        ).apply(i, Smelt::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean smelts(FarmRecipe r) {
            return r.smeltable();
        }

        @Override
        public boolean smeltGivesXp() {
            return xp;
        }

        /** Recipe viewers: a smeltable recipe's drops come out in their smelted form. */
        @Override
        public List<com.awesomeshot5051.easyfarms.farm.DropEntry> previewDrops(FarmRecipe recipe, List<com.awesomeshot5051.easyfarms.farm.DropEntry> drops) {
            if (!recipe.smeltable()) return drops;
            List<com.awesomeshot5051.easyfarms.farm.DropEntry> out = new ArrayList<>();
            for (var drop : drops) out.add(drop.smeltItem().map(drop::withItem).orElse(drop));
            return out;
        }
    }

    /** Recipes marked nether run anywhere. */
    public record NetherEnvironment() implements UpgradeEffect {
        public static final MapCodec<NetherEnvironment> CODEC = MapCodec.unit(new NetherEnvironment());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean waivesEnvironment(FarmRecipe r) {
            return r.nether();
        }
    }

    /** Inputs are never used up. */
    public record InfiniteInputs() implements UpgradeEffect {
        public static final MapCodec<InfiniteInputs> CODEC = MapCodec.unit(new InfiniteInputs());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean infiniteInputs() {
            return true;
        }
    }

    /**
     * The Redstone card. The farm's redstone mode (set with the button on its screen, copied by the Memory Card) decides what the signal does:
     * 0 works while powered, 1 works while NOT powered, 2 runs exactly one cycle for every rising edge (a pulse).
     */
    public record RedstoneControl() implements UpgradeEffect {
        public static final MapCodec<RedstoneControl> CODEC = MapCodec.unit(new RedstoneControl());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean pausesFarm(FarmBlockEntity farm) {
            return !farm.redstoneAllows();
        }

        @Override
        public boolean controlsRedstone() {
            return true;
        }
    }

    /** Multiplies how long inputs last (2 = twice as long). */
    public record InputLifetime(double multiplier) implements UpgradeEffect {
        public static final MapCodec<InputLifetime> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.fieldOf("multiplier").forGetter(InputLifetime::multiplier)
        ).apply(i, InputLifetime::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public double inputLifetimeMultiplier() {
            return multiplier;
        }
    }

    /**
     * Makes the farm's speed-ups work at a fraction of their strength: their multiplier is multiplied by {@code scale}. A card that
     * divides the cycle by 8 divides it by 4 at 0.5 (a speed-up never drops below 1, which is no effect). Used by the Eco card.
     * <pre>{"type": "easy_farms:speedup_scale", "scale": 0.5}</pre>
     */
    public record SpeedupScale(double scale) implements UpgradeEffect {
        public static final MapCodec<SpeedupScale> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.doubleRange(0.0, 1.0).fieldOf("scale").forGetter(SpeedupScale::scale)
        ).apply(i, SpeedupScale::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public double speedupScale() {
            return scale;
        }
    }

    /**
     * The farm acts as if its tool had these extra enchantment levels, for example a card that gives Fortune I or Looting I.
     * <pre>{"type": "easy_farms:enchant_bonus", "enchantment": "minecraft:fortune", "levels": 1}</pre>
     */
    public record EnchantBonus(net.minecraft.resources.ResourceLocation enchantment, int levels) implements UpgradeEffect {
        public static final MapCodec<EnchantBonus> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                net.minecraft.resources.ResourceLocation.CODEC.fieldOf("enchantment").forGetter(EnchantBonus::enchantment),
                Codec.intRange(1, 255).optionalFieldOf("levels", 1).forGetter(EnchantBonus::levels)
        ).apply(i, EnchantBonus::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public int bonusEnchantLevel(net.minecraft.resources.ResourceLocation id) {
            return id.equals(enchantment) ? levels : 0;
        }
    }

    /** Multiplies the item counts of each finished cycle; a fractional part is a chance for one more of the stack. */
    public record DropMultiplier(double multiplier) implements UpgradeEffect {
        public static final MapCodec<DropMultiplier> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.fieldOf("multiplier").forGetter(DropMultiplier::multiplier)
        ).apply(i, DropMultiplier::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public void modifyDrops(FarmBlockEntity farm, ServerLevel level, FarmRecipe r, List<ItemStack> drops) {
            List<ItemStack> scaled = new ArrayList<>();
            for (ItemStack stack : drops) {
                double exact = stack.getCount() * multiplier;
                int count = (int) exact + (level.random.nextDouble() < exact - (int) exact ? 1 : 0);
                if (count > 0) scaled.add(stack.copyWithCount(count));
            }
            drops.clear();
            drops.addAll(scaled);
        }
    }

    /**
     * Turns finished drops into other items, like a machine working on the farm's output: a log into a casing, an ingot
     * into a sheet, an ore into crushed ore with a chance of a bonus. Everything is data, so any mod's items can be used.
     * <pre>{"type": "easy_farms:convert_drops", "rules": [
     *   {"from": "#minecraft:logs", "to": "create:andesite_casing"},
     *   {"from": "minecraft:raw_iron", "per": 1, "to": [{"item": "create:crushed_raw_iron"}, {"item": "create:experience_nugget", "chance": 0.75}]}
     * ]}</pre>
     * A drop stack is handled by the first rule whose {@code from} matches it. {@code per} input items make one
     * conversion (default 1); leftover items stay as they were. If none of a rule's output items exist (the other mod is
     * not installed) the rule is skipped and the drops are left alone. Rules in a card are tried in order; cards run in
     * slot order, so an earlier card sees the drops first.
     */
    public record ConvertDrops(List<Rule> rules) implements UpgradeEffect {
        /**
         * One result of a conversion. {@code count} items are made per conversion, each conversion with this {@code chance}.
         * {@code fortune_bonus} (default 0) adds up to {@code fortune_bonus * Fortune level} extra items per conversion
         * (a random 0..max) when the farm's tool has Fortune.
         */
        public record Output(ResourceLocation item, int count, float chance, int fortuneBonus) {
            private static final Codec<Output> FULL = RecordCodecBuilder.create(i -> i.group(
                    ResourceLocation.CODEC.fieldOf("item").forGetter(Output::item),
                    Codec.intRange(1, 4096).optionalFieldOf("count", 1).forGetter(Output::count),
                    Codec.floatRange(0F, 1F).optionalFieldOf("chance", 1F).forGetter(Output::chance),
                    Codec.intRange(0, 64).optionalFieldOf("fortune_bonus", 0).forGetter(Output::fortuneBonus)
            ).apply(i, Output::new));
            public static final Codec<Output> CODEC = Codec.withAlternative(FULL, ResourceLocation.CODEC.xmap(id -> new Output(id, 1, 1F, 0), Output::item));

            /** Items made by {@code conversions} conversions: chance is rolled per conversion, Fortune adds a random bonus. */
            int roll(ServerLevel level, int conversions, int fortune) {
                int made = 0;
                for (int c = 0; c < conversions; c++) {
                    if (chance >= 1F || level.getRandom().nextFloat() < chance) {
                        made += count;
                        if (fortuneBonus > 0 && fortune > 0) made += level.getRandom().nextInt(fortuneBonus * fortune + 1);
                    }
                }
                return made;
            }
        }

        /**
         * An extra ingredient a conversion uses up, next to the rule's own {@code from}. {@code source} is {@code "drops"}
         * (default: taken from the same cycle's drops) or {@code "catalyst"} (taken from the card's catalyst slot, which the
         * player fills in the farm's Catalysts screen; such a card makes that screen's button appear).
         * {@code consume_chance} (0..1, default 1) is the chance that each conversion actually uses up this ingredient;
         * it must still be present for the conversion to happen.
         */
        public record Extra(String from, int per, boolean catalyst, float consumeChance) {
            public static final Codec<Extra> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.STRING.fieldOf("from").forGetter(Extra::from),
                    Codec.intRange(1, 64).optionalFieldOf("per", 1).forGetter(Extra::per),
                    Codec.STRING.optionalFieldOf("source", "drops").forGetter(e -> e.catalyst() ? "catalyst" : "drops"),
                    Codec.floatRange(0F, 1F).optionalFieldOf("consume_chance", 1F).forGetter(Extra::consumeChance)
            ).apply(i, (from, per, source, chance) -> new Extra(from, per, "catalyst".equals(source), chance)));

            /** How many of {@code conversions} conversions use this ingredient up. */
            int used(ServerLevel level, int conversions) {
                if (consumeChance >= 1F) return conversions;
                int n = 0;
                for (int c = 0; c < conversions; c++) if (level.getRandom().nextFloat() < consumeChance) n++;
                return n;
            }
        }

        /**
         * {@code from} is an item id, or {@code #namespace:tag} for an item tag. With {@code with} the rule needs all of
         * its ingredients at once (copper + zinc ingots -> brass); one conversion uses {@code per} of {@code from} and
         * each extra's {@code per}, and makes as many conversions as the scarcest ingredient allows.
         */
        public record Rule(String from, int per, List<Extra> with, List<Output> to) {
            private static final Codec<List<Output>> OUTPUTS = Codec.withAlternative(Output.CODEC.listOf(),
                    Output.CODEC.xmap(List::of, l -> l.get(0)));
            public static final Codec<Rule> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.STRING.fieldOf("from").forGetter(Rule::from),
                    Codec.intRange(1, 64).optionalFieldOf("per", 1).forGetter(Rule::per),
                    Extra.CODEC.listOf().optionalFieldOf("with", List.of()).forGetter(Rule::with),
                    OUTPUTS.fieldOf("to").forGetter(Rule::to)
            ).apply(i, Rule::new));

            boolean matches(ItemStack stack) {
                return matchesItem(from, stack);
            }

            public static boolean matchesItem(String from, ItemStack stack) {
                if (from.startsWith("#")) {
                    ResourceLocation tag = ResourceLocation.tryParse(from.substring(1));
                    return tag != null && stack.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, tag));
                }
                ResourceLocation id = ResourceLocation.tryParse(from);
                return id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id);
            }

            /** False when none of the outputs exist, so a rule for a missing mod does nothing. */
            boolean usable() {
                for (Output o : to) if (net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(o.item())) return true;
                return false;
            }
        }

        public static final MapCodec<ConvertDrops> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Rule.CODEC.listOf().fieldOf("rules").forGetter(ConvertDrops::rules)
        ).apply(i, ConvertDrops::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public void modifyDrops(FarmBlockEntity farm, ServerLevel level, FarmRecipe r, List<ItemStack> drops) {
            List<ItemStack> result = new ArrayList<>();
            List<ItemStack> combined = combine(farm, level, drops);
            for (ItemStack stack : drops) {
                Rule rule = null;
                for (Rule candidate : rules) {
                    if (candidate.with().isEmpty() && candidate.usable() && candidate.matches(stack)) {
                        rule = candidate;
                        break;
                    }
                }
                if (rule == null) {
                    add(result, stack);
                    continue;
                }
                int conversions = stack.getCount() / rule.per();
                int leftover = stack.getCount() - conversions * rule.per();
                if (leftover > 0) add(result, stack.copyWithCount(leftover));
                for (Output out : rule.to()) {
                    var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(out.item());
                    if (item.isEmpty()) continue;
                    int made = out.roll(level, conversions, farm.fortuneLevel());
                    if (made > 0) add(result, new ItemStack(item.get(), made));
                }
            }
            for (ItemStack made : combined) add(result, made);
            drops.clear();
            drops.addAll(result);
        }

        /**
         * Multi-ingredient rules ({@code with}): takes their ingredients out of {@code drops} (and the farm's catalyst slots
         * for "catalyst" ingredients) and returns what they make, so single-item rules do not convert it again.
         */
        private List<ItemStack> combine(FarmBlockEntity farm, ServerLevel level, List<ItemStack> drops) {
            List<ItemStack> made = new ArrayList<>();
            for (Rule rule : rules) {
                if (rule.with().isEmpty() || !rule.usable()) continue;
                int conversions = countIn(drops, rule.from()) / rule.per();
                for (Extra extra : rule.with()) {
                    int available = extra.catalyst() ? countIn(farm.catalysts(), extra.from()) : countIn(drops, extra.from());
                    conversions = Math.min(conversions, available / extra.per());
                }
                if (conversions <= 0) continue;
                takeFrom(drops, rule.from(), conversions * rule.per());
                for (Extra extra : rule.with()) {
                    // The Infinity card keeps catalysts as well as the tool: they are needed but not used up.
                    if (extra.catalyst()) {
                        if (!farm.hasInfiniteInputs()) takeFrom(farm.catalysts(), extra.from(), extra.used(level, conversions) * extra.per());
                    }
                    else takeFrom(drops, extra.from(), extra.used(level, conversions) * extra.per());
                }
                for (Output out : rule.to()) {
                    var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(out.item());
                    if (item.isEmpty()) continue;
                    int count = out.roll(level, conversions, farm.fortuneLevel());
                    if (count > 0) add(made, new ItemStack(item.get(), count));
                }
            }
            return made;
        }

        private static int countIn(List<ItemStack> stacks, String from) {
            int total = 0;
            for (ItemStack stack : stacks) if (Rule.matchesItem(from, stack)) total += stack.getCount();
            return total;
        }

        private static int countIn(com.awesomeshot5051.easyfarms.util.ItemStackHandler handler, String from) {
            int total = 0;
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack stack = handler.getStackInSlot(i);
                if (Rule.matchesItem(from, stack)) total += stack.getCount();
            }
            return total;
        }

        private static void takeFrom(List<ItemStack> stacks, String from, int amount) {
            for (ItemStack stack : stacks) {
                if (amount <= 0) break;
                if (!Rule.matchesItem(from, stack)) continue;
                int taken = Math.min(amount, stack.getCount());
                stack.shrink(taken);
                amount -= taken;
            }
            stacks.removeIf(ItemStack::isEmpty);
        }

        private static void takeFrom(com.awesomeshot5051.easyfarms.util.ItemStackHandler handler, String from, int amount) {
            for (int i = 0; i < handler.getSlots() && amount > 0; i++) {
                ItemStack stack = handler.getStackInSlot(i);
                if (!Rule.matchesItem(from, stack)) continue;
                while (amount > 0) {
                    int got = handler.extractItem(i, amount, false).getCount();
                    if (got <= 0) break;
                    amount -= got;
                }
            }
        }

        @Override
        public List<com.awesomeshot5051.easyfarms.farm.DropEntry> previewDrops(List<com.awesomeshot5051.easyfarms.farm.DropEntry> drops) {
            List<com.awesomeshot5051.easyfarms.farm.DropEntry> result = new ArrayList<>();
            for (var drop : drops) {
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(drop.item());
                Rule rule = null;
                if (item.isPresent()) {
                    ItemStack probe = new ItemStack(item.get());
                    for (Rule candidate : rules) {
                        if (candidate.with().isEmpty() && candidate.usable() && candidate.matches(probe)) {
                            rule = candidate;
                            break;
                        }
                    }
                }
                if (rule == null) {
                    result.add(drop);
                    continue;
                }
                int lo = Math.max(1, drop.min() / rule.per()), hi = Math.max(1, drop.max() / rule.per());
                for (Output out : rule.to()) {
                    if (!net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(out.item())) continue;
                    var made = com.awesomeshot5051.easyfarms.farm.DropEntry.simple(out.item(), out.count() * lo, out.count() * hi);
                    result.add(new com.awesomeshot5051.easyfarms.farm.DropEntry(made.item(), made.min(), made.max(),
                            drop.chance() * out.chance(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                            java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), false, java.util.Optional.empty(), java.util.List.of()));
                }
            }
            return result;
        }

        /** Adds the stack to the list, merging with an equal stack and splitting past the item's stack size. */
        private static void add(List<ItemStack> list, ItemStack stack) {
            int remaining = stack.getCount();
            for (ItemStack existing : list) {
                if (remaining <= 0) break;
                if (ItemStack.isSameItemSameComponents(existing, stack)) {
                    int room = existing.getMaxStackSize() - existing.getCount();
                    int moved = Math.min(room, remaining);
                    existing.grow(moved);
                    remaining -= moved;
                }
            }
            while (remaining > 0) {
                int part = Math.min(remaining, stack.getMaxStackSize());
                list.add(stack.copyWithCount(part));
                remaining -= part;
            }
        }
    }

    /** The Inscriber card: recipes with an "inscriber" block drop that block's drops instead, once the press (if named) is installed. */
    public record Inscribe() implements UpgradeEffect {
        public static final MapCodec<Inscribe> CODEC = MapCodec.unit(new Inscribe());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public void modifyDrops(FarmBlockEntity farm, ServerLevel level, FarmRecipe r, List<ItemStack> drops) {
            r.inscriber().ifPresent(ins -> {
                if (ins.press().isPresent() && !farm.hasPress(ins.press().get())) return;
                drops.clear();
                farm.rollInto(ins.drops(), drops);
            });
        }
    }

    /**
     * The Powered card: the farm runs on energy (ME / FE / E) delivered by pipes, cables or any energy mod, and works at the speed of
     * another tool tier (diamond by default). It stops while less than {@code min_energy} is stored.
     * <pre>{"type": "easy_farms:powered", "capacity": 1000, "min_energy": 100, "energy_per_tick": 2,
     *  "tier": "easy_farms:diamond", "toolless_divisor": 4}</pre>
     * {@code tier} is a farm_tier id whose speed replaces the tool's. Recipes without a tool ignore tiers, so they are
     * divided by {@code toolless_divisor} instead (like the Speed card).
     */
    public record Powered(long capacity, long minEnergy, long energyPerTick, ResourceLocation tier, double toollessDivisor) implements UpgradeEffect {
        public static final MapCodec<Powered> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.LONG.optionalFieldOf("capacity", 1000L).forGetter(Powered::capacity),
                Codec.LONG.optionalFieldOf("min_energy", 100L).forGetter(Powered::minEnergy),
                Codec.LONG.optionalFieldOf("energy_per_tick", 2L).forGetter(Powered::energyPerTick),
                ResourceLocation.CODEC.optionalFieldOf("tier", ResourceLocation.fromNamespaceAndPath(EasyFarms.MODID, "diamond")).forGetter(Powered::tier),
                Codec.DOUBLE.optionalFieldOf("toolless_divisor", 4.0).forGetter(Powered::toollessDivisor)
        ).apply(i, Powered::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean available() {
            return Services.PLATFORM.energyAvailable();   // only the energy API itself (always there on NeoForge)
        }

        /** Always shown as a hint: any mod that supplies energy will do, and there is no reliable way to detect one. */
        @Override
        public net.minecraft.network.chat.Component unavailableReason() {
            return net.minecraft.network.chat.Component.translatable("tooltip.easy_farms.energy_mod_required");
        }

        @Override
        public long energyCapacity() {
            return capacity;
        }

        @Override
        public boolean pausesFarm(FarmBlockEntity farm) {
            return farm.energyStored() < Math.max(1, minEnergy);
        }

        @Override
        public void onWorkTick(FarmBlockEntity farm) {
            double cost = energyPerTick;
            for (UpgradeEffect e : farm.effects()) cost *= e.energyUseMultiplier();
            farm.drainEnergy(cost);
        }

        @Override
        public com.awesomeshot5051.easyfarms.tier.FarmTier overrideTier(FarmBlockEntity farm, com.awesomeshot5051.easyfarms.tier.FarmTier current) {
            if (farm.getLevel() == null) return current;
            var registry = farm.getLevel().registryAccess().registryOrThrow(com.awesomeshot5051.easyfarms.tier.FarmTier.REGISTRY_KEY);
            var powered = registry.get(tier);
            if (powered == null) return current;
            return current == null || powered.speedDivisor() > current.speedDivisor() ? powered : current;
        }

        @Override
        public double modifyCycleTicks(FarmBlockEntity farm, FarmRecipe r, double ticks) {
            if (!r.toolless() || toollessDivisor <= 1) return ticks;
            return (ticks - r.visualTicks()) / toollessDivisor + r.visualTicks();
        }
    }

    /**
     * The Capacity card. Each installed card multiplies: the energy buffer of a Powered farm, the tank of a Liquid Farm, and
     * the stack size of the output slots. Stacking comes from the card's {@code max_count}.
     * <pre>{"type": "easy_farms:capacity", "energy_multiplier": 2, "fluid_multiplier": 2, "item_multiplier": 2, "unstackable_base": 8}</pre>
     */
    public record Capacity(double energyMultiplier, double fluidMultiplier, double itemMultiplier, int unstackableBase) implements UpgradeEffect {
        public static final MapCodec<Capacity> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.optionalFieldOf("energy_multiplier", 2.0).forGetter(Capacity::energyMultiplier),
                Codec.DOUBLE.optionalFieldOf("fluid_multiplier", 2.0).forGetter(Capacity::fluidMultiplier),
                Codec.DOUBLE.optionalFieldOf("item_multiplier", 2.0).forGetter(Capacity::itemMultiplier),
                Codec.INT.optionalFieldOf("unstackable_base", 8).forGetter(Capacity::unstackableBase)
        ).apply(i, Capacity::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public double energyCapacityMultiplier() {
            return energyMultiplier;
        }

        @Override
        public double fluidCapacityMultiplier() {
            return fluidMultiplier;
        }

        @Override
        public double itemStackMultiplier() {
            return itemMultiplier;
        }

        @Override
        public int unstackableBase() {
            return unstackableBase;
        }
    }

    /** The Efficiency card: each installed card multiplies the energy a Powered farm uses per working tick. */
    public record Efficiency(double energyUseMultiplier) implements UpgradeEffect {
        public static final MapCodec<Efficiency> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.optionalFieldOf("energy_use_multiplier", 0.5).forGetter(Efficiency::energyUseMultiplier)
        ).apply(i, Efficiency::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }
    }

    /** The Chunk Loader card: the farm keeps its own chunk loaded, so it works while nobody is nearby. */
    public record ChunkLoader() implements UpgradeEffect {
        public static final MapCodec<ChunkLoader> CODEC = MapCodec.unit(new ChunkLoader());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean loadsChunk() {
            return true;
        }
    }

    /** The Void card: items that do not fit the output slots are destroyed, so the farm never stalls on a full output. */
    public record VoidOverflow() implements UpgradeEffect {
        public static final MapCodec<VoidOverflow> CODEC = MapCodec.unit(new VoidOverflow());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean voidsOverflow() {
            return Config.VOID_ENABLED.get();
        }
    }

    /** The Experience card: the farm drops the recipe's experience (its {@code xp} field). Put it on the kinds you want in the card's JSON. */
    public record Experience() implements UpgradeEffect {
        public static final MapCodec<Experience> CODEC = MapCodec.unit(new Experience());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean grantsExperience(FarmBlockEntity farm) {
            return Config.XP_ENABLED.get();
        }
    }

    /** The Filter card: a per-recipe list of blocked outputs (set on the card's own screen). Blocked items are discarded. */
    public record OutputFilter() implements UpgradeEffect {
        public static final MapCodec<OutputFilter> CODEC = MapCodec.unit(new OutputFilter());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean filtersOutputs() {
            return Config.FILTER_ENABLED.get();
        }
    }

    /**
     * The Crafting card: the farm crafts its target items (set on the card's own screen) from its drops and outputs. Which grids it
     * may use comes from the {@code easy_farms:crafting_grid} datapack registry, so another mod's grid joins the card with a JSON file.
     * <pre>{"type": "easy_farms:auto_craft"}                                  // every grid
     * {"type": "easy_farms:auto_craft", "grids": ["easy_farms:crafting_3x3"]} // only these grids</pre>
     * {@code max_crafts} caps how many times one target is crafted per cycle (default 64).
     */
    public record AutoCraft(List<ResourceLocation> grids, int maxCrafts) implements UpgradeEffect {
        public static final MapCodec<AutoCraft> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("grids", List.of()).forGetter(AutoCraft::grids),
                Codec.intRange(1, 1024).optionalFieldOf("max_crafts", 64).forGetter(AutoCraft::maxCrafts)
        ).apply(i, AutoCraft::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean craftsOutputs() {
            return Config.CRAFTING_ENABLED.get();
        }

        @Override
        public void modifyDrops(FarmBlockEntity farm, ServerLevel level, FarmRecipe r, List<ItemStack> drops) {
            if (!Config.CRAFTING_ENABLED.get()) return;
            com.awesomeshot5051.easyfarms.crafting.AutoCrafter.run(farm, level, grids, maxCrafts, drops);
        }
    }

    /**
     * The Chisel card: the farm's GUI shows a pop-out listing every variant of the block it makes, and the player picks the one the
     * farm outputs. Variants come from item tags under {@code variants/} (see {@code VariantGroups}), so any chisel-style mod works.
     */
    public record VariantSelect() implements UpgradeEffect {
        public static final MapCodec<VariantSelect> CODEC = MapCodec.unit(new VariantSelect());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean selectsVariants() {
            return true;
        }
    }

    /**
     * An Auto Importer card: the farm pushes its outputs straight into a storage network instead of waiting for a pipe. The network is
     * {@code ae2}, {@code refinedstorage} or {@code dimstorage}. The farm joins the network next to a cable, or is linked to it with a
     * bound item (frequency for Dim Storage). Nothing happens while the matching mod is missing.
     * <pre>{"type": "easy_farms:network_import", "network": "ae2"}</pre>
     */
    public record NetworkImport(String network) implements UpgradeEffect {
        public static final MapCodec<NetworkImport> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("network").forGetter(NetworkImport::network)
        ).apply(i, NetworkImport::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean importsToNetwork() {
            return true;
        }

        @Override
        public String networkId() {
            return network;
        }
    }

    /** The Auto-Export card: outputs are pushed to neighbouring containers, and each side of the farm can be input, output or off. */
    public record AutoExport() implements UpgradeEffect {
        public static final MapCodec<AutoExport> CODEC = MapCodec.unit(new AutoExport());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean exportsOutputs() {
            return Config.AUTO_EXPORT_ENABLED.get();
        }
    }

    /**
     * The Tool Restock card: when the farm's tool breaks, a replacement of the same kind is taken from a container next to the farm (a chest, a
     * barrel, a hopper's buffer, a storage mod's inventory...) and put into the tool slot at once, so a long-running farm does not stop.
     * A tool you take out by hand is not replaced.
     */
    public record RestockTool() implements UpgradeEffect {
        public static final MapCodec<RestockTool> CODEC = MapCodec.unit(new RestockTool());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public void onServerTick(FarmBlockEntity farm) {
            farm.restockToolTick();
        }
    }

    /**
     * The Input Feed card: when a toolless recipe uses up its inputs (they only last their lifetime), the farm takes the same items again from
     * a container next to it, so a Plant or Mob Farm keeps going. Needs the items to be in the container.
     */
    public record FeedInputs() implements UpgradeEffect {
        public static final MapCodec<FeedInputs> CODEC = MapCodec.unit(new FeedInputs());

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public boolean feedsInputs() {
            return true;
        }

        @Override
        public void onServerTick(FarmBlockEntity farm) {
            farm.feedInputsTick();
        }
    }

    /**
     * The Fuel card: the Powered card, but the farm burns furnace fuel from the card's slot instead of using energy. One fuel item burns for its
     * furnace burn time (times {@code burn_multiplier}) of working ticks. While it burns the farm works at the speed of {@code tier} (diamond by
     * default), and recipes without a tool are divided by {@code toolless_divisor}. Efficiency cards make the fuel last longer, as they do energy.
     * Without fuel the farm waits.
     * <pre>{"type": "easy_farms:fuel", "tier": "easy_farms:diamond", "toolless_divisor": 4, "burn_multiplier": 1}</pre>
     */
    public record Fuel(ResourceLocation tier, double toollessDivisor, double burnMultiplier) implements UpgradeEffect {
        /** The catalyst "item" that accepts any furnace fuel. */
        public static final String FUEL_SLOT = "$fuel";
        public static final MapCodec<Fuel> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.optionalFieldOf("tier", ResourceLocation.fromNamespaceAndPath(EasyFarms.MODID, "diamond")).forGetter(Fuel::tier),
                Codec.DOUBLE.optionalFieldOf("toolless_divisor", 4.0).forGetter(Fuel::toollessDivisor),
                Codec.doubleRange(0.01, 1000).optionalFieldOf("burn_multiplier", 1.0).forGetter(Fuel::burnMultiplier)
        ).apply(i, Fuel::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public List<String> catalystItems() {
            return List.of(FUEL_SLOT);
        }

        @Override
        public boolean pausesFarm(FarmBlockEntity farm) {
            return farm.fuelBurn() <= 0;
        }

        @Override
        public boolean outOfFuel(FarmBlockEntity farm) {
            return farm.fuelBurn() <= 0;
        }

        @Override
        public void onServerTick(FarmBlockEntity farm) {
            farm.igniteFuel(burnMultiplier);
        }

        @Override
        public void onWorkTick(FarmBlockEntity farm) {
            double rate = 1;
            for (UpgradeEffect e : farm.effects()) rate *= e.energyUseMultiplier();   // Efficiency cards
            farm.burnFuel(rate);
        }

        @Override
        public com.awesomeshot5051.easyfarms.tier.FarmTier overrideTier(FarmBlockEntity farm, com.awesomeshot5051.easyfarms.tier.FarmTier current) {
            if (farm.getLevel() == null) return current;
            var registry = farm.getLevel().registryAccess().registryOrThrow(com.awesomeshot5051.easyfarms.tier.FarmTier.REGISTRY_KEY);
            var fueled = registry.get(tier);
            if (fueled == null) return current;
            return current == null || fueled.speedDivisor() > current.speedDivisor() ? fueled : current;
        }

        @Override
        public double modifyCycleTicks(FarmBlockEntity farm, FarmRecipe r, double ticks) {
            if (!r.toolless() || toollessDivisor <= 1) return ticks;
            return (ticks - r.visualTicks()) / toollessDivisor + r.visualTicks();
        }
    }

    /**
     * The Potion Bottler card (Liquid Farm): the farm's screen gets a side screen with a slot for glass bottles, a slot for gunpowder (optional) and
     * four slots for the bottled potions. Each bottle is filled with 250 mB from a tank holding a potion; with gunpowder in its slot every bottle
     * becomes a splash potion and uses one gunpowder.
     */
    public record PotionBottler(int intervalTicks) implements UpgradeEffect {
        public static final MapCodec<PotionBottler> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.intRange(1, 1200).optionalFieldOf("interval_ticks", 10).forGetter(PotionBottler::intervalTicks)
        ).apply(i, PotionBottler::new));

        @Override
        public MapCodec<? extends UpgradeEffect> codec() {
            return CODEC;
        }

        @Override
        public void onServerTick(FarmBlockEntity farm) {
            if (farm.getLevel() != null && farm.getLevel().getGameTime() % intervalTicks == 0) farm.bottlePotion();
        }
    }

    public static final Supplier<MapCodec<VoidOverflow>> VOID_OVERFLOW = Services.PLATFORM.register(KEY, "void_overflow", () -> VoidOverflow.CODEC);
    public static final Supplier<MapCodec<Experience>> EXPERIENCE = Services.PLATFORM.register(KEY, "experience", () -> Experience.CODEC);
    public static final Supplier<MapCodec<OutputFilter>> OUTPUT_FILTER = Services.PLATFORM.register(KEY, "output_filter", () -> OutputFilter.CODEC);
    public static final Supplier<MapCodec<AutoCraft>> AUTO_CRAFT = Services.PLATFORM.register(KEY, "auto_craft", () -> AutoCraft.CODEC);
    public static final Supplier<MapCodec<AutoExport>> AUTO_EXPORT = Services.PLATFORM.register(KEY, "auto_export", () -> AutoExport.CODEC);
    public static final Supplier<MapCodec<VariantSelect>> VARIANT_SELECT = Services.PLATFORM.register(KEY, "variant_select", () -> VariantSelect.CODEC);
    public static final Supplier<MapCodec<NetworkImport>> NETWORK_IMPORT = Services.PLATFORM.register(KEY, "network_import", () -> NetworkImport.CODEC);
    public static final Supplier<MapCodec<ChunkLoader>> CHUNK_LOADER = Services.PLATFORM.register(KEY, "chunk_loader", () -> ChunkLoader.CODEC);
    public static final Supplier<MapCodec<Efficiency>> EFFICIENCY = Services.PLATFORM.register(KEY, "efficiency", () -> Efficiency.CODEC);
    public static final Supplier<MapCodec<Powered>> POWERED = Services.PLATFORM.register(KEY, "powered", () -> Powered.CODEC);
    public static final Supplier<MapCodec<Capacity>> CAPACITY = Services.PLATFORM.register(KEY, "capacity", () -> Capacity.CODEC);
    public static final Supplier<MapCodec<ConvertDrops>> CONVERT_DROPS = Services.PLATFORM.register(KEY, "convert_drops", () -> ConvertDrops.CODEC);
    public static final Supplier<MapCodec<Inscribe>> INSCRIBE = Services.PLATFORM.register(KEY, "inscribe", () -> Inscribe.CODEC);
    public static final Supplier<MapCodec<CycleTime>> CYCLE_TIME = Services.PLATFORM.register(KEY, "cycle_time", () -> CycleTime.CODEC);
    public static final Supplier<MapCodec<Smelt>> SMELT = Services.PLATFORM.register(KEY, "smelt", () -> Smelt.CODEC);
    public static final Supplier<MapCodec<NetherEnvironment>> NETHER_ENVIRONMENT = Services.PLATFORM.register(KEY, "nether_environment", () -> NetherEnvironment.CODEC);
    public static final Supplier<MapCodec<InfiniteInputs>> INFINITE_INPUTS = Services.PLATFORM.register(KEY, "infinite_inputs", () -> InfiniteInputs.CODEC);
    public static final Supplier<MapCodec<RedstoneControl>> REDSTONE_CONTROL = Services.PLATFORM.register(KEY, "redstone_control", () -> RedstoneControl.CODEC);
    public static final Supplier<MapCodec<InputLifetime>> INPUT_LIFETIME = Services.PLATFORM.register(KEY, "input_lifetime", () -> InputLifetime.CODEC);
    public static final Supplier<MapCodec<SpeedupScale>> SPEEDUP_SCALE = Services.PLATFORM.register(KEY, "speedup_scale", () -> SpeedupScale.CODEC);
    public static final Supplier<MapCodec<EnchantBonus>> ENCHANT_BONUS = Services.PLATFORM.register(KEY, "enchant_bonus", () -> EnchantBonus.CODEC);
    public static final Supplier<MapCodec<DropMultiplier>> DROP_MULTIPLIER = Services.PLATFORM.register(KEY, "drop_multiplier", () -> DropMultiplier.CODEC);

    public static final Supplier<MapCodec<RestockTool>> RESTOCK_TOOL = Services.PLATFORM.register(KEY, "tool_restock", () -> RestockTool.CODEC);
    public static final Supplier<MapCodec<FeedInputs>> FEED_INPUTS = Services.PLATFORM.register(KEY, "input_feed", () -> FeedInputs.CODEC);
    public static final Supplier<MapCodec<Fuel>> FUEL = Services.PLATFORM.register(KEY, "fuel", () -> Fuel.CODEC);
    public static final Supplier<MapCodec<PotionBottler>> POTION_BOTTLER = Services.PLATFORM.register(KEY, "potion_bottler", () -> PotionBottler.CODEC);

    public static void init() {
        // class load registers the effect types
    }
}
