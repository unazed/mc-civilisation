package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.structure.StructureKind;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;

/**
 * What the settlement's code asks of a kind of structure, a line a kind: what it hauls
 * ({@link Freight}), who works it ({@link Crew}), how it stands on the Buildings page
 * ({@link Standing}), how its space is marked ({@link Marks}) and, worked by its charge, how that's
 * handled ({@link Charge}), and whether it can have stores of its own out in its range
 * ({@link Stores}: a farm, a lodge). This is the one list: a caller
 * asks {@link #of} (or {@link #at}) and never "is it a kiln, is it a farm", which each of them
 * did, a chain a question. A new kind is a line here.
 * (structure/StructureKind is what a kind is: its blocks, its room, its profession.)
 */
public record KindRules(Freight freight, Crew crew, Standing standing, Marks marks, Charge charge, boolean stores) {
    /** A kind with no stores of its own (most: a room's stockpile is its store, a kiln's charge is inside it). */
    public KindRules(Freight freight, Crew crew, Standing standing, Marks marks, Charge charge) {
        this(freight, crew, standing, marks, charge, false);
    }


    /** How a structure stands: its Buildings row's status ("key|arg|...", translated as concord.building.key) and whether it's sound. */
    public record Status(String state, boolean ok) {
    }

    public interface Standing {
        Status of(ServerLevel level, ConcordData data, Settlement s, BlockPos at, Homes.Result homes);
    }

    /** How a kind's space is marked: a part of its room; ground chosen by hand, in its range (a farm's plots, a lodge's stands); or not at all (it is its shaft, its chamber, its stack). */
    public enum Marks { ROOM, GROUND, NONE }

    private static final KindRules NOTHING = new KindRules(Freight.NONE, null, null, Marks.ROOM, null);

    private static final Map<StructureKind, KindRules> BY = Map.ofEntries(
            Map.entry(StructureKinds.HALL, new KindRules(Freight.HALL, null, null, Marks.ROOM, null)),
            Map.entry(StructureKinds.HOUSE, new KindRules(Hearths.FREIGHT, null, Buildings.HOUSE, Marks.ROOM, null)),
            Map.entry(StructureKinds.STOCKPILE, new KindRules(Freight.NONE, null, Buildings.STOCKPILE, Marks.ROOM, null)),
            Map.entry(StructureKinds.LIBRARY, new KindRules(Freight.NONE, null, Buildings.LIBRARY, Marks.ROOM, null)),
            Map.entry(StructureKinds.FARM, new KindRules(Farms.FREIGHT, Crew.FARM, Buildings.FARM, Marks.GROUND, null, true)),
            Map.entry(StructureKinds.MINE, new KindRules(Mines.FREIGHT, Crew.MINE, Buildings.MINE, Marks.NONE, null)),
            Map.entry(StructureKinds.WORKSHOP, new KindRules(Workshops.FREIGHT, Crew.WORKSHOP, Buildings.WORKSHOP, Marks.ROOM, null, true)),
            Map.entry(StructureKinds.LODGE, new KindRules(Forests.FREIGHT, Crew.LODGE, Buildings.LODGE, Marks.GROUND, null, true)),
            Map.entry(StructureKinds.CLAMP, new KindRules(Clamps.FREIGHT, Crew.ONE, Buildings.CLAMP, Marks.NONE, Clamps.CHARGE)),
            Map.entry(StructureKinds.KILN, new KindRules(Kilns.FREIGHT, Crew.ONE, Buildings.KILN, Marks.NONE, Kilns.CHARGE)),
            Map.entry(StructureKinds.BEEHIVE, new KindRules(Beehives.FREIGHT, Crew.ONE, Buildings.BEEHIVE, Marks.NONE, Beehives.CHARGE)),
            Map.entry(StructureKinds.STILL, new KindRules(TarStills.FREIGHT, Crew.STILL, Buildings.STILL, Marks.NONE, null)),
            Map.entry(StructureKinds.PEN, new KindRules(Pens.FREIGHT, Crew.PEN, Pens.STANDING, Marks.NONE, null)),
            Map.entry(StructureKinds.FURNACE, new KindRules(Smelters.FREIGHT, Crew.ONE, Buildings.FURNACE, Marks.NONE, null)),
            Map.entry(StructureKinds.MARKET, new KindRules(Markets.FREIGHT, Markets.CREW, Markets.STANDING, Marks.ROOM, null)));

    static {
        for (StructureKind k : StructureKinds.ALL) if (!BY.containsKey(k)) throw new IllegalStateException("no rules for the kind " + k.id());
    }

    /** A kind's rules (no kind: those of something that hauls nothing, nobody works and no page lists). */
    public static KindRules of(StructureKind kind) {
        return kind == null ? NOTHING : BY.getOrDefault(kind, NOTHING);
    }

    /** Those of the structure whose controller stands at a place (none there, or not loaded: of nothing). */
    public static KindRules at(ServerLevel level, BlockPos pos) {
        return of(StructureKinds.at(level, pos));
    }
}
