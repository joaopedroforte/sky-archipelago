package com.skyarchipelago.worldgen;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jspecify.annotations.Nullable;

/**
 * Builds the "island world" version of a density function: the same function with the vanilla
 * continentalness, erosion and ridge noises tamed by {@link IslandNoiseFunction}. Every other part
 * (including changes made by other mods or datapacks) is kept exactly as it is.
 */
final class IslandWorldRewrite implements DfRewriteRule {
	// Shared sub-trees are rewritten only once, which keeps the result small and fast to compile.
	private final Map<DensityFunction, DensityFunction> done = new IdentityHashMap<>();

	/** The island world version of a function, kept out of reach of other mods' rewrites. */
	static DensityFunction of(DensityFunction function) {
		return new IslandWorldFunction(new IslandWorldRewrite().rewrite(function));
	}

	@Override
	public DensityFunction rewrite(DensityFunction function) {
		DensityFunction cached = done.get(function);
		if (cached != null) {
			return cached;
		}
		DensityFunction result = rewriteUncached(function);
		done.put(function, result);
		return result;
	}

	private DensityFunction rewriteUncached(DensityFunction function) {
		// Follow references such as "minecraft:overworld/continents" to their actual definition.
		DensityFunction resolved = DfRewriteRule.INLINE_REFERENCE.rewrite(function);
		if (resolved != function) {
			return rewrite(resolved);
		}
		if (function instanceof IslandNoiseFunction) {
			return function;
		}
		if (function instanceof NoiseFunction noise) {
			IslandNoiseFunction.Mode mode = modeOf(noise.noise());
			return mode == null ? noise : new IslandNoiseFunction(noise, mode);
		}
		return function.rewriteChildren(this);
	}

	private static IslandNoiseFunction.@Nullable Mode modeOf(Holder<NormalNoise> noise) {
		if (noise.is(Noises.CONTINENTALNESS) || noise.is(Noises.CONTINENTALNESS_LARGE)) {
			return IslandNoiseFunction.Mode.CONTINENTS;
		}
		if (noise.is(Noises.EROSION) || noise.is(Noises.EROSION_LARGE)) {
			return IslandNoiseFunction.Mode.EROSION;
		}
		if (noise.is(Noises.RIDGE)) {
			return IslandNoiseFunction.Mode.RIDGES;
		}
		return null;
	}
}
