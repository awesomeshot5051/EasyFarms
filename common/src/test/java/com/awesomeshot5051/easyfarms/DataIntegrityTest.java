package com.awesomeshot5051.easyfarms;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every data and asset file the mod ships: it parses, and what it points at exists in this Minecraft version. */
class DataIntegrityTest {
    @BeforeAll
    static void boot() {
        TestSupport.boot();
    }

    private static String rel(Path p) {
        return TestSupport.ROOT.relativize(p).toString();
    }

    private static void assertNoProblems(String what, List<String> problems) {
        assertTrue(problems.isEmpty(), what + ":\n  " + String.join("\n  ", problems));
    }

    // ---- files parse ----

    @Test
    void everyJsonFileParses() {
        List<String> problems = new ArrayList<>();
        int count = 0;
        for (String root : List.of("data", "assets")) {
            for (Path f : TestSupport.files(root, ".json")) {
                count++;
                try {
                    TestSupport.json(f);
                } catch (RuntimeException e) {
                    problems.add(e.getMessage());
                }
            }
        }
        assertTrue(count > 300, "expected hundreds of JSON files, found " + count);
        assertNoProblems("JSON files that do not parse", problems);
    }

    @Test
    void loaderMetadataFilesParse() {
        TestSupport.object(TestSupport.ROOT.resolve("fabric/src/main/resources/fabric.mod.json"));
        assertTrue(java.nio.file.Files.isRegularFile(TestSupport.ROOT.resolve("neoforge/src/main/resources/META-INF/neoforge.mods.toml")));
    }

    // ---- farm recipes ----

    private static final Map<String, String> KIND_FOLDERS = Map.of(
            "resource_farm", "easy_farms:resource_farm", "plant_farm", "easy_farms:plant_farm",
            "mob_farm", "easy_farms:mob_farm", "liquid_farm", "easy_farms:liquid_farm");

    private static List<Path> farmRecipes() {
        List<Path> out = new ArrayList<>();
        for (String folder : KIND_FOLDERS.keySet()) out.addAll(TestSupport.files("data/easy_farms/recipe/" + folder, ".json"));
        return out;
    }

    @Test
    void thereAreFarmRecipesOfEveryKind() {
        for (String folder : KIND_FOLDERS.keySet()) {
            assertFalse(TestSupport.files("data/easy_farms/recipe/" + folder, ".json").isEmpty(), "no recipes for " + folder);
        }
        assertTrue(farmRecipes().size() > 250, "found only " + farmRecipes().size() + " farm recipes");
    }

