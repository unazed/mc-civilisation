package dev.concord.compat.jei;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.concord.Concord;
import dev.concord.structure.Example;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.inputs.IJeiInputHandler;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.gui.widgets.IRecipeWidget;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Structures in JEI (the owner's ask, 2026-12-11): each of structure/Examples as a page, its blocks
 * drawn in the round (drag to turn, wheel to zoom), peeled by the layer, with what it's built of
 * beside it. A block hovered is named; clicked, its recipe opens. One structure's sizes are JEI's
 * own pages. Uses of any part, and the recipe of its controller, lead here.
 */
public class StructureCategory implements IRecipeCategory<Example> {
    public static final RecipeType<Example> TYPE = RecipeType.create(Concord.MODID, "structure", Example.class);
    private static final int W = 180, H = 196;
    /** The view's box, and where the parts' slots start (ten across, two rows under the view). */
    private static final int VIEW_X = 0, VIEW_Y = 12, VIEW_W = 180, VIEW_H = 134, SLOTS_X = 0, SLOTS_Y = 148, ACROSS = 10;
    private static final int INK = 0xFF404040, FAINT = 0xFF808080, LINK = 0xFF2A5BA8;

    /** How one example's being looked at: kept while the game runs. */
    private static final class View {
        float yaw = 215, pitch = 28, zoom = 1;
        /** The top layer shown (-1: all of it). */
        int layer = -1;
        /** How far the mouse has been dragged since it was pressed (px): a drag let go over a block is no click on it. */
        double dragged;
    }

    private static final Map<Example, View> VIEWS = new IdentityHashMap<>();
    static IJeiRuntime runtime;
    private final IDrawable icon;

    public StructureCategory(IGuiHelper gui) {
        icon = gui.createDrawableItemStack(new ItemStack(dev.concord.ConcordRegistry.KILN_CROWN.get()));
    }

    @Override
    public RecipeType<Example> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("concord.jei.structure");
    }

    @Override
    public int getWidth() {
        return W;
    }

    @Override
    public int getHeight() {
        return H;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Example e, IFocusGroup focuses) {
        int i = 0;
        for (Map.Entry<Item, Integer> n : e.needs().entrySet()) {
            int count = n.getValue();
            builder.addInputSlot(SLOTS_X + 18 * (i % ACROSS), SLOTS_Y + 18 * (i / ACROSS)).setStandardSlotBackground()
                    .addItemStack(new ItemStack(n.getKey(), count))
                    .addRichTooltipCallback((slot, tip) -> tip.add(Component.translatable("concord.jei.structure.count", count)));
            i++;
        }
        if (e.icon() != Items.AIR) builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).addItemStack(new ItemStack(e.icon()));
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder builder, Example e, IFocusGroup focuses) {
        View v = VIEWS.computeIfAbsent(e, k -> new View());
        builder.addWidget(new IRecipeWidget() {
            @Override
            public ScreenPosition getPosition() {
                return new ScreenPosition(0, 0);
            }

            @Override
            public void drawWidget(GuiGraphics g, double mouseX, double mouseY) {
                StructureCategory.this.paint(g, e, v, mouseX, mouseY);
            }

            @Override
            public void getTooltip(ITooltipBuilder tip, double mouseX, double mouseY) {
                BlockPos at = pick(e, v, mouseX, mouseY);
                if (at == null) return;
                tip.add(e.blocks().get(at).getBlock().getName());
                if (dev.concord.structure.Examples.item(e.blocks().get(at)) != Items.AIR) {
                    tip.add(Component.translatable("concord.jei.structure.recipe").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
                }
            }
        });
        builder.addInputHandler(new IJeiInputHandler() {
            @Override
            public ScreenRectangle getArea() {
                return new ScreenRectangle(0, 0, W, H);
            }

            @Override
            public boolean handleInput(double mouseX, double mouseY, IJeiUserInput input) {
                if (input.getKey().getType() != InputConstants.Type.MOUSE || input.getKey().getValue() != 0) return false;
                // Pressed (asked whether it would be taken), then let go: a turn of the view between the two isn't a click.
                boolean turned = v.dragged > 3;
                if (input.isSimulate()) v.dragged = 0;
                else if (turned) {
                    v.dragged = 0;
                    return true;
                }
                int layers = e.reach()[1];
                int[] xs = layerXs(layers, v);
                if (mouseY >= H - 11 && mouseY < H) {
                    int now = v.layer < 0 ? layers : v.layer + 1, to = -2;
                    if (mouseX >= xs[0] && mouseX < xs[1]) to = Math.max(1, now - 1);
                    else if (mouseX >= xs[2] && mouseX < xs[3]) to = Math.min(layers, now + 1);
                    else if (mouseX >= xs[4] && mouseX < xs[5]) to = layers;
                    if (to == -2) return false;
                    if (!input.isSimulate()) v.layer = to >= layers ? -1 : to - 1;
                    return true;
                }
                BlockPos at = pick(e, v, mouseX, mouseY);
                if (at == null || runtime == null) return false;
                Item item = dev.concord.structure.Examples.item(e.blocks().get(at));
                if (item == Items.AIR) return false;
                if (!input.isSimulate()) {
                    runtime.getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory()
                            .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, new ItemStack(item)));
                }
                return true;
            }

            /** Moved with no button down: any drag is over (one let go off the page never came back as a click). */
            @Override
            public void handleMouseMoved(double mouseX, double mouseY) {
                if (org.lwjgl.glfw.GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(), 0) == org.lwjgl.glfw.GLFW.GLFW_RELEASE) v.dragged = 0;
            }

            @Override
            public boolean handleMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
                if (!inView(mouseX, mouseY)) return false;
                v.zoom = (float) Math.max(0.5, Math.min(3, v.zoom * Math.pow(1.12, scrollY)));
                return true;
            }

            @Override
            public boolean handleMouseDragged(double mouseX, double mouseY, InputConstants.Key key, double dragX, double dragY) {
                if (!inView(mouseX, mouseY)) return false;
                v.dragged += Math.abs(dragX) + Math.abs(dragY);
                v.yaw = (float) ((v.yaw + dragX * 1.5) % 360);
                v.pitch = (float) Math.max(-90, Math.min(90, v.pitch + dragY * 1.5));
                return true;
            }
        });
    }

    private static boolean inView(double x, double y) {
        return x >= VIEW_X && x < VIEW_X + VIEW_W && y >= VIEW_Y && y < VIEW_Y + VIEW_H;
    }

    private static Component layerText(int layers, View v) {
        return Component.literal((v.layer < 0 ? layers : v.layer + 1) + " / " + layers);
    }

    /** Where the layer line's parts start and end: the step down, the step up, "All". */
    private static int[] layerXs(int layers, View v) {
        Font f = Minecraft.getInstance().font;
        int x = f.width(Component.translatable("concord.jei.structure.layer")) + 5;
        int down = x, text = down + f.width("◀") + 3, up = text + f.width(layerText(layers, v)) + 3, all = up + f.width("▶") + 8;
        return new int[]{down - 2, text, up - 1, up + f.width("▶") + 2, all - 2, all + f.width(Component.translatable("concord.jei.structure.all")) + 2};
    }

    /** The blocks' own turn and scale: from an example's blocks to the page (y down, towards the eye last). */
    private static Matrix4f matrix(Example e, View v) {
        int[] r = e.reach();
        int top = v.layer < 0 ? r[1] : v.layer + 1;
        float span = (float) Math.sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2]);
        float s = Math.min(VIEW_W, VIEW_H) / Math.max(1.5f, span) * 0.95f * v.zoom;
        return new Matrix4f().translate(VIEW_X + VIEW_W / 2f, VIEW_Y + VIEW_H / 2f, 150)
                .scale(s, s, -s)
                .rotate(Axis.ZP.rotationDegrees(180))
                .rotate(Axis.XP.rotationDegrees(-v.pitch))
                .rotate(Axis.YP.rotationDegrees(v.yaw))
                .translate(-r[0] / 2f, -top / 2f, -r[2] / 2f);
    }

    private static boolean shown(View v, BlockPos p) {
        return v.layer < 0 || p.getY() <= v.layer;
    }

    private void paint(GuiGraphics g, Example e, View v, double mouseX, double mouseY) {
        Font f = Minecraft.getInstance().font;
        Component name = Component.translatable("concord.example." + e.id());
        g.drawString(f, e.size().isEmpty() ? name : name.copy().append(" · " + e.size()), 0, 0, INK, false);
        int layers = e.reach()[1];
        int[] xs = layerXs(layers, v);
        int y = H - 10;
        g.drawString(f, Component.translatable("concord.jei.structure.layer"), 0, y, FAINT, false);
        boolean line = mouseY >= H - 11 && mouseY < H;
        g.drawString(f, "◀", xs[0] + 2, y, line && mouseX >= xs[0] && mouseX < xs[1] ? LINK : INK, false);
        g.drawString(f, layerText(layers, v), xs[1], y, INK, false);
        g.drawString(f, "▶", xs[2] + 1, y, line && mouseX >= xs[2] && mouseX < xs[3] ? LINK : INK, false);
        g.drawString(f, Component.translatable("concord.jei.structure.all"), xs[4] + 2, y, v.layer < 0 ? FAINT : line && mouseX >= xs[4] && mouseX < xs[5] ? LINK : INK, false);

        PoseStack pose = g.pose();
        // Cut to the view's box, where the page stands on the screen.
        Matrix4f page = pose.last().pose();
        int px = Math.round(page.m30()), py = Math.round(page.m31());
        g.enableScissor(px + VIEW_X, py + VIEW_Y, px + VIEW_X + VIEW_W, py + VIEW_Y + VIEW_H);
        pose.pushPose();
        pose.mulPose(matrix(e, v));
        Lighting.setupFor3DItems();
        var blocks = Minecraft.getInstance().getBlockRenderer();
        for (Map.Entry<BlockPos, BlockState> b : e.blocks().entrySet()) {
            BlockPos p = b.getKey();
            if (!shown(v, p) || b.getValue().isAir()) continue;
            pose.pushPose();
            pose.translate(p.getX(), p.getY(), p.getZ());
            blocks.renderSingleBlock(b.getValue(), pose, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        g.flush();
        pose.popPose();
        g.disableScissor();
    }

    /** The block under the mouse: of those whose middle it's near, the one nearest the eye. */
    private static BlockPos pick(Example e, View v, double mouseX, double mouseY) {
        if (!inView(mouseX, mouseY)) return null;
        Matrix4f m = matrix(e, v);
        float reach = m.getScale(new Vector3f()).x * 0.5f;
        BlockPos best = null;
        float nearest = Float.NEGATIVE_INFINITY;
        Vector3f at = new Vector3f();
        for (Map.Entry<BlockPos, BlockState> b : e.blocks().entrySet()) {
            BlockPos p = b.getKey();
            if (!shown(v, p) || b.getValue().isAir()) continue;
            m.transformPosition(p.getX() + 0.5f, p.getY() + 0.5f, p.getZ() + 0.5f, at);
            if (Math.abs(at.x - mouseX) > reach || Math.abs(at.y - mouseY) > reach || at.z <= nearest) continue;
            nearest = at.z;
            best = p;
        }
        return best;
    }
}
