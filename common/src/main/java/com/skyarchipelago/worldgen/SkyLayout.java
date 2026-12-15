package com.skyarchipelago.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import org.jspecify.annotations.Nullable;

/**
 * Decides where the floating islands are and what shape they have.
 *
 * <p>The world is split into square cells. A cell usually holds one main island and a few smaller
 * ones around it, each placed so it never leaves the cell and never overlaps another island, which
 * keeps every lookup inside a single cell. Each island:
 * <ul>
 *   <li>is a piece of the vanilla world taken from a random far away place, so its terrain looks like
 *       vanilla terrain and its biome is rolled independently from its neighbours;</li>
 *   <li>has its highest point at a random height between {@link #TOP_MIN} and {@link #TOP_MAX}, so the
 *       islands float in many different layers;</li>
 *   <li>is pushed higher when the ground below is too close, and left out when there is no room;</li>
 *   <li>has an irregular outline and a rocky underside that tapers down towards the middle.</li>
 * </ul>
 *
 * <p>Everything is a pure function of the seed, so any cell can be rebuilt at any time on any thread.
 */
public final class SkyLayout {
	/** Width of a cell, in blocks. */
	static final int CELL = 384;
	/** Free space kept between an island and the border of its cell. */
	private static final int CELL_MARGIN = 8;
	/** Blocks past the edge of an island that still take its biome. */
	static final int BIOME_MARGIN = 6;
	private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
	/** Chance for a cell to hold a main island. */
	private static final double MAIN_CHANCE = 0.8;
	/** Range of the main island radius. */
	private static final double MAIN_MIN_RADIUS = 24.0;
	private static final double MAIN_MAX_RADIUS = 80.0;
	/** Range of the small island radius. */
	private static final double SMALL_MIN_RADIUS = 7.0;
	private static final double SMALL_MAX_RADIUS = 22.0;
	/** Range of the height of the highest point of an island. */
	static final int TOP_MIN = 150;
	static final int TOP_MAX = 245;
	/** Islands that would have to be lifted above this to clear the ground are left out. */
	private static final int TOP_LIMIT = 256;
	/** Nothing is placed above this height. */
	static final int MAX_TOP = 300;
	/** Minimum free space between the ground and the lowest point of an island. */
	private static final int GROUND_CLEARANCE = 28;
	/** Islands are made of vanilla terrain taken from up to this many blocks away. */
	private static final int SHIFT_RANGE = 1_000_000;
	/** Vertical range sampled to measure terrain heights. */
	private static final int PROBE_MIN_Y = -64;
	private static final int PROBE_LEVELS = 49;
	/** Cells kept in memory before the cache is emptied. */
	private static final int CACHE_LIMIT = 4096;

	/** Largest factor the edge noise can stretch a blob by, detail included. */
	static final double MAX_EDGE = 1.42;
	/** Blocks of rock always kept under the lowest point of the surface. */
	static final double UNDERSIDE_GAP = 3.0;
	/** Part of the island (in mask units) over which the surface bends down towards the edge. */
	private static final double RIM_WIDTH = 0.28;
	/** How much the surface sinks at the very edge, in density units. */
	private static final double RIM_DROP = 0.8;
	/** Extra sinking at the edge for every block the surface is above its lowest point. */
	private static final double RIM_SLOPE = 0.6;
	/** Density gained per block below the underside, close to the vanilla terrain gradient. */
	private static final double UNDERSIDE_GRADIENT = 0.12;

	/** Order of the biome parameters, the same as in the noise router. */
	public static final int TEMPERATURE = 0;
	public static final int VEGETATION = 1;
	public static final int CONTINENTS = 2;
	public static final int EROSION = 3;
	public static final int DEPTH = 4;
	public static final int RIDGES = 5;
	static final int PARAMETERS = 6;

	private final long seed;
	/** Compiles functions with the dimension's compiler, so they see the same world as generation. */
	private final Function<DensityFunction, DensitySampler> samplers;
	/** Cave-free terrain of the dimension, used to keep islands clear of the ground. */
	private final DensityFunction groundTerrain;
	/** Cave-free terrain of the island world, used to place islands vertically. */
	private final DensityFunction islandTerrain;
	/** Biome parameters of the island world (null for depth, which is fixed at the surface). */
	private final @Nullable DensityFunction[] islandClimate;

	private final SimplexNoise edgeNoise;
	private final SimplexNoise warpNoise;
	private final SimplexNoise detailNoise;
	private final SimplexNoise undersideNoise;

	private final Map<Long, SkyIsland[]> cells = new ConcurrentHashMap<>();

