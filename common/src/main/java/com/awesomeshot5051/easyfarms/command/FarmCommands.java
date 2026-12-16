package com.awesomeshot5051.easyfarms.command;

import com.awesomeshot5051.easyfarms.farm.FarmKind;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipe;
import com.awesomeshot5051.easyfarms.tier.FarmTier;
import com.awesomeshot5051.easyfarms.tier.FarmUpgrade;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /easyfarms}, for server owners and pack authors (permission level 2):
 * <ul>
 * <li>{@code validate}: lists datapack content that cannot work (missing items, empty tool tags, duplicate recipes...)</li>
 * <li>{@code dump tiers | cards | recipes [kind]}: lists what the loaded datapacks define</li>
 * </ul>
 */
public final class FarmCommands {
    private static final int MAX_LINES = 25;

    private FarmCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("easyfarms").requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)));
        root.then(Commands.literal("validate").executes(c -> validate(c.getSource())));
        root.then(Commands.literal("dump")
                .then(Commands.literal("tiers").executes(c -> tiers(c.getSource())))
                .then(Commands.literal("cards").executes(c -> cards(c.getSource())))
                .then(Commands.literal("recipes").executes(c -> recipes(c.getSource(), null))
                        .then(Commands.argument("kind", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, c, b) -> net.minecraft.commands.suggestions.SuggestionContext.suggest(
                                        java.util.Arrays.stream(FarmKind.values()).map(FarmKind::getSerializedName), b)))
                                .executes(c -> recipes(c.getSource(), StringArgument.getString(c, "kind"))))));
        dispatcher.register(root);
    }

    private static int validate(CommandSourceStack source) {
        List<String> problems = FarmValidator.validate(source.getServer());
        if (problems.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Easy Farms: no problems found."), false);
            return 1;
        }
        source.sendFailure(Component.literal("Easy Farms: " + problems.size() + " problem(s) found"));
        lines(source, problems);
        return problems.size();
    }

    private static int tiers(CommandSourceStack source) {
        var registry = source.getServer().registryAccess().lookupOrThrow(FarmTier.REGISTRY_KEY);
        List<String> out = new ArrayList<>();
        registry.entrySet().stream().sorted(java.util.Comparator.comparingInt(e -> e.getValue().rank())).forEach(e ->
                out.add(e.getKey().identifier() + ": rank " + e.getValue().rank() + ", speed /" + e.getValue().speedDivisor() + ", priority " + e.getValue().priority()));
        source.sendSuccess(() -> Component.literal("Farm tiers (" + out.size() + "):"), false);
        lines(source, out);
        return out.size();
    }

    private static int cards(CommandSourceStack source) {
        var registry = source.getServer().registryAccess().lookupOrThrow(FarmUpgrade.REGISTRY_KEY);
        List<String> out = new ArrayList<>();
        registry.entrySet().forEach(e -> out.add(e.getKey().identifier() + " (" + e.getValue().kinds().stream().map(FarmKind::getSerializedName).toList() + ")"));
        out.sort(String::compareTo);
        source.sendSuccess(() -> Component.literal("Upgrade cards (" + out.size() + "):"), false);
        lines(source, out);
        return out.size();
    }

    private static int recipes(CommandSourceStack source, String kind) {
        List<String> out = new ArrayList<>();
        for (RecipeHolder<?> holder : source.getServer().getRecipeManager().getRecipes()) {
            if (holder.value() instanceof FarmRecipe r && (kind == null || r.kind().getSerializedName().equals(kind))) out.add(holder.id().toString());
        }
        out.sort(String::compareTo);
        source.sendSuccess(() -> Component.literal("Farm recipes" + (kind == null ? "" : " (" + kind + ")") + ": " + out.size()), false);
        lines(source, out);
        return out.size();
    }

    private static void lines(CommandSourceStack source, List<String> lines) {
        for (int i = 0; i < Math.min(MAX_LINES, lines.size()); i++) {
            String line = lines.get(i);
            source.sendSuccess(() -> Component.literal(" - " + line), false);
        }
        if (lines.size() > MAX_LINES) source.sendSuccess(() -> Component.literal(" ... and " + (lines.size() - MAX_LINES) + " more (see latest.log)"), false);
        if (lines.size() > MAX_LINES) com.awesomeshot5051.easyfarms.EasyFarms.LOGGER.info("Easy Farms command output:\n{}", String.join("\n", lines));
    }
}
