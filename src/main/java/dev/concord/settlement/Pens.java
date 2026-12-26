package dev.concord.settlement;

import dev.concord.block.PenBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.PenViewPayload;
import dev.concord.data.EconomyData;
import dev.concord.data.VillagerRecord;
import dev.concord.network.StaffView;
import dev.concord.sim.Husbandry;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import dev.concord.sim.Timed;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pens in the world (sim/Husbandry has the rules): the ground a pen's fence encloses, looked at
 * every five seconds at most or when a block near it changes, and the animals standing on it. A
 * pen adopts what's inside: nothing is tagged, an animal is the pen's while it's on its ground.
 * Each pass its animals eat: the grazers its grass (a block goes to dirt for each feed, and grows
 * back as grass does), then all of them from its trough, which is kept in the pen's block and
 * filled by its herder from the stockpiles it draws from. Well fed, its grown cows are milked (into
 * a bucket from the stockpiles) and its sheep shorn, each in its own time (kept on the animal), and
 * its hens lay as they do; the herder goes in to them.
 */
public final class Pens {
    private Pens() {
    }

    public static boolean isPen(Level level, BlockPos pos) {
        return StructureKinds.ofController(level.getBlockState(pos).getBlock()) == StructureKinds.PEN;
    }

    /** The ground in front of a pen's block: where its ground is followed from. */
    public static BlockPos front(Level level, BlockPos pen) {
        return pen.relative(level.getBlockState(pen).getValue(PenBlock.FACING));
    }

    // ---- the ground as it stands ----

    private static boolean fence(BlockState st) {
        return st.is(BlockTags.FENCES) || st.is(BlockTags.WALLS) || st.is(BlockTags.FENCE_GATES);
    }

    /** Husbandry.World for a pen: offsets from the ground in front of its block. A gate counts shut: it's a fence either way. */
    private static int ground(ServerLevel level, BlockPos from, int x, int y, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int ax = from.getX() + x, ay = from.getY() + y, az = from.getZ() + z;
        if (!level.isLoaded(p.set(ax, ay, az))) return Husbandry.BLOCKED;
        for (int l = ay + 1; l >= ay - 4; l--) {
            BlockState st = level.getBlockState(p.set(ax, l, az));
            if (fence(st)) return Husbandry.FENCE;
            if (st.getBlock() instanceof PenBlock || !st.getFluidState().isEmpty()) return Husbandry.BLOCKED;
            VoxelShape shape = st.getCollisionShape(level, p);
            if (shape.isEmpty()) continue;
            if (shape.max(net.minecraft.core.Direction.Axis.Y) > 1.0) return Husbandry.FENCE; // anything else too tall to hop
            if (l == ay + 1) return Husbandry.BLOCKED; // a rise of two, or something at head height
            if (l == ay && !level.getBlockState(p.set(ax, ay + 2, az)).getCollisionShape(level, p).isEmpty()) return Husbandry.BLOCKED;
            return l + 1 - from.getY();
        }
        return Husbandry.BLOCKED; // a drop too far
    }

    /** A pen as last looked at: its ground and gaps in the world, and where an animal can walk out of it (null: nowhere). */
    public record Seen(Husbandry.Pen pen, List<BlockPos> ground, List<BlockPos> gaps, BlockPos wayOut) {
        /** Fenced right round, and nothing can walk out: it holds its animals. */
        public boolean holds() {
            return pen.enclosed() && wayOut == null;
        }
    }

    private static final Timed<Seen> SCANS = new Timed<>(100);
    private static final Seen NONE = new Seen(new Husbandry.Pen(List.of(), List.of(), false), List.of(), List.of(), null);

    /** How far past the pen's ground the way out is looked for, and how far apart the places tried are. */
    private static final int BEYOND = 3, APART = 3;

