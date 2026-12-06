package dev.concord.liquid;

import dev.concord.data.ConcordData;
import dev.concord.settlement.SettlementService;
import dev.concord.sim.flows.Aquifer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Map;

/**
 * The water under the ground (liquids slice 4b): each chunk's aquifer, from the seed and the land as
 * generated (not as built on), and how far wells have drawn it down (saved in ConcordData, refilled
 * in closed form for the time nobody looked). A well head reaches it through a shaft below it,
 * open down past the water's surface; pipes standing in that water draw from it.
 */
public final class Wells {
    private Wells() {
    }

    /**
     * A chunk's water: where its table is (y, m), its site, the ground over it as the world was made
     * (y), and how many metres of a real well's water each metre here stands for (Aquifer.scale: 1 but
     * in a flat world).
     */
    public record Water(double table, Aquifer.Site site, int ground, double scale) {
        /** How far down the water is from the ground as made (m). */
        public double down() {
            return ground - table;
        }
    }

    /**
     * Every chunk's water worked out this session. Asking the world's generator for a chunk's ground is
     * slow in a world of real terrain (a millisecond or so each), so the claim map's survey works its
     * chunks out on a thread of its own and shares this; a new session starts a new map, which a
     * survey still running from the last one never writes to.
     */
    private static volatile Map<String, Water> sites = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ExecutorService SURVEY = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Concord water survey");
        t.setDaemon(true);
        return t;
    });
    /** Each player's latest survey asked for: an older one still being worked out is dropped when it's done. */
    private static final Map<java.util.UUID, Integer> ASKED = new java.util.concurrent.ConcurrentHashMap<>();
    /** How deep a shaft is looked down (blocks). */
    private static final int DEPTH = 128;

    public static void clear() {
        sites = new java.util.concurrent.ConcurrentHashMap<>();
        ASKED.clear();
    }

    /** A chunk's water, worked out once a session. */
    public static Water water(ServerLevel level, ChunkPos chunk) {
        return water(sites, level, SettlementService.dimensionId(level), chunk);
    }

    /**
     * As above into a given map. Only asks the generator and the level's fixed numbers (never a chunk),
     * so it can run off the server's thread: the biome too comes from the generator, not from the
     * level, or a chunk worked out by the survey could differ at a biome's edge from one a well asked for.
     */
    private static Water water(Map<String, Water> into, ServerLevel level, String dimension, ChunkPos chunk) {
        String key = dimension + "@" + chunk.toLong();
        Water w = into.get(key);
        if (w != null) return w;
        int x = chunk.getMiddleBlockX(), z = chunk.getMiddleBlockZ();
        var source = level.getChunkSource();
        int ground = source.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, source.randomState());
        long seed = level.getSeed() ^ 0x57A7E5L;
        double u = (dev.concord.world.Noise.fbm(seed, chunk.x / 6.0, chunk.z / 6.0) + 1) / 2;
        boolean flat = dev.concord.settlement.Soils.flat(level);
        // A flat world is one biome: its wetness is made up from its seed, as its climate is, so its wells differ from place to place.
        double wet = flat ? dev.concord.settlement.Soils.made(level, x, z).humidity() : wetness(level, new BlockPos(x, Math.max(ground, level.getSeaLevel()), z));
        Aquifer.Site site = Aquifer.site(u, wet);
        double table, scale = 1;
        if (flat) {
            // Its few blocks of ground can't hold the depths real land has: the same spread, fitted into what there is.
            double least = Aquifer.site(0, 1).depth(), most = Aquifer.site(1, 0).depth(), room = Math.max(0, ground - level.getMinBuildHeight() - 2.0);
            table = ground - 0.5 - room * (site.depth() - least) / (most - least);
            // And the water a well works in, over the lowest a pipe can stand (on the bottom of the world).
            scale = Aquifer.scale(table - (level.getMinBuildHeight() + 1));
        } else {
            // Never under the bottom of the world.
            table = Math.max(level.getMinBuildHeight() + 2.5, ground - site.depth());
        }
        w = new Water(table, site, ground, scale);
        into.put(key, w);
        return w;
    }

    /** 1 by rivers, swamps and the sea; else the biome's rainfall. */
    private static double wetness(ServerLevel level, BlockPos at) {
        var source = level.getChunkSource();
        var biome = source.getGenerator().getBiomeSource().getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(at.getX()),
                net.minecraft.core.QuartPos.fromBlock(at.getY()), net.minecraft.core.QuartPos.fromBlock(at.getZ()), source.randomState().sampler());
        if (biome.is(net.minecraft.tags.BiomeTags.IS_RIVER) || biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN)
                || biome.is(net.minecraft.tags.BiomeTags.IS_BEACH) || biome.is(net.minecraft.world.level.biome.Biomes.SWAMP)
                || biome.is(net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP)) return 1;
        try {
            return Math.max(0, Math.min(1, biome.value().modifiableBiomeInfo().get().climateSettings().downfall()));
        } catch (RuntimeException e) {
            return 0.4;
        }
    }

    /**
     * Works out the ground water over the square of chunks round a player, for the claim map's survey,
     * and sends it when it's done: on its own thread, as a wide map of new ground is a second or more
     * of the generator's time. Far out only every few chunks are worked out, and always the same ones
     * (those at whole multiples of the step), so moving or zooming asks for few it hasn't already.
     */
    public static void survey(net.minecraft.server.level.ServerPlayer player, int radius) {
        int r = net.minecraft.util.Mth.clamp(radius, 1, dev.concord.network.ClaimsPayload.DEPOSIT_RADIUS);
        int step = r <= 24 ? 1 : r <= 48 ? 2 : r <= 96 ? 4 : 8;
        ServerLevel level = player.serverLevel();
        ChunkPos centre = player.chunkPosition();
        String dimension = SettlementService.dimensionId(level);
        Map<String, Water> into = sites;
        int asked = ASKED.merge(player.getUUID(), 1, Integer::sum);
        int across = dev.concord.network.WaterMapPayload.across(r, step), count = across * across, n = 2 * r + 1;
        ChunkPos[] chunks = new ChunkPos[count];
        for (int sz = 0; sz < across; sz++) {
            for (int sx = 0; sx < across; sx++) {
                int x0 = centre.x - r + sx * step, z0 = centre.z - r + sz * step;
                // The one chunk of this sample's step × step at a whole multiple of the step (the square's edge may cut it off).
                int cx = Math.min(centre.x - r + n - 1, Math.floorDiv(x0 + step - 1, step) * step);
                int cz = Math.min(centre.z - r + n - 1, Math.floorDiv(z0 + step - 1, step) * step);
                chunks[sz * across + sx] = new ChunkPos(cx, cz);
            }
        }
        SURVEY.execute(() -> {
            Water[] found = new Water[count];
            try {
                for (int i = 0; i < count; i++) {
                    if (ASKED.getOrDefault(player.getUUID(), 0) != asked || into != sites) return; // asked again since, or another session
                    found[i] = water(into, level, dimension, chunks[i]);
                }
            } catch (RuntimeException e) {
                return;
            }
            level.getServer().execute(() -> {
                if (ASKED.getOrDefault(player.getUUID(), 0) != asked || into != sites || player.hasDisconnected()) return;
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, map(level, centre, r, step, chunks, found));
            });
        });
    }

    /** The survey's answer from the chunks worked out: on the server's thread, as how far each is drawn down is saved data. */
    private static dev.concord.network.WaterMapPayload map(ServerLevel level, ChunkPos centre, int r, int step, ChunkPos[] chunks, Water[] found) {
        int count = chunks.length;
        double dLo = Double.MAX_VALUE, dHi = -Double.MAX_VALUE, rLo = Double.MAX_VALUE, rHi = -Double.MAX_VALUE;
        for (Water w : found) {
            dLo = Math.min(dLo, w.down());
            dHi = Math.max(dHi, w.down());
            rLo = Math.min(rLo, w.site().recharge());
            rHi = Math.max(rHi, w.site().recharge());
        }
        byte[] d = new byte[count], f = new byte[count], dr = new byte[count];
        for (int i = 0; i < count; i++) {
            d[i] = (byte) Math.round(255 * (dHi > dLo ? (found[i].down() - dLo) / (dHi - dLo) : 0));
            f[i] = (byte) Math.round(255 * (rHi > rLo ? (found[i].site().recharge() - rLo) / (rHi - rLo) : 0));
            dr[i] = (byte) Math.round(255 * Math.min(1, Aquifer.drop(deficit(level, chunks[i])) / Aquifer.DRAWDOWN));
        }
        return new dev.concord.network.WaterMapPayload(centre.toLong(), r, step,
                new dev.concord.network.WaterMapPayload.Scale((float) dLo, (float) dHi, (float) rLo, (float) rHi, (float) Aquifer.DRAWDOWN),
                new dev.concord.network.WaterMapPayload.Data(d, f, dr));
    }

    /** What's missing from a chunk's store now (kg). */
    public static double deficit(ServerLevel level, ChunkPos chunk) {
        ConcordData data = ConcordData.get(level.getServer());
        double[] d = data.aquifer(SettlementService.dimensionId(level), chunk.toLong());
        if (d == null) return 0;
        return Aquifer.rest(d[0], water(level, chunk).site().recharge(), (level.getGameTime() - d[1]) / 20.0);
    }

    /** Draws so much from a chunk's store (kg; less than 0 puts it back). What's refilled since it was last looked at is already in its deficit. */
    public static void draw(ServerLevel level, ChunkPos chunk, double kg) {
        double now = Aquifer.step(deficit(level, chunk), kg, water(level, chunk).site().recharge(), 0);
        ConcordData.get(level.getServer()).setAquifer(SettlementService.dimensionId(level), chunk.toLong(), now, level.getGameTime());
    }

    /** The height of the water under a chunk now (y, m). */
    public static double level(ServerLevel level, ChunkPos chunk) {
        Water w = water(level, chunk);
        return w.table() - Aquifer.drop(deficit(level, chunk)) / w.scale();
    }

    /** Whether a block leaves a shaft open: anything not a whole block (pipes, ladders, water), and pumps. */
    public static boolean open(ServerLevel level, BlockPos p) {
        var s = level.getBlockState(p);
        return !s.isCollisionShapeFullBlock(level, p) || s.getBlock() instanceof dev.concord.block.PumpBlock;
    }

    /** The lowest open cell of a well's shaft, straight down from under its head while it's open. */
    public static int bottom(ServerLevel level, BlockPos head) {
        BlockPos.MutableBlockPos p = head.below().mutable();
        int low = head.getY();
        for (int i = 0; i < DEPTH && p.getY() >= level.getMinBuildHeight() && level.isLoaded(p) && open(level, p); i++) {
            low = p.getY();
            p.move(net.minecraft.core.Direction.DOWN);
        }
        return low;
    }

    /** Whether a well's headings count: whoever claims its chunk has researched Well Sinking. */
    public static boolean sinking(ServerLevel level, BlockPos head) {
        ConcordData data = ConcordData.get(level.getServer());
        var s = data.claimOwner(SettlementService.dimensionId(level), new ChunkPos(head).toLong());
        return s.isPresent() && data.colony(s.get().colonyId())
                .map(c -> c.research().isDone(dev.concord.sim.Techs.WELL_SINKING.id())).orElse(false);
    }

    /**
     * A well's headings now, by chunk (each column's floor, y): looked for again every 10 s (none
     * without Well Sinking), through covered cells only; kept by the well head, so one into a chunk that isn't loaded still counts.
     */
    public static Map<Long, int[]> headings(ServerLevel level, BlockPos head) {
        if (!(level.getBlockEntity(head) instanceof dev.concord.block.WellBlockEntity w)) return Map.of();
        long now = level.getGameTime();
        if (w.stale(now)) {
            Map<Long, int[]> found = !sinking(level, head) ? Map.of()
                    : dev.concord.sim.flows.Headings.scan(head.getX(), head.getZ(), bottom(level, head), (x, y, z) -> {
                        BlockPos p = new BlockPos(x, y, z);
                        // Under cover only: a pit or trench open to the sky is no heading (a well head sunk
                        // in a dug-out floor once counted the whole floor, four chunks of it).
                        return level.isLoaded(p) ? open(level, p) && !level.canSeeSky(p) : null;
                    });
            w.found(found, now);
        }
        return w.headings();
    }

    /** Whether a well's shaft reaches its water: it has one, and its lowest open cell's floor is under the water's surface. */
    public static boolean reaches(ServerLevel level, BlockPos head) {
        int b = bottom(level, head);
        return b < head.getY() && b < level(level, new ChunkPos(head));
    }
}
