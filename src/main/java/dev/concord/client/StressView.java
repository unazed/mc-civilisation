package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.ConcordRegistry;
import dev.concord.network.StressPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The stress view, while the tachometer is held: every part of the networks around outlined by its
 * load (green under half, yellow, orange past 80%, red past its rating), the ends of a jam flashing,
 * and the aimed part's numbers above the hotbar.
 */
public final class StressView {
    private StressView() {
    }

    private static boolean holding(Minecraft mc) {
        return mc.player != null && (mc.player.getMainHandItem().is(ConcordRegistry.TACHOMETER.get())
                || mc.player.getOffhandItem().is(ConcordRegistry.TACHOMETER.get()));
    }

    private static float[] colour(float load) {
        if (load >= 1) return new float[]{1f, 0.2f, 0.2f};
        if (load >= 0.8f) return new float[]{1f, 0.55f, 0.1f};
        if (load >= 0.5f) return new float[]{1f, 0.9f, 0.2f};
        return new float[]{0.3f, 0.9f, 0.35f};
    }

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc) {
        if (!holding(mc)) return;
        var parts = ClientState.stress();
        if (parts.isEmpty()) return;
        VertexConsumer v = buffers.getBuffer(RenderType.lines());
        for (StressPayload.Entry e : parts.values()) {
            if (!(e.load() > 0)) continue;
            float[] c = colour(e.load());
            LevelRenderer.renderLineBox(pose, v, new AABB(e.pos()).inflate(0.004), c[0], c[1], c[2], 1f);
        }
        boolean on = (System.currentTimeMillis() / 300) % 2 == 0;
        for (BlockPos p : ClientState.jams()) {
            LevelRenderer.renderLineBox(pose, v, new AABB(p).inflate(0.02), 1f, on ? 1f : 0.2f, on ? 1f : 0.2f, 1f);
        }
        buffers.endBatch(RenderType.lines());
    }

    /** The aimed part's numbers, above the hotbar. */
    static void readout(Minecraft mc) {
        if (!holding(mc) || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        StressPayload.Entry e = ClientState.stress().get(hit.getBlockPos().asLong());
        if (e == null || mc.level == null) return;
        Component name = mc.level.getBlockState(e.pos()).getBlock().getName();
        Component text = e.load() > 0
                ? Component.translatable("concord.power.look", name, Math.round(e.rpm()), Math.round(e.torque()),
                Math.round(e.load() > 0 ? e.torque() / e.load() : 0), Math.round(100 * e.load()))
                : Component.translatable("concord.power.look_unrated", name, Math.round(e.rpm()), Math.round(e.torque()));
        mc.gui.setOverlayMessage(text, false);
    }
}
