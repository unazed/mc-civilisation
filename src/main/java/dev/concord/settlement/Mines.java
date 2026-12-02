package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.sim.mining.Digging;
import dev.concord.sim.mining.Geology;
import dev.concord.sim.mining.Geology.Lode;
import dev.concord.sim.mining.Survey;
import dev.concord.world.DepositField;
import dev.concord.world.Family;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The ground in a running game: what a chunk holds ({@link Geology} over the deposit layer and
 * what's been taken), digging it, and what a colony knows of it. Nothing in the world changes:
 * a chunk's stock is a number.
 */
public final class Mines {
    /** The minerals vanilla already has an item for. Every other mineral is the mod's item of the same id. */
    private static final Map<String, Item> VANILLA = Map.of(
            "concord:coal", Items.COAL, "concord:diamond", Items.DIAMOND, "concord:redstone", Items.REDSTONE,
            "concord:obsidian", Items.OBSIDIAN, "concord:basalt", Items.BASALT, "concord:amethyst", Items.AMETHYST_SHARD,
            "concord:quartz", Items.QUARTZ, "concord:gold", Items.RAW_GOLD);

    private Mines() {
    }

    /** The chunk's minerals as they are now, most left first. */
    public static List<Lode> lodes(ServerLevel level, ChunkPos chunk) {
        DepositField field = Deposits.field(level);
        List<Geology.Seam> seams = new ArrayList<>();
        for (Family f : Deposits.families()) {
            double a = field.abundance(f, chunk.x, chunk.z);
            if (a > 0) seams.add(new Geology.Seam(f, a));
        }
        return Geology.lodes(seams, ConcordData.get(level.getServer()).taken(SettlementService.dimensionId(level), chunk.toLong()));
    }

    /**
     * Digs the chunk for the given miner-hours (skill and productivity already in them) and takes
     * what comes out off its stock.
     *
     * @param mix percent by mineral, as the chief set it; empty to take everything by what's there
     * @return units of each mineral, fractions and all
     */
    public static Map<String, Double> dig(ServerLevel level, ChunkPos chunk, Map<String, Integer> mix, double hours) {
        List<Lode> lodes = lodes(level, chunk);
        Map<String, Double> dug = Digging.dig(lodes, Digging.shares(mix, lodes), hours);
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        for (Lode l : lodes) {
            Double units = dug.get(l.mineral());
            if (units != null) data.setTaken(dim, chunk.toLong(), l.mineral(), l.less(units).taken());
        }
        return dug;
    }

    /** Looks at the chunk for a colony: what it knows from now on, until it looks again. */
    public static Survey survey(ServerLevel level, Colony colony, ChunkPos chunk) {
        Survey s = Survey.of(level.getDayTime(), lodes(level, chunk));
        ConcordData.get(level.getServer()).setSurvey(colony, SettlementService.dimensionId(level), chunk.toLong(), s);
        return s;
    }

    public static Optional<Survey> known(ServerLevel level, Colony colony, ChunkPos chunk) {
        return ConcordData.get(level.getServer()).survey(colony, SettlementService.dimensionId(level), chunk.toLong());
    }

    /** The item a unit of a mineral is, or null if there's none (a data pack's mineral without an item). */
    public static Item item(String mineral) {
        Item vanilla = VANILLA.get(mineral);
        if (vanilla != null) return vanilla;
        ResourceLocation id = ResourceLocation.tryParse(mineral);
        return id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
    }
}
