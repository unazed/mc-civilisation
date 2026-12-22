package dev.concord.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A named group of settlements under one owner. The first settlement is the capital. */
public final class Colony {
    private final UUID id;
    private final UUID owner;
    private String name;
    private final List<UUID> settlements = new ArrayList<>();
    private ResearchState research = new ResearchState();
    /** Named work timetables (a week each), in the order they were made. */
    private final List<dev.concord.sim.Timetables.Week> timetables = new ArrayList<>();

    /** Something that happened: the level's day time then, what kind (lang concord.event.KIND), and its names. */
    public record Event(long time, String kind, List<String> args) {
    }

    /** How many events are kept. */
    public static final int EVENTS = 40;
    /** The colony's latest events, oldest first. */
    private final List<Event> events = new ArrayList<>();

    public List<Event> events() {
        return List.copyOf(events);
    }

    void log(Event e) {
        events.add(e);
        while (events.size() > EVENTS) events.remove(0);
    }

    public Colony(UUID id, UUID owner, String name) {
        this.id = id;
        this.owner = owner;
        this.name = name;
    }

    public UUID id() {
        return id;
    }

    public UUID owner() {
        return owner;
    }

    public String name() {
        return name;
    }

    public void rename(String name) {
        this.name = name;
    }

    public ResearchState research() {
        return research;
    }

    public List<dev.concord.sim.Timetables.Week> timetables() {
        return List.copyOf(timetables);
    }

    /** The standard week as the chief has changed it, or null: then it's the config's (Shifts.standardWeek). */
    private dev.concord.sim.Timetables.Week standard;

    public java.util.Optional<dev.concord.sim.Timetables.Week> standard() {
        return java.util.Optional.ofNullable(standard);
    }

    /** Jobs' own weeks, by profession, where the chief has changed them (Shifts.jobWeek). */
    private final java.util.Map<String, dev.concord.sim.Timetables.Week> jobWeeks = new java.util.TreeMap<>();

    /** The week a profession's been given, or null. */
    public dev.concord.sim.Timetables.Week jobWeek(String profession) {
        return jobWeeks.get(profession);
    }

    /** A named timetable; the standard week has no name and isn't one of these, nor are the jobs' own. */
    public java.util.Optional<dev.concord.sim.Timetables.Week> timetable(String name) {
        return timetables.stream().filter(t -> t.name().equals(name)).findFirst();
    }

    /** Adds or replaces (by name) a timetable. */
    void putTimetable(dev.concord.sim.Timetables.Week t) {
        if (t.name().startsWith(dev.concord.sim.Timetables.Week.JOBS)) {
            var job = dev.concord.sim.Timetables.Week.job(t.name());
            // With no job hours in it, whoever has the job would lose it for following its week, and get it back for not.
            if (job != null && t.hasJob()) jobWeeks.put(job.id(), t);
            return;
        }
        if (t.name().isEmpty()) { // the standard week
            standard = t;
            return;
        }
        for (int i = 0; i < timetables.size(); i++) {
            if (timetables.get(i).name().equals(t.name())) {
                timetables.set(i, t);
                return;
            }
        }
        timetables.add(t);
    }

    boolean removeTimetable(String name) {
        if (name.isEmpty()) { // the standard week goes back to the config's
            boolean was = standard != null;
            standard = null;
            return was;
        }
        if (name.startsWith(dev.concord.sim.Timetables.Week.JOBS)) {
            return jobWeeks.remove(name.substring(dev.concord.sim.Timetables.Week.JOBS.length())) != null;
        }
        return timetables.removeIf(t -> t.name().equals(name));
    }

    /** What the colony knows of the ground: per dimension, per chunk (ChunkPos.toLong), as it was when looked at. */
    private final java.util.Map<String, java.util.Map<Long, dev.concord.sim.mining.Survey>> surveys = new java.util.HashMap<>();

    java.util.Optional<dev.concord.sim.mining.Survey> survey(String dimension, long chunk) {
        return java.util.Optional.ofNullable(surveys.getOrDefault(dimension, java.util.Map.of()).get(chunk));
    }

    java.util.Map<Long, dev.concord.sim.mining.Survey> surveys(String dimension) {
        return java.util.Collections.unmodifiableMap(surveys.getOrDefault(dimension, java.util.Map.of()));
    }

    void putSurvey(String dimension, long chunk, dev.concord.sim.mining.Survey s) {
        surveys.computeIfAbsent(dimension, k -> new java.util.HashMap<>()).put(chunk, s);
    }

