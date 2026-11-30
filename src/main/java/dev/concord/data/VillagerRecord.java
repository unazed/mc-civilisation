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
    private final String name;
    private long arrivedGameTime;
    private double[] meals = new double[0];
    /** The entity acting as this villager's body, or null if it has none. */
    private UUID entity;

    public VillagerRecord(UUID id, UUID settlementId, String name, long arrivedGameTime) {
        this.id = id;
        this.settlementId = settlementId;
        this.name = name;
        this.arrivedGameTime = arrivedGameTime;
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

    public long arrivedGameTime() {
        return arrivedGameTime;
    }

    /** How fed this villager was at each recent meal, oldest first (each 0..1). */
    public double[] meals() {
        return meals.clone();
    }

    void setMeals(double[] meals) {
        this.meals = meals.clone();
    }

    /** Moves the villager to another settlement; tenure starts again there. */
    void moveTo(UUID settlementId, long gameTime) {
        this.settlementId = settlementId;
        this.arrivedGameTime = gameTime;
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
        if (entity != null) t.putUUID("entity", entity);
        return t;
    }

    static VillagerRecord load(CompoundTag t) {
        VillagerRecord v = new VillagerRecord(t.getUUID("id"), t.getUUID("settlement"), t.getString("name"), t.getLong("arrived"));
        ListTag m = t.getList("meals", Tag.TAG_COMPOUND);
        double[] meals = new double[m.size()];
        for (int i = 0; i < meals.length; i++) meals[i] = m.getCompound(i).getDouble("v");
        v.meals = meals;
        if (t.hasUUID("entity")) v.entity = t.getUUID("entity");
        return v;
    }
}
