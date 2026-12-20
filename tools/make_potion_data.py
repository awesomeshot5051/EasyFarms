#!/usr/bin/env python3
"""Generates the Liquid Farm's potion recipes and the matching fluid_container files from vanilla's brewing recipes.

Every vanilla potion is a "virtual fluid" easy_farms:potion_<name>. A Liquid Farm recipe is one vanilla brewing step: the *from* potion (a real
potion item in an input slot, matched by its potion), the brewing ingredient, and a brewing stand. It fills the tank with 1000 mB of the *to*
potion. A fluid_container entry says a glass bottle turns the fluid into the potion item (250 mB), which is also what the Potion Bottler card does.

The MIXES list is copied from net.minecraft.world.item.alchemy.PotionBrewing#addVanillaMixes (Minecraft 26.1): re-copy it if vanilla changes.
Run from the repository root: python3 tools/make_potion_data.py
"""
import glob
import json
import os

ROOT = "common/src/main/resources/data/easy_farms"

# vanilla "start mixes": water + ingredient = mundane, awkward + ingredient = potion
START = [
    ("breeze_rod", "wind_charged"), ("slime_block", "oozing"), ("stone", "infested"), ("cobweb", "weaving"),
    ("magma_cream", "fire_resistance"), ("rabbit_foot", "leaping"), ("sugar", "swiftness"), ("glistering_melon_slice", "healing"),
    ("spider_eye", "poison"), ("ghast_tear", "regeneration"), ("blaze_powder", "strength"),
]
# (from potion, ingredient, to potion)
MIXES = [
    ("water", "glowstone_dust", "thick"), ("water", "redstone", "mundane"), ("water", "nether_wart", "awkward"),
    ("awkward", "golden_carrot", "night_vision"), ("night_vision", "redstone", "long_night_vision"),
    ("night_vision", "fermented_spider_eye", "invisibility"), ("long_night_vision", "fermented_spider_eye", "long_invisibility"),
    ("invisibility", "redstone", "long_invisibility"),
    ("fire_resistance", "redstone", "long_fire_resistance"),
    ("leaping", "redstone", "long_leaping"), ("leaping", "glowstone_dust", "strong_leaping"),
    ("leaping", "fermented_spider_eye", "slowness"), ("long_leaping", "fermented_spider_eye", "long_slowness"),
    ("slowness", "redstone", "long_slowness"), ("slowness", "glowstone_dust", "strong_slowness"),
    ("awkward", "turtle_helmet", "turtle_master"), ("turtle_master", "redstone", "long_turtle_master"), ("turtle_master", "glowstone_dust", "strong_turtle_master"),
    ("swiftness", "fermented_spider_eye", "slowness"), ("long_swiftness", "fermented_spider_eye", "long_slowness"),
    ("swiftness", "redstone", "long_swiftness"), ("swiftness", "glowstone_dust", "strong_swiftness"),
    ("awkward", "pufferfish", "water_breathing"), ("water_breathing", "redstone", "long_water_breathing"),
    ("healing", "glowstone_dust", "strong_healing"), ("healing", "fermented_spider_eye", "harming"),
    ("strong_healing", "fermented_spider_eye", "strong_harming"), ("harming", "glowstone_dust", "strong_harming"),
    ("poison", "fermented_spider_eye", "harming"), ("long_poison", "fermented_spider_eye", "harming"), ("strong_poison", "fermented_spider_eye", "strong_harming"),
    ("poison", "redstone", "long_poison"), ("poison", "glowstone_dust", "strong_poison"),
    ("regeneration", "redstone", "long_regeneration"), ("regeneration", "glowstone_dust", "strong_regeneration"),
    ("strength", "redstone", "long_strength"), ("strength", "glowstone_dust", "strong_strength"),
    ("water", "fermented_spider_eye", "weakness"), ("weakness", "redstone", "long_weakness"),
    ("awkward", "phantom_membrane", "slow_falling"), ("slow_falling", "redstone", "long_slow_falling"),
]
for ingredient, potion in START:
    MIXES.append(("water", ingredient, "mundane"))
    MIXES.append(("awkward", ingredient, potion))


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


for old in glob.glob(f"{ROOT}/recipe/liquid_farm/potion_*.json") + glob.glob(f"{ROOT}/easy_farms/fluid_container/potion_*.json"):
    os.remove(old)

fluids = set()
for src, ingredient, dst in MIXES:
    fluids.add(dst)
    fluid = "easy_farms:potion_" + dst
    write(f"{ROOT}/recipe/liquid_farm/potion_{dst}_from_{src}_and_{ingredient}.json", {
        "type": "easy_farms:liquid_farm",
        "inputs": [
            {"ingredient": "minecraft:potion", "potion": "minecraft:" + src, "count": 1},
            {"ingredient": "minecraft:" + ingredient, "count": 1},
            {"ingredient": "minecraft:brewing_stand", "count": 1},
        ],
        "visual": {"type": "fluid", "target": fluid},
        "base_ticks": 2400,
        "fluid": {"fluid": fluid, "amount": 1000},
        "visual_ticks": 0,
    })
for dst in sorted(fluids):
    write(f"{ROOT}/easy_farms/fluid_container/potion_{dst}.json", {
        "fluid": "easy_farms:potion_" + dst,
        "empty": "minecraft:glass_bottle",
        "filled": "minecraft:potion",
        "potion": "minecraft:" + dst,
        "amount": 250,
        "texture": "minecraft:block/water_still",
    })

# plain water: a glass bottle turns the Liquid Farm's water into a water bottle (and the Potion Bottler card can bottle it)
write(f"{ROOT}/easy_farms/fluid_container/water_bottle.json", {
    "fluid": "minecraft:water",
    "empty": "minecraft:glass_bottle",
    "filled": "minecraft:potion",
    "potion": "minecraft:water",
    "amount": 250,
})
print(len(MIXES), "recipes,", len(fluids), "potion fluids")
