package dev.concord.client;

import dev.concord.client.ui.Chart;
import dev.concord.network.HeatReadingPayload;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A heat body's readings as the kit's Chart draws them: a pane a unit (°C, kg/h), and a dashed line at the least °C its work needs. */
public final class HeatChart {
    private HeatChart() {
    }

    /** Times are game hours; labelled as the clock reads (game time 0 is 06:00). */
    public static final Chart.Clock CLOCK = new Chart.Clock() {
        @Override
        public String label(double hours, double step) {
            return time(hours);
        }

        @Override
        public String full(double hours) {
            return time(hours);
        }
    };

    private static String time(double hours) {
        double h = ((hours + 6) % 24 + 24) % 24;
        int hh = (int) h, mm = (int) Math.round((h - hh) * 60) % 60;
        return String.format(Locale.ROOT, "%02d:%02d", hh, mm);
    }

    public static List<Chart.Pane> panes(HeatReadingPayload r) {
        return panes(r.series(), r.num(4));
    }

    /** Series of readings in panes by unit, with a dashed line at the least °C (NaN: none). */
    public static List<Chart.Pane> panes(List<HeatReadingPayload.Series> all, float least) {
        Map<String, List<Chart.Series>> byUnit = new LinkedHashMap<>();
        double first = Double.POSITIVE_INFINITY, last = Double.NEGATIVE_INFINITY;
        for (HeatReadingPayload.Series s : all) {
            double[] t = new double[s.times().size()], v = new double[s.values().size()];
            for (int i = 0; i < t.length; i++) {
                t[i] = s.times().get(i);
                v[i] = s.values().get(i);
            }
            if (t.length > 0) {
                first = Math.min(first, t[0]);
                last = Math.max(last, t[t.length - 1]);
            }
            String unit = s.unit();
            byUnit.computeIfAbsent(unit, k -> new ArrayList<>()).add(new Chart.Series(
                    Component.translatable("concord.heat.series." + s.key()).getString(), s.colour(), t, v,
                    x -> String.format(Locale.ROOT, decimals(unit), x, unit), false));
        }
        if (!Float.isNaN(least) && byUnit.containsKey("°C") && first < last) {
            byUnit.get("°C").add(new Chart.Series(Component.translatable("concord.heat.series.least").getString(), 0xFF80E080,
                    new double[]{first, last}, new double[]{least, least}, x -> String.format(Locale.ROOT, "%.0f °C", x), true));
        }
        List<Chart.Pane> out = new ArrayList<>();
        byUnit.forEach((unit, series) -> out.add(new Chart.Pane(x -> String.format(Locale.ROOT, axis(unit), x), unit.equals("kg/h") || unit.equals("g/s") || unit.equals("L/s") || unit.equals("m³"), series)));
        return out;
    }

    private static String axis(String unit) {
        return switch (unit) {
            case "L/s", "m³" -> "%.2f";
            case "kPa", "m" -> "%.1f";
            default -> "%.0f";
        };
    }

    private static String decimals(String unit) {
        return switch (unit) {
            case "kg/h", "L/s", "m³" -> "%.2f %s";
            case "g/s", "kPa", "m" -> "%.1f %s";
            default -> "%.0f %s";
        };
    }

    /** "4.2 kW", "850 W". */
    public static String watts(double w) {
        return Math.abs(w) >= 1000 ? String.format(Locale.ROOT, "%.1f kW", w / 1000) : String.format(Locale.ROOT, "%.0f W", w);
    }
}
