package dev.concord.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.UUID;

/**
 * One villager of a settlement. This is the villager; the entity in the world, if there is one,
 * is just its body. Villagers beyond the physical cap have no entity and are simulated.
 */
public final class VillagerRecord {
    private final UUID id;
    private UUID settlementId;
    private String name;
    private long arrivedGameTime;
    private double[] meals = new double[0];
    /** How well they were watered at their last sittings (0 to 1 each, Thirst), and when they last drank (game time; -1: never). */
    private double[] water = new double[0];
    private long drank = -1;
    /** Where this villager works (a farm controller, in its settlement's dimension), or null if unemployed. */
    private net.minecraft.core.BlockPos workplace;
    /** Kept at their workplace by hand: job allocation never moves them. */
    private boolean pinned;
    /** Game ticks worked per profession ("scholar", "farmer"): where skill comes from. */
    private final java.util.Map<String, Long> worked = new java.util.HashMap<>();
    /** The entity acting as this villager's body, or null if it has none. */
    private UUID entity;
    /** Overwork carried between days (see sim.Fatigue), work ticks in the current day, and which day that is (-1: none yet). */
    private double fatigue;
    private long workToday;
    private long workDay = -1;
    /** Days in a row ending over the fatigue threshold, less one per day under it. */
    private int strainDays;
    /** The most fatigue they've carried this work day: a day that peaks over the threshold counts towards strain. */
    private double peak;
    /** Ticks worked since they last slept (a whole sleepHours): past the baseline, work gets harder. */
    private long awake;
    /** The colony timetable they keep ("" for the standard day), and where each of its farm/study blocks goes. */
    private String timetable = "";
    private final java.util.Map<Integer, net.minecraft.core.BlockPos> shiftPlaces = new java.util.HashMap<>();
    /** Traits (0..1): how far ahead they weigh the food trend, and how much of a falling one they ignore. */
    private double foresight, optimism;
    /** The game tick a child is due (-1: not expecting), and the tick they can check for another (newborns, parents). */
    private long due = -1, restUntil;
    private net.minecraft.core.BlockPos bed;
    /** For villagers born in the colony: the parent (who may since have died), their name, and the tick of the birth (-1: arrived). */
    private UUID parent;
    private String parentName = "";
    private long bornAt = -1;
    /** For villagers born in the colony: the other parent, picked at the birth (null: none was free), and their name. */
    private UUID otherParent;
    private String otherParentName = "";
    /** The game tick their age counts from (before they arrived, for founders), and how long they live (ticks); 0: not set yet. */
    private long birthday;
    private long lifespan;
    /** Ticks walked outside work hours (to and from the Town Hall): counted as work for hunger and fatigue. */
    private long walked;

    public VillagerRecord(UUID id, UUID settlementId, String name, long arrivedGameTime) {
        this.id = id;
        this.settlementId = settlementId;
        this.name = name;
        this.arrivedGameTime = arrivedGameTime;
        double[] t = dev.concord.sim.econ.BirthModule.traitsOf(id);
        this.foresight = t[0];
        this.optimism = t[1];
    }

    public double foresight() {
        return foresight;
    }

    public double optimism() {
        return optimism;
    }

    void setTraits(double foresight, double optimism) {
        this.foresight = foresight;
        this.optimism = optimism;
    }

    public long due() {
        return due;
    }

    public boolean expecting() {
        return due >= 0;
    }

    void setDue(long due) {
        this.due = due;
    }

    public long restUntil() {
        return restUntil;
    }

    void setRestUntil(long tick) {
        this.restUntil = tick;
    }

    /** The bed that's theirs (its head block), or null: kept until it goes or they can't use it (Homes). */
    public net.minecraft.core.BlockPos bed() {
        return bed;
    }

    void setBed(net.minecraft.core.BlockPos bed) {
        this.bed = bed == null ? null : bed.immutable();
    }

    /** The parent's id, or null for a villager who arrived rather than being born here. */
    public UUID parent() {
        return parent;
    }

    public String parentName() {
        return parentName;
    }

    public long bornAt() {
        return bornAt;
    }

    /** The other parent's id, or null (arrived, or nobody was free at the birth). */
    public UUID otherParent() {
        return otherParent;
    }

    public String otherParentName() {
        return otherParentName;
    }

    void setOtherParent(UUID parent, String name) {
        this.otherParent = parent;
        this.otherParentName = name == null ? "" : name;
    }

    /** Whether their age and lifespan have been set. */
    public boolean aged() {
        return lifespan > 0;
    }

