package dev.concord.data;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;

import java.util.Arrays;
import java.util.UUID;

/** One town: its Town Hall, its claimed chunks and which colony it belongs to. */
public final class Settlement {
    private final UUID id;
    private final UUID colonyId;
    private String name;
    private final String dimension;
    private final BlockPos townHall;
    private boolean capital;
    private final long foundedGameTime;
    private long[] chunks;
    private boolean enclosed = true;
    /** Chunks its chief wants its claim to grow to, and the ticks it's grown toward its next (settlement/Claims). */
    private final java.util.Set<Long> wanted = new java.util.LinkedHashSet<>();
    private double grown;
    /** Policy id to chosen option; anything missing uses the policy's default. */
    private final java.util.Map<String, String> policies = new java.util.HashMap<>();
    /** Nutrition points left over from the last meal (a steak doesn't split into whole meals). */
    private double foodBalance;
    /** Which meal (game time / meal interval) was last eaten, so each is eaten once. */
    private long lastMeal = -1;

    public Settlement(UUID id, UUID colonyId, String name, String dimension, BlockPos townHall,
                      boolean capital, long foundedGameTime, long[] chunks) {
        this.id = id;
        this.colonyId = colonyId;
        this.name = name;
        this.dimension = dimension;
        this.townHall = townHall.immutable();
        this.capital = capital;
        this.foundedGameTime = foundedGameTime;
        this.chunks = chunks.clone();
    }

    public UUID id() {
        return id;
    }

    public UUID colonyId() {
        return colonyId;
    }

    public String name() {
        return name;
    }

    public void rename(String name) {
        this.name = name;
    }

    /** Dimension id, for example "minecraft:overworld". */
    public String dimension() {
        return dimension;
    }

    public BlockPos townHall() {
        return townHall;
    }

    public boolean capital() {
        return capital;
    }

    void setCapital(boolean capital) {
        this.capital = capital;
    }

    public long foundedGameTime() {
        return foundedGameTime;
    }

    /** Claimed chunks, as ChunkPos longs. */
    public long[] chunks() {
        return chunks.clone();
    }

    public java.util.Set<Long> wanted() {
        return java.util.Collections.unmodifiableSet(wanted);
    }

    boolean want(long chunk, boolean on) {
        return on ? wanted.add(chunk) : wanted.remove(chunk);
    }

    public double grown() {
        return grown;
    }

    void setGrown(double ticks) {
        grown = ticks;
    }

    void setChunks(long[] chunks) {
        this.chunks = chunks.clone();
    }

    /** Whether the Town Hall's room still passes the room check. */
    public boolean enclosed() {
        return enclosed;
    }

    void setEnclosed(boolean enclosed) {
        this.enclosed = enclosed;
    }

    public java.util.Map<String, String> policies() {
        return java.util.Collections.unmodifiableMap(policies);
    }

    void setPolicy(String id, String option) {
        policies.put(id, option);
    }

    public double foodBalance() {
        return foodBalance;
    }

    void setFoodBalance(double balance) {
        this.foodBalance = balance;
    }

    public long lastMeal() {
        return lastMeal;
    }

    void setLastMeal(long meal) {
        this.lastMeal = meal;
    }

    public int chunkCount() {
        return chunks.length;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putUUID("colony", colonyId);
        tag.putString("name", name);
        tag.putString("dimension", dimension);
        tag.put("townHall", NbtUtils.writeBlockPos(townHall));
        tag.putBoolean("capital", capital);
        tag.putLong("founded", foundedGameTime);
        tag.putLongArray("chunks", chunks);
        tag.putBoolean("enclosed", enclosed);
        tag.putLongArray("wanted", wanted.stream().mapToLong(Long::longValue).toArray());
        tag.putDouble("grown", grown);
        CompoundTag p = new CompoundTag();
        policies.forEach(p::putString);
        tag.put("policies", p);
        tag.putDouble("foodBalance", foodBalance);
        tag.putLong("lastMeal", lastMeal);
        return tag;
    }

    static Settlement load(CompoundTag tag) {
        BlockPos hall = NbtUtils.readBlockPos(tag, "townHall").orElse(BlockPos.ZERO);
        Settlement s = new Settlement(tag.getUUID("id"), tag.getUUID("colony"), tag.getString("name"),
                tag.getString("dimension"), hall, tag.getBoolean("capital"), tag.getLong("founded"),
                tag.getLongArray("chunks"));
        s.enclosed = !tag.contains("enclosed") || tag.getBoolean("enclosed");
        for (long c : tag.getLongArray("wanted")) s.wanted.add(c);
        s.grown = tag.getDouble("grown");
        CompoundTag p = tag.getCompound("policies");
        for (String k : p.getAllKeys()) s.policies.put(k, p.getString(k));
        s.foodBalance = tag.getDouble("foodBalance");
        s.lastMeal = tag.contains("lastMeal") ? tag.getLong("lastMeal") : -1;
        return s;
    }

    @Override
    public String toString() {
        return "Settlement[" + name + " @ " + townHall.toShortString() + ", chunks=" + Arrays.toString(chunks) + "]";
    }
}
