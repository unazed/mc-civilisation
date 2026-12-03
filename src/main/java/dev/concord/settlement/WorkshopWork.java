package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Techs;
import dev.concord.sim.process.Tasks;
import dev.concord.structure.Machine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A workshop worker's steps, the same with a body (entity.WorkshopWorkGoal walks them) or without
 * (Unseen.workshop): take the most pressing task on the workshop's board (Tasks) and do it. WORK:
 * stand at a hand machine and turn it while it has a batch to work (training that work's skill).
 * MOVE: take an output out of one machine and put it into another. FETCH: walk the stockpiles the
 * workshop draws from (several in one trip) and put what was fetched into the machine. HAUL: take an
 * output out and carry it by the workshop's rules. Off shift, what's in hand is carried out.
 */
public final class WorkshopWork {
    public static final int REST_TICKS = 100, SKIP_TICKS = 600;

    public enum Phase { FETCH, TAKE, PUT, WORK, HAUL }

    private Phase phase;
    private Access.Destination target;
    private Tasks.Task task;
    /** The item a task moves: its item, or for fuel the fuel fetched. */
    private String moving;
    private BlockPos shop;
    private final ArrayDeque<Fetch> fetches = new ArrayDeque<>();
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    private final Set<BlockPos> visited = new HashSet<>();
    private final Map<BlockPos, Long> skip = new HashMap<>();
    private long restUntil, planAfter;
    private int swings;

    public Access.Destination target() {
        return target;
    }

    public Phase phase() {
        return phase;
    }

    public boolean resting(ServerLevel level) {
        return level.getGameTime() < restUntil;
    }

    public void rest(ServerLevel level) {
        restUntil = Math.max(restUntil, level.getGameTime() + REST_TICKS);
    }

    private static BlockPos onShiftAt(ServerLevel level, VillagerRecord v) {
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Workshops.isWorkshop(level, w) ? w : null;
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    private static int holding(Carrier hands, String item) {
        int n = 0;
        for (ItemStack s : hands.carried()) if (id(s.getItem()).equals(item)) n += s.getCount();
        return n;
    }

    private static int handsFree(Carrier hands) {
        return Math.max(0, Workshops.carryLimit() - hands.carriedCount());
    }

    private Set<BlockPos> skipped(ServerLevel level) {
        long now = level.getGameTime();
        skip.values().removeIf(until -> until <= now);
        return new HashSet<>(skip.keySet());
    }

    private static Machine machine(ServerLevel level, String id) {
        if (id == null) return null;
        return level.getBlockEntity(BlockPos.of(Long.parseLong(id))) instanceof Machine m ? m : null;
    }

    private static BlockPos pos(String id) {
        return BlockPos.of(Long.parseLong(id));
    }

    /** Keeps the task's claims while it's under way. Call every tick (a body) or every step (without one). */
    public void renew(ServerLevel level, VillagerRecord v) {
        if (task != null && shop != null) Workshops.claim(level, shop, v.id(), Tasks.claims(task));
    }

    /** What to do next, and where (false: nothing to do now). */
    public boolean choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        target = null;
        boolean ok = !resting(level) && pick(level, data, s, v, hands, at);
        if (!ok) {
            target = null;
            dropTask(v);
        }
        Workshops.setStatus(v.id(), ok ? status() : "waiting");
        return ok;
    }

    private String status() {
        return phase == Phase.WORK ? "working" : phase == Phase.FETCH ? "fetching" : phase == Phase.HAUL ? "hauling" : "carrying";
    }

    private void dropTask(VillagerRecord v) {
        if (shop != null) Workshops.release(shop, v.id());
        task = null;
    }

    private boolean go(Phase p, Access.Destination to) {
        if (to == null) return false;
        phase = p;
        target = to;
        return true;
    }

    private boolean pick(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        BlockPos house = onShiftAt(level, v);
        BlockPos job = house != null ? house : Workshops.of(level, data, v);
        if (job == null) return false;
        shop = job;
        boolean carrying = hands.carriedCount() > 0;
        // A task under way goes on: the fetch's next stop, or what's in hand into its machine.
        if (task != null && house != null) {
            if (!fetches.isEmpty()) return go(Phase.FETCH, fetches.peek().at());
            if ((task.kind() == Tasks.Kind.FETCH || task.kind() == Tasks.Kind.MOVE) && moving != null && holding(hands, moving) > 0) {
                return go(Phase.PUT, Workshops.stand(level, house, pos(task.to())));
            }
        }
        if (!stops.isEmpty()) return go(Phase.HAUL, stops.peek().at());
        if (carrying) {
            dropTask(v);
            return planned(level, data, s, job, hands, at) && go(Phase.HAUL, stops.peek().at());
        }
        dropTask(v);
        if (house == null) return false;
        // The board: the most pressing task nobody else holds.
        Workshops.Plan plan = Workshops.plan(level, house);
        List<Tasks.Machine> ms = new ArrayList<>();
        Set<String> others = Workshops.claimedByOthers(level, house, v.id());
        Set<BlockPos> skipped = skipped(level);
        // A grouped import (fuel, crushables) is fetched as its first allowed member the stores have.
        Map<String, String> fetch = new HashMap<>();
        for (var e : plan.flow().edges()) {
            if (Groups.isGroup(e.item())) fetch.computeIfAbsent(e.item(), g -> Workshops.toFetch(level, data, s, house, g));
        }
        for (int i = 0; i < plan.machines().size(); i++) {
            BlockPos p = plan.machines().get(i);
            if (skipped.contains(p) || !(level.getBlockEntity(p) instanceof Machine m)) continue;
            String mid = String.valueOf(p.asLong());
            Map<String, Integer> room = new HashMap<>();
            for (var e : plan.flow().edges()) {
                if (!e.to().equals(plan.flow().machineGroups().get(i))) continue;
                String item = Groups.isGroup(e.item()) ? fetch.get(e.item()) : e.item();
                room.put(e.item(), item == null ? 0 : m.room(item));
            }
            ms.add(new Tasks.Machine(mid, plan.flow().machineGroups().get(i), m.holds(), room, m.size(), m.hand(), m.ready(),
                    others.contains("work|" + mid)));
        }
        Map<String, Long> stores = new HashMap<>();
        for (var e : plan.flow().edges()) {
            if (!e.from().startsWith("in:") || stores.containsKey(e.item())) continue;
            String item = Groups.isGroup(e.item()) ? fetch.get(e.item()) : e.item();
            stores.put(e.item(), item == null ? 0 : Workshops.stored(level, data, s, house, item));
        }
        List<Tasks.Task> board = Tasks.board(ms, plan.flow().edges(), stores, Workshops.carryLimit(), others);
        for (Tasks.Task t : board) {
            moving = Groups.isGroup(t.item()) ? fetch.get(t.item()) : t.item();
            if (moving != null && start(level, data, s, v, house, hands, at, t)) {
                task = t;
                Workshops.claim(level, house, v.id(), Tasks.claims(t));
                return true;
            }
        }
        return false;
    }

    private boolean start(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos house, Carrier hands, BlockPos at, Tasks.Task t) {
        return switch (t.kind()) {
            case WORK -> go(Phase.WORK, Workshops.stand(level, house, pos(t.to())));
            case MOVE, HAUL -> go(Phase.TAKE, Workshops.stand(level, house, pos(t.from())));
            case FETCH -> {
                fetches.clear();
                int want = Math.min(t.amount(), handsFree(hands));
                Item it = item(moving);
                for (BlockPos c : Logistics.sourcePlaces(level, data, s, house, moving)) {
                    if (want <= 0) break;
                    var sp = Stockpile.open(level, c);
                    Access.Destination by = sp.isEmpty() ? null : Jobs.stockpileDestination(level, data, s, c);
                    if (by == null) continue;
                    long have = 0;
                    for (var en : sp.get().view().entries()) if (en.item().is(it)) have += en.count();
                    int n = (int) Math.min(want, have);
                    if (n <= 0) continue;
                    Map<Item, Integer> take = new java.util.LinkedHashMap<>();
                    take.put(it, n);
                    fetches.add(new Fetch(c, by, take));
                    want -= n;
                }
                yield !fetches.isEmpty() && go(Phase.FETCH, fetches.peek().at());
            }
        };
    }

    /** Got there: do what's done there. The ticks used if they stay (at a hand machine), else 0. */
    public double arrive(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        if (target == null) return 0;
        BlockPos house = onShiftAt(level, v);
        switch (phase) {
            case WORK -> {
                Machine m = task == null ? null : machine(level, task.to());
                if (house != null && m != null && m.hand() && m.ready() && ticks > 0) {
                    renew(level, v);
                    dev.concord.sim.Works.Work work = workOf(level, task.to());
                    m.work(ticks * Techs.skill(v.worked(work.id())).multiplier * Productivity.multiplier(v), v.name());
                    data.addWorked(v, work.id(), Math.round(ticks));
                    if (++swings % 20 == 0) hands.gesture();
                    return ticks;
                }
            }
            case TAKE -> {
                Machine m = task == null ? null : machine(level, task.from());
                if (m != null) {
                    int n = Math.min(task.amount(), handsFree(hands));
                    ItemStack out = n > 0 ? m.take(task.item(), n) : ItemStack.EMPTY;
                    if (!out.isEmpty()) {
                        hands.carry(List.of(out));
                        hands.gesture();
                    } else {
                        skip.put(pos(task.from()), level.getGameTime() + SKIP_TICKS / 6);
                    }
                    if (task.kind() == Tasks.Kind.HAUL) task = null; // it leaves by the rules from here
                }
            }
            case FETCH -> {
                Fetch f = fetches.poll();
                if (f != null) pickUp(level, s, hands, f);
                hands.gesture();
            }
            case PUT -> {
                Machine m = task == null ? null : machine(level, task.to());
                if (m != null) {
                    int have = moving == null ? 0 : holding(hands, moving);
                    int in = have <= 0 ? 0 : m.put(new ItemStack(item(moving), have));
                    if (in > 0) {
                        hands.uncarry(item(moving), in);
                        hands.gesture();
                    }
                }
                dropTask(v);
            }
            case HAUL -> deliver(level, data, s, hands, at);
        }
        next(level, data, s, v, hands, at);
        return 0;
    }

    /** The work a machine's hand batch trains: its recipe's (milling for a quern). */
    private static dev.concord.sim.Works.Work workOf(ServerLevel level, String machineId) {
        String type = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos(machineId)).getBlock()).getPath();
        return type.equals("quern") ? dev.concord.sim.Works.MILLING : dev.concord.sim.Works.CARRYING;
    }

    public void giveUp(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (target != null) skip.put(target.key(), level.getGameTime() + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        if (phase == Phase.FETCH) fetches.poll();
        if (phase != Phase.HAUL) dropTask(v);
        next(level, data, s, v, hands, at);
    }

    private void next(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!choose(level, data, s, v, hands, at)) {
            target = null;
            rest(level);
        }
    }

    public void stop(VillagerRecord v) {
        target = null;
        dropTask(v);
        fetches.clear();
        Workshops.setStatus(v.id(), "waiting");
    }

    public String describe() {
        return target == null || phase == null ? "workshop work" : "workshop work: " + phase.name().toLowerCase() + " at " + target.key().toShortString();
    }

    /** The haul's next stop, planned from what they hold if none is under way; false once there's nowhere to go. */
    private boolean planned(ServerLevel level, ConcordData data, Settlement s, BlockPos house, Carrier hands, BlockPos at) {
        if (stops.isEmpty()) {
            if (level.getGameTime() < planAfter) return false;
            Logistics.Round round = Logistics.round(level, data, s, house, at, hands.carried(), visited, skipped(level));
            stops.addAll(round.stops());
            if (stops.isEmpty()) {
                if (round.full() && !round.spare().isEmpty()) Logistics.discard(hands, round.spare());
                else planAfter = level.getGameTime() + SKIP_TICKS;
                visited.clear();
                return false;
            }
        }
        return true;
    }

    private void deliver(ServerLevel level, ConcordData data, Settlement s, Carrier hands, BlockPos at) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = hands.carriedCount();
        Logistics.unload(level, hands, stop);
        visited.add(stop.store());
        if (hands.carriedCount() < before) hands.gesture();
        if (stops.isEmpty()) visited.clear();
    }

    /** One stop of a fetch: a stockpile, where to stand by it, and what to take. */
    record Fetch(BlockPos store, Access.Destination at, java.util.Map<net.minecraft.world.item.Item, Integer> take) {
    }

    /** At a fetch's stop: takes what was planned out of the stockpile (a draw for use), as far as it's still there. */
    private static void pickUp(ServerLevel level, dev.concord.data.Settlement s, Carrier hands, Fetch fetch) {
        var sp = Stockpile.open(level, fetch.store());
        if (sp.isEmpty()) return;
        fetch.take().forEach((item, n) -> {
            net.minecraft.world.item.ItemStack out = sp.get().extract(new net.minecraft.world.item.ItemStack(item), n);
            if (out.isEmpty()) return;
            Economy.drew(level.getServer(), s, out, out.getCount(), dev.concord.data.EconomyData.USE);
            hands.carry(List.of(out));
        });
    }
}
