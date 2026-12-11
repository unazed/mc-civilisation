package dev.concord.settlement;

import dev.concord.block.FireboxBlockEntity;
import dev.concord.block.HeatingWallBlockEntity;
import dev.concord.block.PitchBayBlockEntity;
import dev.concord.block.StillReceiverBlockEntity;
import dev.concord.block.StillWormBlockEntity;
import dev.concord.block.TarStillBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.sim.TarStill;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tar stills (the owner's design, 2026-12-10): a pot over a firebox or a heating wall, a worm tub beside
 * it, receivers beside the worm and a pitch bay beside the pot (sim/TarStill; the pot's heat body is
 * block/TarStillBlockEntity). Worked, its stillman charges it, stokes its firebox, turns its run-off at
 * each cut, draws its pitch and breaks it out of the bay; set to run itself, it does all of that but
 * the stoking, and everything is expected to be piped (a heating wall under it) and its pitch taken by
 * a hopper. Its screen, its state and what it's short of are here.
 */
public final class TarStills {
    private TarStills() {
    }

    /** What a stillman stokes a firebox under a still with, first found first. */
    public static final List<String> FUELS = List.of("concord:coke", "concord:bituminous_coal", "minecraft:coal", "minecraft:charcoal");
    public static final String PITCH = "concord:pitch";
    /** A firebox under a still is stoked up to this many pieces. */
    public static final int STOKED = 16;
    /** Pieces of kindling laid under fuel that won't catch from cold (coke). */
    public static final int KINDLING = 4;

    public static boolean isStill(Level level, BlockPos pos) {
        return StructureKinds.at(level, pos) == StructureKinds.STILL;
    }

    public static List<BlockPos> stillsOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.STILL);
    }

    public static TarStillBlockEntity entity(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof TarStillBlockEntity t ? t : null;
    }

    public static boolean automatic(ServerLevel level, BlockPos pos) {
        return ConcordData.get(level.getServer()).automatic(SettlementService.dimensionId(level), pos);
    }

    public static double[] cuts(ServerLevel level, BlockPos pos) {
        return ConcordData.get(level.getServer()).stillCuts(SettlementService.dimensionId(level), pos);
    }

    // ---- its parts as they stand ----

    /** What heats it (a firebox or heating wall under it, or nothing), its worms, their receivers and its pitch bays. */
    public record Seen(BlockPos heater, String heats, List<StillWormBlockEntity> worms, List<StillReceiverBlockEntity> receivers,
                       List<PitchBayBlockEntity> bays, long at) {
    }

    private static final dev.concord.sim.Timed<Seen> SEEN = new dev.concord.sim.Timed<>(40);

    /** Its parts, looked at every two seconds at most (or after one beside it changed). */
    public static Seen seen(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        return SEEN.get(SettlementService.dimensionId(level), pos.asLong(), now, was -> look(level, pos, now));
    }

    private static Seen look(ServerLevel level, BlockPos pos, long now) {
        BlockPos below = pos.below();
        var under = level.isLoaded(below) ? level.getBlockEntity(below) : null;
        String heats = under instanceof FireboxBlockEntity ? "firebox" : under instanceof dev.concord.block.GasBurnerBlockEntity ? "gas_burner"
                : under instanceof HeatingWallBlockEntity ? "heating_wall" : "";
        List<StillWormBlockEntity> worms = new ArrayList<>();
        List<StillReceiverBlockEntity> receivers = new ArrayList<>();
        List<PitchBayBlockEntity> bays = new ArrayList<>();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = pos.relative(d);
            if (!level.isLoaded(p)) continue;
            var be = level.getBlockEntity(p);
            if (be instanceof StillWormBlockEntity w) worms.add(w);
            else if (be instanceof PitchBayBlockEntity b) bays.add(b);
        }
        // Beside a worm, and the column stacked on each (a run-off manifold down its side).
        for (StillWormBlockEntity w : worms) {
            for (Direction d : Direction.values()) {
                BlockPos p = w.getBlockPos().relative(d);
                if (p.equals(pos) || !level.isLoaded(p)) continue;
                if (!(level.getBlockEntity(p) instanceof StillReceiverBlockEntity)) continue;
                for (Direction v : new Direction[]{Direction.UP, Direction.DOWN}) {
                    if (d == v.getOpposite()) continue; // under the worm the column runs down, over it up
                    BlockPos q = p;
                    for (int i = 0; i <= COLUMN && level.isLoaded(q); i++, q = q.relative(v)) {
                        if (!(level.getBlockEntity(q) instanceof StillReceiverBlockEntity r)) break;
                        if (!receivers.contains(r)) receivers.add(r);
                    }
                }
            }
        }
        return new Seen(heats.isEmpty() ? null : below.immutable(), heats, List.copyOf(worms), List.copyOf(receivers), List.copyOf(bays), now);
    }

    /** Whether a firebox (or another in its grate) has a still on it: it's the still's to stoke, not a workshop's. */
    public static boolean heats(Level level, FireboxBlockEntity f) {
        for (FireboxBlockEntity g : f.grate()) if (level.getBlockEntity(g.getBlockPos().above()) instanceof TarStillBlockEntity) return true;
        return false;
    }

    /** Most receivers a column stacked on one beside its worm holds, up or down. */
    private static final int COLUMN = 8;

    /** A part beside a still was set down or taken away: look again. */
    public static void touched(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        SEEN.forgetIf(SettlementService.dimensionId(level), p -> true);
    }

    public static void forget(Level level, BlockPos pos) {
        SEEN.forget(SettlementService.dimensionId(level), pos.asLong());
    }

    /** The server's stopped: what's remembered was that world's. */
    public static void clear() {
        SEEN.clear();
    }

    /** The still a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isStill(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isStill(level, p)) return p;
        return null;
    }

    // ---- what it's doing ----

    /**
     * no_heater, empty (worked: to charge), charging, heating, distilling, to_turn (worked: its run-off
     * on the wrong receiver), to_draw (its run's over), pitch_set (over, and too cold to draw).
     */
    public static String state(ServerLevel level, BlockPos pos) {
        TarStillBlockEntity t = entity(level, pos);
        if (t == null) return "empty";
        Seen seen = seen(level, pos);
        if (seen.heater() == null) return "no_heater";
        TarStill.Batch b = t.batch();
        double[] cuts = cuts(level, pos);
        if (t.charging()) return "charging";
        if (b.charge <= 0) return "empty";
        if (t.ended(cuts[cuts.length - 1])) return b.kelvin < TarStill.PITCH_RUNS ? "pitch_set" : "to_draw";
        if (t.came() <= 1e-6) return "heating";
        if (!automatic(level, pos) && t.runoff() != current(t, cuts)) return "to_turn";
        return "distilling";
    }

    /** The cut its head's in now. */
    public static int current(TarStillBlockEntity t, double[] cuts) {
        double head = t.batch().head();
        return Double.isNaN(head) ? 0 : Math.min(TarStill.CUTS.size() - 1, TarStill.cut(head, cuts));
    }

    /** What's wrong with it, worst first. */
    public static List<String> problems(ServerLevel level, BlockPos pos) {
        List<String> out = new ArrayList<>();
        TarStillBlockEntity t = entity(level, pos);
        if (t == null) return out;
        Seen seen = seen(level, pos);
        boolean auto = automatic(level, pos);
        if (seen.heater() == null) out.add("no_heater");
        else if (auto && "firebox".equals(seen.heats())) out.add("stoked_by_hand");
        if (seen.worms().isEmpty()) out.add("no_worm");
        if (seen.bays().isEmpty()) out.add("no_bay");
        double[] cuts = cuts(level, pos);
        for (int i = 0; i < TarStill.CUTS.size(); i++) {
            String f = TarStill.CUTS.get(i);
            if (seen.receivers().stream().noneMatch(r -> r.fluid().equals(f))) out.add("no_receiver:" + f);
        }
        if (t.spilt() > 1e-5) out.add("spilling");
        if (t.vapourLost() > 1e-5) out.add(t.water() < 1e-3 ? "no_water" : "worm_short");
        String st = state(level, pos);
        if (st.equals("pitch_set")) out.add("pitch_set");
        if (st.equals("to_draw") && auto && seen.bays().stream().allMatch(b -> b.room() < 1)) out.add("bay_full");
        if (st.equals("charging") && t.batch().charge < TarStillBlockEntity.LEAST && auto) out.add("no_tar");
        return out;
    }

    public static Optional<String> problem(ServerLevel level, ConcordData data, BlockPos pos) {
        List<String> p = problems(level, pos);
        return p.isEmpty() ? Optional.empty() : Optional.of(p.get(0).split(":")[0]);
    }

    // ---- for its stillman ----

    /** Fuel for its firebox: worked, and under its stoking. */
    public static boolean wantsFuel(ServerLevel level, BlockPos pos) {
        Seen seen = seen(level, pos);
        TarStillBlockEntity t = entity(level, pos);
        if (t == null || !"firebox".equals(seen.heats()) || !t.wantsHeat()) return false;
        FireboxBlockEntity f = firebox(level, seen);
        return f != null && (f.wantsKindling() || f.stack(FireboxBlockEntity.FUEL).getCount() < STOKED / 2);
    }

    /** The firebox under it that keeps its grate's fuel (the lead: another's slot is handed over to it every second), or null. */
    private static FireboxBlockEntity firebox(ServerLevel level, Seen seen) {
        return seen.heater() != null && level.getBlockEntity(seen.heater()) instanceof FireboxBlockEntity f ? f.lead() : null;
    }

    /** Fuel from the stockpiles it draws from into its firebox: true if any went in. */
    public static boolean stoke(ServerLevel level, ConcordData data, Settlement s, BlockPos pos) {
        Seen seen = seen(level, pos);
        FireboxBlockEntity f = firebox(level, seen);
        if (f == null) return false;
        // Coke won't catch from cold: a few pieces of coal or charcoal laid under it first.
        if (f.wantsKindling()) {
            for (String kind : FUELS) {
                Item item = Planting.item(kind);
                var spec = item == null ? null : Fuels.spec(item);
                if (spec == null || !spec.kindles()) continue;
                for (Stockpile sp : Logistics.sources(level, data, s, pos, kind)) {
                    ItemStack taken = sp.extract(new ItemStack(item), KINDLING);
                    if (taken.isEmpty()) continue;
                    Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                    f.kindle(taken);
                    return true;
                }
            }
            return false;
        }
        ItemStack in = f.stack(FireboxBlockEntity.FUEL);
        int want = STOKED - in.getCount();
        if (want <= 0) return false;
        for (String kind : FUELS) {
            Item item = Planting.item(kind);
            if (item == null || (!in.isEmpty() && !in.is(item))) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, pos, kind)) {
                ItemStack taken = sp.extract(new ItemStack(item), want);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                f.put(FireboxBlockEntity.FUEL, taken);
                dev.concord.heat.Flues.changed(level, f.getBlockPos());
                return true;
            }
        }
        return false;
    }

    /** Fuel it's short of (pieces), for the Logistics page. */
    public static int short_(ServerLevel level, BlockPos pos) {
        Seen seen = seen(level, pos);
        if (!"firebox".equals(seen.heats()) || automatic(level, pos)) return 0;
        FireboxBlockEntity f = firebox(level, seen);
        return f == null ? 0 : Math.max(0, STOKED - f.stack(FireboxBlockEntity.FUEL).getCount());
    }

    /** Set pitch in its bays, broken out into a stillman's hands (up to so many pieces). */
    public static List<ItemStack> breakOut(ServerLevel level, BlockPos pos, int most) {
        List<ItemStack> out = new ArrayList<>();
        for (PitchBayBlockEntity b : seen(level, pos).bays()) {
            if (most <= 0) break;
            ItemStack got = b.breakOut(most);
            if (!got.isEmpty()) {
                out.add(got);
                most -= got.getCount();
            }
        }
        return out;
    }

    public static int setPitch(ServerLevel level, BlockPos pos) {
        int n = 0;
        for (PitchBayBlockEntity b : seen(level, pos).bays()) n += b.set();
        return n;
    }

    /** Its pitch drawn into its bays, its run over (not a charge half run, which is no pitch yet): true if it all went. */
    public static boolean draw(ServerLevel level, BlockPos pos) {
        TarStillBlockEntity t = entity(level, pos);
        double[] cuts = cuts(level, pos);
        return t != null && t.ended(cuts[cuts.length - 1]) && t.draw(seen(level, pos).bays());
    }

    /** Whether the stockpiles it draws from hold fuel its firebox would take now: kindling if it wants that, else more of what it burns. */
    public static boolean fuelInStock(ServerLevel level, ConcordData data, Settlement s, BlockPos pos) {
        Seen seen = seen(level, pos);
        FireboxBlockEntity f = firebox(level, seen);
        if (f == null) return false;
        boolean kindling = f.wantsKindling();
        ItemStack in = f.stack(FireboxBlockEntity.FUEL);
        for (String kind : FUELS) {
            Item item = Planting.item(kind);
            if (item == null) continue;
            if (kindling) {
                var spec = Fuels.spec(item);
                if (spec == null || !spec.kindles()) continue;
            } else if (!in.isEmpty() && !in.is(item)) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, pos, kind)) {
                for (dev.concord.network.StockpileViewPayload.Entry e : sp.view().entries()) if (e.count() > 0 && e.item().is(item)) return true;
            }
        }
        return false;
    }

    /** Where a stillman stands to work it: round it, nearest first. */
    public static Access.Destination destination(ServerLevel level, BlockPos pos) {
        List<BlockPos> spots = new ArrayList<>();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    BlockPos c = pos.offset(dx, dy, dz);
                    if (Access.standable(level, c)) spots.add(c);
                }
            }
        }
        spots.sort(java.util.Comparator.comparingDouble(c -> c.distSqr(pos)));
        if (spots.size() > 32) spots = new ArrayList<>(spots.subList(0, 32));
        return spots.isEmpty() ? null : new Access.Destination(pos.immutable(), List.of(pos.immutable()), List.copyOf(spots));
    }

    /** What it gives: its pitch, and anything it has rules for. */
    public static List<String> goods(ServerLevel level, ConcordData data, BlockPos pos) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>(List.of(PITCH));
        out.addAll(new java.util.TreeSet<>(data.rulesOf(SettlementService.dimensionId(level), pos).keySet()));
        return new ArrayList<>(out);
    }

    /** What it draws: fuel for its firebox, when it's worked over one. */
    public static List<String> imports(ServerLevel level, ConcordData data, BlockPos pos) {
        return "firebox".equals(seen(level, pos).heats()) && !automatic(level, pos) ? FUELS : List.of();
    }

    // ---- its people and its screen ----

    public static String status(ServerLevel level, VillagerRecord v, BlockPos pos) {
        if (!pos.equals(Shifts.workingAt(level, v))) return "concord.stillman.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.stillman." + (s == null ? "waiting" : s);
    }

    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos pos) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        return new dev.concord.network.StaffView.Worker(v.name(),
                Techs.skill(v.worked(Professions.STILLMAN.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, pos), new dev.concord.network.FarmViewPayload.Hands(dev.concord.ConcordConfig.FARM_CARRY.get(), held));
    }

    /**
     * Its screen: see StillViewPayload for the numbers. A still outside a settlement's claim, or one you
     * can't build in, isn't shown.
     */
    public static void send(ServerPlayer sp, ServerLevel level, BlockPos pos, boolean quiet) {
        if (!isStill(level, pos)) return;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("concord.still.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(net.minecraft.network.chat.Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, view(level, data, s.get(), pos));
    }

    public static dev.concord.network.StillViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos pos) {
        TarStillBlockEntity t = entity(level, pos);
        Seen seen = seen(level, pos);
        double[] cuts = cuts(level, pos);
        boolean auto = automatic(level, pos);
        TarStill.Batch b = t == null ? new TarStill.Batch() : t.batch();
        double endShare = TarStill.over(cuts[cuts.length - 1]);
        double progress = b.charge <= 0 ? 0 : Math.min(1, b.over / (b.charge * Math.max(1e-6, endShare)));
        List<Float> nums = new ArrayList<>(List.of(auto ? 1f : 0f, (float) b.charge, (float) b.over, (float) (b.kelvin - 273.15),
                (float) b.head(), (float) progress, t == null ? 0f : (float) (t.heat() / 1000), t == null ? 0f : (float) t.condensed(),
                t == null ? 0f : (float) t.vapourLost(), t == null ? 0f : (float) t.spilt(), t == null ? 0f : (float) t.water(),
                (float) ((t == null ? dev.concord.heat.Heat.ambient(level, pos) : t.waterIn()) - 273.15), t == null ? 0f : (float) (t.waterOut() - 273.15),
                t == null ? 0f : (float) t.runoff(), t == null ? 0f : (float) current(t, cuts)));
        for (double c : cuts) nums.add((float) c);
        for (String f : TarStill.CUTS) {
            float held = 0;
            for (StillReceiverBlockEntity r : seen.receivers()) if (r.fluid().equals(f)) held += (float) r.held();
            nums.add(held);
        }
        for (String f : TarStill.CUTS) nums.add((float) seen.receivers().stream().filter(r -> r.fluid().equals(f)).count());
        float hot = 0, set = 0;
        for (PitchBayBlockEntity bay : seen.bays()) {
            hot += (float) bay.hot();
            set += bay.set();
        }
        nums.addAll(List.of(hot, set, (float) seen.bays().size(), (float) seen.worms().size(), t != null && t.charging() ? 1f : 0f));
        // How warm each cut's receivers are (°C, by what each holds), from 32.
        for (String f : TarStill.CUTS) {
            double kg = 0, kgK = 0;
            for (StillReceiverBlockEntity r : seen.receivers()) {
                if (!r.fluid().equals(f)) continue;
                kg += r.held();
                kgK += r.held() * r.kelvin();
            }
            nums.add((float) ((kg > 0 ? kgK / kg : dev.concord.heat.Heat.ambient(level, pos)) - 273.15));
        }
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(pos)) workers.add(worker(level, v, pos));
        float[][] h = t == null ? new float[4][0] : t.history();
        List<dev.concord.network.HeatReadingPayload.Series> chart = List.of(
                dev.concord.heat.Heat.line("still_pot", 0xFFE8742A, "°C", h[0], h[1]),
                dev.concord.heat.Heat.line("still_head", 0xFFC9A26B, "°C", h[0], h[2]),
                dev.concord.heat.Heat.line("still_distilled", 0xFF8A5A2A, "L/h", h[0], h[3]));
        return new dev.concord.network.StillViewPayload(pos, Naming.place(level, pos), state(level, pos), nums, problems(level, pos),
                new dev.concord.network.StillViewPayload.Rest(new dev.concord.network.StaffView.Staff(workers, auto ? 0 : 1), chart, seen.heats()));
    }

    /** From its screen: its mode, a cut, or a step done by hand (charge, turn, draw). */
    public static void act(ServerPlayer player, dev.concord.network.StillPayload p) {
        if (!(player.level() instanceof ServerLevel level) || !isStill(level, p.pos()) || player.distanceToSqr(p.pos().getCenter()) > 16 * 16) return;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(p.pos()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        String dim = SettlementService.dimensionId(level);
        TarStillBlockEntity t = entity(level, p.pos());
        switch (p.action()) {
            case "automatic" -> data.setAutomatic(dim, p.pos(), p.value() > 0.5);
            case "cut" -> {
                double[] cuts = data.stillCuts(dim, p.pos());
                int i = (int) Math.floor(p.value() / 1000);
                if (i >= 0 && i < cuts.length) {
                    cuts[i] = p.value() - i * 1000;
                    data.setStillCuts(dim, p.pos(), cuts);
                }
            }
            case "charge" -> {
                if (t != null && t.batch().charge <= 0) t.charge(true);
            }
            case "turn" -> {
                if (t != null) t.turn(current(t, cuts(level, p.pos())));
            }
            case "draw" -> draw(level, p.pos());
            default -> {
            }
        }
        send(player, level, p.pos(), true);
    }

    /** What a tar still takes in and gives out (settlement/Freight). */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return TarStills.imports(level, data, at);
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return TarStills.goods(level, data, at);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            return java.util.Map.of(FUELS.get(0), (double) short_(level, at));
        }
    };
}
