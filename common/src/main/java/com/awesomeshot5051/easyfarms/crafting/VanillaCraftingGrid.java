package com.awesomeshot5051.easyfarms.crafting;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Crafting-table recipes. Each recipe's own ingredient layout ({@link PlacementInfo}) says what goes where, so nothing is
 * searched by brute force; the real {@code matches} / {@code assemble} then confirm the result, which keeps recipes with
 * extra conditions honest. Recipes that cannot be placed (special recipes such as map cloning) are skipped.
 */
public final class VanillaCraftingGrid implements CraftingGridType {
    @Override
    public Optional<Crafted> craft(ServerLevel level, CraftingGrid grid, ItemStack target, List<ItemStack> available, int maxCrafts) {
        int[] counts = new int[available.size()];
        for (int i = 0; i < counts.length; i++) counts[i] = available.get(i).getCount();
        for (CraftingRecipe recipe : recipes(level, grid)) {
            int[] work = counts.clone();
            Attempt first = place(level, recipe, grid, available, work);
            if (first == null || !first.makes(target)) continue;
            // Found the recipe: run it again for as long as the items last.
            List<ItemStack> results = new ArrayList<>(), consumed = new ArrayList<>();
            int crafts = 0;
            for (Attempt a = first; a != null && crafts < maxCrafts; ) {
                crafts++;
                for (ItemStack used : a.used()) merge(consumed, used);
                merge(results, a.result());
                for (ItemStack rest : a.remainders()) merge(results, rest);
                a = place(level, recipe, grid, available, work);
                if (a != null && !a.makes(target)) a = null;
            }
            return Optional.of(new Crafted(results, consumed, crafts));
        }
        return Optional.empty();
    }

    @Override
    public boolean canCraft(ServerLevel level, CraftingGrid grid, ItemStack target) {
        for (CraftingRecipe recipe : recipes(level, grid)) {
            // Pretend the farm holds plenty of the first item each ingredient accepts.
            List<ItemStack> pretend = new ArrayList<>();
            PlacementInfo info = recipe.placementInfo();
            if (info.isImpossibleToPlace()) continue;
            for (Ingredient ingredient : info.ingredients()) {
                ingredient.items().findFirst().ifPresent(item -> pretend.add(new ItemStack(item, 64)));
            }
            if (pretend.size() < info.ingredients().size()) continue;
            int[] counts = new int[pretend.size()];
            java.util.Arrays.fill(counts, 64);
            Attempt attempt = place(level, recipe, grid, pretend, counts);
            if (attempt != null && attempt.makes(target)) return true;
        }
        return false;
    }

    /** The crafting recipes per recipe type, kept until the recipe manager changes (a datapack reload makes a new one). */
    private static final java.util.Map<RecipeType<?>, List<CraftingRecipe>> RECIPE_CACHE = new java.util.HashMap<>();
    private static java.lang.ref.WeakReference<Object> cacheFor = new java.lang.ref.WeakReference<>(null);

    /** The crafting recipes this grid reads, in the order the game lists them. */
    private static synchronized List<CraftingRecipe> recipes(ServerLevel level, CraftingGrid grid) {
        RecipeType<?> type = grid.recipeType().map(BuiltInRegistries.RECIPE_TYPE::getValue).orElse(RecipeType.CRAFTING);
        if (type == null) return List.of();
        Object manager = level.recipeAccess();
        if (cacheFor.get() != manager) {
            RECIPE_CACHE.clear();
            cacheFor = new java.lang.ref.WeakReference<>(manager);
        }
        return RECIPE_CACHE.computeIfAbsent(type, t -> {
            List<CraftingRecipe> list = new ArrayList<>();
            for (RecipeHolder<?> holder : level.recipeAccess().getRecipes()) {
                if (holder.value().getType() == t && holder.value() instanceof CraftingRecipe recipe) list.add(recipe);
            }
            return List.copyOf(list);
        });
    }

    /**
     * Fills the recipe from {@code available} (spending {@code counts}) and checks it. Returns null if the grid is too small,
     * the items do not cover the ingredients, or the recipe does not accept the arrangement. {@code counts} only changes on success.
     */
    private static Attempt place(ServerLevel level, CraftingRecipe recipe, CraftingGrid grid, List<ItemStack> available, int[] counts) {
        PlacementInfo info = recipe.placementInfo();
        if (info.isImpossibleToPlace()) return null;
        List<Ingredient> ingredients = info.ingredients();
        boolean shaped = recipe instanceof ShapedRecipe;
        int width = grid.width(), height = grid.height();
        if (shaped) {
            ShapedRecipe s = (ShapedRecipe) recipe;
            if (s.getWidth() > width || s.getHeight() > height) return null;
            width = s.getWidth();
            height = s.getHeight();
        } else if (ingredients.size() > width * height) {
            return null;
        }

        // Ingredients that few items fit go first, so a broad ingredient (any planks) does not steal their items.
        int[] work = counts.clone();
        List<Integer> order = new ArrayList<>();
        int[] candidates = new int[ingredients.size()];
        for (int k = 0; k < ingredients.size(); k++) {
            order.add(k);
            for (int i = 0; i < available.size(); i++) if (work[i] > 0 && ingredients.get(k).test(available.get(i))) candidates[k]++;
        }
        order.sort(Comparator.comparingInt(k -> candidates[k]));
        int[] chosen = new int[ingredients.size()];
        for (int k : order) {
            int pick = -1;
            for (int i = 0; i < available.size() && pick < 0; i++) {
                if (work[i] > 0 && ingredients.get(k).test(available.get(i))) pick = i;
            }
            if (pick < 0) return null;
            work[pick]--;
            chosen[k] = pick;
        }

        List<ItemStack> items = new ArrayList<>(Collections.nCopies(width * height, ItemStack.EMPTY));
        List<ItemStack> used = new ArrayList<>();
        if (shaped) {
            IntList slots = info.slotsToIngredientIndex();
            for (int slot = 0; slot < slots.size() && slot < items.size(); slot++) {
                int k = slots.getInt(slot);
                if (k >= 0) items.set(slot, available.get(chosen[k]).copyWithCount(1));
            }
        } else {
            for (int k = 0; k < ingredients.size(); k++) items.set(k, available.get(chosen[k]).copyWithCount(1));
        }
        for (ItemStack item : items) if (!item.isEmpty()) used.add(item);

        CraftingInput input = CraftingInput.of(width, height, items);
        if (!recipe.matches(input, level)) return null;
        ItemStack result = recipe.assemble(input);
        if (result.isEmpty()) return null;
        NonNullList<ItemStack> remainders = recipe.getRemainingItems(input);
        System.arraycopy(work, 0, counts, 0, counts.length);
        List<ItemStack> kept = new ArrayList<>();
        for (ItemStack rest : remainders) if (!rest.isEmpty()) kept.add(rest);
        return new Attempt(used, result, kept);
    }

    private record Attempt(List<ItemStack> used, ItemStack result, List<ItemStack> remainders) {
        boolean makes(ItemStack target) {
            return result.is(target.getItem());
        }
    }

    /** Adds a stack to a list, joining an equal stack that is already there. */
    static void merge(List<ItemStack> list, ItemStack stack) {
        if (stack.isEmpty()) return;
        for (ItemStack existing : list) {
            if (ItemStack.isSameItemSameComponents(existing, stack)) {
                existing.grow(stack.getCount());
                return;
            }
        }
        list.add(stack.copy());
    }
}
