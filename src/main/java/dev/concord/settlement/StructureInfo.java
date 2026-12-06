package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.ControllerBlock;
import dev.concord.block.StockpileBlock;
import dev.concord.block.TownHallBlock;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.StockpileViewPayload;
import dev.concord.network.StructureInfoPayload;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Answers a click on a structure in the claim map with its details. */
public final class StructureInfo {
    private StructureInfo() {
    }

    public static void send(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        // Structures the player could see on their map (within the largest view radius), or any of
        // their own Town Halls, which the legend lists however far away they are.
        int range = (ConcordConfig.MAX_VIEW_RADIUS.get() + 1) * 16;
        boolean inView = Math.abs(pos.getX() - player.getBlockX()) <= range && Math.abs(pos.getZ() - player.getBlockZ()) <= range;
        if (!inView || !level.isLoaded(pos)) {
            sendFarHall(player, data, dim, pos);
            return;
        }
        if (!(level.getBlockState(pos).getBlock() instanceof ControllerBlock)) return;
        Block block = level.getBlockState(pos).getBlock();
        List<Component> lines = new ArrayList<>();
        lines.add(block.getName().copy().withStyle(ChatFormatting.GOLD));

        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        boolean mine = false;
        if (s.isPresent()) {
            Optional<Colony> colony = data.colony(s.get().colonyId());
            mine = colony.map(c -> c.owner().equals(player.getUUID())).orElse(false);
            lines.add(line("settlement", s.get().name() + (s.get().capital() ? " ★" : "")));
            lines.add(line("colony", colony.map(Colony::name).orElse("?")));
        } else {
            lines.add(Component.translatable("concord.structure.outside").withStyle(ChatFormatting.GRAY));
        }
        lines.add(line("position", pos.toShortString()));

        boolean lodge = Forests.isLodge(level, pos);
        if (lodge) {
            Set<Long> stands = Forests.stands(level, data, dim, pos);
            int bad = Forests.unreachable(level, data, pos).size();
            lines.add(line("stands", Component.translatable("concord.structure.stands_value", stands.size(), bad).getString()));
            s.ifPresent(st -> {
                List<String> names = Jobs.workersOf(data, st, pos).stream().map(dev.concord.data.VillagerRecord::name).toList();
                lines.add(line("workers", names.isEmpty() ? "-" : String.join(", ", names)));
            });
        }
        boolean farm = Farms.isFarm(level, pos) || lodge;
        if (farm && !lodge) {
            Set<Long> plots = Farms.plots(level, data, dim, pos);
            int bad = Farms.unreachable(level, data, pos).size();
            long ripe = plots.stream().filter(p -> Farms.ripe(level, Farms.unpack(p))).count();
            lines.add(line("plots", Component.translatable("concord.structure.plots_value", plots.size(), ripe, bad).getString()));
            s.ifPresent(st -> {
                List<String> names = Jobs.workersOf(data, st, pos).stream().map(dev.concord.data.VillagerRecord::name).toList();
                lines.add(line("workers", names.isEmpty() ? "-" : String.join(", ", names)));
            });
        }
        RoomScanner.Result room = farm ? null : RoomCheck.around(level, pos, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!farm) lines.add(room.ok()
                ? Component.translatable("concord.structure.room_ok", room.volume()).withStyle(ChatFormatting.GREEN)
                : Component.translatable("concord.structure.room_broken",
                Component.translatable("concord.integrity.reason." + room.outcome().name().toLowerCase())).withStyle(ChatFormatting.RED));
        if (!farm && room.ok() && !(block instanceof TownHallBlock) && Accessories.isHallRoom(level, data, room)) {
            lines.add(Component.translatable("concord.structure.in_hall").withStyle(ChatFormatting.RED));
        }
        if (!farm && room.ok()) {
            Set<Long> space = RoomCheck.space(level, room);
            int working = RoomBoxes.clip(space, data.marks(dim, pos)).size();
            lines.add(line("working", Component.translatable("concord.structure.working_value", working, space.size()).getString()));
        }

        boolean travel = false;
        if (block instanceof TownHallBlock) {
            Optional<Settlement> founded = data.settlementAtHall(dim, pos);
            if (founded.isEmpty()) {
                lines.add(Component.translatable("concord.structure.unfounded").withStyle(ChatFormatting.GRAY));
            } else {
                lines.add(line("villagers", String.valueOf(data.villagersOf(founded.get()).size())));
                lines.add(line("chunks", String.valueOf(founded.get().chunkCount())));
                travel = mine && ConcordConfig.TELEPORT_ENABLED.get();
            }
        } else if (block instanceof dev.concord.block.HouseBlock && s.isPresent()) {
            Homes.Result homes = Homes.compute(level, data, s.get());
            homes.houses().stream().filter(h -> h.controller().equals(pos)).findFirst().ifPresent(h -> {
                lines.add(line("floor", Component.translatable("concord.structure.floor_value", h.floorArea(), h.capacity()).getString()));
                lines.add(line("beds", Component.translatable("concord.structure.beds_value", h.beds(), Math.min(h.beds(), h.capacity())).getString()));
                lines.add(line("residents", h.residents().isEmpty() ? "-" : String.join(", ", h.residents())));
            });
        } else if (block instanceof StockpileBlock) {
            Optional<Stockpile> sp = Stockpile.open(level, pos);
            if (sp.isPresent()) {
                StockpileViewPayload view = sp.get().view();
                long items = 0;
                int containers = view.free().size() + view.mixed().size();
                for (StockpileViewPayload.Entry e : view.entries()) {
                    items += e.count();
                    containers += e.containers().size();
                }
                lines.add(line("stores", Component.translatable("concord.structure.stores_value", items, view.entries().size()).getString()));
                lines.add(line("containers", Component.translatable("concord.structure.containers_value",
                        containers, view.free().size(), view.mixed().size()).getString()));
            } else {
                Stockpile.problem(level, pos).ifPresent(k -> lines.add(Component.translatable(k, s.map(Settlement::name).orElse("?"))
                        .withStyle(ChatFormatting.RED)));
            }
        }
        PacketDistributor.sendToPlayer(player, new StructureInfoPayload(pos, lines, travel));
    }

    /** A summary of one of the player's own Town Halls that isn't loaded or is out of view (no room check possible). */
    private static void sendFarHall(ServerPlayer player, ConcordData data, String dim, BlockPos pos) {
        Optional<Settlement> s = data.settlementAtHall(dim, pos);
        if (s.isEmpty()) return;
        Optional<Colony> colony = data.colony(s.get().colonyId());
        if (colony.isEmpty() || !colony.get().owner().equals(player.getUUID())) return;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("block.concord.town_hall").withStyle(ChatFormatting.GOLD));
        lines.add(line("settlement", s.get().name() + (s.get().capital() ? " ★" : "")));
        lines.add(line("colony", colony.get().name()));
        lines.add(line("position", pos.toShortString()));
        lines.add(line("villagers", String.valueOf(data.villagersOf(s.get()).size())));
        lines.add(line("chunks", String.valueOf(s.get().chunkCount())));
        lines.add(Component.translatable("concord.structure.far").withStyle(ChatFormatting.DARK_GRAY));
        PacketDistributor.sendToPlayer(player, new StructureInfoPayload(pos, lines, ConcordConfig.TELEPORT_ENABLED.get()));
    }

    private static Component line(String key, String value) {
        return Component.translatable("concord.structure." + key).withStyle(ChatFormatting.GRAY)
                .append(Component.literal(" " + value).withStyle(ChatFormatting.WHITE));
    }
}
