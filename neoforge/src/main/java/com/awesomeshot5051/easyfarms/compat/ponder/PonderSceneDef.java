package com.awesomeshot5051.easyfarms.compat.ponder;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * One Ponder scene, read from {@code assets/<namespace>/easy_farms_ponder/<name>.json} (any resource pack can add them):
 * <pre>
 * {
 *   "title": "Crushing Cards",
 *   "schematic": "easy_farms:farm_basic",          // assets/easy_farms/ponder/farm_basic.nbt
 *   "size": 5,                                     // base plate size (default 5)
 *   "components": ["easy_farms:upgrade_card"],     // the items this scene opens from (items that do not exist are skipped)
 *   "tags": ["easy_farms:farms"],                  // optional Ponder tags
 *   "requires_mod": "create",                      // optional: skipped while that mod is missing
 *   "steps": [
 *     {"show": {"from": [0,1,0], "to": [4,2,4]}},
 *     {"text": "Words shown on screen", "at": [2,1,2], "ticks": 80, "color": "green"},
 *     {"outline": {"from": [2,1,2], "to": [2,1,2]}, "ticks": 60, "color": "blue"},
 *     {"idle": 20}
 *   ]
 * }
 * </pre>
 * Steps run in order; "text" and "outline" wait for their duration before the next step.
 */
record PonderSceneDef(ResourceLocation id, String title, ResourceLocation schematic, int size, List<ResourceLocation> components,
                      List<ResourceLocation> tags, String requiresMod, List<Step> steps) {

    /** One step: exactly one of the action fields is set. */
    record Step(Kind kind, BlockPos from, BlockPos to, BlockPos at, String text, int ticks, String color) {
    }

    enum Kind {SHOW, TEXT, OUTLINE, IDLE}

    static PonderSceneDef parse(ResourceLocation file, JsonObject json) {
        String path = file.getPath();
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - ".json".length());
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
        String title = json.has("title") ? json.get("title").getAsString() : name;
        ResourceLocation schematic = ResourceLocation.parse(json.get("schematic").getAsString());
        int size = json.has("size") ? json.get("size").getAsInt() : 5;
        String requires = json.has("requires_mod") ? json.get("requires_mod").getAsString() : "";
        List<Step> steps = new ArrayList<>();
        if (json.has("steps")) {
            for (JsonElement e : json.getAsJsonArray("steps")) steps.add(parseStep(e.getAsJsonObject()));
        }
        return new PonderSceneDef(id, title, schematic, size, ids(json, "components"), ids(json, "tags"), requires, steps);
    }

    private static List<ResourceLocation> ids(JsonObject json, String key) {
        List<ResourceLocation> list = new ArrayList<>();
        if (json.has(key)) for (JsonElement e : json.getAsJsonArray(key)) list.add(ResourceLocation.parse(e.getAsString()));
        return list;
    }

    private static Step parseStep(JsonObject o) {
        String color = o.has("color") ? o.get("color").getAsString() : "white";
        int ticks = o.has("ticks") ? o.get("ticks").getAsInt() : 60;
        if (o.has("show")) {
            JsonObject box = o.getAsJsonObject("show");
            return new Step(Kind.SHOW, pos(box.getAsJsonArray("from")), pos(box.getAsJsonArray("to")), null, null, o.has("ticks") ? ticks : 10, color);
        }
        if (o.has("outline")) {
            JsonObject box = o.getAsJsonObject("outline");
            return new Step(Kind.OUTLINE, pos(box.getAsJsonArray("from")), pos(box.getAsJsonArray("to")), null, null, ticks, color);
        }
        if (o.has("text")) {
            BlockPos at = o.has("at") ? pos(o.getAsJsonArray("at")) : null;
            return new Step(Kind.TEXT, null, null, at, o.get("text").getAsString(), ticks, color);
        }
        return new Step(Kind.IDLE, null, null, null, null, o.has("idle") ? o.get("idle").getAsInt() : ticks, color);
    }

    private static BlockPos pos(JsonArray a) {
        return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }
}