    /** Settlement ids in founding order. */
    public List<UUID> settlements() {
        return settlements;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putUUID("owner", owner);
        tag.putString("name", name);
        ListTag list = new ListTag();
        for (UUID s : settlements) {
            list.add(NbtUtils.createUUID(s));
        }
        tag.put("settlements", list);
        tag.put("research", research.save());
        ListTag tt = new ListTag();
        for (dev.concord.sim.Timetables.Week w : timetables) tt.add(saveWeek(w));
        tag.put("timetables", tt);
        if (standard != null) tag.put("standard", saveWeek(standard));
        ListTag jw = new ListTag();
        for (dev.concord.sim.Timetables.Week w : jobWeeks.values()) jw.add(saveWeek(w));
        tag.put("jobWeeks", jw);
        ListTag ev = new ListTag();
        for (Event e : events) {
            CompoundTag t = new CompoundTag();
            t.putLong("time", e.time());
            t.putString("kind", e.kind());
            ListTag args = new ListTag();
            for (String a : e.args()) args.add(net.minecraft.nbt.StringTag.valueOf(a));
            t.put("args", args);
            ev.add(t);
        }
        tag.put("events", ev);
        ListTag sv = new ListTag();
        surveys.forEach((dim, chunks) -> chunks.forEach((chunk, s) -> {
            CompoundTag t = new CompoundTag();
            t.putString("dimension", dim);
            t.putLong("chunk", chunk);
            t.putLong("time", s.time());
            CompoundTag m = new CompoundTag();
            s.abundance().forEach(m::putDouble);
            t.put("minerals", m);
            sv.add(t);
        }));
        tag.put("surveys", sv);
        return tag;
    }

    private static CompoundTag saveWeek(dev.concord.sim.Timetables.Week w) {
        CompoundTag e = new CompoundTag();
        e.putString("name", w.name());
        ListTag days = new ListTag();
        for (dev.concord.sim.Timetables.Timetable t : w.days()) {
            CompoundTag d = new CompoundTag();
            ListTag blocks = new ListTag();
            for (dev.concord.sim.Timetables.Block b : t.blocks()) {
                CompoundTag bt = new CompoundTag();
                bt.putString("kind", b.kind());
                bt.putInt("start", b.start());
                bt.putInt("end", b.end());
                blocks.add(bt);
            }
            d.put("blocks", blocks);
            d.putInt("meal", t.meal());
            days.add(d);
        }
        e.put("days", days);
        return e;
    }

    private static dev.concord.sim.Timetables.Week loadWeek(CompoundTag e) {
        String name = e.getString("name");
        ListTag days = e.getList("days", Tag.TAG_COMPOUND);
        // From before weeks: one day, kept every day.
        if (days.size() != dev.concord.sim.Timetables.DAYS) return dev.concord.sim.Timetables.Week.of(day(name, e));
        List<dev.concord.sim.Timetables.Timetable> week = new ArrayList<>();
        for (Tag d : days) week.add(day(name, (CompoundTag) d));
        return new dev.concord.sim.Timetables.Week(name, week);
    }

    static Colony load(CompoundTag tag) {
        Colony c = new Colony(tag.getUUID("id"), tag.getUUID("owner"), tag.getString("name"));
        for (Tag t : tag.getList("settlements", Tag.TAG_INT_ARRAY)) {
            c.settlements.add(NbtUtils.loadUUID(t));
        }
        if (tag.contains("research")) c.research = ResearchState.load(tag.getCompound("research"));
        for (Tag t : tag.getList("events", Tag.TAG_COMPOUND)) {
            CompoundTag e = (CompoundTag) t;
            List<String> args = new ArrayList<>();
            for (Tag a : e.getList("args", Tag.TAG_STRING)) args.add(a.getAsString());
            c.events.add(new Event(e.getLong("time"), e.getString("kind"), List.copyOf(args)));
        }
        for (Tag t : tag.getList("timetables", Tag.TAG_COMPOUND)) {
            c.timetables.add(loadWeek((CompoundTag) t));
        }
        if (tag.contains("standard")) c.standard = loadWeek(tag.getCompound("standard"));
        for (Tag t : tag.getList("jobWeeks", Tag.TAG_COMPOUND)) c.putTimetable(loadWeek((CompoundTag) t));
        for (Tag t : tag.getList("surveys", Tag.TAG_COMPOUND)) {
            CompoundTag s = (CompoundTag) t;
            java.util.Map<String, Double> minerals = new java.util.TreeMap<>();
            CompoundTag m = s.getCompound("minerals");
            for (String k : m.getAllKeys()) minerals.put(k, m.getDouble(k));
            c.putSurvey(s.getString("dimension"), s.getLong("chunk"), new dev.concord.sim.mining.Survey(s.getLong("time"), minerals));
        }
        return c;
    }

    private static dev.concord.sim.Timetables.Timetable day(String name, CompoundTag e) {
        List<dev.concord.sim.Timetables.Block> blocks = new ArrayList<>();
        for (Tag b : e.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag bt = (CompoundTag) b;
            String kind = bt.getString("kind");
            if (kind.equals("bake")) kind = dev.concord.sim.Professions.WORKSHOP.block(); // bakehouses became workshops
            blocks.add(new dev.concord.sim.Timetables.Block(kind, bt.getInt("start"), bt.getInt("end")));
        }
        return new dev.concord.sim.Timetables.Timetable(name, List.copyOf(blocks),
                e.contains("meal") ? e.getInt("meal") : dev.concord.sim.Timetables.DEFAULT_MEAL);
    }
}
