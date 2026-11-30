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
        return tag;
    }

    static Colony load(CompoundTag tag) {
        Colony c = new Colony(tag.getUUID("id"), tag.getUUID("owner"), tag.getString("name"));
        for (Tag t : tag.getList("settlements", Tag.TAG_INT_ARRAY)) {
            c.settlements.add(NbtUtils.loadUUID(t));
        }
        if (tag.contains("research")) c.research = ResearchState.load(tag.getCompound("research"));
        return c;
    }
}
