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

    public static final ModConfigSpec.IntValue CLAIM_PEOPLE = BUILDER
            .comment("People for each chunk a claim may grow past its starting one.")
            .defineInRange("claimPeoplePerChunk", 2, 1, 1000);

    public static final ModConfigSpec.DoubleValue CLAIM_DAYS = BUILDER
            .comment("Days a claim takes to grow by a chunk beside the starting one.")
            .defineInRange("claimGrowthDays", 0.5, 0.0, 1000.0);

    public static final ModConfigSpec.DoubleValue CLAIM_FAR = BUILDER
            .comment("How many times longer each chunk further from the Town Hall takes, up to 5 out.")
            .defineInRange("claimGrowthFar", 1.5, 1.0, 10.0);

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

    public static final ModConfigSpec.DoubleValue LIFESPAN_DAYS = BUILDER
            .comment("Days a villager lives, on average, before dying of old age (0: they never do).")
            .defineInRange("lifespanDays", 30.0, 0.0, 10000.0);

    public static final ModConfigSpec.DoubleValue LIFESPAN_SPREAD = BUILDER
            .comment("Days either side of lifespanDays a villager's own lifespan may fall (drawn evenly).")
            .defineInRange("lifespanSpread", 3.0, 0.0, 10000.0);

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
            .comment("No longer used: villagers eat at sittings set by their timetables (see economy.hunger).")
            .defineInRange("mealIntervalTicks", 12000, 200, 240000);

    public static final ModConfigSpec.IntValue MEAL_POINTS = BUILDER
            .comment("Hunger points (vanilla nutrition) in one meal. Bread is 5, steak 8.")
            .defineInRange("mealPoints", 5, 1, 40);

    public static final ModConfigSpec.DoubleValue UNCOOKED_FACTOR = BUILDER
            .comment("Share of its nutrition an uncooked food gives (anything that smelts into another food, like raw beef).")
            .defineInRange("uncookedFoodFactor", 0.5, 0.0, 1.0);

    public static final ModConfigSpec.IntValue MEAL_HISTORY = BUILDER
            .comment("Sittings a villager remembers; their food loyalty factor is the average over these.")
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

    public static final ModConfigSpec.IntValue FARM_CARRY = BUILDER
            .comment("Items a farmer carries before walking the harvest to the stockpile nearest the farm.")
            .defineInRange("carry", 64, 1, 4096);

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

    static {
        BUILDER.push("productivity");
    }

    public static final ModConfigSpec.DoubleValue LOYALTY_CONTENT = BUILDER
            .comment("Output multiplier for a content villager (loyalty 80 to 100), and the base for a thriving one.")
            .defineInRange("loyaltyContent", 1.1, 0.0, 10.0);

    public static final ModConfigSpec.DoubleValue LOYALTY_PER_POINT = BUILDER
            .comment("Extra output per loyalty point over 100, for a thriving villager.")
            .defineInRange("loyaltyPerPointOver100", 0.01, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue LOYALTY_RESTLESS = BUILDER
            .comment("Output multiplier for a restless villager (loyalty under 60). Unsettled villagers work at 1.")
            .defineInRange("loyaltyRestless", 0.8, 0.0, 10.0);

    static {
        BUILDER.push("fatigue");
    }

    public static final ModConfigSpec.DoubleValue FATIGUE_BASELINE = BUILDER
            .comment("Hours of work in a day before fatigue builds, and the length of the standard work day.",
                    "Workplaces want their workers for this many hours, and a desk's daily rate is for this many.")
            .defineInRange("baselineHours", 8.0, 1.0, 24.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_SLACK = BUILDER
            .comment("How far over the baseline a day can run (the walk home, a pass that ends late) and still count as a normal day.")
            .defineInRange("slackHours", 0.5, 0.0, 24.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_GAIN = BUILDER
            .comment("Fatigue an hour of work adds, times the job's <block>Fatigue (an hour of sleep takes restPerSleep/sleepHours off).")
            .defineInRange("gainPerHour", 1.0, 0.0, 100.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_REST_DAY = BUILDER
            .comment("The forecast's stand-in for a night's sleep: fatigue lost on a day at or under the baseline (the game uses sleep).")
            .defineInRange("restPerDay", 4.0, 0.0, 100.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_REST_HOUR = BUILDER
            .comment("The forecast's: further fatigue lost per hour under the baseline.")
            .defineInRange("restPerHour", 0.5, 0.0, 100.0);

    public static final ModConfigSpec.DoubleValue SLEEP_REST = BUILDER
            .comment("Fatigue lost for each whole block of sleepHours asleep in one stretch.")
            .defineInRange("restPerSleep", 1.0, 0.0, 100.0);

    public static final ModConfigSpec.DoubleValue SLEEP_HOURS = BUILDER
            .comment("Hours asleep, in one stretch, that take restPerSleep off.")
            .defineInRange("sleepHours", 1.0, 0.1, 24.0);

    public static final ModConfigSpec.IntValue BED_HOUR = BUILDER
            .comment("Clock hour villagers go to bed when they've no work on (work in these hours comes first).")
            .defineInRange("bedHour", 22, 0, 23);

    public static final ModConfigSpec.IntValue WAKE_HOUR = BUILDER
            .comment("Clock hour villagers get up, and the hour of the sitting on waking.")
            .defineInRange("wakeHour", 6, 0, 23);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends Integer>> NIGHT_HOURS = BUILDER
            .comment("The antisocial hours: work in them tires more (start, end; end may be past midnight).")
            .defineList("nightHours", java.util.List.of(22, 6), () -> 22, o -> o instanceof Integer i && i >= 0 && i <= 24);

    public static final ModConfigSpec.DoubleValue NIGHT_FACTOR = BUILDER
            .comment("How much more tiring an hour of work in the night's antisocial hours is (1.1 = a tenth as much again).")
            .defineInRange("nightFactor", 1.1, 0.0, 10.0);

    public static final ModConfigSpec.DoubleValue NIGHT_LOYALTY = BUILDER
            .comment("Loyalty's work factor lost by someone whose work hours all fall in the night's antisocial hours (0.5 = half); less as fewer do.")
            .defineInRange("nightWorkLoss", 0.5, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue DAY_SLEEP = BUILDER
            .comment("How much of restPerSleep an hour of sleep by day takes off (0.75 = three quarters).")
            .defineInRange("daySleep", 0.75, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue OVERTIME_GROWTH = BUILDER
            .comment("Past baselineHours worked since they last slept, how much harder each hour gets than the one before (0.25 = a quarter).")
            .defineInRange("overtimeGrowth", 0.25, 0.0, 10.0);

    public static final ModConfigSpec.DoubleValue STRAIN_SLACK = BUILDER
            .comment("How far past the threshold a day's fatigue can peak and still not count as a strained day.")
            .defineInRange("strainSlack", 1.0, 0.0, 1000.0);

    /** Whether a clock hour is in bed: from bedHour to wakeHour. */
    public static boolean bedtime(int hour) {
        int bed = BED_HOUR.get(), wake = WAKE_HOUR.get();
        return bed != wake && dev.concord.sim.Timetables.covers(dev.concord.sim.Timetables.mask(bed, wake), hour);
    }

    /** Whether a clock hour is one of the night's antisocial hours. */
    public static boolean antisocial(int hour) {
        java.util.List<? extends Integer> h = NIGHT_HOURS.get();
        return h.size() >= 2 && dev.concord.sim.Timetables.covers(dev.concord.sim.Timetables.mask(h.get(0), h.get(1)), hour);
    }

    public static final ModConfigSpec.DoubleValue FATIGUE_THRESHOLD = BUILDER
            .comment("Fatigue a villager carries before their output drops.")
            .defineInRange("threshold", 8.0, 0.0, 1000.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_SLOPE = BUILDER
            .comment("Output lost per point of fatigue past the threshold (0.04 = 4%).")
            .defineInRange("slope", 0.04, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_FLOOR = BUILDER
            .comment("The lowest output multiplier fatigue can bring a villager to.")
            .defineInRange("floor", 0.4, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue FATIGUE_MAX = BUILDER
            .comment("The most fatigue a villager can carry.")
            .defineInRange("max", 40.0, 0.0, 1000.0);

    public static final ModConfigSpec.IntValue STRAIN_GRACE = BUILDER
            .comment("Days in a row a villager can end over the fatigue threshold before it costs loyalty.")
            .defineInRange("strainGraceDays", 3, 0, 1000);

    public static final ModConfigSpec.DoubleValue STRAIN_LOSS = BUILDER
            .comment("Loyalty's work factor lost per strained day past the grace (0.25 = a quarter).")
            .defineInRange("strainWorkLossPerDay", 0.25, 0.0, 1.0);

    /** Each profession's tiring ("&lt;block&gt;Fatigue"), by its timetable block kind. */
    private static final java.util.Map<String, ModConfigSpec.DoubleValue> TIRING = tiringSettings();

    private static java.util.Map<String, ModConfigSpec.DoubleValue> tiringSettings() {
        java.util.Map<String, ModConfigSpec.DoubleValue> out = new java.util.LinkedHashMap<>();
        for (dev.concord.sim.Professions.Profession p : dev.concord.sim.Professions.ALL) {
            out.put(p.block(), BUILDER
                    .comment("How tiring an hour of " + p.id() + "'s work is (1 = an hour of sleep makes up for it).")
                    .defineInRange(p.block() + "Fatigue", p.tiring(), 0.0, 10.0));
        }
        return out;
    }

    /** How tiring an hour of a profession's work is. */
    public static double tiring(dev.concord.sim.Professions.Profession p) {
        ModConfigSpec.DoubleValue v = TIRING.get(p.block());
        return v == null ? p.tiring() : v.get();
    }

    static {
        BUILDER.pop();
        BUILDER.pop();
        BUILDER.push("timetables");
    }

    public static final ModConfigSpec.IntValue DAY_START = BUILDER
            .comment("Clock hour the standard work day starts (it lasts productivity.fatigue.baselineHours, and an hour more when the meal falls inside it).")
            .defineInRange("standardStart", 9, 0, 23);

    /** Each profession's working hours ("&lt;block&gt;Hours": farmHours, bakeHours, studyHours), by its timetable block kind. */
    private static final java.util.Map<String, ModConfigSpec.ConfigValue<java.util.List<? extends Integer>>> HOURS = hoursSettings();

    private static java.util.Map<String, ModConfigSpec.ConfigValue<java.util.List<? extends Integer>>> hoursSettings() {
        java.util.Map<String, ModConfigSpec.ConfigValue<java.util.List<? extends Integer>>> out = new java.util.LinkedHashMap<>();
        for (dev.concord.sim.Professions.Profession p : dev.concord.sim.Professions.ALL) {
            out.put(p.block(), BUILDER
                    .comment("Clock hours a " + p.workplace() + " can be worked: start, end (end may be past midnight, 24 is midnight; 0, 24 is any hour).")
                    .defineList(p.block() + "Hours", java.util.List.of(p.from(), p.to()), () -> 6, o -> o instanceof Integer i && i >= 0 && i <= 24));
        }
        return out;
    }

    static {
        BUILDER.pop();
        BUILDER.push("economy");
        BUILDER.push("hunger");
    }

    public static final ModConfigSpec.DoubleValue HUNGER_FREE_HOURS = BUILDER
            .comment("Hours of free time (sleep included) that make one standard meal of hunger.")
            .defineInRange("freeHoursPerMeal", 16.0, 1.0, 96.0);

    public static final ModConfigSpec.DoubleValue HUNGER_MANUAL_HOURS = BUILDER
            .comment("Hours of manual work (farming) that make one standard meal of hunger.")
            .defineInRange("manualHoursPerMeal", 8.0, 1.0, 96.0);

    public static final ModConfigSpec.DoubleValue HUNGER_STUDY_HOURS = BUILDER
            .comment("Hours of study that make one standard meal of hunger.")
            .defineInRange("studyHoursPerMeal", 10.0, 1.0, 96.0);

    public static final ModConfigSpec.DoubleValue HUNGER_SKILL_RELIEF = BUILDER
            .comment("How much skill eases hunger from work: rate ÷ (1 + this × (skill multiplier − 1)).")
            .defineInRange("skillRelief", 0.4, 0.0, 5.0);

    public static final ModConfigSpec.DoubleValue HUNGER_CAP = BUILDER
            .comment("Most hunger (in meals) a villager can owe before it stops building.")
            .defineInRange("maxHunger", 3.0, 1.0, 20.0);

    public static final ModConfigSpec.DoubleValue HUNGER_MAX_SERVINGS = BUILDER
            .comment("Most servings eaten at one sitting.")
            .defineInRange("maxServings", 1.5, 0.5, 5.0);

    public static final ModConfigSpec.DoubleValue WALK_SPEED = BUILDER
            .comment("How fast villagers are planned to walk, in blocks a second (real walks then teach how long they take).")
            .defineInRange("walkSpeed", 2.5, 0.1, 20.0);

    public static final ModConfigSpec.IntValue EAT_TICKS = BUILDER
            .comment("Ticks a villager spends eating at the Town Hall at each sitting.")
            .defineInRange("eatTicks", 200, 0, 1000);

    public static final ModConfigSpec.IntValue MEAL_HOUR = BUILDER
            .comment("The clock hour the standard day's meal starts (and new timetables'). The meal is an hour at the Town Hall, never worked.")
            .defineInRange("mealHour", 12, 0, 23);

    public static final ModConfigSpec.IntValue HUNGER_MID_MEAL = BUILDER
            .comment("A work span of this many hours or more gets a midday meal (at most three sittings a day).")
            .defineInRange("midMealHours", 10, 1, 24);

    public static final ModConfigSpec.IntValue HUNGER_FALLBACK = BUILDER
            .comment("With the daylight cycle off the clock stands still, so sittings come every this many game ticks instead.")
            .defineInRange("stillClockSittingTicks", 8000, 200, 240000);

    static {
        BUILDER.pop();
        BUILDER.push("value");
    }

    public static final ModConfigSpec.DoubleValue DEMAND_WEIGHT = BUILDER
            .comment("Weight of the latest day in the rolling daily averages (demand, labour per unit, value made).")
            .defineInRange("dailyWeight", 0.3, 0.01, 1.0);

    public static final ModConfigSpec.DoubleValue COVER_TARGET = BUILDER
            .comment("Days of cover that count as comfortable: a good is worth exactly its labour there.")
            .defineInRange("coverTargetDays", 3.0, 0.1, 100.0);

    public static final ModConfigSpec.DoubleValue SCARCITY_EXPONENT = BUILDER
            .comment("Scarcity = (cover target ÷ days of cover) to this power.")
            .defineInRange("scarcityExponent", 0.5, 0.0, 4.0);

    public static final ModConfigSpec.DoubleValue SCARCITY_MIN = BUILDER
            .comment("Lowest scarcity (a glut, or nobody uses it).")
            .defineInRange("scarcityMin", 0.5, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue SCARCITY_MAX = BUILDER
            .comment("Highest scarcity (run out).")
            .defineInRange("scarcityMax", 3.0, 1.0, 100.0);

    public static final ModConfigSpec.DoubleValue BASE_MEAL_HOURS = BUILDER
            .comment("Labour value (hours) of a standard meal of food no villager made, e.g. gathered by a player.")
            .defineInRange("baseMealHours", 0.5, 0.0, 24.0);

    public static final ModConfigSpec.DoubleValue BASE_ITEM_HOURS = BUILDER
            .comment("Labour value (hours) of any other item no villager made and no recipe explains.")
            .defineInRange("baseItemHours", 0.1, 0.0, 24.0);

    static {
        BUILDER.pop();
        BUILDER.push("history");
    }

    public static final ModConfigSpec.IntValue HISTORY_DAYS = BUILDER
            .comment("Days of daily market history kept per settlement and item (the last week is also kept hourly). Changing it starts the daily history again.")
            .defineInRange("days", 30, 7, 365);

    public static final ModConfigSpec.IntValue HISTORY_ITEMS = BUILDER
            .comment("Most items a settlement keeps market history for: the ones in demand or made there, first come.")
            .defineInRange("maxItems", 64, 1, 1024);

    static {
        BUILDER.pop();
        BUILDER.push("wages");
    }

    public static final ModConfigSpec.DoubleValue WAGE_SHARE = BUILDER
            .comment("Share of the value they make that workers expect as pay (the going wage is this, or being fed, whichever is more).")
            .defineInRange("valueShare", 0.3, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue WAGE_UNWANTED = BUILDER
            .comment("How much a wage good counts when their profession doesn't want it (wanted goods count fully).")
            .defineInRange("unwantedFactor", 0.5, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue PAY_CAP = BUILDER
            .comment("Highest pay factor (overpaying passes 1 up to this).")
            .defineInRange("payCap", 1.25, 1.0, 2.0);

    public static final ModConfigSpec.IntValue PAY_HISTORY = BUILDER
            .comment("Paydays a villager remembers; their pay loyalty factor is the average over these.")
            .defineInRange("payHistory", 3, 1, 30);

    static {
        BUILDER.pop();
        BUILDER.pop();
        BUILDER.push("births");
    }

    public static final ModConfigSpec.BooleanValue BIRTHS_ENABLED = BUILDER
            .comment("Whether villagers have children.")
            .define("enabled", true);

    public static final ModConfigSpec.DoubleValue BIRTHS_COVER = BUILDER
            .comment("Days of food in store (servings over servings eaten a day) a settlement needs at a day close.")
            .defineInRange("coverDays", 3.0, 0.0, 100.0);

    public static final ModConfigSpec.IntValue BIRTHS_STREAK = BUILDER
            .comment("Day closes in a row with that much food before villagers start to check.")
            .defineInRange("streakDays", 2, 1, 100);

    public static final ModConfigSpec.DoubleValue BIRTHS_CHANCE = BUILDER
            .comment("Chance a check succeeds for a content villager (thriving x1.25, unsettled x0.5, restless never).")
            .defineInRange("chance", 0.25, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue BIRTHS_GESTATION = BUILDER
            .comment("Days from a successful check to the birth.")
            .defineInRange("gestationDays", 3.0, 0.0, 100.0);

    public static final ModConfigSpec.DoubleValue BIRTHS_TRAIT_NOISE = BUILDER
            .comment("How far a child's traits can stray from its parent's, either way.")
            .defineInRange("traitNoise", 0.15, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue BIRTHS_MATURITY = BUILDER
            .comment("Days a newborn waits before it can have children of its own.")
            .defineInRange("maturityDays", 5.0, 0.0, 100.0);

    public static final ModConfigSpec.DoubleValue BIRTHS_RECOVERY = BUILDER
            .comment("Days a parent waits after a birth before it can have another.")
            .defineInRange("recoveryDays", 3.0, 0.0, 100.0);

    static {
        BUILDER.pop();
    }

    public static dev.concord.sim.econ.BirthModule.Rules births() {
        return new dev.concord.sim.econ.BirthModule.Rules(BIRTHS_ENABLED.get(), BIRTHS_COVER.get(), BIRTHS_STREAK.get(),
                BIRTHS_CHANCE.get(), BIRTHS_GESTATION.get(), BIRTHS_TRAIT_NOISE.get(), BIRTHS_MATURITY.get(),
                BIRTHS_RECOVERY.get());
    }

    /** The hours a profession's workplaces can be worked (by its timetable block kind), as a mask; 0 for none. */
    public static int window(String block) {
        ModConfigSpec.ConfigValue<java.util.List<? extends Integer>> setting = HOURS.get(block);
        java.util.List<? extends Integer> h = setting == null ? java.util.List.of() : setting.get();
        if (h.size() < 2) return 0;
        return dev.concord.sim.Timetables.mask(h.get(0), h.get(1));
    }

    public static int window(dev.concord.sim.Professions.Profession p) {
        return window(p.block());
    }

    /** Every profession's window, by its timetable block kind. */
    public static java.util.Map<String, Integer> windows() {
        java.util.Map<String, Integer> out = new java.util.LinkedHashMap<>();
        for (dev.concord.sim.Professions.Profession p : dev.concord.sim.Professions.ALL) out.put(p.block(), window(p));
        return out;
    }

    public static dev.concord.sim.Fatigue.Params fatigue() {
        return new dev.concord.sim.Fatigue.Params(FATIGUE_BASELINE.get(), FATIGUE_GAIN.get(), FATIGUE_REST_DAY.get(),
                FATIGUE_REST_HOUR.get(), FATIGUE_THRESHOLD.get(), FATIGUE_SLOPE.get(), FATIGUE_FLOOR.get(), FATIGUE_MAX.get(),
                STRAIN_GRACE.get(), STRAIN_LOSS.get(), FATIGUE_SLACK.get());
    }

    public static dev.concord.sim.Loyalty.Effects loyaltyEffects() {
        return new dev.concord.sim.Loyalty.Effects(LOYALTY_CONTENT.get(), LOYALTY_PER_POINT.get(), LOYALTY_RESTLESS.get());
    }

    public static dev.concord.sim.Hunger.Params hunger() {
        return new dev.concord.sim.Hunger.Params(HUNGER_FREE_HOURS.get(), HUNGER_MANUAL_HOURS.get(), HUNGER_STUDY_HOURS.get(),
                HUNGER_SKILL_RELIEF.get(), HUNGER_CAP.get(), -0.5, HUNGER_MAX_SERVINGS.get(), HUNGER_MID_MEAL.get());
    }

    public static dev.concord.sim.Market.Params market() {
        return new dev.concord.sim.Market.Params(COVER_TARGET.get(), SCARCITY_EXPONENT.get(), SCARCITY_MIN.get(), SCARCITY_MAX.get());
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ConcordConfig() {
    }
}
