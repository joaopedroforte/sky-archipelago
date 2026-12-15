package com.skyarchipelago.worldgen;

/**
 * Implemented on Minecraft's DensityFunctionCompiler by a mixin. When a rule is set, every top level
 * density function is passed through it right before it gets compiled.
 */
public interface SkyCompilerHook {
	void skyArchipelago$setRewriteRule(SkyRewriteRule rule);
}
