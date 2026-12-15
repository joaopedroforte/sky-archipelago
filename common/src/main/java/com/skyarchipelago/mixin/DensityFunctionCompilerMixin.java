package com.skyarchipelago.mixin;

import com.skyarchipelago.worldgen.SkyCompilerHook;
import com.skyarchipelago.worldgen.SkyRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctionCompiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Lets a dimension with sky islands replace some top level density functions when a sampler is
 * requested. The replacements are fixed objects, so Minecraft still caches one sampler for each.
 * This runs before compilation, where other world generation mods (such as Legacy Islands) apply
 * their own rewrites, so their changes reach the ground below the islands whatever the mod order.
 * Dimensions without islands never set a rule and are not affected at all.
 */
@Mixin(DensityFunctionCompiler.class)
public abstract class DensityFunctionCompilerMixin implements SkyCompilerHook {
	@Unique
	private volatile SkyRewriteRule skyArchipelago$rule;

	@Override
	public void skyArchipelago$setRewriteRule(SkyRewriteRule rule) {
		this.skyArchipelago$rule = rule;
	}

	@ModifyVariable(method = "getSampler", at = @At("HEAD"), argsOnly = true)
	private DensityFunction skyArchipelago$rewrite(DensityFunction function) {
		SkyRewriteRule rule = this.skyArchipelago$rule;
		return rule == null ? function : rule.rewrite(function);
	}
}