    @Test
    void recipeTypeMatchesItsFolder() {
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            String folder = f.toString().contains("/recipe/resource_farm/") ? "resource_farm" : f.toString().contains("/recipe/plant_farm/") ? "plant_farm"
                    : f.toString().contains("/recipe/mob_farm/") ? "mob_farm" : "liquid_farm";
            JsonObject o = TestSupport.object(f);
            if (!o.has("type") || !o.get("type").getAsString().equals(KIND_FOLDERS.get(folder))) {
                problems.add(rel(f) + ": type is " + o.get("type") + ", expected " + KIND_FOLDERS.get(folder));
            }
        }
        assertNoProblems("recipes in the wrong folder", problems);
    }

    @Test
    void recipesHaveInputsVisualAndOutputs() {
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            JsonObject o = TestSupport.object(f);
            String name = rel(f);
            if (!o.has("inputs") || !o.get("inputs").isJsonArray() || o.getAsJsonArray("inputs").isEmpty() || o.getAsJsonArray("inputs").size() > 3) {
                problems.add(name + ": needs 1 to 3 inputs");
            } else {
                for (JsonElement in : o.getAsJsonArray("inputs")) {
                    JsonObject input = in.getAsJsonObject();
                    if (!input.has("ingredient")) problems.add(name + ": an input has no ingredient");
                    if (input.has("count") && input.get("count").getAsInt() < 1) problems.add(name + ": an input count is below 1");
                }
            }
            if (!o.has("visual") || !o.getAsJsonObject("visual").has("type") || !o.getAsJsonObject("visual").has("target")) problems.add(name + ": visual needs type and target");
            if (!o.has("base_ticks") || o.get("base_ticks").getAsInt() < 1) problems.add(name + ": base_ticks must be positive");
            boolean hasDrops = o.has("drops") && !o.getAsJsonArray("drops").isEmpty();
            if (!hasDrops && !o.has("fluid") && !o.has("inscriber")) problems.add(name + ": no drops and no fluid output");
        }
        assertNoProblems("malformed farm recipes", problems);
    }

    @Test
    void dropsParseWithTheModsOwnCodec() {
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            JsonObject o = TestSupport.object(f);
            if (!o.has("drops")) continue;
            for (JsonElement drop : o.getAsJsonArray("drops")) {
                var result = com.awesomeshot5051.easyfarms.farm.DropEntry.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, drop);
                if (result.error().isPresent()) problems.add(rel(f) + ": " + result.error().get().message());
            }
        }
        assertNoProblems("drops the mod cannot read", problems);
    }

    @Test
    void visualsParseWithTheModsOwnCodec() {
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            var result = com.awesomeshot5051.easyfarms.recipe.FarmRecipe.Visual.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, TestSupport.object(f).get("visual"));
            if (result.error().isPresent()) problems.add(rel(f) + ": " + result.error().get().message());
        }
        assertNoProblems("visuals the mod cannot read", problems);
    }

    private static boolean existsItem(String id) {
        return BuiltInRegistries.ITEM.containsKey(Identifier.parse(id));
    }

    /** Only vanilla ids can be checked here; other mods' items are optional content. */
    private static boolean isVanilla(String id) {
        return !id.contains(":") || id.startsWith("minecraft:");
    }

    private static void ingredientIds(JsonElement ingredient, List<String> out) {
        if (ingredient.isJsonPrimitive()) out.add(ingredient.getAsString());
        else if (ingredient.isJsonArray()) ingredient.getAsJsonArray().forEach(e -> ingredientIds(e, out));
        else if (ingredient.isJsonObject() && ingredient.getAsJsonObject().has("item")) out.add(ingredient.getAsJsonObject().get("item").getAsString());
    }

    @Test
    void vanillaItemsInRecipesExist() {
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            JsonObject o = TestSupport.object(f);
            List<String> ids = new ArrayList<>();
            for (JsonElement in : o.getAsJsonArray("inputs")) ingredientIds(in.getAsJsonObject().get("ingredient"), ids);
            for (String id : ids) {
                if (id.startsWith("#")) {
                    String tag = id.substring(1);
                    if (isVanilla(tag) && !TestSupport.resourceExists("data/" + Identifier.parse(tag).getNamespace() + "/tags/item/" + Identifier.parse(tag).getPath() + ".json")
                            && !TestSupport.resourceExists("data/minecraft/tags/item/" + Identifier.parse(tag).getPath() + ".json")) {
                        problems.add(rel(f) + ": item tag " + id + " has no tag file");
                    }
                } else if (isVanilla(id) && !existsItem(id)) problems.add(rel(f) + ": input " + id + " is not an item");
            }
            if (o.has("drops")) {
                for (JsonElement d : o.getAsJsonArray("drops")) {
                    JsonObject drop = d.getAsJsonObject();
                    for (String key : List.of("item", "silk_item", "smelt_item", "fire_item")) {
                        if (drop.has(key) && isVanilla(drop.get(key).getAsString()) && !existsItem(drop.get(key).getAsString())) {
                            problems.add(rel(f) + ": " + key + " " + drop.get(key).getAsString() + " is not an item");
                        }
                    }
                }
            }
        }
        assertNoProblems("recipes naming items that do not exist in this Minecraft version", problems);
    }

    @Test
    void visualTargetsExist() {
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            JsonObject v = TestSupport.object(f).getAsJsonObject("visual");
            String type = v.get("type").getAsString();
            String target = v.get("target").getAsString();
            if (!isVanilla(target)) continue;
            Identifier id = Identifier.parse(target);
            boolean ok = switch (type) {
                case "mob" -> BuiltInRegistries.ENTITY_TYPE.containsKey(id);
                case "fluid" -> BuiltInRegistries.FLUID.containsKey(id);
                case "block" -> BuiltInRegistries.BLOCK.containsKey(id);
                default -> BuiltInRegistries.ITEM.containsKey(id) || BuiltInRegistries.BLOCK.containsKey(id);
            };
            if (!ok) problems.add(rel(f) + ": " + type + " visual target " + target + " does not exist");
        }
        assertNoProblems("visual targets that do not exist", problems);
    }

    /** By design: Stone and Cobblestone both take Stone + pickaxe (no Silk Touch gives cobblestone); the Certus Quartz recipes share the cluster. */
    private static final Set<String> KNOWN_DUPLICATES = Set.of("stone.json~cobblestone.json", "charged_certus_quartz_crystal.json~certus_quartz_crystal.json");

    @Test
    void noTwoRecipesShareInputsAndTool() {
        Map<String, String> seen = new java.util.HashMap<>();
        List<String> problems = new ArrayList<>();
        for (Path f : farmRecipes()) {
            JsonObject o = TestSupport.object(f);
            List<String> ids = new ArrayList<>();
            for (JsonElement in : o.getAsJsonArray("inputs")) {
                List<String> one = new ArrayList<>();
                ingredientIds(in.getAsJsonObject().get("ingredient"), one);
                java.util.Collections.sort(one);
                // a potion input is told apart by which potion it holds (water bottle, awkward, healing...), not only by the item
                String potion = in.getAsJsonObject().has("potion") ? "@" + in.getAsJsonObject().get("potion").getAsString() : "";
                ids.add(String.join(",", one) + potion);
            }
            String key = o.get("type").getAsString() + "|" + (o.has("tool") ? o.get("tool").getAsString() : "-") + "|" + String.join("|", ids);
            String previous = seen.put(key, rel(f));
            if (previous != null && !KNOWN_DUPLICATES.contains(f.getFileName() + "~" + java.nio.file.Path.of(previous).getFileName())) {
                problems.add(rel(f) + " has the same inputs and tool as " + previous);
            }
        }
        assertNoProblems("duplicate recipes", problems);
    }

    // ---- Minecraft 26.4 content ----

    @Test
    void frostbiteMobFarmRecipeExists() {
        Path f = TestSupport.COMMON.resolve("main/resources/data/easy_farms/recipe/mob_farm/frostbite.json");
        assertTrue(java.nio.file.Files.isRegularFile(f), "mob_farm/frostbite.json is missing");
        JsonObject o = TestSupport.object(f);
        assertEquals("minecraft:frostbite", o.getAsJsonObject("visual").get("target").getAsString());
        assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(Identifier.parse("minecraft:frostbite")), "this Minecraft has no frostbite");
        assertTrue(existsItem("minecraft:ice_ball"));
    }

    @Test
    void newBlocksOf26_4HaveResourceFarmRecipes() {
        Set<String> targets = new TreeSet<>();
        for (Path f : TestSupport.files("data/easy_farms/recipe/resource_farm", ".json")) {
            targets.add(TestSupport.object(f).getAsJsonObject("visual").get("target").getAsString());
        }
        for (String block : List.of("brittle_ice", "icicle", "ice_crystal", "snow_bricks", "packed_ice_bricks", "chiseled_packed_ice",
                "polished_calcite", "polished_calcite_bricks", "calcite_pillar", "chiseled_soulshale")) {
            assertTrue(BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(block)), block + " is not a block in this Minecraft version");
            assertTrue(targets.contains("minecraft:" + block), "no Resource Farm recipe for minecraft:" + block);
        }
    }

    @Test
    void everyFullCubeOfVanillaHasAResourceRecipeOrIsKnownToBeSkipped() {
        // The generator writes a recipe for each suitable block, so a vanilla block the tests can see as a cube-by-name should be there.
        Set<String> targets = new HashSet<>();
        for (Path f : TestSupport.files("data/easy_farms/recipe/resource_farm", ".json")) {
            targets.add(TestSupport.object(f).getAsJsonObject("visual").get("target").getAsString());
        }
        for (String block : List.of("stone", "cobblestone", "deepslate", "obsidian", "netherrack", "ice", "packed_ice", "blue_ice", "snow_block",
                "sandstone", "gold_block", "iron_block", "diamond_block", "copper_block", "sulfur", "cinnabar")) {
            assertTrue(targets.contains("minecraft:" + block), "no Resource Farm recipe for minecraft:" + block);
        }
    }

    @Test
    void nothingUsesWhatMinecraft26_4Removed() {
        List<String> problems = new ArrayList<>();
        for (String root : List.of("data", "assets")) {
            for (Path f : TestSupport.files(root, ".json")) {
                if (f.toString().contains("patchouli_books")) continue;
                String text;
                try {
                    text = java.nio.file.Files.readString(f);
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                for (String removed : List.of("block/cube_top\"", "ignores_poison_and_regen", "freeze_immune_entity_types", "minecraft:large_dripstone\"",
                        "minecraft:intentionally_empty", "textures/gui/sprites/friends/button.png")) {
                    if (text.contains(removed)) problems.add(rel(f) + " uses " + removed);
                }
            }
        }
        assertNoProblems("references to things 26.4 removed or renamed", problems);
    }

    // ---- translations ----

    private static JsonObject lang(String code) {
        for (Path dir : TestSupport.RESOURCE_DIRS) {
            Path f = dir.resolve("assets/easy_farms/lang/" + code + ".json");
            if (java.nio.file.Files.isRegularFile(f)) return TestSupport.object(f);
        }
        throw new IllegalStateException("no " + code + ".json");
    }

    @Test
    void everyTranslationCoversEveryEnglishKey() {
        JsonObject en = lang("en_us");
        assertTrue(en.size() > 100, "en_us has only " + en.size() + " keys");
        for (String code : List.of("de_de", "es_es", "fr_fr")) {
            JsonObject other = lang(code);
            List<String> missing = new ArrayList<>();
            for (String key : en.keySet()) if (!other.has(key)) missing.add(key);
            assertNoProblems(code + " is missing English keys", missing);
        }
    }

    @Test
    void translationsKeepFormatPlaceholders() {
        JsonObject en = lang("en_us");
        List<String> problems = new ArrayList<>();
        for (String code : List.of("de_de", "es_es", "fr_fr")) {
            JsonObject other = lang(code);
            for (String key : en.keySet()) {
                if (!other.has(key)) continue;
                long a = en.get(key).getAsString().chars().filter(c -> c == '%').count();
                long b = other.get(key).getAsString().chars().filter(c -> c == '%').count();
                if (a != b) problems.add(code + ": " + key + " has " + b + " '%' but English has " + a);
            }
        }
        assertNoProblems("placeholder mismatches", problems);
    }

    // ---- models, blockstates, item definitions ----

    private static boolean modelExists(String id) {
        Identifier i = Identifier.parse(id);
        return TestSupport.resourceExists("assets/" + i.getNamespace() + "/models/" + i.getPath() + ".json");
    }

    @Test
    void blockstatesAndItemDefinitionsPointAtRealModels() {
        List<String> problems = new ArrayList<>();
        for (Path f : TestSupport.files("assets/easy_farms/blockstates", ".json")) {
            collect(TestSupport.json(f), "model", id -> {
                if (!modelExists(id)) problems.add(rel(f) + ": model " + id + " does not exist");
            });
        }
        for (Path f : TestSupport.files("assets/easy_farms/items", ".json")) {
            collect(TestSupport.json(f), "model", id -> {
                if (id.contains(":") && !modelExists(id)) problems.add(rel(f) + ": model " + id + " does not exist");
            });
        }
        assertNoProblems("missing models", problems);
    }

    private static void collect(JsonElement e, String key, java.util.function.Consumer<String> out) {
        if (e.isJsonObject()) {
            for (var entry : e.getAsJsonObject().entrySet()) {
                if (entry.getKey().equals(key) && entry.getValue().isJsonPrimitive()) out.accept(entry.getValue().getAsString());
                else collect(entry.getValue(), key, out);
            }
        } else if (e.isJsonArray()) {
            for (JsonElement c : e.getAsJsonArray()) collect(c, key, out);
        }
    }

    @Test
    void modelParentsAndTexturesExist() {
        List<String> problems = new ArrayList<>();
        for (Path f : TestSupport.files("assets/easy_farms/models", ".json")) {
            JsonObject o = TestSupport.object(f);
            if (o.has("parent") && !modelExists(o.get("parent").getAsString())) problems.add(rel(f) + ": parent " + o.get("parent").getAsString() + " does not exist");
            if (o.has("textures")) {
                for (var t : o.getAsJsonObject("textures").entrySet()) {
                    String v = t.getValue().getAsString();
                    if (v.startsWith("#")) continue;
                    Identifier i = Identifier.parse(v);
                    if (!TestSupport.resourceExists("assets/" + i.getNamespace() + "/textures/" + i.getPath() + ".png")) problems.add(rel(f) + ": texture " + v + " does not exist");
                }
            }
        }
        assertNoProblems("broken models", problems);
    }

    // ---- datapack content: tiers, upgrades, tags ----

    @Test
    void tiersUpgradesAndGridsHaveTheirRequiredFields() {
        assertEquals(6, TestSupport.files("data/easy_farms/easy_farms/farm_tier", ".json").size(), "the six tiers");
        assertTrue(TestSupport.files("data/easy_farms/easy_farms/farm_upgrade", ".json").size() >= 20, "upgrade cards");
        List<String> problems = new ArrayList<>();
        for (Path f : TestSupport.files("data/easy_farms/easy_farms/farm_upgrade", ".json")) {
            JsonObject o = TestSupport.object(f);
            if (!o.has("effects") || o.getAsJsonArray("effects").isEmpty()) problems.add(rel(f) + ": no effects");
            if (!o.has("kinds") || o.getAsJsonArray("kinds").isEmpty()) problems.add(rel(f) + ": no kinds");
        }
        assertNoProblems("upgrades", problems);
    }

    @Test
    void itemTagsNameRealItems() {
        List<String> problems = new ArrayList<>();
        for (Path f : TestSupport.files("data/easy_farms/tags/item", ".json")) {
            JsonArray values = TestSupport.object(f).getAsJsonArray("values");
            for (JsonElement v : values) {
                String id = v.isJsonObject() ? v.getAsJsonObject().get("id").getAsString() : v.getAsString();
                boolean required = !v.isJsonObject() || !v.getAsJsonObject().has("required") || v.getAsJsonObject().get("required").getAsBoolean();
                if (required && !id.startsWith("#") && isVanilla(id) && !existsItem(id)) problems.add(rel(f) + ": " + id);
            }
        }
        assertNoProblems("tags naming missing items", problems);
    }

    // ---- guide book ----

    @Test
    void guideBookRecipePagesPointAtRealRecipes() {
        List<String> problems = new ArrayList<>();
        int pages = 0;
        for (Path f : TestSupport.files("assets/easy_farms/patchouli_books/guide/en_us/entries", ".json")) {
            JsonObject entry = TestSupport.object(f);
            if (!entry.has("name") || !entry.has("category") || !entry.has("pages")) problems.add(rel(f) + ": needs name, category and pages");
            if (entry.has("pages")) for (JsonElement p : entry.getAsJsonArray("pages")) {
                pages++;
                JsonObject page = p.getAsJsonObject();
                if (page.has("recipe") && page.get("recipe").getAsString().startsWith("easy_farms:")) {
                    String path = page.get("recipe").getAsString().substring("easy_farms:".length());
                    if (!TestSupport.resourceExists("data/easy_farms/recipe/" + path + ".json")) problems.add(rel(f) + ": recipe " + page.get("recipe").getAsString() + " does not exist");
                }
            }
        }
        assertTrue(pages > 50, "the guide has only " + pages + " pages");
        assertNoProblems("guide book problems", problems);
    }

    @Test
    void guideBookListsTheFrostbite() throws Exception {
        boolean found = false;
        for (Path f : TestSupport.files("assets/easy_farms/patchouli_books/guide/en_us/entries", ".json")) {
            if (java.nio.file.Files.readString(f).contains("Frostbite")) found = true;
        }
        assertTrue(found, "the guide does not mention the Frostbite recipe (run tools/generate_guide.py)");
    }
}
