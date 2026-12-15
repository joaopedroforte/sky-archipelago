package com.skyarchipelago.worldgen;

/**
 * One floating island: its outline, how deep its rocky underside hangs, and the part of the vanilla
 * world it is made of.
 *
 * <p>The outline is a union of a few stretched, rotated blobs whose radius changes with the direction,
 * plus a little warping and fine detail, so no two islands share the same shape and none of them looks
 * like a circle or a square. Everything here is picked from the seed when the island's cell is built.
 * The vertical placement depends on the terrain the island is made of and on the ground below it, so
 * it is worked out by {@link SkyLayout} the first time the island is needed.
 */
final class SkyIsland {
	/** One blob of the outline, in block coordinates. */
	record Blob(double x, double z, double radius, double cos, double sin, double stretch) {
	}

	/**
	 * Where the island ended up vertically, worked out from the terrain once.
	 *
	 * @param present   false when there is no room for the island above the ground below it
	 * @param shiftY    vertical offset from the island's own world to the sky
	 * @param low       height of the lowest part of the island's surface
	 * @param bottomMin lowest block the underside can reach
	 * @param climate   the island's biome parameters, in {@link SkyLayout} parameter order
	 */
	record Placement(boolean present, int shiftY, int low, int bottomMin, float[] climate) {
		static final Placement ABSENT = new Placement(false, 0, 0, Integer.MAX_VALUE, new float[0]);

		/** True when a block height can hold part of the island. */
		boolean holds(int y) {
			return y >= bottomMin - 8 && y <= SkyLayout.MAX_TOP;
		}
	}

	final int centerX;
	final int centerZ;
	/** Main radius, used to scale the noises of the outline. */
	final double radius;
	/** No part of the island is further than this from its centre. */
	final double extent;
	final Blob[] blobs;
	/** Largest distance the outline is pushed around by warping. */
	final double warp;
	/** Offsets into the shared noises, so every island gets its own outline and underside. */
	final double noiseX;
	final double noiseZ;
	/** Horizontal offset into the vanilla world the island is made of. */
	final int shiftX;
	final int shiftZ;
	/** Height the highest point of the island aims for. */
	final int topTarget;
	/** How far the underside hangs below the surface at the centre. */
	final double thickness;
	/** How long the hanging rocks of the underside can get. */
	final double spikeDepth;

	volatile Placement placement;

	SkyIsland(int centerX, int centerZ, double radius, Blob[] blobs, double warp, double noiseX, double noiseZ,
		int shiftX, int shiftZ, int topTarget, double thickness, double spikeDepth) {
		this.centerX = centerX;
		this.centerZ = centerZ;
		this.radius = radius;
		this.blobs = blobs;
		this.warp = warp;
		this.noiseX = noiseX;
		this.noiseZ = noiseZ;
		this.shiftX = shiftX;
		this.shiftZ = shiftZ;
		this.topTarget = topTarget;
		this.thickness = thickness;
		this.spikeDepth = spikeDepth;
		this.extent = extentOf(centerX, centerZ, blobs, warp);
	}

	/** Bounding radius of a set of blobs: covers the largest edge noise, detail and warp. */
	static double extentOf(double centerX, double centerZ, Blob[] blobs, double warp) {
		double extent = 0.0;
		for (Blob blob : blobs) {
			double offset = Math.hypot(blob.x - centerX, blob.z - centerZ);
			double longest = blob.radius * Math.max(blob.stretch, 1.0 / blob.stretch);
			extent = Math.max(extent, offset + longest * SkyLayout.MAX_EDGE);
		}
		// Room for the biome margin around the edge.
		return extent + warp + SkyLayout.BIOME_MARGIN + 2.0;
	}

	/** Blocks between the lowest point of the surface and the lowest point of the underside. */
	double depthBelowSurface() {
		return SkyLayout.UNDERSIDE_GAP + thickness + spikeDepth + 3.0;
	}
}
