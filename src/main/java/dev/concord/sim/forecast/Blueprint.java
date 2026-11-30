package dev.concord.sim.forecast;

import dev.concord.sim.Timetables;
import dev.concord.sim.econ.Json;
import dev.concord.sim.econ.PayModule;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A made-up colony, for sweeps: groups of villagers (farmers, scholars, idle mouths) on set
 * hours, fields by size, crop mix, soil and planting, and what's in store. Items, crops and the
 * config come from `tables`, a scenario exported from the game (only its tables are used), so
 * loot and food values are the game's own. A fresh colony: no history, demand or labour yet,
 * starting just after its day closes. `overrides` sets anything in the built scenario by path
 * ("rules.tending").
 */
public record Blueprint(String name, String tables, List<Group> villagers, List<Field> farms, Map<String, Long> stock, Room room,
                        Map<String, Double> portions, Map<String, List<PayModule.Line>> wages, String portioning, String foodOrder,
                        Double housing, Map<String, Object> overrides) {
    /** The game day a blueprint starts on. */
    static final long DAY = 100;

    /**
     * Villagers: role farmer, scholar or idle, how many, their hours (clock hours, start to end;
     * 06–14 by default), a farmer's field (the first by default), experience (ticks worked), a name.
     */
    public record Group(String role, int count, Integer start, Integer end, String farm, Long experience, String name) {
    }

    /**
     * A field of width × depth plots growing a mix (seed to percent), planted in blocks (each crop
     * together, as most first farms are; the default) or rows (alternating crops), wet (the default)
     * or dry, with crops fresh (the default), ripe or at random ages.
     */
    public record Field(String id, int width, int depth, Map<String, Integer> mix, Boolean wet, String planting, String age) {
    }

    /** Empty chests (27 slots) the stockpile has besides what holds the stock now; no room given means unlimited. */
    public record Room(int chests) {
    }

    public Scenario build(Scenario t) {
        Map<String, Long> stock = new LinkedHashMap<>(this.stock == null ? Map.of() : this.stock);
        UUID colony = id("colony:" + name), settlement = id("settlement:" + name);
        long offset = 100 + Math.floorMod(settlement.hashCode(), 200), colonyOffset = Math.floorMod(colony.hashCode(), 100);
        long start = DAY * 24000 + offset + 1;

        List<Scenario.Farm> farms = new ArrayList<>();
        Map<String, String> fieldIds = new HashMap<>();
        List<Field> fields = this.farms == null ? List.of() : this.farms;
        for (int f = 0; f < fields.size(); f++) {
            Field fd = fields.get(f);
            String id = String.valueOf(1000 + f);
            fieldIds.put(fd.id() == null ? id : fd.id(), id);
            farms.add(new Scenario.Farm(id, new LinkedHashMap<>(fd.mix()), plots(fd, f, t)));
        }

        List<Scenario.Villager> people = new ArrayList<>();
        List<String> desks = new ArrayList<>();
        int n = 0;
        List<Group> groups = this.villagers == null ? List.of() : this.villagers;
        for (int g = 0; g < groups.size(); g++) {
            Group gr = groups.get(g);
            String role = gr.role() == null ? "idle" : gr.role();
            for (int i = 0; i < gr.count(); i++) {
                n++;
                String place = null, profession = null;
                int window = 0;
                if (role.equals(Run.FARMER)) {
                    String farm = gr.farm() == null ? (fields.isEmpty() ? null : fields.get(0).id()) : gr.farm();
                    place = fieldIds.get(farm == null ? "1000" : farm);
                    if (place == null && !farms.isEmpty()) place = farms.get(0).id();
                    window = t.economy().farmWindow();
                    profession = Run.FARMER;
                } else if (role.equals(Run.SCHOLAR)) {
                    place = String.valueOf(2000 + desks.size());
                    desks.add(place);
                    window = t.economy().studyWindow();
                    profession = Run.SCHOLAR;
                } else if (!role.equals("idle")) {
                    throw new IllegalArgumentException("unknown role " + role + " (farmer, scholar or idle)");
                }
                int mask = place == null ? 0 : Timetables.mask(gr.start() == null ? 6 : gr.start(), gr.end() == null ? 14 : gr.end()) & window;
                String[] hours = new String[24];
                for (int h = 0; h < 24; h++) if (Timetables.covers(mask, h)) hours[h] = place;
                long experience = gr.experience() == null ? 0 : gr.experience();
                String label = (gr.name() != null ? gr.name() : role.substring(0, 1).toUpperCase() + role.substring(1)) + " " + n;
                people.add(new Scenario.Villager(id("villager:" + name + ":" + g + ":" + i).toString(), label, 1000 + n, place != null,
                        Arrays.asList(hours), mask, role.equals(Run.FARMER) ? Timetables.hours(mask) : 0,
                        role.equals(Run.SCHOLAR) ? Timetables.hours(mask) : 0, profession,
                        new Scenario.Appetite(0, 0, start, 0, 0, -1), new double[0], new double[0], -1, 0, 0,
                        role.equals(Run.FARMER) ? experience : 0, role.equals(Run.SCHOLAR) ? experience : 0, new Scenario.Work(0, 0, 0, -1),
                        housing == null ? 1 : housing, 1));
            }
        }

        Scenario.Settlement s = new Scenario.Settlement(settlement.toString(), name, Math.floorDiv(start - offset, 24000L),
                Math.floorDiv(start, 1000L), Math.floorDiv(start - offset, 1000L), 0, 0, portioning == null ? "fair" : portioning,
                foodOrder == null ? "cheapest" : foodOrder, portions == null ? Map.of() : portions, Map.of(), Map.of(), Map.of(), 0, 0,
                store(stock, t), wages == null ? Map.of() : wages, Map.of(), people, farms, desks);
        Scenario.Colony c = new Scenario.Colony(colony.toString(), Math.floorDiv(start - colonyOffset, 24000L), Map.of(), Map.of(), Map.of(),
                0, List.of(s));
        Scenario sc = new Scenario(Scenario.VERSION, name, start, start, true, t.randomTickSpeed(), t.economy(), t.rules(), t.mainCrops(),
                t.items(), t.crops(), List.of(c));
        if (overrides == null || overrides.isEmpty()) return sc;
        Object doc = Json.parse(Json.write(sc));
        overrides.forEach((path, value) -> Paths.set(doc, path, value));
        return (Scenario) Json.to(doc, Scenario.class);
    }

    /** Plots in a grid (fields apart from each other), crops by the mix, soil from the farmland around each. */
    private static List<Scenario.Plot> plots(Field fd, int index, Scenario t) {
        List<String> crops = new ArrayList<>(), order = new ArrayList<>();
        int total = 0;
        for (Map.Entry<String, Integer> e : fd.mix().entrySet()) {
            if (e.getValue() <= 0) continue;
            if (!t.crops().containsKey(e.getKey())) throw new IllegalArgumentException("no crop " + e.getKey() + " in the tables");
            order.add(e.getKey());
            total += e.getValue();
        }
        int size = fd.width() * fd.depth();
        if (fd.planting() != null && fd.planting().equals("rows")) {
            // each row of plots (along z) gets the crop furthest below its share so far
            Map<String, Integer> rows = new HashMap<>();
            for (int x = 0; x < fd.width(); x++) {
                String best = null;
                double gap = Double.NEGATIVE_INFINITY;
                for (String c : order) {
                    double g = (x + 1) * fd.mix().get(c) / (double) total - rows.getOrDefault(c, 0);
                    if (g > gap) {
                        gap = g;
                        best = c;
                    }
                }
                rows.merge(best, 1, Integer::sum);
                for (int z = 0; z < fd.depth(); z++) crops.add(best);
            }
        } else {
            // blocks: each crop's share of the plots, the remainder to the largest fractions, in mix order
            int[] count = new int[order.size()];
            double[] rest = new double[order.size()];
            int given = 0;
            for (int i = 0; i < order.size(); i++) {
                double exact = size * fd.mix().get(order.get(i)) / (double) total;
                count[i] = (int) Math.floor(exact);
                rest[i] = exact - count[i];
                given += count[i];
            }
            while (given < size && !order.isEmpty()) {
                int best = 0;
                for (int i = 1; i < order.size(); i++) if (rest[i] > rest[best]) best = i;
                count[best]++;
                rest[best] = -1;
                given++;
            }
            for (int i = 0; i < order.size(); i++) for (int k = 0; k < count[i]; k++) crops.add(order.get(i));
        }
        boolean wet = fd.wet() == null || fd.wet();
        List<Scenario.Plot> out = new ArrayList<>();
        int x0 = index * 64;
        for (int x = 0; x < fd.width(); x++) {
            for (int z = 0; z < fd.depth(); z++) {
                String crop = crops.isEmpty() ? "" : crops.get(x * fd.depth() + z);
                int max = crop.isEmpty() ? 0 : t.crops().get(crop).maxAge();
                int age = fd.age() == null || fd.age().equals("fresh") ? 0
                        : fd.age().equals("ripe") ? max : Math.floorMod(x * 31 + z * 17 + index * 7, max + 1);
                float soil = 1f;
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) {
                        boolean farmland = x + i >= 0 && x + i < fd.width() && z + j >= 0 && z + j < fd.depth();
                        float g = farmland ? (wet ? 3f : 1f) : 0f;
                        if (i != 0 || j != 0) g /= 4f;
                        soil += g;
                    }
                }
                out.add(new Scenario.Plot(x0 + x, 64, z, 0, crop, age, soil, true, true));
            }
        }
        return out;
    }

    /** The stockpiles: what's in store fills chests of its own; any room given is empty chests besides. */
    private Scenario.Store store(Map<String, Long> stock, Scenario t) {
        if (room == null) return new Scenario.Store(stock, null, null);
        Map<String, Long> spare = new LinkedHashMap<>();
        stock.forEach((item, count) -> {
            long cap = 27L * Math.min(64, stack(t, item));
            long chests = (count + cap - 1) / cap;
            spare.put(item, chests * cap - count);
        });
        List<Map<String, Long>> free = new ArrayList<>();
        for (int i = 0; i < room.chests(); i++) {
            Map<String, Long> cap = new LinkedHashMap<>();
            t.items().forEach((item, info) -> cap.put(item, 27L * Math.min(64, Math.max(1, info.stack()))));
            free.add(cap);
        }
        return new Scenario.Store(stock, spare, free);
    }

    private static int stack(Scenario t, String item) {
        Scenario.Item i = t.items().get(item);
        return i == null ? 64 : Math.max(1, i.stack());
    }

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }
}
