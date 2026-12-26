package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.ConcordRegistry;
import dev.concord.network.ClaimsPayload;
import dev.concord.network.MarksPayload;
import dev.concord.room.Box;
import dev.concord.room.MarkRules;
import dev.concord.room.RoomOutline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/**
 * Draws claim borders (near the player), marked boxes (while holding a bound marking tool) and
 * highlights. What the world can hide is drawn with the level (after particles). What shows
 * through walls is drawn after the whole level: under Fabulous graphics the level's layers are
 * put together by depth at the end, and lines drawn before that end up behind beds, chests and
 * mobs however they're drawn.
 */
public final class WorldOverlay {
    /** A claim border's glow: how near it shows (blocks), how high it stands and how strong it is up close. */
    private static final int GLOW_RANGE = 12;
    private static final float GLOW_HEIGHT = 1.25f, GLOW = 0.5f;
    /** The strips it's drawn in, one over the other. */
    private static final int GLOW_STRIPS = 10;

    private WorldOverlay() {
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        boolean onTop = event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (!onTop && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // After the level there's no pose stack and the camera's turn is no longer applied: it goes into ours.
        PoseStack pose = onTop ? new PoseStack() : event.getPoseStack();
        if (mc.level == null || mc.player == null || pose == null) {
            return;
        }
        String dim = mc.level.dimension().location().toString();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);

        pose.pushPose();
        if (onTop) pose.mulPose(event.getModelViewMatrix());
        pose.translate(-cam.x, -cam.y, -cam.z);

        if (onTop) {
            // Everything from here is drawn over the world: with the depth cleared, no shader setup
            // (Sodium, Iris) can sort it behind a block. The hand clears depth again for itself. Only
            // when there's something to draw: whatever else draws after the level keeps the depth.
            ItemStack tool = heldTool(mc);
            if (!tool.isEmpty() || !ClientState.highlighted().isEmpty() || !ClientState.traced().isEmpty()
                    || StressView.showing(mc) || FlueView.showing(mc)) {
                com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            }
            if (!tool.isEmpty()) {
                drawMarks(pose, buffers, tool, dim, mc);
            }
            drawHighlight(pose, buffers);
            drawTrace(pose, buffers);
            StressView.render(pose, buffers, mc);
            FlueView.render(pose, buffers, mc);
        } else {
            PlacementGhost.render(pose, buffers, mc);
            WrenchView.render(pose, buffers, mc);
            SoilView.render(pose, buffers, mc);
        }
        if (!onTop && !mc.options.hideGui && ClientState.borders().payload() != null
                && ClientState.borders().payload().dimension().equals(dim)) {
            drawBorders(pose, buffers.getBuffer(ConcordRenderTypes.GLOW), ClientState.borders().payload(), mc, mc.player.getPosition(partialTick));
            buffers.endBatch(ConcordRenderTypes.GLOW);
        }
        DebugView.render(pose, buffers, dim, partialTick, onTop);

        pose.popPose();
    }

    // ---- claim borders ----

    /**
     * A low glow along the ground on a claim's edge, in its settlement's colour: only near the player,
     * fainter the further off it is, and gone at GLOW_RANGE. It goes over the ground as it lies.
     */
    private static void drawBorders(PoseStack pose, VertexConsumer quads, ClaimsPayload claims, Minecraft mc, Vec3 at) {
        ChunkPos centre = new ChunkPos(claims.centre());
        int r = claims.radius();
        // Inset a little so two neighbouring settlements' glows don't sit in the same place.
        float in = 0.05f;
        for (ClaimsPayload.Cell cell : claims.cells()) {
            ChunkPos c = new ChunkPos(cell.chunk());
            int x0 = c.getMinBlockX(), z0 = c.getMinBlockZ();
            double dx = Math.max(0, Math.max(x0 - at.x, at.x - x0 - 16)), dz = Math.max(0, Math.max(z0 - at.z, at.z - z0 - 16));
            if (dx * dx + dz * dz >= GLOW_RANGE * GLOW_RANGE) continue;
            int colour = claims.owners().get(cell.owner()).colour();
            // north (-z), south (+z), west (-x), east (+x)
            if (isBorder(c.x, c.z - 1, cell.owner(), centre, r)) for (int i = 0; i < 16; i++) glow(pose, quads, mc, at, x0 + i, z0, x0 + i, z0 + in, true, colour);
            if (isBorder(c.x, c.z + 1, cell.owner(), centre, r)) for (int i = 0; i < 16; i++) glow(pose, quads, mc, at, x0 + i, z0 + 15, x0 + i, z0 + 16 - in, true, colour);
            if (isBorder(c.x - 1, c.z, cell.owner(), centre, r)) for (int i = 0; i < 16; i++) glow(pose, quads, mc, at, x0, z0 + i, x0 + in, z0 + i, false, colour);
            if (isBorder(c.x + 1, c.z, cell.owner(), centre, r)) for (int i = 0; i < 16; i++) glow(pose, quads, mc, at, x0 + 15, z0 + i, x0 + 16 - in, z0 + i, false, colour);
        }
    }

