package com.skyarchipelago.mixin;

import com.skyarchipelago.worldgen.SkyLayout;
import com.skyarchipelago.worldgen.SkyRandomState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctionCompiler;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Exposes the compiler of a RandomState and stores the island layout of its dimension.
 */
@Mixin(RandomState.class)
public abstract class RandomStateMixin implements SkyRandomState {
	@Shadow
	@Final
	private DensityFunctionCompiler densityFunctionCompiler;

	@Unique
	private volatile @Nullable SkyLayout skyArchipelago$layout;

	@Override
	public DensityFunctionCompiler skyArchipelago$compiler() {
		return this.densityFunctionCompiler;
	}

	@Override
	public @Nullable SkyLayout skyArchipelago$layout() {
		return this.skyArchipelago$layout;
	}

	@Override
	public void skyArchipelago$setLayout(SkyLayout layout) {
		this.skyArchipelago$layout = layout;
	}
}
