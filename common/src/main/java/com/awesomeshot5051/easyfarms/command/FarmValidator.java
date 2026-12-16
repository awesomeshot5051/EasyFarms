package com.awesomeshot5051.easyfarms.command;

import com.awesomeshot5051.easyfarms.EasyFarms;
import com.awesomeshot5051.easyfarms.farm.DropEntry;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipe;
import com.awesomeshot5051.easyfarms.recipe.SizedIngredient;
import com.awesomeshot5051.easyfarms.tier.FarmTier;
import com.awesomeshot5051.easyfarms.tier.FarmUpgrade;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lints the datapack content a pack author writes (farm recipes, upgrades, tiers) and lists everything that cannot work: items that do
 * not exist, empty tool tags, recipes with no output, and so on. Run by {@code /easyfarms validate} and logged once per datapack reload.
 */
public final class FarmValidator {
    private FarmValidator() {
    }

    public static List<String> validate(MinecraftServer server) {
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            if (!(holder.value() instanceof FarmRecipe recipe)) continue;
            String where = "recipe " + holder.id();
            for (SizedIngredient input : recipe.inputs()) {
                if (input.ingredient().items().findAny().isEmpty()) problems.add(where + ": an input matches no item");
            }
            recipe.tool().ifPresent(tag -> {
                if (!BuiltInRegistries.ITEM.getTagOrEmpty(tag).iterator().hasNext()) problems.add(where + ": tool tag #" + tag.location() + " is empty or missing");
            });
            if (recipe.drops().isEmpty() && recipe.fluid().isEmpty() && recipe.inscriber().isEmpty()) problems.add(where + ": has no drops and no fluid output");
            for (DropEntry drop : recipe.drops()) checkDrop(problems, where, drop);
            recipe.inscriber().ifPresent(i -> i.drops().forEach(d -> checkDrop(problems, where + " (inscriber)", d)));
            boolean virtualFluid = recipe.visual().type().equals("fluid")
                    && com.awesomeshot5051.easyfarms.tier.FluidContainer.of(server.registryAccess(), recipe.visual().target()) != null;
            if (!virtualFluid && !BuiltInRegistries.ITEM.containsKey(recipe.visual().target()) && !BuiltInRegistries.BLOCK.containsKey(recipe.visual().target())
                    && !BuiltInRegistries.FLUID.containsKey(recipe.visual().target())
                    && !BuiltInRegistries.ENTITY_TYPE.containsKey(recipe.visual().target())) {
                problems.add(where + ": visual target " + recipe.visual().target() + " is not an item, block or entity");
            }
            // two recipes for the same inputs and tool: only the first one found is ever used
            StringBuilder key = new StringBuilder(recipe.kind().id()).append('|').append(recipe.tool().map(t -> t.location().toString()).orElse("-"));
            for (SizedIngredient input : recipe.inputs()) {
                key.append('|');
                input.ingredient().items().forEach(h -> key.append(BuiltInRegistries.ITEM.getKey(h.value())).append(','));
            }
            if (!seen.add(key.toString())) problems.add(where + ": same inputs and tool as another " + recipe.kind().id() + " recipe");
        }
        var upgrades = server.registryAccess().lookupOrThrow(FarmUpgrade.REGISTRY_KEY);
        for (var entry : upgrades.entrySet()) {
            FarmUpgrade upgrade = entry.getValue();
            String where = "upgrade " + entry.getKey().identifier();
            if (upgrade.kinds().isEmpty()) problems.add(where + ": lists no farm kinds");
            if (upgrade.effects().isEmpty()) problems.add(where + ": has no effects");
        }
        var tiers = server.registryAccess().lookupOrThrow(FarmTier.REGISTRY_KEY);
        for (var entry : tiers.entrySet()) {
            if (entry.getValue().tool().isEmpty()) problems.add("tier " + entry.getKey().identifier() + ": its tool ingredient matches no item");
        }
        return problems;
    }

    private static void checkDrop(List<String> problems, String where, DropEntry drop) {
        if (drop.lootTable().isPresent()) return;
        check(problems, where, "drop", drop.item());
        drop.silkItem().ifPresent(id -> check(problems, where, "silk_item", id));
        drop.smeltItem().ifPresent(id -> check(problems, where, "smelt_item", id));
        drop.fireItem().ifPresent(id -> check(problems, where, "fire_item", id));
        if (drop.max() < drop.min()) problems.add(where + ": drop " + drop.item() + " has max below min");
    }

    private static void check(List<String> problems, String where, String field, Identifier id) {
        // Items of a mod that is not installed (the Inscriber's AE2 prints...) are optional content, not a problem.
        if (!id.getNamespace().equals("minecraft") && !com.awesomeshot5051.easyfarms.platform.Services.PLATFORM.isModLoaded(id.getNamespace())) return;
        if (!BuiltInRegistries.ITEM.containsKey(id)) problems.add(where + ": " + field + " " + id + " is not an item");
    }

    /** Logs the problems (all of them) so a pack author sees them in latest.log after a reload. */
    public static void logReport(MinecraftServer server) {
        try {
            List<String> problems = validate(server);
            if (problems.isEmpty()) return;
            EasyFarms.LOGGER.warn("Easy Farms found {} datapack problem(s) (run /easyfarms validate to list them in game):", problems.size());
            problems.forEach(p -> EasyFarms.LOGGER.warn("  {}", p));
        } catch (RuntimeException e) {
            EasyFarms.LOGGER.warn("Could not validate the Easy Farms datapack content", e);
        }
    }
}
