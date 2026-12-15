package com.skyarchipelago.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.skyarchipelago.worldgen.SkyLayout;
import com.skyarchipelago.worldgen.SkyRandomState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Keeps carvers (the old cave and canyon carvers) out of the sky islands, so islands never get caves.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {
	@ModifyVariable(method = "applyCarvingMask", at = @At("HEAD"), argsOnly = true)
	private CarvingMask.Filter skyArchipelago$protectIslands(
		CarvingMask.Filter filter,
		@Local(argsOnly = true) ChunkAccess chunk,
		@Local(argsOnly = true) RandomState randomState
	) {
		SkyLayout layout = ((SkyRandomState) (Object) randomState).skyArchipelago$layout();
		if (layout == null) {
			return filter;
		}
		ChunkPos pos = chunk.getPos();
		int minX = pos.getMinBlockX();
		int minZ = pos.getMinBlockZ();
		return (x, y, z) -> (filter == null || filter.test(x, y, z)) && !layout.isInsideIsland(minX + x, y, minZ + z);
	}
}
