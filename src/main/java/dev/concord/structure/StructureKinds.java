package dev.concord.structure;

import dev.concord.block.BakehouseBlock;
import dev.concord.block.FarmControllerBlock;
import dev.concord.block.GranaryBlock;
import dev.concord.block.HouseBlock;
import dev.concord.block.LibraryBlock;
import dev.concord.block.MineBlock;
import dev.concord.block.OvenBlock;
import dev.concord.block.QuernBlock;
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

    public static final StructureKind HALL = new StructureKind("town_hall", TownHallBlock.class, List.of(WorkbenchBlock.class),
            StructureKind.Room.EXCLUSIVE, null, false, true);
    public static final StructureKind HOUSE = new StructureKind("house", HouseBlock.class, List.of(),
            StructureKind.Room.ENCLOSED, null, true, false);
    public static final StructureKind STOCKPILE = new StructureKind("stockpile", StockpileBlock.class, List.of(GranaryBlock.class),
            StructureKind.Room.ENCLOSED, null, true, true);
    public static final StructureKind BAKEHOUSE = new StructureKind("bakehouse", BakehouseBlock.class, List.of(QuernBlock.class, OvenBlock.class),
            StructureKind.Room.ENCLOSED, Professions.BAKER, true, true);
    public static final StructureKind LIBRARY = new StructureKind("library", LibraryBlock.class, List.of(StudyDeskBlock.class),
            StructureKind.Room.ENCLOSED, null, true, false);
    public static final StructureKind FARM = new StructureKind("farm", FarmControllerBlock.class, List.of(),
            StructureKind.Room.NONE, Professions.FARMER, true, true);
    public static final StructureKind MINE = new StructureKind("mine", MineBlock.class, List.of(),
            StructureKind.Room.NONE, Professions.MINER, true, true);

    public static final List<StructureKind> ALL = List.of(HALL, HOUSE, STOCKPILE, BAKEHOUSE, LIBRARY, FARM, MINE);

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