    /**
     * The owner's rule (2026-12-16): a pen is sound only if nothing can walk from inside it to
     * outside. The ground's own rules (Husbandry.scan) are a guess at how an animal walks; this
     * asks the game's pathfinder, as a chicken (the smallest kept, and it swims: water is no fence)
     * standing in front of the pen's block, for a walk to any of a ring of places a few blocks
     * past its ground. Fence gates are fences to it, open or shut (mixin/AnimalGateMixin). Where
     * the walk first leaves the ground, or null. Once a look (five seconds at most), a search of
     * at most a few hundred nodes.
     */
    private static BlockPos wayOut(ServerLevel level, BlockPos from, List<BlockPos> ground) {
        net.minecraft.world.entity.animal.Chicken probe = net.minecraft.world.entity.EntityType.CHICKEN.create(level);
        if (probe == null || ground.isEmpty()) return null;
        var range = probe.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE);
        if (range != null) range.setBaseValue(Husbandry.RANGE * 2 + 16);
        probe.getNavigation().setMaxVisitedNodesMultiplier(3f);
        probe.setPos(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
        probe.setOnGround(true);
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (BlockPos g : ground) {
            x0 = Math.min(x0, g.getX());
            z0 = Math.min(z0, g.getZ());
            x1 = Math.max(x1, g.getX());
            z1 = Math.max(z1, g.getZ());
        }
        x0 -= BEYOND;
        z0 -= BEYOND;
        x1 += BEYOND;
        z1 += BEYOND;
        java.util.Set<BlockPos> to = new java.util.HashSet<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                if (!edge || (x - x0 + z - z0) % APART != 0 || !level.isLoaded(new BlockPos(x, from.getY(), z))) continue;
                // Somewhere to stand there, near the pen's own height (not the top of whatever's over it: a roof, a tree).
                for (int y = from.getY() + 4; y >= from.getY() - 4; y--) {
                    BlockPos at = new BlockPos(x, y, z);
                    if (!Access.standable(level, at)) continue;
                    to.add(at);
                    break;
                }
            }
        }
        if (to.isEmpty()) return null;
        net.minecraft.world.level.pathfinder.Path path = probe.getNavigation().createPath(to, 0);
        if (path == null || !path.canReach()) return null;
        java.util.Set<Long> columns = new java.util.HashSet<>();
        for (BlockPos g : ground) columns.add(column(g.getX(), g.getZ()));
        for (int i = 0; i < path.getNodeCount(); i++) {
            BlockPos at = path.getNodePos(i);
            if (!columns.contains(column(at.getX(), at.getZ()))) return at.immutable();
        }
        return path.getTarget();
    }

    public static Seen scan(ServerLevel level, BlockPos pen) {
        if (!isPen(level, pen)) return NONE;
        return SCANS.get(SettlementService.dimensionId(level), pen.asLong(), level.getGameTime(), was -> {
            BlockPos from = front(level, pen);
            Husbandry.Pen found = Husbandry.scan((x, y, z) -> ground(level, from, x, y, z));
            List<BlockPos> ground = new ArrayList<>(), gaps = new ArrayList<>();
            for (int[] c : found.ground()) ground.add(from.offset(c[0], c[1], c[2]));
            for (int[] c : found.gaps()) gaps.add(from.offset(c[0], c[1], c[2]));
            return new Seen(found, List.copyOf(ground), List.copyOf(gaps), found.enclosed() ? wayOut(level, from, ground) : null);
        });
    }

    public static void forget(Level level, BlockPos pen) {
        SCANS.forget(SettlementService.dimensionId(level), pen.asLong());
    }

    /** A block changed: any pen near enough to have it in its fence looks again. */
    public static void touched(Level level, BlockPos pos) {
        int r = Husbandry.RANGE + 3;
        SCANS.forgetIf(SettlementService.dimensionId(level), p -> {
            BlockPos s = BlockPos.of(p);
            return Math.abs(s.getX() - pos.getX()) <= r && Math.abs(s.getZ() - pos.getZ()) <= r;
        });
    }

    /** "none" (nowhere to stand in front of it), "open", "way_out" (fenced, and an animal can still walk out), or "pen". */
    public static String state(ServerLevel level, BlockPos pen) {
        Seen seen = scan(level, pen);
        Husbandry.Pen p = seen.pen();
        return p.open() ? "open" : p.ground().isEmpty() ? "none" : seen.wayOut() != null ? "way_out" : "pen";
    }

    // ---- its animals ----

    /** The animals standing on a pen's ground, by kind, in Husbandry's order (kinds it has none of left out). Empty while it's open. */
    public static Map<Husbandry.Kind, List<Animal>> herd(ServerLevel level, BlockPos pen) {
        Seen seen = scan(level, pen);
        Map<Husbandry.Kind, List<Animal>> out = new LinkedHashMap<>();
        if (!seen.holds()) return out;
        Map<Long, Integer> heights = new HashMap<>();
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (BlockPos g : seen.ground()) {
            heights.put(column(g.getX(), g.getZ()), g.getY());
            x0 = Math.min(x0, g.getX());
            y0 = Math.min(y0, g.getY());
            z0 = Math.min(z0, g.getZ());
            x1 = Math.max(x1, g.getX());
            y1 = Math.max(y1, g.getY());
            z1 = Math.max(z1, g.getZ());
        }
        Map<Husbandry.Kind, List<Animal>> by = new HashMap<>();
        for (Animal a : level.getEntitiesOfClass(Animal.class, new AABB(x0 - 1, y0 - 1, z0 - 1, x1 + 2, y1 + 3, z1 + 2), Animal::isAlive)) {
            Livestock.Stock stock = Livestock.of(level, a.getType());
            Integer h = under(heights, a);
            if (stock == null || h == null || Math.abs(a.getBlockY() - h) > 2) continue;
            by.computeIfAbsent(stock.kind(), k -> new ArrayList<>()).add(a);
        }
        by.keySet().stream().sorted(Husbandry.ORDER).forEach(k -> out.put(k, by.get(k)));
        return out;
    }

    /**
     * The height of the ground an animal's on, or null. A small one pressed to the fence has its middle in the fence's own
     * block: it's on the ground at whichever side of the fence it's on.
     */
    private static Integer under(Map<Long, Integer> heights, Animal a) {
        int x = a.getBlockX(), z = a.getBlockZ();
        Integer h = heights.get(column(x, z));
        if (h != null) return h;
        int dx = a.getX() - x > 0.5 ? 1 : -1, dz = a.getZ() - z > 0.5 ? 1 : -1;
        h = heights.get(column(x + dx, z));
        if (h == null) h = heights.get(column(x, z + dz));
        return h != null ? h : heights.get(column(x + dx, z + dz));
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    /** A herd's heads by kind: {grown, young}. */
    private static Map<Husbandry.Kind, int[]> heads(Map<Husbandry.Kind, List<Animal>> herd) {
        Map<Husbandry.Kind, int[]> out = new LinkedHashMap<>();
        herd.forEach((kind, animals) -> {
            int young = 0;
            for (Animal a : animals) if (a.isBaby()) young++;
            out.put(kind, new int[]{animals.size() - young, young});
        });
        return out;
    }

    // ---- feeding ----

    /** The longest a meal covers: a pen that was out of sight a while isn't starved for it. */
    private static final int MOST_AWAY = 600;
    /** A herder puts in so many at a time, each armful taking so long. */
    public static final int ARMFUL = 8;
    public static final double FILL_TICKS = 40;

    /** Nothing's grazed in winter, where there are seasons. */
    public static boolean winter(ServerLevel level) {
        return dev.concord.compat.Seasons.present() && dev.concord.compat.Seasons.date(level).month() >= dev.concord.sim.Calendar.MONTHS * 3 / 4;
    }

    /** The grass a pen's ground is: the blocks stood on. */
    public static List<BlockPos> grass(ServerLevel level, BlockPos pen) {
        List<BlockPos> out = new ArrayList<>();
        Seen seen = scan(level, pen);
        if (!seen.holds()) return out;
        for (BlockPos g : seen.ground()) if (level.getBlockState(g.below()).is(Blocks.GRASS_BLOCK)) out.add(g.below());
        return out;
    }

    /** A settlement's pens feed their animals (the settlement's pass: TickSchedule). */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos pen : Structures.of(level, data, s, StructureKinds.PEN)) if (level.isLoaded(pen)) feed(level, data, pen);
    }

    /**
     * The time since a pen's animals last ate: each kind eats (Husbandry.eat), the grazers the grass
     * first, in the kinds' order; grass eaten turns blocks of it to dirt, one a feed.
     */
    public static void feed(ServerLevel level, ConcordData data, BlockPos pen) {
        String dim = SettlementService.dimensionId(level);
        Map<Husbandry.Kind, List<Animal>> herd = herd(level, pen);
        if (herd.isEmpty() && data.penOf(dim, pen) == null) return;
        ConcordData.Pen kept = data.pen(dim, pen);
        long now = level.getGameTime();
        double days = kept.ate == 0 ? 0 : Math.min(now - kept.ate, MOST_AWAY) / 24000.0;
        kept.ate = now;
        kept.fed.keySet().removeIf(id -> herd.keySet().stream().noneMatch(k -> k.id().equals(id)));
        List<BlockPos> grass = winter(level) ? new ArrayList<>() : grass(level, pen);
        double left = Math.max(0, grass.size() - kept.grazed);
        for (Map.Entry<Husbandry.Kind, int[]> e : heads(herd).entrySet()) {
            Husbandry.Kind kind = e.getKey();
            double held = 0;
            for (String f : kind.fodder()) held += kept.fodder.getOrDefault(f, 0.0);
            Husbandry.Meal m = Husbandry.eat(kind, e.getValue()[0], e.getValue()[1], days, kept.fed.getOrDefault(kind.id(), 1.0), left, held);
            left -= m.grass();
            kept.grazed += m.grass();
            double take = m.fodder();
            for (String f : kind.fodder()) {
                double has = kept.fodder.getOrDefault(f, 0.0), n = Math.min(has, take);
                if (n <= 0) continue;
                take -= n;
                if (has - n < 1e-6) kept.fodder.remove(f);
                else kept.fodder.put(f, has - n);
            }
            kept.fed.put(kind.id(), m.fed());
            for (Animal a : herd.get(kind)) if (!a.getPersistentData().contains(SINCE)) a.getPersistentData().putLong(SINCE, now);
            // A hen that's short doesn't lay: her egg is put off while she is.
            if (kind == Husbandry.CHICKEN && m.fed() < Husbandry.WELL) {
                for (Animal a : herd.get(kind)) if (a instanceof net.minecraft.world.entity.animal.Chicken c) c.eggTime = Math.max(c.eggTime, 1200);
            }
        }
        while (kept.grazed >= 1 && !grass.isEmpty()) {
            level.setBlockAndUpdate(grass.remove(level.random.nextInt(grass.size())), Blocks.DIRT.defaultBlockState());
            kept.grazed -= 1;
        }
        if (grass.isEmpty()) kept.grazed = 0;
        data.penChanged();
    }

    // ---- the trough ----

    private static Map<String, Double> held(ServerLevel level, ConcordData data, BlockPos pen) {
        ConcordData.Pen kept = data.penOf(SettlementService.dimensionId(level), pen);
        return kept == null ? Map.of() : kept.fodder;
    }

    /** The trough's shares for the animals it has now. */
    public static List<Husbandry.Trough> troughs(ServerLevel level, ConcordData data, BlockPos pen) {
        return Husbandry.troughs(heads(herd(level, pen)), held(level, data, pen));
    }

    /** Whether it's time to fill it: one of its shares is under a day. */
    public static boolean low(ServerLevel level, ConcordData data, BlockPos pen) {
        for (Husbandry.Trough t : troughs(level, data, pen)) if (t.low()) return true;
        return false;
    }

    /** Whether it takes another item of something. */
    public static boolean room(ServerLevel level, ConcordData data, BlockPos pen) {
        for (Husbandry.Trough t : troughs(level, data, pen)) if (t.room() >= 1) return true;
        return false;
    }

    /** Whether the stockpiles it draws from hold something it has room for. */
    public static boolean stocked(ServerLevel level, ConcordData data, Settlement s, BlockPos pen) {
        List<String> wanted = new ArrayList<>();
        for (Husbandry.Trough t : troughs(level, data, pen)) if (t.room() >= 1) wanted.addAll(t.fodder());
        return !Charge.stocked(level, data, s, pen, wanted).isEmpty();
    }

    /** An armful of fodder from the stockpiles into the trough, for the share that's shortest: false if there was none to be had. */
    public static boolean fill(ServerLevel level, ConcordData data, Settlement s, BlockPos pen) {
        List<Husbandry.Trough> shares = new ArrayList<>(troughs(level, data, pen));
        shares.sort(java.util.Comparator.comparingDouble(t -> t.held() / t.daily()));
        for (Husbandry.Trough t : shares) {
            int want = (int) Math.min(ARMFUL, Math.floor(t.room()));
            if (want <= 0) continue;
            for (String f : t.fodder()) {
                Item item = Planting.item(f);
                if (item == null) continue;
                for (Stockpile sp : Logistics.sources(level, data, s, pen, f)) {
                    ItemStack taken = sp.extract(new ItemStack(item), want);
                    if (taken.isEmpty()) continue;
                    Economy.drew(level.getServer(), s, taken, taken.getCount(), EconomyData.USE);
                    Economy.used(level.getServer(), s, pen, f, taken.getCount());
                    data.pen(SettlementService.dimensionId(level), pen).fodder.merge(f, (double) taken.getCount(), Double::sum);
                    data.penChanged();
                    return true;
                }
            }
        }
        return false;
    }

    /** A pen's block is going: what was in its trough drops there. */
    public static void spill(ServerLevel level, BlockPos pen) {
        held(level, ConcordData.get(level.getServer()), pen).forEach((f, n) -> {
            Item item = Planting.item(f);
            if (item != null && n >= 1) net.minecraft.world.level.block.Block.popResource(level, pen, new ItemStack(item, (int) Math.floor(n)));
        });
    }

    // ---- what they give ----

    public static final String BUCKET = "minecraft:bucket", MILK = "minecraft:milk_bucket", EGG = "minecraft:egg";
    /** When it was last milked or shorn (game time), kept on the animal itself. */
    private static final String MILKED = "concord_milked", SHORN = "concord_shorn";
    /** How long milking a cow and shearing a sheep take, and how near the herder has to stand to the animal (it wanders while they walk). */
    public static final double MILK_TICKS = 100, SHEAR_TICKS = 100, HAND = 3.5;

    private static boolean well(ServerLevel level, ConcordData data, BlockPos pen, Husbandry.Kind kind) {
        ConcordData.Pen kept = data.penOf(SettlementService.dimensionId(level), pen);
        return kept == null || kept.fed.getOrDefault(kind.id(), 1.0) >= Husbandry.WELL;
    }

    private static boolean again(Animal a, String key, long every, long now) {
        net.minecraft.nbt.CompoundTag tag = a.getPersistentData();
        return Husbandry.again(tag.contains(key) ? tag.getLong(key) : null, now, every);
    }

    private static final ItemStack SHEARS = new ItemStack(net.minecraft.world.item.Items.SHEARS);

    /** The grown animals to milk now (Livestock.MILKED: cows, goats): well fed, and it's their time again. */
    public static List<Animal> toMilk(ServerLevel level, ConcordData data, BlockPos pen) {
        return due(level, data, pen, Livestock.Stock::milked, a -> again(a, MILKED, Husbandry.MILK_EVERY, level.getGameTime()));
    }

    /** The grown animals to shear now: well fed, their time again, and the wool grown back (the animal says). */
    public static List<Animal> toShear(ServerLevel level, ConcordData data, BlockPos pen) {
        return due(level, data, pen, Livestock.Stock::shorn, a -> again(a, SHORN, Husbandry.SHEAR_EVERY, level.getGameTime())
                && a instanceof net.neoforged.neoforge.common.IShearable w && w.isShearable(null, SHEARS, level, a.blockPosition()));
    }

    private static List<Animal> due(ServerLevel level, ConcordData data, BlockPos pen, java.util.function.Predicate<Livestock.Stock> gives,
                                    java.util.function.Predicate<Animal> now) {
        List<Animal> out = new ArrayList<>();
        herd(level, pen).forEach((kind, animals) -> {
            if (!well(level, data, pen, kind)) return;
            for (Animal a : animals) if (!a.isBaby() && gives.test(Livestock.of(level, a.getType())) && now.test(a)) out.add(a);
        });
        return out;
    }

    private static <E extends net.minecraft.world.entity.Entity> E nearest(List<E> them, BlockPos at, double within) {
        E best = null;
        double bestD = within * within;
        for (E e : them) {
            double d = e.distanceToSqr(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            if (d <= bestD) {
                best = e;
                bestD = d;
            }
        }
        return best;
    }

    /**
     * Where to stand by something inside the pen: the ground it's on and the ground round it. Its
     * key is the pen's front, whatever it's by: a herder who can't get in leaves all of the inside
     * alone a while, not an animal at a time (each try is a whole search).
     */
    public static Access.Destination beside(ServerLevel level, BlockPos pen, BlockPos cell) {
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos g : scan(level, pen).ground()) {
            if (Math.abs(g.getX() - cell.getX()) <= 1 && Math.abs(g.getZ() - cell.getZ()) <= 1 && Math.abs(g.getY() - cell.getY()) <= 1
                    && Access.standable(level, g)) spots.add(g);
        }
        return spots.isEmpty() ? null : new Access.Destination(front(level, pen), List.of(cell.immutable()), List.copyOf(spots));
    }

    /**
     * Milks the animal that's ready nearest where the herder stands, into a bucket from the stockpiles
     * the pen draws from: the bucket of milk; nothing if there was no bucket; null if none's near enough any more.
     */
    public static List<ItemStack> milk(ServerLevel level, ConcordData data, Settlement s, BlockPos pen, BlockPos at) {
        Animal cow = nearest(toMilk(level, data, pen), at, HAND);
        if (cow == null) return null;
        for (Stockpile sp : Logistics.sources(level, data, s, pen, BUCKET)) {
            ItemStack taken = sp.extract(new ItemStack(net.minecraft.world.item.Items.BUCKET), 1);
            if (taken.isEmpty()) continue;
            Economy.drew(level.getServer(), s, taken, taken.getCount(), EconomyData.USE);
            cow.getPersistentData().putLong(MILKED, level.getGameTime());
            cow.playSound(cow instanceof net.minecraft.world.entity.animal.goat.Goat ? net.minecraft.sounds.SoundEvents.GOAT_MILK
                    : net.minecraft.sounds.SoundEvents.COW_MILK, 1f, 1f);
            Economy.made(level.getServer(), s, pen, MILK, 1, MILK_TICKS);
            return List.of(new ItemStack(net.minecraft.world.item.Items.MILK_BUCKET));
        }
        return List.of();
    }

    /**
     * Shears the animal that's ready nearest where the herder stands: a sheep's wool (vanilla's 1 to 3, in its colour), or
     * whatever another kind says its shearing gives; null if none's near enough any more.
     */
    public static List<ItemStack> shear(ServerLevel level, ConcordData data, Settlement s, BlockPos pen, BlockPos at) {
        Animal a = nearest(toShear(level, data, pen), at, HAND);
        if (a == null) return null;
        if (!(a instanceof net.minecraft.world.entity.animal.Sheep sheep)) {
            List<ItemStack> got = new ArrayList<>(((net.neoforged.neoforge.common.IShearable) a).onSheared(null, SHEARS.copy(), level, a.blockPosition()));
            got.removeIf(ItemStack::isEmpty);
            a.getPersistentData().putLong(SHORN, level.getGameTime());
            for (ItemStack i : got) Economy.made(level.getServer(), s, pen, Planting.id(i.getItem()), i.getCount(), SHEAR_TICKS / got.size());
            return got;
        }
        Item wool = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(sheep.getColor().getName() + "_wool"));
        int n = 1 + level.random.nextInt(3);
        sheep.setSheared(true);
        sheep.getPersistentData().putLong(SHORN, level.getGameTime());
        sheep.playSound(net.minecraft.sounds.SoundEvents.SHEEP_SHEAR, 1f, 1f);
        Economy.made(level.getServer(), s, pen, Planting.id(wool), n, SHEAR_TICKS);
        return List.of(new ItemStack(wool, n));
    }

    private static boolean egg(ItemStack it) {
        return it.is(net.neoforged.neoforge.common.Tags.Items.EGGS);
    }

    /** The eggs lying on a pen's ground, of any bird. */
    public static List<net.minecraft.world.entity.item.ItemEntity> lying(ServerLevel level, BlockPos pen) {
        Seen seen = scan(level, pen);
        if (seen.ground().isEmpty()) return List.of();
        java.util.Set<Long> columns = new java.util.HashSet<>();
        AABB box = null;
        for (BlockPos g : seen.ground()) {
            columns.add(column(g.getX(), g.getZ()));
            box = box == null ? new AABB(g) : box.minmax(new AABB(g));
        }
        return level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box.inflate(0, 2, 0),
                e -> e.isAlive() && egg(e.getItem()) && columns.contains(column(e.getBlockX(), e.getBlockZ())));
    }

    /** How many eggs lie on its ground. */
    public static int eggs(ServerLevel level, BlockPos pen) {
        int n = 0;
        for (net.minecraft.world.entity.item.ItemEntity e : lying(level, pen)) n += e.getItem().getCount();
        return n;
    }

    /** Picks up the eggs lying within reach of where the herder stands, as many as they've room for. */
    public static List<ItemStack> gather(ServerLevel level, ConcordData data, Settlement s, BlockPos pen, BlockPos at, int room) {
        int got = 0;
        Map<Item, Integer> eggs = new LinkedHashMap<>();
        for (net.minecraft.world.entity.item.ItemEntity e : lying(level, pen)) {
            if (got >= room || e.distanceToSqr(at.getX() + 0.5, at.getY(), at.getZ() + 0.5) > HAND * HAND) continue;
            int n = Math.min(room - got, e.getItem().getCount());
            eggs.merge(e.getItem().getItem(), n, Integer::sum);
            e.getItem().shrink(n);
            if (e.getItem().isEmpty()) e.discard();
            got += n;
        }
        List<ItemStack> out = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : eggs.entrySet()) {
            Economy.made(level.getServer(), s, pen, Planting.id(e.getKey()), e.getValue(), 20.0 * e.getValue() / got);
            out.add(new ItemStack(e.getKey(), e.getValue()));
        }
        return out;
    }

    // ---- how many are kept ----

    /** When an animal was first seen in a pen (game time), kept on it: the longest kept go first. */
    private static final String SINCE = "concord_since";
    /** How long pairing two off and slaughtering one take; a pairing costs each of the two one of its fodder. */
    public static final double PAIR_TICKS = 60, CULL_TICKS = 100;
    /** What a slaughter can come to (a cow's three beef and two leather): hands want room for it. */
    public static final int CARCASS = 5;

    /** How many of a kind a pen's told to keep, or Husbandry.AS_IS. */
    public static int keep(ServerLevel level, ConcordData data, BlockPos pen, Husbandry.Kind kind) {
        ConcordData.Pen kept = data.penOf(SettlementService.dimensionId(level), pen);
        return kept == null ? Husbandry.AS_IS : kept.keep.getOrDefault(kind.id(), Husbandry.AS_IS);
    }

    private static double fodderFor(ServerLevel level, ConcordData data, BlockPos pen, Husbandry.Kind kind) {
        double held = 0;
        for (String f : kind.fodder()) held += held(level, data, pen).getOrDefault(f, 0.0);
        return held;
    }

    /** The grown animals to pair off now: of a kind under its number, well fed, with two of its fodder in the trough, and two of them ready. */
    public static List<Animal> suitors(ServerLevel level, ConcordData data, BlockPos pen) {
        List<Animal> out = new ArrayList<>();
        herd(level, pen).forEach((kind, animals) -> {
            int young = 0;
            List<Animal> ready = new ArrayList<>();
            for (Animal a : animals) {
                if (a.isBaby()) young++;
                else if (a.getAge() == 0 && !a.isInLove()) ready.add(a);
            }
            if (ready.size() >= 2 && Husbandry.breeds(animals.size() - young, young, keep(level, data, pen, kind))
                    && well(level, data, pen, kind) && fodderFor(level, data, pen, kind) >= 2) out.addAll(ready);
        });
        return out;
    }

    /** Pairs off the one nearest where the herder stands with the nearest other of its kind, each fed one of its fodder from the trough. */
    public static boolean pair(ServerLevel level, ConcordData data, BlockPos pen, BlockPos at) {
        List<Animal> suitors = suitors(level, data, pen);
        Animal one = nearest(suitors, at, HAND);
        if (one == null) return false;
        Livestock.Stock stock = Livestock.of(level, one.getType());
        Husbandry.Kind kind = stock == null ? null : stock.kind();
        List<Animal> others = new ArrayList<>();
        for (Animal a : suitors) if (a != one && a.getType() == one.getType()) others.add(a);
        Animal other = nearest(others, one.blockPosition(), 64);
        if (kind == null || other == null) return false;
        ConcordData.Pen kept = data.pen(SettlementService.dimensionId(level), pen);
        double take = 2;
        for (String f : kind.fodder()) {
            double has = kept.fodder.getOrDefault(f, 0.0), n = Math.min(has, take);
            if (n <= 0) continue;
            take -= n;
            if (has - n < 1e-6) kept.fodder.remove(f);
            else kept.fodder.put(f, has - n);
        }
        data.penChanged();
        one.setInLove(null);
        other.setInLove(null);
        return true;
    }

    /** The grown animals over their kind's number, the longest kept first. */
    public static List<Animal> surplus(ServerLevel level, ConcordData data, BlockPos pen) {
        List<Animal> out = new ArrayList<>();
        herd(level, pen).forEach((kind, animals) -> {
            List<Animal> grown = new ArrayList<>();
            for (Animal a : animals) if (!a.isBaby()) grown.add(a);
            int n = Husbandry.culled(grown.size(), animals.size() - grown.size(), keep(level, data, pen, kind));
            if (n <= 0) return;
            grown.sort(java.util.Comparator.comparingLong(a -> a.getPersistentData().contains(SINCE) ? a.getPersistentData().getLong(SINCE) : Long.MAX_VALUE));
            out.addAll(grown.subList(0, n));
        });
        return out;
    }

    /** Slaughters the surplus animal nearest where the herder stands: what it drops (its own loot), or null if none's near enough any more. */
    public static List<ItemStack> cull(ServerLevel level, ConcordData data, Settlement s, BlockPos pen, BlockPos at) {
        Animal a = nearest(surplus(level, data, pen), at, HAND);
        if (a == null) return null;
        net.minecraft.world.level.storage.loot.LootParams params = new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY, a)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, a.position())
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.DAMAGE_SOURCE, level.damageSources().generic())
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.ENTITY);
        List<ItemStack> drops = new ArrayList<>(level.getServer().reloadableRegistries().getLootTable(a.getLootTable()).getRandomItems(params));
        drops.removeIf(ItemStack::isEmpty);
        int total = 0;
        for (ItemStack d : drops) total += d.getCount();
        for (ItemStack d : drops) Economy.made(level.getServer(), s, pen, Planting.id(d.getItem()), d.getCount(), CULL_TICKS * d.getCount() / Math.max(1, total));
        a.playSound(net.minecraft.sounds.SoundEvents.GENERIC_DEATH, 1f, 1f);
        a.discard();
        return drops;
    }

    /** A change from the pen's screen: a kind's number kept a step up or down (from how many it has, the first time). */
    public static void act(net.minecraft.server.level.ServerPlayer player, dev.concord.network.PenPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.pen().getCenter()) > 16 * 16) return;
        if (!(level.getBlockState(p.pen()).getBlock() instanceof PenBlock)) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Settlement s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.pen())).filter(st -> SettlementService.canBuild(player, data, st)).orElse(null);
        if (s == null) return;
        Livestock.Stock stock = Livestock.byId(level, p.kind());
        if (stock == null) return;
        Husbandry.Kind kind = stock.kind();
        int now = keep(level, data, p.pen(), kind);
        if (now == Husbandry.AS_IS) now = herd(level, p.pen()).getOrDefault(kind, List.of()).size();
        data.pen(dim, p.pen()).keep.put(kind.id(), Math.max(0, Math.min(Husbandry.MOST_KEPT, now + p.step())));
        data.penChanged();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, view(level, data, s, p.pen()));
    }

    /** Whether it holds any that are milked. */
    private static boolean milked(ServerLevel level, BlockPos pen) {
        for (Husbandry.Kind k : herd(level, pen).keySet()) if (Livestock.byId(level, k.id()).milked()) return true;
        return false;
    }

    /** What so many grown ones of a kind give a day while well fed, or null. */
    private static Husbandry.Gives gives(ServerLevel level, Husbandry.Kind kind, int grown) {
        if (Husbandry.byId(kind.id()) != null) return Husbandry.gives(kind, grown);
        Livestock.Stock stock = Livestock.byId(level, kind.id());
        // As a cow's milk and a sheep's wool.
        return stock.milked() ? Husbandry.gives(Husbandry.COW, grown) : stock.shorn() ? Husbandry.gives(Husbandry.SHEEP, grown) : null;
    }

    /** When a pen's herder last found no way in to its animals (game time, by dimension and pen): its screen says so for a while. */
    private static final Map<String, Long> SHUT_OUT = new HashMap<>();

    public static void shutOut(ServerLevel level, BlockPos pen) {
        SHUT_OUT.put(SettlementService.dimensionId(level) + pen.asLong(), level.getGameTime());
    }

    private static boolean shutOutNow(ServerLevel level, BlockPos pen) {
        Long at = SHUT_OUT.get(SettlementService.dimensionId(level) + pen.asLong());
        return at != null && level.getGameTime() >= at && level.getGameTime() - at <= 700;
    }

    /**
     * What a pen takes in and gives (settlement/Freight): the fodder of the animals it has, short by
     * what its trough has room for, and a bucket a cow to milk; it gives milk, the wool of its
     * sheep's colours and eggs, by what it holds.
     */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public List<String> imports(ServerLevel level, ConcordData data, BlockPos at) {
            List<String> out = new ArrayList<>();
            for (Husbandry.Trough t : troughs(level, data, at)) for (String f : t.fodder()) if (!out.contains(f)) out.add(f);
            if (milked(level, at)) out.add(BUCKET);
            return out;
        }

        @Override
        public Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
            Map<String, Double> out = new HashMap<>();
            for (Husbandry.Trough t : troughs(level, data, at)) out.merge(t.fodder().get(0), t.room(), Double::sum);
            int cows = toMilk(level, data, at).size();
            if (cows > 0) out.put(BUCKET, (double) cows);
            return out;
        }

        @Override
        public List<String> goods(ServerLevel level, ConcordData data, BlockPos at) {
            java.util.Set<String> out = new java.util.LinkedHashSet<>();
            Map<Husbandry.Kind, List<Animal>> herd = herd(level, at);
            if (milked(level, at)) out.add(MILK);
            for (Animal a : herd.getOrDefault(Husbandry.SHEEP, List.of())) {
                if (a instanceof net.minecraft.world.entity.animal.Sheep sheep) out.add("minecraft:" + sheep.getColor().getName() + "_wool");
            }
            if (herd.containsKey(Husbandry.CHICKEN)) out.add(EGG);
            for (Husbandry.Kind kind : herd.keySet()) if (keep(level, data, at, kind) != Husbandry.AS_IS) out.addAll(Livestock.byId(level, kind.id()).carcass());
            out.addAll(new java.util.TreeSet<>(data.rulesOf(SettlementService.dimensionId(level), at).keySet()));
            return new ArrayList<>(out);
        }
    };

    // ---- its herder ----

    /** Where a herder stands to work it: round its block, nearest first. */
    public static Access.Destination destination(ServerLevel level, BlockPos pen) {
        List<BlockPos> spots = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos c = pen.offset(dx, dy, dz);
                    if (Access.standable(level, c)) spots.add(c);
                }
            }
        }
        spots.sort(java.util.Comparator.comparingDouble(c -> c.distSqr(pen)));
        return spots.isEmpty() ? null : new Access.Destination(pen.immutable(), List.of(pen.immutable()), List.copyOf(spots));
    }

    /** The pen a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isPen(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isPen(level, p)) return p;
        return null;
    }

    public static String status(ServerLevel level, VillagerRecord v, BlockPos pen) {
        if (!pen.equals(Shifts.workingAt(level, v))) return "concord.herder.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.herder." + (s == null ? "waiting" : s);
    }

    public static StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos pen) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new FarmViewPayload.Held(item, n)));
        return new StaffView.Worker(v.name(), Techs.skill(v.worked(Professions.HERDER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, pen), new FarmViewPayload.Hands(dev.concord.ConcordConfig.FARM_CARRY.get(), held));
    }

    // ---- the Buildings page, the screen ----

    static final KindRules.Standing STANDING = (level, data, s, c, homes) -> {
        Seen seen = scan(level, c);
        if (seen.pen().open()) return new KindRules.Status("pen_open", false);
        if (seen.wayOut() != null) return new KindRules.Status("pen_way_out", false);
        if (seen.ground().isEmpty()) return new KindRules.Status("pen_none", false);
        int animals = 0;
        for (List<Animal> l : herd(level, c).values()) animals += l.size();
        return new KindRules.Status("pen|" + animals, true);
    };

    public static PenViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos pen) {
        Seen seen = scan(level, pen);
        String dim = SettlementService.dimensionId(level);
        ConcordData.Pen kept = data.penOf(dim, pen);
        List<PenViewPayload.Row> rows = new ArrayList<>();
        heads(herd(level, pen)).forEach((kind, n) -> {
            Husbandry.Gives gives = gives(level, kind, n[0]);
            rows.add(new PenViewPayload.Row(kind.id(), new PenViewPayload.Heads(n[0], n[1], keep(level, data, pen, kind)), kept == null ? 1 : kept.fed.getOrDefault(kind.id(), 1.0),
                    new PenViewPayload.Diet(Husbandry.daily(kind, n[0], n[1]), kind.grazes(), kind.fodder()), gives == null ? PenViewPayload.Yield.NONE : new PenViewPayload.Yield(gives.what(), gives.daily())));
        });
        String wants = low(level, data, pen) && !stocked(level, data, s, pen) ? "no_fodder" : shutOutNow(level, pen) ? "no_way_in"
                : !toMilk(level, data, pen).isEmpty() && Economy.stock(level, data, s).getOrDefault(BUCKET, 0L) <= 0 ? "no_bucket" : "";
        List<FarmViewPayload.Held> trough = new ArrayList<>();
        new java.util.TreeMap<>(held(level, data, pen)).forEach((item, n) -> {
            if (n >= 0.5) trough.add(new FarmViewPayload.Held(item, (int) Math.round(n)));
        });
        double holds = 0;
        for (Husbandry.Trough t : troughs(level, data, pen)) holds += Husbandry.TROUGH_DAYS * t.daily();
        List<StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(pen)) workers.add(worker(level, v, pen));
        return new PenViewPayload(pen, new FarmViewPayload.Place(s.name(), data.structureName(dim, pen)),
                new PenViewPayload.Body(state(level, pen), seen.wayOut() == null ? seen.gaps() : List.of(seen.wayOut()), seen.ground().size(), rows),
                new PenViewPayload.Feed(grass(level, pen).size(), winter(level), trough, (int) Math.round(holds), wants),
                new StaffView.Staff(workers, Crew.PEN.wanted(level, data, pen)), Logistics.sharing(level, data, s, pen));
    }
}
