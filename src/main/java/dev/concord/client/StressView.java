package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.ConcordRegistry;
import dev.concord.network.StressPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The stress view, while the tachometer is held: a wide line through the middles of every two
 * joined parts of the networks around, coloured by load from one end to the other (green, yellow by
 * half, orange by 80%, red past the rating; grey for a part that can't break), a jam's link
 * flashing, each nearby link's use of its rating written over its middle, and the aimed part's
 * numbers above the hotbar. Drawn through everything.
 */
public final class StressView {
    private StressView() {
    }

    /** What the labels show: load, speed, torque, power. Sneak and hit with the tachometer to cycle. */
    private static final String[] MODES = {"load", "speed", "torque", "power"};
    private static int mode;

    public static void cycle(Minecraft mc) {
        mode = (mode + 1) % MODES.length;
        mc.gui.setOverlayMessage(Component.translatable("concord.power.showing",
                Component.translatable("concord.power.mode." + MODES[mode])), false);
    }

    /** The network under the crosshair (its parts), or null when it's on none: that one's drawn fully, the rest faint. */
    private static java.util.Set<Long> focus(Minecraft mc, java.util.Map<Long, StressPayload.Entry> parts) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        long start = hit.getBlockPos().asLong();
        if (!parts.containsKey(start)) return null;
        java.util.Map<Long, java.util.List<Long>> adj = new java.util.HashMap<>();
        for (StressPayload.Link l : ClientState.stressLinks()) {
            adj.computeIfAbsent(l.a().asLong(), k -> new java.util.ArrayList<>()).add(l.b().asLong());
            adj.computeIfAbsent(l.b().asLong(), k -> new java.util.ArrayList<>()).add(l.a().asLong());
        }
        java.util.Set<Long> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Long> q = new java.util.ArrayDeque<>();
        q.add(start);
        seen.add(start);
        while (!q.isEmpty()) {
            for (long n : adj.getOrDefault(q.poll(), java.util.List.of())) if (seen.add(n)) q.add(n);
        }
        return seen;
    }

    private static float[] faint(float[] c) {
        return new float[]{c[0] * 0.3f, c[1] * 0.3f, c[2] * 0.3f};
    }

    private static boolean holding(Minecraft mc) {
        return mc.player != null && (mc.player.getMainHandItem().is(ConcordRegistry.TACHOMETER.get())
                || mc.player.getOffhandItem().is(ConcordRegistry.TACHOMETER.get()));
    }

    /** Green to yellow by half its rating, orange by 80%, red at it; grey for a part that can't break. */
    private static float[] colour(float load) {
        if (!(load > 0)) return new float[]{0.6f, 0.6f, 0.6f};
        float[][] stops = {{0f, 0.3f, 0.9f, 0.35f}, {0.5f, 1f, 0.9f, 0.2f}, {0.8f, 1f, 0.55f, 0.1f}, {1f, 1f, 0.15f, 0.15f}};
        if (load >= 1) return new float[]{1f, 0.15f, 0.15f};
        for (int i = 0; i + 1 < stops.length; i++) {
            if (load <= stops[i + 1][0]) {
                float t = (load - stops[i][0]) / (stops[i + 1][0] - stops[i][0]);
                return new float[]{lerp(stops[i][1], stops[i + 1][1], t), lerp(stops[i][2], stops[i + 1][2], t), lerp(stops[i][3], stops[i + 1][3], t)};
            }
        }
        return new float[]{1f, 0.15f, 0.15f};
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** A wide line through the middles of every two parts joined, its colour running from one's load to the other's. */
    /** Whether it has anything to draw this frame. */
    static boolean showing(Minecraft mc) {
        return (holding(mc) || ClientState.stressPinned()) && !ClientState.stress().isEmpty();
    }

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc) {
        if (!holding(mc) && !ClientState.stressPinned()) return;
        var parts = ClientState.stress();
        if (parts.isEmpty()) return;
        VertexConsumer v = buffers.getBuffer(ConcordRenderTypes.XRAY_WIDE);
        PoseStack.Pose p = pose.last();
        java.util.Set<Long> jam = new java.util.HashSet<>();
        for (BlockPos j : ClientState.jams()) jam.add(j.asLong());
        boolean on = (System.currentTimeMillis() / 300) % 2 == 0;
        java.util.Set<Long> focus = focus(mc, parts);
        net.minecraft.world.phys.Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        for (StressPayload.Link l : ClientState.stressLinks()) {
            StressPayload.Entry a = parts.get(l.a().asLong()), b = parts.get(l.b().asLong());
            if (a == null || b == null) continue;
            // The network aimed at is drawn whole; the rest only near (16 m).
            if ((focus == null || !focus.contains(l.a().asLong())) && eye.distanceToSqr((l.a().getX() + l.b().getX()) / 2.0 + 0.5,
                    (l.a().getY() + l.b().getY()) / 2.0 + 0.5, (l.a().getZ() + l.b().getZ()) / 2.0 + 0.5) > 16 * 16) continue;
            float[] ca = colour(a.load()), cb = colour(b.load());
            if (jam.contains(l.a().asLong()) && jam.contains(l.b().asLong())) {
                ca = cb = on ? new float[]{1f, 1f, 1f} : new float[]{1f, 0.15f, 0.15f};
            }
            if (focus != null && !focus.contains(l.a().asLong())) {
                ca = faint(ca);
                cb = faint(cb);
            }
            float x1 = l.a().getX() + 0.5f, y1 = l.a().getY() + 0.5f, z1 = l.a().getZ() + 0.5f;
            float x2 = l.b().getX() + 0.5f, y2 = l.b().getY() + 0.5f, z2 = l.b().getZ() + 0.5f;
            float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1, len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len == 0) continue;
            v.addVertex(p, x1, y1, z1).setColor(ca[0], ca[1], ca[2], 1f).setNormal(p, dx / len, dy / len, dz / len);
            v.addVertex(p, x2, y2, z2).setColor(cb[0], cb[1], cb[2], 1f).setNormal(p, dx / len, dy / len, dz / len);
        }
        buffers.endBatch(ConcordRenderTypes.XRAY_WIDE);
        labels(pose, buffers, mc, parts, focus);
    }

    /** How far from the camera a link's percentage is written (blocks). */
    private static final double LABEL_RANGE = 16;

    /**
     * Over the middle of every link near the camera, how much of its rating it uses: the higher of
     * its two parts' loads, in that load's colour, facing the camera and drawn through everything.
     */
    private static void labels(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc,
                               java.util.Map<Long, StressPayload.Entry> parts, java.util.Set<Long> focus) {
        var camera = mc.gameRenderer.getMainCamera();
        net.minecraft.world.phys.Vec3 eye = camera.getPosition();
        var font = mc.font;
        for (StressPayload.Link l : ClientState.stressLinks()) {
            StressPayload.Entry a = parts.get(l.a().asLong()), b = parts.get(l.b().asLong());
            if (a == null || b == null) continue;
            if (focus != null && !focus.contains(l.a().asLong())) continue;
            float load = Math.max(a.load(), b.load());
            if (mode == 0 && !(load > 0)) continue;
            double x = (l.a().getX() + l.b().getX()) / 2.0 + 0.5, y = (l.a().getY() + l.b().getY()) / 2.0 + 0.5,
                    z = (l.a().getZ() + l.b().getZ()) / 2.0 + 0.5;
            if (eye.distanceToSqr(x, y, z) > LABEL_RANGE * LABEL_RANGE) continue;
            // A long link (a rope) is written above its upper strand, not in among it.
            if (l.a().distManhattan(l.b()) > 2) y += 0.6;
            float[] c = colour(load);
            int argb = 0xFF000000 | Math.round(c[0] * 255) << 16 | Math.round(c[1] * 255) << 8 | Math.round(c[2] * 255);
            String text = label(a, b, load);
            pose.pushPose();
            pose.translate(x, y + 0.25, z);
            pose.mulPose(camera.rotation());
            pose.scale(0.02f, -0.02f, 0.02f);
            font.drawInBatch(text, -font.width(text) / 2f, 0, argb, false, pose.last().pose(), buffers,
                    net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0x60000000, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** A link's label in the current mode: its higher load, its speed (both ends if a gear changes it), torque or power. */
    private static String label(StressPayload.Entry a, StressPayload.Entry b, float load) {
        return switch (mode) {
            case 1 -> {
                long ra = Math.round(Math.abs(a.rpm())), rb = Math.round(Math.abs(b.rpm()));
                yield ra == rb ? ra + " rpm" : ra + "→" + rb + " rpm";
            }
            case 2 -> Math.round(Math.max(a.torque(), b.torque())) + " N·m";
            case 3 -> {
                double w = Math.max(Math.abs(a.torque() * a.rpm()), Math.abs(b.torque() * b.rpm())) * 2 * Math.PI / 60;
                yield String.format(java.util.Locale.ROOT, w >= 1000 ? "%.1f kW" : "%.0f W", w >= 1000 ? w / 1000 : w);
            }
            default -> Math.round(load * 100) + "%";
        };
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
