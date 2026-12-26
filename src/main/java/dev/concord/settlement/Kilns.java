package dev.concord.settlement;

import dev.concord.ConcordRegistry;
import dev.concord.block.CharredStackBlock;
import dev.concord.block.KilnBlockEntity;
import dev.concord.block.KilnVentBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.sim.Kiln;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Charcoal kilns in the world (the owner's design, 2026-12-06; the rules are sim/Kiln's, the burn a
 * heat body: KilnBlockEntity): a crown in the roof of a walled chamber, a flue over it, vents low in
 * its walls, logs stacked inside. Lit when it's sealed and has a flue; its collier works the vents to
 * hold the temperature set and seals it when the smoke thins; it cools; done, its logs are charred
 * stacks, which the collier opens and carries off, then stacks logs again where the charge was and
 * lights it. Its marks are the crown and the charge's cells as last lit.
 */
public final class Kilns {
    private Kilns() {
    }

    public static final String CHARCOAL = Clamps.CHARCOAL;
    /** A log as charged (kg) and its water (a share of it): the fuel table's. */
    private static final double LOG_KG = 5, MOISTURE = 0.3;

    public static boolean isKiln(Level level, BlockPos pos) {
        return StructureKinds.at(level, pos) == StructureKinds.KILN;
    }

    /** A settlement's kilns, in a set order. */
    public static List<BlockPos> kilnsOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.KILN);
    }

    /** The kiln a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isKiln(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isKiln(level, p)) return p;
        return null;
    }

    public static Kiln.Setting setting(ServerLevel level, BlockPos crown) {
        return ConcordData.get(level.getServer()).kiln(SettlementService.dimensionId(level), crown);
    }

    /** Sets the temperature its burner holds (°C, kept in the stepper's range). */
    public static void burnAt(ServerLevel level, ConcordData data, BlockPos crown, int c) {
        String dim = SettlementService.dimensionId(level);
        data.setKiln(dim, crown, data.kiln(dim, crown).at(c));
    }

    /** A step of the burn-at from its screen (by someone who may build there, standing near). */
    public static void act(net.minecraft.server.level.ServerPlayer player, dev.concord.network.KilnPayload p) {
        if (!(player.level() instanceof ServerLevel level) || !isKiln(level, p.crown()) || player.distanceToSqr(p.crown().getCenter()) > 16 * 16) return;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(p.crown()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get()) || p.step() == 0 || Math.abs(p.step()) > 4) return;
        burnAt(level, data, p.crown(), setting(level, p.crown()).burnAtC() + p.step() * Kiln.STEP_C);
        dev.concord.block.KilnCrownBlock.sendView(player, level, p.crown(), true);
    }

    /** Its burn (loaded), or null. */
    public static KilnBlockEntity entity(Level level, BlockPos crown) {
        return level.isLoaded(crown) && level.getBlockEntity(crown) instanceof KilnBlockEntity k ? k : null;
    }

    // ---- the chamber as it stands ----

    private static boolean isLog(BlockState st) {
        return st.is(BlockTags.LOGS_THAT_BURN);
    }

    /** What a cell is to a kiln, seen from the chamber cell beside it (side: from that cell to this one). */
    private static Kiln.Cell cell(ServerLevel level, BlockPos at, int side) {
        if (!level.isLoaded(at)) return null;
        BlockState st = level.getBlockState(at);
        if (st.getBlock() instanceof CharredStackBlock) return Kiln.Cell.CHAR;
        if (isLog(st)) return Kiln.Cell.LOG;
        if (st.isAir()) return Kiln.Cell.OPEN;
        if (st.getBlock() instanceof KilnVentBlock) {
            return st.getValue(KilnVentBlock.FACING) == Direction.from3DDataValue(side) ? Kiln.Cell.VENT : Kiln.Cell.WALL;
        }
        if (!st.getFluidState().isEmpty() || !st.isCollisionShapeFullBlock(level, at)) return Kiln.Cell.LEAK;
        if (st.isFlammable(level, at, Direction.from3DDataValue(side).getOpposite())) return Kiln.Cell.LEAK;
        // Its walls and roof are masonry (the owner's rule: a kiln of dirt is a clamp); its floor is whatever ground it stands on.
        if (Direction.from3DDataValue(side) != Direction.DOWN && !st.is(MASONRY)) return Kiln.Cell.LEAK;
        return Kiln.Cell.WALL;
    }

    /** What a kiln's walls and roof can be built of: stone and brick (a block tag, so a pack can add its own). */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> MASONRY = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("concord", "masonry"));

    private static final dev.concord.sim.Timed<Kiln.Scan> SCANS = new dev.concord.sim.Timed<>(40);
    private static final Kiln.Scan NONE = new Kiln.Scan(List.of(), List.of(), List.of(), List.of(), 0, 0, false);

    /** The chamber under the crown, looked at every two seconds at most (or after a block in it or its walls changed). */
    public static Kiln.Scan scan(ServerLevel level, BlockPos crown) {
        return SCANS.get(SettlementService.dimensionId(level), crown.asLong(), level.getGameTime(), was -> {
            Kiln.Scan scan = Kiln.scan((dx, dy, dz, side) -> cell(level, crown.offset(dx, dy, dz), side));
            return scan != null ? scan : was != null ? was : NONE;
        });
    }

    public static void forget(Level level, BlockPos crown) {
        SCANS.forget(SettlementService.dimensionId(level), crown.asLong());
    }

    /** A block changed: any kiln near enough to have it in its chamber or walls looks again. */
    public static void touched(Level level, BlockPos pos) {
        int r = Kiln.REACH + 1;
        SCANS.forgetIf(SettlementService.dimensionId(level), p -> {
            BlockPos c = BlockPos.of(p);
            return Math.abs(c.getX() - pos.getX()) <= r && Math.abs(c.getZ() - pos.getZ()) <= r
                    && pos.getY() <= c.getY() && pos.getY() >= c.getY() - Kiln.DEEP - 1;
        });
    }

    /** The charge's cells as marked when it was last lit (the crown's own box left out). */
    public static List<BlockPos> charge(ServerLevel level, ConcordData data, BlockPos crown) {
        List<BlockPos> out = new ArrayList<>();
        List<Box> marks = data.marks(SettlementService.dimensionId(level), crown);
        if (marks == null) return out;
        for (Box b : marks) {
            BlockPos p = new BlockPos(b.minX(), b.minY(), b.minZ());
            if (!p.equals(crown)) out.add(p);
        }
        return out;
    }

    /** The chamber's charred stacks, the top first. */
    public static List<BlockPos> charred(ServerLevel level, BlockPos crown) {
        List<BlockPos> out = new ArrayList<>();
        for (int[] o : scan(level, crown).chars()) out.add(crown.offset(o[0], o[1], o[2]));
        out.sort(Comparator.comparingInt((BlockPos p) -> -p.getY()).thenComparingDouble(p -> p.distSqr(crown)));
        return out;
    }

    /** The charge's cells with nothing in them now, lowest first. */
    public static List<BlockPos> missing(ServerLevel level, ConcordData data, BlockPos crown) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : charge(level, data, crown)) {
            if (!level.isLoaded(p)) continue;
            if (level.getBlockState(p).isAir()) out.add(p);
        }
        out.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).thenComparingDouble(p -> p.distSqr(crown)));
        return out;
    }

    // ---- what it's doing ----

    /**
     * Where a kiln is, as the last part of a lang key: drying, charring, cooling; or, not lit, to_open
     * (charred stacks in it), restacking (cells of its charge empty), too_big, open (a leak),
     * no_charge, no_flue, out (opened while it burnt), ready.
     */
    public static String state(ServerLevel level, ConcordData data, BlockPos crown) {
        KilnBlockEntity k = entity(level, crown);
        if (k == null) return "no_charge";
        Kiln.Burn b = k.burn();
        if (b.phase == Kiln.Phase.BURNING) return b.drying() ? "drying" : "charring";
        if (b.phase == Kiln.Phase.SEALED) return "cooling";
        Kiln.Scan s = scan(level, crown);
        if (!s.chars().isEmpty()) return "to_open";
        if (!missing(level, data, crown).isEmpty()) return "restacking";
        if (s.tooBig()) return "too_big";
        if (s.logs().isEmpty()) return "no_charge";
        if (!s.sealed()) return "open";
        if (!k.flued()) return "no_flue";
        if (!k.outlet()) return "capped";
        return b.phase == Kiln.Phase.OUT ? "out" : "ready";
    }

    /** The smoke it gives: none, white (drying), yellow (carbonising), blue (all but done). */
    public static String smoke(Kiln.Burn b) {
        if (b.phase != Kiln.Phase.BURNING) return "none";
        if (b.drying()) return "white";
        return b.wood > 0.15 * b.wood0 ? "yellow" : "blue";
    }

    /** Lights a kiln: why it can't be (a state above), or null once it's lit. */
    public static String light(ServerLevel level, ConcordData data, BlockPos crown) {
        KilnBlockEntity k = entity(level, crown);
        if (k == null || !isKiln(level, crown)) return "no_charge";
        forget(level, crown);
        String st = state(level, data, crown);
        if (!st.equals("ready") && !st.equals("out")) return st.equals("drying") || st.equals("charring") || st.equals("cooling") ? "lit" : st;
        Kiln.Scan scan = scan(level, crown);
        List<BlockPos> cells = new ArrayList<>();
        for (int[] o : scan.logs()) cells.add(crown.offset(o[0], o[1], o[2]));
        Charge.mark(level, data, crown, cells);
        String dim = SettlementService.dimensionId(level);
        data.setKiln(dim, crown, data.kiln(dim, crown).with(Charge.kinds(level, cells)));
        k.burn().light(scan.logs().size(), LOG_KG, MOISTURE);
        k.setChanged();
        return null;
    }

    /**
     * From a settlement's pass: a gap in a lit kiln's walls lets it out (opened while it burns) or,
     * sealed, lets the air at its hot charcoal; done, its logs turn to charred stacks, its charcoal
     * spread over them.
     */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos crown : kilnsOf(level, data, s)) {
            KilnBlockEntity k = entity(level, crown);
            if (k == null) continue;
            Kiln.Burn b = k.burn();
            if ((b.phase == Kiln.Phase.BURNING || b.phase == Kiln.Phase.SEALED) && !scan(level, crown).sealed()) {
                b.opened(k.temperature());
                k.setChanged();
            }
            if (b.phase == Kiln.Phase.DONE) char_(level, crown, k);
            else if (k.owed() > 0 && scan(level, crown).chars().isEmpty()) k.owed(0); // its stacks broken by hand
        }
    }

    /** Its logs turn to charred stacks, and the kiln owes what the burn gave: opened, the stacks share it out. */
    private static void char_(ServerLevel level, BlockPos crown, KilnBlockEntity k) {
        List<BlockPos> logs = new ArrayList<>();
        for (int[] o : scan(level, crown).logs()) logs.add(crown.offset(o[0], o[1], o[2]));
        int items = k.burn().items();
        // Its stacks drop nothing of themselves: what each gives is its share of what the kiln owes.
        BlockState stack = ConcordRegistry.CHARRED_STACK.get().defaultBlockState().setValue(CharredStackBlock.YIELDS, false);
        for (BlockPos p : logs) level.setBlock(p, stack, Block.UPDATE_ALL);
        k.burn().emptied();
        k.owed(logs.isEmpty() ? 0 : items);
        forget(level, crown);
    }

    /** A collier tended it for ticks: they're working its vents for a while longer. */
    public static void watch(ServerLevel level, BlockPos crown, double ticks) {
        KilnBlockEntity k = entity(level, crown);
        if (k != null) k.tend((long) Math.ceil(ticks) + 40);
    }

    /** The share of what a kiln owes one of its stacks gives, opened now (the last takes what's left); the kiln owes that much less. */
    /** What the next stack drawn would give (before any is lost drawing it hot). */
    public static int nextShare(ServerLevel level, BlockPos crown) {
        KilnBlockEntity k = level.getBlockEntity(crown) instanceof KilnBlockEntity e ? e : null;
        if (k == null) return 0;
        int stacks = charred(level, crown).size(), owed = k.owed();
        return stacks <= 1 ? owed : (int) Math.round(owed / (double) stacks);
    }

    private static int share(ServerLevel level, BlockPos crown, KilnBlockEntity k) {
        int stacks = charred(level, crown).size(), owed = k.owed();
        int give = stacks <= 1 ? owed : (int) Math.round(owed / (double) stacks);
        k.owed(owed - give);
        return give;
    }

    /** The kiln whose charred stack is at a place, if it still owes charcoal (loaded), or null. */
    public static BlockPos owner(ServerLevel level, BlockPos stack) {
        for (BlockPos c : dev.concord.heat.Heat.bodies(level)) {
            int dy = stack.getY() - c.getY();
            if (Math.abs(stack.getX() - c.getX()) > Kiln.REACH || Math.abs(stack.getZ() - c.getZ()) > Kiln.REACH || dy >= 0 || dy < -Kiln.DEEP) continue;
            KilnBlockEntity k = entity(level, c);
            if (k == null || k.owed() <= 0) continue;
            for (int[] o : scan(level, c).chars()) if (c.offset(o[0], o[1], o[2]).equals(stack)) return c;
        }
        return null;
    }

    /** A kiln's charred stack broken by hand: its share of the charcoal, dropped where it was. */
    public static void brokenByHand(ServerLevel level, BlockPos stack) {
        BlockPos crown = owner(level, stack);
        KilnBlockEntity k = crown == null ? null : entity(level, crown);
        if (k == null) return;
        int give = share(level, crown, k);
        forget(level, crown);
        for (int left = give; left > 0; left -= 64) Block.popResource(level, stack, new ItemStack(Items.CHARCOAL, Math.min(64, left)));
    }

    /** Opens one charred stack: its share of the charcoal the kiln owes, counted as made. Null if it's gone. */
    public static List<ItemStack> open(ServerLevel level, Settlement s, BlockPos crown, BlockPos at, double ticks) {
        BlockState st = level.getBlockState(at);
        if (!(st.getBlock() instanceof CharredStackBlock)) return null;
        KilnBlockEntity k = entity(level, crown);
        int give = k == null ? 0 : share(level, crown, k);
        level.removeBlock(at, false);
        forget(level, crown);
        Economy.used(level.getServer(), s, crown, Economy.LOG, 1);
        if (give <= 0) return List.of();
        Economy.made(level.getServer(), s, crown, CHARCOAL, give, ticks);
        List<ItemStack> out = new ArrayList<>();
        for (int left = give; left > 0; left -= 64) out.add(new ItemStack(Items.CHARCOAL, Math.min(64, left)));
        return out;
    }

    /** The logs a kiln was last lit with that its stockpiles have now, item id to count. */
    public static Map<String, Long> logs(ServerLevel level, ConcordData data, Settlement s, BlockPos crown) {
        return Charge.stocked(level, data, s, crown, setting(level, crown).kinds());
    }

    /** Stacks a log from the stockpiles into an empty cell of the charge: false if there's none to be had. */
    public static boolean stack(ServerLevel level, ConcordData data, Settlement s, BlockPos crown, BlockPos at) {
        if (!level.getBlockState(at).isAir()) return false;
        for (String kind : setting(level, crown).kinds()) {
            Item item = Planting.item(kind);
            if (!(item instanceof net.minecraft.world.item.BlockItem bi)) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, crown, kind)) {
                ItemStack taken = sp.extract(new ItemStack(item), 1);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                level.setBlock(at, bi.getBlock().defaultBlockState(), Block.UPDATE_ALL);
                forget(level, crown);
                return true;
            }
        }
        return false;
    }

    /** How near a collier comes to the crown: anywhere round the kiln, down to its floor. */
    public static final double REACH = Kiln.REACH + Kiln.DEEP + 2.5;

    /** Where a collier stands to work it: round the kiln, nearest first. */
    public static Access.Destination destination(ServerLevel level, BlockPos crown) {
        List<BlockPos> spots = new ArrayList<>();
        int r = Kiln.REACH + 2;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -Kiln.DEEP - 1; dy <= 1; dy++) {
                    if (Math.abs(dx) <= Kiln.REACH && Math.abs(dz) <= Kiln.REACH && dy < 0 && dy >= -Kiln.DEEP) continue; // not in the chamber
                    BlockPos c = crown.offset(dx, dy, dz);
                    if (Access.standable(level, c)) spots.add(c);
                }
            }
        }
        spots.sort(Comparator.comparingDouble(c -> c.distSqr(crown)));
        if (spots.size() > 48) spots = new ArrayList<>(spots.subList(0, 48));
        return spots.isEmpty() ? null : new Access.Destination(crown.immutable(), List.of(crown.immutable()), List.copyOf(spots));
    }

    /** What it gives: charcoal, and anything it has rules for. */
    public static List<String> goods(ServerLevel level, ConcordData data, BlockPos crown) {
        return Charge.goods(level, data, crown, CHARCOAL);
    }

    /** What it draws: the logs it was last lit with (none until it was first lit). */
    public static List<String> imports(ServerLevel level, ConcordData data, BlockPos crown) {
        return setting(level, crown).kinds();
    }

    public static Optional<String> problem(ServerLevel level, ConcordData data, BlockPos crown) {
        String st = state(level, data, crown);
        return st.equals("open") || st.equals("no_charge") || st.equals("no_flue") || st.equals("capped") || st.equals("too_big") ? Optional.of(st) : Optional.empty();
    }

    // ---- its people and its screen ----

    public static String status(ServerLevel level, VillagerRecord v, BlockPos crown) {
        if (!crown.equals(Shifts.workingAt(level, v))) return "concord.collier.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.collier." + (s == null ? "waiting" : s);
    }

    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos crown) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        return new dev.concord.network.StaffView.Worker(v.name(),
                Techs.skill(v.worked(Professions.COLLIER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, crown), new dev.concord.network.FarmViewPayload.Hands(dev.concord.ConcordConfig.FARM_CARRY.get(), held));
    }

    public static dev.concord.network.KilnViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos crown) {
        KilnBlockEntity k = entity(level, crown);
        Kiln.Burn b = k == null ? new Kiln.Burn() : k.burn();
        Kiln.Scan scan = scan(level, crown);
        int setC = setting(level, crown).burnAtC();
        double t = k == null ? Double.NaN : k.temperature();
        boolean lit = b.phase == Kiln.Phase.BURNING || b.phase == Kiln.Phase.SEALED || b.phase == Kiln.Phase.OUT;
        int logs = lit ? (int) Math.round(b.wood0 / (LOG_KG * (1 - MOISTURE))) : scan.logs().size();
        double waterLeft = b.water0 > 0 ? b.water / b.water0 : 1;
        int expect = lit ? b.expect(setC + 273.15) : (int) Math.floor(scan.logs().size() * LOG_KG * (1 - MOISTURE) * Kiln.yield(setC + 273.15) / Kiln.CHARCOAL_KG);
        List<BlockPos> leaks = new ArrayList<>();
        for (int[] o : scan.leaks()) leaks.add(crown.offset(o[0], o[1], o[2]));
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(crown)) workers.add(worker(level, v, crown));
        float[][] h = k == null ? new float[4][0] : k.history();
        List<dev.concord.network.HeatReadingPayload.Series> chart = List.of(
                dev.concord.heat.Heat.line("kiln_inside", 0xFFE8742A, "°C", h[0], h[1]),
                dev.concord.heat.Heat.line("kiln_vents", 0xFF7FB0E0, "%", h[0], h[2]));
        return new dev.concord.network.KilnViewPayload(crown, Naming.place(level, crown), new dev.concord.network.KilnViewPayload.Body(
                new dev.concord.network.KilnViewPayload.Burn(state(level, data, crown), smoke(b), (float) b.progress(), (float) (t - 273.15), setC),
                new dev.concord.network.KilnViewPayload.Charge(logs, (float) waterLeft, expect, leaks),
                new dev.concord.network.KilnViewPayload.Air(scan.vents(), (float) b.vents(), k != null && k.outlet(),
                        k == null ? 0 : (float) (k.air() * 1000), k == null || !k.outlet() ? Float.NaN : (float) k.draught()),
                new dev.concord.network.StaffView.Staff(workers, 1)), Logistics.sharing(level, data, s, crown), chart);
    }

    /** What a kiln takes in and gives out (settlement/Freight): short of the first of its logs by the places still empty. */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Kilns.imports(level, data, at);
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Kilns.goods(level, data, at);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            java.util.List<String> in = Kilns.imports(level, data, at);
            return in.isEmpty() ? java.util.Map.of() : java.util.Map.of(in.get(0), (double) missing(level, data, at).size());
        }
    };

    /** A kiln's charge, as a collier works it (settlement/Charge). */
    public static final Charge CHARGE = new Charge() {
        @Override
        public java.util.List<net.minecraft.core.BlockPos> ready(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return charred(level, at);
        }

        @Override
        public int nextShare(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
            return Kilns.nextShare(level, at);
        }

        @Override
        public java.util.List<net.minecraft.world.item.ItemStack> take(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at, net.minecraft.core.BlockPos cell, double ticks) {
            return open(level, s, at, cell, ticks);
        }

        @Override
        public java.util.List<net.minecraft.core.BlockPos> missing(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Kilns.missing(level, data, at);
        }

        @Override
        public boolean put(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at, net.minecraft.core.BlockPos cell) {
            return stack(level, data, s, at, cell);
        }

        @Override
        public String light(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            return Kilns.light(level, data, at);
        }

        @Override
        public Access.Destination destination(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
            return Kilns.destination(level, at);
        }

        @Override
        public boolean burning(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            KilnBlockEntity k = entity(level, at);
            return k != null && k.burn().phase == Kiln.Phase.BURNING;
        }

        @Override
        public void watch(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, double ticks) {
            Kilns.watch(level, at, ticks);
        }

        @Override
        public double reach() {
            return REACH;
        }

        @Override
        public String taking() {
            return "opening_kiln";
        }

        @Override
        public String watching() {
            return "tending";
        }
    };
}
