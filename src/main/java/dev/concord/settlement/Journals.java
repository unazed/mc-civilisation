package dev.concord.settlement;

import dev.concord.ConcordRegistry;
import dev.concord.data.ConcordData;
import dev.concord.network.JournalPayload;
import dev.concord.sim.Journal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * The journal's game side (sim/Journal): what a player has read and done, kept on the player
 * (their persisted data, so it outlives a death), and the checks that tick its tasks. A task is
 * checked only once its entry is open, and once done stays done. Every two seconds (TickSchedule):
 * a tech researched by the player's colony, an item in their inventory, and for a structure, its
 * controller within {@link #NEAR} blocks of them standing by its own rules. A thing made is heard
 * as it's made (the Workbench, or a crafting grid).
 */
public final class Journals {
    private Journals() {
    }

    private static final String TAG = "concord_journal";
    /** How far from a player a structure's controller is looked for (blocks, each way). */
    private static final int NEAR = 8;

    /** A structure by its Examples id: its controller, and whether the one at a place stands. */
    private record Formed(Block controller, BiPredicate<ServerLevel, BlockPos> stands) {
    }

    private static Map<String, Formed> formed;

    private static Map<String, Formed> formed() {
        if (formed != null) return formed;
        Map<String, Formed> m = new HashMap<>();
        Set<String> unbuilt = Set.of("no_charge", "too_big", "open", "no_flue", "capped", "no_oven");
        m.put("clamp", new Formed(ConcordRegistry.CLAMP_STAKE.get(), (level, p) -> {
            var scan = Clamps.scan(level, p);
            return !scan.charge().isEmpty() && scan.sealed();
        }));
        m.put("pen", new Formed(ConcordRegistry.PEN.get(), (level, p) -> "pen".equals(Pens.state(level, p))));
        m.put("furnace", new Formed(ConcordRegistry.SHAFT_FURNACE.get(), (level, p) -> Smelters.problem(level, data(level), p).isEmpty()));
        m.put("kiln", new Formed(ConcordRegistry.KILN_CROWN.get(), (level, p) -> !unbuilt.contains(Kilns.state(level, data(level), p))));
        m.put("beehive", new Formed(ConcordRegistry.BEEHIVE_OVEN.get(), (level, p) -> !unbuilt.contains(Beehives.state(level, data(level), p))));
        m.put("by_product_oven", new Formed(ConcordRegistry.BEEHIVE_OVEN.get(), (level, p) -> {
            var k = Beehives.entity(level, p);
            return k != null && k.byProduct() && k.heaters() > 0 && !unbuilt.contains(Beehives.state(level, data(level), p));
        }));
        m.put("tar_still", new Formed(ConcordRegistry.TAR_STILL.get(), (level, p) -> {
            for (String problem : TarStills.problems(level, p)) if (problem.startsWith("no_")) return false;
            return true;
        }));
        m.put("boiler", new Formed(ConcordRegistry.BOILER.get(), (level, p) -> level.getBlockEntity(p) instanceof dev.concord.steam.BoilerBlockEntity b && b.formed()));
        m.put("engine", new Formed(ConcordRegistry.ENGINE_BED.get(), (level, p) -> {
            var e = dev.concord.steam.Engines.at(level, p);
            return e != null && e.shape.formed();
        }));
        m.put("condenser", new Formed(ConcordRegistry.CONDENSER.get(), (level, p) -> {
            var u = dev.concord.steam.Condensers.at(level, p);
            return u != null && u.shape.formed();
        }));
        m.put("water_wheel", new Formed(ConcordRegistry.WATER_WHEEL.get(), (level, p) -> level.getBlockEntity(p) instanceof dev.concord.power.WheelBlockEntity w && w.assembled()));
        m.put("windmill", new Formed(ConcordRegistry.WINDMILL.get(), (level, p) -> level.getBlockEntity(p) instanceof dev.concord.power.WindmillBlockEntity w && w.assembled()));
        return formed = m;
    }

    private static ConcordData data(ServerLevel level) {
        return ConcordData.get(level.getServer());
    }

    /** Things made in a crafting grid count as made. */
    public static void register(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.entity.player.PlayerEvent.ItemCraftedEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p) made(p, BuiltInRegistries.ITEM.getKey(e.getCrafting().getItem()).toString());
        });
    }

    // ---- what's kept ----

    private static CompoundTag kept(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        if (!root.contains(Player.PERSISTED_NBT_TAG)) root.put(Player.PERSISTED_NBT_TAG, new CompoundTag());
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (!persisted.contains(TAG)) persisted.put(TAG, new CompoundTag());
        return persisted.getCompound(TAG);
    }

    private static Set<String> set(ServerPlayer player, String name) {
        Set<String> out = new HashSet<>();
        for (Tag t : kept(player).getList(name, Tag.TAG_STRING)) out.add(t.getAsString());
        return out;
    }

    private static void add(ServerPlayer player, String name, String value) {
        CompoundTag tag = kept(player);
        ListTag list = tag.getList(name, Tag.TAG_STRING);
        list.add(StringTag.valueOf(value));
        tag.put(name, list);
    }

    private static Set<String> researched(ServerPlayer player) {
        return data(player.serverLevel()).colonyOf(player.getUUID()).map(c -> c.research().done()).orElse(Set.of());
    }

    // ---- asked for ----

    /** A player's journal sent to them; an entry they've just opened is marked read first. */
    public static void ask(ServerPlayer player, String read) {
        Set<String> researched = researched(player);
        if (!read.isEmpty()) {
            for (Journal.Entry e : Journal.entries()) {
                if (e.id().equals(read) && Journal.open(e, researched) && !set(player, "read").contains(read)) add(player, "read", read);
            }
        }
        check(player, researched);
        PacketDistributor.sendToPlayer(player, new JournalPayload(new ArrayList<>(researched), new ArrayList<>(set(player, "read")),
                new ArrayList<>(set(player, "done"))));
    }

    // ---- the checks ----

    /** Every player in a level: their open entries' tasks looked at. */
    public static void step(ServerLevel level) {
        for (ServerPlayer p : level.players()) check(p, researched(p));
    }

    private static void check(ServerPlayer player, Set<String> researched) {
        Set<String> done = set(player, "done");
        Map<String, List<BlockPos>> near = null;
        for (Journal.Entry e : Journal.entries()) {
            if (!Journal.open(e, researched)) continue;
            for (int i = 0; i < e.tasks().size(); i++) {
                String key = Journal.key(e, i);
                if (done.contains(key)) continue;
                Journal.Task t = e.tasks().get(i);
                boolean ok = switch (t.kind()) {
                    case RESEARCH -> researched.contains(t.what());
                    case HOLD -> holds(player, t.what());
                    case MAKE -> false; // heard as it's made
                    case FORM -> {
                        Formed f = formed().get(t.what());
                        if (f == null) yield false;
                        if (near == null) near = controllers(player);
                        boolean stands = false;
                        for (BlockPos p : near.getOrDefault(t.what(), List.of())) if (f.stands().test(player.serverLevel(), p)) stands = true;
                        yield stands;
                    }
                };
                if (ok) add(player, "done", key);
            }
        }
    }

    private static boolean holds(ServerPlayer player, String id) {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        return player.getInventory().hasAnyMatching(s -> s.is(item));
    }

    /** The controllers near a player, by the structures they could be (one look through the blocks round them). */
    private static Map<String, List<BlockPos>> controllers(ServerPlayer player) {
        Map<String, List<BlockPos>> out = new HashMap<>();
        ServerLevel level = player.serverLevel();
        BlockPos c = player.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-NEAR, -NEAR, -NEAR), c.offset(NEAR, NEAR, NEAR))) {
            if (!level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (s.isAir()) continue;
            for (var e : formed().entrySet()) {
                if (s.is(e.getValue().controller())) out.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(p.immutable());
            }
        }
        return out;
    }

    /** A player made a thing (at the Workbench or a crafting grid): their open entries that ask for it have it. */
    public static void made(ServerPlayer player, String item) {
        Set<String> researched = researched(player), done = set(player, "done");
        for (Journal.Entry e : Journal.entries()) {
            if (!Journal.open(e, researched)) continue;
            for (int i = 0; i < e.tasks().size(); i++) {
                Journal.Task t = e.tasks().get(i);
                if (t.kind() == Journal.Kind.MAKE && t.what().equals(item) && !done.contains(Journal.key(e, i))) add(player, "done", Journal.key(e, i));
            }
        }
    }
}
