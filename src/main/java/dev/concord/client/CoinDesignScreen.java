package dev.concord.client;

import dev.concord.ConcordRegistry;
import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.item.Coin;
import dev.concord.network.CoinDesignPayload;
import dev.concord.sim.coin.CoinFace;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

/**
 * Designing a settlement's coin (the approved mock-up, 2026-12-22): its name, and its face painted a pixel at a
 * time, raised, flat or cut (hold and drag), mirrored or not, with the coin beside it. Goes back where it came from.
 */
public class CoinDesignScreen extends KitScreen {
    private static final int W = 236, H = 206, PIXEL = 12, GOLD = 0xFFFFD27F, GREY = 0xFFA0A0A0, SIDE = 70;
    private static final char[] LEVELS = {CoinFace.RAISED, CoinFace.FLAT, CoinFace.CUT};
    private static final String[] NAMES = {"raised", "flat", "cut"};
    private static final int[] COLOURS = {0xFFFC9982, 0xFFE77C56, 0xFF8A4129};
    /** The mirror's setting is kept for the session. */
    private static boolean mirror = true;

    private final Screen back;
    private final UUID settlement;
    private String coin, face;
    private int level;
    private boolean painting;

    public CoinDesignScreen(Screen back, UUID settlement, String name, String face) {
        super(text("design"));
        this.back = back;
        this.settlement = settlement;
        this.coin = name;
        this.face = CoinFace.clean(face);
    }

    private static Component text(String key) {
        return Component.translatable("concord.coin." + key);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect grid() {
        Rect b = box();
        return new Rect(b.x() + 16, b.y() + 57, CoinFace.SIZE * PIXEL, CoinFace.SIZE * PIXEL);
    }

    private Rect side(int i) {
        Rect b = box();
        return new Rect(b.right() - 8 - SIDE, b.y() + 45 + i * 17, SIDE, 15);
    }

    private void button(Rect r, String label, Runnable click) {
        add(FlatButton.of(text(label), b -> click.run()).bounds(r.x(), r.y(), r.w(), r.h()).build());
    }

    @Override
    protected void init() {
        Rect b = box();
        EditBox name = add(new EditBox(font, b.x() + 40, b.y() + 22, b.w() - 48, 14, text("name")));
        name.setMaxLength(CoinFace.NAME);
        name.setValue(coin);
        name.setHint(ConcordRegistry.COPPER_COIN.get().getDescription().copy().withColor(0x707070));
        name.setResponder(s -> coin = s);
        for (int i = 0; i < LEVELS.length; i++) {
            int l = i;
            button(side(i), NAMES[i], () -> level = l);
        }
        button(side(3), "mirror", () -> mirror = !mirror);
        button(side(4), "clear", () -> face = CoinFace.BLANK);
        int y = b.bottom() - 22;
        button(new Rect(b.right() - 8 - 2 * 50 - 4, y, 50, 16), "cancel", this::onClose);
        button(new Rect(b.right() - 8 - 50, y, 50, 16), "save", () -> {
            PacketDistributor.sendToServer(new CoinDesignPayload(settlement, coin.strip(), face));
            onClose();
        });
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(back);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF0181818);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF4A4A4A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        Rect b = box(), at = grid();
        g.drawString(font, title, b.x() + 8, b.y() + 7, GOLD);
        g.drawString(font, text("name"), b.x() + 8, b.y() + 25, GREY);
        // The rim: the disc one pixel larger all round, under the face.
        int across = CoinFace.SIZE + 2;
        for (int y = 0; y < across; y++) {
            for (int x = 0; x < across; x++) {
                double dx = x + 0.5 - across / 2.0, dy = y + 0.5 - across / 2.0;
                if (dx * dx + dy * dy <= across * across / 4.0) square(g, at, x - 1, y - 1, 0xFF9C4529);
            }
        }
        for (int y = 0; y < CoinFace.SIZE; y++) {
            for (int x = 0; x < CoinFace.SIZE; x++) {
                if (!CoinFace.inside(x, y)) continue;
                char c = CoinFace.at(face, x, y);
                square(g, at, x, y, COLOURS[c == CoinFace.RAISED ? 0 : c == CoinFace.FLAT ? 1 : 2]);
                g.renderOutline(at.x() + x * PIXEL, at.y() + y * PIXEL, PIXEL + 1, PIXEL + 1, 0x30000000);
            }
        }
        int hx = pixel(mouseX() - at.x()), hy = pixel(mouseY() - at.y());
        if (CoinFace.inside(hx, hy)) {
            hover(g, at, hx, hy);
            if (mirror) hover(g, at, CoinFace.SIZE - 1 - hx, hy);
        }
        chosen(g, side(level));
        if (mirror) chosen(g, side(3));
        Rect under = side(5);
        g.drawString(font, text("preview"), under.x(), under.y() + 4, GREY);
        ItemStack stack = new ItemStack(ConcordRegistry.COPPER_COIN.get());
        stack.set(ConcordRegistry.COIN.get(), new Coin(settlement, coin.strip(), face));
        g.renderItem(stack, under.right() - 18, under.y());
    }

    private static int pixel(double d) {
        return (int) Math.floor(d / PIXEL);
    }

    private static void square(GuiGraphics g, Rect at, int x, int y, int colour) {
        g.fill(at.x() + x * PIXEL, at.y() + y * PIXEL, at.x() + (x + 1) * PIXEL, at.y() + (y + 1) * PIXEL, colour);
    }

    private static void hover(GuiGraphics g, Rect at, int x, int y) {
        g.renderOutline(at.x() + x * PIXEL, at.y() + y * PIXEL, PIXEL, PIXEL, 0xFFFFFFFF);
    }

    private static void chosen(GuiGraphics g, Rect r) {
        g.renderOutline(r.x(), r.y(), r.w(), r.h(), GOLD);
    }

    private boolean paint(double x, double y) {
        Rect at = grid();
        int px = pixel(x - at.x()), py = pixel(y - at.y());
        if (!CoinFace.inside(px, py)) return false;
        face = CoinFace.set(face, px, py, LEVELS[level], mirror);
        return true;
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        setFocused(null);
        return painting = button == 0 && paint(x, y);
    }

    @Override
    protected boolean dragged(double x, double y) {
        if (painting) paint(x, y);
        return painting;
    }

    @Override
    protected boolean released(double x, double y) {
        boolean was = painting;
        painting = false;
        return was;
    }
}
