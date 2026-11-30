package dev.concord;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side settings, stored per world in serverconfig/concord-server.toml.
 * Every balance number in Concord should end up here or in a datapack, never hard-coded.
 */
public final class ConcordConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    static {
        BUILDER.push("settlements");
    }

    public static final ModConfigSpec.IntValue CLAIM_RADIUS = BUILDER
            .comment("Chunks claimed around a new Town Hall in each direction. 1 gives the 3 x 3 starting claim.")
            .defineInRange("startingClaimRadius", 1, 0, 8);

    public static final ModConfigSpec.IntValue MAX_ROOM_VOLUME = BUILDER
            .comment("Largest interior (in blocks) the room check will flood-fill before deciding the room leaks.")
            .defineInRange("maxRoomVolume", 4096, 8, 65536);

    public static final ModConfigSpec.IntValue MAX_NAME_LENGTH = BUILDER
            .comment("Longest allowed colony or settlement name.")
            .defineInRange("maxNameLength", 32, 3, 64);

    public static final ModConfigSpec.IntValue USE_RANGE = BUILDER
            .comment("How close (in blocks) a player must be to a Town Hall to found or manage it.")
            .defineInRange("useRange", 8, 2, 64);

    public static final ModConfigSpec.IntValue INTEGRITY_CHECK_TICKS = BUILDER
            .comment("How often (in ticks) every loaded Town Hall's room is re-checked, on top of checks after nearby block changes.")
            .defineInRange("integrityCheckTicks", 100, 20, 12000);

    static {
        BUILDER.pop();
        BUILDER.push("marking");
    }

    public static final ModConfigSpec.IntValue MAX_MARK_SIDE = BUILDER
            .comment("Longest side (in blocks) of a single marked box.")
            .defineInRange("maxBoxSide", 32, 1, 128);

    public static final ModConfigSpec.IntValue MAX_MARKED_VOLUME = BUILDER
            .comment("Largest total volume (in blocks) one controller can have marked.")
            .defineInRange("maxMarkedVolume", 4096, 1, 262144);

    static {
        BUILDER.pop();
        BUILDER.push("claimViews");
    }

    public static final ModConfigSpec.IntValue MAX_VIEW_RADIUS = BUILDER
            .comment("Largest radius (in chunks) a player may request for the claim map or border view.")
            .defineInRange("maxViewRadius", 16, 1, 32);

    static {
        BUILDER.pop();
        BUILDER.push("villagers");
    }

    public static final ModConfigSpec.IntValue STARTING_VILLAGERS = BUILDER
            .comment("Villagers a colony's capital starts with.")
            .defineInRange("startingVillagers", 2, 0, 16);

    public static final ModConfigSpec.IntValue MIN_VILLAGERS_KEPT = BUILDER
            .comment("Villagers a settlement must keep: settlers can only come from settlements with more than this.")
            .defineInRange("minVillagersKept", 2, 0, 16);

    public static final ModConfigSpec.IntValue SETTLERS_REQUIRED = BUILDER
            .comment("Villagers a player must bring from their other settlements to found a new (non-capital) settlement.")
            .defineInRange("settlersRequired", 2, 1, 16);

    public static final ModConfigSpec.IntValue PHYSICAL_CAP = BUILDER
            .comment("Most villagers per settlement that exist as entities; the rest are simulated.")
            .defineInRange("physicalCap", 16, 0, 256);

    public static final ModConfigSpec.IntValue STRANDED_GRACE = BUILDER
            .comment("Ticks a stranded villager (body can't walk back to the Town Hall) waits to be freed before making its own way back. 12000 is half a Minecraft day.")
            .defineInRange("strandedGraceTicks", 12000, 200, 240000);

    public static final ModConfigSpec.IntValue MEAL_INTERVAL = BUILDER
            .comment("Ticks between meals. 12000 is twice a Minecraft day. Uses game time, so meals still happen with the daylight cycle off.")
            .defineInRange("mealIntervalTicks", 12000, 200, 240000);

    public static final ModConfigSpec.IntValue MEAL_POINTS = BUILDER
            .comment("Hunger points (vanilla nutrition) in one meal. Bread is 5, steak 8.")
            .defineInRange("mealPoints", 5, 1, 40);

    public static final ModConfigSpec.DoubleValue UNCOOKED_FACTOR = BUILDER
            .comment("Share of its nutrition an uncooked food gives (anything that smelts into another food, like raw beef).")
            .defineInRange("uncookedFoodFactor", 0.5, 0.0, 1.0);

    public static final ModConfigSpec.IntValue MEAL_HISTORY = BUILDER
            .comment("Meals a villager remembers; their food loyalty factor is the average over these.")
            .defineInRange("mealHistory", 6, 1, 60);

    static {
        BUILDER.pop();
        BUILDER.push("housing");
    }

    public static final ModConfigSpec.DoubleValue HOUSE_FIRST_AREA = BUILDER
            .comment("Walkable floor (blocks = m²) a House needs for its first resident. From the UK statutory space standard: 6.5 m² for one person.")
            .defineInRange("firstResidentArea", 6.5, 1.0, 100.0);

    public static final ModConfigSpec.DoubleValue HOUSE_EXTRA_AREA = BUILDER
            .comment("Extra walkable floor per additional resident. The same standard allows two people at 10.2 m², so about 3.7 m² more each.")
            .defineInRange("extraResidentArea", 3.7, 0.5, 100.0);

    public static final ModConfigSpec.DoubleValue MAKESHIFT_HOUSING = BUILDER
            .comment("Housing factor of a bed outside a House (e.g. in the Town Hall's room). A bed in a House is 1.")
            .defineInRange("makeshiftBedHousing", 0.5, 0.0, 1.0);

    static {
        BUILDER.pop();
        BUILDER.push("research");
    }

    public static final ModConfigSpec.DoubleValue RESEARCH_BASE = BUILDER
            .comment("Research points a colony makes per Minecraft day without any desks.")
            .defineInRange("basePerDay", 20.0, 0.0, 10000.0);

    public static final ModConfigSpec.DoubleValue RESEARCH_DESK = BUILDER
            .comment("Research points one worked Study Desk adds per Minecraft day (made in daylight), times the scholar's skill.")
            .defineInRange("deskPerDay", 100.0, 0.0, 10000.0);

    public static final ModConfigSpec.DoubleValue SAMPLE_BOOST = BUILDER
            .comment("How much faster a tech researches once its samples have been taken.")
            .defineInRange("sampleBoost", 1.5, 1.0, 10.0);

    static {
        BUILDER.pop();
        BUILDER.push("farms");
    }

    public static final ModConfigSpec.IntValue FARM_RANGE = BUILDER
            .comment("How far (blocks, sideways) from its controller a farm's working boundary may reach: its range boundary.")
            .defineInRange("range", 32, 4, 64);

    public static final ModConfigSpec.IntValue FARM_RANGE_VERTICAL = BUILDER
            .comment("How far up or down from its controller a farm's working boundary may reach.")
            .defineInRange("rangeVertical", 16, 2, 64);

    public static final ModConfigSpec.IntValue FARM_PLOTS_PER_WORKER = BUILDER
            .comment("Load a novice farmer can tend (a plot of wheat or beetroot is 1, carrots or potatoes 2; skill raises it).",
                    "A farm staffs itself with its load over this; any plots at all get one worker.")
            .defineInRange("plotsPerWorker", 32, 1, 1024);

    public static final ModConfigSpec.DoubleValue FARM_TENDING = BUILDER
            .comment("How much faster crops grow in a farmer's patch while they're at the farm by day.")
            .defineInRange("tendingBoost", 1.5, 1.0, 10.0);

    public static final ModConfigSpec.IntValue FARM_SIMULATED_HARVESTS = BUILDER
            .comment("Ripe crops a worker without a loaded body harvests every 5 seconds.")
            .defineInRange("simulatedHarvests", 2, 0, 64);

    static {
        BUILDER.pop();
        BUILDER.push("chunkloading");
    }

    public static final ModConfigSpec.BooleanValue CHUNKLOAD_CLAIMS = BUILDER
            .comment("Keep every settlement's claimed chunks loaded, so settlements keep running while nobody is near.")
            .define("loadClaimedChunks", true);

    public static final ModConfigSpec.BooleanValue CHUNKLOAD_TICKING = BUILDER
            .comment("Whether those chunks fully tick (entities move, crops grow, furnaces run). If false they're only kept in memory.")
            .define("tickClaimedChunks", true);

    static {
        BUILDER.pop();
        BUILDER.push("travel");
    }

    public static final ModConfigSpec.BooleanValue TELEPORT_ENABLED = BUILDER
            .comment("Allow players to travel between their own Town Halls by clicking one on the claim map.")
            .define("teleportBetweenTownHalls", true);

    public static final ModConfigSpec.BooleanValue TELEPORT_FROM_TOWN_HALL_ONLY = BUILDER
            .comment("Only allow travel while standing within useRange of one of your own Town Halls.")
            .define("teleportFromTownHallOnly", true);

    public static final ModConfigSpec.IntValue TELEPORT_COOLDOWN = BUILDER
            .comment("Seconds a player must wait between Town Hall trips. 0 for none.")
            .defineInRange("teleportCooldownSeconds", 10, 0, 86400);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ConcordConfig() {
    }
}
