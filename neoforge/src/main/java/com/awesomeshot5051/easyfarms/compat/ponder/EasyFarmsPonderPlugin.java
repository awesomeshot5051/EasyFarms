package com.awesomeshot5051.easyfarms.compat.ponder;

import com.awesomeshot5051.easyfarms.EasyFarms;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.createmod.ponder.api.scene.PonderStoryBoard;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.ModList;

import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Easy Farms "how it works" scenes for Create's Ponder. Nothing about a scene lives in Java: every scene is a JSON file under
 * {@code assets/<namespace>/easy_farms_ponder/} (see {@link PonderSceneDef}), so a datapack that ships as a resource pack too, such as
 * the Create datapack, adds its own scenes without code. Registered only while Ponder is loaded.
 */
public final class EasyFarmsPonderPlugin implements PonderPlugin {
    static final String DIRECTORY = "easy_farms_ponder";
    public static final ResourceLocation FARMS_TAG = EasyFarms.id("farms");

    /** Called from the client setup event, only when the {@code ponder} mod is present. */
    public static void register() {
        net.createmod.ponder.foundation.PonderIndex.addPlugin(new EasyFarmsPonderPlugin());
    }

    @Override
    public String getModId() {
        return EasyFarms.MODID;
    }

    @Override
    public void registerTags(PonderTagRegistrationHelper<ResourceLocation> helper) {
        helper.registerTag(FARMS_TAG)
                .addToIndex()
                .title("Easy Farms")
                .description("Glass-case farms that make resources, crops and mob drops, and the upgrade cards that change them")
                .item(EasyFarms.FARM_BLOCKS.values().iterator().next().get())
                .register();
        for (var farm : EasyFarms.FARM_BLOCKS.values()) helper.addTagToComponent(BuiltInRegistries.BLOCK.getKey(farm.get()), FARMS_TAG);
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        for (PonderSceneDef def : load(resources)) {
            if (!def.requiresMod().isEmpty() && !ModList.get().isLoaded(def.requiresMod())) continue;
            if (resources.getResource(def.schematic().withPath(p -> "ponder/" + p + ".nbt")).isEmpty()) {
                EasyFarms.LOGGER.warn("Ponder scene {} skipped: schematic {} not found", def.id(), def.schematic());
                continue;
            }
            warnIfNoLang(def);
            List<ResourceLocation> tags = new ArrayList<>(def.tags());
            if (!tags.contains(FARMS_TAG)) tags.add(FARMS_TAG);
            PonderStoryBoard board = (scene, util) -> program(def, scene, util);
            for (ResourceLocation component : def.components()) {
                // a scene may list items of mods that are not installed: those are simply left out
                if (!BuiltInRegistries.ITEM.containsKey(component)) continue;
                helper.addStoryBoard(component, def.schematic(), board, tags.toArray(new ResourceLocation[0]));
            }
        }
    }

    /**
     * Ponder reads every title and text line as a language key, so a scene without lang entries shows raw keys. Say so in the log
     * (tools/make_ponder_lang.py writes the lang file from the scene JSONs).
     */
    private static void warnIfNoLang(PonderSceneDef def) {
        String header = EasyFarms.MODID + ".ponder." + def.id().getPath() + ".header";
        if (!net.minecraft.client.resources.language.I18n.exists(header)) {
            EasyFarms.LOGGER.warn("Ponder scene {} has no language entries (missing {}): add them with tools/make_ponder_lang.py", def.id(), header);
        }
    }

    private static List<PonderSceneDef> load(ResourceManager resources) {
        List<PonderSceneDef> defs = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Resource> e : resources.listResources(DIRECTORY, p -> p.getPath().endsWith(".json")).entrySet()) {
            try (BufferedReader reader = e.getValue().openAsReader()) {
                defs.add(PonderSceneDef.parse(e.getKey(), JsonParser.parseReader(reader).getAsJsonObject()));
            } catch (Exception ex) {
                EasyFarms.LOGGER.warn("Could not read Ponder scene {}", e.getKey(), ex);
            }
        }
        defs.sort(java.util.Comparator.comparing(d -> d.id().toString()));
        return defs;
    }

    private static void program(PonderSceneDef def, net.createmod.ponder.api.scene.SceneBuilder scene, net.createmod.ponder.api.scene.SceneBuildingUtil util) {
        scene.title(def.id().getPath(), def.title());
        scene.configureBasePlate(0, 0, def.size());
        scene.showBasePlate();
        scene.idle(5);
        for (PonderSceneDef.Step step : def.steps()) {
            switch (step.kind()) {
                case SHOW -> {
                    scene.world().showSection(util.select().fromTo(step.from(), step.to()), Direction.DOWN);
                    scene.idle(step.ticks());
                }
                case OUTLINE -> {
                    scene.overlay().showOutline(palette(step.color()), step, util.select().fromTo(step.from(), step.to()), step.ticks());
                    scene.idle(step.ticks());
                }
                case TEXT -> {
                    var text = scene.overlay().showText(step.ticks()).text(step.text()).colored(palette(step.color()));
                    if (step.at() != null) text.pointAt(util.vector().topOf(step.at())).placeNearTarget();
                    scene.idle(step.ticks() + 10);
                }
                case IDLE -> scene.idle(step.ticks());
            }
        }
        scene.markAsFinished();
    }

    private static PonderPalette palette(String name) {
        try {
            return PonderPalette.valueOf(name.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return PonderPalette.WHITE;
        }
    }
}
