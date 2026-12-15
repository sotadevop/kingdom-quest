# KingdomQuest

Found a kingdom and grow it from a tent to a citadel. Builders put up every building in front of you, people move in
and go to work, and your realm spreads across the map. Mod for Minecraft: Java Edition.

## Requirements

- Minecraft: Java Edition 26.3
- Fabric Loader 0.19.5 or newer and Fabric API

## Install

KingdomQuest is in development. The current build is a test version (marked pre-release).

1. Download the jar from the [releases](../../releases).
2. Put it into the `mods` folder together with [Fabric API](https://modrinth.com/mod/fabric-api).

In multiplayer, both the server and every client need it.

## Features

### Founding a kingdom

- **Royal Charter:** seal it in its menu with your kingdom's name, colour and logo (any block as the logo).
- **Site choice:** flat castle with a moat, hill castle (motte and bailey) or hill town; square or round walls.
- **Blueprint:** right-click the ground to see the whole castle drawn in place before you build. It shows whether
  the ground is good, hilly or by water, and suggests a better gate side when the land in front is steep.
  Right-click again to found, sneak + right-click to remove it.
- **Land shaping:** builders level a plateau inside the walls with natural slopes around it, and grow the moat
  over with turf, ferns and flowers. Near water the castle becomes an island.
- **Five regional styles,** picked from the biome: Germanic, Nordic, Highland, Moorish and Southern.

### Growing from tent to citadel

- **Eleven tiers:** three tents, a cottage, two houses, a market, a village square, a town hall, a keep, a motte
  and the citadel (seat of the realm).
- **Each step is unlocked by something you do in Minecraft** (smelt iron, sleep in a bed, enter the Nether, kill
  the Ender Dragon) and then paid for with materials.
- **Builders put up every building block by block in front of you,** with progress in chat and fireworks when a
  building is done.
- **Over 50 buildings and add-ons,** each upgraded on its own:
  - Food: farm (fields, pasture, smokehouse), windmill, bakery, herb garden, apiary.
  - Workshops: blacksmith, woodcutter, sawmill, carpenter, weaver, dye house, smelter, saddler, tannery, armorer,
    copper and redstone workshop.
  - Trade: tavern, market hall, cartographer, dock and harbour (at the nearest water), mine, Nether embassy.
  - Culture: library with enchanting, brewery, music hall, archaeology hall and museum, trophy hall, dragon lair
    with an egg shrine.
  - Town: storehouse, church and cathedral, town hall with clock tower, covered market hall, belfry, monastery
    with scriptorium, palace garden, the lord's house and royal chambers, stables, jail and stocks, tilting yard.
  - Outposts outside the walls: quarry (west), lumber camp (east), mine camp (north).
  - Streets: trodden paths up to paved streets, torch posts up to street lanterns, signposts at crossings.
  - Lord's Plot: a piece of the inner ward that is yours to build on (16 up to 48 blocks square). The mod never
    touches it.

### People

- **A worker for every building,** with the tool of their trade and something to say: a priest in the church, a
  chronicler in the town hall, a bard in the music hall, a pet keeper, a storekeeper and over 30 more.
- **The Steward** opens the kingdom menu, the **Warchief** warns of attacks.
- **Regional names and looks:** every person gets a name and outfit from their region. In single player you can
  give anyone your own skin (drop 64x64 PNGs onto the window).
- **A companion** joins you after your first night, follows you, helps in fights and brings back supplies.

### Production and the storehouse

- **Every producing building makes goods on its own,** also while you are away: crops, wool, honey, ingots,
  planks, cloth, dyes, fish, enchanted books, taxes and more.
- **The storehouse ledger** shows all stock, with search, tabs and sorting. Take or deposit items, set a stock limit
  per item, switch single products off, and unload everything into real chests.
- **Production levels 1 to 5** per building, up to eight times the output and rare extra goods.
- **The hall fills visibly** with crates, sacks and barrels as stock grows.

### Defence

- **Walls:** palisade, watchtowers, stone curtain wall, towers.
- **Gate:** wooden gate, stone gatehouse, moat with a working drawbridge, arrow traps, lava curtain. Side gates with
  their own drawbridges on three walls.
- **Guards:** iron golems, then up to 8 guards in diamond gear from the barracks. War dogs at the gate, mounted
  knights on the main street.
- **Attacks:** from the Castle tier on, an army of pillagers marches on the gate every fifth day. The Warchief warns
  30 seconds before, the signal fires on every tower light up across your realm and the belfry rings.
- **Guild of Allies:** a swordfighter, an archer and a mage (later a swordmaster, a marksman and an archmage) come
  when you blow the goat horn. Blown while sneaking, it calls all your guards to you.
- **Cellar:** storeroom, treasury and a secret vault behind a hidden door.

### Town life

- **Market day** every fourth day: travelling merchants sell rare seeds, banner patterns, music discs and goods
  from far lands.
- **Tournaments** every third day: knights on armoured horses joust in the tilting yard, archers shoot at targets.
- **Tram:** a minecart line around the town just inside the wall, with stops you pick at a lectern.
- **Animals:** farm animals, bees and horses that come back by themselves, cats at the storehouse, and pack
  animals carrying goods to the storehouse.
- **Greenery:** trees, flowers and bushes of the biome on every free patch inside the walls.
- **Signs:** a name sign at every building and signposts with arrows at the street crossings.

### Your realm

- **Realm screen:** a map of all your kingdoms, villages and roads that grows as you travel, with a detailed plan of
  each castle showing workers, soldiers and animals. Name your empire and every place.
- **Kingdom Map item:** opens the realm from anywhere. Visit any building and you stand at its door.
- **Roads between kingdoms and villages,** routed around hills and over the narrowest water, with waystations,
  inns, stables, milestones, wayside shrines, guarded stations and bridges as your road level grows.
- **Fealty Ceremony:** ring a village's bell and sign a charter. The villagers gather, the bell rings three times,
  your banner goes up and the village becomes your vassal, with guards, border stones and a road to your kingdom.
- **Chronicle:** a book of your kingdom's history, written as it happens, read from the menu or by the Chronicler.
- **Pets:** adopt a dog, cat, parrot, rabbit, frog, bee, allay and horse from the Pet Keeper. Name them, pick their
  look and armour; they follow you everywhere and come back if they die. A small HUD shows them.
- **Trophy hall:** a pedestal for every big milestone (the dragon's head, a sniffer egg and more). The dragon egg
  comes home to the nest in the dragon lair.

### Looking after your kingdom

- **Repair:** builders put back every missing or broken block of your buildings.
- **Undo my changes:** puts back the builders' plan where you changed blocks.
- **Rebuild all:** builds the whole kingdom again from the current version of the mod.
- **Remove castle:** takes everything away and gives the land back to nature.
- **Kit:** each feature gives you the item it needs (map, war horn); the Steward replaces lost ones.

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
