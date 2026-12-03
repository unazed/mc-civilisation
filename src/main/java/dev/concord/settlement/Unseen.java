package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.econ.Trace;
import dev.concord.sim.econ.TravelModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Villagers working without a body in the world: past the settlement's cap of bodies, or with one
 * that's stranded. They go through the same steps as a villager on foot (BakerWork, FarmerWork),
 * at the same machines, plots and stockpiles with the same hands; only the walking between places isn't seen. Each
 * pass gives them its time, and a walk costs what it would take on foot: the path's length at the
 * walking speed, times the day's multiplier (Walking). A walk longer than a pass carries on into
 * the next.
 */
public final class Unseen {
    private Unseen() {
    }

    /** Most steps in one pass (a guard: every step uses time, or stops). */
    private static final int STEPS = 64;
    /** Time at a quern is given in pieces this long, so the stone turns as on foot. */
    private static final double MILL_PIECE = 20;

    private static final class Walker {
        final BakerWork work = new BakerWork();
        /** Where they are: the stand spot of the last place they reached. */
        BlockPos at;
        /** Ticks of the walk to the target still to go; NaN before it's measured. */
        double walkLeft = Double.NaN;
    }

    private static final Map<UUID, Walker> WALKERS = new HashMap<>();

    private static final class FarmWalker {
        final FarmerWork work = new FarmerWork();
        /** Where they are: the plot or stand spot last reached. */
        BlockPos at;
        /** Whether that's on the farm's ground: hops from plot to plot are costed as the crow flies. */
        boolean inField;
        double walkLeft = Double.NaN;
    }

    private static final Map<UUID, FarmWalker> FARMERS = new HashMap<>();

    private static final class MineWalker {
        final MinerWork work = new MinerWork();
        BlockPos at;
        double walkLeft = Double.NaN;
    }

    private static final Map<UUID, MineWalker> MINERS = new HashMap<>();

    private static final class ShopWalker {
        final WorkshopWork work = new WorkshopWork();
        BlockPos at;
        double walkLeft = Double.NaN;
    }

    private static final Map<UUID, ShopWalker> SHOPS = new HashMap<>();
    /** Time underground is given in pieces this long, so hands fill as on foot. */
    private static final double DIG_PIECE = 20;

    /** They're gone, or have a body again: whatever was under way is dropped. */
    public static void forget(UUID villager) {
        WALKERS.remove(villager);
        FARMERS.remove(villager);
        MINERS.remove(villager);
        Mines.forget(villager);
        forgetWorkshop(villager);
    }

    /** No workshop work for them to do unseen: what was under way is dropped. */
    public static void forgetWorkshop(UUID villager) {
        ShopWalker w = SHOPS.remove(villager);
        if (w != null) Workshops.setStatus(villager, null);
    }

    /**
     * A workshop worker's pass: ticks of time, spent walking and at the machines and stockpiles as a
     * worker on foot would (WorkshopWork), walks costed from their paths.
     */
    public static void workshop(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, double ticks) {
        ShopWalker w = SHOPS.computeIfAbsent(v.id(), k -> new ShopWalker());
        Carrier hands = hands(level, data, v);
        if (w.at == null) {
            BlockPos shop = Workshops.of(level, data, v);
            BlockPos near = shop == null ? null : Walking.standNear(level, shop);
            w.at = near != null ? near : Walking.hallSpot(level, data, s);
        }
        if (w.at == null) return;
        Trace.TravelDay day = Walking.today(level, data, s, v);
        double m = day == null ? TravelModule.Walking.DEFAULT.mean() : day.multiplier();
        WorkshopWork work = w.work;
        for (int i = 0; i < STEPS && ticks > 0; i++) {
            if (work.target() == null) {
                if (!work.choose(level, data, s, v, hands, w.at)) return;
                w.walkLeft = Double.NaN;
            }
            work.renew(level, v);
            if (Double.isNaN(w.walkLeft) && Rooms.inPlace(level, Shifts.workingAt(level, v), work.target(), null)) {
                w.walkLeft = 0;
            } else if (Double.isNaN(w.walkLeft)) {
                double blocks = Walking.length(level, w.at, work.target().key());
                if (Double.isNaN(blocks)) {
                    work.giveUp(level, data, s, v, hands, w.at);
                    continue;
                }
                w.walkLeft = TravelModule.ticks(blocks, Walking.rules(), m);
            }
            if (w.walkLeft > 0) {
                double step = Math.min(ticks, w.walkLeft);
                w.walkLeft -= step;
                ticks -= step;
                if (w.walkLeft > 0) return;
                w.at = spot(level, work.target());
            }
            double used = work.arrive(level, data, s, v, hands, w.at, Math.min(ticks, MILL_PIECE));
            if (used > 0) {
                ticks -= used;
            } else {
                ticks -= 1;
                w.walkLeft = Double.NaN;
            }
        }
    }

