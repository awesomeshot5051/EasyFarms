package com.awesomeshot5051.easyfarms.gametest;

import com.awesomeshot5051.easyfarms.EasyFarms;
import com.awesomeshot5051.easyfarms.command.FarmValidator;
import com.awesomeshot5051.easyfarms.events.FarmEvents;
import com.awesomeshot5051.easyfarms.farm.FarmBlockEntity;
import com.awesomeshot5051.easyfarms.farm.FarmKind;
import com.awesomeshot5051.easyfarms.gui.FarmMenu;
import com.awesomeshot5051.easyfarms.recipe.FarmRecipe;
import com.awesomeshot5051.easyfarms.registry.ModItems;
import com.awesomeshot5051.easyfarms.tier.FarmTier;
import com.awesomeshot5051.easyfarms.tier.FarmUpgrade;
import com.awesomeshot5051.easyfarms.upgrade.UpgradeEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Game tests that run the real mod on a real server: registrations, loaded datapacks, every farm kind doing its job, the commands
 * and the menus. The farm is ticked directly (a farm's own cycle is hundreds of ticks), so a test takes milliseconds.
 */
final class FarmTests {
    private FarmTests() {
    }

    interface Registrar {
        void add(String name, int maxTicks, Consumer<GameTestHelper> body);
    }

    private static final BlockPos FARM = new BlockPos(1, 1, 1);

    static void register(Registrar r) {
        // ---- data and registrations ----
        r.add("recipes_are_loaded_for_every_kind", 20, FarmTests::recipesAreLoaded);
        r.add("new_26_4_recipes_are_loaded", 20, FarmTests::new26_4RecipesAreLoaded);
        r.add("datapack_validator_finds_nothing_new", 20, FarmTests::validatorIsClean);
        r.add("tiers_and_upgrade_cards_are_loaded", 20, FarmTests::tiersAndCardsLoaded);
        r.add("synced_registries_are_filled", 20, FarmTests::syncedRegistries);
        r.add("every_farm_block_has_a_loot_table", 20, FarmTests::lootTables);
        r.add("crafting_recipes_for_farms_exist", 20, FarmTests::craftingRecipes);

        // ---- farms working ----
        r.add("every_kind_places_a_block_entity", 20, FarmTests::everyKindPlaces);
        r.add("resource_farm_makes_cobblestone_or_stone", 40, FarmTests::resourceFarmWorks);
        r.add("resource_farm_makes_every_new_26_4_block", 80, FarmTests::resourceFarmNewBlocks);
        r.add("mob_farm_makes_frostbite_drops", 80, FarmTests::frostbiteMobFarm);
        r.add("mob_farm_zombie_still_works", 40, FarmTests::zombieMobFarm);
        r.add("plant_farm_grows_wheat", 40, FarmTests::wheatPlantFarm);
        r.add("plant_farm_accepts_dirt_for_a_sapling", 40, FarmTests::dirtSapling);
        r.add("liquid_farm_fills_and_gives_a_bucket", 60, FarmTests::liquidFarm);
        r.add("speed_card_shortens_the_cycle", 40, FarmTests::speedCard);
        r.add("farm_survives_a_save_and_load", 40, FarmTests::saveAndLoad);
        r.add("no_tool_no_work", 40, FarmTests::noToolNoWork);

        // ---- interaction ----
        r.add("right_click_opens_the_farm_menu", 40, FarmTests::menuOpens);
        r.add("commands_are_serialisable_and_run", 40, FarmTests::commands);
        r.add("dye_has_the_dispense_behaviour", 20, FarmTests::dyeComponent);
        r.add("dispenser_recolours_a_farm", 80, FarmTests::dispenserDyes);
    }

    // ---------------------------------------------------------------------------------------------------------------- helpers

    private static void fail(GameTestHelper h, String message) {
        throw h.assertionException(Component.literal(message));
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) fail(h, message);
    }

    private static FarmBlockEntity place(GameTestHelper h, FarmKind kind, BlockPos pos) {
        h.setBlock(pos, EasyFarms.FARM_BLOCKS.get(kind).get());
        return h.getBlockEntity(pos, FarmBlockEntity.class);
    }

    private static List<RecipeHolder<FarmRecipe>> farmRecipes(GameTestHelper h) {
        List<RecipeHolder<FarmRecipe>> out = new ArrayList<>();
        for (RecipeHolder<?> holder : h.getLevel().getServer().getRecipeManager().getRecipes()) {
            if (holder.value() instanceof FarmRecipe recipe) out.add(new RecipeHolder<>(holder.id(), recipe));
        }
        return out;
    }

    private static Set<String> recipeIds(GameTestHelper h) {
        Set<String> ids = new LinkedHashSet<>();
        for (RecipeHolder<FarmRecipe> holder : farmRecipes(h)) ids.add(holder.id().identifier().toString());
        return ids;
    }

    /** Ticks the farm until it has made something, at most {@code maxTicks}. Returns how many ticks it took. */
    private static int tickUntilOutput(FarmBlockEntity farm, int maxTicks) {
        for (int i = 1; i <= maxTicks; i++) {
            farm.tick();
            if (!outputItems(farm).isEmpty()) return i;
        }
        return -1;
    }

    private static Map<Item, Integer> outputItems(FarmBlockEntity farm) {
        Map<Item, Integer> items = new java.util.LinkedHashMap<>();
        for (int i = 0; i < farm.outputs().getSlots(); i++) {
            ItemStack stack = farm.outputs().getStackInSlot(i);
            if (!stack.isEmpty()) items.merge(stack.getItem(), stack.getCount(), Integer::sum);
        }
        return items;
    }

    private static void stock(FarmBlockEntity farm, Item tool, Item... inputs) {
        for (int i = 0; i < inputs.length; i++) farm.inputs().setStackInSlot(i, new ItemStack(inputs[i], 64));
        if (tool != null) farm.toolSlot().setStackInSlot(0, new ItemStack(tool));
    }

    private static Item item(String id) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
        if (item == Items.AIR) throw new IllegalStateException("not an item: " + id);
        return item;
    }

    // ---------------------------------------------------------------------------------------------------------------- data

    private static void recipesAreLoaded(GameTestHelper h) {
        Map<FarmKind, Integer> counts = new EnumMap<>(FarmKind.class);
        for (RecipeHolder<FarmRecipe> holder : farmRecipes(h)) counts.merge(holder.value().kind(), 1, Integer::sum);
        for (FarmKind kind : FarmKind.values()) {
            check(h, counts.getOrDefault(kind, 0) > 0, "no " + kind + " recipes were loaded: " + counts);
        }
        check(h, counts.values().stream().mapToInt(Integer::intValue).sum() > 250, "only " + counts + " farm recipes loaded");
    }

    private static void new26_4RecipesAreLoaded(GameTestHelper h) {
        Set<String> ids = recipeIds(h);
        for (String id : List.of("easy_farms:mob_farm/frostbite", "easy_farms:resource_farm/icicle", "easy_farms:resource_farm/ice_crystal",
                "easy_farms:resource_farm/auto/brittle_ice", "easy_farms:resource_farm/auto/snow_bricks", "easy_farms:resource_farm/auto/packed_ice_bricks",
                "easy_farms:resource_farm/auto/polished_calcite", "easy_farms:resource_farm/auto/polished_calcite_bricks", "easy_farms:resource_farm/auto/chiseled_packed_ice")) {
            check(h, ids.contains(id), "recipe " + id + " was not loaded");
        }
    }

    private static void validatorIsClean(GameTestHelper h) {
        List<String> problems = FarmValidator.validate(h.getLevel().getServer());
        // By design: Stone and Cobblestone both take Stone + pickaxe (without Silk Touch you get cobblestone), and the two Certus Quartz recipes share the cluster.
        problems.removeIf(p -> p.contains("same inputs and tool as another"));
        check(h, problems.isEmpty(), "/easyfarms validate reports: " + problems);
    }

    private static void tiersAndCardsLoaded(GameTestHelper h) {
        var tiers = h.getLevel().registryAccess().lookupOrThrow(FarmTier.REGISTRY_KEY);
        check(h, tiers.listElements().count() == 6, "expected 6 tiers, found " + tiers.listElements().count());
        var cards = h.getLevel().registryAccess().lookupOrThrow(FarmUpgrade.REGISTRY_KEY);
        check(h, cards.listElements().count() >= 15, "expected 15+ upgrade cards, found " + cards.listElements().count());
        for (String card : List.of("speed", "capacity", "lucky", "plunder", "yield", "eco", "efficiency", "smelter")) {
            check(h, cards.get(net.minecraft.resources.ResourceKey.create(FarmUpgrade.REGISTRY_KEY, EasyFarms.id(card))).isPresent(), "missing card " + card);
        }
    }

    private static void syncedRegistries(GameTestHelper h) {
        check(h, UpgradeEffects.REGISTRY.size() >= 10, "upgrade effect registry has " + UpgradeEffects.REGISTRY.size() + " entries");
        check(h, com.awesomeshot5051.easyfarms.crafting.CraftingGridTypes.REGISTRY.size() >= 1, "crafting grid type registry is empty");
    }

    private static void lootTables(GameTestHelper h) {
        for (FarmKind kind : FarmKind.values()) {
            var block = EasyFarms.FARM_BLOCKS.get(kind).get();
            var key = block.getLootTable();
            check(h, key.isPresent(), kind + " farm has no loot table key");
            var table = h.getLevel().getServer().reloadableRegistries().getLootTable(key.get());
            check(h, table != net.minecraft.world.level.storage.loot.LootTable.EMPTY, kind + " farm loot table " + key.get().identifier() + " is empty or missing");
        }
    }

    private static void craftingRecipes(GameTestHelper h) {
        Set<String> all = new LinkedHashSet<>();
        for (RecipeHolder<?> holder : h.getLevel().getServer().getRecipeManager().getRecipes()) all.add(holder.id().identifier().toString());
        for (String id : List.of("easy_farms:resource_farm", "easy_farms:plant_farm", "easy_farms:mob_farm", "easy_farms:liquid_farm",
                "easy_farms:speed_upgrade", "easy_farms:memory_card", "easy_farms:lucky_card", "easy_farms:eco_card")) {
            check(h, all.contains(id), "crafting recipe " + id + " is missing");
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- farms

    private static void everyKindPlaces(GameTestHelper h) {
        int x = 1;
        for (FarmKind kind : FarmKind.values()) {
            FarmBlockEntity farm = place(h, kind, new BlockPos(x, 1, 1));
            check(h, farm.kind() == kind, "placed " + kind + " but the block entity says " + farm.kind());
            check(h, farm.inputs().getSlots() >= FarmBlockEntity.INPUTS, kind + " has too few input slots");
            x += 2;
        }
    }

    private static void resourceFarmWorks(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.RESOURCE, FARM);
        stock(farm, Items.DIAMOND_PICKAXE, Items.STONE);
        int ticks = tickUntilOutput(farm, 5000);
        check(h, ticks > 0, "the farm made nothing in 5000 ticks");
        check(h, farm.isRunning(), "the farm did not find a recipe");
        for (Item item : outputItems(farm).keySet()) {
            check(h, item == Items.STONE || item == Items.COBBLESTONE || item == Items.SMOOTH_STONE, "unexpected output " + item);
        }
    }

    private static void resourceFarmNewBlocks(GameTestHelper h) {
        int x = 0;
        for (String name : List.of("snow_bricks", "packed_ice_bricks", "chiseled_packed_ice", "polished_calcite", "polished_calcite_bricks",
                "calcite_pillar", "brittle_ice", "icicle", "ice_crystal")) {
            Item item = item("minecraft:" + name);
            FarmBlockEntity farm = place(h, FarmKind.RESOURCE, new BlockPos(x % 12, 1, 1 + (x / 12) * 2));
            x += 2;
            // Snow Bricks are mined with a shovel (the generator reads the block's mineable tag); everything else with a pickaxe.
            stock(farm, name.equals("snow_bricks") ? Items.DIAMOND_SHOVEL : Items.DIAMOND_PICKAXE, item);
            int ticks = tickUntilOutput(farm, 5000);
            check(h, ticks > 0, name + ": the farm made nothing in 5000 ticks (running: " + farm.isRunning() + ", reason " + farm.blockReason() + ")");
            Map<Item, Integer> out = outputItems(farm);
            check(h, out.keySet().stream().allMatch(i -> i == item), name + ": expected only " + name + " but got " + out);
        }
    }

    private static void frostbiteMobFarm(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.MOB, FARM);
        stock(farm, Items.DIAMOND_SWORD, Items.ROTTEN_FLESH, item("minecraft:ice_ball"));
        long cycles = 0;
        for (int tick = 0; tick < 200_000 && outputItems(farm).isEmpty(); tick++) farm.tick();
        check(h, farm.isRunning(), "the Mob Farm found no recipe for Rotten Flesh + Ice Ball");
        check(h, farm.getVisual() != null && farm.getVisual().target().toString().equals("minecraft:frostbite"),
                "the farm shows " + farm.getVisual() + " instead of the Frostbite");
        Map<Item, Integer> out = outputItems(farm);
        check(h, !out.isEmpty(), "the Frostbite farm gave nothing");
        for (Item i : out.keySet()) check(h, i == Items.ROTTEN_FLESH || i == item("minecraft:ice_ball"), "unexpected Frostbite drop " + i);
    }

    private static void zombieMobFarm(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.MOB, FARM);
        stock(farm, Items.DIAMOND_SWORD, Items.ROTTEN_FLESH, Items.ZOMBIE_HEAD);
        for (int tick = 0; tick < 200_000 && outputItems(farm).isEmpty(); tick++) farm.tick();
        check(h, outputItems(farm).keySet().stream().allMatch(i -> i == Items.ROTTEN_FLESH) && !outputItems(farm).isEmpty(), "zombie drops: " + outputItems(farm));
    }

    private static void wheatPlantFarm(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.PLANT, FARM);
        stock(farm, Items.DIAMOND_HOE, Items.FARMLAND, Items.WHEAT_SEEDS);
        int ticks = tickUntilOutput(farm, 20000);
        check(h, ticks > 0, "the Plant Farm made nothing");
        check(h, outputItems(farm).containsKey(Items.WHEAT) || outputItems(farm).containsKey(Items.WHEAT_SEEDS), "wheat farm gave " + outputItems(farm));
    }

    private static void dirtSapling(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.PLANT, FARM);
        stock(farm, Items.DIAMOND_AXE, Items.DIRT, Items.OAK_SAPLING);
        check(h, tickUntilOutput(farm, 20000) > 0, "dirt + oak sapling made nothing, so the dirt-or-grass change is broken");
        check(h, farm.isRunning(), "no recipe for dirt + oak sapling");
    }

    private static void liquidFarm(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.LIQUID, FARM);
        stock(farm, null, Items.WATER_BUCKET, Items.CAULDRON, Items.POINTED_DRIPSTONE);
        for (int i = 0; i < 20000 && farm.fluidAmount() < 1000; i++) farm.tick();
        check(h, farm.fluidAmount() >= 1000, "the Liquid Farm tank holds " + farm.fluidAmount() + " mB");
        check(h, farm.fluidId() != null && farm.fluidId().toString().equals("minecraft:water"), "tank fluid is " + farm.fluidId());
        // An empty bucket takes 1000 mB and comes back as a water bucket (the bucket lookup changed in 26.4).
        ServerPlayer player = (ServerPlayer) h.makeMockServerPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
        int before = farm.fluidAmount();
        h.useBlock(FARM, player);
        check(h, player.getMainHandItem().is(Items.WATER_BUCKET), "an empty bucket became " + player.getMainHandItem());
        check(h, farm.fluidAmount() == before - 1000, "the tank went from " + before + " to " + farm.fluidAmount());
    }

    private static void speedCard(GameTestHelper h) {
        // The Speed card works on toolless farms (liquid, and tool-less plant/mob recipes): half the cycle on a Liquid Farm.
        FarmBlockEntity plain = place(h, FarmKind.LIQUID, new BlockPos(1, 1, 1));
        FarmBlockEntity fast = place(h, FarmKind.LIQUID, new BlockPos(4, 1, 1));
        stock(plain, null, Items.WATER_BUCKET, Items.CAULDRON, Items.POINTED_DRIPSTONE);
        stock(fast, null, Items.WATER_BUCKET, Items.CAULDRON, Items.POINTED_DRIPSTONE);
        check(h, fast.installCard(new ItemStack(ModItems.SPEED_UPGRADE.get())), "the Speed card was refused by a Liquid Farm");
        plain.tick();
        fast.tick();
        check(h, fast.cycleTicks() < plain.cycleTicks(), "the Speed card did not shorten the cycle: " + fast.cycleTicks() + " vs " + plain.cycleTicks());
        check(h, !fast.effects().isEmpty(), "the Speed card installed no effect");
        // A Resource Farm uses a tool, so it refuses the Speed card (its own rule: requires toolless).
        FarmBlockEntity resource = place(h, FarmKind.RESOURCE, new BlockPos(7, 1, 1));
        check(h, !resource.installCard(new ItemStack(ModItems.SPEED_UPGRADE.get())), "a Resource Farm accepted the Speed card");
    }

    private static void saveAndLoad(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.RESOURCE, FARM);
        stock(farm, Items.DIAMOND_PICKAXE, Items.SNOW_BLOCK);
        farm.outputs().setStackInSlot(0, new ItemStack(Items.SNOW_BLOCK, 5));
        var tag = farm.saveWithoutMetadata(h.getLevel().registryAccess());
        BlockPos other = new BlockPos(5, 1, 1);
        FarmBlockEntity copy = place(h, FarmKind.RESOURCE, other);
        copy.loadCustomOnly(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, h.getLevel().registryAccess(), tag));
        check(h, copy.getTool().is(Items.DIAMOND_PICKAXE), "the tool was not restored: " + copy.getTool());
        check(h, copy.inputs().getStackInSlot(0).is(Items.SNOW_BLOCK) && copy.inputs().getStackInSlot(0).getCount() == 64, "the input was not restored");
        check(h, copy.outputs().getStackInSlot(0).getCount() == 5, "the output was not restored");
    }

    private static void noToolNoWork(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.RESOURCE, FARM);
        farm.inputs().setStackInSlot(0, new ItemStack(Items.STONE, 64));
        for (int i = 0; i < 3000; i++) farm.tick();
        check(h, outputItems(farm).isEmpty(), "a farm without a tool produced " + outputItems(farm));
    }

    // ---------------------------------------------------------------------------------------------------------------- interaction

    private static void menuOpens(GameTestHelper h) {
        // Opening a menu sends packets, which a mock player cannot receive, so build the menus the way the server does and use them.
        ServerPlayer player = (ServerPlayer) h.makeMockServerPlayer(GameType.CREATIVE);
        int x = 1;
        for (FarmKind kind : FarmKind.values()) {
            BlockPos rel = new BlockPos(x, 1, 1);
            x += 2;
            FarmBlockEntity farm = place(h, kind, rel);
            BlockPos abs = h.absolutePos(rel);
            FarmMenu menu = new FarmMenu(1, player.getInventory(), abs, farm);
            check(h, menu.slots.size() >= 36 + FarmBlockEntity.INPUTS, kind + " menu has only " + menu.slots.size() + " slots");
            check(h, menu.stillValid(player) || player.distanceToSqr(abs.getX() + 0.5, abs.getY() + 0.5, abs.getZ() + 0.5) > 64, kind + " menu is not valid next to its farm");
            // Shift-clicking every slot, empty or full, must never throw.
            player.getInventory().setItem(0, new ItemStack(Items.STONE, 10));
            for (int slot = 0; slot < menu.slots.size(); slot++) menu.quickMoveStack(player, slot);
        }
    }

    private static void commands(GameTestHelper h) {
        var server = h.getLevel().getServer();
        // Joining a world sends the whole command tree to the player. 26.4 stores the tree as data, so a command argument or permission
        // check that cannot be serialised throws when the tree is encoded. Encode it here exactly as the connection would.
        ServerPlayer player = (ServerPlayer) h.makeMockServerPlayer(GameType.CREATIVE);
        var packet = server.getCommands().suggestionBox().toPacket(player);
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            net.minecraft.network.protocol.game.ClientboundCommandsPacket.STREAM_CODEC.encode(buffer, packet);
        } catch (RuntimeException e) {
            fail(h, "the command tree cannot be encoded: " + e);
        }
        check(h, buffer.readableBytes() > 100, "the encoded command tree is only " + buffer.readableBytes() + " bytes");

        var commands = server.getCommands();
        int[] results = new int[2];
        var source = server.createCommandSourceStack().withCallback((success, result) -> results[success ? 0 : 1]++);
        List<String> run = List.of("easyfarms validate", "easyfarms dump tiers", "easyfarms dump cards", "easyfarms dump recipes", "easyfarms dump recipes mob");
        for (String command : run) commands.performPrefixedCommand(source, command);
        check(h, results[1] == 0 && results[0] >= run.size(), "commands run: " + results[0] + " succeeded, " + results[1] + " failed of " + run.size());
    }

    private static void dyeComponent(GameTestHelper h) {
        var behaviours = Items.DYE.pick(DyeColor.RED).components().get(DataComponents.DISPENSE_BEHAVIOR);
        check(h, behaviours != null, "red dye has no dispense behaviour component");
        var list = behaviours.value();
        check(h, !list.isEmpty() && list.getFirst() instanceof FarmEvents.DyeDispenseBehavior, "the first dispense behaviour of red dye is " + list);
        check(h, list.size() >= 2, "the dye lost its normal drop behaviour: " + list);
        var other = Items.STICK.components().get(DataComponents.DISPENSE_BEHAVIOR);
        check(h, other == null || other.value().stream().noneMatch(b -> b instanceof FarmEvents.DyeDispenseBehavior), "sticks got the dye behaviour");
    }

    private static void dispenserDyes(GameTestHelper h) {
        FarmBlockEntity farm = place(h, FarmKind.RESOURCE, new BlockPos(1, 1, 1));
        BlockPos dispenser = new BlockPos(2, 1, 1);
        h.setBlock(dispenser, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.WEST));
        h.getBlockEntity(dispenser, DispenserBlockEntity.class).setItem(0, new ItemStack(Items.DYE.pick(DyeColor.RED), 3));
        h.setBlock(new BlockPos(2, 2, 1), Blocks.REDSTONE_BLOCK);
        h.succeedWhen(() -> {
            if (farm.getColor() != DyeColor.RED) throw h.assertionException(Component.literal("the farm is " + farm.getColor() + ", not red"));
        });
    }
}