    /**
     * One block's length of it, on the ground of the column at (bx, bz), from (x, z) along x or z. It fades upward
     * in strips, each of one colour all over: Complementary's shaders don't blend a colour across a shape.
     */
    private static void glow(PoseStack pose, VertexConsumer v, Minecraft mc, Vec3 at, int bx, int bz, float x, float z, boolean alongX, int colour) {
        float x2 = alongX ? x + 1 : x, z2 = alongX ? z : z + 1;
        if (Math.min(at.distanceToSqr(x, at.y, z), at.distanceToSqr(x2, at.y, z2)) >= GLOW_RANGE * GLOW_RANGE) return;
        double y = ground(mc, bx, Mth.floor(at.y + 0.01), bz);
        if (Double.isNaN(y)) return;
        float r = ((colour >> 16) & 0xFF) / 255f, g = ((colour >> 8) & 0xFF) / 255f, b = (colour & 0xFF) / 255f;
        float a = strength(at.distanceTo(new Vec3((x + x2) / 2, y, (z + z2) / 2)));
        if (a <= 0) return;
        PoseStack.Pose p = pose.last();
        float step = GLOW_HEIGHT / GLOW_STRIPS;
        for (int i = 0; i < GLOW_STRIPS; i++) {
            float low = (float) y + 0.01f + i * step, high = low + step;
            float left = 1 - (i + 0.5f) / GLOW_STRIPS, faded = a * left * left;
            v.addVertex(p, x, low, z).setColor(r, g, b, faded);
            v.addVertex(p, x2, low, z2).setColor(r, g, b, faded);
            v.addVertex(p, x2, high, z2).setColor(r, g, b, faded);
            v.addVertex(p, x, high, z).setColor(r, g, b, faded);
        }
    }

    /** How strong the glow is so far from the player: none at GLOW_RANGE, coming in gently. */
    private static float strength(double distance) {
        double near = Mth.clamp(1 - distance / GLOW_RANGE, 0, 1);
        return (float) (GLOW * near * near * (3 - 2 * near));
    }

    /** The top of the ground (or water) in a column, nearest the height given; NaN if there's none within GLOW_RANGE. */
    private static double ground(Minecraft mc, int x, int y, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        double top = top(mc, p);
        if (top > 0) {
            for (int i = 0; i < GLOW_RANGE; i++) {
                double above = top(mc, p.move(0, 1, 0));
                if (above <= 0) return p.getY() - 1 + top;
                top = above;
            }
            return Double.NaN;
        }
        for (int i = 0; i < GLOW_RANGE; i++) {
            top = top(mc, p.move(0, -1, 0));
            if (top > 0) return p.getY() + top;
        }
        return Double.NaN;
    }

    /** How far up its block what's there to stand on (or water) comes, 1 at most; 0: nothing. */
    private static double top(Minecraft mc, BlockPos p) {
        var state = mc.level.getBlockState(p);
        var shape = state.getCollisionShape(mc.level, p);
        double solid = shape.isEmpty() ? 0 : Math.min(1, shape.max(net.minecraft.core.Direction.Axis.Y));
        return Math.max(solid, state.getFluidState().getHeight(mc.level, p));
    }