    /** No mining for them to do unseen: what was under way is dropped. */
    public static void forgetMining(UUID villager) {
        if (MINERS.remove(villager) != null) Mines.setStatus(villager, null);
    }

    /** A miner's pass of work: ticks of time, spent walking, underground and at the stockpiles as a miner on foot would. */
    public static void mine(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, double ticks) {
        MineWalker w = MINERS.computeIfAbsent(v.id(), k -> new MineWalker());
        Carrier hands = hands(level, data, v);
        if (w.at == null) {
            BlockPos mine = Mines.of(level, data, v);
            BlockPos near = mine == null ? null : Walking.standNear(level, mine);
            w.at = near != null ? near : Walking.hallSpot(level, data, s);
        }
        if (w.at == null) return;
        Trace.TravelDay day = Walking.today(level, data, s, v);
        double m = day == null ? TravelModule.Walking.DEFAULT.mean() : day.multiplier();
        MinerWork work = w.work;
        for (int i = 0; i < STEPS && ticks > 0; i++) {
            if (work.target() == null) {
                if (!work.choose(level, data, s, v, hands, w.at)) return; // nothing to do, or a breather: this pass is spent
                w.walkLeft = Double.NaN;
            }
            if (Double.isNaN(w.walkLeft)) {
                double blocks = Walking.length(level, w.at, work.target().key());
                if (Double.isNaN(blocks)) {
                    work.giveUp(level, data, s, v, hands, w.at);
                    continue;
                }
                w.walkLeft = TravelModule.ticks(blocks, Walking.rules(), m);
            }
            if (w.walkLeft > 0) {
                double step = Math.min(ticks, w.walkLeft);
                w.walkLeft -= step;
                ticks -= step;
                if (w.walkLeft > 0) return; // still on the way
                w.at = spot(level, work.target());
            }
            double used = work.arrive(level, data, s, v, hands, w.at, Math.min(ticks, DIG_PIECE));
            if (used > 0) {
                ticks -= used; // still underground
            } else {
                ticks -= 1; // a step at a place takes a tick, as on foot
                w.walkLeft = Double.NaN;
            }
        }
    }

    /** No baking for them to do unseen: what was under way is dropped. */
    public static void forgetBaking(UUID villager) {
        WALKERS.remove(villager);
    }

    /** No farming for them to do unseen: what was under way is dropped. */
    public static void forgetFarming(UUID villager) {
        if (FARMERS.remove(villager) != null) Labour.setStatus(villager, null);
    }

    /** A villager's hands: their body's, if they have one at all (stranded, say), else kept in the settlement's data. */
    public static Carrier hands(ServerLevel level, ConcordData data, VillagerRecord v) {
        if (v.entity() != null && level.getEntity(v.entity()) instanceof dev.concord.entity.ConcordVillager body) return body;
        return new Kept(data, v.id());
    }

