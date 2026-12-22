package dev.concord.client;

import dev.concord.network.HouseViewPayload;
import dev.concord.network.HouseViewPayload.Slot;
import dev.concord.sim.Housing;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A House: its floor and how many it sleeps, its quality and what that's made of, then each bed with who lives there or why it doesn't
 * count. Click a bed to see it in the world (red if it has a problem). Refreshes every second.
 */
public class HouseScreen extends Screen {
    /** The house's name in the title: click to rename it. */
    private final dev.concord.client.ui.TitleEdit nameEdit = new dev.concord.client.ui.TitleEdit(140);
    private static final int WIDTH = 340, ROW = 12, LIST_TOP = 122;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060,
            GREEN = 0xFF80E080, YELLOW = 0xFFE0C060;
    // Same order as Homes.State.
    private static final String[] STATES = {"home", "free", "over_capacity", "no_floor", "unreachable"};
    private static final int[] COLOURS = {GREEN, WHITE, YELLOW, RED, RED};

    private HouseViewPayload view;
    private Button show;
    private int ticks;
    /** The first bed shown, when they don't all fit. */
    private int first;

    public HouseScreen(HouseViewPayload view) {
        super(Component.translatable("block.concord.house"));
        this.view = view;
    }

    public BlockPos pos() {
        return view.pos();
    }

