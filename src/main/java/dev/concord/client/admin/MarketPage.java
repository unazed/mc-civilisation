package dev.concord.client.admin;

import dev.concord.client.ClientState;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Popup;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.MarketPayload;
import dev.concord.network.MarketRequestPayload;
import dev.concord.sim.History;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * A settlement's market history for one commodity: hourly for the last week, daily before that.
 * Tick statistics to show; they're drawn in stacked panes by unit (hours, scarcity, days, items)
 * on one zoomable time axis. The history is asked for when the page needs it, never pushed.
 */
public final class MarketPage implements Page {
    private static final long REFRESH_MS = 10_000, RETRY_MS = 1_000;
    private static final int BOX = 7;

    /** A statistic: its index in a sample, lang key, colour, value format, dashed, and pane (by unit). */
    private record Stat(int index, String key, int colour, DoubleFunction<String> format, boolean dashed, int pane) {
    }

    private static final int HOURS = 0, TIMES = 1, DAYS = 2, ITEMS = 3;

    private static final List<Stat> STATS = List.of(
            new Stat(History.VALUE, "value", GOLD, v -> num(v) + " h", false, HOURS),
            new Stat(History.SCARCITY, "scarcity", 0xFFFF8080, v -> "×" + num(v), true, TIMES),
            new Stat(History.COVER, "cover", LINK, v -> num(v) + " d", false, DAYS),
            new Stat(History.DEMAND, "demand", GREEN, v -> num(v) + "/d", false, ITEMS),
            new Stat(History.STOCK, "stock", 0xFFD0D0D0, v -> String.valueOf(Math.round(v)), false, ITEMS),
            new Stat(History.LABOUR, "labour", 0xFFC090FF, v -> num(v) + " h", true, HOURS));

    private static final List<DoubleFunction<String>> AXES = List.of(
            v -> num(v) + " h", v -> "×" + num(v), v -> num(v) + " d", MarketPage::num);

    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private String item = "";
    private final Set<String> shown = new LinkedHashSet<>(List.of("value", "scarcity", "demand", "stock"));
    private final Chart chart = new Chart(6, 168);
    private long asked;
    private Rect pick;
    private final List<Rect> toggles = new ArrayList<>();
    private final List<Rect> zooms = new ArrayList<>();
    private static final double[] ZOOMS = {Double.MAX_VALUE, 168, 24};

