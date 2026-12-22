package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.structure.StructureKind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * How many workers a structure of a kind could use, before its cap: asked of the kind, as
 * {@link Freight} is, so staffing names no kind (Jobs had a loop a kind, written twice). A kind
 * with a profession and no crew here is never staffed.
 */
public interface Crew {
    int wanted(ServerLevel level, ConcordData data, BlockPos at);

    /** Whether one that wants nobody is still a workplace (a farm between crops, a still run by itself): the rest are left out while they want none. */
    default boolean idle() {
        return true;
    }

    /** A crew whose structure isn't a workplace while it wants nobody (a mine that can't be worked). */
    static Crew whileWanted(Crew crew) {
        return new Crew() {
            @Override
            public int wanted(ServerLevel level, ConcordData data, BlockPos at) {
                return crew.wanted(level, data, at);
            }

            @Override
            public boolean idle() {
                return false;
            }
        };
    }

    Crew FARM = Labour::wanted;
    Crew WORKSHOP = whileWanted((level, data, at) -> Workshops.wanted(level, at));
    Crew MINE = whileWanted(Mines::wanted);
    Crew LODGE = whileWanted(Forests::wanted);
    /** A clamp, a kiln and a coke oven: one collier each; a furnace, one smelter. */
    Crew ONE = (level, data, at) -> 1;
    /** A tar still: a stillman, unless it runs by itself. */
    Crew STILL = (level, data, at) -> TarStills.automatic(level, at) ? 0 : 1;

    /** A pen: a herder while it has animals. */
    Crew PEN = whileWanted((level, data, at) -> Pens.herd(level, at).isEmpty() ? 0 : 1);

    /** A kind's crew, or null: nobody works it. */
    static Crew of(StructureKind kind) {
        return KindRules.of(kind).crew();
    }
}
