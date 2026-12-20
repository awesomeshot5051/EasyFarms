#!/usr/bin/env python3
"""Draws the item textures of the built-in datapack cards (Lucky, Plunder, Yield, Eco, Tool Restock, Input Feed, Fuel, Potion Bottler and the AE2
importer) on top of upgrade_parent.png, so they match the cards that are registered items, and writes their item models plus the select
model of the blank upgrade_card item. A card id with no entry here (an addon's card) keeps the generic look.

Run from the repository root: python3 tools/make_card_textures.py
"""
import json
import os

from PIL import Image

ASSETS = "common/src/main/resources/assets/easy_farms"
TEXTURES = f"{ASSETS}/textures/item"

# Each glyph is 8 rows of 8 characters, drawn at (4, 4) on the card body; '.' leaves the card as it is.
PALETTES = {
    "lucky": {"g": (0x1E, 0x6B, 0x2B), "G": (0x4F, 0xD2, 0x52), "s": (0x7A, 0x55, 0x2C)},
    "plunder": {"w": (0xB8, 0xB0, 0x98), "W": (0xF1, 0xEC, 0xDA)},
    "yield": {"y": (0xB0, 0x7A, 0x12), "Y": (0xFF, 0xD2, 0x3C)},
    "eco": {"g": (0x2A, 0x7A, 0x2E), "G": (0x7B, 0xDF, 0x4C), "s": (0x7A, 0x55, 0x2C)},
    "tool_restock": {"g": (0x7D, 0x82, 0x86), "G": (0xC9, 0xCD, 0xD0), "s": (0x9A, 0x6B, 0x35), "a": (0x4F, 0xD2, 0x52)},
    "input_feed": {"g": (0x7D, 0x82, 0x86), "G": (0xC9, 0xCD, 0xD0), "a": (0x4F, 0xB8, 0xFF)},
    "fuel": {"r": (0xB0, 0x2A, 0x10), "O": (0xFF, 0x8A, 0x1E), "Y": (0xFF, 0xE0, 0x5A)},
    "potion_bottler": {"g": (0xA8, 0xD8, 0xE8), "P": (0xB0, 0x4F, 0xE0), "p": (0xE0, 0x9A, 0xFF)},
    "ae2_importer": {"c": (0x2F, 0x9F, 0xB8), "C": (0x6F, 0xE3, 0xF2), "W": (0xF0, 0xFF, 0xFF)},
}
GLYPHS = {
    "lucky": [
        ".gg..gg.",
        "gGGggGGg",
        "gGGGGGGg",
        ".gGGGGg.",
        "gGGGGGGg",
        "gGGggGGg",
        ".gg.sgg.",
        "....s...",
    ],
    "plunder": [
        "......ww",
        ".....wWw",
        "....wWw.",
        "...wWw..",
        "..wWw...",
        ".wWw....",
        "wWw.....",
        "ww......",
    ],
    "yield": [
        "...yy...",
        "..yYYy..",
        ".yYYYYy.",
        "yyyYYyyy",
        "...YY...",
        "...YY...",
        "...YY...",
        "...yy...",
    ],
    "eco": [
        "......gg",
        "....ggGg",
        "..ggGGGg",
        ".gGGGGGg",
        ".gGGGGg.",
        "gGGGgg..",
        "sgg.....",
        "s.......",
    ],
    "tool_restock": [
        ".gggggg.",
        "gGG...gg",
        "G.....sg",
        "......s.",
        "...as.a.",
        "..as..aa",
        ".s....a.",
        "s.......",
    ],
    "input_feed": [
        "gggggggg",
        "gGGGGGGg",
        ".gGGGGg.",
        "..gGGg..",
        "..gGGg..",
        "...gg...",
        "..aaaa..",
        "...aa...",
    ],
    "fuel": [
        "...r....",
        "..rrr...",
        "..rOrr..",
        ".rOOOr..",
        ".rOYOOr.",
        "rOOYYOOr",
        "rOYYYYOr",
        ".rOOOOr.",
    ],
    "potion_bottler": [
        "...gg...",
        "...gg...",
        "..gggg..",
        ".gPPPPg.",
        "gPPPPPPg",
        "gPpPPPPg",
        "gPPPPPPg",
        ".gggggg.",
    ],
    "ae2_importer": [
        "...cc...",
        "..cCCc..",
        ".cCWWCc.",
        "cCCWWCCc",
        ".cCCCCc.",
        "..cCCc..",
        "...cc...",
        "........",
    ],
}

parent = Image.open(f"{TEXTURES}/upgrade_parent.png").convert("RGBA")
cases = []
for card, glyph in GLYPHS.items():
    img = parent.copy()
    for y, row in enumerate(glyph):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((4 + x, 4 + y), PALETTES[card][ch] + (255,))
    img.save(f"{TEXTURES}/card_{card}.png")
    with open(f"{ASSETS}/models/item/card_{card}.json", "w") as f:
        json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": f"easy_farms:item/card_{card}"}}, f, indent=2)
        f.write("\n")
    cases.append({"when": f"easy_farms:{card}", "model": {"type": "minecraft:model", "model": f"easy_farms:item/card_{card}"}})

with open(f"{ASSETS}/items/upgrade_card.json", "w") as f:
    json.dump({"model": {"type": "minecraft:select", "property": "minecraft:component", "component": "easy_farms:card", "cases": cases,
                         "fallback": {"type": "minecraft:model", "model": "easy_farms:item/upgrade_card"}}}, f, indent=2)
    f.write("\n")
print(len(cases), "cards")