    /** What a villager without a body carries (copies). */
    public static List<ItemStack> carried(ConcordData data, UUID villager) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : data.hands(villager)) out.add(s.copy());
        return out;
    }

    /** Hands kept in the settlement's data. */
    private record Kept(ConcordData data, UUID who) implements Carrier {
        @Override
        public List<ItemStack> carried() {
            return Unseen.carried(data, who);
        }

        @Override
        public void carry(List<ItemStack> items) {
            List<ItemStack> load = data.hands(who);
            for (ItemStack s : items) if (!s.isEmpty()) load.add(s.copy());
            data.handsChanged();
        }

        @Override
        public List<ItemStack> uncarry(Item item, int n) {
            List<ItemStack> out = new ArrayList<>();
            for (Iterator<ItemStack> it = data.hands(who).iterator(); it.hasNext() && n > 0; ) {
                ItemStack s = it.next();
                if (!s.is(item)) continue;
                ItemStack part = s.split(n);
                n -= part.getCount();
                out.add(part);
                if (s.isEmpty()) it.remove();
            }
            data.handsChanged();
            return out;
        }
    }

    /** Where a place is stood at once reached. */
    private static BlockPos spot(ServerLevel level, Access.Destination d) {
        if (!d.spots().isEmpty()) return d.spots().get(0);
        BlockPos near = Walking.standNear(level, d.key());
        return near != null ? near : d.key();
    }

    /** Where they start: by their bakehouse, else in the Town Hall. */
    private static BlockPos start(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        BlockPos house = Bakehouses.of(level, data, v);
        BlockPos near = house == null ? null : Walking.standNear(level, house);
        return near != null ? near : Walking.hallSpot(level, data, s);
    }

    /** A baker's pass of work: ticks of time, spent walking and at the machines as a baker on foot would. */
    public static void bake(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, double ticks) {
        Walker w = WALKERS.computeIfAbsent(v.id(), k -> new Walker());
        Carrier hands = hands(level, data, v);
        if (w.at == null) w.at = start(level, data, s, v);
        if (w.at == null) return;
        Trace.TravelDay day = Walking.today(level, data, s, v);
        double m = day == null ? TravelModule.Walking.DEFAULT.mean() : day.multiplier();
        BakerWork work = w.work;
        for (int i = 0; i < STEPS && ticks > 0; i++) {
            if (work.target() == null) {
                if (!work.choose(level, data, s, v, hands, w.at)) return; // nothing to do, or a breather: this pass is spent
                w.walkLeft = Double.NaN;
            }
            work.renew(level, hands);
            if (Double.isNaN(w.walkLeft) && Rooms.inPlace(level, Shifts.workingAt(level, v), work.target(), null)) {
                w.walkLeft = 0; // a stockpile sharing the bakehouse's room: no walk
            } else if (Double.isNaN(w.walkLeft)) {
                double blocks = Walking.length(level, w.at, work.target().key());
                if (Double.isNaN(blocks)) {
                    work.giveUp(level, data, s, v, hands, w.at);
                    continue;
                }
                w.walkLeft = TravelModule.ticks(blocks, Walking.rules(), m);
            }
            if (w.walkLeft > 0) {
                double step = Math.min(ticks, w.walkLeft);
                w.walkLeft -= step;
                ticks -= step;
                if (w.walkLeft > 0) return; // still on the way
                w.at = spot(level, work.target());
            }
            double used = work.arrive(level, data, s, v, hands, w.at, Math.min(ticks, MILL_PIECE));
            if (used > 0) {
                ticks -= used; // still at the quern
            } else {
                ticks -= 1; // a step at a place takes a tick, as on foot
                w.walkLeft = Double.NaN;
            }
        }
    }

    /**
     * A farmer's pass of work: ticks of time, spent walking and at the plots and stockpiles as a
     * farmer on foot would (FarmerWork). A walk to or from the farm costs its path's length; from
     * plot to plot inside it, the blocks between them (the fields are open ground, and a path
     * planned for every plot would cost more than it tells). While on shift their patch is
     * tended, as a body's presence would.
     */
    public static void farm(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, double ticks) {
        FarmWalker w = FARMERS.computeIfAbsent(v.id(), k -> new FarmWalker());
        Carrier hands = hands(level, data, v);
        BlockPos farm = Shifts.farmOf(level, data, v);
        if (w.at == null) {
            BlockPos near = farm == null ? null : Walking.standNear(level, farm);
            w.at = near != null ? near : Walking.hallSpot(level, data, s);
            w.inField = false;
        }
        if (w.at == null) return;
        if (FarmerWork.onShiftAt(level, v) != null && !Stranded.is(v.id())) {
            for (int i = 0; i < 5; i++) Labour.tend(level, v); // a pass is five of a body's 20-tick turns
        }
        Trace.TravelDay day = Walking.today(level, data, s, v);
        double m = day == null ? TravelModule.Walking.DEFAULT.mean() : day.multiplier();
        FarmerWork work = w.work;
        for (int i = 0; i < STEPS && ticks > 0; i++) {
            if (work.target() == null) {
                if (!work.choose(level, data, s, v, hands, w.at)) return; // nothing to do, or a breather: this pass is spent
                w.walkLeft = Double.NaN;
            }
            boolean toField = work.phase() != FarmerWork.Phase.HAUL;
            if (Double.isNaN(w.walkLeft)) {
                BlockPos to = work.target().key();
                double blocks = w.inField && toField ? Math.max(1, w.at.distManhattan(to)) : Walking.length(level, w.at, to);
                if (Double.isNaN(blocks)) {
                    work.giveUp(level, data, s, v, hands, w.at);
                    continue;
                }
                w.walkLeft = TravelModule.ticks(blocks, Walking.rules(), m);
            }
            if (w.walkLeft > 0) {
                double step = Math.min(ticks, w.walkLeft);
                w.walkLeft -= step;
                ticks -= step;
                if (w.walkLeft > 0) return; // still on the way
                w.at = toField ? work.target().key() : spot(level, work.target());
                w.inField = toField;
            }
            double used = work.arrive(level, data, s, v, hands, w.at, Math.min(ticks, FarmerWork.TEND_TICKS));
            if (used > 0) {
                ticks -= used; // still tending the plot
            } else {
                ticks -= 1; // a step at a place takes a tick, as on foot
                w.walkLeft = Double.NaN;
            }
        }
    }
}
