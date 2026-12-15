# KingdomQuest

Fabric mod for Minecraft 26.3. Found a settlement with a Royal Charter and grow it from a tent
to a citadel; builders put up every building in front of you.

## Requirements

- Minecraft: Java Edition 26.3
- Fabric Loader 0.19.5 or newer and Fabric API

## Install

Not released yet. Every push builds a test jar on the `ci-jar` branch. Once there is a release:

1. Download the jar from the [latest release](../../releases/latest).
2. Put it into the `mods` folder together with [Fabric API](https://modrinth.com/mod/fabric-api).

In multiplayer, both the server and every client need it.

## Playing

Founding: seal the charter in its menu, then right-click the ground to place the blueprint (the gate faces you, so
walking on the way you look leads in through the gate). It stays drawn wherever you look; right-click again to found
the kingdom, sneak + right-click to remove the blueprint. The camps outside the walls lie one per side: quarry west,
lumber camp east, mine camp north.

## Building from source

- Build: `./gradlew build` (Java 25). CI builds every push and publishes the jar to `ci-jar`.
- `tools/buildings.py` generates every building template (JSON under `src/main/resources/kingdomquest/buildings`),
  including the road network, which is routed around the buildings. Run it after any change and commit the result.
- The site plan (wall ring, gate, towers, every plot, streets) is written by `tools/buildings.py` to
  `kingdomquest/layout.json`; the mod reads it through `Layout.java`, the one place positions come from.
- The land is shaped once at the founding from one grading plan (`Grade.java`): a plateau inside the walls, natural
  slopes around it, the hills of the hill looks; plots, streets, walls and moat read their heights from it.
- `tools/check.py` puts a whole settlement together at every tier and style and tests it the way a player meets it:
  overlaps between tracks, blocks hanging on nothing, roads through buildings, doors without a road, and a walk
  simulation (can you reach every door, bed, store and room without jumping?). CI runs it on every push.
- `tools/preview.py` renders any part of an assembled settlement (`KQ_FETCH=1` downloads the vanilla assets it needs
  from misode/mcmeta `26.3-assets` into `ref/`), `tools/render.py` is the renderer behind it.

## License

[GNU General Public License v3.0](LICENSE). You may use, change and share KingdomQuest, but any distributed version, including a modified one, must be released under the GPL-3.0 with its source code.
