package dev.concord.debug;

import dev.concord.ConcordConfig;
import dev.concord.block.StockpileBlock;
import dev.concord.block.TownHallBlock;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.DebugShowPayload;
import dev.concord.network.StockpileViewPayload;
import dev.concord.room.Box;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.settlement.RoomCheck;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Stockpile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Debug tool on a controller: dumps what the server knows about it, and shows its boundaries. */
public final class ControllerDebug {
    private ControllerDebug() {
    }

    public static void inspect(ServerPlayer player, ServerLevel level, BlockPos pos) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Block block = level.getBlockState(pos).getBlock();

        header(player, block.getName().getString() + " at " + pos.toShortString());

        Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(pos));
        line(player, "Claim", owner.map(s -> s.name() + " (" + colonyName(data, s) + ")").orElse("none"));
        if (block instanceof TownHallBlock) {
            Optional<Settlement> s = data.settlementAtHall(dim, pos);
            if (s.isEmpty()) {
                line(player, "Settlement", "not founded");
            } else {
                Settlement st = s.get();
                line(player, "Settlement", st.name() + (st.capital() ? " (capital)" : ""));
                line(player, "Id", st.id().toString());
                line(player, "Chunks", st.chunkCount() + ", enclosed flag " + st.enclosed());
                line(player, "Founded", "game time " + st.foundedGameTime()
                        + " (" + (level.getGameTime() - st.foundedGameTime()) / 20 + " s ago)");
            }
        }

        long t0 = System.nanoTime();
        RoomScanner.Result room = RoomCheck.around(level, pos, ConcordConfig.MAX_ROOM_VOLUME.get());
        long scanUs = (System.nanoTime() - t0) / 1000;
        line(player, "Room", room.outcome() + ", " + room.volume() + " cells, " + room.doors() + " door(s), scan " + ms(scanUs));

        List<Box> boxes = data.marks(dim, pos);
        Set<Long> space = RoomCheck.space(level, room);
        Set<Long> working = RoomBoxes.clip(space, boxes);
        line(player, "Working", boxes.size() + " box(es), " + working.size() + " of " + space.size() + " cells (room + furniture)");
        for (int i = 0; i < Math.min(boxes.size(), 8); i++) {
            Box b = boxes.get(i);
            line(player, "  box " + (i + 1), b.minX() + " " + b.minY() + " " + b.minZ() + " → "
                    + b.maxX() + " " + b.maxY() + " " + b.maxZ() + " (" + b.volume() + ")");
        }
        if (boxes.size() > 8) {
            line(player, "  …", (boxes.size() - 8) + " more");
        }

        List<BlockPos> containers = new ArrayList<>();
        List<BlockPos> mixed = new ArrayList<>();
        if (block instanceof StockpileBlock && room.ok()) {
            t0 = System.nanoTime();
            Optional<Stockpile> sp = Stockpile.open(level, pos);
            long openUs = (System.nanoTime() - t0) / 1000;
            if (sp.isPresent()) {
                StockpileViewPayload view = sp.get().view();
                long stored = 0;
                for (StockpileViewPayload.Entry e : view.entries()) {
                    containers.addAll(e.containers());
                    stored += e.count();
                }
                containers.addAll(view.free());
                for (StockpileViewPayload.Mixed m : view.mixed()) {
                    mixed.add(m.pos());
                }
                line(player, "Stockpile", view.entries().size() + " type(s), " + stored + " items, "
                        + containers.size() + " container(s) + " + mixed.size() + " mixed, "
                        + view.free().size() + " free, scan " + ms(openUs));
            } else {
                line(player, "Stockpile", Stockpile.problem(level, pos).orElse("unavailable"));
            }
        }

        List<Long> roomList = new ArrayList<>(space);
        List<Long> workingList = new ArrayList<>(working);
        PacketDistributor.sendToPlayer(player, new DebugShowPayload(dim, pos, roomList, workingList, containers, mixed));
    }

    private static String colonyName(ConcordData data, Settlement s) {
        return data.colony(s.colonyId()).map(Colony::name).orElse("?");
    }

    private static String ms(long micros) {
        return String.format(java.util.Locale.ROOT, "%.2f ms", micros / 1000.0);
    }

    static void header(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal("[Concord debug] ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
    }

    static void line(ServerPlayer player, String key, String value) {
        MutableComponent c = Component.literal(key + ": ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(value).withStyle(ChatFormatting.WHITE));
        player.sendSystemMessage(c);
    }
}