    /** The game tick their age counts from. */
    public long birthday() {
        return birthday;
    }

    /** How long they live, in ticks (0: not set yet). */
    public long lifespan() {
        return lifespan;
    }

    void setAge(long birthday, long lifespan) {
        this.birthday = birthday;
        this.lifespan = Math.max(1, lifespan);
    }

    public long walked() {
        return walked;
    }

    void addWalked(long ticks) {
        walked += ticks;
        workToday += ticks;
    }

    void setParent(UUID parent, String parentName, long bornAt) {
        this.parent = parent;
        this.parentName = parentName;
        this.bornAt = bornAt;
    }

    public UUID id() {
        return id;
    }

    public UUID settlementId() {
        return settlementId;
    }

    public String name() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    public long arrivedGameTime() {
        return arrivedGameTime;
    }

    /** How fed this villager was at each recent meal, oldest first (each 0..1). */
    public double[] meals() {
        return meals.clone();
    }

    public double[] water() {
        return water.clone();
    }

    public long drank() {
        return drank;
    }

    void setWater(double[] water, long drank) {
        this.water = water.clone();
        this.drank = drank;
    }

    void setMeals(double[] meals) {
        this.meals = meals.clone();
    }

    /** Moves the villager to another settlement; tenure starts again there. */
    void moveTo(UUID settlementId, long gameTime) {
        shiftPlaces.clear();
        this.settlementId = settlementId;
        this.arrivedGameTime = gameTime;
    }

    public net.minecraft.core.BlockPos workplace() {
        return workplace;
    }

    public boolean pinned() {
        return pinned;
    }

    void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    void setWorkplace(net.minecraft.core.BlockPos workplace) {
        this.workplace = workplace == null ? null : workplace.immutable();
    }

    public long worked(String profession) {
        return worked.getOrDefault(profession, 0L);
    }

    /** Ticks worked at every work they've done (sim/Works: those named there, and machines' own). */
    public java.util.Map<String, Long> worked() {
        return java.util.Collections.unmodifiableMap(worked);
    }

    void addWorked(String profession, long ticks) {
        worked.merge(profession, ticks, Long::sum);
    }

    public double fatigue() {
        return fatigue;
    }

    void setFatigue(double fatigue) {
        this.fatigue = fatigue;
        this.peak = Math.max(peak, fatigue);
    }

    public long workToday() {
        return workToday;
    }

    public long workDay() {
        return workDay;
    }

    void addWorkToday(long ticks) {
        workToday += ticks;
    }

    void setWorkToday(long ticks) {
        workToday = Math.max(0, ticks);
    }

    void setWorked(String profession, long ticks) {
        if (ticks <= 0) worked.remove(profession);
        else worked.put(profession, ticks);
    }

    void setArrived(long gameTime) {
        arrivedGameTime = gameTime;
    }

    public int strainDays() {
        return strainDays;
    }

    public String timetable() {
        return timetable;
    }

    void setTimetable(String timetable) {
        this.timetable = timetable;
        shiftPlaces.clear();
    }

    /** Where a block of their timetable goes (by Timetables.slot: day and index), or null. */
    public net.minecraft.core.BlockPos shiftPlace(int block) {
        return shiftPlaces.get(block);
    }

    public java.util.Map<Integer, net.minecraft.core.BlockPos> shiftPlaces() {
        return java.util.Map.copyOf(shiftPlaces);
    }

    void setShiftPlaces(java.util.Map<Integer, net.minecraft.core.BlockPos> places) {
        shiftPlaces.clear();
        places.forEach((i, p) -> {
            if (p != null) shiftPlaces.put(i, p.immutable());
        });
    }

    public long awake() {
        return awake;
    }

    void setAwake(long ticks) {
        awake = Math.max(0, ticks);
    }

    public double peak() {
        return Math.max(peak, fatigue);
    }

    /** Closes the current work day (if any) with this fatigue and strain, and opens `day`. */
    void startWorkDay(long day, double fatigue, int strainDays) {
        this.strainDays = strainDays;
        this.fatigue = fatigue;
        this.peak = fatigue;
        this.workDay = day;
        this.workToday = 0;
    }

    public UUID entity() {
        return entity;
    }

