package dev.concord.data;

import dev.concord.room.Box;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * All colonies and settlements on the server, saved with the overworld.
 * Claims and Town Hall positions are indexed for fast lookups and rebuilt on load.
 */
public final class ConcordData extends SavedData {
    private static final String FILE = "concord";

    private final Map<UUID, Colony> colonies = new HashMap<>();
    private final Map<UUID, Settlement> settlements = new HashMap<>();
    /** Everything kept for each structure, by dimension and controller position (BlockPos.asLong). */
    private final Map<String, Map<Long, Kept>> structures = new HashMap<>();
    /** Stockpile filters per dimension: container position (BlockPos.asLong) to the item it's kept for (count 1); none: it takes anything. */
    private final Map<String, Map<Long, ItemStack>> filters = new HashMap<>();

    /** Every villager, by id. */
    private final Map<UUID, VillagerRecord> villagers = new HashMap<>();

    /**
     * Everything kept for one structure, by its controller: the one place a per-structure setting
     * lives, so forgetting a structure is one removal and a new setting can't be left behind (a
     * rebuilt workshop once inherited the old one's). A field left null is "not set". The save
     * layout is still a list per setting, as before.
     */
    private static final class Kept {
        /** Marked working space (null or empty: none). */
        List<Box> marks;
        /** The name given it ("" for none). */
        String name = "";
        /** As a workplace: {priority, cap (-1 for none)}. */
        int[] workplace;
        /** A farm's crop mix or a mine's mineral mix: item id to percent. */
        Map<String, Integer> mix;
        /** The stockpiles it's linked to: {takes from, delivers to}, each in order or null while unset. */
        long[][] links;
        /** The goods it draws from each stockpile it takes from, where chosen (by stockpile). */
        Map<Long, java.util.Set<String>> draws;
        /** Its own rules for sharing out a good, by good. */
        Map<String, List<dev.concord.sim.logistics.Distribution.Rule>> rules;
        /** What it has sent where today. */
        Sent sent;
        /** Grouped imports' allowed members, by group. */
        Map<String, List<String>> allowed;
        /** A mine's target in units a day. */
        Double mineTarget;
        /** How many of each thing a workshop makes it keeps in stock before it stops making it, by item. */
        Map<String, Integer> keeps;
        /** A pen's trough (fodder by item, eaten a little at a time), how well fed each kind of its animals is (0 to 1, by Husbandry.Kind id), and when they last ate. */
        Pen pen;
        /** What a market sells and has sold (null: nothing's been put on its list). */
        Shop shop;
        /** A workshop's machines' picked recipes, by machine (BlockPos.asLong). */
        Map<Long, String> recipes;
        /** A workshop's lines as the chief drew them (null: left to itself). */
        List<dev.concord.sim.process.Flow.Line> flowLines;
        /** A forester's lodge's coppiced species (sapling ids; null or empty: every tree is felled). */
        java.util.Set<String> coppice;
        /** A charcoal clamp's burn (null: never lit). */
        dev.concord.sim.Charring.Clamp clamp;
        /** A charcoal kiln's burn-at and the logs it was last lit with (null: as new). */
        dev.concord.sim.Kiln.Setting kiln;
        /** A beehive coke oven's coal a bed as last lit, and whether it's kept going (null: as new). */
        dev.concord.sim.Coking.Setting oven;
        /** A shaft furnace's charcoal to an ore, and whether it's kept going (null: as new). */
        dev.concord.sim.Smelting.Setting smelter;
        /** Its workers' tools, by villager: what each has and the life left in it (settlement/Toolkits). */
        Map<UUID, dev.concord.sim.Tools.Held> tools;
        /** Whether it runs itself, everything piped or otherwise joined up, instead of being worked (null: worked). Any controller that can. */
        Boolean automatic;
        /** A tar still's cuts (°C, each cut's top; null: the defaults). */
        double[] cuts;
        /** Its own stores: containers in its range, by place (BlockPos.asLong), each with its part (settlement/Stores). */
        Map<Long, String> stores;
        /** The lines the chief drew to and from a workshop's containers (sim/process/Box). */
        List<dev.concord.sim.process.Flow.Line> boxLines;
        /** What's said of a workshop's exports, where it differs from what it does by itself (sim/process/Exports). */
        List<dev.concord.sim.process.Flow.Line> exportLines;
        /** Names given to a workshop's machines and containers, by place (BlockPos.asLong). */
        Map<Long, String> partNames;

        boolean hasMarks() {
            return marks != null && !marks.isEmpty();
        }

        boolean isEmpty() {
            return !hasMarks() && name.isEmpty() && workplace == null && mix == null && links == null
                    && (draws == null || draws.isEmpty()) && (rules == null || rules.isEmpty()) && sent == null
                    && (allowed == null || allowed.isEmpty()) && mineTarget == null
                    && (keeps == null || keeps.isEmpty()) && pen == null && shop == null
                    && (recipes == null || recipes.isEmpty()) && flowLines == null && (coppice == null || coppice.isEmpty())
                    && clamp == null && kiln == null && oven == null && smelter == null && automatic == null && cuts == null
                    && (boxLines == null || boxLines.isEmpty()) && (exportLines == null || exportLines.isEmpty()) && (partNames == null || partNames.isEmpty())
                    && (stores == null || stores.isEmpty()) && (tools == null || tools.isEmpty());
        }
    }

    /** What a structure has sent where today, a good at a time, and which day that is. */
    private static final class Sent {
        long day = -1;
        final Map<String, dev.concord.sim.logistics.Distribution.Tally> goods = new HashMap<>();
    }

    /** What villagers without a body are carrying, by villager. */
    private final Map<UUID, List<ItemStack>> hands = new HashMap<>();
    /** What wells have drawn out of a chunk's aquifer: per dimension, per chunk, {kg missing, game time then}. */
    private final Map<String, Map<Long, double[]>> aquifers = new HashMap<>();
    /** Units taken out of the ground so far: per dimension, per chunk (ChunkPos.toLong), by mineral. */
    private final Map<String, Map<Long, Map<String, Double>>> taken = new HashMap<>();

    // Derived indexes (not saved).
    private final Map<UUID, UUID> colonyByOwner = new HashMap<>();
    private final Map<String, Map<Long, UUID>> claimIndex = new HashMap<>();
    private final Map<String, Map<Long, UUID>> hallIndex = new HashMap<>();
    /**
     * Each settlement's villagers in villagersOf's order, as unmodifiable lists; a settlement's entry
     * is dropped whenever one of its villagers comes, goes or has their arrival changed, and made
     * again on the next ask (so it starts empty on load).
     */
    private final Map<UUID, List<VillagerRecord>> bySettlement = new HashMap<>();

