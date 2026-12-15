package com.skyarchipelago.worldgen;

/**
 * Implemented on Minecraft's DensityFunctionCompiler by a mixin. When a rule is set, every function
 * a sampler is requested for is passed through it first.
 */
public interface SkyCompilerHook {
	void skyArchipelago$setRewriteRule(SkyRewriteRule rule);
}