    void setEntity(UUID entity) {
        this.entity = entity;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        t.putUUID("settlement", settlementId);
        t.putString("name", name);
        t.putLong("arrived", arrivedGameTime);
        ListTag m = new ListTag();
        for (double d : meals) {
            CompoundTag e = new CompoundTag();
            e.putDouble("v", d);
            m.add(e);
        }
        t.put("meals", m);
        if (water.length > 0) t.putLongArray("water", java.util.Arrays.stream(water).mapToLong(Double::doubleToLongBits).toArray());
        if (drank >= 0) t.putLong("drank", drank);
        if (entity != null) t.putUUID("entity", entity);
        if (workplace != null) t.putLong("workplace", workplace.asLong());
        if (pinned) t.putBoolean("pinned", true);
        CompoundTag w = new CompoundTag();
        worked.forEach(w::putLong);
        t.put("worked", w);
        if (fatigue > 0) t.putDouble("fatigue", fatigue);
        if (peak > 0) t.putDouble("peak", peak);
        if (awake > 0) t.putLong("awake", awake);
        if (workToday > 0) t.putLong("workToday", workToday);
        if (workDay >= 0) t.putLong("workDay", workDay);
        if (strainDays > 0) t.putInt("strain", strainDays);
        if (!timetable.isEmpty()) t.putString("timetable", timetable);
        if (!shiftPlaces.isEmpty()) {
            CompoundTag sp = new CompoundTag();
            shiftPlaces.forEach((i, p) -> sp.putLong(String.valueOf(i), p.asLong()));
            t.put("shifts", sp);
        }
        t.putDouble("foresight", foresight);
        t.putDouble("optimism", optimism);
        if (due >= 0) t.putLong("due", due);
        if (restUntil > 0) t.putLong("restUntil", restUntil);
        if (bed != null) t.putLong("bed", bed.asLong());
        if (walked > 0) t.putLong("walked", walked);
        if (parent != null) {
            t.putUUID("parent", parent);
            t.putString("parentName", parentName);
            t.putLong("bornAt", bornAt);
        }
        if (otherParent != null) {
            t.putUUID("otherParent", otherParent);
            t.putString("otherParentName", otherParentName);
        }
        if (lifespan > 0) {
            t.putLong("birthday", birthday);
            t.putLong("lifespan", lifespan);
        }
        return t;
    }

    static VillagerRecord load(CompoundTag t) {
        VillagerRecord v = new VillagerRecord(t.getUUID("id"), t.getUUID("settlement"), t.getString("name"), t.getLong("arrived"));
        ListTag m = t.getList("meals", Tag.TAG_COMPOUND);
        double[] meals = new double[m.size()];
        for (int i = 0; i < meals.length; i++) meals[i] = m.getCompound(i).getDouble("v");
        v.meals = meals;
        v.water = java.util.Arrays.stream(t.getLongArray("water")).mapToDouble(Double::longBitsToDouble).toArray();
        v.drank = t.contains("drank") ? t.getLong("drank") : -1;
        if (t.hasUUID("entity")) v.entity = t.getUUID("entity");
        if (t.contains("workplace")) v.workplace = net.minecraft.core.BlockPos.of(t.getLong("workplace"));
        v.pinned = t.getBoolean("pinned");
        CompoundTag w = t.getCompound("worked");
        java.util.Map<String, Long> saved = new java.util.HashMap<>();
        for (String k : w.getAllKeys()) saved.put(k, w.getLong(k));
        v.worked.putAll(dev.concord.sim.Works.migrate(saved)); // old saves kept experience by profession
        v.fatigue = t.getDouble("fatigue");
        v.peak = t.getDouble("peak");
        v.awake = t.getLong("awake");
        v.workToday = t.getLong("workToday");
        v.workDay = t.contains("workDay") ? t.getLong("workDay") : -1;
        v.strainDays = t.getInt("strain");
        v.timetable = t.getString("timetable");
        CompoundTag sp = t.getCompound("shifts");
        for (String k : sp.getAllKeys()) v.shiftPlaces.put(Integer.parseInt(k), net.minecraft.core.BlockPos.of(sp.getLong(k)));
        if (t.contains("foresight")) v.setTraits(t.getDouble("foresight"), t.getDouble("optimism"));
        v.due = t.contains("due") ? t.getLong("due") : -1;
        v.restUntil = t.getLong("restUntil");
        if (t.contains("bed")) v.bed = net.minecraft.core.BlockPos.of(t.getLong("bed"));
        v.walked = t.getLong("walked");
        if (t.hasUUID("parent")) v.setParent(t.getUUID("parent"), t.getString("parentName"), t.getLong("bornAt"));
        if (t.hasUUID("otherParent")) v.setOtherParent(t.getUUID("otherParent"), t.getString("otherParentName"));
        if (t.getLong("lifespan") > 0) v.setAge(t.getLong("birthday"), t.getLong("lifespan"));
        return v;
    }
}
