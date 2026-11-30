package dev.concord.client.admin;

import dev.concord.client.ui.Chart;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Popup;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.CommodityView;
import dev.concord.network.AdminSnapshotPayload.DayView;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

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
 * A settlement's market over the last week: pick a commodity, tick the statistics to overlay
 * (value, scarcity, cover, demand, stock, labour), each line on its own scale. Hover a day for
 * every ticked value.
 */
public final class MarketPage implements Page {
    private static final int DAYS = 7;
    private static final int BOX = 7;

    /** A statistic: its index in a day's values, lang key, colour, format, dashed. */
    private record Stat(int index, String key, int colour, DoubleFunction<String> format, boolean dashed) {
    }

    private static final List<Stat> STATS = List.of(
            new Stat(5, "value", GOLD, v -> num(v) + " h", false),
            new Stat(4, "scarcity", 0xFFFF8080, v -> "×" + num(v), true),
            new Stat(2, "cover", LINK, v -> num(v) + " d", false),
            new Stat(1, "demand", GREEN, v -> num(v) + "/d", false),
            new Stat(0, "stock", 0xFFD0D0D0, v -> String.valueOf(Math.round(v)), false),
            new Stat(3, "labour", 0xFFC090FF, v -> num(v) + " h", true));

    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private String item;
    private final Set<String> shown = new LinkedHashSet<>(List.of("value", "scarcity", "demand"));
    private Rect pick;
    private final List<Rect> toggles = new ArrayList<>();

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

    private CommodityView current(List<CommodityView> market) {
        if (market.isEmpty()) return null;
        for (CommodityView c : market) if (c.item().equals(item)) return c;
        item = market.get(0).item();
        return market.get(0);
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        var font = ui.font();
        g.drawString(font, name(s), a.x(), a.y(), GOLD);
        List<CommodityView> market = s.stats().market();
        CommodityView c = current(market);
        pick = null;
        toggles.clear();
        int y = a.y() + ROW + 6;
        if (c == null) {
            Page.wrapped(g, font, Component.translatable("concord.screen.market.empty"), a.x(), y, a.w(), GREY);
            return;
        }

        // Commodity, then the statistics to show.
        String label = itemName(c.item()) + " ▾";
        g.drawString(font, label, a.x(), y, LINK);
        pick = new Rect(a.x(), y - 1, font.width(label), 10);
        int tx = a.x() + Math.max(110, font.width(label) + 16);
        for (Stat st : STATS) {
            boolean on = shown.contains(st.key());
            String name = Component.translatable("concord.screen.market.stat." + st.key()).getString();
            g.renderOutline(tx, y, BOX, BOX, st.colour());
            if (on) g.fill(tx + 2, y + 2, tx + BOX - 2, y + BOX - 2, st.colour());
            g.drawString(font, name, tx + BOX + 3, y, on ? st.colour() : GREY);
            int w = BOX + 3 + font.width(name);
            toggles.add(new Rect(tx, y - 1, w, 10));
            tx += w + 10;
        }

        // A fixed week ending on the latest closed day.
        long last = Long.MIN_VALUE;
        for (CommodityView m : market) for (DayView d : m.days()) last = Math.max(last, d.day());
        List<String> columns = new ArrayList<>();
        for (int i = 0; i < DAYS; i++) columns.add(Component.translatable("concord.screen.market.day", last - DAYS + 1 + i).getString());
        List<Chart.Series> series = new ArrayList<>();
        for (Stat st : STATS) {
            if (!shown.contains(st.key())) continue;
            double[] values = new double[DAYS];
            java.util.Arrays.fill(values, Double.NaN);
            for (DayView d : c.days()) {
                int i = (int) (d.day() - (last - DAYS + 1));
                if (i < 0 || i >= DAYS || st.index() >= d.values().size()) continue;
                double v = d.values().get(st.index());
                values[i] = st.key().equals("cover") && v < 0 ? Double.NaN : v; // no demand: no cover to draw
            }
            series.add(new Chart.Series(Component.translatable("concord.screen.market.stat." + st.key()).getString(),
                    st.colour(), values, st.format(), st.dashed()));
        }
        Chart.render(g, ui, new Rect(a.x(), y + ROW + 4, a.w(), a.bottom() - (y + ROW + 4)), columns, series);
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (pick != null && pick.contains(x, y)) {
            List<CommodityView> market = settlement(data, id).map(s -> s.stats().market()).orElse(List.of());
            List<Component> labels = market.stream().map(c -> (Component) Component.literal(itemName(c.item()))).toList();
            int current = -1;
            for (int i = 0; i < market.size(); i++) if (market.get(i).item().equals(item)) current = i;
            ui.popup(new Popup(pick.x(), pick.bottom() + 2, labels, current, i -> item = market.get(i).item()));
            return true;
        }
        for (int i = 0; i < toggles.size(); i++) {
            if (!toggles.get(i).contains(x, y)) continue;
            String key = STATS.get(i).key();
            if (!shown.remove(key)) shown.add(key);
            return true;
        }
        return false;
    }
}
