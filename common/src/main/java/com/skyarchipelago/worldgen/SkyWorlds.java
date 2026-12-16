package com.skyarchipelago.worldgen;

import com.skyarchipelago.SkyArchipelago;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import org.jspecify.annotations.Nullable;

/**
 * Connects the overworld to the sky island generator. Called once per dimension when its chunk map
 * is created, before anything is generated.
 */
public final class SkyWorlds {
	/** Vanilla terrain without caves. Every overworld variant names it like this. */
	private static final String SLOPED_CHEESE = "sloped_cheese";
	private static final ResourceKey<DensityFunction> VANILLA_SLOPED_CHEESE =
		ResourceKey.create(Registries.DENSITY_FUNCTION, Identifier.withDefaultNamespace("overworld/sloped_cheese"));

	private SkyWorlds() {
	}

	public static void install(RandomState randomState, ChunkGenerator generator, ServerLevel level, long seed) {
		// Only the overworld gets islands, whatever world type, biome or terrain mod it uses, as long
		// as it is built by the noise generator (superflat and debug worlds are left alone).
		if (level.dimension() != Level.OVERWORLD || !(generator instanceof NoiseBasedChunkGenerator noiseGenerator)) {
			return;
		}
		NoiseRouter router = noiseGenerator.generatorSettings().value().noiseRouter();
		DensityFunction terrain = findTerrain(router.finalDensity(), level);
		if (terrain == null) {
			SkyArchipelago.LOGGER.warn("No cave-free overworld terrain found, sky islands are disabled for this world");
			return;
		}

		DensityFunction[] parameters = SkyRewriteRule.parameters(router);
		DensityFunction[] islandClimate = new DensityFunction[parameters.length];
		for (int i = 0; i < parameters.length; i++) {
			islandClimate[i] = i == SkyLayout.DEPTH ? null : IslandWorldRewrite.of(parameters[i]);
		}
		DensityFunction islandTerrain = IslandWorldRewrite.of(terrain);
		SkyLayout layout = new SkyLayout(seed, randomState::getSampler, terrain, islandTerrain);

		// Every function this world compiles from now on goes through the rule. Nothing has been
		// compiled yet, so terrain, biomes, structures and the spawn search all see the same islands.
		SkyRandomState state = (SkyRandomState) (Object) randomState;
		state.skyArchipelago$setLayout(layout);
		((SkyCompilerHook) state.skyArchipelago$compiler()).skyArchipelago$setRewriteRule(
			new SkyRewriteRule(router, islandTerrain, islandClimate, layout)
		);
		SkyArchipelago.LOGGER.info("Sky islands enabled for the overworld");
	}

	/**
	 * Finds the vanilla terrain without caves ("sloped cheese") used by the final density, which is
	 * where vanilla, large biomes, amplified and most terrain datapacks keep it. Falls back to the
	 * vanilla definition from the registry.
	 */
	private static @Nullable DensityFunction findTerrain(DensityFunction finalDensity, ServerLevel level) {
		DensityFunction found = search(finalDensity, Collections.newSetFromMap(new IdentityHashMap<>()));
		if (found != null) {
			return found;
		}
		return level.registryAccess().lookupOrThrow(Registries.DENSITY_FUNCTION).get(VANILLA_SLOPED_CHEESE)
			.<DensityFunction>map(DensityFunctions.HolderHolder::new)
			.orElse(null);
	}

	private static @Nullable DensityFunction search(DensityFunction function, Set<DensityFunction> visited) {
		if (!visited.add(function)) {
			return null;
		}
		if (function instanceof DensityFunctions.HolderHolder(Holder<DensityFunction> holder)) {
			if (holder.unwrapKey().map(key -> key.identifier().getPath().endsWith(SLOPED_CHEESE)).orElse(false)) {
				return function;
			}
			return search(holder.value(), visited);
		}
		DensityFunction[] result = new DensityFunction[1];
		// rewriteChildren is the only way to reach the children of any function; nothing is changed.
		function.rewriteChildren(new DfRewriteRule() {
			@Override
			public DensityFunction rewrite(DensityFunction child) {
				if (result[0] == null) {
					result[0] = search(child, visited);
				}
				return child;
			}
		});
		return result[0];
	}
}
