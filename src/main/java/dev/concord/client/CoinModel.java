package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.item.Coin;
import dev.concord.sim.coin.CoinFace;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A coin drawn with what's struck on it: the plain coin's model, and over its face a pixel at a time from the
 * coin's cut or raised texture (tools/textures/coin.py), so a face is always in its coin's metal. A face's
 * model is made once and kept.
 */
public final class CoinModel extends BakedModelWrapper<BakedModel> {
    /** Where the face starts on the 16 pixels of the item. */
    private static final int AT = 3, KEPT = 64;
    /** Just proud of the plain face, so they never flicker. */
    private static final float FRONT = 8.5f / 16 + 0.0005f, BACK = 7.5f / 16 - 0.0005f;

    private final TextureAtlasSprite raised, cut;
    private final Map<String, BakedModel> faces = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BakedModel> eldest) {
            return size() > KEPT;
        }
    };
    private final ItemOverrides overrides = new ItemOverrides() {
        @Override
        public BakedModel resolve(BakedModel model, ItemStack stack, ClientLevel level, LivingEntity entity, int seed) {
            Coin c = stack.get(ConcordRegistry.COIN.get());
            if (c == null || c.face().equals(CoinFace.BLANK)) return originalModel;
            synchronized (faces) {
                return faces.computeIfAbsent(c.face(), f -> new Struck(originalModel, quads(f)));
            }
        }
    };

    private CoinModel(BakedModel plain, TextureAtlasSprite raised, TextureAtlasSprite cut) {
        super(plain);
        this.raised = raised;
        this.cut = cut;
    }

    /** Puts it over the plain coin's model once the models are baked. */
    static void bake(ModelEvent.ModifyBakingResult e) {
        ResourceLocation id = ConcordRegistry.COPPER_COIN.getId();
        e.getModels().computeIfPresent(ModelResourceLocation.inventory(id),
                (k, plain) -> new CoinModel(plain, sprite(e, id, "_raised"), sprite(e, id, "_cut")));
    }

    private static TextureAtlasSprite sprite(ModelEvent.ModifyBakingResult e, ResourceLocation coin, String level) {
        return e.getTextureGetter().apply(new Material(TextureAtlas.LOCATION_BLOCKS,
                ResourceLocation.fromNamespaceAndPath(Concord.MODID, "item/" + coin.getPath() + level)));
    }

    @Override
    public ItemOverrides getOverrides() {
        return overrides;
    }

    private List<BakedQuad> quads(String face) {
        List<BakedQuad> out = new ArrayList<>();
        for (int y = 0; y < CoinFace.SIZE; y++) {
            for (int x = 0; x < CoinFace.SIZE; x++) {
                char level = CoinFace.at(face, x, y);
                if (level == CoinFace.FLAT || !CoinFace.inside(x, y)) continue;
                TextureAtlasSprite s = level == CoinFace.RAISED ? raised : cut;
                out.add(pixel(s, AT + x, AT + y, true));
                out.add(pixel(s, AT + x, AT + y, false));
            }
        }
        return out;
    }

    /** One pixel of a sprite, on the front (south) or the back of the coin. The back is seen through from the front, as any flat item's is. */
    private static BakedQuad pixel(TextureAtlasSprite s, int px, int py, boolean front) {
        QuadBakingVertexConsumer b = new QuadBakingVertexConsumer();
        b.setSprite(s);
        b.setDirection(front ? Direction.SOUTH : Direction.NORTH);
        b.setShade(true);
        // Round the pixel anticlockwise as seen from its own side.
        int[][] corners = front ? new int[][]{{0, 0}, {0, 1}, {1, 1}, {1, 0}} : new int[][]{{1, 0}, {1, 1}, {0, 1}, {0, 0}};
        for (int[] c : corners) {
            float x = (px + c[0]) / 16f, y = 1 - (py + c[1]) / 16f;
            // The texture is taken a little inside the pixel, so none of its neighbours show.
            float u = (px + 0.1f + 0.8f * c[0]) / 16f, v = (py + 0.1f + 0.8f * c[1]) / 16f;
            b.addVertex(x, y, front ? FRONT : BACK).setColor(255, 255, 255, 255).setUv(s.getU(u), s.getV(v)).setUv2(0, 0)
                    .setNormal(0, 0, front ? 1 : -1);
        }
        return b.bakeQuad();
    }

    /** The plain coin with a face's pixels over it. */
    private static final class Struck extends BakedModelWrapper<BakedModel> {
        private final List<BakedQuad> all;

        Struck(BakedModel plain, List<BakedQuad> face) {
            super(plain);
            all = new ArrayList<>(plain.getQuads(null, null, RandomSource.create(0)));
            all.addAll(face);
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource rand) {
            return side == null ? all : originalModel.getQuads(state, side, rand);
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean leftHand) {
            originalModel.applyTransform(context, pose, leftHand);
            return this;
        }

        @Override
        public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
            return List.of(this);
        }
    }
}
