package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload.BuildingView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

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
        return KindRules.at(level, c).standing() != null;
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
            KindRules.Standing standing = KindRules.at(level, c).standing();
            if (standing == null) continue;
            KindRules.Status st = standing.of(level, data, s, c, homes);
            out.add(new BuildingView(level.getBlockState(c).getBlock().getDescriptionId(), c, st.state(), st.ok(), data.structureName(dim, c)));
        }
        return out;
    }

    // ---- how each kind stands (KindRules) ----

    private static KindRules.Status status(String state, boolean ok) {
        return new KindRules.Status(state, ok);
    }

    static final KindRules.Standing HOUSE = (level, data, s, c, homes) -> {
        Homes.House h = homes == null ? null : homes.houses().stream().filter(x -> x.controller().equals(c)).findFirst().orElse(null);
        if (h == null) return status("broken", false);
        return status("house|" + h.residents().size() + "|" + h.capacity() + (h.blocked() > 0 ? "|" + h.blocked() : ""), h.blocked() == 0);
    };

    static final KindRules.Standing STOCKPILE = (level, data, s, c, homes) -> {
        boolean ok = Stockpile.open(level, c).isPresent();
        return status(ok ? "working" : "broken", ok);
    };

    static final KindRules.Standing LIBRARY = (level, data, s, c, homes) -> {
        boolean ok = Library.problem(level, c).isEmpty();
        Library.Contents lc = Library.contents(level, c);
        return status(!ok ? "broken" : lc.desks().isEmpty() ? "no_desks" : "library|" + lc.desks().size() + "|" + lc.shelves(), ok && !lc.desks().isEmpty());
    };

    static final KindRules.Standing WORKSHOP = (level, data, s, c, homes) -> {
        if (Workshops.working(level, c).isEmpty()) return status("broken", false);
        int n = Workshops.machines(level, c).size();
        return status(n == 0 ? "no_machines" : "workshop|" + n, n > 0);
    };

    static final KindRules.Standing MINE = (level, data, s, c, homes) -> {
        boolean ok = Mines.problem(level, c).isEmpty();
        return status(ok ? "mine|" + Mines.wanted(level, data, c) : "shaft_blocked", ok);
    };

    static final KindRules.Standing FARM = (level, data, s, c, homes) -> {
        Set<Long> plots = Farms.plots(level, data, SettlementService.dimensionId(level), c);
        int bad = Farms.unreachable(level, data, c).size();
        return status(plots.isEmpty() ? "no_plots" : "farm|" + plots.size() + (bad > 0 ? "|" + bad : ""), !plots.isEmpty() && bad == 0);
    };

    static final KindRules.Standing LODGE = (level, data, s, c, homes) -> {
        Set<Long> stands = Forests.stands(level, data, SettlementService.dimensionId(level), c);
        int bad = Forests.unreachable(level, data, c).size();
        return status(stands.isEmpty() ? "no_stands" : "lodge|" + stands.size() + (bad > 0 ? "|" + bad : ""), !stands.isEmpty() && bad == 0);
    };

    static final KindRules.Standing CLAMP = (level, data, s, c, homes) -> status("clamp_" + Clamps.state(level, data, c), Clamps.problem(level, data, c).isEmpty());
    static final KindRules.Standing KILN = (level, data, s, c, homes) -> status("kiln_" + Kilns.state(level, data, c), Kilns.problem(level, data, c).isEmpty());
    static final KindRules.Standing BEEHIVE = (level, data, s, c, homes) -> status("beehive_" + Beehives.state(level, data, c), Beehives.problem(level, data, c).isEmpty());
    static final KindRules.Standing FURNACE = (level, data, s, c, homes) -> status("furnace_" + Smelters.state(level, data, c), Smelters.problem(level, data, c).isEmpty());
    static final KindRules.Standing STILL = (level, data, s, c, homes) -> status("still_" + TarStills.state(level, c), TarStills.problem(level, data, c).isEmpty());
}