	SkyLayout(long seed, Function<DensityFunction, DensitySampler> samplers, DensityFunction groundTerrain, DensityFunction islandTerrain, @Nullable DensityFunction[] islandClimate) {
		this.seed = seed;
		this.samplers = samplers;
		this.groundTerrain = groundTerrain;
		this.islandTerrain = islandTerrain;
		this.islandClimate = islandClimate;
		this.edgeNoise = new SimplexNoise(new XoroshiroRandomSource(seed ^ 0x536B794564676531L));
		this.warpNoise = new SimplexNoise(new XoroshiroRandomSource(seed ^ 0x536B795761727032L));
		this.detailNoise = new SimplexNoise(new XoroshiroRandomSource(seed ^ 0x536B794465746C33L));
		this.undersideNoise = new SimplexNoise(new XoroshiroRandomSource(seed ^ 0x536B79556E646534L));
	}

	/**
	 * The island at a column.
	 *
	 * @param mask how far inside the outline the column is: 0 at the edge, about 1 in the middle
	 */
	public record Spot(SkyIsland island, SkyIsland.Placement placement, double mask) {
	}

	// ------------------------------------------------------------------------------------------
	// Queries used while generating terrain. These run very often, so they are kept cheap.
	// ------------------------------------------------------------------------------------------

