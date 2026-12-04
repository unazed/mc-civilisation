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
    /** Marked boxes per dimension, per controller position (BlockPos.asLong). */
    private final Map<String, Map<Long, List<Box>>> marks = new HashMap<>();
    /** Names the player gave structures, by dimension and controller position. */
    private final Map<String, Map<Long, String>> names = new HashMap<>();
    /** Stockpile filters per dimension: container position (BlockPos.asLong) to the item it holds (count 1). */
    private final Map<String, Map<Long, ItemStack>> filters = new HashMap<>();

    /** Every villager, by id. */
    private final Map<UUID, VillagerRecord> villagers = new HashMap<>();
    /** Per workplace (dimension, position): priority (a signed number, JobAllocation.LOW to HIGH) and cap (-1 for none). */
    private final Map<String, Map<Long, int[]>> workplaces = new HashMap<>();
    /** Each farm's crop mix: dimension, farm position, then seed item id to percent. */
    private final Map<String, Map<Long, Map<String, Integer>>> cropMix = new HashMap<>();
    /**
     * The stockpiles a structure is linked to, by dimension and controller position: {takes from,
     * delivers to}, each a list of stockpile positions in order, or null while it hasn't been set
     * (the structure then uses every stockpile, and delivers to the nearest).
     */
    private final Map<String, Map<Long, long[][]>> links = new HashMap<>();
    /**
     * The goods a structure draws from each stockpile it takes from (by dimension, structure,
     * stockpile), where the chief has chosen; a link with no entry provides everything it wants.
     */
    private final Map<String, Map<Long, Map<Long, java.util.Set<String>>>> draws = new HashMap<>();
    /** A structure's own rules for sharing out a good (by dimension, controller, good); none: the default. */
    private final Map<String, Map<Long, Map<String, List<dev.concord.sim.logistics.Distribution.Rule>>>> rules = new HashMap<>();

    /** What a structure has sent where today, a good at a time, and which day that is. */
    private static final class Sent {
        long day = -1;
        final Map<String, dev.concord.sim.logistics.Distribution.Tally> goods = new HashMap<>();
    }

    private final Map<String, Map<Long, Sent>> sent = new HashMap<>();
    /** A structure's grouped imports' allowed members (item ids, in priority order) by group, where the chief has chosen them. */
    private final Map<String, Map<Long, Map<String, List<String>>>> allowed = new HashMap<>();
    /** Each mine's target in units a day, where its chief has set one. */
    private final Map<String, Map<Long, Double>> mineTargets = new HashMap<>();
    /** Workshops' planned import rates (items a game hour), by dimension, controller and item. */
    private final Map<String, Map<Long, Map<String, Double>>> plans = new HashMap<>();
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

    public List<Box> marks(String dimension, BlockPos controller) {
        Map<Long, List<Box>> dim = marks.get(dimension);
        List<Box> list = dim == null ? null : dim.get(controller.asLong());
        return list == null ? List.of() : List.copyOf(list);
    }

    /** Boxes marked by every controller in this dimension except the given one, within range blocks of it. */
    public List<Box> otherMarksNear(String dimension, BlockPos controller, int range) {
        Map<Long, List<Box>> dim = marks.get(dimension);
        if (dim == null) {
            return List.of();
        }
        Box area = new Box(controller.getX(), controller.getY(), controller.getZ(),
                controller.getX(), controller.getY(), controller.getZ()).grow(range);
        List<Box> out = new ArrayList<>();
        for (Map.Entry<Long, List<Box>> e : dim.entrySet()) {
            if (e.getKey() == controller.asLong()) {
                continue;
            }
            for (Box b : e.getValue()) {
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
        Map<Long, List<Box>> dim = marks.get(dimension);
        List<BlockPos> out = new ArrayList<>();
        if (dim != null) {
            for (long p : dim.keySet()) out.add(BlockPos.of(p));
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

    /** Adds or replaces a colony timetable (with no name: its standard week). Villagers on one that changed start their shift places over. */
    public void putTimetable(Colony c, dev.concord.sim.Timetables.Week t) {
        c.putTimetable(t);
        for (Settlement s : settlementsOf(c)) {
            for (VillagerRecord v : villagersOf(s)) if (v.timetable().equals(t.name())) v.setShiftPlaces(Map.of());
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
                if (!v.timetable().equals(name)) continue;
                if (name.isEmpty()) v.setShiftPlaces(Map.of());
                else v.setTimetable("");
            }
        }
        setDirty();
        return true;
    }

    // ---- jobs ----

    private int[] workplace(String dimension, BlockPos pos) {
        Map<Long, int[]> dim = workplaces.get(dimension);
        int[] w = dim == null ? null : dim.get(pos.asLong());
        return w == null ? new int[]{dev.concord.sim.JobAllocation.NORMAL, -1} : w;
    }

    public int priority(String dimension, BlockPos pos) {
        return workplace(dimension, pos)[0];
    }

    /** At most this many workers, or -1 for no cap. */
    public int cap(String dimension, BlockPos pos) {
        return workplace(dimension, pos)[1];
    }

    public void setWorkplaceSettings(String dimension, BlockPos pos, int priority, int cap) {
        workplaces.computeIfAbsent(dimension, k -> new HashMap<>()).put(pos.asLong(), new int[]{priority, cap});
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
        Map<Long, Map<String, Integer>> dim = cropMix.get(dimension);
        Map<String, Integer> m = dim == null ? null : dim.get(farm.asLong());
        return m == null ? Map.of() : java.util.Collections.unmodifiableMap(m);
    }

    public void setCropMix(String dimension, BlockPos farm, Map<String, Integer> mix) {
        Map<String, Integer> m = new java.util.LinkedHashMap<>();
        mix.forEach((k, v) -> {
            if (v > 0) m.put(k, v);
        });
        cropMix.computeIfAbsent(dimension, k -> new HashMap<>()).put(farm.asLong(), m);
        setDirty();
    }

    /** A mine's mix: kept as given, zeros and all, so a mix with every share at nothing stays set. */
    public void setMineMix(String dimension, BlockPos mine, Map<String, Integer> mix) {
        cropMix.computeIfAbsent(dimension, k -> new HashMap<>()).put(mine.asLong(), new java.util.LinkedHashMap<>(mix));
        setDirty();
    }

    public void forgetCropMix(String dimension, BlockPos farm) {
        Map<Long, Map<String, Integer>> dim = cropMix.get(dimension);
        if (dim != null && dim.remove(farm.asLong()) != null) setDirty();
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

    public void setSurvey(Colony c, String dimension, long chunk, dev.concord.sim.mining.Survey s) {
        c.putSurvey(dimension, chunk, s);
        setDirty();
    }

    /** A workshop's planned import rates (items a game hour): an import without one is taken as whatever's in stock. */
    public Map<String, Double> plans(String dimension, BlockPos workshop) {
        return plans.getOrDefault(dimension, Map.of()).getOrDefault(workshop.asLong(), Map.of());
    }

    /** Plans an import's rate (null: no plan). */
    public void setPlan(String dimension, BlockPos workshop, String item, Double rate) {
        Map<String, Double> m = plans.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(workshop.asLong(), k -> new HashMap<>());
        if (rate == null) m.remove(item);
        else m.put(item, Math.max(0, rate));
        setDirty();
    }

    /** A mine's target in units a day, or empty: the chief hasn't set one (one novice's day, Mines.target). */
    public Optional<Double> mineTarget(String dimension, BlockPos mine) {
        return Optional.ofNullable(mineTargets.getOrDefault(dimension, Map.of()).get(mine.asLong()));
    }

    /** Sets a mine's target (null: back to the default). */
    public void setMineTarget(String dimension, BlockPos mine, Double units) {
        if (units == null) {
            Map<Long, Double> dim = mineTargets.get(dimension);
            if (dim == null || dim.remove(mine.asLong()) == null) return;
        } else {
            mineTargets.computeIfAbsent(dimension, k -> new HashMap<>()).put(mine.asLong(), Math.max(0, units));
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
        Map<Long, long[][]> dim = links.get(dimension);
        long[][] l = dim == null ? null : dim.get(structure.asLong());
        if (l == null || l[side] == null) return null;
        List<BlockPos> out = new java.util.ArrayList<>();
        for (long p : l[side]) out.add(BlockPos.of(p));
        return out;
    }

    public void setLinks(String dimension, BlockPos structure, int side, List<BlockPos> stockpiles) {
        long[][] l = links.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(structure.asLong(), k -> new long[2][]);
        l[side] = stockpiles.stream().mapToLong(BlockPos::asLong).distinct().toArray();
        setDirty();
    }

    /** The goods a structure draws from a stockpile, or null: everything it wants. */
    public java.util.Set<String> draws(String dimension, BlockPos structure, BlockPos stockpile) {
        Map<Long, Map<Long, java.util.Set<String>>> dim = draws.get(dimension);
        Map<Long, java.util.Set<String>> by = dim == null ? null : dim.get(structure.asLong());
        return by == null ? null : by.get(stockpile.asLong());
    }

    /** Sets the goods a structure draws from a stockpile; null: everything. */
    public void setDraws(String dimension, BlockPos structure, BlockPos stockpile, java.util.Set<String> goods) {
        if (goods == null) {
            Map<Long, Map<Long, java.util.Set<String>>> dim = draws.get(dimension);
            Map<Long, java.util.Set<String>> by = dim == null ? null : dim.get(structure.asLong());
            if (by != null && by.remove(stockpile.asLong()) != null) {
                if (by.isEmpty()) dim.remove(structure.asLong());
                setDirty();
            }
            return;
        }
        draws.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(structure.asLong(), k -> new HashMap<>())
                .put(stockpile.asLong(), new java.util.TreeSet<>(goods));
        setDirty();
    }

    public void forgetLinks(String dimension, BlockPos structure) {
        Map<Long, long[][]> dim = links.get(dimension);
        if (dim != null && dim.remove(structure.asLong()) != null) setDirty();
        Map<Long, Map<Long, java.util.Set<String>>> d = draws.get(dimension);
        if (d != null && d.remove(structure.asLong()) != null) setDirty();
        Map<Long, Map<String, List<dev.concord.sim.logistics.Distribution.Rule>>> r = rules.get(dimension);
        if (r != null && r.remove(structure.asLong()) != null) setDirty();
        Map<Long, Sent> t = sent.get(dimension);
        if (t != null && t.remove(structure.asLong()) != null) setDirty();
        Map<Long, Map<String, List<String>>> f = allowed.get(dimension);
        if (f != null && f.remove(structure.asLong()) != null) setDirty();
    }

    /**
     * Everything kept for a structure at a controller: its marks, name, priority and cap, crop or
     * mineral mix, links and their rules, mine target and import plan. Called when the controller
     * goes, so one placed there later starts clean.
     */
    public void forgetStructure(String dimension, BlockPos controller) {
        long at = controller.asLong();
        for (Map<String, ? extends Map<Long, ?>> m : List.of(marks, names, workplaces, cropMix, mineTargets, plans)) {
            Map<Long, ?> dim = m.get(dimension);
            if (dim != null && dim.remove(at) != null) setDirty();
        }
        forgetLinks(dimension, controller);
    }

    /** A grouped import's allowed members in priority order, or null while the chief hasn't chosen (then the group's default). */
    public List<String> allowed(String dimension, BlockPos structure, String group) {
        Map<Long, Map<String, List<String>>> dim = allowed.get(dimension);
        Map<String, List<String>> at = dim == null ? null : dim.get(structure.asLong());
        return at == null ? null : at.get(group);
    }

    public void setAllowed(String dimension, BlockPos structure, String group, List<String> items) {
        allowed.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(structure.asLong(), k -> new HashMap<>())
                .put(group, List.copyOf(items));
        setDirty();
    }

    /** A structure's own rules for a good, in order; null while it has none (then the default applies). */
    public List<dev.concord.sim.logistics.Distribution.Rule> rules(String dimension, BlockPos structure, String good) {
        Map<String, List<dev.concord.sim.logistics.Distribution.Rule>> byGood = rulesOf(dimension, structure);
        return byGood.get(good);
    }

    /** Every good a structure has its own rules for. */
    public Map<String, List<dev.concord.sim.logistics.Distribution.Rule>> rulesOf(String dimension, BlockPos structure) {
        Map<Long, Map<String, List<dev.concord.sim.logistics.Distribution.Rule>>> dim = rules.get(dimension);
        Map<String, List<dev.concord.sim.logistics.Distribution.Rule>> byGood = dim == null ? null : dim.get(structure.asLong());
        return byGood == null ? Map.of() : java.util.Collections.unmodifiableMap(byGood);
    }

    public void setRules(String dimension, BlockPos structure, String good, List<dev.concord.sim.logistics.Distribution.Rule> list) {
        rules.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(structure.asLong(), k -> new java.util.LinkedHashMap<>())
                .put(good, List.copyOf(list));
        setDirty();
    }

    /** What a structure has sent of a good today: a new count each day. Changing it needs {@link #sentChanged}. */
    public dev.concord.sim.logistics.Distribution.Tally sent(String dimension, BlockPos structure, String good, long day) {
        Sent s = sent.computeIfAbsent(dimension, k -> new HashMap<>()).computeIfAbsent(structure.asLong(), k -> new Sent());
        if (s.day != day) {
            s.day = day;
            s.goods.values().forEach(dev.concord.sim.logistics.Distribution.Tally::newDay);
            setDirty();
        }
        return s.goods.computeIfAbsent(good, k -> new dev.concord.sim.logistics.Distribution.Tally());
    }

    /** How many of a good a structure has sent to a destination on a day, without touching the tallies (0 for another day). */
    public long sentOn(String dimension, BlockPos structure, String good, String to, long day) {
        Map<Long, Sent> dim = sent.get(dimension);
        Sent s = dim == null ? null : dim.get(structure.asLong());
        if (s == null || s.day != day) return 0;
        dev.concord.sim.logistics.Distribution.Tally t = s.goods.get(good);
        return t == null ? 0 : t.sent(to);
    }

    /** How many of a good a structure has sent anywhere on a day, without touching the tallies. */
    public long sentTotal(String dimension, BlockPos structure, String good, long day) {
        Map<Long, Sent> dim = sent.get(dimension);
        Sent s = dim == null ? null : dim.get(structure.asLong());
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
        Map<Long, String> dim = names.get(dimension);
        return dim == null ? "" : dim.getOrDefault(controller.asLong(), "");
    }

    /** Names a structure; a blank name forgets it. */
    public void setStructureName(String dimension, BlockPos controller, String name) {
        if (name.isBlank()) {
            Map<Long, String> dim = names.get(dimension);
            if (dim != null && dim.remove(controller.asLong()) != null) setDirty();
            return;
        }
        names.computeIfAbsent(dimension, k -> new HashMap<>()).put(controller.asLong(), name);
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
        Map<Long, List<Box>> dim = marks.computeIfAbsent(dimension, k -> new HashMap<>());
        if (boxes.isEmpty()) {
            dim.remove(controller.asLong());
        } else {
            dim.put(controller.asLong(), new ArrayList<>(boxes));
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
        ListTag ml = new ListTag();
        for (Map.Entry<String, Map<Long, List<Box>>> dim : marks.entrySet()) {
            for (Map.Entry<Long, List<Box>> e : dim.getValue().entrySet()) {
                CompoundTag m = new CompoundTag();
                m.putString("dimension", dim.getKey());
                m.putLong("controller", e.getKey());
                int[] flat = new int[e.getValue().size() * 6];
                int i = 0;
                for (Box b : e.getValue()) {
                    flat[i++] = b.minX(); flat[i++] = b.minY(); flat[i++] = b.minZ();
                    flat[i++] = b.maxX(); flat[i++] = b.maxY(); flat[i++] = b.maxZ();
                }
                m.putIntArray("boxes", flat);
                ml.add(m);
            }
        }
        tag.put("colonies", cl);
        tag.put("settlements", sl);
        tag.put("marks", ml);
        ListTag nl = new ListTag();
        names.forEach((dim, byPos) -> byPos.forEach((pos, name) -> {
            CompoundTag n = new CompoundTag();
            n.putString("dimension", dim);
            n.putLong("controller", pos);
            n.putString("name", name);
            nl.add(n);
        }));
        tag.put("names", nl);
        ListTag fl = new ListTag();
        for (Map.Entry<String, Map<Long, ItemStack>> dim : filters.entrySet()) {
            for (Map.Entry<Long, ItemStack> e : dim.getValue().entrySet()) {
                CompoundTag f = new CompoundTag();
                f.putString("dimension", dim.getKey());
                f.putLong("container", e.getKey());
                f.put("item", e.getValue().save(registries));
                fl.add(f);
            }
        }
        tag.put("filters", fl);
        ListTag cm = new ListTag();
        cropMix.forEach((dim, farms) -> farms.forEach((pos, mix) -> {
            CompoundTag f = new CompoundTag();
            f.putString("dimension", dim);
            f.putLong("farm", pos);
            CompoundTag m = new CompoundTag();
            mix.forEach(m::putInt);
            f.put("mix", m);
            cm.add(f);
        }));
        tag.put("cropMix", cm);
        ListTag ll = new ListTag();
        links.forEach((dim, byPos) -> byPos.forEach((pos, l) -> {
            CompoundTag f = new CompoundTag();
            f.putString("dimension", dim);
            f.putLong("structure", pos);
            if (l[LINK_FROM] != null) f.putLongArray("from", l[LINK_FROM]);
            if (l[LINK_TO] != null) f.putLongArray("to", l[LINK_TO]);
            ll.add(f);
        }));
        tag.put("links", ll);
        ListTag dl = new ListTag();
        draws.forEach((dim, byPos) -> byPos.forEach((pos, byStore) -> byStore.forEach((store, goods) -> {
            CompoundTag f = new CompoundTag();
            f.putString("dimension", dim);
            f.putLong("structure", pos);
            f.putLong("stockpile", store);
            ListTag items = new ListTag();
            for (String good : goods) items.add(net.minecraft.nbt.StringTag.valueOf(good));
            f.put("goods", items);
            dl.add(f);
        })));
        tag.put("linkDraws", dl);
        ListTag rl = new ListTag();
        rules.forEach((dim, byPos) -> byPos.forEach((pos, byGood) -> byGood.forEach((good, list) -> {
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
        })));
        tag.put("linkRules", rl);
        ListTag sentList = new ListTag();
        sent.forEach((dim, byPos) -> byPos.forEach((pos, st) -> st.goods.forEach((good, tally) -> {
            if (tally.sentToday().isEmpty() && tally.owed().isEmpty()) return;
            CompoundTag f = new CompoundTag();
            f.putString("dimension", dim);
            f.putLong("structure", pos);
            f.putLong("day", st.day);
            f.putString("good", good);
            CompoundTag n = new CompoundTag(), o = new CompoundTag();
            tally.sentToday().forEach(n::putLong);
            tally.owed().forEach(o::putDouble);
            f.put("sent", n);
            f.put("owed", o);
            sentList.add(f);
        })));
        tag.put("linkSent", sentList);
        ListTag lists = new ListTag();
        allowed.forEach((dim, byPos) -> byPos.forEach((pos, byGroup) -> byGroup.forEach((group, items) -> {
            CompoundTag f = new CompoundTag();
            f.putString("dimension", dim);
            f.putLong("structure", pos);
            f.putString("group", group);
            ListTag its = new ListTag();
            for (String item : items) its.add(net.minecraft.nbt.StringTag.valueOf(item));
            f.put("items", its);
            lists.add(f);
        })));
        tag.put("allowed", lists);
        ListTag mt = new ListTag();
        mineTargets.forEach((dim, byPos) -> byPos.forEach((pos, units) -> {
            CompoundTag m = new CompoundTag();
            m.putString("dimension", dim);
            m.putLong("mine", pos);
            m.putDouble("target", units);
            mt.add(m);
        }));
        tag.put("mineTargets", mt);
        ListTag pl = new ListTag();
        plans.forEach((dim, byPos) -> byPos.forEach((pos, items) -> items.forEach((item, rate) -> {
            CompoundTag m = new CompoundTag();
            m.putString("dimension", dim);
            m.putLong("workshop", pos);
            m.putString("item", item);
            m.putDouble("rate", rate);
            pl.add(m);
        })));
        tag.put("plans", pl);
        ListTag wl = new ListTag();
        workplaces.forEach((dim, map) -> map.forEach((pos, w) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dimension", dim);
            t.putLong("pos", pos);
            t.putInt("prio", w[0]);
            t.putInt("cap", w[1]);
            wl.add(t);
        }));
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
            for (ItemStack it : load) if (!it.isEmpty()) items.add(it.save(registries));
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

    private static ConcordData load(CompoundTag tag, HolderLookup.Provider registries) {
        ConcordData data = new ConcordData();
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
            data.marks.computeIfAbsent(m.getString("dimension"), k -> new HashMap<>()).put(m.getLong("controller"), boxes);
        }
        for (Tag t : tag.getList("names", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) t;
            data.names.computeIfAbsent(n.getString("dimension"), k -> new HashMap<>()).put(n.getLong("controller"), n.getString("name"));
        }
        for (Tag t : tag.getList("villagers", Tag.TAG_COMPOUND)) {
            VillagerRecord v = VillagerRecord.load((CompoundTag) t);
            data.villagers.put(v.id(), v);
        }
        for (Tag t : tag.getList("workplaces", Tag.TAG_COMPOUND)) {
            CompoundTag w = (CompoundTag) t;
            data.workplaces.computeIfAbsent(w.getString("dimension"), k -> new HashMap<>())
                    // "priority" is from before priorities were signed: low, normal, high as 0, 1, 2.
                    .put(w.getLong("pos"), new int[]{w.contains("prio") ? w.getInt("prio") : w.getInt("priority") - 1, w.getInt("cap")});
        }
        for (Tag t : tag.getList("cropMix", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            Map<String, Integer> mix = new java.util.LinkedHashMap<>();
            CompoundTag m = f.getCompound("mix");
            for (String k : m.getAllKeys()) mix.put(k, m.getInt(k));
            data.cropMix.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>()).put(f.getLong("farm"), mix);
        }
        for (Tag t : tag.getList("links", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            long[][] l = new long[2][];
            if (f.contains("from")) l[LINK_FROM] = f.getLongArray("from");
            if (f.contains("to")) l[LINK_TO] = f.getLongArray("to");
            data.links.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>()).put(f.getLong("structure"), l);
        }
        for (Tag t : tag.getList("linkDraws", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            java.util.Set<String> goods = new java.util.TreeSet<>();
            for (Tag item : f.getList("goods", Tag.TAG_STRING)) goods.add(item.getAsString());
            data.draws.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>())
                    .computeIfAbsent(f.getLong("structure"), k -> new HashMap<>()).put(f.getLong("stockpile"), goods);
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
            data.rules.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>())
                    .computeIfAbsent(f.getLong("structure"), k -> new java.util.LinkedHashMap<>()).put(f.getString("good"), List.copyOf(list));
        }
        for (Tag t : tag.getList("linkSent", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            Sent st = data.sent.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>())
                    .computeIfAbsent(f.getLong("structure"), k -> new Sent());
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
            data.allowed.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>()).computeIfAbsent(f.getLong("structure"), k -> new HashMap<>())
                    .put(f.getString("group"), List.copyOf(items));
        }
        // Older saves kept one fuel set per structure.
        for (Tag t : tag.getList("fuels", Tag.TAG_COMPOUND)) {
            CompoundTag f = (CompoundTag) t;
            if (!f.contains("fuels")) continue;
            List<String> items = new ArrayList<>();
            for (Tag item : f.getList("fuels", Tag.TAG_STRING)) items.add(item.getAsString());
            data.allowed.computeIfAbsent(f.getString("dimension"), k -> new HashMap<>()).computeIfAbsent(f.getLong("structure"), k -> new HashMap<>())
                    .putIfAbsent("concord:fuel", List.copyOf(items));
        }
        for (Tag t : tag.getList("plans", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.plans.computeIfAbsent(m.getString("dimension"), k -> new HashMap<>()).computeIfAbsent(m.getLong("workshop"), k -> new HashMap<>())
                    .put(m.getString("item"), m.getDouble("rate"));
        }
        for (Tag t : tag.getList("mineTargets", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) t;
            data.mineTargets.computeIfAbsent(m.getString("dimension"), k -> new HashMap<>()).put(m.getLong("mine"), m.getDouble("target"));
        }
        for (Tag t : tag.getList("filters", Tag.TAG_COMPOUND)) {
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
