package com.awesomeshot5051.easyfarms.registry;

import com.awesomeshot5051.easyfarms.EasyFarms;
import com.awesomeshot5051.easyfarms.platform.Services;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.StatFormatter;
import net.minecraft.stats.Stats;

import java.util.function.Supplier;

/**
 * Vanilla statistics (the Statistics screen, General tab): items made and cycles finished by the farms the player last opened. A farm credits
 * the last player who opened it, so a farm that runs while its owner is online counts for them.
 */
public final class ModStats {
    private ModStats() {
    }

    public static final Supplier<ResourceLocation> ITEMS_FARMED = Services.PLATFORM.register(Registries.CUSTOM_STAT, "items_farmed", () -> EasyFarms.id("items_farmed"));
    public static final Supplier<ResourceLocation> CYCLES_RUN = Services.PLATFORM.register(Registries.CUSTOM_STAT, "farm_cycles", () -> EasyFarms.id("farm_cycles"));

    public static void init() {
        // class load registers the stats
    }

    private static boolean created;

    /** Creates the Stat objects the Statistics screen lists. Runs after registration (the stat's name needs its registry id). */
    public static synchronized void bootstrap() {
        if (created) return;
        created = true;
        Stats.CUSTOM.get(ITEMS_FARMED.get(), StatFormatter.DEFAULT);
        Stats.CUSTOM.get(CYCLES_RUN.get(), StatFormatter.DEFAULT);
    }

    public static void award(ServerPlayer player, long items) {
        bootstrap();
        if (items > 0) player.awardStat(ITEMS_FARMED.get(), (int) Math.min(items, Integer.MAX_VALUE));
        player.awardStat(CYCLES_RUN.get());
    }
}
