package com.skyarchipelago.neoforge;

import com.skyarchipelago.SkyArchipelago;
import net.neoforged.fml.common.Mod;

/**
 * NeoForge entry point. All the work is done by the shared mixins, so nothing needs to be set up here.
 */
@Mod(SkyArchipelago.MOD_ID)
public final class SkyArchipelagoNeoForge {
	public SkyArchipelagoNeoForge() {
		SkyArchipelago.LOGGER.info("Sky Archipelago loaded");
	}
}
