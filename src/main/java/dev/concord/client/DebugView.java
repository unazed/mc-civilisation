package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.network.DebugPathPayload;
import dev.concord.network.DebugShowPayload;
import dev.concord.room.RoomOutline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** What the debug tool asked to show: a controller's boundaries for a while, and tracked mob paths. */
public final class DebugView {
    private static final long SHOW_MS = 10_000;
    /** A tracked path that hasn't been updated in this long is dropped (e.g. the mob unloaded). */
    private static final long PATH_STALE_MS = 2_000;

    private static DebugShowPayload shown;
    private static List<RoomOutline.Edge> roomEdges = List.of();
    private static List<RoomOutline.Edge> workingEdges = List.of();
    private static long shownUntil;

    private record Tracked(DebugPathPayload path, long at) {
    }

    private static final Map<Integer, Tracked> PATHS = new HashMap<>();

    private DebugView() {
    }

    static void show(DebugShowPayload payload) {
        shown = payload;
        roomEdges = RoomOutline.edges(new HashSet<>(payload.room()));
        workingEdges = RoomOutline.edges(new HashSet<>(payload.working()));
        shownUntil = System.currentTimeMillis() + SHOW_MS;
    }

    static void path(DebugPathPayload payload) {
        if (payload.tracking()) {
            PATHS.put(payload.entityId(), new Tracked(payload, System.currentTimeMillis()));
        } else {
            PATHS.remove(payload.entityId());
        }
    }

    static void reset() {
        shown = null;
        PATHS.clear();
    }

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, String dim, float partialTick) {
        long now = System.currentTimeMillis();
        PATHS.values().removeIf(t -> now - t.at() > PATH_STALE_MS);
        boolean showing = shown != null && now < shownUntil && shown.dimension().equals(dim);
        if (!showing && PATHS.isEmpty()) {
            return;
        }
        float fade = showing ? Math.min(1f, (shownUntil - now) / 1000f) : 0f;

        // Faint pass through walls first, then the solid pass on top.
        for (boolean xray : new boolean[]{true, false}) {
            VertexConsumer v = buffers.getBuffer(xray ? ConcordRenderTypes.XRAY : ConcordRenderTypes.THICK);
            float k = xray ? 0.35f : 1f;
            if (showing) {
                WorldOverlay.edges(pose, v, roomEdges, 0.35f, 1f, 0.45f, 0.6f * k * fade);
                WorldOverlay.edges(pose, v, workingEdges, 0.3f, 0.6f, 1f, k * fade);
                LevelRenderer.renderLineBox(pose, v, new AABB(shown.controller()).inflate(0.04), 1f, 0.6f, 0.1f, k * fade);
                for (BlockPos p : shown.containers()) {
                    LevelRenderer.renderLineBox(pose, v, new AABB(p).inflate(0.02), 1f, 0.85f, 0.2f, k * fade);
                }
                for (BlockPos p : shown.mixed()) {
                    LevelRenderer.renderLineBox(pose, v, new AABB(p).inflate(0.02), 1f, 0.25f, 0.25f, k * fade);
                }
            }
            for (Tracked t : PATHS.values()) {
                drawPath(pose, v, t.path(), k, partialTick);
            }
            buffers.endBatch(xray ? ConcordRenderTypes.XRAY : ConcordRenderTypes.THICK);
        }
    }

    /**
     * Grey: nodes already passed. Cyan: the rest of the path. Yellow: from the mob to its next node.
     * Red: the path's target.
     */
    private static void drawPath(PoseStack pose, VertexConsumer v, DebugPathPayload p, float k, float partialTick) {
        List<BlockPos> nodes = p.nodes();
        for (int i = 0; i < nodes.size(); i++) {
            BlockPos n = nodes.get(i);
            boolean passed = i < p.next();
            float r = passed ? 0.5f : 0.2f, g = passed ? 0.5f : 0.9f, b = passed ? 0.5f : 1f;
            LevelRenderer.renderLineBox(pose, v, new AABB(n.getX() + 0.375, n.getY(), n.getZ() + 0.375,
                    n.getX() + 0.625, n.getY() + 0.25, n.getZ() + 0.625), r, g, b, k);
            if (i + 1 < nodes.size()) {
                BlockPos m = nodes.get(i + 1);
                WorldOverlay.line(pose, v, n.getX() + 0.5f, n.getY() + 0.125f, n.getZ() + 0.5f,
                        m.getX() + 0.5f, m.getY() + 0.125f, m.getZ() + 0.5f, r, g, b, k);
            }
        }
        Entity e = Minecraft.getInstance().level == null ? null : Minecraft.getInstance().level.getEntity(p.entityId());
        if (e != null && p.next() < nodes.size()) {
            Vec3 at = e.getPosition(partialTick);
            BlockPos n = nodes.get(p.next());
            WorldOverlay.line(pose, v, (float) at.x, (float) at.y + 0.125f, (float) at.z,
                    n.getX() + 0.5f, n.getY() + 0.125f, n.getZ() + 0.5f, 1f, 0.85f, 0.2f, k);
        }
        p.target().ifPresent(t -> LevelRenderer.renderLineBox(pose, v, new AABB(t).inflate(0.05), 1f, 0.25f, 0.25f, k));
        if (e != null) {
            LevelRenderer.renderLineBox(pose, v, e.getBoundingBox().move(e.getPosition(partialTick).subtract(e.position())),
                    1f, 0.85f, 0.2f, 0.5f * k);
        }
    }
}
