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
 * Wraps one of the biome parameters of the noise router. Inside an island (from just under its
 * underside up to the sky) the parameter takes the island's own fixed value, so every island has a
 * single biome of its own. Everywhere else the vanilla value is used unchanged.
 *
 * <p>Created at runtime only and never saved, so it has no codec.
 */
public record SkyClimateFunction(DensityFunction input, SkyLayout layout, int parameter) implements DensityFunction {
	@Override
	public DensitySampler compileSampler(DensityFunction.CompileContext context) {
		return new Sampler(input.compileSampler(context), layout, parameter);
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		DensityFunction rewritten = rule.rewrite(input);
		return rewritten == input ? this : new SkyClimateFunction(rewritten, layout, parameter);
	}

	@Override
	public Interval range() {
		// Island values come from the same noises, tamed into narrower ranges; depth is fixed at 0.
		return Interval.encapsulating(input.range(), Interval.ofExact(0.0F));
	}

	@Override
	public @DensityFunction.Axes int domainAxes() {
		return ALL_AXES;
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		throw new UnsupportedOperationException("Sky Archipelago density functions are created at runtime and are never encoded");
	}

	private record Sampler(DensitySampler input, SkyLayout layout, int parameter) implements DensitySampler {
		@Override
		public float sampleValue(SamplerContext context, int x, int y, int z) {
			SkyLayout.Spot spot = layout.spotNear(x, z, SkyLayout.BIOME_MARGIN);
			if (spot != null && covers(spot, y)) {
				return spot.placement().climate()[parameter];
			}
			return input.sampleValue(context, x, y, z);
		}

		@Override
		public void sampleVolume(SamplerContext context, DensityBuffer output, DensityVolume volume) {
			input.sampleVolume(context, output, volume);
			for (int z = 0; z < volume.sizeZ(); z++) {
				for (int x = 0; x < volume.sizeX(); x++) {
					SkyLayout.Spot spot = layout.spotNear(volume.blockX(x), volume.blockZ(z), SkyLayout.BIOME_MARGIN);
					if (spot == null) {
						continue;
					}
					float value = spot.placement().climate()[parameter];
					for (int y = 0; y < volume.sizeY(); y++) {
						if (covers(spot, volume.blockY(y))) {
							output.set(volume.indexUnchecked(x, y, z), value);
						}
					}
				}
			}
		}

		private static boolean covers(SkyLayout.Spot spot, int y) {
			return y >= spot.placement().bottomMin() - 8;
		}
	}
}
