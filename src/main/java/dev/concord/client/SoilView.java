package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.ConcordRegistry;
import dev.concord.network.SoilViewPayload;
import dev.concord.sim.soil.Soil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.HashMap;
import java.util.Map;

/**
 * The soil view, while the soil probe is held: the top of every settlement plot round tinted by its
 * water (tan dry, olive damp, green moist, teal wet, blue sodden), and the aimed plot's numbers above
 * the hotbar: its level and growth, what waters it, the level that holds it at, what it loses a day.
 * The tint goes where the world's lines go, so crops and blocks in front hide it.
 */
public final class SoilView {
    private SoilView() {
    }

    private static Map<Long, SoilViewPayload.Plot> plots = Map.of();
    private static long at;

    public static void set(SoilViewPayload p) {
        Map<Long, SoilViewPayload.Plot> m = new HashMap<>();
        for (SoilViewPayload.Plot plot : p.plots()) m.put(plot.pos().asLong(), plot);
        plots = m;
        at = System.currentTimeMillis();
    }

    private static boolean holding(Minecraft mc) {
        return mc.player != null && (mc.player.getMainHandItem().is(ConcordRegistry.SOIL_PROBE.get())
                || mc.player.getOffhandItem().is(ConcordRegistry.SOIL_PROBE.get()));
    }

    /** The plots, or none once they've gone stale (the probe put away). */
    private static Map<Long, SoilViewPayload.Plot> plots() {
        return System.currentTimeMillis() - at > 2000 ? Map.of() : plots;
    }

    /** What a level is called: dry 1 to 2, damp 3, moist 4 to 5 (full growth), wet 6, sodden 7. */
    private static String band(int level) {
        return level <= 2 ? "dry" : level == 3 ? "damp" : level <= Soil.MOIST + 1 ? "moist" : level == Soil.WET ? "wet" : "sodden";
    }

    private static float[] colour(int level) {
        return switch (band(level)) {
            case "dry" -> new float[]{0.85f, 0.68f, 0.40f};
            case "damp" -> new float[]{0.65f, 0.65f, 0.25f};
            case "moist" -> new float[]{0.30f, 0.85f, 0.30f};
            case "wet" -> new float[]{0.20f, 0.75f, 0.75f};
            default -> new float[]{0.25f, 0.40f, 1.00f};
        };
    }

    /** Farmland's top is 15/16 up; the tint sits just over it. */
    private static final float TOP = 15 / 16f + 0.01f, ALPHA = 0.45f;

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc) {
        if (!holding(mc)) return;
        Map<Long, SoilViewPayload.Plot> now = plots();
        if (now.isEmpty() || mc.level == null) return;
        VertexConsumer v = buffers.getBuffer(ConcordRenderTypes.FILL);
        PoseStack.Pose p = pose.last();
        for (SoilViewPayload.Plot plot : now.values()) {
            BlockPos b = plot.pos();
            // As it stands now: the client has the level as soon as it changes, the payload a second late.
            var state = mc.level.getBlockState(b);
            if (!(state.getBlock() instanceof FarmBlock)) continue;
            float[] c = colour(state.getValue(FarmBlock.MOISTURE));
            float x0 = b.getX(), z0 = b.getZ(), y = b.getY() + TOP;
            v.addVertex(p, x0, y, z0).setColor(c[0], c[1], c[2], ALPHA);
            v.addVertex(p, x0, y, z0 + 1).setColor(c[0], c[1], c[2], ALPHA);
            v.addVertex(p, x0 + 1, y, z0 + 1).setColor(c[0], c[1], c[2], ALPHA);
            v.addVertex(p, x0 + 1, y, z0).setColor(c[0], c[1], c[2], ALPHA);
        }
        buffers.endBatch(ConcordRenderTypes.FILL);
    }

    /** The aimed plot's numbers (or the plot under an aimed crop), above the hotbar. */
    static void readout(Minecraft mc) {
        if (!holding(mc) || mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos b = hit.getBlockPos();
        if (!(mc.level.getBlockState(b).getBlock() instanceof FarmBlock)) b = b.below();
        var state = mc.level.getBlockState(b);
        if (!(state.getBlock() instanceof FarmBlock)) return;
        SoilViewPayload.Plot plot = plots().get(b.asLong());
        if (plot == null) {
            mc.gui.setOverlayMessage(Component.translatable("concord.soil.not_ours"), false);
            return;
        }
        int level = state.getValue(FarmBlock.MOISTURE);
        MutableComponent line = Component.translatable("concord.soil.look", Component.translatable("concord.soil.level." + band(level)),
                level, Math.round(100 * Soil.growth(level)));
        if (plot.channel() > 0) line.append(" · ").append(Component.translatable("concord.soil.channel", plot.channel()));
        if (plot.water() > 0) line.append(" · ").append(Component.translatable("concord.soil.water", plot.water()));
        if (plot.channel() == 0 && plot.water() == 0) line.append(" · ").append(Component.translatable("concord.soil.none"));
        line.append(" · ").append(Component.translatable("concord.soil.holds", plot.held()));
        line.append(" · ").append(Component.translatable("concord.soil.loss", plot.litres()));
        mc.gui.setOverlayMessage(line, false);
    }
}
