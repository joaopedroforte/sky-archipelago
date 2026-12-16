package com.skyarchipelago.worldgen;

import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;

/**
 * Replaces the top level functions of the overworld noise router when their samplers are requested:
 * the final density gets the sky islands added on top of the vanilla terrain, and the biome
 * parameters take each island's own values inside the islands. Every other function (aquifers,
 * surface level, ore veins, functions added by other mods) is compiled unchanged.
 */
public final class SkyRewriteRule {
	private final NoiseRouter router;
	private final DensityFunction finalDensity;
	private final DensityFunction[] parameters;
	private final DensityFunction[] climate;

	SkyRewriteRule(NoiseRouter router, DensityFunction islandTerrain, DensityFunction[] islandClimate, SkyLayout layout) {
		this.router = router;
		// Islands are interpolated on the same cells as vanilla terrain and merged with it. Structures
		// placed on an island still get their terrain adaptation from the beardifier.
		DensityFunction islands = DensityFunctions.add(
			DensityFunctions.interpolated(new SkyTerrainFunction(islandTerrain, layout), 4, 8), DensityFunctions.beardifier()
		);
		this.finalDensity = DensityFunctions.max(router.finalDensity(), islands);
		this.parameters = parameters(router);
		this.climate = new DensityFunction[parameters.length];
		for (int i = 0; i < parameters.length; i++) {
			climate[i] = new SkyClimateFunction(parameters[i], islandClimate[i], layout);
		}
	}

	/** The biome parameters of a router, in {@link SkyLayout} parameter order. */
	static DensityFunction[] parameters(NoiseRouter router) {
		return new DensityFunction[] {router.temperature(), router.vegetation(), router.continents(), router.erosion(), router.depth(), router.ridges()};
	}

	/** The replacement for a function, or the function itself. Called for every sampler request. */
	public DensityFunction rewrite(DensityFunction function) {
		if (router.finalDensity().equals(function)) {
			return finalDensity;
		}
		for (int i = 0; i < parameters.length; i++) {
			if (parameters[i].equals(function)) {
				return climate[i];
			}
		}
		return function;
	}
}
