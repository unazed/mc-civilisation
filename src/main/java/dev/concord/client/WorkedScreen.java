package dev.concord.client;

import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Tabs;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.StaffView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * The screen of a structure that's worked (the owner's ask: one frame, not one written out a
 * controller): its name (click to rename), a line for what's wrong with it, and tabs. A controller
 * gives its own tabs ({@link #own}); Workers and Distribution are the frame's, the same on every
 * one, after them. A tab is parts one under the other (a table, a line, something drawn), and
 * scrolls when they're taller than the window. It asks for its view again every second.
 */
public abstract class WorkedScreen extends KitScreen {
    protected static final int WIDTH = 360, TOP = 28, HEADING = 13, GAP = 8;
    protected static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, RED = 0xFFFF6060,
            LINK = 0xFFA0C8FF, GREEN = 0xFF7FD27F, AMBER = 0xFFE0C060;

    /** One block of a tab: as tall as it says, drawn and clicked in the rect it's given; a heading over it, if it has one. */
    public interface Part {
        int height();

        void render(GuiGraphics g, Rect r);

        default boolean click(Rect r, double x, double y, int button) {
            return false;
        }

        /** The wheel with shift held, over it (a table's own columns). */
        default boolean scroll(Rect r, double x, double y, double amount) {
            return false;
        }

        /** The wheel over it with no shift held: true if it's the part's own (a chart's zoom), else the tab scrolls. */
        default boolean wheel(Rect r, double x, double y, double amount) {
            return false;
        }

        /** The mouse moved with a button held (a chart being dragged). */
        default boolean drag(Rect r, double x, double y) {
            return false;
        }

        default boolean release(Rect r) {
            return false;
        }

        /** Whether it takes all the room left under it in the window, as wide as the panel (a tab of one such doesn't scroll). */
        default boolean fills() {
            return false;
        }

        default Component heading() {
            return null;
        }
    }

    public record Tab(String key, Component label, List<Part> parts) {
        public Tab(String key, Component label, Part... parts) {
            this(key, label, List.of(parts));
        }
    }

    private int ticks;
    private final Map<String, Integer> scrolls = new HashMap<>();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private DistributionList distribution;
    /** The tabs as last laid out (the same for drawing and clicks). */
    private List<Tab> tabs = List.of();

    protected WorkedScreen(Component title) {
        super(title);
    }

    // ---- what a controller says of itself ----

    public abstract BlockPos pos();

    /** The name it's been given ("": none). */
    protected abstract String name();

    protected abstract String settlement();

    /** Its title with no name of its own ("%s's Forester's Lodge": the settlement's name goes in). */
    protected abstract String titleKey();

    /** What it's called in the rename box ("Forester's Lodge"). */
    protected abstract String structureKey();

    /** The key its view is asked for under (ClientState.refresh). */
    protected abstract String refreshKey();

    /** What's wrong with it, or null. */
    protected Component problem() {
        return null;
    }

    /** Its own tabs, first in the strip. */
    protected abstract List<Tab> own();

    /** The Workers tab ("Foresters 2 / 3" and their table), or null: nobody works it. */
    protected abstract Tab workers();

    /** How it shares out what it gives, or null: it gives nothing to share. Shown once Logistics is researched. */
    protected abstract FarmViewPayload.Sharing sharing();

    /** What it's called as a destination of its own goods ("This lodge"): a translation key. */
    protected String selfKey() {
        return "concord.screen.farm.share.self";
    }

    // ---- parts ----

    /** A table as a part, with room for a row even when it has none. */
    protected Part table(Table<?> table) {
        return table(null, table);
    }

    protected Part table(Supplier<Component> heading, Table<?> table) {
        WorkedScreen ui = this;
        return new Part() {
            @Override
            public int height() {
                return Math.max(table.height(), Table.HEADER + Table.ROW);
            }

            @Override
            public void render(GuiGraphics g, Rect r) {
                table.render(g, ui, r);
            }

            @Override
            public boolean click(Rect r, double x, double y, int button) {
                return table.click(ui, r, x, y, button);
            }

            @Override
            public boolean scroll(Rect r, double x, double y, double amount) {
                return table.scroll(r, x, y, amount);
            }

            @Override
            public Component heading() {
                return heading == null ? null : heading.get();
            }
        };
    }

    /** A line of text (nothing, and no room taken, while it's null). */
    protected Part line(Supplier<Component> text, int colour) {
        return new Part() {
            @Override
            public int height() {
                return text.get() == null ? -GAP : 10;
            }

            @Override
            public void render(GuiGraphics g, Rect r) {
                Component c = text.get();
                if (c != null) WorkedScreen.this.text(g, c, r.x(), r.y() + 1, r.w(), colour);
            }
        };
    }

    /** Something drawn by the controller itself: so tall, drawn in its rect. */
    protected Part drawn(IntSupplier height, java.util.function.BiConsumer<GuiGraphics, Rect> draw) {
        return new Part() {
            @Override
            public int height() {
                return height.getAsInt();
            }

            @Override
            public void render(GuiGraphics g, Rect r) {
                draw.accept(g, r);
            }
        };
    }

    /** A time chart as a part: the wheel over it zooms, a drag pans. */
    protected Part chart(Supplier<Component> heading, int height, dev.concord.client.ui.Chart chart,
                         Supplier<List<dev.concord.client.ui.Chart.Pane>> panes, dev.concord.client.ui.Chart.Clock clock) {
        WorkedScreen ui = this;
        return new Part() {
            @Override
            public int height() {
                return height;
            }

            @Override
            public void render(GuiGraphics g, Rect r) {
                chart.render(g, ui, r, panes.get(), clock);
            }

            @Override
            public boolean click(Rect r, double x, double y, int button) {
                return button == 0 && chart.press(r, x, y);
            }

            @Override
            public boolean wheel(Rect r, double x, double y, double amount) {
                return chart.scroll(r, x, y, amount);
            }

            @Override
            public boolean drag(Rect r, double x, double y) {
                return chart.drag(r, x);
            }

            @Override
            public boolean release(Rect r) {
                return chart.release();
            }

            @Override
            public Component heading() {
                return heading.get();
            }
        };
    }

    /** What a part drawn by the controller does with a click in its rect. */
    public interface Clicker {
        boolean click(Rect r, double x, double y, int button);
    }

    /** As {@link #drawn(IntSupplier, java.util.function.BiConsumer)}, and clicked. */
    protected Part drawn(IntSupplier height, java.util.function.BiConsumer<GuiGraphics, Rect> draw, Clicker click) {
        return new Part() {
            @Override
            public int height() {
                return height.getAsInt();
            }

            @Override
            public void render(GuiGraphics g, Rect r) {
                draw.accept(g, r);
            }

            @Override
            public boolean click(Rect r, double x, double y, int button) {
                return click.click(r, x, y, button);
            }
        };
    }

    /** The workers every job has: who, how skilled, and what they're doing (hover for what's in their hands). */
    protected static Table<StaffView.Worker> staffTable() {
        return staffTable(false);
    }

    /** With tools, a last column for each worker's tool there and the life left in it (a mine's, a lodge's: the owner's yes, 2026-12-22). */
    protected static Table<StaffView.Worker> staffTable(boolean tools) {
        Table<StaffView.Worker> t = staffRows();
        if (tools) t.column(new Table.Column<StaffView.Worker>(Component.translatable("concord.screen.col.tool"), 104, w -> toolText(w.tool()))
                .colour(w -> w.tool().none() ? DIM : w.tool().share() < 0.2f ? AMBER : GREY)
                .tip(w -> toolTip(w.tool())));
        return t;
    }

    /**
     * The tools a workplace may take (the owner's yes, 2026-12-22), for under its workers: a tick, the
     * tool, its rate, how many the stockpiles it draws from hold. Ticked or not is sent at once.
     */
    protected Table<StaffView.Choice> toolTable() {
        return new Table<StaffView.Choice>(StaffView.Choice::item)
                .unselectable()
                .empty(Component.translatable("concord.screen.tools.none"))
                .column(Table.Column.<StaffView.Choice>cells(Component.empty(), 28, c -> dev.concord.client.ui.Cell.toggle(c.allowed(), () -> {
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.GroupPayload(pos(), "tools", c.item(), c.allowed() ? "deny" : "allow"));
                    ClientState.refresh(refreshKey(), pos());
                })))
                .column(Table.Column.<StaffView.Choice>cells(Component.translatable("concord.screen.tools.may"), 0, c -> {
                    net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(
                            net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(c.item())));
                    return dev.concord.client.ui.Cell.item(stack, stack.getHoverName().getString(), c.allowed() ? WHITE : DIM);
                }).tip(c -> List.of(Component.translatable("concord.screen.tools.tip").withColor(GREY))))
                .column(new Table.Column<StaffView.Choice>(Component.translatable("concord.screen.tools.rate"), 44,
                        c -> String.format(java.util.Locale.ROOT, "%.2f×", c.speed()).replace("0×", "×")).colour(c -> c.allowed() ? GREY : DIM).right())
                .column(new Table.Column<StaffView.Choice>(Component.translatable("concord.screen.tools.stock"), 56,
                        c -> String.valueOf(c.stock())).colour(c -> !c.allowed() ? DIM : c.stock() == 0 ? AMBER : GREY).right());
    }

    private List<StaffView.Member> burnables = List.of();
    private Table<StaffView.Member> burnTable;

    private void burns(StaffView.Member m, String action) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.GroupPayload(pos(), dev.concord.settlement.Groups.FUEL, m.item(), action));
        ClientState.refresh(refreshKey(), pos());
    }

    /** One place up or down among the fuels it may burn, or nothing where there's none to move past. */
    private dev.concord.client.ui.Cell arrow(StaffView.Member m, int step) {
        List<StaffView.Member> allowed = burnables.stream().filter(StaffView.Member::allowed).toList();
        int i = allowed.indexOf(m), to = i + step;
        return i < 0 || to < 0 || to >= allowed.size() ? dev.concord.client.ui.Cell.text("", GREY)
                : dev.concord.client.ui.Cell.link(step < 0 ? "▲" : "▼", GREY, () -> burns(m, step < 0 ? "up" : "down"));
    }

    /**
     * The Fuel tab (the owner's yes, 2026-12-22), the same wherever a fire's fed: whatever burns in the
     * stockpiles it draws from, a tick for what it may burn, those first and in the order they're used.
     */
    protected Tab fuel(List<StaffView.Member> members) {
        burnables = members;
        if (burnTable == null) burnTable = new Table<StaffView.Member>(StaffView.Member::item)
                .unselectable()
                .empty(Component.translatable("concord.screen.fuel.none"))
                .column(Table.Column.<StaffView.Member>cells(Component.empty(), 14,
                        m -> dev.concord.client.ui.Cell.tick(m.allowed(), () -> burns(m, m.allowed() ? "deny" : "allow"))))
                .column(Table.Column.<StaffView.Member>cells(Component.translatable("concord.screen.fuel.may"), 0, m -> {
                    net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(
                            net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(m.item())));
                    return dev.concord.client.ui.Cell.named(stack, stack.getHoverName(), m.allowed() ? WHITE : DIM, 0);
                }))
                .column(new Table.Column<StaffView.Member>(Component.translatable("concord.screen.tools.stock"), 56,
                        m -> String.valueOf(m.stock())).colour(m -> !m.allowed() ? DIM : m.stock() == 0 ? AMBER : GREY).right())
                .column(Table.Column.<StaffView.Member>cells(Component.empty(), 14, m -> arrow(m, -1)))
                .column(Table.Column.<StaffView.Member>cells(Component.empty(), 14, m -> arrow(m, 1)));
        burnTable.setRows(members);
        return new Tab("fuel", Component.translatable("concord.screen.fuel"), table(burnTable));
    }

    /** "Copper Pick 62%", or a dash. */
    public static String toolText(StaffView.Tool tool) {
        if (tool.none()) return "—";
        String name = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(tool.item())).getDescription().getString();
        return name + " " + Math.round(tool.share() * 100) + "%";
    }

    public static List<Component> toolTip(StaffView.Tool tool) {
        return List.of((tool.none() ? Component.translatable("concord.screen.tip.tool.none")
                : Component.translatable("concord.screen.tip.tool", String.format(java.util.Locale.ROOT, "%.2f", tool.speed()))).withColor(GREY));
    }

    private static Table<StaffView.Worker> staffRows() {
        return new Table<StaffView.Worker>(StaffView.Worker::name)
                .unselectable()
                .empty(Component.translatable("concord.screen.farm.no_workers"))
                .column(new Table.Column<StaffView.Worker>(Component.translatable("concord.screen.admin.col.name"), 0, StaffView.Worker::name))
                .column(new Table.Column<StaffView.Worker>(Component.translatable("concord.screen.farm.col.skill"), 80,
                        w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
                .column(new Table.Column<StaffView.Worker>(Component.translatable("concord.screen.farm.col.doing"), 124,
                        w -> Component.translatable(w.status()).getString())
                        .colour(w -> WorkerStatus.colour(w.status()))
                        .tip(w -> FarmScreen.carryingTip(w.hands())));
    }

    // ---- the frame ----

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh(refreshKey(), pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed(refreshKey(), pos());
    }

    @Override
    protected void init() {
        second = second();
        if (second != null) addRenderableWidget(second);
        done = addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(0, 0, 150, 20).build());
        buttons();
    }

    private net.minecraft.client.gui.components.Button second, done;

    /** A button of its own beside Done (the frame places it), or null. */
    protected net.minecraft.client.gui.components.Button second() {
        return null;
    }

    /** Whether its own button has anything to do now: it's left out while it hasn't (the owner's rule), and Done stands alone. */
    protected boolean secondShown() {
        return true;
    }

    /** Done in the middle, or beside the controller's own button while that's shown. */
    private void buttons() {
        if (done == null) return;
        int mid = left() + wide() / 2, by = height - 28;
        boolean two = second != null && secondShown();
        if (second != null) {
            second.visible = two;
            second.setRectangle(150, 20, mid - 154, by);
        }
        done.setRectangle(150, 20, two ? mid + 4 : mid - 75, by);
    }

    /** How wide its panel is: a table's width, unless it has something that wants the window (a workshop's flow). */
    protected int wide() {
        return WIDTH;
    }

    /** How tall what it has over its tabs is ({@link #head}): by default its problem line, if there's one. */
    protected int headHeight() {
        return problem() == null ? 0 : 12;
    }

    /** What it has over its tabs, drawn from (x, y), w wide. */
    protected void head(GuiGraphics g, int x, int y, int w) {
        Component problem = problem();
        if (problem != null) text(g, problem, x, y, w, RED);
    }

    /** The open tab's key ("" before it's first drawn). */
    protected String openKey() {
        Tab tab = open();
        return tab == null ? "" : tab.key();
    }

    /** How many fluids its tray shows (0: it has none). */
    protected int gauges() {
        return 0;
    }

    /** What its tray shows: a FluidTray hung beside the panel, {@link #gauges} of them. */
    protected List<dev.concord.client.ui.FluidTray.Entry> tray() {
        return List.of();
    }

    /** The panel's left: centred, or with its tray beside it centred together when both don't fit. */
    protected int left() {
        int centred = width / 2 - wide() / 2;
        if (gauges() == 0) return centred;
        int tray = dev.concord.client.ui.FluidTray.width(gauges()) + 2, panel = wide() + 20;
        if (centred + wide() + 10 + tray <= width) return centred;
        return Math.max(10, (width - panel - tray) / 2 + 10);
    }

    private int bottom() {
        return height - 40;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + wide() + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, wide() + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, TOP - 6, left + wide() + 10, TOP - 5, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + wide() + 10, height - 33, 0xFF3A3A3A);
    }

    /** The tabs there are now: the controller's own, then Workers, then Distribution once it's to be had. */
    private List<Tab> gather() {
        List<Tab> out = new ArrayList<>(own());
        Tab staff = workers();
        if (staff != null) out.add(staff);
        FarmViewPayload.Sharing sharing = sharing();
        if (sharing != null && sharing.shown()) {
            if (distribution == null) distribution = new DistributionList(this::pos, this::sharing, selfKey());
            distribution.setRows();
            DistributionList list = distribution;
            WorkedScreen ui = this;
            out.add(new Tab("distribution", Component.translatable("concord.screen.farm.distribution"), new Part() {
                @Override
                public int height() {
                    return list.height();
                }

                @Override
                public void render(GuiGraphics g, Rect r) {
                    list.render(g, ui, r);
                }

                @Override
                public boolean click(Rect r, double x, double y, int button) {
                    return list.click(ui, r, x, y, button);
                }

                @Override
                public boolean scroll(Rect r, double x, double y, double amount) {
                    return list.scroll(r, x, y, amount);
                }
            }));
        }
        return out;
    }

    private Tabs strip() {
        List<Component> labels = new ArrayList<>();
        for (Tab t : tabs) labels.add(t.label());
        return new Tabs("worked:" + refreshKey(), labels);
    }

    /** The strip's area: under the problem line, if there's one. */
    private Rect stripRect() {
        return new Rect(left(), TOP + headHeight(), wide(), Tabs.HEIGHT);
    }

    private int bodyTop() {
        return stripRect().y() + Tabs.HEIGHT + 4;
    }

    private Tab open() {
        return tabs.isEmpty() ? null : tabs.get(Math.max(0, Math.min(tabs.size() - 1, strip().open())));
    }

    /** Where the open tab's parts are at its scroll, and how tall they are together. */
    private List<Rect> rects(Tab tab, int[] total) {
        List<Rect> out = new ArrayList<>();
        int scroll = scrolls.getOrDefault(tab.key(), 0), y = bodyTop() - scroll, start = y;
        for (Part p : tab.parts()) {
            if (p.heading() != null) y += HEADING;
            int h = p.fills() ? Math.max(0, bottom() - y - scroll) : p.height(); // the room left unscrolled, or scrolling would make more to scroll
            out.add(new Rect(left(), y, p.fills() ? wide() : Math.min(wide(), WIDTH), Math.max(0, h)));
            y += h + (p.fills() ? 0 : GAP);
        }
        total[0] = y - start;
        return out;
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        Component title = ClientState.title(name(), titleKey(), settlement());
        nameEdit.render(g, font, title, left + wide() / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        buttons();
        head(g, left, TOP, wide());
        if (gauges() > 0) {
            List<Component> tip = dev.concord.client.ui.FluidTray.render(g, font,
                    dev.concord.client.ui.FluidTray.place(width, left - 10, 4, wide() + 20, height - 8, gauges()), tray(), mouseX(), mouseY());
            if (tip != null) tooltip(tip);
        }
        tabs = gather();
        Tab tab = open();
        if (tab == null) return;
        strip().render(g, this, stripRect());
        int[] total = new int[1];
        rects(tab, total);
        int shown = bottom() - bodyTop();
        scrolls.put(tab.key(), Math.max(0, Math.min(scrolls.getOrDefault(tab.key(), 0), Math.max(0, total[0] - shown))));
        List<Rect> at = rects(tab, total);
        g.enableScissor(left - 4, bodyTop() - 2, left + wide() + 4, bottom());
        for (int i = 0; i < at.size(); i++) {
            Part p = tab.parts().get(i);
            Rect r = at.get(i);
            if (p.heading() != null) g.drawString(font, p.heading(), left, r.y() - HEADING + 2, GOLD);
            if (r.h() > 0) p.render(g, r);
        }
        g.disableScissor();
        if (distribution != null) distribution.renderEdit(g, mouseX(), mouseY());
        if (total[0] > shown) { // scroll bar
            int bar = Math.max(10, shown * shown / total[0]);
            int by = bodyTop() + (shown - bar) * scrolls.get(tab.key()) / Math.max(1, total[0] - shown);
            g.fill(left + wide() + 6, by, left + wide() + 8, by + bar, 0xFF808080);
        }
        over(g);
    }

    /** Drawn last, over everything (a controller's own edit box). */
    protected void over(GuiGraphics g) {
    }

    /** A click nothing of the frame's took, before the tabs see it (a controller's own edit box). */
    protected boolean first(double x, double y, int button) {
        return false;
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (distribution != null && distribution.editClick(font, x, y)) return true;
        if (first(x, y, button)) return true;
        if (button == 0 && nameEdit.click(font, x, y, name(), Component.translatable(structureKey()), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(pos(), n))) return true;
        if (button == 0 && !tabs.isEmpty() && strip().click(this, stripRect(), x, y)) {
            TitleEdit.stop();
            return true;
        }
        Tab tab = open();
        if (tab == null || y < bodyTop() - 2 || y >= bottom()) return false;
        List<Rect> at = rects(tab, new int[1]);
        for (int i = 0; i < at.size(); i++) if (at.get(i).h() > 0 && tab.parts().get(i).click(at.get(i), x, y, button)) return true;
        return false;
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        Tab tab = open();
        if (tab == null) return false;
        if (hasShiftDown()) {
            List<Rect> at = rects(tab, new int[1]);
            for (int i = 0; i < at.size(); i++) if (at.get(i).h() > 0 && tab.parts().get(i).scroll(at.get(i), x, y, amount)) return true;
            return false;
        }
        List<Rect> over = rects(tab, new int[1]);
        for (int i = 0; i < over.size(); i++) {
            if (over.get(i).contains((int) x, (int) y) && tab.parts().get(i).wheel(over.get(i), x, y, amount)) return true;
        }
        TitleEdit.stop();
        scrolls.put(tab.key(), Math.max(0, scrolls.getOrDefault(tab.key(), 0) - (int) Math.round(amount * 24)));
        return true;
    }

    @Override
    protected boolean dragged(double x, double y) {
        Tab tab = open();
        if (tab == null) return false;
        List<Rect> at = rects(tab, new int[1]);
        for (int i = 0; i < at.size(); i++) if (at.get(i).h() > 0 && tab.parts().get(i).drag(at.get(i), x, y)) return true;
        return false;
    }

    @Override
    protected boolean released(double x, double y) {
        Tab tab = open();
        if (tab == null) return false;
        boolean any = false;
        List<Rect> at = rects(tab, new int[1]);
        for (int i = 0; i < at.size(); i++) any |= tab.parts().get(i).release(at.get(i));
        return any;
    }
}
