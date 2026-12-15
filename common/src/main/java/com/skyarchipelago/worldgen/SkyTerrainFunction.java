package com.skyarchipelago.worldgen;

import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;

/**
 * Density of the sky islands. Inside an island the vanilla terrain (without caves) of the island's own
 * world is sampled, moved up into the sky, and shaped by the island outline and underside. Everywhere
 * else the result is a constant negative value, so the rest of the world is left to vanilla.
 *
 * <p>Created at runtime only and never saved, so it has no codec.
 */
public record SkyTerrainFunction(DensityFunction input, SkyLayout layout) implements DensityFunction {
	/** Density outside the islands: always air, and always lower than the vanilla density. */
	static final float OUTSIDE = -1.0F;

	@Override
	public DensitySampler compileSampler(DensityFunction.CompileContext context) {
		return new Sampler(input.compileSampler(context), layout);
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		DensityFunction rewritten = rule.rewrite(input);
		return rewritten == input ? this : new SkyTerrainFunction(rewritten, layout);
	}

	@Override
	public Interval range() {
		return Interval.of(OUTSIDE, 1.5F);
	}

	@Override
	public @DensityFunction.Axes int domainAxes() {
		return ALL_AXES;
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		throw new UnsupportedOperationException("Sky Archipelago density functions are created at runtime and are never encoded");
	}

	private record Sampler(DensitySampler input, SkyLayout layout) implements DensitySampler {
		@Override
		public float sampleValue(SamplerContext context, int x, int y, int z) {
			SkyLayout.Spot spot = layout.spotAt(x, z);
			if (spot == null || !spot.placement().holds(y)) {
				return OUTSIDE;
			}
			SkyIsland island = spot.island();
			float top = input.sampleValue(context, x + island.shiftX, y - spot.placement().shiftY(), z + island.shiftZ);
			return layout.density(spot, x, y, z, top);
		}

		@Override
		public void sampleVolume(SamplerContext context, DensityBuffer output, DensityVolume volume) {
			output.fill(OUTSIDE);
			int sizeX = volume.sizeX();
			int sizeZ = volume.sizeZ();
			SkyLayout.Spot[] spots = new SkyLayout.Spot[sizeX * sizeZ];
			List<SkyIsland> islands = new ArrayList<>(2);
			for (int z = 0; z < sizeZ; z++) {
				for (int x = 0; x < sizeX; x++) {
					SkyLayout.Spot spot = layout.spotAt(volume.blockX(x), volume.blockZ(z));
					spots[x + z * sizeX] = spot;
					if (spot != null && !islands.contains(spot.island())) {
						islands.add(spot.island());
					}
				}
			}
			for (SkyIsland island : islands) {
				sampleIsland(context, output, volume, spots, island);
			}
		}

		/** Samples the island world over the columns of one island, moved by its offsets, then shapes it. */
		private void sampleIsland(SamplerContext context, DensityBuffer output, DensityVolume volume, SkyLayout.Spot[] spots, SkyIsland island) {
			int sizeX = volume.sizeX();
			SkyIsland.Placement placement = null;
			int minX = Integer.MAX_VALUE;
			int minZ = Integer.MAX_VALUE;
			int maxX = Integer.MIN_VALUE;
			int maxZ = Integer.MIN_VALUE;
			for (int z = 0; z < volume.sizeZ(); z++) {
				for (int x = 0; x < sizeX; x++) {
					SkyLayout.Spot spot = spots[x + z * sizeX];
					if (spot != null && spot.island() == island) {
						placement = spot.placement();
						minX = Math.min(minX, x);
						minZ = Math.min(minZ, z);
						maxX = Math.max(maxX, x);
						maxZ = Math.max(maxZ, z);
					}
				}
			}
			// Only the heights the island can reach are sampled.
			int minY = -1;
			int maxY = -1;
			for (int y = 0; y < volume.sizeY(); y++) {
				if (placement.holds(volume.blockY(y))) {
					if (minY < 0) {
						minY = y;
					}
					maxY = y;
				}
			}
			if (minY < 0) {
				return;
			}

			DensityVolume shifted = new DensityVolume(
				maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1,
				volume.blockX(minX) + island.shiftX, volume.blockY(minY) - placement.shiftY(), volume.blockZ(minZ) + island.shiftZ,
				volume.stepBlockX(), volume.stepBlockY(), volume.stepBlockZ()
			);
			try (ScopedDensityBuffer terrain = context.acquireBuffer(shifted)) {
				input.sampleVolume(context, terrain, shifted);
				for (int z = minZ; z <= maxZ; z++) {
					for (int x = minX; x <= maxX; x++) {
						SkyLayout.Spot spot = spots[x + z * sizeX];
						if (spot == null || spot.island() != island) {
							continue;
						}
						int blockX = volume.blockX(x);
						int blockZ = volume.blockZ(z);
						for (int y = minY; y <= maxY; y++) {
							float top = terrain.get(shifted.indexUnchecked(x - minX, y - minY, z - minZ));
							output.set(volume.indexUnchecked(x, y, z), layout.density(spot, blockX, volume.blockY(y), blockZ, top));
						}
					}
				}
			}
		}
	}
}