    /** New data: swap it in; the only widget that depends on it is the problems button. */
    public void update(HouseViewPayload view) {
        this.view = view;
        if (show != null) show.active = !problems().isEmpty();
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("house", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private static boolean problem(Slot s) {
        return s.state() >= 2;
    }

    private List<BlockPos> problems() {
        List<BlockPos> out = new ArrayList<>();
        for (Slot s : view.slots()) {
            if (problem(s)) {
                out.add(s.head());
                out.add(s.foot());
            }
        }
        return out;
    }

    @Override
    protected void init() {
        int by = height - 28;
        show = dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.house.show_problems"), b -> {
            ClientState.highlight(problems(), true);
            onClose();
        }).bounds(width / 2 - 154, by, 150, 20).build();
        show.active = !problems().isEmpty();
        addRenderableWidget(show);
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 + 4, by, 150, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + WIDTH + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, WIDTH + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int left = left(), vx = left + 110;
        Component title = ClientState.title(view.name(), "concord.screen.house.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 14, GOLD, mouseX, mouseY);

        int y = 34;
        row(g, left, vx, y, "floor", Component.translatable("concord.screen.house.m2", view.floorArea()), WHITE);
        y += ROW;
        Component cap = Component.literal(String.valueOf(view.capacity()));
        row(g, left, vx, y, "capacity", cap, view.capacity() > 0 ? WHITE : RED);
        List<Component> tip = null;
        if (hover(mouseX, mouseY, vx, y, font.width(cap))) {
            double next = view.rule().first() + view.rule().extra() * view.capacity(); // floor for one more
            tip = List.of(Component.translatable("concord.screen.house.rule_tip", fmt(view.rule().first()), fmt(view.rule().extra())),
                    Component.translatable("concord.screen.house.next_tip", (int) Math.ceil(next - 1e-9)));
        }
        y += ROW;
        var living = view.living();
        double lit = living.light(), warm = living.celsius();
        int people = Math.max(1, living.people());
        Housing.Quality q = Housing.quality(lit, warm, view.floorArea(), people, view.rule().first(), view.rule().extra());
        row(g, left, vx, y, "quality", Component.literal(Math.round(q.factor() * 100) + "%"), q.factor() >= 1 ? GREEN : YELLOW);
        y += ROW;
        if (part(g, left, vx, y, "light", Component.translatable("concord.screen.house.light." + (lit <= Housing.DARK ? "dark" : lit < 7 ? "dim" : lit < Housing.BRIGHT ? "lit" : "bright")), q.light(), mouseX, mouseY)) {
            tip = List.of(Component.translatable("concord.screen.house.light_tip", fmt1(lit), fmt(Housing.BRIGHT)));
        }
        y += ROW;
        if (part(g, left, vx, y, "warmth", Component.translatable("concord.screen.house.celsius", Math.round(warm)), q.warmth(), mouseX, mouseY)) {
            tip = List.of(Component.translatable("concord.screen.house.warmth_tip", fmt(Housing.WARM)));
        }
        y += ROW;
        if (part(g, left, vx, y, "space", Component.translatable("concord.screen.house.each", fmt1(view.floorArea() / (double) people)), q.space(), mouseX, mouseY)) {
            tip = List.of(Component.translatable("concord.screen.house.space_tip", people,
                    (int) Math.ceil(Housing.ROOMY * Housing.least(people, view.rule().first(), view.rule().extra()) - 1e-9)));
        }
        y += ROW + 2;
        g.fill(left, y, left + WIDTH, y + 1, 0xFF3A3A3A);

        g.drawString(font, Component.translatable("concord.screen.house.beds", view.slots().size()), left, LIST_TOP - ROW - 2, GOLD);
        int ry = LIST_TOP;
        if (view.slots().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.house.no_beds"), left, ry, GREY);
        }
        first = Math.max(0, Math.min(first, view.slots().size() - fits()));
        for (int i = first; i < view.slots().size() && ry < height - 44; i++, ry += ROW) {
            Slot s = view.slots().get(i);
            if (mouseX >= left && mouseX < left + WIDTH && mouseY >= ry - 1 && mouseY < ry + ROW - 1) {
                g.fill(left - 2, ry - 2, left + WIDTH, ry + ROW - 2, 0x30FFFFFF);
            }
            BlockPos h = s.head();
            g.drawString(font, h.getX() + " " + h.getY() + " " + h.getZ(), left, ry, GREY);
            Component state = s.state() == 0 ? Component.literal(s.resident())
                    : Component.translatable("concord.screen.house.state." + STATES[s.state()]);
            g.drawString(font, state, vx, ry, COLOURS[s.state()]);
        }
        if (tip != null) g.renderComponentTooltip(font, tip, mouseX, mouseY);
    }

    /** A part of its quality: what it is, and what it adds or takes off. Whether the mouse is on it. */
    private boolean part(GuiGraphics g, int x, int vx, int y, String key, Component value, double adds, int mx, int my) {
        g.drawString(font, Component.translatable("concord.screen.house.row." + key), x + 8, y, GREY);
        g.drawString(font, value, vx, y, WHITE);
        long percent = Math.round(adds * 100);
        g.drawString(font, (percent > 0 ? "+" : percent < 0 ? "−" : "") + Math.abs(percent) + "%", vx + 90, y, percent > 0 ? GREEN : percent < 0 ? YELLOW : GREY);
        return hover(mx, my, x, y, WIDTH);
    }

    /** How many beds the list has room for. */
    private int fits() {
        return Math.max(1, (height - 44 - LIST_TOP + ROW - 1) / ROW);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        first = Math.max(0, Math.min(first - (int) Math.signum(scrollY), view.slots().size() - fits()));
        return true;
    }

    private static String fmt1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static boolean hover(int mx, int my, int x, int y, int w) {
        return mx >= x && mx < x + w && my >= y - 1 && my < y + 9;
    }

    private void row(GuiGraphics g, int x, int vx, int y, String key, Component value, int colour) {
        g.drawString(font, Component.translatable("concord.screen.house.row." + key), x, y, GREY);
        g.drawString(font, value, vx, y, colour);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && nameEdit.click(font, mouseX, mouseY, view.name(), Component.translatable("concord.structure.house"),
                ClientState.NAME_MAX, n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int left = left();
        if (button != 0 || mouseX < left || mouseX >= left + WIDTH || mouseY < LIST_TOP - 1) return false;
        int i = (int) ((mouseY - LIST_TOP + 1) / ROW);
        if (first + i >= view.slots().size() || LIST_TOP + i * ROW >= height - 44) return false;
        Slot s = view.slots().get(first + i);
        // Show it, then step out of the way so it can be seen.
        ClientState.highlight(List.of(s.head(), s.foot()), problem(s));
        onClose();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (dev.concord.client.ui.TitleEdit.key(key, scan, mods)) return true;
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (dev.concord.client.ui.TitleEdit.typed(c, mods)) return true;
        return super.charTyped(c, mods);
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    @Override
    public void removed() {
        dev.concord.client.ui.TitleEdit.stop();
        ClientState.closed("house", view.pos());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
