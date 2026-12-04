#!/usr/bin/env python3
"""Writes the language file that Ponder needs for Easy Farms scenes.

Ponder looks every scene title and text line up as a language key at runtime, so a scene JSON
(assets/<ns>/easy_farms_ponder/<name>.json) is not enough on its own: its words must also be in a lang file.
This script builds that file from the scene JSONs, so the English text lives in one place.

  python3 tools/make_ponder_lang.py <assets dir> <output lang json> [--tags]

Keys (the namespace is always easy_farms: it is the Ponder plugin's mod id):
  easy_farms.ponder.<scene>.header     the scene's title
  easy_farms.ponder.<scene>.text_<n>   its n-th "text" step, counted from 1 in step order
  easy_farms.ponder.tag.farms[.description]   (only with --tags: the mod's own tag)
<scene> is the scene file's name without .json. Examples:
  python3 tools/make_ponder_lang.py common/src/main/resources/assets common/src/main/resources/assets/easy_farms_ponder/lang/en_us.json --tags
  python3 tools/make_ponder_lang.py ../CreateDatapack/CreateDatapack-1.21.1/assets ../CreateDatapack/CreateDatapack-1.21.1/assets/easy_farms_create/lang/en_us.json
"""
import json
import sys
from pathlib import Path

NS = "easy_farms"


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if len(args) != 2:
        sys.exit(__doc__)
    assets, out = Path(args[0]), Path(args[1])
    lang = {}
    if "--tags" in sys.argv:
        lang[f"{NS}.ponder.tag.farms"] = "Easy Farms"
        lang[f"{NS}.ponder.tag.farms.description"] = "Glass-case farms that make resources, crops and mob drops, and the upgrade cards that change them"
    for scene in sorted(assets.glob("*/easy_farms_ponder/*.json")):
        data = json.loads(scene.read_text())
        name = scene.stem
        lang[f"{NS}.ponder.{name}.header"] = data.get("title", name)
        n = 0
        for step in data.get("steps", []):
            if "text" in step:
                n += 1
                lang[f"{NS}.ponder.{name}.text_{n}"] = step["text"]
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(lang, indent=2, ensure_ascii=False) + "\n")
    print(f"wrote {len(lang)} keys to {out}")


if __name__ == "__main__":
    main()
