package dev.concord.client;

import dev.concord.client.ui.Popup;
import dev.concord.client.ui.Rect;
import dev.concord.network.VillagerDebugActionPayload;
import dev.concord.network.VillagerDebugPayload;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Techs;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.DoubleConsumer;

/**
 * The debug tool's villager editor (shift + right-click a villager). Each value is a Jobs-style
 * "- value +": click either half, shift for a bigger step. Changes apply at once.
 */
public class VillagerDebugScreen extends Screen {
    private static final int WIDTH = 300, ROW = 14, VALUE_X = 150, VALUE_W = 90;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, LINK = 0xFFA0C8FF;

    private VillagerDebugPayload view;
    private Popup popup;
    private int ticks;
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(Rect r, DoubleConsumer click) {
    }

    public VillagerDebugScreen(VillagerDebugPayload view) {
        super(Component.translatable("concord.screen.villager_debug.title"));
        this.view = view;
    }

    public UUID villager() {
        return view.header().id();
    }

    public void update(VillagerDebugPayload view) {
        this.view = view;
    }

    private void send(String field, double delta, String value) {
        PacketDistributor.sendToServer(new VillagerDebugActionPayload(villager(), field, delta, value));
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) send("refresh", 0, "");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 75, height - 28, 150, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + WIDTH + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, WIDTH + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, 28, left + WIDTH + 10, 29, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        hits.clear();
        int left = left();
        var h = view.header();
        var v = view.values();
        var x = view.extra();
        g.drawString(font, h.name() + (h.settlement().isEmpty() ? "" : " · " + h.settlement()), left, 13, GOLD);
        String state = Component.translatable("concord.screen.villager_debug.state", Math.round(h.loyalty()),
                Component.translatable("concord.loyalty." + Loyalty.band(h.loyalty()).name().toLowerCase(Locale.ROOT)),
                fmt(h.productivity(), 2)).getString();
        g.drawString(font, state, left + WIDTH - font.width(state), 13, GREY);

        int y = 38;
        y = row(g, mouseX, mouseY, y, "food", Math.round(v.food() * 100) + "%", "food", 0.1, 0.5);
        y = row(g, mouseX, mouseY, y, "fatigue", fmt(v.fatigue(), 1), "fatigue", 1, 5);
        y = row(g, mouseX, mouseY, y, "strain", String.valueOf(v.strain()), "strain", 1, 5);
        y = row(g, mouseX, mouseY, y, "hours", fmt(v.hoursToday(), 1) + " h", "hours", 1, 4);
        y = row(g, mouseX, mouseY, y, "farmer", fmt(v.farmerDays(), 1) + " d", "farmer", 0.5, 3);
        skill(g, y - ROW, v.farmerDays());
        y = row(g, mouseX, mouseY, y, "scholar", fmt(v.scholarDays(), 1) + " d", "scholar", 0.5, 3);
        skill(g, y - ROW, v.scholarDays());
        y = row(g, mouseX, mouseY, y, "tenure", fmt(x.tenureDays(), 1) + " d", "tenure", 1, 7);

        label(g, y, "timetable");
        if (x.timekeeping()) {
            String name = x.timetable().isEmpty() ? Component.translatable("concord.screen.timetables.standard").getString() : x.timetable();
            Rect r = new Rect(left + VALUE_X, y - 2, font.width(name + " ▾") + 2, 12);
            cell(g, mouseX, mouseY, r, name + " ▾", LINK, false, mx -> {
                List<String> names = new ArrayList<>();
                names.add("");
                names.addAll(x.timetables());
                List<Component> labels = names.stream().map(n -> n.isEmpty()
                        ? Component.translatable("concord.screen.timetables.standard") : (Component) Component.literal(n)).toList();
                popup = new Popup(r.x(), r.bottom() + 2, labels, names.indexOf(x.timetable()), i -> send("timetable", 0, names.get(i)));
            });
        } else {
            g.drawString(font, Component.translatable("concord.screen.villager_debug.no_timekeeping"), left + VALUE_X, y, GREY);
        }
        y += ROW;

        label(g, y, "pinned");
        String pin = Component.translatable(x.pinned() ? "concord.screen.villager_debug.yes" : "concord.screen.villager_debug.no").getString();
        if (x.canPin() || x.pinned()) {
            cell(g, mouseX, mouseY, new Rect(left + VALUE_X, y - 2, font.width(pin) + 2, 12), pin, LINK, false, mx -> send("pin", 0, ""));
        } else {
            g.drawString(font, Component.translatable("concord.screen.villager_debug.no_job"), left + VALUE_X, y, GREY);
        }

        if (popup != null) popup.render(g, font, mouseX, mouseY, width, height);
    }

    private void label(GuiGraphics g, int y, String key) {
        g.drawString(font, Component.translatable("concord.screen.villager_debug." + key), left(), y, WHITE);
    }

    /** A label and "- value +"; returns the next row's y. */
    private int row(GuiGraphics g, int mx, int my, int y, String key, String value, String field, double step, double big) {
        label(g, y, key);
        Rect r = new Rect(left() + VALUE_X, y - 2, VALUE_W, 12);
        cell(g, mx, my, r, "- " + value + " +", WHITE, true, x -> {
            double d = hasShiftDown() ? big : step;
            send(field, x < r.x() + r.w() / 2.0 ? -d : d, "");
        });
        return y + ROW;
    }

    /** The skill those days of experience give, after the value. */
    private void skill(GuiGraphics g, int y, double days) {
        Techs.Skill s = Techs.skill(Math.round(days * 24000));
        g.drawString(font, Component.translatable("concord.skill." + s.name().toLowerCase(Locale.ROOT)), left() + VALUE_X + VALUE_W + 8, y, GREY);
    }

    private void cell(GuiGraphics g, int mx, int my, Rect r, String text, int colour, boolean centre, DoubleConsumer click) {
        if (popup == null && r.contains(mx, my)) g.fill(r.x() - 2, r.y(), r.right(), r.bottom(), 0x30FFFFFF);
        int tx = centre ? r.x() + (r.w() - font.width(text)) / 2 : r.x();
        g.drawString(font, text, tx, r.y() + 2, colour);
        hits.add(new Hit(r, click));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (popup != null) {
            popup.click(font, mx, my, width, height);
            popup = null;
            return true;
        }
        for (Hit h : List.copyOf(hits)) {
            if (h.r().contains(mx, my)) {
                h.click().accept(mx);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    private static String fmt(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }
}
