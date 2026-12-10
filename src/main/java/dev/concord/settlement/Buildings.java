package dev.concord.settlement;

import dev.concord.block.HouseBlock;
import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload.BuildingView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * A settlement's structures for the admin menu. Each status is "key|arg|..." for the client to
 * translate as concord.building.key.
 */
public final class Buildings {
    private Buildings() {
    }

    /**
     * The names given to the structures view lists, without judging any of them: what every admin
     * page needs of the Buildings page (to name workplaces), at the cost of a lookup or two each.
     */
    public static List<dev.concord.network.AdminSnapshotPayload.NameView> names(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.network.AdminSnapshotPayload.NameView> out = new ArrayList<>();
        String hall = data.structureName(dim, s.townHall());
        if (!hall.isEmpty()) out.add(new dev.concord.network.AdminSnapshotPayload.NameView(s.townHall(), hall));
        for (BlockPos c : data.controllersIn(dim)) {
            if (c.equals(s.townHall()) || !level.isLoaded(c)) continue;
            String name = data.structureName(dim, c);
            if (name.isEmpty() || !listed(level, c)) continue;
            if (data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isEmpty()) continue;
            out.add(new dev.concord.network.AdminSnapshotPayload.NameView(c, name));
        }
        return out;
    }

    /** Whether view lists the structure at c (a loaded controller other than the Hall). */
    private static boolean listed(ServerLevel level, BlockPos c) {
        Block block = level.getBlockState(c).getBlock();
        return block instanceof HouseBlock || block instanceof StockpileBlock || block instanceof dev.concord.block.LibraryBlock
                || Workshops.isWorkshop(level, c) || Mines.isMine(level, c) || Farms.isFarm(level, c) || Forests.isLodge(level, c)
                || Clamps.isClamp(level, c) || Kilns.isKiln(level, c) || Beehives.isOven(level, c) || TarStills.isStill(level, c);
    }

    public static List<BuildingView> view(ServerLevel level, ConcordData data, Settlement s, Homes.Result homes) {
        String dim = SettlementService.dimensionId(level);
        List<BuildingView> out = new ArrayList<>();
        out.add(new BuildingView(level.getBlockState(s.townHall()).getBlock().getDescriptionId(), s.townHall(),
                "hall|" + s.chunkCount(), true, data.structureName(dim, s.townHall())));
        List<BlockPos> controllers = new ArrayList<>(data.controllersIn(dim));
        controllers.sort(Comparator.comparingLong(BlockPos::asLong));
        for (BlockPos c : controllers) {
            if (c.equals(s.townHall()) || !level.isLoaded(c)) continue;
            if (data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isEmpty()) continue;
            Block block = level.getBlockState(c).getBlock();
            String id = block.getDescriptionId();
            if (block instanceof HouseBlock) {
                Homes.House h = homes == null ? null : homes.houses().stream().filter(x -> x.controller().equals(c)).findFirst().orElse(null);
                if (h == null) out.add(new BuildingView(id, c, "broken", false, data.structureName(dim, c)));
                else out.add(new BuildingView(id, c, "house|" + h.residents().size() + "|" + h.capacity()
                        + (h.blocked() > 0 ? "|" + h.blocked() : ""), h.blocked() == 0, data.structureName(dim, c)));
            } else if (block instanceof StockpileBlock) {
                boolean ok = Stockpile.open(level, c).isPresent();
                out.add(new BuildingView(id, c, ok ? "working" : "broken", ok, data.structureName(dim, c)));
            } else if (block instanceof dev.concord.block.LibraryBlock) {
                boolean ok = Library.problem(level, c).isEmpty();
                Library.Contents lc = Library.contents(level, c);
                out.add(new BuildingView(id, c, !ok ? "broken" : lc.desks().isEmpty() ? "no_desks"
                        : "library|" + lc.desks().size() + "|" + lc.shelves(), ok && !lc.desks().isEmpty(), data.structureName(dim, c)));
            } else if (Workshops.isWorkshop(level, c)) {
                if (Workshops.working(level, c).isEmpty()) {
                    out.add(new BuildingView(id, c, "broken", false, data.structureName(dim, c)));
                } else {
                    int n = Workshops.machines(level, c).size();
                    out.add(new BuildingView(id, c, n == 0 ? "no_machines" : "workshop|" + n, n > 0, data.structureName(dim, c)));
                }
            } else if (Mines.isMine(level, c)) {
                boolean ok = Mines.problem(level, c).isEmpty();
                out.add(new BuildingView(id, c, ok ? "mine|" + Mines.wanted(level, data, c) : "shaft_blocked", ok, data.structureName(dim, c)));
            } else if (Farms.isFarm(level, c)) {
                Set<Long> plots = Farms.plots(level, data, dim, c);
                int bad = Farms.unreachable(level, data, c).size();
                out.add(new BuildingView(id, c, plots.isEmpty() ? "no_plots" : "farm|" + plots.size() + (bad > 0 ? "|" + bad : ""),
                        !plots.isEmpty() && bad == 0, data.structureName(dim, c)));
            } else if (Forests.isLodge(level, c)) {
                Set<Long> stands = Forests.stands(level, data, dim, c);
                int bad = Forests.unreachable(level, data, c).size();
                out.add(new BuildingView(id, c, stands.isEmpty() ? "no_stands" : "lodge|" + stands.size() + (bad > 0 ? "|" + bad : ""),
                        !stands.isEmpty() && bad == 0, data.structureName(dim, c)));
            } else if (Clamps.isClamp(level, c)) {
                String st = Clamps.state(level, data, c);
                out.add(new BuildingView(id, c, "clamp_" + st, Clamps.problem(level, data, c).isEmpty(), data.structureName(dim, c)));
            } else if (Kilns.isKiln(level, c)) {
                String st = Kilns.state(level, data, c);
                out.add(new BuildingView(id, c, "kiln_" + st, Kilns.problem(level, data, c).isEmpty(), data.structureName(dim, c)));
            } else if (Beehives.isOven(level, c)) {
                String st = Beehives.state(level, data, c);
                out.add(new BuildingView(id, c, "beehive_" + st, Beehives.problem(level, data, c).isEmpty(), data.structureName(dim, c)));
            } else if (TarStills.isStill(level, c)) {
                out.add(new BuildingView(id, c, "still_" + TarStills.state(level, c), TarStills.problem(level, data, c).isEmpty(), data.structureName(dim, c)));
            }
        }
        return out;
    }
}
