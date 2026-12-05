package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.ConcordRegistry;
import dev.concord.network.FlueViewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * The flue view, while the pressure gauge is held (or pinned): a wide line along every flue around,
 * block to block, coloured by its pipe's pressure, flow, temperature or smoke (sneak and hit with the
 * gauge to change which), chevrons crawling along it the way the gas goes, faster as more goes, a
 * small box where a pipe vents (green breathing out, amber drawing in), and each pipe's reading
 * written over its middle. A liquid network's pressure is written at its joints instead (and at each
 * face of a pump: its suction and what it delivers), since a pipe's two ends can be far apart; the
 * line's colour is still its worse end against its rating. Drawn through everything, like the stress view,
 * and like it, the network under the crosshair whole and the rest only within 16 m.
 */
public final class FlueView {
    private FlueView() {
    }

    private static final String[] MODES = {"pressure", "flow", "temperature", "smoke"};
    private static int mode;
    private static final double LABEL_RANGE = 16;
    /** Where each step's chevron is along it (0 to 1), by step; and the last frame's time. */
    private static final java.util.Map<Long, Double> PHASE = new java.util.HashMap<>();
    private static long lastFrame;

    public static void cycle(Minecraft mc) {
        mode = (mode + 1) % MODES.length;
        mc.gui.setOverlayMessage(Component.translatable("concord.flue.showing", Component.translatable("concord.flue.mode." + MODES[mode])), false);
    }

    private static boolean holding(Minecraft mc) {
        return mc.player != null && (mc.player.getMainHandItem().is(ConcordRegistry.PRESSURE_GAUGE.get())
                || mc.player.getOffhandItem().is(ConcordRegistry.PRESSURE_GAUGE.get()));
    }

