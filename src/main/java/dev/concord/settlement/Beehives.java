package dev.concord.settlement;

import dev.concord.ConcordRegistry;
import dev.concord.block.BeehiveDoorBlock;
import dev.concord.block.BeehiveDoorBlockEntity;
import dev.concord.block.BeehiveOvenBlockEntity;
import dev.concord.block.CoalBedBlock;
import dev.concord.block.CokeBedBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.sim.Coking;
import dev.concord.sim.Kiln;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
 * Beehive coke ovens in the world (the owner's design, 2026-12-10; the rules are sim/Coking's, the
 * burn a heat body: BeehiveOvenBlockEntity): a top in the roof of a walled chamber (its shape is a
 * kiln's: Kiln.scan), a flue over it, a door low in its wall, coal laid in beds on its floor. Lit
 * when it's sealed and has a flue, or by its own walls if they're still hot; it cokes; done, its beds
 * are coke, which its collier quenches (water piped to a door) and draws, then lays coal where the
 * beds were (if it's kept going) and it lights again. Its marks are the top and the beds as last lit.
 */
public final class Beehives {
    private Beehives() {
    }

    public static final String COKE = "concord:coke";
    /** The coals that coke: bituminous (vanilla's coal is bituminous: Geology). */
    public static final List<String> COALS = List.of("concord:bituminous_coal", "minecraft:coal");

    public static boolean isOven(Level level, BlockPos pos) {
        return StructureKinds.at(level, pos) == StructureKinds.BEEHIVE;
    }

    /** A settlement's ovens, in a set order. */
    public static List<BlockPos> ovensOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.BEEHIVE);
    }

    /** The oven a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isOven(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isOven(level, p)) return p;
        return null;
    }

    /** Coal that cokes. */
    public static boolean cokes(ItemStack stack) {
        return !stack.isEmpty() && COALS.contains(Planting.id(stack.getItem()));
    }

    /** What a bed's coal is given back as. */
    public static Item coal() {
        return ConcordRegistry.MINERALS.get("bituminous_coal").get();
    }

    public static Coking.Setting setting(ServerLevel level, BlockPos top) {
        return ConcordData.get(level.getServer()).oven(SettlementService.dimensionId(level), top);
    }

    /** "Keep it going" from its screen (by someone who may build there, standing near). */
    public static void act(net.minecraft.server.level.ServerPlayer player, dev.concord.network.BeehivePayload p) {
        if (!(player.level() instanceof ServerLevel level) || !isOven(level, p.top()) || player.distanceToSqr(p.top().getCenter()) > 16 * 16) return;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(p.top()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        String dim = SettlementService.dimensionId(level);
        data.setOven(dim, p.top(), data.oven(dim, p.top()).going(p.keepGoing()).coking(p.low()));
        dev.concord.block.BeehiveOvenBlock.sendView(player, level, p.top(), true);
    }

    public static BeehiveOvenBlockEntity entity(Level level, BlockPos top) {
        return level.isLoaded(top) && level.getBlockEntity(top) instanceof BeehiveOvenBlockEntity k ? k : null;
    }

    // ---- the chamber as it stands ----

    /** What a cell is to an oven (as Kilns.cell, a coal bed its LOG, a coke bed its CHAR, a door facing out its VENT). */
    private static Kiln.Cell cell(ServerLevel level, BlockPos at, int side, List<BlockPos> doors, List<BlockPos> offtakes, List<BlockPos> heaters) {
        if (!level.isLoaded(at)) return null;
        BlockState st = level.getBlockState(at);
        // A by-product oven's: an offtake in its roof or walls (its opening facing out), heating walls in its walls, roof or floor.
        if (st.getBlock() instanceof dev.concord.block.OfftakeBlock) {
            if (side != Direction.DOWN.get3DDataValue() && st.getValue(dev.concord.block.OfftakeBlock.FACING) == Direction.from3DDataValue(side)
                    && !offtakes.contains(at)) offtakes.add(at.immutable());
            return Kiln.Cell.WALL;
        }
        if (st.getBlock() instanceof dev.concord.block.HeatingWallBlock) {
            if (!heaters.contains(at)) heaters.add(at.immutable());
            return Kiln.Cell.WALL;
        }
        if (st.getBlock() instanceof CokeBedBlock) return Kiln.Cell.CHAR;
        if (st.getBlock() instanceof CoalBedBlock) return Kiln.Cell.LOG;
        if (st.isAir()) return Kiln.Cell.OPEN;
        if (st.getBlock() instanceof BeehiveDoorBlock) {
            if (st.getValue(BeehiveDoorBlock.FACING) != Direction.from3DDataValue(side)) return Kiln.Cell.WALL;
            if (!doors.contains(at)) doors.add(at.immutable());
            return Kiln.Cell.VENT;
        }
        if (!st.getFluidState().isEmpty() || !st.isCollisionShapeFullBlock(level, at)) return Kiln.Cell.LEAK;
        if (st.isFlammable(level, at, Direction.from3DDataValue(side).getOpposite())) return Kiln.Cell.LEAK;
        // Its walls and roof are firebrick (the owner's rule: coking heat is past what stone or common brick stands); its floor is the ground.
        if (Direction.from3DDataValue(side) != Direction.DOWN && !st.is(REFRACTORY)) return Kiln.Cell.LEAK;
        return Kiln.Cell.WALL;
    }

    /** What an oven's walls and roof can be built of: firebricks (a block tag, so a pack can add its own). */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> REFRACTORY = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("concord", "refractory"));

    private record Seen(Kiln.Scan scan, List<BlockPos> doors, List<BlockPos> offtakes, List<BlockPos> heaters) {
    }

    private static final dev.concord.sim.Timed<Seen> SCANS = new dev.concord.sim.Timed<>(40);
    private static final Kiln.Scan NONE = new Kiln.Scan(List.of(), List.of(), List.of(), List.of(), 0, 0, false);

    private static Seen seen(ServerLevel level, BlockPos top) {
        return SCANS.get(SettlementService.dimensionId(level), top.asLong(), level.getGameTime(), was -> {
            List<BlockPos> doors = new ArrayList<>(), offtakes = new ArrayList<>(), heaters = new ArrayList<>();
            Kiln.Scan scan = Kiln.scan((dx, dy, dz, side) -> cell(level, top.offset(dx, dy, dz), side, doors, offtakes, heaters));
            if (scan != null) return new Seen(scan, List.copyOf(doors), List.copyOf(offtakes), List.copyOf(heaters));
            return was != null ? was : new Seen(NONE, List.of(), List.of(), List.of());
        });
    }

    /** The chamber under the top, looked at every two seconds at most (or after a block in it or its walls changed). */
    public static Kiln.Scan scan(ServerLevel level, BlockPos top) {
        return seen(level, top).scan();
    }

    /** Its doors (facing out of the chamber). */
    public static List<BlockPos> doors(ServerLevel level, BlockPos top) {
        return seen(level, top).doors();
    }

    /** Its offtakes (in its roof): a by-product oven's. */
    public static List<BlockPos> offtakes(ServerLevel level, BlockPos top) {
        return seen(level, top).offtakes();
    }

    /** Its heating walls. */
    public static List<BlockPos> heaters(ServerLevel level, BlockPos top) {
        return seen(level, top).heaters();
    }

    /** The oven an offtake's in the roof of (loaded), or null. */
    public static BeehiveOvenBlockEntity offtakeOf(ServerLevel level, BlockPos offtake) {
        for (BlockPos top : dev.concord.heat.Heat.bodies(level)) {
            if (Math.abs(offtake.getX() - top.getX()) > Kiln.REACH + 1 || Math.abs(offtake.getZ() - top.getZ()) > Kiln.REACH + 1) continue;
            BeehiveOvenBlockEntity k = entity(level, top);
            if (k != null && offtakes(level, top).contains(offtake)) return k;
        }
        return null;
    }

    /** The oven a heating wall's in the wall of (loaded), or null. */
    public static BlockPos heaterOf(ServerLevel level, BlockPos wall) {
        for (BlockPos top : dev.concord.heat.Heat.bodies(level)) {
            if (Math.abs(wall.getX() - top.getX()) > Kiln.REACH + 1 || Math.abs(wall.getZ() - top.getZ()) > Kiln.REACH + 1) continue;
            if (entity(level, top) != null && heaters(level, top).contains(wall)) return top;
        }
        return null;
    }

    /** Whether one of its doors is opened right up. */
    public static boolean opened(ServerLevel level, BlockPos top) {
        for (BlockPos d : doors(level, top)) {
            BlockState st = level.getBlockState(d);
            if (st.getBlock() instanceof BeehiveDoorBlock && st.getValue(BeehiveDoorBlock.OPEN)) return true;
        }
        return false;
    }

    /** Its doors' quench water (kg), and whether a pipe joins any of them. */
    private static double water(ServerLevel level, BlockPos top) {
        double kg = 0;
        for (BlockPos d : doors(level, top)) if (level.getBlockEntity(d) instanceof BeehiveDoorBlockEntity e) kg += e.water();
        return kg;
    }

    private static boolean piped(ServerLevel level, BlockPos top) {
        for (BlockPos d : doors(level, top)) {
            BlockState st = level.getBlockState(d);
            if (!(st.getBlock() instanceof BeehiveDoorBlock)) continue;
            int sides = BeehiveDoorBlock.sides(st);
            for (Direction dir : Direction.values()) {
                if ((sides & (1 << dir.ordinal())) == 0) continue;
                if (level.getBlockState(d.relative(dir)).getBlock() instanceof dev.concord.block.PipeBlock) return true;
            }
        }
        return false;
    }

    public static void forget(Level level, BlockPos top) {
        SCANS.forget(SettlementService.dimensionId(level), top.asLong());
    }

    /** A block changed: any oven near enough to have it in its chamber or walls looks again. */
    public static void touched(Level level, BlockPos pos) {
        int r = Kiln.REACH + 1;
        SCANS.forgetIf(SettlementService.dimensionId(level), p -> {
            BlockPos c = BlockPos.of(p);
            return Math.abs(c.getX() - pos.getX()) <= r && Math.abs(c.getZ() - pos.getZ()) <= r
                    && pos.getY() <= c.getY() && pos.getY() >= c.getY() - Kiln.DEEP - 1;
        });
    }

    /**
     * The beds' cells as marked when it was last lit (the top's own box left out); never lit yet, its
     * whole floor (once it's a closed chamber), so a collier can lay its first charge.
     */
    public static List<BlockPos> charge(ServerLevel level, ConcordData data, BlockPos top) {
        List<BlockPos> out = new ArrayList<>();
        List<Box> marks = data.marks(SettlementService.dimensionId(level), top);
        if (marks != null) {
            for (Box b : marks) {
                BlockPos p = new BlockPos(b.minX(), b.minY(), b.minZ());
                if (!p.equals(top)) out.add(p);
            }
        }
        return out.isEmpty() ? floor(level, top) : out;
    }

    /** Its chamber's floor: the cells with no chamber cell under them (none unless it's closed). */
    private static List<BlockPos> floor(ServerLevel level, BlockPos top) {
        Kiln.Scan scan = scan(level, top);
        List<BlockPos> out = new ArrayList<>();
        if (!scan.sealed()) return out;
        java.util.Set<BlockPos> inside = new java.util.HashSet<>();
        for (List<int[]> l : List.of(scan.open(), scan.logs(), scan.chars())) for (int[] o : l) inside.add(top.offset(o[0], o[1], o[2]));
        for (BlockPos p : inside) if (!inside.contains(p.below())) out.add(p);
        return out;
    }

    /** Its coke beds. */
    public static List<BlockPos> coked(ServerLevel level, BlockPos top) {
        List<BlockPos> out = new ArrayList<>();
        for (int[] o : scan(level, top).chars()) out.add(top.offset(o[0], o[1], o[2]));
        out.sort(Comparator.comparingDouble(p -> p.distSqr(top)));
        return out;
    }

    /** Its coal beds now: their cells and the coal in each. */
    private static Map<BlockPos, Integer> beds(ServerLevel level, BlockPos top) {
        Map<BlockPos, Integer> out = new LinkedHashMap<>();
        for (int[] o : scan(level, top).logs()) {
            BlockPos p = top.offset(o[0], o[1], o[2]);
            BlockState st = level.getBlockState(p);
            if (st.getBlock() instanceof CoalBedBlock) out.put(p, st.getValue(CoalBedBlock.LAYERS));
        }
        return out;
    }

    /** The cells of its last charge short of the coal a bed had then (empty, or a bed not yet that deep), lowest first. */
    public static List<BlockPos> missing(ServerLevel level, ConcordData data, BlockPos top) {
        int bed = setting(level, top).bed();
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : charge(level, data, top)) {
            if (!level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.isAir() || st.getBlock() instanceof CoalBedBlock && st.getValue(CoalBedBlock.LAYERS) < bed) out.add(p);
        }
        out.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).thenComparingDouble(p -> p.distSqr(top)));
        return out;
    }

    /** Coal it would take to make its charge up again. */
    public static int short_(ServerLevel level, ConcordData data, BlockPos top) {
        int bed = setting(level, top).bed(), n = 0;
        for (BlockPos p : missing(level, data, top)) {
            BlockState st = level.getBlockState(p);
            n += bed - (st.getBlock() instanceof CoalBedBlock ? st.getValue(CoalBedBlock.LAYERS) : 0);
        }
        return n;
    }

    // ---- what it's doing ----

    /**
     * Where an oven is, as the last part of a lang key: catching (lit, not yet giving off gas), coking;
     * done: to_quench (hot, water to hand), to_draw; or, not lit, charging (its last charge's cells
     * short of coal), too_big, open (a leak), no_charge, no_flue, capped, out (gone out), ready.
     */
    public static String state(ServerLevel level, ConcordData data, BlockPos top) {
        BeehiveOvenBlockEntity k = entity(level, top);
        if (k == null) return "no_charge";
        Coking.Burn b = k.burn();
        if (b.phase == Coking.Phase.BURNING) {
            // A by-product oven's warmed with its door open, then sealed; sealed cold, nothing heats it.
            if (k.byProduct() && opened(level, top)) return k.walls() >= Coking.IGNITES ? "to_seal" : "warming";
            if (k.byProduct() && k.walls() < Coking.IGNITES && k.temperature() < Coking.FROM && b.released <= 0) return "too_cold";
            return b.released > 0 ? "coking" : "catching";
        }
        Kiln.Scan s = scan(level, top);
        if (b.phase == Coking.Phase.DONE || !s.chars().isEmpty()) {
            return !b.quenched && k.temperature() > Coking.HOT && water(level, top) > 0.5 ? "to_quench" : "to_draw";
        }
        if (!missing(level, data, top).isEmpty() && setting(level, top).keepGoing()) return "charging";
        if (s.tooBig()) return "too_big";
        if (s.logs().isEmpty()) return "no_charge";
        if (!s.sealed()) return "open";
        if (!k.flued()) return "no_flue";
        if (!k.outlet()) return "capped";
        return b.phase == Coking.Phase.OUT ? "out" : "ready";
    }

    /** Its collier opens or shuts its doors: a by-product oven warmed through them, then sealed. */
    public static void doors(ServerLevel level, BlockPos top, boolean open) {
        for (BlockPos d : doors(level, top)) BeehiveDoorBlock.set(level, d, open);
        forget(level, top);
    }

    /** Lights an oven: why it can't be (a state above), or null once it's lit. */
    public static String light(ServerLevel level, ConcordData data, BlockPos top) {
        BeehiveOvenBlockEntity k = entity(level, top);
        if (k == null || !isOven(level, top)) return "no_charge";
        forget(level, top);
        String st = state(level, data, top);
        if (st.equals("charging")) st = ready(level, top);
        if (!st.equals("ready") && !st.equals("out")) return st.matches("coking|catching|warming|to_seal|too_cold") ? "lit" : st;
        Map<BlockPos, Integer> beds = beds(level, top);
        int coal = 0, most = 0;
        for (int n : beds.values()) {
            coal += n;
            most = Math.max(most, n);
        }
        String dim = SettlementService.dimensionId(level);
        Charge.mark(level, data, top, beds.keySet());
        data.setOven(dim, top, data.oven(dim, top).with(most));
        // Coked low only sealed: a beehive burns its gas in its dome, however hot.
        // A fresh charge's books start empty: what a burn raked out by hand piped off isn't this one's.
        if (k.burn().phase != Coking.Phase.OUT) k.takePiped();
        k.burn().light(coal, coal / (double) Math.max(1, beds.size()), data.oven(dim, top).low() && k.offtakes() > 0);
        k.setChanged();
        return null;
    }

    /** As state(), not counting the last charge's empty cells: lit by hand, it takes whatever's laid. */
    private static String ready(ServerLevel level, BlockPos top) {
        BeehiveOvenBlockEntity k = entity(level, top);
        Kiln.Scan s = scan(level, top);
        if (s.tooBig()) return "too_big";
        if (s.logs().isEmpty()) return "no_charge";
        if (!s.sealed()) return "open";
        if (k == null || !k.flued()) return "no_flue";
        if (!k.outlet()) return "capped";
        return k.burn().phase == Coking.Phase.OUT ? "out" : "ready";
    }

    /**
     * From a settlement's pass: a gap in a lit oven's walls puts it out; done, its coal beds turn to
     * coke beds; charged while its walls are still hot, it lights itself once its doors are shut (laid
     * by hand, through an open door); drawn by hand to the last, it's empty.
     */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos top : ovensOf(level, data, s)) {
            BeehiveOvenBlockEntity k = entity(level, top);
            if (k == null) continue;
            Coking.Burn b = k.burn();
            Kiln.Scan scan = scan(level, top);
            glow(level, top, k);
            if (b.phase == Coking.Phase.BURNING && !scan.sealed()) {
                b.out();
                k.setChanged();
            }
            if (b.phase == Coking.Phase.DONE && !scan.logs().isEmpty()) coke(level, top);
            else if (b.phase == Coking.Phase.DONE && scan.chars().isEmpty() && scan.logs().isEmpty()) b.emptied(); // drawn by hand
            else if ((b.phase == Coking.Phase.UNLIT || b.phase == Coking.Phase.OUT) && k.walls() >= Coking.IGNITES && !opened(level, top)
                    && missing(level, data, top).isEmpty() && ready(level, top).matches("ready|out")) {
                light(level, data, top);
            }
        }
    }

    /** Hot enough inside for its open doors to glow (K: red heat, about 525 °C). */
    private static final double GLOWS = 798.15;

    /** Its doors lit while they're open on a glowing chamber, and not otherwise. */
    private static void glow(ServerLevel level, BlockPos top, BeehiveOvenBlockEntity k) {
        boolean hot = k.temperature() >= GLOWS;
        for (BlockPos d : doors(level, top)) {
            BlockState st = level.getBlockState(d);
            if (!(st.getBlock() instanceof BeehiveDoorBlock)) continue;
            boolean lit = hot && st.getValue(BeehiveDoorBlock.OPEN);
            if (st.getValue(BeehiveDoorBlock.LIT) != lit) level.setBlock(d, st.setValue(BeehiveDoorBlock.LIT, lit), Block.UPDATE_ALL);
        }
    }

    /** Its coal beds turn to coke beds, as deep. */
    private static void coke(ServerLevel level, BlockPos top) {
        for (Map.Entry<BlockPos, Integer> e : beds(level, top).entrySet()) {
            level.setBlock(e.getKey(), ConcordRegistry.COKE_BED.get().defaultBlockState().setValue(CoalBedBlock.LAYERS, e.getValue()), Block.UPDATE_ALL);
        }
        forget(level, top);
    }

    /** Its collier quenches it with what its doors hold: true once it's quenched. */
    public static boolean quench(ServerLevel level, BlockPos top) {
        BeehiveOvenBlockEntity k = entity(level, top);
        if (k == null) return false;
        for (BlockPos d : doors(level, top)) {
            if (level.getBlockEntity(d) instanceof BeehiveDoorBlockEntity e && e.water() > 0 && k.quench(e)) return true;
        }
        return k.burn().quenched;
    }

    /** The oven whose coke bed is at a place (loaded), or null. */
    public static BlockPos owner(ServerLevel level, BlockPos bed) {
        for (BlockPos c : dev.concord.heat.Heat.bodies(level)) {
            int dy = bed.getY() - c.getY();
            if (Math.abs(bed.getX() - c.getX()) > Kiln.REACH || Math.abs(bed.getZ() - c.getZ()) > Kiln.REACH || dy >= 0 || dy < -Kiln.DEEP) continue;
            if (entity(level, c) == null) continue;
            for (int[] o : scan(level, c).chars()) if (c.offset(o[0], o[1], o[2]).equals(bed)) return c;
        }
        return null;
    }

    /** The oven whose chamber has an empty cell at a place (loaded), or null: where coal can be laid. */
    private static BlockPos chamberOf(ServerLevel level, BlockPos cell) {
        for (BlockPos c : dev.concord.heat.Heat.bodies(level)) {
            int dy = cell.getY() - c.getY();
            if (Math.abs(cell.getX() - c.getX()) > Kiln.REACH || Math.abs(cell.getZ() - c.getZ()) > Kiln.REACH || dy >= 0 || dy < -Kiln.DEEP) continue;
            if (entity(level, c) == null) continue;
            for (int[] o : scan(level, c).open()) if (c.offset(o[0], o[1], o[2]).equals(cell)) return c;
        }
        return null;
    }

    /** Coking coal used on the floor of an oven's chamber lays a bed there. */
    public static void onUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getFace() != Direction.UP || !cokes(event.getItemStack())) return;
        if (level.getBlockState(event.getPos()).getBlock() instanceof CoalBedBlock) return; // deepening one is the bed's own
        BlockPos at = event.getPos().above();
        if (!level.getBlockState(at).isAir() || !level.getBlockState(event.getPos()).isFaceSturdy(level, event.getPos(), Direction.UP)) return;
        BlockPos top = chamberOf(level, at);
        if (top == null) return;
        level.setBlock(at, ConcordRegistry.COAL_BED.get().defaultBlockState(), Block.UPDATE_ALL);
        if (!event.getEntity().isCreative()) event.getItemStack().shrink(1);
        level.playSound(null, at, net.minecraft.sounds.SoundEvents.GRAVEL_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 1);
        forget(level, top);
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
    }

    /** One of its coke beds drawn now: its share of the coke (a share lost if it's drawn hot and unquenched). */
    /** What the next coke bed drawn would give (before any is lost drawing it hot): as Coking.Burn.draw shares it. */
    public static int nextShare(ServerLevel level, BlockPos top) {
        BeehiveOvenBlockEntity k = entity(level, top);
        if (k == null) return 0;
        int have = k.burn().items(), beds = coked(level, top).size();
        return beds <= 1 ? have : Math.min(have, (int) Math.round(have / (double) beds));
    }

    private static int share(ServerLevel level, BlockPos top, BeehiveOvenBlockEntity k) {
        int give = k.burn().draw(coked(level, top).size(), k.temperature());
        k.setChanged();
        return give;
    }

    /**
     * A shovel through an oven's open door: the coke bed nearest the door raked out, its share of the
     * coke into the player's hands (or at their feet). Why not (a lang key's last part), or null.
     */
    public static String rake(ServerLevel level, BlockPos door, net.minecraft.world.entity.player.Player player) {
        for (BlockPos top : dev.concord.heat.Heat.bodies(level)) {
            if (Math.abs(door.getX() - top.getX()) > Kiln.REACH + 1 || Math.abs(door.getZ() - top.getZ()) > Kiln.REACH + 1) continue;
            BeehiveOvenBlockEntity k = entity(level, top);
            if (k == null || !doors(level, top).contains(door)) continue;
            List<BlockPos> beds = coked(level, top);
            if (beds.isEmpty()) return k.burn().phase == Coking.Phase.BURNING ? "burning" : "empty";
            beds.sort(Comparator.comparingDouble(p -> p.distSqr(door)));
            BlockPos bed = beds.get(0);
            int give = share(level, top, k);
            level.removeBlock(bed, false);
            forget(level, top);
            level.playSound(null, door, net.minecraft.sounds.SoundEvents.GRAVEL_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 0.9f);
            for (int left = give; left > 0; left -= 64) {
                ItemStack coke = new ItemStack(coke(), Math.min(64, left));
                if (!player.getInventory().add(coke)) player.drop(coke, false);
            }
            return null;
        }
        return "no_oven";
    }

    /** A coke bed broken by hand: its share of the coke, dropped where it was. */
    public static void brokenByHand(ServerLevel level, BlockPos bed) {
        BlockPos top = owner(level, bed);
        BeehiveOvenBlockEntity k = top == null ? null : entity(level, top);
        if (k == null) return;
        int give = share(level, top, k);
        forget(level, top);
        for (int left = give; left > 0; left -= 64) Block.popResource(level, bed, new ItemStack(coke(), Math.min(64, left)));
    }

    private static Item coke() {
        return ConcordRegistry.COKE.get();
    }

    /** Draws one coke bed: its share of the coke, counted as made. Null if it's gone. */
    public static List<ItemStack> draw(ServerLevel level, Settlement s, BlockPos top, BlockPos at, double ticks) {
        if (!(level.getBlockState(at).getBlock() instanceof CokeBedBlock)) return null;
        BeehiveOvenBlockEntity k = entity(level, top);
        int give = k == null ? 0 : share(level, top, k);
        level.removeBlock(at, false);
        forget(level, top);
        if (give <= 0) return List.of();
        // The collier's hours shared over all the oven made, by mass: its coke, and what its offtakes piped off.
        Economy.made(level.getServer(), s, top, COKE, give, give * Coking.COKE_KG);
        Economy.used(level.getServer(), s, top, "minecraft:coal", give * Coking.COKE_KG / Coking.yields(1, false)[0] / Coking.COAL_KG);
        if (k != null) {
            double[] p = k.takePiped();
            String[] what = {Economy.fluid(dev.concord.sim.flows.Fluid.TAR.name()), Economy.fluid("liquor"), Economy.fluid(dev.concord.sim.flows.Fluid.COAL_GAS.name())};
            for (int i = 0; i < what.length; i++) Economy.made(level.getServer(), s, top, what[i], p[i], p[i]);
        }
        List<ItemStack> out = new ArrayList<>();
        for (int left = give; left > 0; left -= 64) out.add(new ItemStack(coke(), Math.min(64, left)));
        return out;
    }

    /** The coking coal its stockpiles have now, item id to count. */
    public static Map<String, Long> coals(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        return Charge.stocked(level, data, s, top, COALS);
    }

    /** Lays coal from the stockpiles into a cell of its charge, up to its bed: false if there's none to be had (or no room). */
    public static boolean lay(ServerLevel level, ConcordData data, Settlement s, BlockPos top, BlockPos at) {
        BlockState st = level.getBlockState(at);
        int has = st.getBlock() instanceof CoalBedBlock ? st.getValue(CoalBedBlock.LAYERS) : st.isAir() ? 0 : -1;
        int want = setting(level, top).bed() - has;
        if (has < 0 || want <= 0) return false;
        int got = 0;
        for (String kind : COALS) {
            Item item = Planting.item(kind);
            if (item == null) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, top, kind)) {
                if (got >= want) break;
                ItemStack taken = sp.extract(new ItemStack(item), want - got);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                got += taken.getCount();
            }
        }
        if (got <= 0) return false;
        level.setBlock(at, ConcordRegistry.COAL_BED.get().defaultBlockState().setValue(CoalBedBlock.LAYERS, has + got), Block.UPDATE_ALL);
        forget(level, top);
        return true;
    }

    /** How near a collier comes to the top: anywhere round the oven, down to its floor. */
    public static final double REACH = Kilns.REACH;

    /** Where a collier stands to work it: round the oven, nearest first (Kilns.destination: the same shape). */
    public static Access.Destination destination(ServerLevel level, BlockPos top) {
        return Kilns.destination(level, top);
    }

    /** What it gives: coke, and anything it has rules for. */
    public static List<String> goods(ServerLevel level, ConcordData data, BlockPos top) {
        return Charge.goods(level, data, top, COKE);
    }

    /** What it draws: coking coal. */
    public static List<String> imports(ServerLevel level, ConcordData data, BlockPos top) {
        return COALS;
    }

    public static Optional<String> problem(ServerLevel level, ConcordData data, BlockPos top) {
        String st = state(level, data, top);
        return st.equals("open") || st.equals("no_charge") || st.equals("no_flue") || st.equals("capped") || st.equals("too_big") ? Optional.of(st) : Optional.empty();
    }

    // ---- its people and its screen ----

    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos top) {
        return Kilns.worker(level, v, top);
    }

    public static dev.concord.network.BeehiveViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        BeehiveOvenBlockEntity k = entity(level, top);
        Coking.Burn b = k == null ? new Coking.Burn() : k.burn();
        Kiln.Scan scan = scan(level, top);
        Coking.Setting set = setting(level, top);
        double t = k == null ? Double.NaN : k.temperature(), w = k == null ? Double.NaN : k.walls();
        boolean lit = b.phase != Coking.Phase.UNLIT;
        Map<BlockPos, Integer> beds = beds(level, top);
        int laid = beds.values().stream().mapToInt(Integer::intValue).sum();
        int bedCount = lit ? Math.max(beds.size(), scan.chars().size()) : beds.size();
        int coal = lit ? (int) Math.round(b.coal0 / Coking.COAL_KG) : laid;
        boolean bp = k != null && k.byProduct();
        // Laid, not lit: what a hot oven gives (its coal's fixed carbon and ash, less a little burnt; a by-product oven burns none).
        boolean low = lit ? b.low : bp && set.low();
        int expect = lit ? b.items() : (int) Math.floor(Coking.yields(laid * Coking.COAL_KG, low)[0] * (bp ? 1 : 0.96) / Coking.COKE_KG);
        dev.concord.network.BeehiveViewPayload.Gas gas = dev.concord.network.BeehiveViewPayload.Gas.NONE;
        if (bp) {
            double[] y = Coking.yields(coal * Coking.COAL_KG, low);
            double[] raw = k.raw();
            double burnt = 0, kw = 0;
            for (BlockPos h : heaters(level, top)) {
                if (level.getBlockEntity(h) instanceof dev.concord.block.HeatingWallBlockEntity hw) {
                    burnt += hw.burnt();
                    kw += hw.giving() / 1000;
                }
            }
            gas = new dev.concord.network.BeehiveViewPayload.Gas(true, raw == null ? 0 : (float) (raw[0] * 1000), (float) (k.offtaken() * 1000),
                    new dev.concord.network.BeehiveViewPayload.Heating(heaters(level, top).size(), (float) (burnt * 1000), (float) kw),
                    new dev.concord.network.BeehiveViewPayload.Yield((float) y[1], (float) y[2], (float) y[3]));
        }
        List<BlockPos> leaks = new ArrayList<>();
        for (int[] o : scan.leaks()) leaks.add(top.offset(o[0], o[1], o[2]));
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(top)) workers.add(worker(level, v, top));
        float[][] h = k == null ? new float[4][0] : k.history();
        List<dev.concord.network.HeatReadingPayload.Series> chart = List.of(
                dev.concord.heat.Heat.line("beehive_inside", 0xFFE8742A, "°C", h[0], h[1]),
                dev.concord.heat.Heat.line("beehive_walls", 0xFFC9A26B, "°C", h[0], h[2]),
                dev.concord.heat.Heat.line("beehive_air", 0xFF7FB0E0, "g/s", h[0], h[3]));
        if (bp) {
            chart = new ArrayList<>(chart);
            chart.add(dev.concord.heat.Heat.line("beehive_gas", 0xFFB0E07F, "g/s", h[0], h.length > 4 ? h[4] : new float[h[0].length]));
        }
        double needs = k == null || b.phase != Coking.Phase.DONE || b.quenched ? 0 : Coking.quench(t, k.capacity());
        return new dev.concord.network.BeehiveViewPayload(top, Naming.place(level, top), new dev.concord.network.BeehiveViewPayload.Body(
                new dev.concord.network.BeehiveViewPayload.Burn(state(level, data, top), (float) b.progress(), (float) (t - 273.15), (float) (w - 273.15), set.keepGoing(), set.low()),
                new dev.concord.network.BeehiveViewPayload.Charge(bedCount, coal, expect, leaks),
                new dev.concord.network.BeehiveViewPayload.Air(scan.vents(), (float) b.gap(), opened(level, top), k != null && k.outlet(),
                        k == null ? 0 : (float) (k.air() * 1000), k == null || !k.outlet() ? Float.NaN : (float) k.draught()),
                new dev.concord.network.BeehiveViewPayload.Quench(piped(level, top), (float) water(level, top), (float) needs, b.quenched), gas,
                new dev.concord.network.StaffView.Staff(workers, 1)), Logistics.sharing(level, data, s, top), chart);
    }

    /** What a coke oven takes in and gives out (settlement/Freight). */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Beehives.imports(level, data, at);
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Beehives.goods(level, data, at);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            return java.util.Map.of(COALS.get(0), (double) short_(level, data, at));
        }
    };

    /** A coke oven's charge, as a collier works it (settlement/Charge). */
    public static final Charge CHARGE = new Charge() {
        @Override
        public java.util.List<net.minecraft.core.BlockPos> ready(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return coked(level, at);
        }

        @Override
        public int nextShare(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
            return Beehives.nextShare(level, at);
        }

        @Override
        public java.util.List<net.minecraft.world.item.ItemStack> take(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at, net.minecraft.core.BlockPos cell, double ticks) {
            return draw(level, s, at, cell, ticks);
        }

        @Override
        public java.util.List<net.minecraft.core.BlockPos> missing(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Beehives.missing(level, data, at);
        }

        @Override
        public boolean put(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at, net.minecraft.core.BlockPos cell) {
            return lay(level, data, s, at, cell);
        }

        @Override
        public String light(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            return Beehives.light(level, data, at);
        }

        @Override
        public Access.Destination destination(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
            return Beehives.destination(level, at);
        }

        @Override
        public double reach() {
            return Kilns.REACH;
        }

        @Override
        public String taking() {
            return "drawing";
        }

        @Override
        public String filling() {
            return "charging";
        }
    };
}
