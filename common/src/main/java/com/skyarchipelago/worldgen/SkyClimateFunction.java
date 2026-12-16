package com.skyarchipelago.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import org.jspecify.annotations.Nullable;

/**
 * Wraps one of the biome parameters of the noise router. Inside an island (from just under its
 * underside up to the sky) the parameter is read from the island's own world at the same place its
 * terrain comes from, so the biomes on an island follow its terrain exactly as they would in vanilla,
 * and a large island can hold several biomes. Everywhere else the vanilla value is used unchanged.
 *
 * <p>Created at runtime only and never saved, so it has no codec.
 *
 * @param island the parameter in the island world, or null for depth, which is fixed at the surface
 */
public record SkyClimateFunction(DensityFunction input, @Nullable DensityFunction island, SkyLayout layout) implements DensityFunction {
	@Override
	public DensitySampler compileSampler(DensityFunction.CompileContext context) {
		return new Sampler(input.compileSampler(context), island == null ? null : island.compileSampler(context), layout);
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		DensityFunction rewritten = rule.rewrite(input);
		DensityFunction rewrittenIsland = island == null ? null : rule.rewrite(island);
		return rewritten == input && rewrittenIsland == island ? this : new SkyClimateFunction(rewritten, rewrittenIsland, layout);
	}

	@Override
	public Interval range() {
		return Interval.encapsulating(input.range(), island == null ? Interval.ofExact(0.0F) : island.range());
	}

	@Override
	public @DensityFunction.Axes int domainAxes() {
		return ALL_AXES;
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		throw new UnsupportedOperationException("Sky Archipelago density functions are created at runtime and are never encoded");
	}

	private record Sampler(DensitySampler input, @Nullable DensitySampler island, SkyLayout layout) implements DensitySampler {
		@Override
		public float sampleValue(SamplerContext context, int x, int y, int z) {
			SkyLayout.Spot spot = layout.spotNear(x, z, SkyLayout.BIOME_MARGIN);
			if (spot != null && covers(spot, y)) {
				return islandValue(context, spot, x, z);
			}
			return input.sampleValue(context, x, y, z);
		}

		@Override
		public void sampleVolume(SamplerContext context, DensityBuffer output, DensityVolume volume) {
			input.sampleVolume(context, output, volume);
			for (int z = 0; z < volume.sizeZ(); z++) {
				for (int x = 0; x < volume.sizeX(); x++) {
					int blockX = volume.blockX(x);
					int blockZ = volume.blockZ(z);
					SkyLayout.Spot spot = layout.spotNear(blockX, blockZ, SkyLayout.BIOME_MARGIN);
					if (spot == null) {
						continue;
					}
					float value = Float.NaN;
					for (int y = 0; y < volume.sizeY(); y++) {
						if (covers(spot, volume.blockY(y))) {
							if (Float.isNaN(value)) {
								value = islandValue(context, spot, blockX, blockZ);
							}
							output.set(volume.indexUnchecked(x, y, z), value);
						}
					}
				}
			}
		}

		/** The parameter in the island's world. Climate noises do not change with height. */
		private float islandValue(SamplerContext context, SkyLayout.Spot spot, int x, int z) {
			if (island == null) {
				return 0.0F;
			}
			return island.sampleValue(context, x + spot.island().shiftX, 0, z + spot.island().shiftZ);
		}

		private static boolean covers(SkyLayout.Spot spot, int y) {
			return y >= spot.placement().bottomMin() - 8;
		}
	}
}
