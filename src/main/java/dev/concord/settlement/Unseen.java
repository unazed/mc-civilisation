package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Pass;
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
 * that's stranded. They follow the same plan as a villager on foot (WorkPlan: FarmerWork,
 * MinerWork, WorkshopWork, or only carrying in a load), at the same machines, plots and stockpiles
 * with the same hands; only the walking between places isn't seen. Each pass gives them its time
 * (sim/Pass), and a walk costs what it would take on foot: the length of the path a body would walk
 * to the place's own stand spots (Walking#walk), at the walking speed, times the day's multiplier.
 * A walk that a body couldn't make can't be made unseen either.
 */
public final class Unseen {
    private Unseen() {
    }

    private static final class Walker {
        WorkPlan plan;
        final Pass pass = new Pass();
        /** Where they are: the stand spot last reached. */
        BlockPos at;
        /** Whether that's at work rather than a haul's stop (hops at work can be costed as the crow flies). */
        boolean atWork;
        /** Where the walk under way ends. */
        BlockPos to;
    }

    private static final Map<UUID, Walker> WALKERS = new HashMap<>();

    /** They're gone, or have a body again: whatever was under way is dropped. */
    public static void forget(UUID villager) {
        WALKERS.remove(villager);
        Mines.forget(villager);
        WorkPlan.forget(villager);
    }

    public static void clear() {
        WALKERS.clear();
    }

    /** Nothing for them to do unseen: what was under way is dropped. */
    private static void drop(VillagerRecord v) {
        Walker w = WALKERS.remove(v.id());
        if (w != null && w.plan != null) w.plan.stop(v);
    }

    /**
     * Each pass for a loaded settlement: villagers without a body in the world do this pass's work
     * through their plan, less the share of their shift today's walking to the Hall takes; off
     * shift, only as long as they've a load to carry in.
     */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (VillagerRecord v : data.villagersOf(s)) {
            if (Jobs.inPerson(level, v)) {
                drop(v); // a villager in the world works with their own hands (entity.WorkGoal)
                continue;
            }
            Carrier hands = hands(level, data, v);
            Walker w = WALKERS.get(v.id());
            WorkPlan plan = WorkPlan.follow(w == null ? null : w.plan, level, data, v, hands);
            BlockPos here = plan == null ? null : plan.onShiftAt(level, v);
            if (plan == null || here == null && hands.carriedCount() == 0 && !plan.leaving(level, data)
                    && plan.errand() == null && !Errands.ready(level, data, s, v)) {
                drop(v);
                continue;
            }
            if (w == null) {
                w = new Walker();
                WALKERS.put(v.id(), w);
            }
            if (w.plan != plan) {
                w.plan = plan;
                w.pass.reset();
            }
            run(level, data, s, v, w, hands, here != null ? dev.concord.TickSchedule.PASS_TICKS * Walking.workShare(level, data, s, v, here) : dev.concord.TickSchedule.PASS_TICKS);
        }
    }

    /** A pass of work: ticks of time, spent walking and at the places their plan picks, as on foot. */
    private static void run(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Walker w, Carrier hands, double ticks) {
        WorkPlan plan = w.plan;
        if (w.at == null) {
            w.at = start(level, data, s, v, plan);
            w.atWork = false;
        }
        if (w.at == null) return;
        plan.pass(level, v);
        Trace.TravelDay day = Walking.today(level, data, s, v);
        double m = day == null ? TravelModule.Walking.DEFAULT.mean() : day.multiplier();
        w.pass.run(new Pass.Plan() {
            @Override
            public boolean going() {
                return plan.target() != null;
            }

            @Override
            public boolean choose() {
                return plan.choose(level, data, s, v, hands, w.at);
            }

            @Override
            public void each() {
                plan.keep(level, v);
            }

            @Override
            public double walk() {
                Access.Destination to = plan.target();
                if (Rooms.inPlace(level, Shifts.workingAt(level, v), to, null)) { // across a room they share with their workplace
                    w.to = nearest(to, w.at);
                    return 0;
                }
                double hop = w.atWork ? plan.hop(w.at, to) : Double.NaN;
                if (!Double.isNaN(hop)) {
                    w.to = nearest(to, w.at);
                    return TravelModule.ticks(hop, Walking.rules(), m);
                }
                Walking.Walk walk = Walking.walk(level, w.at, to);
                if (walk == null) return Double.NaN;
                w.to = walk.end();
                return TravelModule.ticks(walk.blocks(), Walking.rules(), m);
            }

            @Override
            public void giveUp() {
                plan.giveUp(level, data, s, v, hands, w.at);
            }

            @Override
            public void reached() {
                if (w.to != null) w.at = w.to;
                w.to = null;
                w.atWork = !plan.hauling();
            }

            @Override
            public double arrive(double ticks) {
                return plan.arrive(level, data, s, v, hands, w.at, ticks);
            }
        }, ticks);
    }

    /**
     * Where someone first taken up unseen starts: at the stand spot by their workplace, if that can
     * be walked to from the Town Hall (their walk to work is already in their day's walking), else
     * in the Town Hall, as any villager without a body is judged from there.
     */
    private static BlockPos start(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, WorkPlan plan) {
        BlockPos hall = Walking.hallSpot(level, data, s);
        BlockPos work = plan.workplace(level, data, v);
        BlockPos near = work == null ? null : Walking.standNear(level, work);
        if (near == null || hall == null) return hall;
        return Walking.walk(level, hall, new Access.Destination(near, List.of(near), List.of(near))) != null ? near : hall;
    }

    /** The destination's stand spot nearest a place. */
    private static BlockPos nearest(Access.Destination d, BlockPos from) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos c : d.spots()) {
            double dd = c.distSqr(from);
            if (dd < bestD) {
                bestD = dd;
                best = c;
            }
        }
        return best;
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
        public void hold(List<ItemStack> items) {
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
}
