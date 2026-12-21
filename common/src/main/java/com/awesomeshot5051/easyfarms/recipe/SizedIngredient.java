package com.awesomeshot5051.easyfarms.recipe;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * An ingredient plus how many of it a slot must hold (NeoForge ships this class; Fabric does not, so it lives here).
 * <p>
 * JSON, flat like NeoForge's {@code FLAT_CODEC}: the ingredient's own fields next to {@code count} (default 1):
 * <pre>{"item": "minecraft:cobblestone", "count": 64}   {"tag": "c:concretes", "count": 2}</pre>
 * Any one of several items: put them under {@code ingredients} (this replaces {@code neoforge:compound}):
 * <pre>{"ingredients": [{"item": "minecraft:emerald"}, {"item": "minecraft:enchanted_book"}], "count": 1}</pre>
 * {@code potion} (optional, with a potion item as the ingredient) only matches that potion:
 * <pre>{"item": "minecraft:potion", "potion": "minecraft:awkward"}</pre>
 */
public record SizedIngredient(Ingredient ingredient, int count, Optional<ResourceLocation> potion) {
    public SizedIngredient(Ingredient ingredient, int count) {
        this(ingredient, count, Optional.empty());
    }

    public static final Codec<SizedIngredient> FLAT_CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<SizedIngredient, T>> decode(DynamicOps<T> ops, T input) {
            T source = ops.get(input, "ingredients").result().orElse(input);
            DataResult<Ingredient> ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, source);
            if (ingredient.error().isPresent()) return DataResult.error(() -> ingredient.error().get().message());
            int count = ops.get(input, "count").result().flatMap(t -> ops.getNumberValue(t).result()).map(Number::intValue).orElse(1);
            if (count < 1) return DataResult.error(() -> "Ingredient count must be at least 1");
            Optional<ResourceLocation> potion = Optional.empty();
            var potionField = ops.get(input, "potion").result();
            if (potionField.isPresent()) {
                DataResult<ResourceLocation> id = ResourceLocation.CODEC.parse(ops, potionField.get());
                if (id.error().isPresent()) return DataResult.error(() -> id.error().get().message());
                potion = Optional.of(id.getOrThrow());
            }
            return DataResult.success(Pair.of(new SizedIngredient(ingredient.getOrThrow(), count, potion), input));
        }

        @Override
        public <T> DataResult<T> encode(SizedIngredient value, DynamicOps<T> ops, T prefix) {
            DataResult<T> encoded = Ingredient.CODEC_NONEMPTY.encodeStart(ops, value.ingredient());
            DataResult<T> withCount = encoded.flatMap(t -> ops.getMap(t).result().isPresent()
                    ? ops.mergeToMap(t, ops.createString("count"), ops.createInt(value.count()))
                    : DataResult.success(ops.mapBuilder().add("ingredients", t).add("count", ops.createInt(value.count())).build(ops.empty()).getOrThrow()));
            if (value.potion().isEmpty()) return withCount;
            return withCount.flatMap(t -> ops.mergeToMap(t, ops.createString("potion"), ops.createString(value.potion().get().toString())));
        }
    };

    public static SizedIngredient of(net.minecraft.world.level.ItemLike item, int count) {
        return new SizedIngredient(Ingredient.of(item), count);
    }

    public boolean test(ItemStack stack) {
        return ingredient.test(stack) && stack.getCount() >= count && potionMatches(stack);
    }

    private boolean potionMatches(ItemStack stack) {
        if (potion.isEmpty()) return true;
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents != null && contents.potion().map(holder -> holder.is(potion.get())).orElse(false);
    }

    /** Every matching item, each as a stack of {@code count}. */
    public ItemStack[] getItems() {
        return stacks().toArray(ItemStack[]::new);
    }

    /** Every matching item as a stack of {@code count} (holding the required potion, if there is one). */
    public Stream<ItemStack> stacks() {
        return Arrays.stream(ingredient.getItems()).map(base -> {
            ItemStack stack = base;
            if (potion.isPresent()) {
                var holder = BuiltInRegistries.POTION.getHolder(potion.get());
                if (holder.isPresent()) stack = PotionContents.createItemStack(base.getItem(), holder.get());
            }
            return stack.copyWithCount(count);
        });
    }
}
