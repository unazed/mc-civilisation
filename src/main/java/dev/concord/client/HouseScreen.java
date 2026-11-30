package dev.concord.client;

import dev.concord.network.HouseViewPayload;
import dev.concord.network.HouseViewPayload.Slot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A House: its floor and the rule for how many it sleeps, then each bed with who lives there or
 * why it doesn't count. Click a bed to see it in the world (red if it has a problem).
 */
public class HouseScreen extends Screen {
    private static final int WIDTH = 340, ROW = 12, LIST_TOP = 104;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060,
            GREEN = 0xFF80E080, YELLOW = 0xFFE0C060;
    // Same order as Homes.State.
    private static final String[] STATES = {"home", "free", "over_capacity", "no_floor", "unreachable"};
    private static final int[] COLOURS = {GREEN, WHITE, YELLOW, RED, RED};

    private final HouseViewPayload view;

    public HouseScreen(HouseViewPayload view) {
        super(Component.translatable("block.concord.house"));
        this.view = view;
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private static boolean problem(Slot s) {
        return s.state() >= 2;
    }

    @Override
    protected void init() {
        int by = height - 28;
        List<BlockPos> problems = new ArrayList<>();
        for (Slot s : view.slots()) {
            if (problem(s)) {
                problems.add(s.head());
                problems.add(s.foot());
            }
        }
        Button show = Button.builder(Component.translatable("concord.screen.house.show_problems"), b -> {
            ClientState.highlight(problems, true);
            onClose();
        }).bounds(width / 2 - 154, by, 150, 20).build();
        show.active = !problems.isEmpty();
        addRenderableWidget(show);
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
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
        g.drawCenteredString(font, Component.translatable("concord.screen.house.title", view.settlement()), width / 2, 14, GOLD);

        int y = 34;
        row(g, left, vx, y, "floor", Component.translatable("concord.screen.house.m2", view.floorArea()), WHITE);
        y += ROW;
        row(g, left, vx, y, "capacity", Component.literal(String.valueOf(view.capacity())), view.capacity() > 0 ? WHITE : RED);
        y += ROW;
        row(g, left, vx, y, "rule", Component.translatable("concord.screen.house.rule_value", fmt(view.firstArea()), fmt(view.extraArea())), GREY);
        y += ROW;
        double next = view.firstArea() + view.extraArea() * view.capacity(); // floor needed for one more
        row(g, left, vx, y, "next", Component.translatable("concord.screen.house.m2", (int) Math.ceil(next - 1e-9)), GREY);
        y += ROW + 6;
        g.fill(left, y, left + WIDTH, y + 1, 0xFF3A3A3A);

        g.drawString(font, Component.translatable("concord.screen.house.beds", view.slots().size()), left, LIST_TOP - ROW - 2, GOLD);
        int ry = LIST_TOP;
        if (view.slots().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.house.no_beds"), left, ry, GREY);
        }
        for (int i = 0; i < view.slots().size() && ry < height - 72; i++, ry += ROW) {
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

        int ny = Math.max(ry + 8, height - 66);
        for (FormattedCharSequence line : font.split(Component.translatable("concord.screen.house.note"), WIDTH)) {
            g.drawString(font, line, left, ny, GREY);
            ny += 10;
        }
    }

    private void row(GuiGraphics g, int x, int vx, int y, String key, Component value, int colour) {
        g.drawString(font, Component.translatable("concord.screen.house.row." + key), x, y, GREY);
        g.drawString(font, value, vx, y, colour);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int left = left();
        if (button != 0 || mouseX < left || mouseX >= left + WIDTH || mouseY < LIST_TOP - 1) return false;
        int i = (int) ((mouseY - LIST_TOP + 1) / ROW);
        if (i >= view.slots().size() || LIST_TOP + i * ROW >= height - 72) return false;
        Slot s = view.slots().get(i);
        // Show it, then step out of the way so it can be seen.
        ClientState.highlight(List.of(s.head(), s.foot()), problem(s));
        onClose();
        return true;
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
