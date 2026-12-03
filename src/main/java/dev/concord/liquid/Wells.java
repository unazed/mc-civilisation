package dev.concord.liquid;

import dev.concord.data.ConcordData;
import dev.concord.settlement.SettlementService;
import dev.concord.sim.flows.Aquifer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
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

    /** A chunk's water: where its table is (y, m) and its site. */
    public record Water(double table, Aquifer.Site site) {
    }

    private static final Map<String, Water> SITES = new HashMap<>();
    /** How deep a shaft is looked down (blocks). */
    private static final int DEPTH = 128;

    public static void clear() {
        SITES.clear();
    }

    /** A chunk's water, worked out once a session. */
    public static Water water(ServerLevel level, ChunkPos chunk) {
        String key = SettlementService.dimensionId(level) + "@" + chunk.toLong();
        Water w = SITES.get(key);
        if (w != null) return w;
        int x = chunk.getMiddleBlockX(), z = chunk.getMiddleBlockZ();
        var source = level.getChunkSource();
        int ground = source.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, source.randomState());
        long seed = level.getSeed() ^ 0x57A7E5L;
        double u = (dev.concord.world.Noise.fbm(seed, chunk.x / 6.0, chunk.z / 6.0) + 1) / 2;
        Aquifer.Site site = Aquifer.site(u, wetness(level, new BlockPos(x, Math.max(ground, level.getSeaLevel()), z)));
        // Never under the bottom of the world: a superflat world's few blocks of dirt hold it just under the grass.
        w = new Water(Math.max(level.getMinBuildHeight() + 2.5, ground - site.depth()), site);
        SITES.put(key, w);
        return w;
    }

    /** 1 by rivers, swamps and the sea; else the biome's rainfall. */
    private static double wetness(ServerLevel level, BlockPos at) {
        var biome = level.getBiome(at);
        if (biome.is(net.minecraft.tags.BiomeTags.IS_RIVER) || biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN)
                || biome.is(net.minecraft.tags.BiomeTags.IS_BEACH) || biome.is(net.minecraft.world.level.biome.Biomes.SWAMP)
                || biome.is(net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP)) return 1;
        try {
            return Math.max(0, Math.min(1, biome.value().modifiableBiomeInfo().get().climateSettings().downfall()));
        } catch (RuntimeException e) {
            return 0.4;
        }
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

    /** How the ground under a chunk resists giving a well its water now (Pa a kg/s of a liquid this dense). */
    public static double seep(ServerLevel level, ChunkPos chunk, double density) {
        return Aquifer.seep(water(level, chunk).site(), deficit(level, chunk), density);
    }

    /** The height of the water under a chunk now (y, m). */
    public static double level(ServerLevel level, ChunkPos chunk) {
        return water(level, chunk).table() - Aquifer.drop(deficit(level, chunk));
    }

    /** Whether a block leaves a shaft open: anything not a whole block (pipes, ladders, water), and pumps. */
    private static boolean open(ServerLevel level, BlockPos p) {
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

    /** Whether a well's shaft reaches its water: it has one, and its lowest open cell's floor is under the water's surface. */
    public static boolean reaches(ServerLevel level, BlockPos head) {
        int b = bottom(level, head);
        return b < head.getY() && b < level(level, new ChunkPos(head));
    }
}