    private static float[] mix(float[] a, float[] b, float t) {
        t = Math.max(0, Math.min(1, t));
        return new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    private static final float[] GREY = {0.6f, 0.6f, 0.6f}, BLUE = {0.3f, 0.55f, 1f}, RED = {1f, 0.25f, 0.2f},
            DIM = {0.15f, 0.35f, 0.4f}, CYAN = {0.5f, 1f, 1f}, COLD = {0.35f, 0.6f, 1f}, WARM = {1f, 0.85f, 0.25f},
            CLEAR = {0.9f, 0.9f, 0.9f}, SOOT = {0.45f, 0.3f, 0.2f};

    /** A liquid pipe's pressure against its rating, as the stress view colours load: green, yellow by half, orange by 80%, red at it. */
    private static float[] stress(float load) {
        float[] green = {0.3f, 0.9f, 0.35f}, yellow = {1f, 0.9f, 0.2f}, orange = {1f, 0.55f, 0.1f};
        if (load <= 0.5f) return mix(green, yellow, Math.max(0, load) / 0.5f);
        if (load <= 0.8f) return mix(yellow, orange, (load - 0.5f) / 0.3f);
        return mix(orange, RED, (load - 0.8f) / 0.2f);
    }

    /**
     * By mode: a flue's suction blue, pushing red (±30 Pa full), a liquid pipe's pressure against its
     * rating; flow dim to bright (10 g/s of gas, 2 L/s of liquid full); cold blue, 300 °C yellow, 600
     * red; smoke (salt) white to soot (10% full).
     */
    private static float[] colour(FlueViewPayload.Values v) {
        if (v.liquid()) return switch (mode) {
            case 1 -> mix(DIM, CYAN, Math.abs(v.flow()) / (v.steam() ? 200 : 2));
            case 2 -> v.celsius() < 300 ? mix(COLD, WARM, (v.celsius() - 20) / 280) : mix(WARM, RED, (v.celsius() - 300) / 300);
            case 3 -> mix(CLEAR, SOOT, v.smoke() / 10);
            default -> stress(v.pascals() / v.rating());
        };
        return switch (mode) {
            case 1 -> mix(DIM, CYAN, Math.abs(v.flow()) / 10);
            case 2 -> v.celsius() < 300 ? mix(COLD, WARM, (v.celsius() - 20) / 280) : mix(WARM, RED, (v.celsius() - 300) / 300);
            case 3 -> mix(CLEAR, SOOT, v.smoke() / 10);
            default -> v.pascals() < 0 ? mix(GREY, BLUE, -v.pascals() / 30) : mix(GREY, RED, v.pascals() / 30);
        };
    }

    private static String label(FlueViewPayload.Values v) {
        if (v.liquid()) return switch (mode) {
            case 1 -> v.steam() ? String.format(Locale.ROOT, "%.1f kg/h", Math.abs(v.flow())) : String.format(Locale.ROOT, "%.2f L/s", Math.abs(v.flow()));
            case 2 -> String.format(Locale.ROOT, "%.0f °C", v.celsius());
            case 3 -> String.format(Locale.ROOT, "%.1f%%", v.smoke());
            default -> String.format(Locale.ROOT, "%.1f kPa (%.0f%%)", v.pascals() / 1000, 100 * Math.max(0, v.pascals()) / v.rating());
        };
        return switch (mode) {
            case 1 -> String.format(Locale.ROOT, "%.1f g/s", Math.abs(v.flow()));
            case 2 -> String.format(Locale.ROOT, "%.0f °C", v.celsius());
            case 3 -> String.format(Locale.ROOT, "%.1f%%", v.smoke());
            default -> String.format(Locale.ROOT, "%.0f Pa", v.pascals());
        };
    }

    /** The blocks of the network under the crosshair (joined by steps), or null when it's on none. */
    private static java.util.Set<Long> focus(Minecraft mc, List<FlueViewPayload.Step> steps) {
        if (!(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return null;
        long start = hit.getBlockPos().asLong();
        java.util.Map<Long, List<Long>> adj = new java.util.HashMap<>();
        for (FlueViewPayload.Step s : steps) {
            if (s.vent()) continue;
            adj.computeIfAbsent(s.a().asLong(), k -> new java.util.ArrayList<>()).add(s.b().asLong());
            adj.computeIfAbsent(s.b().asLong(), k -> new java.util.ArrayList<>()).add(s.a().asLong());
        }
        if (!adj.containsKey(start)) return null;
        java.util.Set<Long> seen = new java.util.HashSet<>(List.of(start));
        java.util.ArrayDeque<Long> q = new java.util.ArrayDeque<>(List.of(start));
        while (!q.isEmpty()) for (long n : adj.getOrDefault(q.poll(), List.of())) if (seen.add(n)) q.add(n);
        return seen;
    }

    private static Vec3 mid(net.minecraft.core.BlockPos p) {
        return new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
    }

    /** Whether it has anything to draw this frame. */
    static boolean showing(Minecraft mc) {
        return (holding(mc) || ClientState.fluesPinned()) && !ClientState.flues().isEmpty();
    }

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc) {
        if (!holding(mc) && !ClientState.fluesPinned()) return;
        List<FlueViewPayload.Step> all = ClientState.flues();
        if (all.isEmpty()) return;
        if (PHASE.size() > 4 * all.size() + 64) PHASE.clear();
        // The network under the crosshair is drawn whole; the rest only near (16 m), as the stress view.
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        java.util.Set<Long> focus = focus(mc, all);
        List<FlueViewPayload.Step> steps = new java.util.ArrayList<>();
        for (FlueViewPayload.Step s : all) {
            if (focus != null && focus.contains(s.a().asLong()) || eye.distanceToSqr(mid(s.a()).add(mid(s.b())).scale(0.5)) <= LABEL_RANGE * LABEL_RANGE) steps.add(s);
        }
        PoseStack.Pose p = pose.last();
        VertexConsumer wide = buffers.getBuffer(ConcordRenderTypes.XRAY_WIDE);
        for (FlueViewPayload.Step s : steps) {
            Vec3 a = mid(s.a()), b = s.vent() ? mid(s.a()).add(mid(s.b())).scale(0.5) : mid(s.b());
            float[] c = colour(s.v());
            line(wide, p, a, b, c, 1f);
        }
        buffers.endBatch(ConcordRenderTypes.XRAY_WIDE);
        // Chevrons the way the gas goes, a block apart, crawling faster the more goes; vents' boxes.
        long nowMs = System.currentTimeMillis();
        double dt = lastFrame == 0 ? 0 : Math.min(0.25, (nowMs - lastFrame) / 1000.0);
        lastFrame = nowMs;
        VertexConsumer thin = buffers.getBuffer(ConcordRenderTypes.XRAY_THICK);
        for (FlueViewPayload.Step s : steps) {
            Vec3 a = mid(s.a()), b = s.vent() ? mid(s.a()).add(mid(s.b())).scale(0.5) : mid(s.b());
            float flow = s.v().flow();
            if (s.vent()) box(thin, p, b, flow > 0 ? new float[]{0.35f, 1f, 0.4f} : new float[]{1f, 0.7f, 0.2f});
            if (Math.abs(flow) < (s.v().steam() ? 0.5f : s.v().liquid() ? 0.005f : 0.05f)) continue;
            Vec3 from = flow > 0 ? a : b, to = flow > 0 ? b : a, d = to.subtract(from);
            double len = d.length();
            if (len == 0) continue;
            Vec3 dir = d.scale(1 / len);
            // Each step keeps its own place along it, moved on by each frame's time at its speed now, so
            // a new reading changes how fast it goes, never where it is.
            double speed = Math.min(2.5, 0.3 + Math.abs(flow) / (s.v().steam() ? 80 : s.v().liquid() ? 0.8 : 4));
            long key = s.a().asLong() * 31 + s.b().asLong();
            double t = (PHASE.getOrDefault(key, 0.0) + dt * speed) % 1.0;
            PHASE.put(key, t);
            Vec3 tip = from.add(d.scale(t));
            Vec3 side = dir.cross(tip.subtract(eye)).normalize().scale(0.12);
            Vec3 back = tip.subtract(dir.scale(0.15));
            float[] c = {1f, 1f, 1f};
            line(thin, p, back.add(side), tip, c, 0.9f);
            line(thin, p, back.subtract(side), tip, c, 0.9f);
        }
        buffers.endBatch(ConcordRenderTypes.XRAY_THICK);
        labels(pose, buffers, mc, steps, eye);
    }

    private static void line(VertexConsumer v, PoseStack.Pose p, Vec3 a, Vec3 b, float[] c, float alpha) {
        Vec3 d = b.subtract(a);
        double len = d.length();
        if (len == 0) return;
        float nx = (float) (d.x / len), ny = (float) (d.y / len), nz = (float) (d.z / len);
        v.addVertex(p, (float) a.x, (float) a.y, (float) a.z).setColor(c[0], c[1], c[2], alpha).setNormal(p, nx, ny, nz);
        v.addVertex(p, (float) b.x, (float) b.y, (float) b.z).setColor(c[0], c[1], c[2], alpha).setNormal(p, nx, ny, nz);
    }

    /** A small box (0.3 m) round a point. */
    private static void box(VertexConsumer v, PoseStack.Pose p, Vec3 at, float[] c) {
        double r = 0.15;
        double[] xs = {at.x - r, at.x + r}, ys = {at.y - r, at.y + r}, zs = {at.z - r, at.z + r};
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
            line(v, p, new Vec3(xs[0], ys[i], zs[j]), new Vec3(xs[1], ys[i], zs[j]), c, 1f);
            line(v, p, new Vec3(xs[i], ys[0], zs[j]), new Vec3(xs[i], ys[1], zs[j]), c, 1f);
            line(v, p, new Vec3(xs[i], ys[j], zs[0]), new Vec3(xs[i], ys[j], zs[1]), c, 1f);
        }
    }

    /** Over each pipe's middle step near the camera, its reading in the current mode, in its colour. */
    private static void labels(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc, List<FlueViewPayload.Step> steps, Vec3 eye) {
        var camera = mc.gameRenderer.getMainCamera();
        var font = mc.font;
        for (FlueViewPayload.Step s : steps) {
            if (!s.label() || mode == 0 && s.v().liquid()) continue;
            Vec3 m = s.vent() ? mid(s.a()) : mid(s.a()).add(mid(s.b())).scale(0.5);
            if (eye.distanceToSqr(m) > LABEL_RANGE * LABEL_RANGE) continue;
            float[] c = colour(s.v());
            int argb = 0xFF000000 | Math.round(c[0] * 255) << 16 | Math.round(c[1] * 255) << 8 | Math.round(c[2] * 255);
            String text = label(s.v());
            pose.pushPose();
            pose.translate(m.x, m.y + 0.3, m.z);
            pose.mulPose(camera.rotation());
            pose.scale(0.02f, -0.02f, 0.02f);
            font.drawInBatch(text, -font.width(text) / 2f, 0, argb, false, pose.last().pose(), buffers,
                    net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0x60000000, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        // A liquid network's pressure, at the places it's read.
        if (mode == 0) for (FlueViewPayload.Joint j : ClientState.joints()) {
            Vec3 m = new Vec3(j.x(), j.y(), j.z());
            if (eye.distanceToSqr(m) > LABEL_RANGE * LABEL_RANGE) continue;
            float[] c = j.rating() > 0 ? stress(j.pascals() / j.rating()) : CLEAR;
            int argb = 0xFF000000 | Math.round(c[0] * 255) << 16 | Math.round(c[1] * 255) << 8 | Math.round(c[2] * 255);
            String text = j.rating() > 0 ? String.format(Locale.ROOT, "%.1f kPa (%.0f%%)", j.pascals() / 1000, 100 * Math.max(0, j.pascals()) / j.rating())
                    : String.format(Locale.ROOT, "%.1f kPa", j.pascals() / 1000);
            pose.pushPose();
            pose.translate(m.x, m.y + 0.3, m.z);
            pose.mulPose(camera.rotation());
            pose.scale(0.02f, -0.02f, 0.02f);
            font.drawInBatch(text, -font.width(text) / 2f, 0, argb, false, pose.last().pose(), buffers,
                    net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0x60000000, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        buffers.endBatch();
    }
}
