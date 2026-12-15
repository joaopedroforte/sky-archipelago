package com.skyarchipelago.worldgen;

import net.minecraft.world.level.levelgen.densityfunction.DensityFunctionCompiler;
import org.jspecify.annotations.Nullable;

/**
 * Implemented on Minecraft's RandomState by a mixin. Gives access to its density function compiler
 * and remembers the island layout of the dimension, if it has one.
 */
public interface SkyRandomState {
	DensityFunctionCompiler skyArchipelago$compiler();

	@Nullable SkyLayout skyArchipelago$layout();

	void skyArchipelago$setLayout(SkyLayout layout);
}
