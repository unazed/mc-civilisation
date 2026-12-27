package dev.concord.visuals;

import net.neoforged.neoforge.common.ModConfigSpec;

/** The addon's client settings (config/concord_visuals-client.toml). */
public final class VisualsConfig {
    private VisualsConfig() {
    }

    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue PLUMES = B
            .comment("Draw smoke from chimneys, from the flow, heat and smoke the flue works out.")
            .define("plumes", true);
    public static final ModConfigSpec.BooleanValue HAZE = B
            .comment("Air shimmering over hot fireboxes, ovens and chimney mouths.")
            .define("heatHaze", true);
    public static final ModConfigSpec.IntValue STEPS = B
            .comment("Samples along each ray through a plume: more is smoother and costs more.")
            .defineInRange("plumeSteps", 24, 12, 96);
    public static final ModConfigSpec.DoubleValue SCALE = B
            .comment("Plumes are drawn at this fraction of the screen's size and stretched over it: 0.5 is a quarter of the pixels.")
            .defineInRange("plumeResolution", 0.5, 0.25, 1.0);
    public static final ModConfigSpec.BooleanValue PARTICLES = B
            .comment("Use plain smoke particles instead of the volumetric plume. With a shaderpack on (Iris), particles are used anyway.")
            .define("particlesOnly", false);
    public static final ModConfigSpec.IntValue MUSIC_LEAST = B
            .comment("The fewest minutes of quiet after a piece of music in a world, before the next.")
            .defineInRange("musicGapLeast", 5, 0, 60);
    public static final ModConfigSpec.IntValue MUSIC_MOST = B
            .comment("The most minutes of quiet after one. 0 leaves music to the game (10 to 20 minutes).")
            .defineInRange("musicGapMost", 10, 0, 60);

    public static final ModConfigSpec SPEC = B.build();
}
