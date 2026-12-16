# Sky Archipelago

Sky Archipelago adds floating islands to the overworld sky. The ground below stays a normal vanilla world, while islands of every size hang above it at many different heights, each one a small piece of vanilla terrain with biomes of its own.

## Features

- **Islands in layers.** Islands float at many different heights in the upper sky, never all on one level. Large islands are often surrounded by a few smaller ones.
- **Vanilla terrain in the sky.** The top of every island is real vanilla terrain, with its hills, trees, grass, sand or snow.
- **Biomes of their own.** Each island takes its biomes from its own piece of the world, so neighbouring islands can look completely different from each other and from the ground below. Larger islands can hold several biomes, with natural borders between them.
- **Natural shapes.** Irregular outlines, rounded edges and a rocky underside that tapers down into hanging rocks. No straight edges, no blocks of land.
- **Solid islands.** Islands have no caves.
- **Always on.** Every new world gets islands, with no option to enable. Only the overworld changes; the Nether and the End are untouched.
- **Mod friendly.** Biomes and structures added by other mods or datapacks keep working, on the ground and on the islands.
- **Works with Legacy Islands.** With both mods installed, the ground becomes the Legacy Islands ocean and the floating islands hang above it, unchanged.
- **Server-side.** Only the server, or the host in singleplayer, needs the mod installed.
- **Lightweight.** No dependencies. The Fabric version does not need Fabric API.

## Supported versions

| Loader   | Minecraft |
|----------|-----------|
| Fabric   | 26.3      |
| NeoForge | 26.3      |

## Building

Requires Java 25.

```
./gradlew build
```

The finished jars are placed in `fabric/build/libs` and `neoforge/build/libs`.

## License

Released under the MIT License.
