package dev.concord.steam;

import dev.concord.sim.flows.Boiler;
import dev.concord.sim.flows.BoilerShape;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The boilers of each level (steam slice 2): their fronts, and which front each block of a shell
 * belongs to, so a valve, a flue or a change nearby can find its boiler. A change to a shell block
 * has every front within reach find its shape again. Also what a boiler does to the world: its
 * safety valve's plume, and bursting.
 */
public final class Boilers {
    private Boilers() {
    }

    /** What a steam valve's reservoir starts at before its boiler's told it (K). */
    public static final double STEAM_FALLBACK = Boiler.BOILS;

    private static final Map<ResourceKey<Level>, Set<BlockPos>> FRONTS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Map<Long, BlockPos>> SHELL = new HashMap<>();
    private static final Map<ResourceKey<Level>, Map<BlockPos, Collection<BlockPos>>> CLAIMED = new HashMap<>();

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            FRONTS.clear();
            SHELL.clear();
            CLAIMED.clear();
        });
    }

    static void add(Level level, BlockPos front) {
        FRONTS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(front.immutable());
    }

    static void remove(Level level, BlockPos front) {
        Set<BlockPos> s = FRONTS.get(level.dimension());
        if (s != null) s.remove(front);
        claim(level, front, java.util.List.of());
    }

    /** A front's shell is now these blocks. */
    static void claim(Level level, BlockPos front, Collection<BlockPos> cells) {
        Map<Long, BlockPos> shell = SHELL.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        Map<BlockPos, Collection<BlockPos>> claimed = CLAIMED.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        Collection<BlockPos> was = claimed.remove(front);
        if (was != null) for (BlockPos p : was) shell.remove(p.asLong(), front);
        // Flues against a shell that came or went are built again (their walls warm its water).
        Set<BlockPos> before = was == null ? Set.of() : new HashSet<>(was), after = new HashSet<>(cells);
        if (!before.equals(after)) {
            for (BlockPos p : before) if (!after.contains(p)) dev.concord.heat.Flues.changed(level, p);
            for (BlockPos p : after) if (!before.contains(p)) dev.concord.heat.Flues.changed(level, p);
        }
        if (cells.isEmpty()) return;
        java.util.List<BlockPos> now = new java.util.ArrayList<>();
        for (BlockPos p : cells) {
            shell.put(p.asLong(), front.immutable());
            now.add(p.immutable());
        }
        claimed.put(front.immutable(), now);
    }

    /** The boiler a block of shell belongs to, or null. */
    public static BoilerBlockEntity owner(Level level, BlockPos pos) {
        Map<Long, BlockPos> shell = SHELL.get(level.dimension());
        BlockPos front = shell == null ? null : shell.get(pos.asLong());
        if (front == null || !level.isLoaded(front)) return null;
        return level.getBlockEntity(front) instanceof BoilerBlockEntity b ? b : null;
    }

    /** Whether a place is a block of some boiler's shell. */
    public static boolean shell(Level level, BlockPos pos) {
        Map<Long, BlockPos> shell = SHELL.get(level.dimension());
        return shell != null && shell.containsKey(pos.asLong());
    }

    /** A block of shell or a front set down or taken away near here: every front within reach finds its shape again. */
    public static void changed(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        Set<BlockPos> fronts = FRONTS.get(level.dimension());
        if (fronts == null) return;
        int r = BoilerShape.REACH + 1;
        for (BlockPos f : fronts) {
            if (Math.abs(f.getX() - pos.getX()) > r || Math.abs(f.getY() - pos.getY()) > r || Math.abs(f.getZ() - pos.getZ()) > r) continue;
            if (level.isLoaded(f) && level.getBlockEntity(f) instanceof BoilerBlockEntity b) b.reshape();
        }
    }

    /** What stands at a place as a boiler's part. */
    static BoilerShape.Part part(ServerLevel level, BlockPos p) {
        if (!level.isLoaded(p)) return BoilerShape.Part.NONE;
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof BoilerBlock) return BoilerShape.Part.FRONT;
        if (s.getBlock() instanceof BoilerShellBlock b) return b.part();
        // Air, or anything with nothing to bump into (a fluid, a torch), is room for water; the rest fills it.
        return s.getCollisionShape(level, p).isEmpty() ? BoilerShape.Part.NONE : BoilerShape.Part.OTHER;
    }

    /** Its safety valves let go so much steam (kg/s): a plume over each. */
    static void plume(ServerLevel level, BoilerBlockEntity b, double kgPerSecond) {
        if (b.shape() == null) return;
        int puffs = (int) Math.min(12, 2 + kgPerSecond * 40);
        for (long c : b.shape().safety()) {
            BlockPos p = BlockPos.of(c);
            level.sendParticles(ParticleTypes.CLOUD, p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, puffs, 0.1, 0.3, 0.1, 0.05);
        }
        if (level.getGameTime() % 40 < 20) {
            for (long c : b.shape().safety()) {
                level.playSound(null, BlockPos.of(c), net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 0.4f, 0.5f);
                break;
            }
        }
    }

    /**
     * It's burst: the heat it held past boiling flashes its water to steam at once. Vanilla's TNT is
     * power 4; a boiler's goes with the log of what it held (10 MJ about TNT's, a full big drum near 8).
     */
    static void burst(ServerLevel level, BoilerBlockEntity b, double joules) {
        BlockPos at = b.getBlockPos();
        float power = (float) Math.max(2, Math.min(8, 4 + 2 * Math.log10(Math.max(1, joules) / 1e7)));
        Component msg = Component.translatable("concord.boiler.burst").withStyle(ChatFormatting.RED);
        for (var pl : level.players()) if (pl.blockPosition().closerThan(at, 64)) pl.displayClientMessage(msg, false);
        double x = at.getX() + 0.5, y = at.getY() + 0.5, z = at.getZ() + 0.5;
        if (b.shape() != null && !b.shape().shell().isEmpty()) {
            // From the drum's middle, not its front.
            double sx = 0, sy = 0, sz = 0;
            for (long c : b.shape().shell()) {
                BlockPos p = BlockPos.of(c);
                sx += p.getX();
                sy += p.getY();
                sz += p.getZ();
            }
            int n = b.shape().shell().size();
            x = sx / n + 0.5;
            y = sy / n + 0.5;
            z = sz / n + 0.5;
        }
        level.removeBlock(at, false);
        level.sendParticles(ParticleTypes.CLOUD, x, y, z, 120, 2, 2, 2, 0.3);
        level.explode(null, x, y, z, power, Level.ExplosionInteraction.BLOCK);
    }
}
