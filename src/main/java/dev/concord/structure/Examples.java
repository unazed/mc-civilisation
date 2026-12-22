package dev.concord.structure;

import dev.concord.ConcordRegistry;
import dev.concord.data.ConcordData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every shaped structure as an example or two (the owner's ask, 2026-12-11): JEI's Structures pages
 * (compat/jei/StructureCategory), each checked by the game's own rules in a game test (ExampleTests).
 * A new structure with a shape gets one here. Not the formless ones (a farm, a workshop, a house),
 * nor a well, whose depth is the ground's.
 */
public final class Examples {
    private Examples() {
    }

    private static List<Example> all;

    /** All of them, a structure's sizes together, smallest first. */
    public static List<Example> all() {
        if (all == null) all = build();
        return all;
    }

    /** The item a block's set down from (a coal bed: the coal it's laid from), or air for one with none. */
    public static Item item(BlockState state) {
        if (state.is(ConcordRegistry.COAL_BED.get())) return dev.concord.settlement.Planting.item("concord:bituminous_coal");
        return state.getBlock().asItem();
    }

    /** How many of its item a block takes (a full coal bed: sixteen). */
    public static int count(BlockState state) {
        return state.is(ConcordRegistry.COAL_BED.get()) ? state.getValue(dev.concord.block.CoalBedBlock.LAYERS) : 1;
    }

    // ---- building one ----

    /** An example as it's put together: blocks at whatever places suit, moved to its low corner at the end. */
    private static final class B {
        private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        B set(int x, int y, int z, BlockState state) {
            blocks.put(new BlockPos(x, y, z), state);
            return this;
        }

        B set(int x, int y, int z, Block block) {
            return set(x, y, z, block.defaultBlockState());
        }

        B fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) set(x, y, z, state);
            return this;
        }

        /** A box's walls, floor and roof, nothing put inside. */
        B shell(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
                if (x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1) set(x, y, z, state);
            }
            return this;
        }

        B clear(int x, int y, int z) {
            blocks.remove(new BlockPos(x, y, z));
            return this;
        }

        private BlockPos low() {
            int x = Integer.MAX_VALUE, y = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
            for (BlockPos p : blocks.keySet()) {
                x = Math.min(x, p.getX());
                y = Math.min(y, p.getY());
                z = Math.min(z, p.getZ());
            }
            return new BlockPos(x, y, z);
        }

        /** Where a place it was built at ends up, counted from its low corner (asked once it's all set). */
        BlockPos at(int x, int y, int z) {
            return new BlockPos(x, y, z).subtract(low());
        }

        Example done(String id, String size, Block icon, Example.Check check) {
            BlockPos low = low();
            Map<BlockPos, BlockState> moved = new LinkedHashMap<>();
            blocks.forEach((p, s) -> moved.put(p.subtract(low), s));
            return new Example(id, size, icon.asItem(), java.util.Collections.unmodifiableMap(moved), check);
        }
    }

    private static BlockState of(net.neoforged.neoforge.registries.DeferredBlock<? extends Block> block) {
        return block.get().defaultBlockState();
    }

    private static BlockState flue(Direction... open) {
        BlockState s = of(ConcordRegistry.FLUE_MEDIUM);
        for (Direction d : open) s = s.setValue(dev.concord.block.FlueBlock.SIDES.get(d), true);
        return s;
    }

    private static BlockState pipe(net.neoforged.neoforge.registries.DeferredBlock<? extends Block> bore, Direction... open) {
        BlockState s = of(bore);
        for (Direction d : open) s = s.setValue(dev.concord.block.PipeBlock.SIDES.get(d), true);
        return s;
    }

    private static BlockState pipe(Direction... open) {
        return pipe(ConcordRegistry.PIPE_MEDIUM, open);
    }

    /** A chimney: flues straight up from a place, so many, the top open. */
    private static void chimney(B b, int x, int y, int z, int tall) {
        for (int i = 0; i < tall; i++) b.set(x, y + i, z, flue(Direction.DOWN, Direction.UP));
    }

    private static ConcordData data(ServerLevel level) {
        return ConcordData.get(level.getServer());
    }

    // ---- the structures ----

    private static List<Example> build() {
        List<Example> out = new ArrayList<>();
        out.add(pen());
        out.add(clamp());
        out.add(kiln(3, 2));
        out.add(kiln(5, 3));
        out.add(furnace());
        out.add(beehive(3));
        out.add(beehive(5));
        out.add(byProductOven());
        out.add(cokeWorks());
        out.add(condenser(1, false));
        out.add(condenser(4, false));
        out.add(condenser(1, true));
        out.add(still(false));
        out.add(still(true));
        out.add(boiler(1));
        out.add(boiler(3));
        out.add(engine(1, false));
        out.add(engine(2, false));
        out.add(engine(1, true));
        out.add(waterWheel(1));
        out.add(waterWheel(2));
        out.add(windmill(2));
        out.add(windmill(3));
        out.add(grate());
        out.add(ropeDrive());
        out.add(tank());
        out.add(gasholder());
        return List.copyOf(out);
    }

    /** A pen: grass fenced right round with a gate, its block in the fence facing in. */
    private static Example pen() {
        B b = new B();
        b.fill(0, -1, 0, 6, -1, 6, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int x = 0; x <= 6; x++) for (int z = 0; z <= 6; z++) {
            if (x != 0 && x != 6 && z != 0 && z != 6) continue;
            // Joined to the fence either side, as they'd be placed: the views draw a state as it's given.
            boolean ns = x == 0 || x == 6, ew = z == 0 || z == 6;
            b.set(x, 0, z, Blocks.OAK_FENCE.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.FenceBlock.NORTH, ns && z > 0)
                    .setValue(net.minecraft.world.level.block.FenceBlock.SOUTH, ns && z < 6)
                    .setValue(net.minecraft.world.level.block.FenceBlock.WEST, ew && x > 0)
                    .setValue(net.minecraft.world.level.block.FenceBlock.EAST, ew && x < 6));
        }
        b.set(3, 0, 6, Blocks.OAK_FENCE_GATE);
        b.set(0, 0, 3, of(ConcordRegistry.PEN).setValue(dev.concord.block.PenBlock.FACING, Direction.EAST));
        BlockPos pen = b.at(0, 0, 3);
        return b.done("pen", "5 × 5", ConcordRegistry.PEN.get(), (level, c) -> {
            BlockPos at = c.offset(pen);
            dev.concord.settlement.Pens.forget(level, at);
            String st = dev.concord.settlement.Pens.state(level, at);
            return st.equals("pen") ? null : st;
        });
    }

    /** A clamp: logs round the stake on the ground, every face of them covered, the stake's top left open. */
    private static Example clamp() {
        B b = new B();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            int far = Math.max(Math.abs(dx), Math.abs(dz)), near = Math.min(Math.abs(dx), Math.abs(dz));
            if (far == 0) continue;
            if (far == 1) {
                b.set(dx, 0, dz, Blocks.OAK_LOG);
                b.set(dx, 1, dz, Blocks.DIRT);
            } else if (near <= 1) b.set(dx, 0, dz, Blocks.DIRT);
        }
        b.fill(-1, -1, -1, 1, -1, 1, Blocks.DIRT.defaultBlockState()); // the ground it stands on
        b.set(0, 0, 0, of(ConcordRegistry.CLAMP_STAKE));
        BlockPos stake = b.at(0, 0, 0);
        return b.done("clamp", "", ConcordRegistry.CLAMP_STAKE.get(), (level, c) -> {
            BlockPos at = c.offset(stake);
            dev.concord.settlement.Clamps.forget(level, at);
            var scan = dev.concord.settlement.Clamps.scan(level, at);
            return scan.charge().isEmpty() ? "no charge" : scan.sealed() ? null : "open: " + scan.leaks().size() + " leaks";
        });
    }

    /** A kiln: a brick chamber (so wide and deep inside) full of logs, a vent each side at its floor, its crown in the roof under a chimney. */
    private static Example kiln(int wide, int deep) {
        B b = new B();
        int far = wide + 1, top = deep + 1, mid = far / 2;
        b.shell(0, 0, 0, far, top, far, Blocks.BRICKS.defaultBlockState());
        b.fill(1, 1, 1, wide, deep, wide, Blocks.OAK_LOG.defaultBlockState());
        b.set(0, 1, mid, of(ConcordRegistry.KILN_VENT).setValue(dev.concord.block.KilnVentBlock.FACING, Direction.WEST));
        b.set(far, 1, mid, of(ConcordRegistry.KILN_VENT).setValue(dev.concord.block.KilnVentBlock.FACING, Direction.EAST));
        b.set(mid, top, mid, of(ConcordRegistry.KILN_CROWN));
        chimney(b, mid, top + 1, mid, 3);
        BlockPos crown = b.at(mid, top, mid);
        return b.done("kiln", wide + " × " + wide + " × " + deep, ConcordRegistry.KILN_CROWN.get(), (level, c) -> {
            BlockPos at = c.offset(crown);
            dev.concord.settlement.Kilns.forget(level, at);
            String st = dev.concord.settlement.Kilns.state(level, data(level), at);
            return st.equals("ready") ? null : st;
        });
    }

    /** A shaft furnace: a brick shaft one block across and three high, a tuyere at its foot, its top under a chimney. */
    private static Example furnace() {
        B b = new B();
        b.shell(0, 0, 0, 2, 4, 2, Blocks.BRICKS.defaultBlockState());
        b.set(0, 1, 1, of(ConcordRegistry.TUYERE).setValue(dev.concord.block.TuyereBlock.FACING, Direction.WEST));
        b.set(1, 4, 1, of(ConcordRegistry.SHAFT_FURNACE));
        chimney(b, 1, 5, 1, 3);
        BlockPos top = b.at(1, 4, 1);
        return b.done("furnace", "1 × 1 × 3", ConcordRegistry.SHAFT_FURNACE.get(), (level, c) -> {
            BlockPos at = c.offset(top);
            dev.concord.settlement.Smelters.forget(level, at);
            return dev.concord.settlement.Smelters.problem(level, data(level), at).orElse(null);
        });
    }

    /** A beehive oven's chamber of firebrick, coal beds on its floor, a door in its west wall over them, its top under a chimney. */
    private static B oven(int wide) {
        B b = new B();
        int far = wide + 1, mid = far / 2;
        b.shell(0, 0, 0, far, 3, far, of(ConcordRegistry.FIREBRICKS));
        b.fill(1, 1, 1, wide, 1, wide, of(ConcordRegistry.COAL_BED).setValue(dev.concord.block.CoalBedBlock.LAYERS, dev.concord.sim.Coking.FULL));
        b.set(0, 2, mid, of(ConcordRegistry.BEEHIVE_DOOR).setValue(dev.concord.block.BeehiveDoorBlock.FACING, Direction.WEST));
        b.set(mid, 3, mid, of(ConcordRegistry.BEEHIVE_OVEN));
        chimney(b, mid, 4, mid, 3);
        return b;
    }

    private static String ovenReady(ServerLevel level, BlockPos top) {
        dev.concord.settlement.Beehives.forget(level, top);
        String st = dev.concord.settlement.Beehives.state(level, data(level), top);
        return st.equals("ready") ? null : st;
    }

    private static Example beehive(int wide) {
        B b = oven(wide);
        int mid = (wide + 1) / 2;
        BlockPos top = b.at(mid, 3, mid);
        return b.done("beehive", wide + " × " + wide + " × 2", ConcordRegistry.BEEHIVE_OVEN.get(), (level, c) -> ovenReady(level, c.offset(top)));
    }

    /** The oven sealed: an offtake in its roof, three heating walls in its west wall under the door, a chimney each. */
    private static B sealedOven() {
        B b = oven(3);
        b.set(2, 3, 1, of(ConcordRegistry.OFFTAKE));
        for (int z = 1; z <= 3; z++) {
            b.set(0, 1, z, of(ConcordRegistry.HEATING_WALL));
            b.set(-1, 1, z, flue(Direction.EAST, Direction.UP));
            chimney(b, -1, 2, z, 4);
        }
        return b;
    }

    private static String sealed(ServerLevel level, BlockPos top) {
        String st = ovenReady(level, top);
        if (st != null) return st;
        var k = dev.concord.settlement.Beehives.entity(level, top);
        if (k == null || !k.byProduct()) return "no offtake";
        return k.heaters() == 3 ? null : k.heaters() + " heating walls of 3";
    }

    private static Example byProductOven() {
        B b = sealedOven();
        BlockPos top = b.at(2, 3, 2);
        return b.done("by_product_oven", "3 × 3 × 2", ConcordRegistry.OFFTAKE.get(), (level, c) -> sealed(level, c.offset(top)));
    }

    private static String cooler(ServerLevel level, BlockPos shell, int shells, BlockPos tap, BlockPos outlet) {
        var u = dev.concord.steam.Condensers.at(level, shell);
        if (u == null || !u.shape.formed()) return "no condenser" + (u == null ? "" : ": " + u.shape.problems());
        if (!u.shape.problems().isEmpty()) return String.valueOf(u.shape.problems());
        if (u.shells() != shells) return u.shells() + " shells of " + shells;
        if (tap != null && dev.concord.steam.Condensers.at(level, tap.above()) != u) return "its tar tap isn't under its hotwell";
        if (outlet != null && !(level.getBlockEntity(outlet) instanceof dev.concord.steam.GasOutletBlockEntity o && dev.concord.steam.Condensers.at(level, o.shell()) == u)) {
            return "its gas outlet isn't on it";
        }
        return null;
    }

    /**
     * The whole of a coke works: the sealed oven, its offtake's main (the wide pipe: raw gas is thin) over
     * to a condenser, tar and liquor falling to the hotwell and tar tap, the clean gas round to the heating walls.
     */
    private static Example cokeWorks() {
        B b = sealedOven();
        var wide = ConcordRegistry.PIPE_LARGE;
        b.set(2, 4, 1, pipe(wide, Direction.DOWN, Direction.NORTH));
        b.set(2, 4, 0, pipe(wide, Direction.SOUTH, Direction.NORTH));
        b.set(2, 4, -1, pipe(wide, Direction.SOUTH, Direction.DOWN));
        b.set(2, 3, -1, of(ConcordRegistry.CONDENSER).setValue(dev.concord.steam.CondenserBlock.AXIS, Direction.Axis.X));
        b.set(3, 3, -1, of(ConcordRegistry.WATER_BOX).setValue(dev.concord.steam.WaterBoxBlock.AXIS, Direction.Axis.X)
                .setValue(dev.concord.steam.WaterBoxBlock.INLET, Direction.UP));
        b.set(3, 4, -1, pipe(Direction.DOWN, Direction.UP));
        b.set(2, 2, -1, of(ConcordRegistry.HOTWELL));
        b.set(2, 1, -1, of(ConcordRegistry.TAR_TAP));
        b.set(1, 3, -1, of(ConcordRegistry.GAS_OUTLET).setValue(dev.concord.steam.GasOutletBlock.FACING, Direction.EAST));
        b.set(1, 2, -1, pipe(Direction.UP, Direction.DOWN));
        b.set(1, 1, -1, pipe(Direction.UP, Direction.WEST));
        b.set(0, 1, -1, pipe(Direction.EAST, Direction.DOWN));
        // The gas main under the wall, up into each heating wall.
        b.set(0, 0, -1, pipe(Direction.UP, Direction.SOUTH));
        b.set(0, 0, 0, pipe(Direction.NORTH, Direction.SOUTH));
        for (int z = 1; z <= 3; z++) b.set(0, 0, z, z < 3 ? pipe(Direction.NORTH, Direction.SOUTH, Direction.UP) : pipe(Direction.NORTH, Direction.UP));
        BlockPos top = b.at(2, 3, 2), shell = b.at(2, 3, -1), tap = b.at(2, 1, -1), outlet = b.at(1, 3, -1);
        return b.done("coke_works", "", ConcordRegistry.BEEHIVE_OVEN.get(), (level, c) -> {
            String st = sealed(level, c.offset(top));
            return st != null ? st : cooler(level, c.offset(shell), 1, c.offset(tap), c.offset(outlet));
        });
    }

    /** A condenser: shells in a row, a water box on its end (both, for a long one), a hotwell under each shell; cooling gas, a tar tap and a gas outlet. */
    private static Example condenser(int shells, boolean gas) {
        B b = new B();
        for (int x = 0; x < shells; x++) {
            b.set(x, 1, 0, of(ConcordRegistry.CONDENSER).setValue(dev.concord.steam.CondenserBlock.AXIS, Direction.Axis.X));
            b.set(x, 0, 0, of(ConcordRegistry.HOTWELL));
        }
        BlockState box = of(ConcordRegistry.WATER_BOX).setValue(dev.concord.steam.WaterBoxBlock.AXIS, Direction.Axis.X)
                .setValue(dev.concord.steam.WaterBoxBlock.INLET, Direction.UP);
        b.set(shells, 1, 0, box);
        if (shells > 1) b.set(-1, 1, 0, box);
        if (gas) {
            b.set(0, -1, 0, of(ConcordRegistry.TAR_TAP));
            b.set(0, 1, 1, of(ConcordRegistry.GAS_OUTLET).setValue(dev.concord.steam.GasOutletBlock.FACING, Direction.NORTH));
        }
        BlockPos shell = b.at(0, 1, 0), tap = gas ? b.at(0, -1, 0) : null, outlet = gas ? b.at(0, 1, 1) : null;
        return b.done(gas ? "gas_cooler" : "condenser", gas ? "" : shells == 1 ? "1" : "1 × " + shells, ConcordRegistry.CONDENSER.get(),
                (level, c) -> cooler(level, c.offset(shell), shells, tap == null ? null : c.offset(tap), outlet == null ? null : c.offset(outlet)));
    }

    /** A tar still: the pot over a firebox (or a gas burner and its chimney), a worm beside it with a receiver for each cut, a pitch bay. */
    private static Example still(boolean gas) {
        B b = new B();
        b.set(0, 1, 0, of(ConcordRegistry.TAR_STILL));
        if (gas) {
            b.set(0, 0, 0, of(ConcordRegistry.GAS_BURNER));
            b.set(1, 0, 0, flue(Direction.WEST, Direction.UP));
            chimney(b, 1, 1, 0, 4);
        } else b.set(0, 0, 0, of(ConcordRegistry.FIREBOX));
        b.set(-1, 1, 0, of(ConcordRegistry.STILL_WORM));
        int[][] receivers = {{-2, 1, 0}, {-1, 1, -1}, {-1, 1, 1}, {-2, 2, 0}}; // none over the worm: its water runs out on top
        for (int i = 0; i < receivers.length; i++) {
            b.set(receivers[i][0], receivers[i][1], receivers[i][2], of(ConcordRegistry.STILL_RECEIVER).setValue(dev.concord.block.StillReceiverBlock.CUT, i));
        }
        b.set(0, 1, 1, of(ConcordRegistry.PITCH_BAY));
        BlockPos pot = b.at(0, 1, 0);
        return b.done("tar_still", gas ? "gas" : "", ConcordRegistry.TAR_STILL.get(), (level, c) -> {
            BlockPos at = c.offset(pot);
            dev.concord.settlement.TarStills.forget(level, at);
            for (String p : dev.concord.settlement.TarStills.problems(level, at)) {
                if (p.startsWith("no_heater") || p.startsWith("no_worm") || p.startsWith("no_bay") || p.startsWith("no_receiver")) return p;
            }
            String heats = dev.concord.settlement.TarStills.seen(level, at).heats();
            return heats.equals(gas ? "gas_burner" : "firebox") ? null : "heated by " + heats;
        });
    }

    /** A boiler: a box of plate round a hollow (so long), its front, a feed, a steam valve, a safety valve and a blowdown valve in the plate, fire under it. */
    private static Example boiler(int hollow) {
        B b = new B();
        int far = hollow + 1, mid = far / 2;
        b.shell(0, 1, 0, far, 3, 2, of(ConcordRegistry.BOILER_SHELL));
        b.set(0, 2, 1, of(ConcordRegistry.BOILER));
        b.set(far, 2, 1, of(ConcordRegistry.BOILER_FEED));
        b.set(mid, 3, 1, of(ConcordRegistry.SAFETY_VALVE));
        b.set(mid, 2, 0, of(ConcordRegistry.STEAM_VALVE));
        b.set(mid, 2, 2, of(ConcordRegistry.BLOWDOWN_VALVE)); // low in the plate, under the water: what it lets out is the drum's dirtiest
        for (int x = 1; x <= hollow; x++) b.set(x, 0, 1, of(ConcordRegistry.FIREBOX));
        BlockPos front = b.at(0, 2, 1);
        return b.done("boiler", hollow + " m³", ConcordRegistry.BOILER.get(), (level, c) -> {
            if (!(level.getBlockEntity(c.offset(front)) instanceof dev.concord.steam.BoilerBlockEntity be)) return "no front";
            if (!be.formed() || be.shape() == null) return "not formed" + (be.shape() == null ? "" : ": " + be.shape().problems());
            if (!be.shape().problems().isEmpty()) return String.valueOf(be.shape().problems());
            return be.shape().inside().size() == hollow ? null : be.shape().inside().size() + " m³ of " + hollow;
        });
    }

    /** An engine: beds in a row, a cylinder on each (or lying beside it past a crosshead guide), a governor over one, a flywheel on the end and its shaft. */
    private static Example engine(int beds, boolean lying) {
        B b = new B();
        for (int x = 0; x < beds; x++) {
            b.set(x, 0, 0, of(ConcordRegistry.ENGINE_BED).setValue(dev.concord.steam.EngineBedBlock.AXIS, Direction.Axis.X));
            if (lying) {
                b.set(x, 0, 1, of(ConcordRegistry.CROSSHEAD_GUIDE));
                b.set(x, 0, 2, of(ConcordRegistry.SMALL_CYLINDER));
            } else b.set(x, 1, 0, of(ConcordRegistry.SMALL_CYLINDER));
        }
        if (lying) b.set(0, 1, 2, of(ConcordRegistry.GOVERNOR));
        else b.set(0, 2, 0, of(ConcordRegistry.GOVERNOR));
        b.set(beds, 0, 0, of(ConcordRegistry.FLYWHEEL).setValue(dev.concord.power.FlywheelBlock.AXIS, Direction.Axis.X));
        b.set(beds + 1, 0, 0, of(ConcordRegistry.SHAFT).setValue(dev.concord.power.ShaftBlock.AXIS, Direction.Axis.X));
        BlockPos bed = b.at(0, 0, 0);
        return b.done(lying ? "mill_engine" : "engine", lying ? "" : beds == 1 ? "1" : beds + " cylinders", ConcordRegistry.ENGINE_BED.get(), (level, c) -> {
            var e = dev.concord.steam.Engines.at(level, c.offset(bed));
            if (e == null || !e.shape.formed()) return "no engine" + (e == null ? "" : ": " + e.shape.problems());
            if (!e.shape.problems().isEmpty()) return String.valueOf(e.shape.problems());
            return e.shape.cylinders().size() == beds ? null : e.shape.cylinders().size() + " cylinders of " + beds;
        });
    }

    private static String refused(Optional<dev.concord.power.WheelBlockEntity.Refusal> r) {
        return r.map(x -> x.reason().getString() + " at " + x.at().toShortString()).orElse(null);
    }

    /** A water wheel: paddles in a ring round its hub (so far out), nothing inside the ring. */
    private static Example waterWheel(int radius) {
        B b = new B();
        for (int a = -radius; a <= radius; a++) for (int c = -radius; c <= radius; c++) {
            if (Math.abs(Math.sqrt(a * a + c * c) - radius) < 0.5) b.set(0, a, c, of(ConcordRegistry.PADDLE));
        }
        b.set(0, 0, 0, of(ConcordRegistry.WATER_WHEEL).setValue(dev.concord.power.WaterWheelBlock.AXIS, Direction.Axis.X));
        b.set(1, 0, 0, of(ConcordRegistry.SHAFT).setValue(dev.concord.power.ShaftBlock.AXIS, Direction.Axis.X));
        BlockPos hub = b.at(0, 0, 0);
        return b.done("water_wheel", (2 * radius + 1) + " m", ConcordRegistry.WATER_WHEEL.get(), (level, c) -> {
            if (!(level.getBlockEntity(c.offset(hub)) instanceof dev.concord.power.WheelBlockEntity w)) return "no hub";
            String no = refused(w.assemble(level));
            if (no == null) w.disassemble(level, false);
            return no;
        });
    }

    /** A windmill: four arms of sails (so long) round its hub, its shaft out of the back. */
    private static Example windmill(int arm) {
        B b = new B();
        for (int k = 1; k <= arm; k++) {
            b.set(k, 0, 0, of(ConcordRegistry.SAIL));
            b.set(-k, 0, 0, of(ConcordRegistry.SAIL));
            b.set(0, k, 0, of(ConcordRegistry.SAIL));
            b.set(0, -k, 0, of(ConcordRegistry.SAIL));
        }
        b.set(0, 0, 0, of(ConcordRegistry.WINDMILL).setValue(dev.concord.power.WindmillBlock.FACING, Direction.NORTH));
        b.set(0, 0, 1, of(ConcordRegistry.SHAFT).setValue(dev.concord.power.ShaftBlock.AXIS, Direction.Axis.Z));
        BlockPos hub = b.at(0, 0, 0);
        return b.done("windmill", (2 * arm + 1) + " m", ConcordRegistry.WINDMILL.get(), (level, c) -> {
            if (!(level.getBlockEntity(c.offset(hub)) instanceof dev.concord.power.WindmillBlockEntity m)) return "no hub";
            String no = refused(m.assemble(level));
            if (no == null) m.disassemble(level, false);
            return no;
        });
    }

    /** A grate: fireboxes side by side burn as one fire, a chimney on any of them. */
    private static Example grate() {
        B b = new B();
        b.fill(0, 0, 0, 1, 0, 1, of(ConcordRegistry.FIREBOX));
        chimney(b, 1, 1, 1, 4);
        BlockPos box = b.at(0, 0, 0);
        return b.done("grate", "2 × 2", ConcordRegistry.FIREBOX.get(), (level, c) -> {
            if (!(level.getBlockEntity(c.offset(box)) instanceof dev.concord.block.FireboxBlockEntity f)) return "no firebox";
            int n = dev.concord.block.Grates.of(f).size();
            return n != 4 ? n + " fireboxes of 4" : f.flued() ? null : "no flue";
        });
    }

    /** A rope drive: two pulleys turning the same way in one plane, a rope strung between them, a take-up beside one. */
    private static Example ropeDrive() {
        B b = new B();
        BlockState pulley = of(ConcordRegistry.ROPE_PULLEY).setValue(dev.concord.power.PulleyBlock.AXIS, Direction.Axis.X);
        b.set(0, 0, 0, pulley);
        b.set(0, 0, 4, pulley);
        b.set(1, 0, 0, of(ConcordRegistry.TAKE_UP).setValue(dev.concord.power.TakeUpBlock.AXIS, Direction.Axis.X));
        BlockPos one = b.at(0, 0, 0), other = b.at(0, 0, 4);
        return b.done("rope_drive", "", ConcordRegistry.ROPE_PULLEY.get(),
                (level, c) -> dev.concord.power.Ropes.tie(level, c.offset(one), c.offset(other)));
    }

    /** A tank: blocks that fill a box are one vessel. */
    private static Example tank() {
        B b = new B();
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) {
            BlockState s = of(ConcordRegistry.TANK);
            for (Direction d : Direction.values()) {
                int nx = x + d.getStepX(), ny = y + d.getStepY(), nz = z + d.getStepZ();
                s = s.setValue(dev.concord.block.TankBlock.JOINED.get(d), nx >= 0 && nx < 2 && ny >= 0 && ny < 2 && nz >= 0 && nz < 2);
            }
            b.set(x, y, z, s);
        }
        BlockPos low = b.at(0, 0, 0), high = b.at(1, 1, 1);
        return b.done("tank", "2 × 2 × 2", ConcordRegistry.TANK.get(), (level, c) ->
                dev.concord.block.TankBlock.key(level, c.offset(low)).equals(dev.concord.block.TankBlock.key(level, c.offset(high))) ? null : "not one vessel");
    }

    /** A gasholder: its blocks set against each other, piped on any face. */
    private static Example gasholder() {
        B b = new B();
        b.fill(0, 0, 0, 2, 2, 2, of(ConcordRegistry.GASHOLDER));
        BlockPos at = b.at(1, 1, 1);
        return b.done("gasholder", "3 × 3 × 3", ConcordRegistry.GASHOLDER.get(), (level, c) -> {
            var h = dev.concord.liquid.Gasholders.of(level, c.offset(at));
            long n = h == null ? 0 : Math.round(h.holds() / dev.concord.liquid.Gasholders.KG);
            return n == 27 ? null : n + " blocks of 27";
        });
    }
}
