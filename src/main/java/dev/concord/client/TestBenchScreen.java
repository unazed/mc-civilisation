package dev.concord.client;

import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.TestBenchPayload;
import dev.concord.network.TestBenchViewPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * The test engine's or test load's settings: two typed numbers (click one to type over it, enter to
 * set), the engine's direction, and what it's doing now. Refreshes every second.
 */
public class TestBenchScreen extends KitScreen {
    private static final int WIDTH = 220, ROW = 16, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, LINK = 0xFFA0C8FF;

    private TestBenchViewPayload view;
    private final TitleEdit edit = new TitleEdit(60);
    private int ticks;

    public TestBenchScreen(TestBenchViewPayload view) {
        super(Component.translatable(view.engine() ? "block.concord.test_engine" : "block.concord.test_load"));
        this.view = view;
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(TestBenchViewPayload view) {
        this.view = view;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("test", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("test", view.pos());
    }

    @Override
    protected void init() {
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 75, top() + 6 * ROW + 8, 150, 20).build());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int top() {
        return height / 2 - 60;
    }

    private static String num(double v) {
        return v < 10 && v != Math.rint(v) ? String.format(Locale.ROOT, "%.1f", v) : String.valueOf(Math.round(v));
    }

    private String firstKey() {
        return view.engine() ? "concord.screen.test.stall" : "concord.screen.test.friction";
    }

    private String secondKey() {
        return view.engine() ? "concord.screen.test.free" : "concord.screen.test.drag";
    }

    /** The number's field in its row, right-aligned before its unit. */
    private Rect field(int row, String unit) {
        int uw = font.width(unit);
        return new Rect(left() + WIDTH - uw - 4 - 52, top() + ROW * row - 2, 50, 12);
    }

    private String unit(boolean first) {
        String key = first ? "concord.screen.test.nm" : view.engine() ? "concord.screen.test.rpm" : "concord.screen.test.nm_rpm";
        return Component.translatable(key).getString();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int l = left(), t = top();
        g.fill(l - 10, t - 22, l + WIDTH + 10, t + 6 * ROW + 36, 0xC0101010);
        g.renderOutline(l - 10, t - 22, WIDTH + 20, 6 * ROW + 58, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        int l = left(), t = top();
        g.drawString(font, title, l, t - 14, GOLD);
        row(g, 1, firstKey(), num(view.first()), unit(true));
        row(g, 2, secondKey(), num(view.second()), unit(false));
        if (view.engine()) {
            g.drawString(font, Component.translatable("concord.screen.test.direction"), l, t + 3 * ROW, GREY);
            String d = "‹ " + Component.translatable(view.reverse() ? "concord.screen.test.reverse" : "concord.screen.test.forward").getString() + " ›";
            g.drawString(font, d, l + WIDTH - font.width(d), t + 3 * ROW, LINK);
        }
        g.fill(l, t + 4 * ROW + 4, l + WIDTH, t + 4 * ROW + 5, 0xFF3A3A3A);
        g.drawString(font, Component.translatable("concord.screen.test.now"), l, t + 5 * ROW - 4, GREY);
        String now = Component.translatable("concord.screen.test.reading", Math.round(view.rpm()), Math.round(view.torque())).getString();
        g.drawString(font, now, l + WIDTH - font.width(now), t + 5 * ROW - 4, WHITE);
        edit.renderOpen(g, mouseX(), mouseY());
    }

    private void row(GuiGraphics g, int row, String key, String value, String unit) {
        int l = left(), y = top() + ROW * row;
        g.drawString(font, Component.translatable(key), l, y, GREY);
        Rect f = field(row, unit);
        g.renderOutline(f.x(), f.y(), f.w(), f.h(), 0xFF555555);
        g.drawString(font, value, f.right() - 3 - font.width(value), y, WHITE);
        g.drawString(font, unit, l + WIDTH - font.width(unit), y, GREY);
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (edit.editing() && edit.click(font, x, y, "", Component.empty(), 0, v -> {
        })) return true;
        if (button != 0) return false;
        for (int row = 1; row <= 2; row++) {
            Rect f = field(row, unit(row == 1));
            if (!f.contains(x, y)) continue;
            String field = row == 1 ? "first" : "second";
            edit.open(font, f, num(row == 1 ? view.first() : view.second()), 8, text -> {
                try {
                    PacketDistributor.sendToServer(new TestBenchPayload(view.pos(), field, Double.parseDouble(text.trim())));
                } catch (NumberFormatException ignored) {
                    // not a number: left as it was
                }
            });
            return true;
        }
        if (view.engine() && new Rect(left(), top() + 3 * ROW - 2, WIDTH, 12).contains(x, y)) {
            PacketDistributor.sendToServer(new TestBenchPayload(view.pos(), "reverse", 0));
            return true;
        }
        return false;
    }
}