    public static ConcordData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ConcordData::new, ConcordData::load, null), FILE);
    }

    // ---- queries ----

    public Optional<Colony> colonyOf(UUID owner) {
        return Optional.ofNullable(colonyByOwner.get(owner)).map(colonies::get);
    }

    public Optional<Colony> colony(UUID id) {
        return Optional.ofNullable(colonies.get(id));
    }

    public Optional<Settlement> settlement(UUID id) {
        return Optional.ofNullable(settlements.get(id));
    }

    public Optional<Settlement> settlementAtHall(String dimension, BlockPos pos) {
        Map<Long, UUID> halls = hallIndex.get(dimension);
        return halls == null ? Optional.empty() : Optional.ofNullable(halls.get(pos.asLong())).map(settlements::get);
    }

    public Optional<Settlement> claimOwner(String dimension, long chunk) {
        Map<Long, UUID> claims = claimIndex.get(dimension);
        return claims == null ? Optional.empty() : Optional.ofNullable(claims.get(chunk)).map(settlements::get);
    }

    public List<Settlement> settlementsOf(Colony colony) {
        List<Settlement> out = new ArrayList<>();
        for (UUID id : colony.settlements()) {
            Settlement s = settlements.get(id);
            if (s != null) {
                out.add(s);
            }
        }
        return out;
    }

    public Collection<Settlement> allSettlements() {
        return settlements.values();
    }

    // ---- what's kept for each structure ----

    /** What's kept for a structure, or null: nothing. */
    private Kept kept(String dimension, BlockPos controller) {
        Map<Long, Kept> dim = structures.get(dimension);
        return dim == null ? null : dim.get(controller.asLong());
    }

    /** What's kept for a structure, made if there's none yet. */
    private Kept keep(String dimension, long controller) {
        return structures.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(controller, k -> new Kept());
    }

    private Kept keep(String dimension, BlockPos controller) {
        return keep(dimension, controller.asLong());
    }

    /** Drops a structure's entry once nothing is kept in it. */
    private void tidy(String dimension, BlockPos controller) {
        Map<Long, Kept> dim = structures.get(dimension);
        Kept k = dim == null ? null : dim.get(controller.asLong());
        if (k != null && k.isEmpty()) dim.remove(controller.asLong());
    }

    public List<Box> marks(String dimension, BlockPos controller) {
        Kept k = kept(dimension, controller);
        return k == null || k.marks == null ? List.of() : List.copyOf(k.marks);
    }

    /** Boxes marked by every controller in this dimension except the given one, within range blocks of it. */
    public List<Box> otherMarksNear(String dimension, BlockPos controller, int range) {
        Map<Long, Kept> dim = structures.get(dimension);
        if (dim == null) {
            return List.of();
        }
        Box area = new Box(controller.getX(), controller.getY(), controller.getZ(),
                controller.getX(), controller.getY(), controller.getZ()).grow(range);
        List<Box> out = new ArrayList<>();
        for (Map.Entry<Long, Kept> e : dim.entrySet()) {
            if (e.getKey() == controller.asLong() || !e.getValue().hasMarks()) {
                continue;
            }
            for (Box b : e.getValue().marks) {
                if (b.overlaps(area)) {
                    out.add(b);
                }
            }
        }
        return out;
    }

    /** The item a container is assigned to, or empty if it's free. */
    public ItemStack filter(String dimension, BlockPos container) {
        Map<Long, ItemStack> dim = filters.get(dimension);
        ItemStack f = dim == null ? null : dim.get(container.asLong());
        return f == null ? ItemStack.EMPTY : f;
    }

    public Optional<VillagerRecord> villager(UUID id) {
        return Optional.ofNullable(villagers.get(id));
    }

    /**
     * A settlement's villagers, longest-serving first (then by id). Unmodifiable, and a snapshot: a
     * villager added, removed or moved later doesn't change a list already handed out, so callers
     * may change the roll while going through it.
     */
    public List<VillagerRecord> villagersOf(Settlement s) {
        return bySettlement.computeIfAbsent(s.id(), this::collect);
    }

    private List<VillagerRecord> collect(UUID settlement) {
        List<VillagerRecord> out = new ArrayList<>();
        for (VillagerRecord v : villagers.values()) {
            if (v.settlementId().equals(settlement)) out.add(v);
        }
        out.sort(java.util.Comparator.comparingLong(VillagerRecord::arrivedGameTime).thenComparing(VillagerRecord::id));
        return List.copyOf(out);
    }

    /** The settlement's roll changed (a villager came, went, or their arrival moved): make it again when next asked. */
    private void rollChanged(UUID settlement) {
        bySettlement.remove(settlement);
    }

    /** Controllers with saved working boundaries in a dimension (block positions). */
    public List<BlockPos> controllersIn(String dimension) {
        Map<Long, Kept> dim = structures.get(dimension);
        List<BlockPos> out = new ArrayList<>();
        if (dim != null) {
            dim.forEach((p, k) -> {
                if (k.hasMarks()) out.add(BlockPos.of(p));
            });
        }
        return out;
    }

    // ---- changes ----

    /** A new villager with the given traits (each 0..1). */
    public VillagerRecord addVillager(Settlement s, String name, long gameTime, double foresight, double optimism) {
        return addVillager(s, UUID.randomUUID(), name, gameTime, foresight, optimism);
    }

    public VillagerRecord addVillager(Settlement s, UUID id, String name, long gameTime, double foresight, double optimism) {
        VillagerRecord v = new VillagerRecord(id, s.id(), name, gameTime);
        v.setTraits(foresight, optimism);
        VillagerRecord was = villagers.put(v.id(), v);
        if (was != null) rollChanged(was.settlementId());
        rollChanged(v.settlementId());
        setDirty();
        return v;
    }

    /** Starts (due >= 0) or ends (-1) a villager's wait for a child. */
    public void setDue(VillagerRecord v, long due) {
        v.setDue(due);
        setDirty();
    }

    /** Records who a newborn's parent is and when it was born. */
    public void setParent(VillagerRecord child, VillagerRecord parent, long bornAt) {
        child.setParent(parent.id(), parent.name(), bornAt);
        setDirty();
    }

    /** Records a newborn's other parent (null: none). */
    public void setOtherParent(VillagerRecord child, VillagerRecord parent) {
        child.setOtherParent(parent == null ? null : parent.id(), parent == null ? "" : parent.name());
        setDirty();
    }

    /** Nobody in the world dies, of old age or anything else but /kill (an operator's switch: /concord deaths off). */
    private boolean deathsOff;

    public boolean deathsOff() {
        return deathsOff;
    }

    public void setDeathsOff(boolean off) {
        deathsOff = off;
        setDirty();
    }

    /** Sets when a villager's age counts from and how long they live (ticks). */
    public void setAge(VillagerRecord v, long birthday, long lifespan) {
        v.setAge(birthday, lifespan);
        setDirty();
    }

    /** The game tick before which a villager can't check for a birth. */
    public void setRestUntil(VillagerRecord v, long tick) {
        v.setRestUntil(tick);
        setDirty();
    }

    public void removeVillager(UUID id) {
        VillagerRecord was = villagers.remove(id);
        if (was != null) {
            rollChanged(was.settlementId());
            setDirty();
        }
        if (hands.remove(id) != null) setDirty();
    }

    /** What a villager without a body is carrying (the live list: change it, then call handsChanged). */
    public List<ItemStack> hands(UUID villager) {
        return hands.computeIfAbsent(villager, k -> new ArrayList<>());
    }

    /** Hands a bodiless villager's load over (to a new body): what they held, now empty. */
    public List<ItemStack> takeHands(UUID villager) {
        List<ItemStack> out = hands.remove(villager);
        if (out == null) return List.of();
        setDirty();
        return out;
    }

    public void handsChanged() {
        hands.values().removeIf(List::isEmpty);
        setDirty();
    }

    public void setVillagerEntity(VillagerRecord v, UUID entity) {
        v.setEntity(entity);
        setDirty();
    }

    public void addWorked(VillagerRecord v, String profession, long ticks) {
        v.addWorked(profession, ticks);
        v.addWorkToday(ticks);
        setDirty();
    }

    /** Moves a villager's work day on to `day`, settling whether the last one strained them. */
    public void rollWorkDay(VillagerRecord v, long day, dev.concord.sim.Fatigue.Params p) {
        if (v.workDay() == day) return;
        if (v.workDay() < 0) {
            v.startWorkDay(day, v.fatigue(), v.strainDays());
        } else {
            // Fatigue builds as they work and comes off as they sleep (Productivity.tire, Sleep): the day only settles strain.
            v.startWorkDay(day, v.fatigue(), dev.concord.sim.Fatigue.strainAfterDay(v.strainDays(), v.peak(),
                    dev.concord.ConcordConfig.STRAIN_SLACK.get(), p));
        }
        setDirty();
    }

    /** Debug tool: hours worked so far today, in ticks. */
    public void setWorkToday(VillagerRecord v, long ticks) {
        v.setWorkToday(ticks);
        setDirty();
    }

    /** Debug tool: a profession's experience, in ticks. */
    public void setWorked(VillagerRecord v, String profession, long ticks) {
        v.setWorked(profession, ticks);
        setDirty();
    }

    /** Debug tool: when they arrived (tenure). */
    public void setArrived(VillagerRecord v, long gameTime) {
        v.setArrived(gameTime);
        rollChanged(v.settlementId());
        setDirty();
    }

    /** A villager's own bed (its head block; null for none), as Homes last settled it. */
    public void setBed(VillagerRecord v, net.minecraft.core.BlockPos bed) {
        if (java.util.Objects.equals(v.bed(), bed)) return;
        v.setBed(bed);
        setDirty();
    }

    /** Ticks a villager has worked since they last slept. */
    public void setAwake(VillagerRecord v, long ticks) {
        if (v.awake() == ticks) return;
        v.setAwake(ticks);
        setDirty();
    }

    /** A villager's fatigue is now this: sleep took some off, or work added to it. */
    public void rested(VillagerRecord v, double fatigue) {
        v.setFatigue(Math.max(0, fatigue));
        setDirty();
    }

    /** For testing overwork: sets a villager's fatigue and strain outright. */
    public void setFatigue(VillagerRecord v, double fatigue, int strainDays) {
        v.startWorkDay(v.workDay(), Math.max(0, fatigue), Math.max(0, strainDays));
        setDirty();
    }

    /** Notes something that happened in a colony, for the admin menu's Overview (kinds: lang concord.event.KIND). */
    public void log(Colony c, String kind, String... args) {
        c.log(new Colony.Event(dev.concord.settlement.Shifts.dayTime(), kind, List.of(args)));
        setDirty();
    }

    /** The same, for the colony a settlement belongs to. */
    public void log(Settlement s, String kind, String... args) {
        colony(s.colonyId()).ifPresent(c -> log(c, kind, args));
    }

    // ---- timetables ----

    /** Puts a villager on a timetable ("" for the standard day); their shift places start over. */
    public void setTimetable(VillagerRecord v, String name) {
        if (v.timetable().equals(name)) return;
        v.setTimetable(name);
        setDirty();
    }

    public void setShiftPlaces(VillagerRecord v, Map<Integer, BlockPos> places) {
        if (v.shiftPlaces().equals(places)) return;
        v.setShiftPlaces(places);
        setDirty();
    }

    /** Whether a villager's hours could come from this week: the timetable they're on, or with none the standard one or a job's. */
    private static boolean keeps(VillagerRecord v, String name) {
        return v.timetable().equals(name.startsWith(dev.concord.sim.Timetables.Week.JOBS) ? "" : name);
    }

    /** Adds or replaces a colony timetable (with no name: its standard week). Villagers on one that changed start their shift places over. */
    public void putTimetable(Colony c, dev.concord.sim.Timetables.Week t) {
        c.putTimetable(t);
        for (Settlement s : settlementsOf(c)) {
            for (VillagerRecord v : villagersOf(s)) if (keeps(v, t.name())) v.setShiftPlaces(Map.of());
        }
        setDirty();
    }

    /**
     * Removes a colony timetable; anyone on it goes back to the standard week. With no name: the
     * standard week itself goes back to the config's.
     */
    public boolean removeTimetable(Colony c, String name) {
        if (!c.removeTimetable(name)) return false;
        for (Settlement s : settlementsOf(c)) {
            for (VillagerRecord v : villagersOf(s)) {
                if (!keeps(v, name)) continue;
                if (v.timetable().isEmpty()) v.setShiftPlaces(Map.of());
                else v.setTimetable("");
            }
        }
        setDirty();
        return true;
    }

    // ---- jobs ----

    private int[] workplace(String dimension, BlockPos pos) {
        Kept k = kept(dimension, pos);
        return k == null || k.workplace == null ? new int[]{dev.concord.sim.JobAllocation.NORMAL, -1} : k.workplace;
    }

    public int priority(String dimension, BlockPos pos) {
        return workplace(dimension, pos)[0];
    }

    /** At most this many workers, or -1 for no cap. */
    public int cap(String dimension, BlockPos pos) {
        return workplace(dimension, pos)[1];
    }

    public void setWorkplaceSettings(String dimension, BlockPos pos, int priority, int cap) {
        keep(dimension, pos).workplace = new int[]{priority, cap};
        setDirty();
    }

    public void setPinned(VillagerRecord v, boolean pinned) {
        if (v.pinned() == pinned) return;
        v.setPinned(pinned);
        setDirty();
    }

    // ---- farms ----

    /** A farm's target crop mix (seed item id to percent); empty if none is set yet. */
    public Map<String, Integer> cropMix(String dimension, BlockPos farm) {
        Kept k = kept(dimension, farm);
        return k == null || k.mix == null ? Map.of() : java.util.Collections.unmodifiableMap(k.mix);
    }

    public void setCropMix(String dimension, BlockPos farm, Map<String, Integer> mix) {
        Map<String, Integer> m = new java.util.LinkedHashMap<>();
        mix.forEach((k, v) -> {
            if (v > 0) m.put(k, v);
        });
        keep(dimension, farm).mix = m;
        setDirty();
    }

    /** A mine's mix: kept as given, zeros and all, so a mix with every share at nothing stays set. */
    public void setMineMix(String dimension, BlockPos mine, Map<String, Integer> mix) {
        keep(dimension, mine).mix = new java.util.LinkedHashMap<>(mix);
        setDirty();
    }

    public void forgetCropMix(String dimension, BlockPos farm) {
        Kept k = kept(dimension, farm);
        if (k == null || k.mix == null) return;
        k.mix = null;
        tidy(dimension, farm);
        setDirty();
    }

    // ---- mining ----

    /** Units taken out of a chunk so far, by mineral: what it started with always comes from the seed. */
    public Map<String, Double> taken(String dimension, long chunk) {
        Map<Long, Map<String, Double>> dim = taken.get(dimension);
        Map<String, Double> m = dim == null ? null : dim.get(chunk);
        return m == null ? Map.of() : java.util.Collections.unmodifiableMap(m);
    }

    public void setTaken(String dimension, long chunk, String mineral, double units) {
        if (units > 0) {
            taken.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(chunk, k -> new java.util.TreeMap<>()).put(mineral, units);
        } else {
            Map<String, Double> m = taken.getOrDefault(dimension, Map.of()).get(chunk);
            if (m == null || m.remove(mineral) == null) return;
            if (m.isEmpty()) taken.get(dimension).remove(chunk);
        }
        setDirty();
    }

    /** What's missing from a chunk's aquifer and when that was so ({kg, game time}), or null if it's full. */
    public double[] aquifer(String dimension, long chunk) {
        Map<Long, double[]> dim = aquifers.get(dimension);
        return dim == null ? null : dim.get(chunk);
    }

    public void setAquifer(String dimension, long chunk, double kg, long gameTime) {
        if (kg >= 1) aquifers.computeIfAbsent(dimension, k -> new HashMap<>()).put(chunk, new double[]{kg, gameTime});
        else {
            Map<Long, double[]> dim = aquifers.get(dimension);
            if (dim == null || dim.remove(chunk) == null) return;
        }
        setDirty();
    }

    /** The chunk is as the seed made it again. */
    public void forgetTaken(String dimension, long chunk) {
        Map<Long, Map<String, Double>> dim = taken.get(dimension);
        if (dim != null && dim.remove(chunk) != null) setDirty();
    }

    /** What a colony knows of a chunk, if it has looked. */
    public Optional<dev.concord.sim.mining.Survey> survey(Colony c, String dimension, long chunk) {
        return c.survey(dimension, chunk);
    }

    /** Every chunk a colony has surveyed in a dimension. */
    public Map<Long, dev.concord.sim.mining.Survey> surveys(Colony c, String dimension) {
        return c.surveys(dimension);
    }

    public void setSurvey(Colony c, String dimension, long chunk, dev.concord.sim.mining.Survey s) {
        c.putSurvey(dimension, chunk, s);
        setDirty();
    }

    /** One of a market's goods: how many it's to have out, and its trade. */
    public static final class Sale {
        public int keep;
        /** Wanted a day and out on the shelf, on average (-1: not known yet). */
        public double wanted = -1, shelf = -1;
        /** Today: sold, and wanted but not there to be had. */
        public int sold, missed;
    }

    /** What a market keeps: its goods in the order they were put on the list, what's been taken off it and is still on the shelves, and its trade. */
    public static final class Shop {
        public static final int DAYS = 30;
        public final Map<String, Sale> goods = new java.util.LinkedHashMap<>();
        public final java.util.Set<String> dropped = new java.util.LinkedHashSet<>();
        /** Coins taken on each day before today, oldest first, and the day (SettlementEcon.day) today is. */
        public final List<Integer> days = new ArrayList<>();
        public long day = -1;
        /** Today: coins taken, customers, and those of them who went without something. */
        public int coins, customers, without;
        /** Today: hours of work in what was got and in what wasn't there. */
        public double got, missed;
    }

    /** A market's kept state, or null: nothing's been put on its list. */
    public Shop shopOf(String dimension, BlockPos market) {
        Kept k = kept(dimension, market);
        return k == null ? null : k.shop;
    }

    /** A market's kept state, made if it has none yet (whoever changes it says so: {@link #shopChanged}). */
    public Shop shop(String dimension, BlockPos market) {
        Kept k = keep(dimension, market);
        if (k.shop == null) k.shop = new Shop();
        return k.shop;
    }

    public void shopChanged() {
        setDirty();
    }

    /** What a pen keeps: its trough, how well fed its animals are, and the game time they last ate (0: never yet). */
    public static final class Pen {
        public final Map<String, Double> fodder = new HashMap<>();
        public final Map<String, Double> fed = new HashMap<>();
        /** How many of a kind to keep (by its id); a kind with none set is left as it is. */
        public final Map<String, Integer> keep = new HashMap<>();
        public long ate;
        /** Grass eaten that hasn't yet cost the pasture a block. */
        public double grazed;
    }

    /** A pen's kept state, or null: it's never held animals. */
    public Pen penOf(String dimension, BlockPos pen) {
        Kept k = kept(dimension, pen);
        return k == null ? null : k.pen;
    }

    /** A pen's kept state, made if it has none yet (its owner marks the data dirty after changing it: {@link #penChanged}). */
    public Pen pen(String dimension, BlockPos pen) {
        Kept k = keep(dimension, pen);
        if (k.pen == null) k.pen = new Pen();
        return k.pen;
    }

    public void penChanged() {
        setDirty();
    }

    /** How many of each thing it makes a workshop keeps in the settlement's stock: at that many it stops making it. */
    public Map<String, Integer> keeps(String dimension, BlockPos workshop) {
        Kept k = kept(dimension, workshop);
        return k == null || k.keeps == null ? Map.of() : k.keeps;
    }

    /** Sets how many of something a workshop keeps (null: no limit). */
    public void setKeep(String dimension, BlockPos workshop, String item, Integer amount) {
        Kept k = keep(dimension, workshop);
        if (k.keeps == null) k.keeps = new HashMap<>();
        if (amount == null) k.keeps.remove(item);
        else k.keeps.put(item, Math.max(0, amount));
        tidy(dimension, workshop);
        setDirty();
    }

    /** A workshop's lines as saved. */
    private static CompoundTag lines(String dimension, long workshop, List<dev.concord.sim.process.Flow.Line> lines) {
        CompoundTag m = new CompoundTag();
        m.putString("dimension", dimension);
        m.putLong("workshop", workshop);
        ListTag ls = new ListTag();
        for (var l : lines) {
            CompoundTag t = new CompoundTag();
            t.putString("from", l.from());
            t.putString("to", l.to());
            t.putString("item", l.item());
            ls.add(t);
        }
        m.put("lines", ls);
        return m;
    }

    private static List<dev.concord.sim.process.Flow.Line> lines(CompoundTag m) {
        List<dev.concord.sim.process.Flow.Line> ls = new ArrayList<>();
        for (Tag x : m.getList("lines", Tag.TAG_COMPOUND)) {
            CompoundTag l = (CompoundTag) x;
            ls.add(new dev.concord.sim.process.Flow.Line(l.getString("from"), l.getString("to"), l.getString("item")));
        }
        return ls;
    }

    /** A structure's own stores, by place (BlockPos.asLong), each with its part (settlement/Stores). */
    public Map<Long, String> stores(String dimension, BlockPos structure) {
        Kept k = kept(dimension, structure);
        return k == null || k.stores == null ? Map.of() : k.stores;
    }

    /** Makes a container one of a structure's stores (null: no longer one). */
    public void setStore(String dimension, BlockPos structure, BlockPos store, String part) {
        Kept k = keep(dimension, structure);
        if (k.stores == null) k.stores = new HashMap<>();
        if (part == null) k.stores.remove(store.asLong());
        else k.stores.put(store.asLong(), part);
        tidy(dimension, structure);
        setDirty();
    }

    /** A workshop's machines' picked recipes, by machine (BlockPos.asLong); one not in it infers its own. */
    public Map<Long, String> recipes(String dimension, BlockPos workshop) {
        Kept k = kept(dimension, workshop);
        return k == null || k.recipes == null ? Map.of() : k.recipes;
    }

    /** Picks a machine's recipe (null: inferred again). */
    public void setRecipe(String dimension, BlockPos workshop, BlockPos machine, String recipe) {
        Kept k = keep(dimension, workshop);
        if (k.recipes == null) k.recipes = new HashMap<>();
        if (recipe == null) k.recipes.remove(machine.asLong());
        else k.recipes.put(machine.asLong(), recipe);
        tidy(dimension, workshop);
        setDirty();
    }

    /** A workshop's lines as the chief drew them, or null: left to itself (every maker to every taker). */
    public List<dev.concord.sim.process.Flow.Line> flowLines(String dimension, BlockPos workshop) {
        Kept k = kept(dimension, workshop);
        return k == null ? null : k.flowLines;
    }

    /** Sets its lines (null: back to leaving them to itself). */
    public void setFlowLines(String dimension, BlockPos workshop, List<dev.concord.sim.process.Flow.Line> lines) {
        Kept k = keep(dimension, workshop);
        k.flowLines = lines == null ? null : new ArrayList<>(lines);
        tidy(dimension, workshop);
        setDirty();
    }

    /** The lines drawn to and from a workshop's containers (sim/process/Box). */
    public List<dev.concord.sim.process.Flow.Line> boxLines(String dimension, BlockPos workshop) {
        Kept k = kept(dimension, workshop);
        return k == null || k.boxLines == null ? List.of() : k.boxLines;
    }

    public void setBoxLines(String dimension, BlockPos workshop, List<dev.concord.sim.process.Flow.Line> lines) {
        Kept k = keep(dimension, workshop);
        k.boxLines = new ArrayList<>(lines);
        tidy(dimension, workshop);
        setDirty();
    }

    /** What's said of a workshop's exports (sim/process/Exports). */
    public List<dev.concord.sim.process.Flow.Line> exportLines(String dimension, BlockPos workshop) {
        Kept k = kept(dimension, workshop);
        return k == null || k.exportLines == null ? List.of() : k.exportLines;
    }

    public void setExportLines(String dimension, BlockPos workshop, List<dev.concord.sim.process.Flow.Line> lines) {
        Kept k = keep(dimension, workshop);
        k.exportLines = new ArrayList<>(lines);
        tidy(dimension, workshop);
        setDirty();
    }

    /** Names given to a workshop's machines and containers, by place (BlockPos.asLong). */
    public Map<Long, String> partNames(String dimension, BlockPos workshop) {
        Kept k = kept(dimension, workshop);
        return k == null || k.partNames == null ? Map.of() : k.partNames;
    }

    /** Names a workshop's machine or container ("": its block's name again). */
    public void setPartName(String dimension, BlockPos workshop, BlockPos part, String name) {
        Kept k = keep(dimension, workshop);
        if (k.partNames == null) k.partNames = new HashMap<>();
        if (name.isEmpty()) k.partNames.remove(part.asLong());
        else k.partNames.put(part.asLong(), name);
        tidy(dimension, workshop);
        setDirty();
    }

    /** A forester's lodge's coppiced species (sapling ids); empty: every tree is felled. */
    public java.util.Set<String> coppice(String dimension, BlockPos lodge) {
        Kept k = kept(dimension, lodge);
        return k == null || k.coppice == null ? java.util.Set.of() : java.util.Set.copyOf(k.coppice);
    }

    /** Sets whether a species is coppiced at a lodge. */
    public void setCoppice(String dimension, BlockPos lodge, String sapling, boolean on) {
        if (on) {
            Kept k = keep(dimension, lodge);
            if (k.coppice == null) k.coppice = new java.util.TreeSet<>();
            k.coppice.add(sapling);
        } else {
            Kept k = kept(dimension, lodge);
            if (k == null || k.coppice == null || !k.coppice.remove(sapling)) return;
            tidy(dimension, lodge);
        }
        setDirty();
    }

    /** A charcoal clamp's burn (NONE: never lit). */
    public dev.concord.sim.Charring.Clamp clamp(String dimension, BlockPos stake) {
        Kept k = kept(dimension, stake);
        return k == null || k.clamp == null ? dev.concord.sim.Charring.Clamp.NONE : k.clamp;
    }

    public void setClamp(String dimension, BlockPos stake, dev.concord.sim.Charring.Clamp clamp) {
        keep(dimension, stake).clamp = clamp;
        setDirty();
    }

    /** A charcoal kiln's setting (NONE: as new). */
    public dev.concord.sim.Kiln.Setting kiln(String dimension, BlockPos crown) {
        Kept k = kept(dimension, crown);
        return k == null || k.kiln == null ? dev.concord.sim.Kiln.Setting.NONE : k.kiln;
    }

    public void setKiln(String dimension, BlockPos crown, dev.concord.sim.Kiln.Setting kiln) {
        keep(dimension, crown).kiln = kiln;
        setDirty();
    }

    /** Whether a structure runs itself (automatic) rather than being worked. */
    public boolean automatic(String dimension, BlockPos pos) {
        Kept k = kept(dimension, pos);
        return k != null && Boolean.TRUE.equals(k.automatic);
    }

    public void setAutomatic(String dimension, BlockPos pos, boolean on) {
        if (!on && !automatic(dimension, pos)) return;
        keep(dimension, pos).automatic = on ? Boolean.TRUE : null;
        tidy(dimension, pos);
        setDirty();
    }

    /** A tar still's cuts (°C; the defaults if never set). */
    public double[] stillCuts(String dimension, BlockPos pos) {
        Kept k = kept(dimension, pos);
        return k == null || k.cuts == null ? dev.concord.sim.TarStill.DEFAULT_CUTS.clone() : k.cuts.clone();
    }

    public void setStillCuts(String dimension, BlockPos pos, double[] cuts) {
        keep(dimension, pos).cuts = dev.concord.sim.TarStill.tidy(cuts);
        setDirty();
    }

    /** A worker's tool at a workplace, or null: none. */
    public dev.concord.sim.Tools.Held tool(String dimension, BlockPos at, UUID villager) {
        Kept k = kept(dimension, at);
        return k == null || k.tools == null ? null : k.tools.get(villager);
    }

    /** Every tool at a workplace, by villager (not to be changed). */
    public Map<UUID, dev.concord.sim.Tools.Held> tools(String dimension, BlockPos at) {
        Kept k = kept(dimension, at);
        return k == null || k.tools == null ? Map.of() : java.util.Collections.unmodifiableMap(new HashMap<>(k.tools));
    }

    /** Gives a worker a tool there (null: takes it away). */
    public void setTool(String dimension, BlockPos at, UUID villager, dev.concord.sim.Tools.Held held) {
        if (held == null) {
            Kept k = kept(dimension, at);
            if (k == null || k.tools == null || k.tools.remove(villager) == null) return;
            tidy(dimension, at);
        } else {
            Kept k = keep(dimension, at);
            if (k.tools == null) k.tools = new HashMap<>();
            k.tools.put(villager, held);
        }
        setDirty();
    }

    /** A shaft furnace's setting (NONE: as new). */
    public dev.concord.sim.Smelting.Setting smelter(String dimension, BlockPos top) {
        Kept k = kept(dimension, top);
        return k == null || k.smelter == null ? dev.concord.sim.Smelting.Setting.NONE : k.smelter;
    }

    public void setSmelter(String dimension, BlockPos top, dev.concord.sim.Smelting.Setting smelter) {
        keep(dimension, top).smelter = smelter;
        setDirty();
    }

    /** A beehive coke oven's setting (NONE: as new). */
    public dev.concord.sim.Coking.Setting oven(String dimension, BlockPos top) {
        Kept k = kept(dimension, top);
        return k == null || k.oven == null ? dev.concord.sim.Coking.Setting.NONE : k.oven;
    }

    public void setOven(String dimension, BlockPos top, dev.concord.sim.Coking.Setting oven) {
        keep(dimension, top).oven = oven;
        setDirty();
    }

    /** A mine's target in units a day, or empty: the chief hasn't set one (one novice's day, Mines.target). */
    public Optional<Double> mineTarget(String dimension, BlockPos mine) {
        Kept k = kept(dimension, mine);
        return Optional.ofNullable(k == null ? null : k.mineTarget);
    }

    /** Sets a mine's target (null: back to the default). */
    public void setMineTarget(String dimension, BlockPos mine, Double units) {
        if (units == null) {
            Kept k = kept(dimension, mine);
            if (k == null || k.mineTarget == null) return;
            k.mineTarget = null;
            tidy(dimension, mine);
        } else {
            keep(dimension, mine).mineTarget = Math.max(0, units);
        }
        setDirty();
    }

    /** The colony has come across these minerals: its scholars start on the ones that are new to it. */
    public void beginMinerals(Colony c, Collection<String> minerals) {
        boolean any = false;
        for (String m : minerals) any |= dev.concord.sim.mining.Lore.begin(c.research().minerals, m);
        if (any) setDirty();
    }

    /** Reads a mineral in full at once (the debug command); false if it already was. */
    public boolean readMineral(Colony c, String mineral) {
        Map<String, Double> m = c.research().minerals;
        if (m.getOrDefault(mineral, 0.0) >= dev.concord.sim.mining.Lore.COST) return false;
        m.put(mineral, dev.concord.sim.mining.Lore.COST);
        setDirty();
        return true;
    }

    /** As if the colony had never come across a mineral (the debug command); false if it hadn't. */
    public boolean forgetMineral(Colony c, String mineral) {
        if (c.research().minerals.remove(mineral) == null) return false;
        setDirty();
        return true;
    }

    /** Puts points into reading the colony's minerals; returns the ones read in full just now. */
    public List<String> studyMinerals(Colony c, double points) {
        ResearchState r = c.research();
        if (points <= 0 || r.minerals.values().stream().allMatch(v -> v >= dev.concord.sim.mining.Lore.COST)) return List.of();
        List<String> read = dev.concord.sim.mining.Lore.study(r.minerals, points);
        setDirty();
        return read;
    }

    // ---- logistics ----

    public static final int LINK_FROM = 0, LINK_TO = 1;

    /** The stockpiles a structure takes from (LINK_FROM) or delivers to (LINK_TO), in order; null while that hasn't been set. */
    public List<BlockPos> links(String dimension, BlockPos structure, int side) {
        Kept k = kept(dimension, structure);
        long[][] l = k == null ? null : k.links;
        if (l == null || l[side] == null) return null;
        List<BlockPos> out = new java.util.ArrayList<>();
        for (long p : l[side]) out.add(BlockPos.of(p));
        return out;
    }

    public void setLinks(String dimension, BlockPos structure, int side, List<BlockPos> stockpiles) {
        Kept k = keep(dimension, structure);
        if (k.links == null) k.links = new long[2][];
        long[][] l = k.links;
        l[side] = stockpiles.stream().mapToLong(BlockPos::asLong).distinct().toArray();
        setDirty();
    }

    /** The goods a structure draws from a stockpile, or null: everything it wants. */
    public java.util.Set<String> draws(String dimension, BlockPos structure, BlockPos stockpile) {
        Kept k = kept(dimension, structure);
        return k == null || k.draws == null ? null : k.draws.get(stockpile.asLong());
    }

    /** Sets the goods a structure draws from a stockpile; null: everything. */
    public void setDraws(String dimension, BlockPos structure, BlockPos stockpile, java.util.Set<String> goods) {
        if (goods == null) {
            Kept k = kept(dimension, structure);
            if (k != null && k.draws != null && k.draws.remove(stockpile.asLong()) != null) {
                if (k.draws.isEmpty()) k.draws = null;
                tidy(dimension, structure);
                setDirty();
            }
            return;
        }
        Kept k = keep(dimension, structure);
        if (k.draws == null) k.draws = new HashMap<>();
        k.draws.put(stockpile.asLong(), new java.util.TreeSet<>(goods));
        setDirty();
    }

    /**
     * Forgets everything kept for a structure at a controller (its marks, name, priority and cap,
     * crop or mineral mix, links and their rules, what it sent, allowed imports, mine target) in one go. Called when the controller goes, so one placed there later starts clean.
     */
    public void forgetStructure(String dimension, BlockPos controller) {
        Map<Long, Kept> dim = structures.get(dimension);
        if (dim != null && dim.remove(controller.asLong()) != null) setDirty();
    }

    /** A grouped import's allowed members in priority order, or null while the chief hasn't chosen (then the group's default). */
    public List<String> allowed(String dimension, BlockPos structure, String group) {
        Kept k = kept(dimension, structure);
        return k == null || k.allowed == null ? null : k.allowed.get(group);
    }

    public void setAllowed(String dimension, BlockPos structure, String group, List<String> items) {
        Kept k = keep(dimension, structure);
        if (k.allowed == null) k.allowed = new HashMap<>();
        k.allowed.put(group, List.copyOf(items));
        setDirty();
    }

    /** A structure's own rules for a good, in order; null while it has none (then the default applies). */
    public List<dev.concord.sim.logistics.Distribution.Rule> rules(String dimension, BlockPos structure, String good) {
        Map<String, List<dev.concord.sim.logistics.Distribution.Rule>> byGood = rulesOf(dimension, structure);
        return byGood.get(good);
    }

    /** Every good a structure has its own rules for. */
    public Map<String, List<dev.concord.sim.logistics.Distribution.Rule>> rulesOf(String dimension, BlockPos structure) {
        Kept k = kept(dimension, structure);
        return k == null || k.rules == null ? Map.of() : java.util.Collections.unmodifiableMap(k.rules);
    }

    public void setRules(String dimension, BlockPos structure, String good, List<dev.concord.sim.logistics.Distribution.Rule> list) {
        Kept k = keep(dimension, structure);
        if (k.rules == null) k.rules = new java.util.LinkedHashMap<>();
        k.rules.put(good, List.copyOf(list));
        setDirty();
    }

    /** What a structure has sent of a good today: a new count each day. Changing it needs {@link #sentChanged}. */
    public dev.concord.sim.logistics.Distribution.Tally sent(String dimension, BlockPos structure, String good, long day) {
        Kept k = keep(dimension, structure);
        if (k.sent == null) k.sent = new Sent();
        Sent s = k.sent;
        if (s.day != day) {
            s.day = day;
            s.goods.values().forEach(dev.concord.sim.logistics.Distribution.Tally::newDay);
            setDirty();
        }
        return s.goods.computeIfAbsent(good, g -> new dev.concord.sim.logistics.Distribution.Tally());
    }

    /** How many of a good a structure has sent to a destination on a day, without touching the tallies (0 for another day). */
    public long sentOn(String dimension, BlockPos structure, String good, String to, long day) {
        Kept k = kept(dimension, structure);
        Sent s = k == null ? null : k.sent;
        if (s == null || s.day != day) return 0;
        dev.concord.sim.logistics.Distribution.Tally t = s.goods.get(good);
        return t == null ? 0 : t.sent(to);
    }

    /** How many of a good a structure has sent anywhere on a day, without touching the tallies. */
    public long sentTotal(String dimension, BlockPos structure, String good, long day) {
        Kept k = kept(dimension, structure);
        Sent s = k == null ? null : k.sent;
        if (s == null || s.day != day) return 0;
        dev.concord.sim.logistics.Distribution.Tally t = s.goods.get(good);
        long n = 0;
        if (t != null) for (long v : t.sentToday().values()) n += v;
        return n;
    }

    public void sentChanged() {
        setDirty();
    }

    // ---- research ----

    public void addResearch(Colony c, String tech, double points) {
        c.research().progress.merge(tech, points, Double::sum);
        setDirty();
    }

    public void finishResearch(Colony c, String tech) {
        ResearchState r = c.research();
        r.done.add(tech);
        r.progress.remove(tech);
        r.shares.remove(tech);
        r.useSamples.remove(tech);
        r.samplesTaken.remove(tech);
        log(c, "researched", tech);
    }

    public void revokeResearch(Colony c, String tech) {
        if (c.research().done.remove(tech)) setDirty();
    }

    public void setResearchShare(Colony c, String tech, int share) {
        c.research().shares.put(tech, Math.max(0, share));
        setDirty();
    }

    public void setUseSamples(Colony c, String tech, boolean use) {
        if (use) c.research().useSamples.add(tech);
        else c.research().useSamples.remove(tech);
        setDirty();
    }

    public void markSamplesTaken(Colony c, String tech) {
        c.research().samplesTaken.add(tech);
        setDirty();
    }

    /** Points waiting unspent, kept between nothing and the cap (Techs.POOL_CAP): past it they're lost. */
    public void setResearchPool(Colony c, double pool) {
        c.research().pool = Math.max(0, Math.min(dev.concord.sim.Techs.POOL_CAP, pool));
        setDirty();
    }

    public java.util.Collection<Colony> allColonies() {
        return java.util.Collections.unmodifiableCollection(colonies.values());
    }

    public void setWorkplace(VillagerRecord v, net.minecraft.core.BlockPos workplace) {
        if (java.util.Objects.equals(v.workplace(), workplace)) return;
        v.setWorkplace(workplace);
        setDirty();
    }

    public void moveVillager(VillagerRecord v, Settlement to, long gameTime) {
        v.setWorkplace(null); // a job doesn't move with them
        v.setPinned(false);
        rollChanged(v.settlementId());
        v.moveTo(to.id(), gameTime);
        rollChanged(to.id());
        setDirty();
    }

    public void setVillagerWater(VillagerRecord v, double[] water, long drank) {
        v.setWater(water, drank);
        setDirty();
    }

    public void setVillagerMeals(VillagerRecord v, double[] meals) {
        v.setMeals(meals);
        setDirty();
    }

    public void setPolicy(Settlement s, String id, String option) {
        s.setPolicy(id, option);
        setDirty();
    }

    public void setMealState(Settlement s, long meal, double balance) {
        s.setLastMeal(meal);
        s.setFoodBalance(balance);
        setDirty();
    }

    /** Assigns a container to an item (any count; stored as one), or frees it with an empty stack. */
    public void setFilter(String dimension, BlockPos container, ItemStack item) {
        Map<Long, ItemStack> dim = filters.computeIfAbsent(dimension, k -> new HashMap<>());
        boolean changed = item.isEmpty() ? dim.remove(container.asLong()) != null
                : !ItemStack.isSameItemSameComponents(item, filter(dimension, container));
        if (!item.isEmpty()) {
            dim.put(container.asLong(), item.copyWithCount(1));
        }
        if (changed) {
            setDirty();
        }
    }

    /** The name given to a structure, or "" for none (it goes by its kind). */
    public String structureName(String dimension, BlockPos controller) {
        Kept k = kept(dimension, controller);
        return k == null ? "" : k.name;
    }

    /** Names a structure; a blank name forgets it. */
    public void setStructureName(String dimension, BlockPos controller, String name) {
        if (name.isBlank()) {
            Kept k = kept(dimension, controller);
            if (k == null || k.name.isEmpty()) return;
            k.name = "";
            tidy(dimension, controller);
            setDirty();
            return;
        }
        keep(dimension, controller).name = name;
        setDirty();
    }

    /** Walking outside work hours: it counts as work for hunger and today's fatigue. */
    public void addWalked(VillagerRecord v, long ticks) {
        if (ticks <= 0) return;
        v.addWalked(ticks);
        setDirty();
    }

    public void renameVillager(VillagerRecord v, String name) {
        v.setName(name);
        setDirty();
    }

    public void setMarks(String dimension, BlockPos controller, List<Box> boxes) {
        if (boxes.isEmpty()) {
            Kept k = kept(dimension, controller);
            if (k != null) {
                k.marks = null;
                tidy(dimension, controller);
            }
        } else {
            keep(dimension, controller).marks = new ArrayList<>(boxes);
        }
        setDirty();
    }

    public void setEnclosed(Settlement s, boolean enclosed) {
        if (s.enclosed() != enclosed) {
            s.setEnclosed(enclosed);
            setDirty();
        }
    }

    public Colony createColony(UUID owner, String name) {
        Colony colony = new Colony(UUID.randomUUID(), owner, name);
        colonies.put(colony.id(), colony);
        colonyByOwner.put(owner, colony.id());
        setDirty();
        return colony;
    }

    public Settlement addSettlement(Colony colony, String name, String dimension, BlockPos hall,
                                    long gameTime, long[] chunks) {
        boolean capital = colony.settlements().isEmpty();
        Settlement s = new Settlement(UUID.randomUUID(), colony.id(), name, dimension, hall, capital, gameTime, chunks);
        settlements.put(s.id(), s);
        colony.settlements().add(s.id());
        index(s);
        setDirty();
        return s;
    }

    /**
     * Removes a settlement and its claims. If it was the capital, the next oldest settlement
     * becomes capital; if the colony is left empty, the colony is removed too.
     */
    public void removeSettlement(Settlement s) {
        settlements.remove(s.id());
        rollChanged(s.id());
        villagers.values().removeIf(v -> {
            if (!v.settlementId().equals(s.id())) return false;
            hands.remove(v.id());
            return true;
        });
        unindex(s);
        Colony colony = colonies.get(s.colonyId());
        if (colony != null) {
            colony.settlements().remove(s.id());
            // The capital is never handed on: disbanding it disbands the colony (see SettlementService).
            if (colony.settlements().isEmpty()) {
                colonies.remove(colony.id());
                colonyByOwner.remove(colony.owner());
            }
        }
        setDirty();
    }

    /** Claims one more chunk for a settlement: false if it's anyone's already. */
    public boolean claim(Settlement s, long chunk) {
        if (claimOwner(s.dimension(), chunk).isPresent()) return false;
        long[] now = java.util.Arrays.copyOf(s.chunks(), s.chunkCount() + 1);
        now[now.length - 1] = chunk;
        for (Settlement o : settlements.values()) if (o.dimension().equals(s.dimension())) o.want(chunk, false); // got, or gone
        reclaim(s, now);
        return true;
    }

    /** Gives up one of a settlement's chunks: false if it isn't its, or its Town Hall stands there. */
    public boolean unclaim(Settlement s, long chunk) {
        if (claimOwner(s.dimension(), chunk).filter(o -> o == s).isEmpty()) return false;
        if (net.minecraft.world.level.ChunkPos.asLong(s.townHall()) == chunk) return false;
        reclaim(s, java.util.Arrays.stream(s.chunks()).filter(c -> c != chunk).toArray());
        return true;
    }

    /** A chunk wanted for a settlement's claim, or not: whether that changed anything. */
    public boolean want(Settlement s, long chunk, boolean on) {
        boolean changed = s.want(chunk, on);
        if (changed) setDirty();
        return changed;
    }

    /** Ticks a settlement's claim has grown toward its next chunk. */
    public void setGrown(Settlement s, double ticks) {
        s.setGrown(ticks);
        setDirty();
    }

    private void reclaim(Settlement s, long[] chunks) {
        unindex(s);
        s.setChunks(chunks);
        index(s);
        setDirty();
    }

    private void index(Settlement s) {
        Map<Long, UUID> claims = claimIndex.computeIfAbsent(s.dimension(), k -> new HashMap<>());
        for (long c : s.chunks()) {
            claims.put(c, s.id());
        }
        hallIndex.computeIfAbsent(s.dimension(), k -> new HashMap<>()).put(s.townHall().asLong(), s.id());
    }

    private void unindex(Settlement s) {
        Map<Long, UUID> claims = claimIndex.get(s.dimension());
        if (claims != null) {
            for (long c : s.chunks()) {
                claims.remove(c, s.id());
            }
        }
        Map<Long, UUID> halls = hallIndex.get(s.dimension());
        if (halls != null) {
            halls.remove(s.townHall().asLong(), s.id());
        }
    }

    // ---- persistence ----

    /**
     * A stack as its codec writes it. A plain one (no components of its own: nearly all a villager
     * carries) is its id and count, written straight: through the codec each took microseconds, and
     * a settlement's hands were most of this save's time.
     */
    private static net.minecraft.nbt.Tag stack(ItemStack it, HolderLookup.Provider registries) {
        if (!it.getComponentsPatch().isEmpty()) return it.save(registries);
        CompoundTag t = new CompoundTag();
        t.putString("id", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it.getItem()).toString());
        t.putInt("count", it.getCount());
        return t;
    }

    /**
     * Saved as vanilla saves it, but for NeoForge's copy of the whole tag before it's handed to the
     * writing thread (for mods that put a tag they keep into it): this one's tag is made afresh each
     * time and nothing keeps any of it, and the copy was as dear as making it (spark, 2026-12-11: the
     * two were a fifth of the slow ticks' time, all in the autosave's tick).
     */
    @Override
    public void save(java.io.File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        CompoundTag whole = new CompoundTag();
        whole.put("data", save(new CompoundTag(), registries));
        net.minecraft.nbt.NbtUtils.addCurrentDataVersion(whole);
        net.neoforged.neoforge.common.IOUtilities.withIOWorker(() -> {
            try {
                net.neoforged.neoforge.common.IOUtilities.writeNbtCompressed(whole, file.toPath());
            } catch (java.io.IOException e) {
                org.slf4j.LoggerFactory.getLogger("concord").error("Could not save data {}", this, e);
            }
        });
        setDirty(false);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag cl = new ListTag();
        for (Colony c : colonies.values()) {
            cl.add(c.save());
        }
        ListTag sl = new ListTag();
        for (Settlement s : settlements.values()) {
            sl.add(s.save());
        }
        tag.put("colonies", cl);
        tag.put("settlements", sl);
        // Each structure's settings are saved as before, a list per setting.
        ListTag toolList = new ListTag();
        ListTag ml = new ListTag(), nl = new ListTag(), cm = new ListTag(), ll = new ListTag(), dl = new ListTag(),
                rl = new ListTag(), pens = new ListTag(), shops = new ListTag(), sentList = new ListTag(), lists = new ListTag(), mt = new ListTag(), cop = new ListTag(), clamps = new ListTag(), kilns = new ListTag(), ovens = new ListTag(), smelters = new ListTag(), autos = new ListTag(), stillCuts = new ListTag(), kp = new ListTag(), rc = new ListTag(), st = new ListTag(), flows = new ListTag(), boxes = new ListTag(), exportList = new ListTag(), partNames = new ListTag(),
                wl = new ListTag();
        structures.forEach((dim, byPos) -> byPos.forEach((pos, k) -> {
            if (k.marks != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("controller", pos);
                int[] flat = new int[k.marks.size() * 6];
                int i = 0;
                for (Box b : k.marks) {
                    flat[i++] = b.minX(); flat[i++] = b.minY(); flat[i++] = b.minZ();
                    flat[i++] = b.maxX(); flat[i++] = b.maxY(); flat[i++] = b.maxZ();
                }
                m.putIntArray("boxes", flat);
                ml.add(m);
            }
            if (!k.name.isEmpty()) {
                CompoundTag n = new CompoundTag();
                n.putString("dimension", dim);
                n.putLong("controller", pos);
                n.putString("name", k.name);
                nl.add(n);
            }
            if (k.mix != null) {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim);
                f.putLong("farm", pos);
                CompoundTag m = new CompoundTag();
                k.mix.forEach(m::putInt);
                f.put("mix", m);
                cm.add(f);
            }
            if (k.links != null) {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim);
                f.putLong("structure", pos);
                if (k.links[LINK_FROM] != null) f.putLongArray("from", k.links[LINK_FROM]);
                if (k.links[LINK_TO] != null) f.putLongArray("to", k.links[LINK_TO]);
                ll.add(f);
            }
            if (k.draws != null) k.draws.forEach((store, goods) -> {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim);
                f.putLong("structure", pos);
                f.putLong("stockpile", store);
                ListTag items = new ListTag();
                for (String good : goods) items.add(net.minecraft.nbt.StringTag.valueOf(good));
                f.put("goods", items);
                dl.add(f);
            });
            if (k.rules != null) k.rules.forEach((good, list) -> {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim);
                f.putLong("structure", pos);
                f.putString("good", good);
                ListTag rows = new ListTag();
                for (dev.concord.sim.logistics.Distribution.Rule r : list) {
                    CompoundTag row = new CompoundTag();
                    row.putString("to", r.to());
                    row.putString("kind", r.kind().name());
                    row.putDouble("value", r.value());
                    rows.add(row);
                }
                f.put("rules", rows);
                rl.add(f);
            });
            if (k.sent != null) k.sent.goods.forEach((good, tally) -> {
                if (tally.sentToday().isEmpty() && tally.owed().isEmpty()) return;
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim);
                f.putLong("structure", pos);
                f.putLong("day", k.sent.day);
                f.putString("good", good);
                CompoundTag n = new CompoundTag(), o = new CompoundTag();
                tally.sentToday().forEach(n::putLong);
                tally.owed().forEach(o::putDouble);
                f.put("sent", n);
                f.put("owed", o);
                sentList.add(f);
            });
            if (k.allowed != null) k.allowed.forEach((group, items) -> {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim);
                f.putLong("structure", pos);
                f.putString("group", group);
                ListTag its = new ListTag();
                for (String item : items) its.add(net.minecraft.nbt.StringTag.valueOf(item));
                f.put("items", its);
                lists.add(f);
            });
            if (k.coppice != null) for (String sapling : k.coppice) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("lodge", pos);
                m.putString("sapling", sapling);
                cop.add(m);
            }
            if (k.clamp != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("stake", pos);
                ListTag kinds = new ListTag();
                for (String log : k.clamp.kinds()) kinds.add(net.minecraft.nbt.StringTag.valueOf(log));
                m.put("kinds", kinds);
                m.putLong("since", k.clamp.since());
                m.putLong("watched", k.clamp.watched());
                m.putInt("logs", k.clamp.logs());
                m.putLong("outAt", k.clamp.outAt());
                clamps.add(m);
            }
            if (k.kiln != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("crown", pos);
                m.putInt("burnAt", k.kiln.burnAtC());
                ListTag kinds = new ListTag();
                for (String log : k.kiln.kinds()) kinds.add(net.minecraft.nbt.StringTag.valueOf(log));
                m.put("kinds", kinds);
                kilns.add(m);
            }
            if (k.oven != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("top", pos);
                m.putInt("bed", k.oven.bed());
                m.putBoolean("keepGoing", k.oven.keepGoing());
                m.putBoolean("low", k.oven.low());
                ovens.add(m);
            }
            if (k.tools != null) {
                for (Map.Entry<UUID, dev.concord.sim.Tools.Held> e : k.tools.entrySet()) {
                    CompoundTag m = new CompoundTag();
                    m.putString("dimension", dim);
                    m.putLong("top", pos);
                    m.putUUID("villager", e.getKey());
                    m.putString("item", e.getValue().item());
                    m.putString("work", e.getValue().work());
                    m.putDouble("speed", e.getValue().speed());
                    m.putDouble("left", e.getValue().left());
                    m.putDouble("life", e.getValue().life());
                    toolList.add(m);
                }
            }
            if (k.smelter != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("top", pos);
                m.putDouble("charcoal", k.smelter.charcoal());
                m.putBoolean("keepGoing", k.smelter.keepGoing());
                smelters.add(m);
            }
            if (Boolean.TRUE.equals(k.automatic)) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("pos", pos);
                autos.add(m);
            }
            if (k.cuts != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("pos", pos);
                int[] c = new int[k.cuts.length];
                for (int i = 0; i < c.length; i++) c[i] = (int) Math.round(k.cuts[i]);
                m.putIntArray("cuts", c);
                stillCuts.add(m);
            }
            if (k.mineTarget != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("mine", pos);
                m.putDouble("target", k.mineTarget);
                mt.add(m);
            }
            if (k.stores != null) k.stores.forEach((store, part) -> {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("structure", pos);
                m.putLong("store", store);
                m.putString("part", part);
                st.add(m);
            });
            if (k.recipes != null) k.recipes.forEach((machine, recipe) -> {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("workshop", pos);
                m.putLong("machine", machine);
                m.putString("recipe", recipe);
                rc.add(m);
            });
            if (k.flowLines != null) flows.add(lines(dim, pos, k.flowLines));
            if (k.boxLines != null && !k.boxLines.isEmpty()) boxes.add(lines(dim, pos, k.boxLines));
            if (k.exportLines != null && !k.exportLines.isEmpty()) exportList.add(lines(dim, pos, k.exportLines));
            if (k.partNames != null) k.partNames.forEach((part, name) -> {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("workshop", pos);
                m.putLong("part", part);
                m.putString("name", name);
                partNames.add(m);
            });
            if (k.shop != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("market", pos);
                ListTag goods = new ListTag();
                k.shop.goods.forEach((item, sale) -> {
                    CompoundTag g = new CompoundTag();
                    g.putString("item", item);
                    g.putInt("keep", sale.keep);
                    g.putDouble("wanted", sale.wanted);
                    g.putDouble("shelf", sale.shelf);
                    g.putInt("sold", sale.sold);
                    g.putInt("missed", sale.missed);
                    goods.add(g);
                });
                m.put("goods", goods);
                ListTag dropped = new ListTag();
                for (String item : k.shop.dropped) dropped.add(net.minecraft.nbt.StringTag.valueOf(item));
                m.put("dropped", dropped);
                m.putIntArray("days", k.shop.days);
                m.putLong("day", k.shop.day);
                m.putInt("coins", k.shop.coins);
                m.putInt("customers", k.shop.customers);
                m.putInt("without", k.shop.without);
                m.putDouble("gotHours", k.shop.got);
                m.putDouble("missedHours", k.shop.missed);
                shops.add(m);
            }
            if (k.pen != null) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("pen", pos);
                m.putLong("ate", k.pen.ate);
                m.putDouble("grazed", k.pen.grazed);
                CompoundTag fodder = new CompoundTag(), fed = new CompoundTag();
                k.pen.fodder.forEach(fodder::putDouble);
                k.pen.fed.forEach(fed::putDouble);
                m.put("fodder", fodder);
                m.put("fed", fed);
                CompoundTag keep = new CompoundTag();
                k.pen.keep.forEach(keep::putInt);
                m.put("keep", keep);
                pens.add(m);
            }
            if (k.keeps != null) k.keeps.forEach((item, amount) -> {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim);
                m.putLong("workshop", pos);
                m.putString("item", item);
                m.putInt("amount", amount);
                kp.add(m);
            });
            if (k.workplace != null) {
                CompoundTag t = new CompoundTag();
                t.putString("dimension", dim);
                t.putLong("pos", pos);
                t.putInt("prio", k.workplace[0]);
                t.putInt("cap", k.workplace[1]);
                wl.add(t);
            }
        }));
        tag.put("marks", ml);
        tag.put("names", nl);
        ListTag fl = new ListTag();
        for (Map.Entry<String, Map<Long, ItemStack>> dim : filters.entrySet()) {
            for (Map.Entry<Long, ItemStack> e : dim.getValue().entrySet()) {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim.getKey());
                f.putLong("container", e.getKey());
                f.put("item", stack(e.getValue(), registries));
                fl.add(f);
            }
        }
        tag.put("filters", fl);
        tag.putBoolean("filtersChosen", true);
        tag.putBoolean("deathsOff", deathsOff);
        tag.put("cropMix", cm);
        tag.put("links", ll);
        tag.put("linkDraws", dl);
        tag.put("linkRules", rl);
        tag.put("linkSent", sentList);
        tag.put("allowed", lists);
        tag.put("mineTargets", mt);
        tag.put("coppice", cop);
        tag.put("clamps", clamps);
        tag.put("kilns", kilns);
        tag.put("ovens", ovens);
        tag.put("smelters", smelters);
        tag.put("tools", toolList);
        tag.put("automatic", autos);
        tag.put("stillCuts", stillCuts);
        tag.put("keeps", kp);
        tag.put("pens", pens);
        tag.put("shops", shops);
        tag.put("workshopRecipes", rc);
        tag.put("stores", st);
        tag.put("workshopLines", flows);
        tag.put("workshopBoxLines", boxes);
        tag.put("workshopExportLines", exportList);
        tag.put("workshopPartNames", partNames);
        tag.put("workplaces", wl);
        ListTag vl = new ListTag();
        for (VillagerRecord v : villagers.values()) vl.add(v.save());
        tag.put("villagers", vl);
        ListTag hl = new ListTag();
        hands.forEach((who, load) -> {
            if (load.isEmpty()) return;
            CompoundTag h = new CompoundTag();
            h.putUUID("villager", who);
            ListTag items = new ListTag();
            for (ItemStack it : load) if (!it.isEmpty()) items.add(stack(it, registries));
            h.put("items", items);
            hl.add(h);
        });
        tag.put("hands", hl);
        ListTag tl = new ListTag();
        taken.forEach((dim, chunks) -> chunks.forEach((chunk, minerals) -> {
            CompoundTag c = new CompoundTag();
            c.putString("dimension", dim);
            c.putLong("chunk", chunk);
            CompoundTag m = new CompoundTag();
            minerals.forEach(m::putDouble);
            c.put("minerals", m);
            tl.add(c);
        }));
        tag.put("taken", tl);
        ListTag al = new ListTag();
        aquifers.forEach((dim, chunks) -> chunks.forEach((chunk, v) -> {
            CompoundTag c = new CompoundTag();
            c.putString("dimension", dim);
            c.putLong("chunk", chunk);
            c.putDouble("missing", v[0]);
            c.putLong("at", (long) v[1]);
            al.add(c);
        }));
        tag.put("aquifers", al);
        return tag;
    }

    /** Reads a save (public for the game tests' round trip, DataTests). */
    public static ConcordData load(CompoundTag tag, HolderLookup.Provider registries) {
        ConcordData data = new ConcordData();
        data.deathsOff = tag.getBoolean("deathsOff");
        for (Tag t : tag.getList("colonies", Tag.TAG_COMPOUND)) {
            Colony c = Colony.load((CompoundTag) t);
            data.colonies.put(c.id(), c);
            data.colonyByOwner.put(c.owner(), c.id());
        }
        for (Tag t : tag.getList("settlements", Tag.TAG_COMPOUND)) {
            Settlement s = Settlement.load((CompoundTag) t);
            data.settlements.put(s.id(), s);
            data.index(s);
        }
        for (Tag t : tag.getList("marks", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            int[] f = m.getIntArray("boxes");
            List<Box> boxes = new ArrayList<>();
            for (int i = 0; i + 5 < f.length; i += 6) {
                boxes.add(new Box(f[i], f[i + 1], f[i + 2], f[i + 3], f[i + 4], f[i + 5]));
            }
            data.keep(m.getString("dimension"), m.getLong("controller")).marks = boxes;
        }
        for (Tag t : tag.getList("names", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) t;
            data.keep(n.getString("dimension"), n.getLong("controller")).name = n.getString("name");
        }
        for (Tag t : tag.getList("villagers", Tag.TAG_COMPOUND)) {
            VillagerRecord v = VillagerRecord.load((CompoundTag) t);
            data.villagers.put(v.id(), v);
        }
        for (Tag t : tag.getList("workplaces", Tag.TAG_COMPOUND)) {
            CompoundTag w = (CompoundTag) t;
            // "priority" is from before priorities were signed: low, normal, high as 0, 1, 2.
            data.keep(w.getString("dimension"), w.getLong("pos")).workplace =
                    new int[]{w.contains("prio") ? w.getInt("prio") : w.getInt("priority") - 1, w.getInt("cap")};
        }
        for (Tag t : tag.getList("cropMix", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            Map<String, Integer> mix = new java.util.LinkedHashMap<>();
            CompoundTag m = f.getCompound("mix");
            for (String k : m.getAllKeys()) mix.put(k, m.getInt(k));
            data.keep(f.getString("dimension"), f.getLong("farm")).mix = mix;
        }
        for (Tag t : tag.getList("links", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            long[][] l = new long[2][];
            if (f.contains("from")) l[LINK_FROM] = f.getLongArray("from");
            if (f.contains("to")) l[LINK_TO] = f.getLongArray("to");
            data.keep(f.getString("dimension"), f.getLong("structure")).links = l;
        }
        for (Tag t : tag.getList("linkDraws", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            java.util.Set<String> goods = new java.util.TreeSet<>();
            for (Tag item : f.getList("goods", Tag.TAG_STRING)) goods.add(item.getAsString());
            Kept k = data.keep(f.getString("dimension"), f.getLong("structure"));
            if (k.draws == null) k.draws = new HashMap<>();
            k.draws.put(f.getLong("stockpile"), goods);
        }
        for (Tag t : tag.getList("linkRules", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            List<dev.concord.sim.logistics.Distribution.Rule> list = new ArrayList<>();
            for (Tag r : f.getList("rules", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag) r;
                try {
                    list.add(new dev.concord.sim.logistics.Distribution.Rule(row.getString("to"),
                            dev.concord.sim.logistics.Distribution.Kind.valueOf(row.getString("kind")), row.getDouble("value")));
                } catch (IllegalArgumentException e) {
                    // a kind this build doesn't know: the rule is dropped
                }
            }
            Kept k = data.keep(f.getString("dimension"), f.getLong("structure"));
            if (k.rules == null) k.rules = new java.util.LinkedHashMap<>();
            k.rules.put(f.getString("good"), List.copyOf(list));
        }
        for (Tag t : tag.getList("linkSent", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            Kept kept = data.keep(f.getString("dimension"), f.getLong("structure"));
            if (kept.sent == null) kept.sent = new Sent();
            Sent st = kept.sent;
            st.day = f.getLong("day");
            Map<String, Long> n = new HashMap<>();
            Map<String, Double> o = new HashMap<>();
            CompoundTag nt = f.getCompound("sent"), ot = f.getCompound("owed");
            for (String k : nt.getAllKeys()) n.put(k, nt.getLong(k));
            for (String k : ot.getAllKeys()) o.put(k, ot.getDouble(k));
            st.goods.put(f.getString("good"), new dev.concord.sim.logistics.Distribution.Tally(n, o));
        }
        for (Tag t : tag.getList("allowed", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            List<String> items = new ArrayList<>();
            for (Tag item : f.getList("items", Tag.TAG_STRING)) items.add(item.getAsString());
            Kept k = data.keep(f.getString("dimension"), f.getLong("structure"));
            if (k.allowed == null) k.allowed = new HashMap<>();
            k.allowed.put(f.getString("group"), List.copyOf(items));
        }
        // Older saves kept one fuel set per structure.
        for (Tag t : tag.getList("fuels", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            if (!f.contains("fuels")) continue;
            List<String> items = new ArrayList<>();
            for (Tag item : f.getList("fuels", Tag.TAG_STRING)) items.add(item.getAsString());
            Kept k = data.keep(f.getString("dimension"), f.getLong("structure"));
            if (k.allowed == null) k.allowed = new HashMap<>();
            k.allowed.putIfAbsent("concord:fuel", List.copyOf(items));
        }
        for (Tag t : tag.getList("shops", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Shop shop = data.shop(m.getString("dimension"), BlockPos.of(m.getLong("market")));
            for (Tag e : m.getList("goods", Tag.TAG_COMPOUND)) {
                CompoundTag g = (CompoundTag) e;
                Sale sale = new Sale();
                sale.keep = g.getInt("keep");
                sale.wanted = g.getDouble("wanted");
                sale.shelf = g.getDouble("shelf");
                sale.sold = g.getInt("sold");
                sale.missed = g.getInt("missed");
                shop.goods.put(g.getString("item"), sale);
            }
            for (Tag e : m.getList("dropped", Tag.TAG_STRING)) shop.dropped.add(e.getAsString());
            for (int coins : m.getIntArray("days")) shop.days.add(coins);
            shop.day = m.getLong("day");
            shop.coins = m.getInt("coins");
            shop.customers = m.getInt("customers");
            shop.without = m.getInt("without");
            shop.got = m.getDouble("gotHours");
            shop.missed = m.getDouble("missedHours");
        }
        for (Tag t : tag.getList("pens", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Pen pen = data.pen(m.getString("dimension"), BlockPos.of(m.getLong("pen")));
            pen.ate = m.getLong("ate");
            pen.grazed = m.getDouble("grazed");
            CompoundTag fodder = m.getCompound("fodder"), fed = m.getCompound("fed");
            for (String item : fodder.getAllKeys()) pen.fodder.put(item, fodder.getDouble(item));
            for (String kind : fed.getAllKeys()) pen.fed.put(kind, fed.getDouble(kind));
            CompoundTag keep = m.getCompound("keep");
            for (String kind : keep.getAllKeys()) pen.keep.put(kind, keep.getInt(kind));
        }
        for (Tag t : tag.getList("keeps", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Kept k = data.keep(m.getString("dimension"), m.getLong("workshop"));
            if (k.keeps == null) k.keeps = new HashMap<>();
            k.keeps.put(m.getString("item"), m.getInt("amount"));
        }
        for (Tag t : tag.getList("stores", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Kept k = data.keep(m.getString("dimension"), m.getLong("structure"));
            if (k.stores == null) k.stores = new HashMap<>();
            k.stores.put(m.getLong("store"), m.getString("part"));
        }
        for (Tag t : tag.getList("workshopRecipes", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Kept k = data.keep(m.getString("dimension"), m.getLong("workshop"));
            if (k.recipes == null) k.recipes = new HashMap<>();
            k.recipes.put(m.getLong("machine"), m.getString("recipe"));
        }
        for (Tag t : tag.getList("workshopLines", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("workshop")).flowLines = lines(m);
        }
        for (Tag t : tag.getList("workshopBoxLines", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("workshop")).boxLines = lines(m);
        }
        for (Tag t : tag.getList("workshopExportLines", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("workshop")).exportLines = lines(m);
        }
        for (Tag t : tag.getList("workshopPartNames", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Kept k = data.keep(m.getString("dimension"), m.getLong("workshop"));
            if (k.partNames == null) k.partNames = new HashMap<>();
            k.partNames.put(m.getLong("part"), m.getString("name"));
        }
        for (Tag t : tag.getList("coppice", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Kept k = data.keep(m.getString("dimension"), m.getLong("lodge"));
            if (k.coppice == null) k.coppice = new java.util.TreeSet<>();
            k.coppice.add(m.getString("sapling"));
        }
        for (Tag t : tag.getList("clamps", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            List<String> kinds = new ArrayList<>();
            for (Tag x : m.getList("kinds", Tag.TAG_STRING)) kinds.add(x.getAsString());
            data.keep(m.getString("dimension"), m.getLong("stake")).clamp = new dev.concord.sim.Charring.Clamp(List.copyOf(kinds),
                    m.getLong("since"), m.getLong("watched"), m.getInt("logs"), m.getLong("outAt"));
        }
        for (Tag t : tag.getList("kilns", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            List<String> kinds = new ArrayList<>();
            for (Tag x : m.getList("kinds", Tag.TAG_STRING)) kinds.add(x.getAsString());
            data.keep(m.getString("dimension"), m.getLong("crown")).kiln = new dev.concord.sim.Kiln.Setting(m.getInt("burnAt"), List.copyOf(kinds));
        }
        for (Tag t : tag.getList("ovens", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("top")).oven = new dev.concord.sim.Coking.Setting(m.getInt("bed"), m.getBoolean("keepGoing"), m.getBoolean("low"));
        }
        for (Tag t : tag.getList("tools", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            Kept k = data.keep(m.getString("dimension"), m.getLong("top"));
            if (k.tools == null) k.tools = new HashMap<>();
            k.tools.put(m.getUUID("villager"), new dev.concord.sim.Tools.Held(m.getString("item"), m.getString("work"), m.getDouble("speed"), m.getDouble("left"), m.getDouble("life")));
        }
        for (Tag t : tag.getList("smelters", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("top")).smelter = new dev.concord.sim.Smelting.Setting(m.getDouble("charcoal"), m.getBoolean("keepGoing"));
        }
        for (Tag t : tag.getList("automatic", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("pos")).automatic = Boolean.TRUE;
        }
        for (Tag t : tag.getList("stillCuts", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            int[] c = m.getIntArray("cuts");
            double[] cuts = new double[c.length];
            for (int i = 0; i < c.length; i++) cuts[i] = c[i];
            data.keep(m.getString("dimension"), m.getLong("pos")).cuts = dev.concord.sim.TarStill.tidy(cuts);
        }
        for (Tag t : tag.getList("mineTargets", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.keep(m.getString("dimension"), m.getLong("mine")).mineTarget = m.getDouble("target");
        }
        // Filters from before they were the owner's choice set themselves on whatever a container first held: dropped, once.
        for (Tag t : tag.getBoolean("filtersChosen") ? tag.getList("filters", Tag.TAG_COMPOUND) : new ListTag()) {
            CompoundTag f = (CompoundTag) t;
            if (!f.contains("item")) continue;
            ItemStack.parse(registries, f.get("item")).ifPresent(item ->
                    data.filters.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>())
                            .put(f.getLong("container"), item));
        }
        for (Tag t : tag.getList("hands", Tag.TAG_COMPOUND)) {
            CompoundTag h = (CompoundTag) t;
            if (!h.hasUUID("villager")) continue;
            List<ItemStack> load = new ArrayList<>();
            for (Tag it : h.getList("items", Tag.TAG_COMPOUND)) ItemStack.parse(registries, it).ifPresent(load::add);
            if (!load.isEmpty()) data.hands.put(h.getUUID("villager"), load);
        }
        for (Tag t : tag.getList("taken", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            Map<String, Double> minerals = new java.util.TreeMap<>();
            CompoundTag m = c.getCompound("minerals");
            for (String k : m.getAllKeys()) if (m.getDouble(k) > 0) minerals.put(k, m.getDouble(k));
            if (!minerals.isEmpty()) data.taken.computeIfAbsent(c.getString("dimension"), k -> new HashMap<>()).put(c.getLong("chunk"), minerals);
        }
        for (Tag t : tag.getList("aquifers", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            if (c.getDouble("missing") >= 1) data.aquifers.computeIfAbsent(c.getString("dimension"), k -> new HashMap<>())
                    .put(c.getLong("chunk"), new double[]{c.getDouble("missing"), c.getLong("at")});
        }
        return data;
    }
}
