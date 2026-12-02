package dev.concord.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * A colony's research: techs done, progress on the rest, how points are split (shares, 1 when
 * unset), which techs use samples, whose samples have been taken, points waiting in the pool, and
 * how far each mineral it has come across is read.
 * Change it through ConcordData so it's saved.
 */
public final class ResearchState {
    final Set<String> done = new LinkedHashSet<>();
    final Map<String, Double> progress = new HashMap<>();
    final Map<String, Integer> shares = new HashMap<>();
    final Set<String> useSamples = new LinkedHashSet<>();
    final Set<String> samplesTaken = new LinkedHashSet<>();
    double pool;
    /** Minerals the colony has come across, and the points put into reading each (sim.mining.Lore). */
    final Map<String, Double> minerals = new HashMap<>();

    public Map<String, Double> minerals() {
        return java.util.Collections.unmodifiableMap(minerals);
    }

    /** A copy of the techs done: to keep or go through. To ask about one, {@link #isDone} (no copy: it's asked often). */
    public Set<String> done() {
        return Set.copyOf(done);
    }

    public boolean isDone(String tech) {
        return done.contains(tech);
    }

    public double progress(String tech) {
        return progress.getOrDefault(tech, 0.0);
    }

    public int share(String tech) {
        return shares.getOrDefault(tech, 1);
    }

    public Map<String, Integer> shares() {
        return Map.copyOf(shares);
    }

    public boolean usesSamples(String tech) {
        return useSamples.contains(tech);
    }

    public boolean samplesTaken(String tech) {
        return samplesTaken.contains(tech);
    }

    public double pool() {
        return pool;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.put("done", strings(done));
        CompoundTag p = new CompoundTag();
        progress.forEach(p::putDouble);
        t.put("progress", p);
        CompoundTag sh = new CompoundTag();
        shares.forEach(sh::putInt);
        t.put("shares", sh);
        t.put("samples", strings(useSamples));
        t.put("samplesTaken", strings(samplesTaken));
        t.putDouble("pool", pool);
        CompoundTag m = new CompoundTag();
        minerals.forEach(m::putDouble);
        t.put("minerals", m);
        return t;
    }

    static ResearchState load(CompoundTag t) {
        ResearchState r = new ResearchState();
        read(t.getList("done", Tag.TAG_STRING), r.done);
        CompoundTag p = t.getCompound("progress");
        for (String k : p.getAllKeys()) r.progress.put(k, p.getDouble(k));
        CompoundTag sh = t.getCompound("shares");
        for (String k : sh.getAllKeys()) r.shares.put(k, sh.getInt(k));
        read(t.getList("samples", Tag.TAG_STRING), r.useSamples);
        read(t.getList("samplesTaken", Tag.TAG_STRING), r.samplesTaken);
        r.pool = t.getDouble("pool");
        CompoundTag m = t.getCompound("minerals");
        for (String k : m.getAllKeys()) r.minerals.put(k, m.getDouble(k));
        return r;
    }

    private static ListTag strings(Set<String> set) {
        ListTag l = new ListTag();
        for (String s : set) l.add(StringTag.valueOf(s));
        return l;
    }

    private static void read(ListTag l, Set<String> into) {
        for (int i = 0; i < l.size(); i++) into.add(l.getString(i));
    }
}