    /** A side is a border if the neighbour is in view and belongs to someone else (or nobody). */
    private static boolean isBorder(int nx, int nz, int owner, ChunkPos centre, int r) {
        if (Math.abs(nx - centre.x) > r || Math.abs(nz - centre.z) > r) {
            return false;
        }
        return ClientState.borders().ownerIndex(ChunkPos.asLong(nx, nz)) != owner;
    }

    static void line(PoseStack pose, VertexConsumer v, float x1, float y1, float z1, float x2, float y2, float z2,
                             float r, float g, float b, float a) {
        float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len == 0) return;
        dx /= len;
        dy /= len;
        dz /= len;
        PoseStack.Pose p = pose.last();
        v.addVertex(p, x1, y1, z1).setColor(r, g, b, a).setNormal(p, dx, dy, dz);
        v.addVertex(p, x2, y2, z2).setColor(r, g, b, a).setNormal(p, dx, dy, dz);
    }

    // ---- marking tool ----

    private static ItemStack heldTool(Minecraft mc) {
        ItemStack main = mc.player.getMainHandItem();
        if (main.is(ConcordRegistry.MARKING_TOOL.get())) return main;
        ItemStack off = mc.player.getOffhandItem();
        if (off.is(ConcordRegistry.MARKING_TOOL.get())) return off;
        return ItemStack.EMPTY;
    }

    /**
     * Drawn in passes so lines that land on the same edge always stack the same way instead of
     * flickering: thin green room first, then the thick working space over it, then raw boxes
     * (pushed slightly outward). Everything draws through walls so furniture and corners stay visible.
     * Colours: yellow controller, green room (the limit), blue saved working space, cyan when the
     * draft differs from what's saved, orange the box sneak + right-click would remove, white the
     * box being drawn.
     */
    private static void drawMarks(PoseStack pose, MultiBufferSource.BufferSource buffers, ItemStack tool, String dim,
                                  Minecraft mc) {
        GlobalPos bound = tool.get(ConcordRegistry.BOUND_CONTROLLER.get());
        if (bound == null || !bound.dimension().location().toString().equals(dim)) {
            return;
        }
        BlockPos controller = bound.pos();
        List<Box> draft = tool.getOrDefault(ConcordRegistry.MARK_DRAFT.get(), List.of());
        MarksPayload marks = ClientState.marks();
        boolean known = marks != null && marks.dimension().equals(dim) && marks.controller().equals(controller);
        boolean unsaved = !known || !draft.equals(marks.boxes());
        float wr = unsaved ? 0.2f : 0.3f, wg = unsaved ? 1f : 0.6f, wb = 1f;

        if (known) {
            VertexConsumer thin = buffers.getBuffer(ConcordRenderTypes.XRAY);
            edges(pose, thin, ClientState.roomEdges(), 0.35f, 1f, 0.45f, 0.8f);
            for (Box r : marks.range()) {
                // A farm's range boundary: the limit its working boundary can reach.
                LevelRenderer.renderLineBox(pose, thin, aabb(r), 0.35f, 1f, 0.45f, 0.5f);
            }
            buffers.endBatch(ConcordRenderTypes.XRAY);
        }

        VertexConsumer thick = buffers.getBuffer(ConcordRenderTypes.XRAY_THICK);
        if (known) {
            edges(pose, thick, ClientState.workingEdges(draft), wr, wg, wb, 1f);
        }
        LevelRenderer.renderLineBox(pose, thick, new AABB(controller).inflate(0.04), 1f, 0.85f, 0.2f, 1f);

        BlockPos corner = tool.get(ConcordRegistry.MARK_CORNER.get());
        if (corner != null) {
            BlockPos other = corner;
            if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
                other = dev.concord.settlement.MarkTarget.corner(mc.level, controller, hit.getBlockPos(), hit.getDirection());
            }
            Box preview = Box.of(corner.getX(), corner.getY(), corner.getZ(), other.getX(), other.getY(), other.getZ());
            LevelRenderer.renderLineBox(pose, thick, aabb(preview).inflate(0.03), 1f, 1f, 1f, 0.9f);
        } else if (!mc.player.isShiftKeyDown() && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && !hit.getBlockPos().equals(controller)) {
            // The cell a click would pick as the first corner.
            BlockPos at = dev.concord.settlement.MarkTarget.corner(mc.level, controller, hit.getBlockPos(), hit.getDirection());
            LevelRenderer.renderLineBox(pose, thick, new AABB(at).inflate(0.03), 1f, 1f, 1f, 0.6f);
        } else if (mc.player.isShiftKeyDown()) {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 look = mc.player.getViewVector(1f);
            int i = Box.pointed(draft, eye.x, eye.y, eye.z, look.x, look.y, look.z, MarkRules.POINT_RANGE);
            if (i >= 0) {
                LevelRenderer.renderLineBox(pose, thick, aabb(draft.get(i)).inflate(0.06), 1f, 0.6f, 0.1f, 1f);
            }
        }
        buffers.endBatch(ConcordRenderTypes.XRAY_THICK);
    }

    /**
     * Blocks picked with ctrl + click (stockpile screen, claim map): drawn over everything so walls
     * never hide them, blocks side by side as one outline.
     */
    private static void drawHighlight(PoseStack pose, MultiBufferSource.BufferSource buffers) {
        if (ClientState.highlighted().isEmpty()) {
            return;
        }
        float a = ClientState.highlightFade();
        float r = 1f, g = ClientState.highlightRed() ? 0.25f : 0.85f, b = ClientState.highlightRed() ? 0.25f : 0.2f;
        VertexConsumer v = buffers.getBuffer(ConcordRenderTypes.XRAY_THICK);
        edges(pose, v, ClientState.highlightEdges(), r, g, b, a);
        buffers.endBatch(ConcordRenderTypes.XRAY_THICK);
    }

    /** Home to the Hall, the Hall to work, work to the stockpile. */
    private static final float[][] TRACE = {{0.45f, 0.7f, 1f}, {1f, 0.85f, 0.2f}, {0.45f, 1f, 0.55f}};

    /**
     * Walks asked for from a walking figure: a line along the ground from block to block, a small
     * box where each starts and the block where it ends. Each walk has its colour and its own
     * height, so two along the same ground both show.
     */
    private static void drawTrace(PoseStack pose, MultiBufferSource.BufferSource buffers) {
        List<dev.concord.network.WalkTracePayload.Leg> legs = ClientState.traced();
        if (legs.isEmpty()) {
            return;
        }
        float a = ClientState.traceFade();
        VertexConsumer v = buffers.getBuffer(ConcordRenderTypes.XRAY_THICK);
        for (dev.concord.network.WalkTracePayload.Leg leg : legs) {
            List<BlockPos> n = leg.nodes();
            if (n.isEmpty()) continue;
            float[] c = TRACE[Math.max(0, Math.min(TRACE.length - 1, leg.kind()))];
            float up = 0.1f + 0.08f * leg.kind();
            for (int i = 0; i + 1 < n.size(); i++) {
                BlockPos p = n.get(i), q = n.get(i + 1);
                line(pose, v, p.getX() + 0.5f, p.getY() + up, p.getZ() + 0.5f, q.getX() + 0.5f, q.getY() + up, q.getZ() + 0.5f, c[0], c[1], c[2], a);
            }
            BlockPos first = n.get(0), last = n.get(n.size() - 1);
            LevelRenderer.renderLineBox(pose, v, new AABB(first.getX() + 0.3, first.getY(), first.getZ() + 0.3,
                    first.getX() + 0.7, first.getY() + 0.4, first.getZ() + 0.7), c[0], c[1], c[2], a);
            LevelRenderer.renderLineBox(pose, v, new AABB(last).deflate(0.05 + 0.03 * leg.kind()), c[0], c[1], c[2], a);
        }
        buffers.endBatch(ConcordRenderTypes.XRAY_THICK);
    }

    static void edges(PoseStack pose, VertexConsumer v, List<RoomOutline.Edge> edges,
                              float r, float g, float b, float a) {
        for (RoomOutline.Edge e : edges) {
            float x = e.x(), y = e.y(), z = e.z();
            line(pose, v, x, y, z, x + (e.axis() == 0 ? 1 : 0), y + (e.axis() == 1 ? 1 : 0),
                    z + (e.axis() == 2 ? 1 : 0), r, g, b, a);
        }
    }

    private static AABB aabb(Box b) {
        return new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1).inflate(0.01);
    }
}
