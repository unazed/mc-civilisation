package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.sim.Works;
import dev.concord.sim.process.Flow;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A workshop worker's part of the work (WorkPlan has the rest): take the most pressing task on the
 * workshop's board (Tasks) and do it. WORK: stand at a hand machine and turn it while it has a batch
 * to work (training that work's skill). MOVE: take an output out of one machine and put it into
 * another. FETCH: walk the stockpiles the workshop draws from (several in one trip) and put what was
 * fetched into the machine. HAUL: take an output out and carry it by the workshop's rules. WATER: a
 * pail drawn at one of the workshop's tanks and poured into a machine nothing plumbs. Where to
 * stand at a machine is Workshops#stand. A task's claims keep others off it while it's under way. A
 * haul's end isn't followed by a breather: outputs come off the machines all shift.
 */
public final class WorkshopWork extends WorkPlan {
    /** What a task has them doing at its target: turning a machine, taking from one, at a stockpile or tank, putting into one, stocking the workshop's own store. */
    private enum Stage { WORK, TAKE, FETCH, PUT, STOCK }

    /** A task under way goes on; what's in hand otherwise leaves by the workshop's rules; then the board's most pressing task. */
    private final List<Duty> duties = List.of(
            duty(t -> said(), this::carryOn, this::doTask),
            HAUL,
            stopIf(t -> t.carrying() ? QUIETLY : null),
            duty(t -> said(), t -> stockUp(t, true), this::doTask),
            duty(t -> said(), this::fromBoard, this::doTask),
            duty(t -> said(), t -> stockUp(t, false), this::doTask));

    /** The least worth a walk to bring to the workshop's own store. */
    private static final int WORTH = 8;

    private Stage stage;
    private Tasks.Task task;
    /** The item a task moves: its item, or for fuel the fuel fetched. */
    private String moving;
    private BlockPos shop;
    private final ArrayDeque<Fetch> fetches = new ArrayDeque<>();
    private int swings;
    /** The workshop's own store materials are being brought to, or null. */
    private BlockPos stocking;
    /** A water task's tank, and the water in the pail: as warm as the tank's, carrying what it did. */
    private BlockPos tank;
    private dev.concord.sim.flows.Parcel pail = dev.concord.sim.flows.Parcel.none("water");

    @Override
    public Professions.Profession profession() {
        return Professions.WORKSHOP;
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

    private static Machine machine(ServerLevel level, String id) {
        if (id == null) return null;
        return Machine.at(level, pos(id)) instanceof Machine m ? m : null;
    }

    private static BlockPos pos(String id) {
        return BlockPos.of(Long.parseLong(id));
    }

    /** Keeps the task's claims while it's under way. */
    @Override
    public void keep(ServerLevel level, VillagerRecord v) {
        if (task != null && shop != null) Workshops.claim(level, shop, v.id(), Tasks.claims(task));
        else if (stocking != null && shop != null) Workshops.claim(level, shop, v.id(), List.of("stock|" + moving));
    }

    @Override
    protected boolean restsAfterHaul() {
        return false;
    }

    /** The task is let go: its claims, and a fetch's stops still to make. */
    @Override
    protected void drop(VillagerRecord v) {
        if (shop != null) Workshops.release(shop, v.id());
        task = null;
        stocking = null;
        fetches.clear();
        tank = null;
        pail = dev.concord.sim.flows.Parcel.none("water"); // a pail set down is spilt
    }

    @Override
    protected void gaveUp(ServerLevel level, VillagerRecord v) {
        if (!hauling()) drop(v);
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    private String said() {
        return stage == Stage.WORK ? "working" : stage == Stage.FETCH ? "fetching" : "carrying";
    }

    /** The fresh water in the workshop's tanks (L). */
    private static double tankWater(ServerLevel level, BlockPos house) {
        return dev.concord.liquid.LiquidStores.freshIn(level, Workshops.tanks(level, house), dev.concord.sim.Thirst.FRESH);
    }

    private Access.Destination at(Stage to, Access.Destination where) {
        if (where != null) stage = to;
        return where;
    }

    @Override
    protected void begin(Turn t) {
        shop = t.here();
    }

    /** A task under way goes on: the fetch's next stop, or what's in hand into its machine. Else it's let go. */
    private Access.Destination carryOn(Turn t) {
        Access.Destination on = null;
        if (task != null) {
            if (!fetches.isEmpty()) on = at(Stage.FETCH, fetches.peek().at());
            else if (task.kind() == Tasks.Kind.WATER && !pail.empty()) on = at(Stage.PUT, Workshops.stand(t.level(), shop, pos(task.to())));
            else if ((task.kind() == Tasks.Kind.FETCH || task.kind() == Tasks.Kind.MOVE) && moving != null && holding(t.hands(), moving) > 0) {
                on = at(Stage.PUT, Workshops.stand(t.level(), shop, pos(task.to())));
            }
        }
        if (stocking != null) {
            if (!fetches.isEmpty()) on = at(Stage.FETCH, fetches.peek().at());
            else if (holding(t.hands(), moving) > 0) on = at(Stage.STOCK, Stores.by(t.level(), stocking));
        }
        if (on == null) drop(t.v());
        return on;
    }

    /** The board: the most pressing task nobody else holds. */
    private Access.Destination fromBoard(Turn t) {
        ServerLevel level = t.level();
        ConcordData data = t.data();
        Settlement s = t.s();
        VillagerRecord v = t.v();
        BlockPos house = t.here();
        Workshops.Plan plan = Workshops.plan(level, house);
        List<Tasks.Machine> ms = new ArrayList<>();
        Set<String> others = Workshops.claimedByOthers(level, house, v.id());
        Set<BlockPos> skipped = skipped(level);
        boolean thirsty = false;
        List<Flow.Edge> edges = edges(level, data, house, plan.flow());
        // A grouped import (fuel, crushables) is fetched as its first allowed member there is for the machines it's for.
        Map<String, String> fetch = new HashMap<>();
        for (var e : edges) {
            if (!Groups.isGroup(e.item()) || !e.from().startsWith("in:")) continue;
            boolean piles = Workshops.imported(plan.flow(), e.item(), e.to());
            fetch.computeIfAbsent(e.to() + ">" + e.item(), k -> Groups.pick(level, data, house, e.item(),
                    m -> Workshops.fetchable(level, data, s, house, m, e.to(), piles) > 0));
        }
        for (int i = 0; i < plan.machines().size(); i++) {
            BlockPos p = plan.machines().get(i);
            if (skipped.contains(p) || !(Machine.at(level, p) instanceof Machine m)) continue;
            // Nowhere to stand by it: nothing can be brought to it or taken (the workshop screen says so).
            if (Workshops.stand(level, house, p) == null) continue;
            String mid = String.valueOf(p.asLong());
            Map<String, Integer> room = new HashMap<>();
            for (var e : edges) {
                if (!e.to().equals(plan.flow().machineGroups().get(i))) continue;
                String item = Groups.isGroup(e.item()) ? fetch.get(e.to() + ">" + e.item()) : e.item();
                // Enough of what it makes: nothing more is brought to it.
                room.put(e.item(), item == null || plan.held(i) ? 0 : m.room(item));
            }
            double thirst = m.thirst();
            thirsty |= thirst > 0;
            ms.add(new Tasks.Machine(mid, plan.flow().machineGroups().get(i), m.holds(), room, m.size(), m.hand(), m.ready() && !plan.held(i),
                    others.contains("work|" + mid), thirst, thirst + 1e-9,
                    Workshops.left(level, p, m, plan.flow(), plan.flow().machineGroups().get(i))));
        }
        Map<String, Long> stores = new HashMap<>();
        for (var e : edges) {
            String key = e.to() + ">" + e.item();
            if (!e.from().startsWith("in:") || stores.containsKey(key)) continue;
            String item = Groups.isGroup(e.item()) ? fetch.get(key) : e.item();
            stores.put(key, item == null ? 0 : Workshops.fetchable(level, data, s, house, item, e.to(), Workshops.imported(plan.flow(), e.item(), e.to())));
        }
        List<Tasks.Task> board = Tasks.board(ms, edges, stores, Workshops.carryLimit(), others,
                thirsty ? tankWater(level, house) : 0, dev.concord.block.FluidSlot.PAIL);
        for (Tasks.Task job : board) {
            moving = Groups.isGroup(job.item()) ? fetch.get(groupOf(plan, job.to()) + ">" + job.item()) : job.item();
            Access.Destination to = moving == null ? null : start(level, data, s, house, t.hands(), job);
            if (to != null) {
                task = job;
                Workshops.claim(level, house, v.id(), Tasks.claims(job));
                return to;
            }
        }
        return null;
    }

    /** The flow group a machine (its id) is in, or null. */
    private static String groupOf(Workshops.Plan plan, String machine) {
        int i = machine == null ? -1 : plan.machines().indexOf(pos(machine));
        return i < 0 ? null : plan.flow().machineGroups().get(i);
    }

    /**
     * The flow's lines, and one in from the workshop's own stores for each input a machine may have from
     * there: one linked to it, or one with nothing linked out of it, whose things are any machine's.
     */
    private static List<Flow.Edge> edges(ServerLevel level, ConcordData data, BlockPos house, Flow.Result flow) {
        List<Flow.Edge> out = new ArrayList<>(flow.edges());
        // What's neither exported nor linked to a store with room stays where it's made.
        out.removeIf(e -> e.to().startsWith("out:") && WorkshopStores.outlet(level, data, house, e.from(), e.item(), 1) <= 0);
        // One a machine here takes too, but that's exported or put in a store as well: what the machine has no room for.
        for (Flow.Group g : flow.groups()) {
            if (g.recipe() == null) continue;
            for (var made : g.recipe().outputs()) {
                if (flow.edges().stream().anyMatch(e -> e.from().equals(g.id()) && e.item().equals(made.item()) && e.to().startsWith("out:"))) continue;
                if (WorkshopStores.outlet(level, data, house, g.id(), made.item(), 1) > 0) out.add(new Flow.Edge(g.id(), "out:" + made.item(), made.item(), 0, Flow.State.OK));
            }
        }
        if (Stores.out(level, data, house).isEmpty()) return out;
        for (Flow.Group g : flow.groups()) {
            if (g.recipe() == null) continue;
            for (var in : g.recipe().inputs()) {
                if (Workshops.imported(flow, in.item(), g.id())) continue;
                if (WorkshopStores.feeds(level, data, house, in.item(), g.id())) out.add(new Flow.Edge("in:" + in.item(), g.id(), in.item(), 0, Flow.State.OK));
            }
        }
        return out;
    }

    /**
     * With nothing on the board, and a store of the workshop's own: a load of the material it's lowest
     * on (under half a load) brought to it, and never over half of what the stockpiles have, since
     * what's in it is nobody else's to use. linked: only what the chief linked to a store, before anything
     * on the board, once those stores are under a quarter of a load (a busy workshop never has nothing on it).
     */
    private Access.Destination stockUp(Turn t, boolean linked) {
        ServerLevel level = t.level();
        BlockPos house = t.here();
        List<BlockPos> stores = Stores.out(level, t.data(), house);
        if (stores.isEmpty()) return null;
        Workshops.Plan plan = Workshops.plan(level, house);
        Set<String> others = Workshops.claimedByOthers(level, house, t.v().id());
        List<String> asked = WorkshopStores.imports(level, t.data(), house);
        if (linked && asked.isEmpty()) return null;
        Map<String, Long> all = Stores.contents(level, t.data(), house), have = new HashMap<>();
        int load = Workshops.carryLimit();
        List<String> named = new ArrayList<>(), wants = new ArrayList<>();
        if (!linked) for (var e : plan.flow().edges()) if (e.from().startsWith("in:") && !plan.enough().contains(e.to())) named.add(e.item());
        named.addAll(asked);
        for (String name : named) {
            String item = Groups.isGroup(name) ? Workshops.toStock(level, t.data(), t.s(), house, name) : name;
            if (item == null || wants.contains(item) || others.contains("stock|" + item)) continue;
            have.put(item, linked ? WorkshopStores.asked(level, t.data(), house, item) : all.getOrDefault(item, 0L));
            if (have.get(item) >= load / (linked ? 4 : 2)) continue;
            wants.add(item);
        }
        wants.sort(java.util.Comparator.comparingLong(i -> have.getOrDefault(i, 0L)));
        for (String item : wants) {
            int want = (int) Math.min(Math.min(load - have.getOrDefault(item, 0L), handsFree(t.hands())),
                    Workshops.piled(level, t.data(), t.s(), house, item) / 2);
            for (BlockPos store : keeping(level, t.data(), house, item)) {
                int n = skipped(level, store) || want < WORTH ? 0 : Math.min(want, Stores.room(level, store, new ItemStack(item(item), want)));
                if (n < WORTH || Stores.by(level, store) == null) continue;
                fetches.clear();
                fromStockpiles(level, t.data(), t.s(), house, item, n);
                if (fetches.isEmpty()) continue;
                moving = item;
                stocking = store;
                Workshops.claim(level, house, t.v().id(), List.of("stock|" + item));
                return at(Stage.FETCH, fetches.peek().at());
            }
        }
        return null;
    }

    /**
     * On a walk to a stockpile for so many anyway: how many more to bring in hands with that much room,
     * for the workshop's own store (what the machine doesn't take is put there, as anything in hand is).
     * By the same measure as {@link #stockUp}.
     */
    private int spare(ServerLevel level, ConcordData data, Settlement s, BlockPos house, String item, int wanted, int free) {
        long held = Stores.contents(level, data, house).getOrDefault(item, 0L);
        int n = (int) Math.min(Math.min(free, Workshops.carryLimit() - held), Workshops.piled(level, data, s, house, item) / 2 - wanted);
        if (n < WORTH) return 0;
        for (BlockPos store : keeping(level, data, house, item)) {
            if (!skipped(level, store) && Stores.room(level, store, new ItemStack(item(item), n)) >= n) return n;
        }
        return 0;
    }

    /** The workshop's stores a material can be brought to and stay in. */
    private static List<BlockPos> keeping(ServerLevel level, ConcordData data, BlockPos house, String item) {
        return WorkshopStores.into(level, data, house, item).stream().filter(p -> WorkshopStores.keeps(level, data, house, p, item)).toList();
    }

    /** Adds stops at the stockpiles the workshop draws an item from, for so many of it. */
    private void fromStockpiles(ServerLevel level, ConcordData data, Settlement s, BlockPos house, String item, int want) {
        Item it = item(item);
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, house, item)) {
            if (want <= 0) break;
            var sp = Stockpile.open(level, c);
            Access.Destination by = sp.isEmpty() ? null : Jobs.stockpileDestination(level, data, s, c);
            if (by == null) continue;
            long have = 0;
            for (var en : sp.get().view().entries()) if (en.item().is(it)) have += en.count();
            int n = (int) Math.min(want, have);
            if (n <= 0) continue;
            fetches.add(new Fetch(c, by, Map.of(it, n), false));
            want -= n;
        }
    }

    /** Where a task from the board begins, or null: it can't be begun. */
    private Access.Destination start(ServerLevel level, ConcordData data, Settlement s, BlockPos house, Carrier hands, Tasks.Task t) {
        return switch (t.kind()) {
            case WORK -> at(Stage.WORK, Workshops.stand(level, house, pos(t.to())));
            case WATER -> {
                // The first of the workshop's tanks with fresh water in it that can be stood by.
                tank = null;
                Access.Destination by = null;
                for (BlockPos p : Workshops.tanks(level, house)) {
                    if (dev.concord.liquid.LiquidStores.freshIn(level, List.of(p), dev.concord.sim.Thirst.FRESH) < 1) continue;
                    by = Workshops.stand(level, house, p);
                    if (by != null) {
                        tank = p;
                        break;
                    }
                }
                yield tank == null ? null : at(Stage.FETCH, by);
            }
            case MOVE, HAUL -> at(Stage.TAKE, Workshops.stand(level, house, pos(t.from())));
            case FETCH -> {
                fetches.clear();
                int want = Math.min(t.amount(), handsFree(hands));
                Item it = item(moving);
                // The workshop's own store first: it's a step away.
                Workshops.Plan plan = Workshops.plan(level, house);
                String group = groupOf(plan, t.to());
                for (BlockPos c : group == null ? List.<BlockPos>of() : WorkshopStores.outOf(level, data, house, moving, group)) {
                    int n = want <= 0 || skipped(level, c) ? 0 : Math.min(want, Stores.held(level, c, x -> x.is(it)));
                    Access.Destination by = n <= 0 ? null : Stores.by(level, c);
                    if (by == null) continue;
                    fetches.add(new Fetch(c, by, Map.of(it, n), true));
                    want -= n;
                }
                if (want > 0 && Workshops.imported(plan.flow(), t.item(), group)) fromStockpiles(level, data, s, house, moving, want + spare(level, data, s, house, moving, want, handsFree(hands) - t.amount()));
                yield fetches.isEmpty() ? null : at(Stage.FETCH, fetches.peek().at());
            }
        };
    }

    /** At a task's target: what its stage does there. */
    private double doTask(Turn t, double ticks) {
        ServerLevel level = t.level();
        ConcordData data = t.data();
        Settlement s = t.s();
        VillagerRecord v = t.v();
        Carrier hands = t.hands();
        switch (stage) {
            case WORK -> {
                Machine m = task == null ? null : machine(level, task.to());
                if (t.here() != null && m != null && m.hand() && m.ready() && ticks > 0) {
                    keep(level, v);
                    Works.Work work = workOf(level, task.to());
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
                    if (task.kind() == Tasks.Kind.HAUL && n > 0) {
                        // For a store linked to it, no more than fits; what's left from an older recipe always goes.
                        Workshops.Plan plan = Workshops.plan(level, shop);
                        String group = groupOf(plan, task.from());
                        if (group != null && !Workshops.left(level, pos(task.from()), m, plan.flow(), group).contains(task.item())) {
                            n = WorkshopStores.outlet(level, data, shop, group, task.item(), n);
                        }
                    }
                    ItemStack out = n > 0 ? m.take(task.item(), n) : ItemStack.EMPTY;
                    if (!out.isEmpty()) {
                        hands.carry(List.of(out));
                        hands.gesture();
                    } else {
                        skip(level, pos(task.from()), SKIP_TICKS / 6);
                    }
                    if (task.kind() == Tasks.Kind.HAUL) task = null; // it leaves by the rules from here
                }
            }
            case FETCH -> {
                if (task != null && task.kind() == Tasks.Kind.WATER) {
                    pail = tank == null ? dev.concord.sim.flows.Parcel.none("water")
                            : dev.concord.liquid.LiquidStores.drawFresh(level, List.of(tank), dev.concord.sim.Thirst.FRESH, task.amount());
                    hands.gesture();
                    if (pail.empty()) drop(v);
                    return NEXT;
                }
                Fetch f = fetches.poll();
                if (f != null) pickUp(level, s, hands, f);
                hands.gesture();
            }
            case PUT -> {
                Machine m = task == null ? null : machine(level, task.to());
                if (m != null && task.kind() == Tasks.Kind.WATER) {
                    m.pour(pail);
                    hands.gesture();
                } else if (m != null) {
                    int have = moving == null ? 0 : holding(hands, moving);
                    int in = have <= 0 ? 0 : m.put(new ItemStack(item(moving), have));
                    if (in > 0) {
                        hands.uncarry(item(moving), in);
                        hands.gesture();
                    }
                }
                drop(v);
            }
            case STOCK -> {
                for (ItemStack part : hands.uncarry(item(moving), holding(hands, moving))) {
                    ItemStack left = Stores.put(level, stocking, part);
                    if (!left.isEmpty()) hands.carry(List.of(left)); // what it had no room for goes back by the rules
                }
                hands.gesture();
                drop(v);
            }
            default -> {
            }
        }
        return NEXT;
    }

    /** The work a machine's hand batch trains: milling for a quern, baking for a kneading trough, smithing for an anvil or a coining bench, tailoring for a tailor's; one with no work named for it, its own (Works.kept). */
    private static Works.Work workOf(ServerLevel level, String machineId) {
        String type = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos(machineId)).getBlock()).getPath();
        return switch (type) {
            case "quern" -> Works.MILLING;
            case "kneading_trough" -> Works.BAKING;
            case "washing_table" -> Works.WASHING;
            case "smiths_anvil", "coining_bench" -> Works.SMITHING;
            case "tailors_bench" -> Works.TAILORING;
            default -> Works.kept(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos(machineId)).getBlock()).toString());
        };
    }

    /** One stop of a fetch: a stockpile or (own) the workshop's own store, where to stand by it, and what to take. */
    record Fetch(BlockPos store, Access.Destination at, Map<Item, Integer> take, boolean own) {
    }

    /** At a fetch's stop: takes what was planned out of the stockpile (a draw for use), as far as it's still there. */
    private static void pickUp(ServerLevel level, Settlement s, Carrier hands, Fetch fetch) {
        if (fetch.own()) { // it left the settlement's stock when it was brought here
            fetch.take().forEach((item, n) -> hands.carry(Stores.take(level, fetch.store(), n, x -> x.is(item))));
            return;
        }
        var sp = Stockpile.open(level, fetch.store());
        if (sp.isEmpty()) return;
        fetch.take().forEach((item, n) -> {
            ItemStack out = sp.get().extract(new ItemStack(item), n);
            if (out.isEmpty()) return;
            Economy.drew(level.getServer(), s, out, out.getCount(), EconomyData.USE);
            hands.carry(List.of(out));
        });
    }
}
