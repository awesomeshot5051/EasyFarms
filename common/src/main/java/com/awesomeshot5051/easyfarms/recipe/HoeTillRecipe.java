package com.awesomeshot5051.easyfarms.recipe;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/** A hoe and a dirt (or grass) block make farmland, the soil crop farms need. The hoe survives but loses 1 durability. */
public class HoeTillRecipe extends CustomRecipe {
    /**
     * A plain shapeless recipe that looks like this one, only for recipe viewers (a custom recipe has no ingredients to show):
     * any hoe and a dirt or grass block make farmland.
     */
    public static net.minecraft.world.item.crafting.ShapelessRecipe displayRecipe() {
        java.util.List<net.minecraft.world.item.crafting.Ingredient> ingredients = java.util.List.of(
                net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.getOrThrow(net.minecraft.tags.ItemTags.HOES)),
                net.minecraft.world.item.crafting.Ingredient.of(Items.DIRT, Items.GRASS_BLOCK));
        return new net.minecraft.world.item.crafting.ShapelessRecipe(new net.minecraft.world.item.crafting.Recipe.CommonInfo(false),
                new net.minecraft.world.item.crafting.CraftingRecipe.CraftingBookInfo(net.minecraft.world.item.crafting.CraftingBookCategory.MISC, ""),
                new net.minecraft.world.item.ItemStackTemplate(Items.FARMLAND), ingredients);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        int hoes = 0, grass = 0, other = 0;
        for (ItemStack stack : input.items()) {
            if (stack.isEmpty()) continue;
            if (stack.is(net.minecraft.tags.ItemTags.HOES) && stack.isDamageableItem()) hoes++;
            else if (stack.is(Items.DIRT) || stack.is(Items.GRASS_BLOCK)) grass++;
            else other++;
        }
        return hoes == 1 && grass == 1 && other == 0;
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        return new ItemStack(Items.FARMLAND);
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.is(net.minecraft.tags.ItemTags.HOES) && stack.isDamageableItem()) {
                ItemStack worn = stack.copy();
                worn.setDamageValue(worn.getDamageValue() + 1);
                remaining.set(i, worn.getDamageValue() >= worn.getMaxDamage() ? ItemStack.EMPTY : worn);
            }
        }
        return remaining;
    }

    @Override
    public RecipeSerializer<HoeTillRecipe> getSerializer() {
        return ModRecipes.HOE_TILL.get();
    }
}
