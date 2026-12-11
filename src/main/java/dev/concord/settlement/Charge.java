package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.room.Box;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A structure worked by its charge: stacked or laid a cell at a time, lit, and what it made taken
 * out a cell at a time (a clamp, a kiln, a coke oven). Their burns have nothing in common (a
 * clamp's is a clock, a kiln's and an oven's are fires), but what a collier does to the charge is
 * the same at each, and was written out three times. Each answers for its own
 * ({@code Clamps.CHARGE} and so on, a kind's in {@link KindRules}); the collier's loop is one.
 */
public interface Charge {
    /** The cells with something to take out (charred stacks, coked beds). */
    List<BlockPos> ready(ServerLevel level, ConcordData data, BlockPos at);

    /** How many the next cell gives, to see whether hands have room (0: not known till it's opened). */
    default int nextShare(ServerLevel level, BlockPos at) {
        return 0;
    }

    /** Takes out a cell: what it gave, or null if it's gone. */
    List<ItemStack> take(ServerLevel level, ConcordData data, Settlement s, BlockPos at, BlockPos cell, double ticks);

    /** The cells of its charge standing empty. */
    List<BlockPos> missing(ServerLevel level, ConcordData data, BlockPos at);

    /** Fills a cell from the stockpiles: false if there's none to be had. */
    boolean put(ServerLevel level, ConcordData data, Settlement s, BlockPos at, BlockPos cell);

    /** Lights it: why it can't be (a lang key's last part), or null once it's lit. */
    String light(ServerLevel level, ConcordData data, Settlement s, BlockPos at);

    /** Whether it's burning and wants watching. */
    default boolean burning(ServerLevel level, ConcordData data, BlockPos at) {
        return false;
    }

    default void watch(ServerLevel level, ConcordData data, BlockPos at, double ticks) {
    }

    /** Where a collier stands to work it. */
    Access.Destination destination(ServerLevel level, BlockPos at);

    /** How near that is to its controller. */
    double reach();

    /** What a collier's said to be doing, taking out, filling and watching (a status key's last part). */
    default String taking() {
        return "opening";
    }

    default String filling() {
        return "stacking";
    }

    default String watching() {
        return "watching";
    }

    // ---- what each of them did the same ----

    /** Marks a charge's cells as its structure's space, its controller first. */
    static void mark(ServerLevel level, ConcordData data, BlockPos at, Collection<BlockPos> cells) {
        List<Box> marks = new ArrayList<>();
        marks.add(Box.of(at.getX(), at.getY(), at.getZ(), at.getX(), at.getY(), at.getZ()));
        for (BlockPos p : cells) marks.add(Box.of(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ()));
        data.setMarks(SettlementService.dimensionId(level), at, marks);
    }

    /** What a charge is built of (item ids), most of it first. */
    static List<String> kinds(ServerLevel level, Collection<BlockPos> cells) {
        Map<String, Integer> kinds = new LinkedHashMap<>();
        for (BlockPos p : cells) kinds.merge(Planting.id(level.getBlockState(p).getBlock().asItem()), 1, Integer::sum);
        List<String> built = new ArrayList<>(kinds.keySet());
        built.sort(Comparator.comparingInt((String k) -> -kinds.get(k)));
        return List.copyOf(built);
    }

    /** Which of some goods the stockpiles a structure draws from have now, item id to count. */
    static Map<String, Long> stocked(ServerLevel level, ConcordData data, Settlement s, BlockPos at, Collection<String> kinds) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (kinds.isEmpty()) return out;
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, at)) {
            Stockpile.open(level, c).ifPresent(sp -> {
                for (dev.concord.network.StockpileViewPayload.Entry e : sp.view().entries()) {
                    String id = Planting.id(e.item().getItem());
                    if (e.count() > 0 && kinds.contains(id) && Logistics.provides(level, data, at, c, id)) out.merge(id, e.count(), Long::sum);
                }
            });
        }
        return out;
    }

    /** What a structure gives: its product, and anything it has rules for. */
    static List<String> goods(ServerLevel level, ConcordData data, BlockPos at, String product) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>(List.of(product));
        out.addAll(new java.util.TreeSet<>(data.rulesOf(SettlementService.dimensionId(level), at).keySet()));
        return new ArrayList<>(out);
    }
}
