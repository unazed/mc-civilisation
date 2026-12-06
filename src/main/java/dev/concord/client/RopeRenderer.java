package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.Concord;
import dev.concord.power.PulleyBlock;
import dev.concord.power.PulleyBlockEntity;
import dev.concord.power.Ropes;
import dev.concord.sim.kinetics.Rope;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A rope pulley: its wheel turning (as {@link KineticRenderer} draws any part), and from the end that
 * owns the rope, the rope's two strands to the other pulley. Each hangs as a catenary at its own
 * tension ({@link Rope#tensions} from the torque the rope carries), so the strand that pulls draws
 * straighter and the other sags, the more so the harder it works. The rope's lay runs along it at
 * the pulley's rim speed.
 */
public class RopeRenderer implements BlockEntityRenderer<PulleyBlockEntity> {
    private static final ResourceLocation ROPE = ResourceLocation.fromNamespaceAndPath(Concord.MODID, "textures/entity/rope.png");
    /** The rope as drawn (blocks across: thicker than its 40 mm, to be seen), and the rope one turn of the texture covers (m). */
    private static final double WIDTH = 0.1, TILE = 0.4;
    private static final int SEGMENTS = 24;

    private final KineticRenderer wheel;

    public RopeRenderer(BlockEntityRendererProvider.Context context) {
        wheel = new KineticRenderer(context);
    }

    @Override
    public void render(PulleyBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        wheel.render(be, partialTick, pose, buffers, light, overlay);
        BlockState state = be.getBlockState();
        BlockPos at = be.getBlockPos(), to = be.partner();
        if (to == null || !PulleyBlock.owning(state) || be.getLevel() == null) return;
        // The far end known and not pointing back (it went while this end was away): no rope to draw.
        if (be.getLevel().isLoaded(to) && !(be.getLevel().getBlockEntity(to) instanceof PulleyBlockEntity far && at.equals(far.partner()))) return;
        // The far pulley's size as last seen (a small one's while it isn't loaded).
        double rFar = PulleyBlock.radius(be.getLevel().getBlockState(to)), rHere = PulleyBlock.radius(state);
        Vec3[][] strands = Ropes.strands(at, rHere, to, rFar, state.getValue(PulleyBlock.AXIS));
        double[] pull = Rope.tensions(be.strung(), be.torque(), rFar);
        // How far the rope has run: the + strand runs from the far pulley to this one while it turns forwards.
        double run = be.angle(partialTick) * rHere;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(ROPE));
        Vec3 origin = Vec3.atLowerCornerOf(at);
        for (int k = 0; k < 2; k++) {
            Vec3 p = strands[k][0], q = strands[k][1];
            double span = Math.hypot(q.x - p.x, q.z - p.z), rise = q.y - p.y;
            Vec3[] pts = new Vec3[SEGMENTS + 1];
            for (int i = 0; i <= SEGMENTS; i++) {
                double t = i / (double) SEGMENTS;
                Vec3 c = p.lerp(q, t);
                double y = span < 0.05 ? c.y : p.y + Rope.height(t * span, span, rise, pull[k], Rope.WEIGHT);
                pts[i] = new Vec3(c.x, y, c.z);
            }
            double along = k == 0 ? run : -run;
            for (int i = 0; i < SEGMENTS; i++) {
                double len = pts[i].distanceTo(pts[i + 1]);
                int lit = LevelRenderer.getLightColor(be.getLevel(), BlockPos.containing(pts[i].lerp(pts[i + 1], 0.5)));
                tube(vc, pose, pts[i].subtract(origin), pts[i + 1].subtract(origin), along / TILE, len / TILE, lit);
                along += len;
            }
        }
    }

    /** A square tube from a to b, its texture from v0 for dv turns (cut where the texture wraps). */
    private static void tube(VertexConsumer vc, PoseStack pose, Vec3 a, Vec3 b, double v0, double dv, int light) {
        Vec3 dir = b.subtract(a);
        double len = dir.length();
        if (len < 1e-6) return;
        Vec3 d = dir.scale(1 / len);
        Vec3 side = Math.abs(d.y) > 0.99 ? new Vec3(1, 0, 0) : d.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = side.cross(d).normalize();
        double start = v0 - Math.floor(v0), done = 0;
        while (done < dv - 1e-9) {
            double piece = Math.min(dv - done, 1 - start);
            Vec3 pa = a.add(dir.scale(done / dv)), pb = a.add(dir.scale((done + piece) / dv));
            Vec3[] around = {up, side, up.scale(-1), side.scale(-1)};
            for (int f = 0; f < 4; f++) {
                Vec3 o1 = around[f].add(around[(f + 1) % 4]).scale(WIDTH / 2), o2 = around[(f + 1) % 4].add(around[(f + 2) % 4]).scale(WIDTH / 2);
                Vec3 n = around[(f + 1) % 4];
                float u0 = f * 0.25f, u1 = u0 + 0.25f;
                vertex(vc, pose, pa.add(o1), u0, start, n, light);
                vertex(vc, pose, pb.add(o1), u0, start + piece, n, light);
                vertex(vc, pose, pb.add(o2), u1, start + piece, n, light);
                vertex(vc, pose, pa.add(o2), u1, start, n, light);
            }
            done += piece;
            start = 0;
        }
    }

    private static void vertex(VertexConsumer vc, PoseStack pose, Vec3 p, float u, double v, Vec3 n, int light) {
        vc.addVertex(pose.last(), (float) p.x, (float) p.y, (float) p.z).setColor(255, 255, 255, 255).setUv(u, (float) v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(), (float) n.x, (float) n.y, (float) n.z);
    }

    @Override
    public boolean shouldRenderOffScreen(PulleyBlockEntity be) {
        return be.partner() != null;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public AABB getRenderBoundingBox(PulleyBlockEntity be) {
        AABB box = new AABB(be.getBlockPos()).inflate(1);
        BlockPos to = be.partner();
        if (to == null) return box;
        double span = Math.sqrt(be.getBlockPos().distSqr(to));
        double r = PulleyBlock.radius(be.getBlockState());
        double droop = Rope.sag(span, Rope.tensions(be.strung(), Rope.capacity(r, be.strung()), r)[1], Rope.WEIGHT);
        return box.minmax(new AABB(to).inflate(1)).expandTowards(0, -droop - 1, 0);
    }
}