	/** The island covering a column, or null when the column is open sky. */
	public @Nullable Spot spotAt(int x, int z) {
		for (SkyIsland island : cell(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL))) {
			double mask = mask(island, x, z);
			if (mask > 0.0) {
				return spot(island, mask);
			}
		}
		return null;
	}

	/**
	 * The island covering a column or reaching to within some blocks of it. Biomes use a small margin
	 * because they are sampled every 4 blocks, so the edge of an island never takes the biome below.
	 */
	public @Nullable Spot spotNear(int x, int z, int margin) {
		for (SkyIsland island : cell(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL))) {
			double mask = mask(island, x, z);
			if (mask > 0.0) {
				return spot(island, mask);
			}
			if (mask == Double.NEGATIVE_INFINITY) {
				continue;
			}
			// Edges can be steep, so the margin is measured in blocks around the column.
			for (int distance = margin / 2; distance <= margin; distance += margin / 2) {
				for (int[] direction : DIRECTIONS) {
					if (mask(island, x + direction[0] * distance, z + direction[1] * distance) > 0.0) {
						return spot(island, mask);
					}
				}
			}
		}
		return null;
	}

	private @Nullable Spot spot(SkyIsland island, double mask) {
		SkyIsland.Placement placement = placement(island);
		return placement.present() ? new Spot(island, placement, mask) : null;
	}

	/** True when a block lies within the space taken by an island (used to keep carvers out). */
	public boolean isInsideIsland(int x, int y, int z) {
		if (y < 32) {
			return false;
		}
		Spot spot = spotAt(x, z);
		return spot != null && y >= spot.placement().bottomMin() - 2;
	}

	/**
	 * Final island density at a block.
	 *
	 * @param top density of the island world's own terrain at this block (positive means solid)
	 */
	float density(Spot spot, int x, int y, int z, float top) {
		SkyIsland island = spot.island();
		SkyIsland.Placement placement = spot.placement();
		double mask = Math.min(1.0, spot.mask());

		// The surface bends down towards the edge, more where it stands higher, so the edge is low
		// and rounded instead of a tall wall.
		double rim = 1.0 - smooth(mask / RIM_WIDTH);
		double above = Math.max(0.0, y - placement.low());
		double surface = top - rim * (RIM_DROP + above * RIM_SLOPE);

		// The underside hangs deepest in the middle and rises to meet the surface at the edge, with
		// rocks hanging from it and some roughness so it does not look smooth.
		double hanging = undersideNoise.get(x / 11.0 + island.noiseX, z / 11.0 + island.noiseZ);
		double spikes = hanging > 0.0 ? hanging * hanging * island.spikeDepth * Math.min(1.0, mask * 4.0) : 0.0;
		double bottomY = placement.low() - UNDERSIDE_GAP - island.thickness * Math.pow(mask, 0.6) - spikes;
		double rough = 0.3 * undersideNoise.get(x / 14.0 + island.noiseZ, y / 9.0, z / 14.0 + island.noiseX);
		double underside = (y - bottomY) * UNDERSIDE_GRADIENT + rough;

		double density = Math.min(surface, underside);
		if (y > MAX_TOP - 16) {
			density -= (y - (MAX_TOP - 16)) * 0.1;
		}
		return (float) Math.max(-1.0, Math.min(1.5, density));
	}

	/**
	 * How far inside an island's outline a column is: positive inside, about 1 in the middle,
	 * 0 at the edge, negative outside and negative infinity far away from the island.
	 */
	double mask(SkyIsland island, int x, int z) {
		double dx = x - island.centerX;
		double dz = z - island.centerZ;
		if (dx * dx + dz * dz >= island.extent * island.extent) {
			return Double.NEGATIVE_INFINITY;
		}
		// Warping bends the whole outline a little, so the blobs do not look like ellipses.
		double warpScale = 0.7 / island.radius;
		double wx = x + island.warp * warpNoise.get(x * warpScale + island.noiseX, z * warpScale + island.noiseZ);
		double wz = z + island.warp * warpNoise.get(x * warpScale + island.noiseZ + 300.0, z * warpScale + island.noiseX + 300.0);

		double best = Double.NEGATIVE_INFINITY;
		for (SkyIsland.Blob blob : island.blobs) {
			double px = wx - blob.x();
			double pz = wz - blob.z();
			double u = (px * blob.cos() + pz * blob.sin()) / (blob.radius() * blob.stretch());
			double v = (pz * blob.cos() - px * blob.sin()) / (blob.radius() / blob.stretch());
			double d = Math.sqrt(u * u + v * v);
			// Far outside this blob: it cannot bring the column inside the island, even with the margin.
			if (d >= 2.0 * MAX_EDGE) {
				continue;
			}
			// The radius changes with the direction: a few broad bulges and some smaller bays.
			double nx = d > 1.0E-6 ? u / d : 1.0;
			double nz = d > 1.0E-6 ? v / d : 0.0;
			double edge = 1.0
				+ 0.2 * edgeNoise.get(nx * 1.1 + island.noiseX, nz * 1.1 + island.noiseZ)
				+ 0.1 * edgeNoise.get(nx * 2.7 + island.noiseZ + 100.0, nz * 2.7 + island.noiseX + 100.0);
			best = Math.max(best, 1.0 - d / edge);
		}
		// Fine detail so the coastline is never smooth.
		return best + 0.05 * detailNoise.get(x / 7.0 + island.noiseX, z / 7.0 + island.noiseZ);
	}

	// ------------------------------------------------------------------------------------------
	// Vertical placement and biome, worked out once per island.
	// ------------------------------------------------------------------------------------------

	private SkyIsland.Placement placement(SkyIsland island) {
		SkyIsland.Placement placement = island.placement;
		if (placement == null) {
			synchronized (island) {
				placement = island.placement;
				if (placement == null) {
					placement = place(island);
					island.placement = placement;
				}
			}
		}
		return placement;
	}

	/**
	 * Measures the island's own terrain and the ground below it, then lifts the island so its
	 * highest point reaches its target height while staying well clear of the ground.
	 */
	private SkyIsland.Placement place(SkyIsland island) {
		// Both terrains are sampled on a grid covering the island, every 16 blocks across and every
		// 8 blocks up, which is the vanilla cell height.
		int minX = Math.floorDiv((int) Math.floor(island.centerX - island.extent), 16) * 16;
		int minZ = Math.floorDiv((int) Math.floor(island.centerZ - island.extent), 16) * 16;
		int size = (int) Math.ceil(2.0 * island.extent / 16.0) + 2;
		DensityVolume ground = new DensityVolume(size, PROBE_LEVELS, size, minX, PROBE_MIN_Y, minZ, 16, 8, 16);
		DensityVolume terrain = new DensityVolume(size, PROBE_LEVELS, size, minX + island.shiftX, PROBE_MIN_Y, minZ + island.shiftZ, 16, 8, 16);
		DensityBuffer groundValues = DensityBuffer.createUnpooled(ground.size());
		DensityBuffer terrainValues = DensityBuffer.createUnpooled(terrain.size());
		samplers.apply(groundTerrain).sampleVolume(SamplerContext.builder().enableCaches().build(), groundValues, ground);
		samplers.apply(islandTerrain).sampleVolume(SamplerContext.builder().enableCaches().build(), terrainValues, terrain);

		double highest = Double.NEGATIVE_INFINITY;
		double lowest = Double.POSITIVE_INFINITY;
		double groundHighest = Double.NEGATIVE_INFINITY;
		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				double mask = mask(island, ground.blockX(x), ground.blockZ(z));
				if (mask > -0.5) {
					groundHighest = Math.max(groundHighest, surfaceOf(groundValues, ground, x, z));
				}
				if (mask > 0.0) {
					double height = surfaceOf(terrainValues, terrain, x, z);
					highest = Math.max(highest, height);
					lowest = Math.min(lowest, height);
				}
			}
		}
		if (highest == Double.NEGATIVE_INFINITY) {
			return SkyIsland.Placement.ABSENT;
		}

		int shiftY = floorTo8(island.topTarget - highest);
		int low = (int) Math.floor(lowest) + shiftY;
		int bottomMin = (int) Math.floor(low - island.depthBelowSurface());
		double missing = groundHighest + GROUND_CLEARANCE - bottomMin;
		if (missing > 0.0) {
			int lift = ceilTo8(missing);
			shiftY += lift;
			low += lift;
			bottomMin += lift;
		}
		if (highest + shiftY > TOP_LIMIT) {
			return SkyIsland.Placement.ABSENT;
		}

		// One set of biome parameters for the whole island, read at its centre, so every island
		// has a single biome of its own.
		float[] climate = new float[PARAMETERS];
		for (int i = 0; i < PARAMETERS; i++) {
			DensityFunction function = islandClimate[i];
			climate[i] = function == null ? 0.0F
				: samplers.apply(function).sampleValue(SamplerContext.EMPTY_UNCACHED, island.centerX + island.shiftX, 0, island.centerZ + island.shiftZ);
		}
		return new SkyIsland.Placement(true, shiftY, low, bottomMin, climate);
	}

	/** Height of the highest solid point of a sampled column, between the 8 block levels. */
	private static double surfaceOf(DensityBuffer values, DensityVolume volume, int x, int z) {
		for (int y = volume.sizeY() - 1; y >= 0; y--) {
			float value = values.get(volume.indexUnchecked(x, y, z));
			if (value > 0.0F) {
				if (y == volume.sizeY() - 1) {
					return volume.blockY(y);
				}
				float above = values.get(volume.indexUnchecked(x, y + 1, z));
				return volume.blockY(y) + volume.stepBlockY() * value / (value - above);
			}
		}
		return Double.NEGATIVE_INFINITY;
	}

	// ------------------------------------------------------------------------------------------
	// Cells.
	// ------------------------------------------------------------------------------------------

	private SkyIsland[] cell(int cellX, int cellZ) {
		long key = ((long) cellX << 32) | (cellZ & 0xFFFFFFFFL);
		SkyIsland[] islands = cells.get(key);
		if (islands == null) {
			if (cells.size() >= CACHE_LIMIT) {
				cells.clear();
			}
			islands = buildCell(cellX, cellZ);
			SkyIsland[] previous = cells.putIfAbsent(key, islands);
			if (previous != null) {
				islands = previous;
			}
		}
		return islands;
	}

	/** Scatters the islands of one cell: usually a main island with a few small ones around it. */
	private SkyIsland[] buildCell(int cellX, int cellZ) {
		RandomSource random = new XoroshiroRandomSource(hash(cellX, cellZ, 0x43454C4CL));
		int minX = cellX * CELL + CELL_MARGIN;
		int minZ = cellZ * CELL + CELL_MARGIN;
		int room = CELL - 2 * CELL_MARGIN;
		List<SkyIsland> islands = new ArrayList<>();

		SkyIsland main = null;
		if (random.nextDouble() < MAIN_CHANCE) {
			double radius = MAIN_MIN_RADIUS + (MAIN_MAX_RADIUS - MAIN_MIN_RADIUS) * Math.pow(random.nextDouble(), 1.3);
			main = createIsland(random, 0.0, 0.0, radius, random.nextInt(3));
			// Move it to a random spot where it fits inside the cell.
			double free = room - 2.0 * main.extent;
			if (free > 0.0) {
				main = moved(main, minX + main.extent + random.nextDouble() * free, minZ + main.extent + random.nextDouble() * free);
				islands.add(main);
			} else {
				main = null;
			}
		}

		// Small islands, clustered around the main island when there is one.
		int small = main == null ? 1 + random.nextInt(3) : random.nextInt(4);
		for (int i = 0; i < small; i++) {
			double radius = SMALL_MIN_RADIUS + (SMALL_MAX_RADIUS - SMALL_MIN_RADIUS) * random.nextDouble();
			SkyIsland island = createIsland(random, 0.0, 0.0, radius, random.nextDouble() < 0.3 ? 1 : 0);
			for (int attempt = 0; attempt < 16; attempt++) {
				double x;
				double z;
				if (main != null) {
					double angle = random.nextDouble() * Math.PI * 2.0;
					double distance = main.extent + island.extent + 4.0 + random.nextDouble() * 48.0;
					x = main.centerX + Math.cos(angle) * distance;
					z = main.centerZ + Math.sin(angle) * distance;
				} else {
					x = minX + island.extent + random.nextDouble() * (room - 2.0 * island.extent);
					z = minZ + island.extent + random.nextDouble() * (room - 2.0 * island.extent);
				}
				if (fits(x, z, island.extent, minX, minZ, room, islands)) {
					islands.add(moved(island, x, z));
					break;
				}
			}
		}
		return islands.toArray(new SkyIsland[0]);
	}

	/** True when a circle lies inside the cell and does not touch any island already placed. */
	private static boolean fits(double x, double z, double extent, int minX, int minZ, int room, List<SkyIsland> islands) {
		if (x - extent < minX || z - extent < minZ || x + extent > minX + room || z + extent > minZ + room) {
			return false;
		}
		for (SkyIsland other : islands) {
			if (Math.hypot(x - other.centerX, z - other.centerZ) < extent + other.extent + 4.0) {
				return false;
			}
		}
		return true;
	}

	/** Rolls a new island centred on a position, made of a main blob and some lobes. */
	private SkyIsland createIsland(RandomSource random, double x, double z, double radius, int lobes) {
		SkyIsland.Blob[] blobs = new SkyIsland.Blob[1 + lobes];
		blobs[0] = blob(random, x, z, radius);
		for (int i = 1; i < blobs.length; i++) {
			double angle = random.nextDouble() * Math.PI * 2.0;
			double distance = radius * (0.45 + 0.35 * random.nextDouble());
			blobs[i] = blob(random, x + Math.cos(angle) * distance, z + Math.sin(angle) * distance, radius * (0.35 + 0.25 * random.nextDouble()));
		}
		int shiftX = (random.nextInt(2 * SHIFT_RANGE / 16 + 1) - SHIFT_RANGE / 16) * 16;
		int shiftZ = (random.nextInt(2 * SHIFT_RANGE / 16 + 1) - SHIFT_RANGE / 16) * 16;
		int topTarget = TOP_MIN + random.nextInt(TOP_MAX - TOP_MIN + 1);
		double thickness = Math.max(6.0, Math.min(44.0, radius * (0.4 + 0.35 * random.nextDouble())));
		double spikeDepth = Math.max(3.0, Math.min(14.0, radius * (0.12 + 0.18 * random.nextDouble())));
		return new SkyIsland((int) Math.round(x), (int) Math.round(z), radius, blobs, radius * 0.12,
			random.nextDouble() * 10000.0, random.nextDouble() * 10000.0, shiftX, shiftZ, topTarget, thickness, spikeDepth);
	}

	private static SkyIsland.Blob blob(RandomSource random, double x, double z, double radius) {
		double angle = random.nextDouble() * Math.PI;
		double stretch = 0.8 + 0.45 * random.nextDouble();
		return new SkyIsland.Blob(x, z, radius, Math.cos(angle), Math.sin(angle), stretch);
	}

	/** The same island moved so its centre is at a new position. */
	private static SkyIsland moved(SkyIsland island, double x, double z) {
		int centerX = (int) Math.round(x);
		int centerZ = (int) Math.round(z);
		int dx = centerX - island.centerX;
		int dz = centerZ - island.centerZ;
		SkyIsland.Blob[] blobs = new SkyIsland.Blob[island.blobs.length];
		for (int i = 0; i < blobs.length; i++) {
			SkyIsland.Blob blob = island.blobs[i];
			blobs[i] = new SkyIsland.Blob(blob.x() + dx, blob.z() + dz, blob.radius(), blob.cos(), blob.sin(), blob.stretch());
		}
		return new SkyIsland(centerX, centerZ, island.radius, blobs, island.warp, island.noiseX, island.noiseZ,
			island.shiftX, island.shiftZ, island.topTarget, island.thickness, island.spikeDepth);
	}

	// ------------------------------------------------------------------------------------------
	// Small math helpers.
	// ------------------------------------------------------------------------------------------

	private long hash(int x, int z, long salt) {
		long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ (salt * 0x165667B19E3779F9L);
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		return h ^ (h >>> 31);
	}

	private static int floorTo8(double value) {
		return (int) Math.floor(value / 8.0) * 8;
	}

	private static int ceilTo8(double value) {
		return (int) Math.ceil(value / 8.0) * 8;
	}

	private static double smooth(double t) {
		double v = Math.max(0.0, Math.min(1.0, t));
		return v * v * (3.0 - 2.0 * v);
	}
}
