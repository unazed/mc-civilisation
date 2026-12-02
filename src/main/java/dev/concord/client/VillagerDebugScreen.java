package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.network.VillagerDebugActionPayload;
import dev.concord.network.VillagerDebugPayload;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Techs;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** The debug tool's villager editor (shift + right-click a villager): a form of its values. Changes apply at once. */
public class VillagerDebugScreen extends KitScreen {
    private static final int WIDTH = 300, ROW = 14;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0;

    /** One line of the form: label, control, note after it. */
    private record Prop(String key, Cell value, String note) {
    }

    private VillagerDebugPayload view;
    private int ticks;
    private final Table<Prop> form = new Table<Prop>(Prop::key).form().rowHeight(ROW)
            .column(new Table.Column<Prop>(Component.empty(), 150,
                    p -> Component.translatable("concord.screen.villager_debug." + p.key()).getString()))
            .column(Table.Column.<Prop>cells(Component.empty(), 96, Prop::value).centre())
            .column(new Table.Column<Prop>(Component.empty(), 0, Prop::note).colour(p -> GREY));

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

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private Rect formRect() {
        return new Rect(left(), 36, WIDTH, form.height());
    }

    @Override
    protected void init() {
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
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

    /** A stepper changing field by step (big with shift). */
    private Cell step(String value, String field, double step, double big) {
        return Cell.stepper(value, WHITE, (dir, isBig) -> send(field, dir * (isBig ? big : step), ""));
    }

    private static String skill(double days) {
        return Component.translatable("concord.skill." + Techs.skill(Math.round(days * 24000)).name().toLowerCase(Locale.ROOT)).getString();
    }

    private List<Prop> props() {
        var v = view.values();
        var x = view.extra();
        List<Prop> out = new ArrayList<>();
        out.add(new Prop("food", step(Math.round(v.food() * 100) + "%", "food", 0.1, 0.5), ""));
        out.add(new Prop("fatigue", step(fmt(v.fatigue(), 1), "fatigue", 1, 5), ""));
        out.add(new Prop("strain", step(String.valueOf(v.strain()), "strain", 1, 5), ""));
        out.add(new Prop("hours", step(fmt(v.hoursToday(), 1) + " h", "hours", 1, 4), ""));
        out.add(new Prop("farmer", step(fmt(v.farmerDays(), 1) + " d", "farmer", 0.5, 3), skill(v.farmerDays())));
        out.add(new Prop("scholar", step(fmt(v.scholarDays(), 1) + " d", "scholar", 0.5, 3), skill(v.scholarDays())));
        out.add(new Prop("tenure", step(fmt(x.tenureDays(), 1) + " d", "tenure", 1, 7), ""));
        if (x.timekeeping()) {
            List<String> names = new ArrayList<>();
            names.add("");
            names.addAll(x.timetables());
            List<Component> labels = names.stream().map(n -> n.isEmpty()
                    ? Component.translatable("concord.screen.timetables.standard") : (Component) Component.literal(n)).toList();
            String current = x.timetable().isEmpty() ? labels.get(0).getString() : x.timetable();
            out.add(new Prop("timetable", Cell.dropdown(current, Cell.LINK, labels, names.indexOf(x.timetable()),
                    i -> send("timetable", 0, names.get(i))), ""));
        } else {
            out.add(new Prop("timetable", Cell.text(Component.translatable("concord.screen.villager_debug.no_timekeeping").getString(), GREY), ""));
        }
        out.add(new Prop("pinned", x.canPin() || x.pinned() ? Cell.toggle(x.pinned(), () -> send("pin", 0, ""))
                : Cell.text(Component.translatable("concord.screen.villager_debug.no_job").getString(), GREY), ""));
        return out;
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        var h = view.header();
        g.drawString(font, h.name() + (h.settlement().isEmpty() ? "" : " · " + h.settlement()), left, 13, GOLD);
        String state = Component.translatable("concord.screen.villager_debug.state", Math.round(h.loyalty()),
                Component.translatable("concord.loyalty." + Loyalty.band(h.loyalty()).name().toLowerCase(Locale.ROOT)),
                fmt(h.productivity(), 2)).getString();
        g.drawString(font, state, left + WIDTH - font.width(state), 13, GREY);
        form.setRows(props());
        form.render(g, this, formRect());
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        return form.scroll(formRect(), x, y, amount);
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        return form.click(this, formRect(), x, y, button);
    }

    private static String fmt(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }
}
