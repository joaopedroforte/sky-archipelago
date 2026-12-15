package com.skyarchipelago.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/**
 * Tames one of the vanilla terrain noises for the island world: islands are always land, never
 * ocean, beach or river, and never tall enough to leave the sky.
 *
 * <p>Created at runtime only and never saved, so it has no codec.
 */
public record IslandNoiseFunction(DensityFunction input, Mode mode) implements DensityFunction {
	public enum Mode {
		/** Continentalness: always inland, from near the coast to far inland. */
		CONTINENTS,
		/** Erosion: no peaks. */
		EROSION,
		/** Ridges (weirdness): no river valleys, the sign (biome variants) is kept. */
		RIDGES
	}

	static float apply(Mode mode, float value) {
		return switch (mode) {
			case CONTINENTS -> remap(value, -1.0F, 1.0F, -0.05F, 0.55F);
			case EROSION -> remap(value, -1.0F, 1.0F, -0.55F, 1.0F);
			case RIDGES -> Math.copySign(0.08F + 0.92F * Math.min(1.0F, Math.abs(value)), value);
		};
	}

	@Override
	public DensitySampler compileSampler(DensityFunction.CompileContext context) {
		return new Sampler(input.compileSampler(context), mode);
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		DensityFunction rewritten = rule.rewrite(input);
		return rewritten == input ? this : new IslandNoiseFunction(rewritten, mode);
	}

	@Override
	public Interval range() {
		return switch (mode) {
			case CONTINENTS -> Interval.of(-0.05F, 0.55F);
			case EROSION -> Interval.of(-0.55F, 1.0F);
			case RIDGES -> Interval.ofSymmetric(1.0F);
		};
	}

	@Override
	public @DensityFunction.Axes int domainAxes() {
		return input.domainAxes();
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		throw new UnsupportedOperationException("Sky Archipelago density functions are created at runtime and are never encoded");
	}

	private static float remap(float value, float fromMin, float fromMax, float toMin, float toMax) {
		float t = Math.max(0.0F, Math.min(1.0F, (value - fromMin) / (fromMax - fromMin)));
		return toMin + (toMax - toMin) * t;
	}

	private record Sampler(DensitySampler input, Mode mode) implements DensitySampler {
		@Override
		public float sampleValue(SamplerContext context, int x, int y, int z) {
			return apply(mode, input.sampleValue(context, x, y, z));
		}

		@Override
		public void sampleVolume(SamplerContext context, DensityBuffer output, DensityVolume volume) {
			input.sampleVolume(context, output, volume);
			for (int i = 0, size = volume.size(); i < size; i++) {
				output.set(i, apply(mode, output.get(i)));
			}
		}
	}
}
