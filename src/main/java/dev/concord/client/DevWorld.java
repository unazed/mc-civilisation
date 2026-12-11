package dev.concord.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;

/**
 * Development only: when the game starts with -Dconcord.devWorld=true (set by gradlew runClient),
 * skips the title screen and opens the dev world, a creative flat world kept between runs. It's
 * created when missing, or replaced with a fresh one when -Dconcord.freshWorld=true
 * (gradlew runClient -PfreshWorld). `gradlew runTestClient` opens another, "concord-tests", new each
 * launch: the tests' world (dev.md). Does nothing in a normal game.
 */
public final class DevWorld {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NAME = System.getProperty("concord.devWorldName", "concord-dev");
    private static boolean done = !Boolean.getBoolean("concord.devWorld");
    private static final boolean FRESH = Boolean.getBoolean("concord.freshWorld");

    private DevWorld() {
    }

    /** Called every client tick; acts once, the first time the title screen is showing. */
    public static void tick(Minecraft mc) {
        if (done || !(mc.screen instanceof TitleScreen title)) {
            return;
        }
        done = true;
        if (!FRESH && mc.getLevelSource().levelExists(NAME)) {
            // Keep the town from last time; if it won't open, fall back to the title screen.
            mc.createWorldOpenFlows().openWorld(NAME, () -> mc.setScreen(title));
            return;
        }
        try {
            if (mc.getLevelSource().levelExists(NAME)) {
                try (LevelStorageSource.LevelStorageAccess old = mc.getLevelSource().createAccess(NAME)) {
                    old.deleteLevel();
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Couldn't delete the old dev world; loading over it", e);
        }

        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        LevelSettings settings = new LevelSettings(NAME, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                rules, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(NAME, settings, new WorldOptions(0L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                title);
    }
}
