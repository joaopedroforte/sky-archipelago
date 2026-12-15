package com.skyarchipelago.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;

/**
 * Holds a function of the island world and keeps other mods out of it.
 *
 * <p>Mods that reshape the overworld (such as Legacy Islands) rewrite every density function before
 * it is compiled. The ground below the sky islands should follow them, but the islands themselves
 * should not, or they would change shape and biome. Minecraft's own optimisations (inlining,
 * caches, axis slicing) still reach inside, which compiling needs; rules from anywhere else see this
 * function as a leaf.
 *
 * <p>Created at runtime only and never saved, so it has no codec.
 */
public record IslandWorldFunction(DensityFunction input) implements DensityFunction {
	@Override
	public DensitySampler compileSampler(DensityFunction.CompileContext context) {
		return input.compileSampler(context);
	}

	@Override
	public DensityFunction rewriteChildren(DfRewriteRule rule) {
		if (!isMinecraftRule(rule)) {
			return this;
		}
		DensityFunction rewritten = rule.rewrite(input);
		return rewritten == input ? this : new IslandWorldFunction(rewritten);
	}

	private static boolean isMinecraftRule(DfRewriteRule rule) {
		return rule.getClass().getName().startsWith("net.minecraft.");
	}

	@Override
	public Interval range() {
		return input.range();
	}

	@Override
	public @DensityFunction.Axes int domainAxes() {
		return input.domainAxes();
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		throw new UnsupportedOperationException("Sky Archipelago density functions are created at runtime and are never encoded");
	}
}
