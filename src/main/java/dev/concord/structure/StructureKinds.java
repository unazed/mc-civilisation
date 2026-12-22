package dev.concord.structure;

import dev.concord.block.FarmControllerBlock;
import dev.concord.block.GranaryBlock;
import dev.concord.block.HouseBlock;
import dev.concord.block.LibraryBlock;
import dev.concord.block.MineBlock;
import dev.concord.block.StockpileBlock;
import dev.concord.block.StudyDeskBlock;
import dev.concord.block.TownHallBlock;
import dev.concord.block.WorkbenchBlock;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * Every kind of structure. A new one is a declaration here (and its blocks); the rest of the mod
 * finds it through {@link #ofController} and {@link #ofStation}. The Library's desks are each a
 * scholar's workplace in their own right, so the Library itself has no profession.
 */
public final class StructureKinds {
    private StructureKinds() {
    }

    public static final StructureKind HALL = new StructureKind("town_hall", TownHallBlock.class, StructureKind.of(WorkbenchBlock.class),
            StructureKind.Room.EXCLUSIVE, null, false, true);
    public static final StructureKind HOUSE = new StructureKind("house", HouseBlock.class, StructureKind.of(),
            StructureKind.Room.ENCLOSED, null, true, false);
    public static final StructureKind STOCKPILE = new StructureKind("stockpile", StockpileBlock.class, StructureKind.of(GranaryBlock.class),
            StructureKind.Room.ENCLOSED, null, true, true);
    public static final StructureKind LIBRARY = new StructureKind("library", LibraryBlock.class, StructureKind.of(StudyDeskBlock.class),
            StructureKind.Room.ENCLOSED, null, true, false);
    public static final StructureKind FARM = new StructureKind("farm", FarmControllerBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.FARMER, true, true);
    public static final StructureKind MINE = new StructureKind("mine", MineBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.MINER, true, true);

    /** A machine room: every machine (a block some recipe runs on) is its station; worked by the workshop profession off its task board. */
    public static final StructureKind WORKSHOP = new StructureKind("workshop", dev.concord.block.WorkshopBlock.class,
            dev.concord.settlement.Workshops::isMachine, StructureKind.Room.ENCLOSED, Professions.WORKSHOP, true, true);

    /** A forester's lodge: open-air like a farm, its stands on the ground marked round it. */
    public static final StructureKind LODGE = new StructureKind("lodge", dev.concord.block.ForesterLodgeBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.FORESTER, true, true);

    public static final StructureKind CLAMP = new StructureKind("clamp", dev.concord.block.ClampStakeBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.COLLIER, true, true);
    /** A charcoal kiln: its crown in the roof of a walled chamber (sim/Kiln); worked by colliers, as a clamp is. */
    public static final StructureKind KILN = new StructureKind("kiln", dev.concord.block.KilnCrownBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.COLLIER, true, true);
    /** A beehive coke oven: its top in the roof of a walled chamber (a kiln's shape: sim/Coking); worked by colliers. */
    public static final StructureKind BEEHIVE = new StructureKind("beehive", dev.concord.block.BeehiveOvenBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.COLLIER, true, true);
    /** A tar still: its pot over a firebox or a heating wall, its worm, receivers and pitch bay beside it (sim/TarStill); worked by a stillman. */
    public static final StructureKind STILL = new StructureKind("still", dev.concord.block.TarStillBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.STILLMAN, true, true);
    /** A pen: open-air, the ground its fence encloses (sim/Husbandry), nothing marked; a herder keeps its trough. */
    public static final StructureKind PEN = new StructureKind("pen", dev.concord.block.PenBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.HERDER, true, true);
    /** A shaft furnace: its top on a shaft one block across (sim/Smelting), a tuyere at its foot; worked by a smelter. */
    public static final StructureKind FURNACE = new StructureKind("furnace", dev.concord.block.ShaftFurnaceBlock.class, StructureKind.of(),
            StructureKind.Room.NONE, Professions.SMELTER, true, true);
    /** A market: a room whose containers are its shelves (settlement/Markets), served at its counter by a shopkeeper. */
    public static final StructureKind MARKET = new StructureKind("market", dev.concord.block.MarketBlock.class,
            StructureKind.of(dev.concord.block.MarketCounterBlock.class), StructureKind.Room.ENCLOSED, Professions.SHOPKEEPER, true, true);
    public static final List<StructureKind> ALL = List.of(HALL, HOUSE, STOCKPILE, LIBRARY, FARM, MINE, WORKSHOP, LODGE, CLAMP, KILN, BEEHIVE, STILL, PEN, FURNACE, MARKET);

    /** The kind a controller block makes, or null for a block that isn't one. */
    public static StructureKind ofController(Block b) {
        for (StructureKind k : ALL) if (k.isController(b)) return k;
        return null;
    }

    /** The kind whose controller is at pos (loaded), or null. */
    public static StructureKind at(Level level, BlockPos pos) {
        return level.isLoaded(pos) ? ofController(level.getBlockState(pos).getBlock()) : null;
    }

    /** The kind a station block belongs to, or null for a block that isn't a station. */
    public static StructureKind ofStation(Block b) {
        for (StructureKind k : ALL) if (k.isStation(b)) return k;
        return null;
    }
}
