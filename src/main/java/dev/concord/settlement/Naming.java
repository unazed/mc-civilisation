package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.HouseBlock;
import dev.concord.block.StockpileBlock;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.RenamePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;

import java.util.Optional;

/**
 * Names the chief gives villagers (from People) and structures (from their own screens): Farms,
 * Houses and Stockpiles. A structure without a name goes by its kind; a blank name forgets one.
 */
public final class Naming {
    private Naming() {
    }

    /** A typed name made safe: no control characters, trimmed, at most the configured length. */
    public static String clean(String raw) {
        String s = StringUtil.filterText(raw).strip();
        int max = ConcordConfig.MAX_NAME_LENGTH.get();
        return s.length() > max ? s.substring(0, max).strip() : s;
    }

    public static boolean nameable(ServerLevel level, BlockPos pos) {
        Block b = level.getBlockState(pos).getBlock();
        return b instanceof HouseBlock || b instanceof StockpileBlock || b instanceof dev.concord.block.BakehouseBlock
                || b instanceof dev.concord.block.LibraryBlock
                || b instanceof dev.concord.block.MineBlock || Farms.isFarm(level, pos);
    }

    /** A structure's own name, or "". */
    public static String of(ServerLevel level, BlockPos pos) {
        return ConcordData.get(level.getServer()).structureName(SettlementService.dimensionId(level), pos);
    }

    /** Where a structure is, for its screen: its settlement's name and its own. */
    public static FarmViewPayload.Place place(ServerLevel level, BlockPos pos) {
        ConcordData data = ConcordData.get(level.getServer());
        String settlement = data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(pos)).map(Settlement::name).orElse("");
        return new FarmViewPayload.Place(settlement, of(level, pos));
    }

    /** A screen title: the structure's name, or the default (key, with the settlement's name). */
    public static Component title(ServerLevel level, BlockPos pos, String key) {
        FarmViewPayload.Place p = place(level, pos);
        return p.name().isEmpty() ? Component.translatable(key, p.settlement()) : Component.literal(p.name());
    }

    /** Renames a villager or a structure of the player's colony; anything else is ignored. */
    public static void rename(ServerPlayer player, RenamePayload r) {
        ConcordData data = ConcordData.get(player.server);
        Optional<Colony> colony = data.colonyOf(player.getUUID());
        if (colony.isEmpty()) return;
        String name = clean(r.name());
        if (!r.villager().equals(RenamePayload.NONE)) {
            if (name.isEmpty()) return;
            data.villager(r.villager()).ifPresent(v -> {
                if (!data.settlement(v.settlementId()).map(s -> s.colonyId().equals(colony.get().id())).orElse(false)) return;
                DebugLog.log(player.server, "villager", v.name() + " is now called " + name);
                data.renameVillager(v, name);
            });
            return;
        }
        ServerLevel level = player.serverLevel();
        BlockPos pos = r.pos();
        if (!level.isLoaded(pos) || !nameable(level, pos)) return;
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty() || !s.get().colonyId().equals(colony.get().id())) return;
        data.setStructureName(dim, pos, name);
    }
}