    public MarketPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
    }

    private static String num(double v) {
        if (Math.abs(v) >= 10 || Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf(Math.round(v));
        return String.format(Locale.ROOT, Math.abs(v) < 1 ? "%.2f" : "%.1f", v);
    }

    private static String itemName(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)).getDescription().getString();
    }

    private MarketPayload view() {
        MarketPayload m = ClientState.market;
        return m != null && m.settlement().equals(id) ? m : null;
    }

    /** Asks for the commodity's history when it's missing, stale or a different one was picked. */
    private void request() {
        long now = System.currentTimeMillis();
        MarketPayload m = view();
        boolean wrong = m == null || (!item.isEmpty() && !item.equals(m.item()));
        if (now - asked < (wrong ? RETRY_MS : REFRESH_MS)) return;
        asked = now;
        PacketDistributor.sendToServer(new MarketRequestPayload(id, item));
    }

    private static final Chart.Clock CLOCK = new Chart.Clock() {
        @Override
        public String label(double t, double step) {
            long day = (long) Math.floor(t / 24);
            double inDay = t - day * 24;
            if (step >= 24 || Math.abs(inDay) < 1e-6) return "d" + day;
            return String.format(Locale.ROOT, "%02d:00", (int) ((Math.round(inDay) + 6) % 24));
        }

        @Override
        public String full(double t) {
            long day = (long) Math.floor(t / 24);
            double inDay = t - day * 24;
            int minutes = (int) Math.floor(inDay * 60);
            return String.format(Locale.ROOT, "d%d %02d:%02d", day, (minutes / 60 + 6) % 24, minutes % 60);
        }
    };

    /** One statistic's points: daily before the hourly week, then hourly. Times in hours. */
    private static Chart.Series series(MarketPayload m, Stat st) {
        List<Double> ts = new ArrayList<>(), vs = new ArrayList<>();
        List<Float> hv = m.hours().values(), dv = m.days().values();
        int hs = hv.size() / History.STATS, ds = dv.size() / History.STATS;
        double firstHour = m.hours().last() == Long.MIN_VALUE ? Double.MAX_VALUE : m.hours().last() - hs + 1;
        if (m.days().last() != Long.MIN_VALUE) {
            for (int i = 0; i < ds; i++) {
                double t = (m.days().last() - ds + 1 + i + 1) * 24.0;
                if (t >= firstHour) continue;
                ts.add(t);
                vs.add((double) dv.get(i * History.STATS + st.index()));
            }
        }
        if (m.hours().last() != Long.MIN_VALUE) {
            for (int i = 0; i < hs; i++) {
                ts.add(firstHour + i);
                vs.add((double) hv.get(i * History.STATS + st.index()));
            }
        }
        double[] t = new double[ts.size()], v = new double[vs.size()];
        for (int i = 0; i < t.length; i++) {
            t[i] = ts.get(i);
            v[i] = vs.get(i);
        }
        return new Chart.Series(Component.translatable("concord.screen.market.stat." + st.key()).getString(),
                st.colour(), t, v, st.format(), st.dashed());
    }

    private static final int MEALS = 0xFFE0E0E0;

    /** The hours the settlement ate in, as chart markers (times in hours, as the series). */
    private List<Chart.Marker> meals() {
        var p = ClientState.marketMeals;
        List<Chart.Marker> out = new ArrayList<>();
        if (p == null || !p.settlement().equals(id) || p.last() == Long.MIN_VALUE) return out;
        List<Float> v = p.servings();
        double most = 0;
        for (float f : v) most = Math.max(most, f);
        for (int i = 0; i < v.size(); i++) {
            if (!(v.get(i) > 0)) continue;
            long hour = p.last() - v.size() + 1 + i;
            out.add(new Chart.Marker(hour + 0.5, most > 0 ? v.get(i) / most : 0, Component.translatable("concord.screen.market.meal",
                    String.format(Locale.ROOT, "%02d:00", (int) ((Math.floorMod(hour, 24L) + 6) % 24)), num(v.get(i))).withColor(MEALS)));
        }
        return out;
    }

    private Rect chartRect(Rect a) {
        int y = a.y() + 2 * (ROW + 6);
        return new Rect(a.x(), y, a.w(), a.bottom() - y);
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        request();
        var font = ui.font();
        g.drawString(font, name(s), a.x(), a.y(), GOLD);
        pick = null;
        toggles.clear();
        zooms.clear();
        MarketPayload m = view();
        int y = a.y() + ROW + 6;
        if (m == null || m.item().isEmpty()) {
            Page.wrapped(g, font, Component.translatable(m == null ? "concord.screen.market.loading" : "concord.screen.market.empty"),
                    a.x(), y, a.w(), GREY);
            return;
        }
        if (item.isEmpty()) item = m.item();

        // Quick zooms, right of the title.
        int zx = a.right();
        String[] zl = {"all", "week", "day"};
        for (int i = zl.length - 1; i >= 0; i--) {
            String t = Component.translatable("concord.screen.market.zoom." + zl[i]).getString();
            zx -= font.width(t);
            boolean on = Math.abs(chart.span() - ZOOMS[i]) < 1e-6;
            g.drawString(font, t, zx, a.y(), on ? WHITE : LINK);
            zooms.add(0, new Rect(zx, a.y() - 1, font.width(t), 10));
            zx -= 8;
        }

        // Commodity, then the statistics to show.
        String label = itemName(m.item()) + " ▾";
        g.drawString(font, label, a.x(), y, LINK);
        pick = new Rect(a.x(), y - 1, font.width(label), 10);
        int tx = a.x() + Math.max(110, font.width(label) + 16);
        for (Stat st : STATS) {
            boolean on = shown.contains(st.key());
            String nm = Component.translatable("concord.screen.market.stat." + st.key()).getString();
            g.renderOutline(tx, y, BOX, BOX, st.colour());
            if (on) g.fill(tx + 2, y + 2, tx + BOX - 2, y + BOX - 2, st.colour());
            g.drawString(font, nm, tx + BOX + 3, y, on ? st.colour() : GREY);
            int w = BOX + 3 + font.width(nm);
            toggles.add(new Rect(tx, y - 1, w, 10));
            if (st.index() == History.STOCK && m.now().carried() > 0) {
                ui.tooltipIf(new Rect(tx, y - 1, w, 10), List.of(Component.translatable("concord.stock.split", m.now().stored(), m.now().carried())));
            }
            tx += w + 10;
        }
        // Meal lines: when the settlement ate.
        {
            boolean on = ClientState.marketMealLines;
            String nm = Component.translatable("concord.screen.market.meals").getString();
            g.renderOutline(tx, y, BOX, BOX, MEALS);
            if (on) g.fill(tx + 2, y + 2, tx + BOX - 2, y + BOX - 2, MEALS);
            g.drawString(font, nm, tx + BOX + 3, y, on ? MEALS : GREY);
            toggles.add(new Rect(tx, y - 1, BOX + 3 + font.width(nm), 10));
        }

        List<Chart.Pane> panes = new ArrayList<>();
        for (int unit = HOURS; unit <= ITEMS; unit++) {
            List<Chart.Series> list = new ArrayList<>();
            for (Stat st : STATS) if (st.pane() == unit && shown.contains(st.key())) list.add(series(m, st));
            if (!list.isEmpty()) panes.add(new Chart.Pane(AXES.get(unit), unit == DAYS || unit == ITEMS, list));
        }
        chart.render(g, ui, chartRect(a), panes, CLOCK, ClientState.marketMealLines ? meals() : List.of());
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        MarketPayload m = view();
        if (pick != null && pick.contains(x, y) && m != null) {
            List<String> items = m.items();
            List<dev.concord.client.ui.Picker.Row> rows = items.stream().map(c -> dev.concord.client.ui.Picker.Row.of(
                    new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(c))),
                    Component.literal(itemName(c)), Component.empty())).toList();
            ui.popup(new dev.concord.client.ui.Picker(pick.x(), pick.bottom() + 2, rows, items.indexOf(m.item()), i -> {
                item = items.get(i);
                asked = 0;
            }));
            return true;
        }
        for (int i = 0; i < toggles.size(); i++) {
            if (!toggles.get(i).contains(x, y)) continue;
            if (i == STATS.size()) {
                ClientState.marketMealLines = !ClientState.marketMealLines;
                return true;
            }
            String key = STATS.get(i).key();
            if (!shown.remove(key)) shown.add(key);
            return true;
        }
        for (int i = 0; i < zooms.size(); i++) {
            if (zooms.get(i).contains(x, y)) {
                chart.zoom(ZOOMS[i]);
                return true;
            }
        }
        return button == 0 && chart.press(chartRect(a), x, y);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return chart.scroll(chartRect(a), x, y, amount);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return chart.drag(chartRect(a), x);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        return chart.release();
    }
}
