package dev.concord.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The colony economy's state, saved beside ConcordData: each villager's hunger and pay, each
 * settlement's portions, wage baskets, demand and meal clock, and each colony's labour per unit.
 * Keyed by id; entries for villagers or settlements that are gone are pruned as they're seen.
 * Today's running figures (labour, value made) live here too but aren't saved.
 */
public final class EconomyData extends SavedData {
    private static final String FILE = "concord_economy";

    /** Demand kinds, as indexes into a demand array. */
    public static final int MEAL = 0, WAGE = 1, USE = 2;

    /** A wage basket line: an item (registry id) and how many a worker gets a day. */
    public record WageLine(String item, int count) {
    }

    /** What their last payday came to, in labour-hours: the going wage, meals' share and the basket's. */
    public record Payslip(double going, double meals, double basket) {
        public static final Payslip NONE = new Payslip(0, 0, 0);
    }

    public static final class VillagerEcon implements dev.concord.sim.econ.HungerState, dev.concord.sim.econ.ValueState,
            dev.concord.sim.econ.PayState {
        /** Meals of hunger owed (negative: still full), and hunger built since their last sitting. */
        public double hunger, accrued;
        /** Game time hunger was last brought up to date (-1: never), and their farm/study ticks then. */
        public long updated = -1, farmMark, studyMark;
        /** Game time of their last sitting (-1: none yet). */
        public long lastSitting = -1;
        /** Recent paydays, oldest first: pay against the going wage. */
        public double[] pay = new double[0];
        /** Value they make a day (labour-hours, rolling average); -1 until the first day closes. */
        public double valueMade = -1;
        public Payslip slip = Payslip.NONE;
        /** The coins their last payday put in their purse (-1: they've not had one). */
        public int paid = -1;
        /** Not saved: value made so far today (hours), and research points made today. */
        public double valueToday, pointsToday;
        /** Their purse: the coins themselves (settlement/Purses); and the day they last went shopping (day time / 24000; -1: never). */
        public final List<ItemStack> purse = new ArrayList<>();
        public long shopped = -1;
        /** Food they've bought and not yet eaten, by item id; and the household things they own, by kind: when each wears out (game time). */
        public final Map<String, Integer> larder = new java.util.TreeMap<>();
        public final Map<String, Long> owns = new java.util.TreeMap<>();
        /** Their last few sittings, oldest first: how good the food was (Fare.quality), and the kinds of it. */
        public double[] fare = new double[0];
        public final List<java.util.Set<String>> dishes = new ArrayList<>();

        /** Every kind of food they've had at those. */
        public java.util.Set<String> had() {
            java.util.Set<String> out = new java.util.HashSet<>();
            dishes.forEach(out::addAll);
            return out;
        }

        /** A sitting's food goes into them, keeping so many. */
        public void dined(double quality, java.util.Set<String> kinds, int keep) {
            fare = dev.concord.sim.Loyalty.remember(fare, quality, keep);
            dishes.add(java.util.Set.copyOf(kinds));
            while (dishes.size() > keep) dishes.remove(0);
        }

        /** Standard meals eaten since payday, the Town Hall's and their own; and the Hall's part of them the last day they ate. */
        public double hallMeals, ownMeals, given = 1;

        /** The part of what they eat that the Town Hall gives them. */
        public double given() {
            return hallMeals + ownMeals > 0 ? hallMeals / (hallMeals + ownMeals) : given;
        }

        @Override
        public double hunger() {
            return hunger;
        }

        @Override
        public void setHunger(double hunger) {
            this.hunger = hunger;
        }

        @Override
        public double accrued() {
            return accrued;
        }

        @Override
        public void setAccrued(double accrued) {
            this.accrued = accrued;
        }

        @Override
        public long updated() {
            return updated;
        }

        @Override
        public long farmMark() {
            return farmMark;
        }

        @Override
        public long studyMark() {
            return studyMark;
        }

        @Override
        public void mark(long updated, long farmMark, long studyMark) {
            this.updated = updated;
            this.farmMark = farmMark;
            this.studyMark = studyMark;
        }

        @Override
        public long lastSitting() {
            return lastSitting;
        }

        @Override
        public void setLastSitting(long time) {
            lastSitting = time;
        }

        @Override
        public double valueMade() {
            return valueMade;
        }

        @Override
        public void setValueMade(double v) {
            valueMade = v;
        }

        @Override
        public double valueToday() {
            return valueToday;
        }

        @Override
        public void setValueToday(double v) {
            valueToday = v;
        }

        @Override
        public double pointsToday() {
            return pointsToday;
        }

        @Override
        public void setPointsToday(double p) {
            pointsToday = p;
        }

        @Override
        public double[] pay() {
            return pay;
        }

        @Override
        public void setPay(double[] pay) {
            this.pay = pay;
        }

        @Override
        public void setSlip(double going, double meals, double basket) {
            slip = new Payslip(going, meals, basket);
        }
    }

    public static final class SettlementEcon {
        /** Granary portions: item id to items per serving. Unset foods use the standard (a meal's nutrition). */
        public final Map<String, Double> portions = new HashMap<>();
        /** The Town Hall serves no meals (the Granary's switch): people eat what they've bought. */
        public boolean hallShut;
        /** Wage baskets per profession ("farmer", "scholar"). */
        public final Map<String, List<WageLine>> wages = new HashMap<>();
        /** Daily demand per item (rolling average): meal, wage, use. */
        public final Map<String, double[]> demand = new HashMap<>();
        /** Market history: hourly for a week, daily for economy.history.days. */
        public final dev.concord.sim.History history = new dev.concord.sim.History(dev.concord.ConcordConfig.HISTORY_DAYS.get());
        /** Stock per item averaged over about the last day (updated hourly): what scarcity is judged on. */
        public final Map<String, Double> stockAvg = new HashMap<>();
        /** Not saved: drawn so far today, per item and kind. */
        public final Map<String, double[]> today = new HashMap<>();
        /** Servings left over from the last sitting (with their nutrition in Settlement.foodBalance); -1: not started. */
        public double carryServings = -1;
        /** The clock hour (day time / 1000) sittings were last checked at, and the game day closed last (-1: none). */
        public long hourIndex = Long.MIN_VALUE, day = -1;
        /** Not saved: labour-hours and standard meals of today's meal draws, for the value of a meal. */
        public double mealValue, mealMeals;
        /** Its coin: the name given it ("": by its metal), what's struck on it (sim/coin/CoinFace), and how many were struck today. */
        public String coinName = "", coinFace = dev.concord.sim.coin.CoinFace.BLANK;
        public long struck;
        /** Coins a day for each profession paid in coin (one not here is paid by its basket). */
        public final Map<String, Integer> coinWages = new HashMap<>();
        /** What a coin counts for in prices, in hours (0: what it took to make), and the part of what people shopped for that they lately got. */
        public double coinWorth, coinGot = 1;
        /** Its own coins on their way back into the treasury: what was taken at its markets, and the dead's (settlement/Purses). */
        public final List<ItemStack> till = new ArrayList<>();
        /** Births: day closes in a row with enough food, and the cover at the first of them (NaN: none). */
        public int birthStreak;
        public double birthFirst = Double.NaN;
        /** How long real walks here take against their planned length (learnt from villagers walking in the world). */
        public dev.concord.sim.econ.TravelModule.Walking walking = dev.concord.sim.econ.TravelModule.Walking.DEFAULT;
        /** Servings eaten each clock hour (day time / 1000) for the last two weeks, a ring; mealLast: its latest hour. */
        public final float[] meals = new float[MEAL_HOURS];
        public long mealLast = Long.MIN_VALUE;

        /** A sitting served so many servings in this hour. */
        public void meal(long hour, double servings) {
            if (mealLast == Long.MIN_VALUE || hour <= mealLast - MEAL_HOURS) {
                // First, or the clock went back past the ring (it was once kept on another clock): start again.
                java.util.Arrays.fill(meals, 0);
                mealLast = hour;
            }
            if (hour > mealLast) {
                for (long h = Math.max(mealLast + 1, hour - MEAL_HOURS + 1); h <= hour; h++) meals[(int) Math.floorMod(h, (long) MEAL_HOURS)] = 0;
                mealLast = hour;
            }
            meals[(int) Math.floorMod(hour, (long) MEAL_HOURS)] += (float) servings;
        }

        /** The ring oldest first, ending at mealLast. */
        public java.util.List<Float> mealsInOrder() {
            java.util.List<Float> out = new java.util.ArrayList<>(MEAL_HOURS);
            if (mealLast == Long.MIN_VALUE) return out;
            for (long h = mealLast - MEAL_HOURS + 1; h <= mealLast; h++) out.add(meals[(int) Math.floorMod(h, (long) MEAL_HOURS)]);
            return out;
        }
    }

    public static final int MEAL_HOURS = 336;

    public static final class ColonyEcon {
        /** Labour per item (rolling average a day): hours, units. Research points are "concord:research". */
        public final Map<String, double[]> labour = new HashMap<>();
        /** What was used to make each item (rolling average a day, beside its units in labour). */
        public final Map<String, Map<String, Double>> inputs = new HashMap<>();
        /** What's gone into pens that have given nothing since, by position. */
        public final Map<Long, dev.concord.sim.econ.ColonyLabour.Waiting> waiting = new HashMap<>();
        public long day = -1;
        /** Not saved: today's hours and units per item, and per farm its worker ticks and harvests. */
        public final Map<String, double[]> today = new HashMap<>();
        public final Map<Long, FarmDay> farms = new HashMap<>();
        /** Not saved: values worked out today (item id to hours per unit), cleared when the day closes. */
        public final Map<String, Double> cache = new HashMap<>();
    }

    /** One farm's day: worker ticks (and per villager, weighted by skill and productivity), harvest loads and outputs. */
    public static final class FarmDay implements dev.concord.sim.econ.FarmLog {
        public double ticks;
        public final Map<UUID, Double> weight = new HashMap<>();
        /** Per main item: the load of its harvests and units made. */
        public final Map<String, double[]> crops = new LinkedHashMap<>();
        public final Map<String, Map<String, Double>> inputs = new HashMap<>();
        public final Map<String, Double> used = new HashMap<>();
        public boolean keeps;

        @Override
        public Map<String, Map<String, Double>> inputs() {
            return inputs;
        }

        @Override
        public Map<String, Double> used() {
            return used;
        }

        @Override
        public boolean keeps() {
            return keeps;
        }

        @Override
        public double ticks() {
            return ticks;
        }

        @Override
        public Map<UUID, Double> weight() {
            return weight;
        }

        @Override
        public Map<String, double[]> crops() {
            return crops;
        }
    }

    private final Map<UUID, VillagerEcon> villagers = new HashMap<>();
    private final Map<UUID, SettlementEcon> settlements = new HashMap<>();
    private final Map<UUID, ColonyEcon> colonies = new HashMap<>();
    /** A crop's seed to the item it's grown for: the usual ones known up front, the rest learnt from harvests. */
    public final Map<String, String> mainCrops = new java.util.TreeMap<>(Map.of(
            "minecraft:wheat_seeds", "minecraft:wheat", "minecraft:beetroot_seeds", "minecraft:beetroot",
            "minecraft:carrot", "minecraft:carrot", "minecraft:potato", "minecraft:potato",
            "farmersdelight:cabbage_seeds", "farmersdelight:cabbage", "farmersdelight:tomato_seeds", "farmersdelight:tomato",
            "farmersdelight:rice", "farmersdelight:rice_panicle"));

    public static EconomyData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(EconomyData::new, EconomyData::load, null), FILE);
    }

    public VillagerEcon villager(UUID id) {
        return villagers.computeIfAbsent(id, k -> new VillagerEcon());
    }

    public SettlementEcon settlement(UUID id) {
        return settlements.computeIfAbsent(id, k -> new SettlementEcon());
    }

    public ColonyEcon colony(UUID id) {
        return colonies.computeIfAbsent(id, k -> new ColonyEcon());
    }

    /** Drops entries for villagers, settlements and colonies that no longer exist. */
    public void prune(ConcordData data) {
        boolean changed = villagers.keySet().removeIf(id -> data.villager(id).isEmpty());
        changed |= settlements.keySet().removeIf(id -> data.settlement(id).isEmpty());
        changed |= colonies.keySet().removeIf(id -> data.colony(id).isEmpty());
        if (changed) setDirty();
    }

    // ---- persistence ----

    private static ListTag stacks(List<ItemStack> items, HolderLookup.Provider registries) {
        ListTag l = new ListTag();
        for (ItemStack s : items) if (!s.isEmpty()) l.add(s.save(registries));
        return l;
    }

    private static void stacks(ListTag l, HolderLookup.Provider registries, List<ItemStack> into) {
        for (Tag t : l) ItemStack.parse(registries, t).ifPresent(into::add);
    }

    private static CompoundTag amounts(Map<String, Double> map) {
        CompoundTag t = new CompoundTag();
        map.forEach(t::putDouble);
        return t;
    }

    private static Map<String, Double> amounts(CompoundTag t) {
        Map<String, Double> out = new HashMap<>();
        for (String k : t.getAllKeys()) out.put(k, t.getDouble(k));
        return out;
    }

    private static CompoundTag doubles(Map<String, double[]> map) {
        CompoundTag t = new CompoundTag();
        map.forEach((k, v) -> {
            ListTag l = new ListTag();
            for (double d : v) {
                CompoundTag e = new CompoundTag();
                e.putDouble("v", d);
                l.add(e);
            }
            t.put(k, l);
        });
        return t;
    }

    private static void doubles(CompoundTag t, Map<String, double[]> into) {
        for (String k : t.getAllKeys()) {
            ListTag l = t.getList(k, Tag.TAG_COMPOUND);
            double[] v = new double[l.size()];
            for (int i = 0; i < v.length; i++) v[i] = l.getCompound(i).getDouble("v");
            into.put(k, v);
        }
    }

    /**
     * Saved as vanilla saves it, but for NeoForge's copy of the whole tag before it's handed to the
     * writing thread (for mods that put a tag they keep into it): this one's tag is made afresh each
     * time and nothing keeps any of it, and the copy was as dear as making it (spark, 2026-12-11: the
     * two were a fifth of the slow ticks' time, all in the autosave's tick).
     */
    @Override
    public void save(java.io.File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        CompoundTag whole = new CompoundTag();
        whole.put("data", save(new CompoundTag(), registries));
        net.minecraft.nbt.NbtUtils.addCurrentDataVersion(whole);
        net.neoforged.neoforge.common.IOUtilities.withIOWorker(() -> {
            try {
                net.neoforged.neoforge.common.IOUtilities.writeNbtCompressed(whole, file.toPath());
            } catch (java.io.IOException e) {
                org.slf4j.LoggerFactory.getLogger("concord").error("Could not save data {}", this, e);
            }
        });
        setDirty(false);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag vt = new CompoundTag();
        villagers.forEach((id, v) -> {
            CompoundTag t = new CompoundTag();
            t.putDouble("hunger", v.hunger);
            t.putDouble("accrued", v.accrued);
            t.putLong("updated", v.updated);
            t.putLong("farmMark", v.farmMark);
            t.putLong("studyMark", v.studyMark);
            t.putLong("lastSitting", v.lastSitting);
            CompoundTag p = new CompoundTag();
            p.put("pay", doublesList(v.pay));
            t.put("pay", p);
            t.putDouble("valueMade", v.valueMade);
            t.putDouble("going", v.slip.going());
            t.putDouble("meals", v.slip.meals());
            t.putDouble("basket", v.slip.basket());
            t.putInt("paid", v.paid);
            if (!v.purse.isEmpty()) t.put("purse", stacks(v.purse, registries));
            if (v.shopped >= 0) t.putLong("shopped", v.shopped);
            CompoundTag larder = new CompoundTag(), owns = new CompoundTag();
            v.larder.forEach(larder::putInt);
            v.owns.forEach(owns::putLong);
            t.put("larder", larder);
            t.put("owns", owns);
            if (v.fare.length > 0) {
                ListTag dishes = new ListTag();
                v.dishes.forEach(kinds -> dishes.add(net.minecraft.nbt.StringTag.valueOf(String.join(" ", kinds))));
                t.put("fare", doublesList(v.fare));
                t.put("dishes", dishes);
            }
            t.putDouble("hallMeals", v.hallMeals);
            t.putDouble("ownMeals", v.ownMeals);
            t.putDouble("given", v.given);
            vt.put(id.toString(), t);
        });
        tag.put("villagers", vt);
        CompoundTag st = new CompoundTag();
        settlements.forEach((id, s) -> {
            CompoundTag t = new CompoundTag();
            CompoundTag por = new CompoundTag();
            s.portions.forEach(por::putDouble);
            t.put("portions", por);
            CompoundTag w = new CompoundTag();
            s.wages.forEach((prof, lines) -> {
                ListTag l = new ListTag();
                for (WageLine line : lines) {
                    CompoundTag e = new CompoundTag();
                    e.putString("item", line.item());
                    e.putInt("count", line.count());
                    l.add(e);
                }
                w.put(prof, l);
            });
            t.put("wages", w);
            t.put("demand", doubles(s.demand));
            t.put("market", saveHistory(s.history));
            if (s.mealLast != Long.MIN_VALUE) {
                int[] bits = new int[MEAL_HOURS];
                for (int i = 0; i < MEAL_HOURS; i++) bits[i] = Float.floatToIntBits(s.meals[i]);
                t.putIntArray("meals", bits);
                t.putLong("mealLast", s.mealLast);
            }
            CompoundTag avg = new CompoundTag();
            s.stockAvg.forEach(avg::putDouble);
            t.put("stockAvg", avg);
            t.putDouble("carry", s.carryServings);
            t.putLong("hour", s.hourIndex);
            t.putLong("day", s.day);
            t.putDouble("walkMean", s.walking.mean());
            t.putDouble("walkSd", s.walking.sd());
            if (!s.coinName.isEmpty()) t.putString("coinName", s.coinName);
            if (!s.coinFace.equals(dev.concord.sim.coin.CoinFace.BLANK)) t.putString("coinFace", s.coinFace);
            if (s.struck > 0) t.putLong("struck", s.struck);
            if (!s.coinWages.isEmpty()) {
                CompoundTag cw = new CompoundTag();
                s.coinWages.forEach(cw::putInt);
                t.put("coinWages", cw);
            }
            if (s.coinWorth > 0) t.putDouble("coinWorth", s.coinWorth);
            t.putDouble("coinGot", s.coinGot);
            if (s.hallShut) t.putBoolean("hallShut", true);
            if (!s.till.isEmpty()) t.put("till", stacks(s.till, registries));
            if (s.birthStreak > 0) {
                t.putInt("birthStreak", s.birthStreak);
                t.putDouble("birthFirst", s.birthFirst);
            }
            st.put(id.toString(), t);
        });
        tag.put("settlements", st);
        CompoundTag ct = new CompoundTag();
        colonies.forEach((id, c) -> {
            CompoundTag t = new CompoundTag();
            t.put("labour", doubles(c.labour));
            CompoundTag in = new CompoundTag();
            c.inputs.forEach((item, used) -> in.put(item, amounts(used)));
            t.put("inputs", in);
            CompoundTag waiting = new CompoundTag();
            c.waiting.forEach((pos, w) -> {
                CompoundTag e = new CompoundTag();
                e.putDouble("ticks", w.ticks());
                e.put("used", amounts(w.used()));
                waiting.put(String.valueOf(pos), e);
            });
            t.put("waiting", waiting);
            t.putLong("day", c.day);
            ct.put(id.toString(), t);
        });
        tag.put("colonies", ct);
        CompoundTag mains = new CompoundTag();
        mainCrops.forEach(mains::putString);
        tag.put("mainCrops", mains);
        return tag;
    }

    private static int[] pack(float[] v) {
        int[] out = new int[v.length];
        for (int i = 0; i < v.length; i++) out[i] = Float.floatToRawIntBits(v[i]);
        return out;
    }

    private static float[] unpack(int[] v, int length) {
        float[] out = new float[length];
        java.util.Arrays.fill(out, Float.NaN);
        if (v.length != length) return out; // the ring changed size: start again
        for (int i = 0; i < length; i++) out[i] = Float.intBitsToFloat(v[i]);
        return out;
    }

    private static CompoundTag saveHistory(dev.concord.sim.History h) {
        CompoundTag t = new CompoundTag();
        t.putLong("lastHour", h.lastHour);
        t.putLong("lastDay", h.lastDay);
        t.putInt("days", h.days());
        CompoundTag items = new CompoundTag();
        h.tracks.forEach((item, tr) -> {
            CompoundTag e = new CompoundTag();
            e.putIntArray("h", pack(tr.hourly));
            e.putIntArray("d", pack(tr.daily));
            e.putLong("active", tr.lastActive);
            items.put(item, e);
        });
        t.put("items", items);
        return t;
    }

    private static void loadHistory(CompoundTag t, dev.concord.sim.History h) {
        if (!t.contains("items")) return;
        boolean sameDays = t.getInt("days") == h.days();
        h.lastHour = t.getLong("lastHour");
        h.lastDay = sameDays ? t.getLong("lastDay") : Long.MIN_VALUE;
        CompoundTag items = t.getCompound("items");
        for (String item : items.getAllKeys()) {
            CompoundTag e = items.getCompound(item);
            dev.concord.sim.History.Track tr = h.track(item, e.getLong("active"), Integer.MAX_VALUE);
            tr.hourly = unpack(e.getIntArray("h"), dev.concord.sim.History.HOURS * dev.concord.sim.History.STATS);
            tr.daily = unpack(sameDays ? e.getIntArray("d") : new int[0], h.days() * dev.concord.sim.History.STATS);
            tr.lastActive = e.getLong("active");
        }
    }

    private static ListTag doublesList(double[] v) {
        ListTag l = new ListTag();
        for (double d : v) {
            CompoundTag e = new CompoundTag();
            e.putDouble("v", d);
            l.add(e);
        }
        return l;
    }

    private static EconomyData load(CompoundTag tag, HolderLookup.Provider registries) {
        EconomyData d = new EconomyData();
        CompoundTag vt = tag.getCompound("villagers");
        for (String k : vt.getAllKeys()) {
            CompoundTag t = vt.getCompound(k);
            VillagerEcon v = new VillagerEcon();
            v.hunger = t.getDouble("hunger");
            v.accrued = t.getDouble("accrued");
            v.updated = t.getLong("updated");
            v.farmMark = t.getLong("farmMark");
            v.studyMark = t.getLong("studyMark");
            v.lastSitting = t.getLong("lastSitting");
            ListTag p = t.getCompound("pay").getList("pay", Tag.TAG_COMPOUND);
            v.pay = new double[p.size()];
            for (int i = 0; i < v.pay.length; i++) v.pay[i] = p.getCompound(i).getDouble("v");
            v.valueMade = t.contains("valueMade") ? t.getDouble("valueMade") : -1;
            v.slip = new Payslip(t.getDouble("going"), t.getDouble("meals"), t.getDouble("basket"));
            v.paid = t.contains("paid") ? t.getInt("paid") : -1;
            stacks(t.getList("purse", Tag.TAG_COMPOUND), registries, v.purse);
            v.shopped = t.contains("shopped") ? t.getLong("shopped") : -1;
            CompoundTag larder = t.getCompound("larder"), owns = t.getCompound("owns");
            for (String item : larder.getAllKeys()) v.larder.put(item, larder.getInt(item));
            for (String kind : owns.getAllKeys()) v.owns.put(kind, owns.getLong(kind));
            ListTag fare = t.getList("fare", Tag.TAG_COMPOUND), dishes = t.getList("dishes", Tag.TAG_STRING);
            v.fare = new double[fare.size()];
            for (int i = 0; i < v.fare.length; i++) v.fare[i] = fare.getCompound(i).getDouble("v");
            for (int i = 0; i < dishes.size(); i++) v.dishes.add(java.util.Set.of(dishes.getString(i).split(" ")));
            v.hallMeals = t.getDouble("hallMeals");
            v.ownMeals = t.getDouble("ownMeals");
            v.given = t.contains("given") ? t.getDouble("given") : 1;
            d.villagers.put(UUID.fromString(k), v);
        }
        CompoundTag st = tag.getCompound("settlements");
        for (String k : st.getAllKeys()) {
            CompoundTag t = st.getCompound(k);
            SettlementEcon s = new SettlementEcon();
            CompoundTag por = t.getCompound("portions");
            for (String item : por.getAllKeys()) s.portions.put(item, por.getDouble(item));
            CompoundTag w = t.getCompound("wages");
            for (String prof : w.getAllKeys()) {
                List<WageLine> lines = new ArrayList<>();
                for (Tag e : w.getList(prof, Tag.TAG_COMPOUND)) {
                    CompoundTag c = (CompoundTag) e;
                    lines.add(new WageLine(c.getString("item"), c.getInt("count")));
                }
                s.wages.put(prof, lines);
            }
            doubles(t.getCompound("demand"), s.demand);
            loadHistory(t.getCompound("market"), s.history);
            if (t.contains("mealLast")) {
                int[] bits = t.getIntArray("meals");
                for (int i = 0; i < Math.min(bits.length, MEAL_HOURS); i++) s.meals[i] = Float.intBitsToFloat(bits[i]);
                s.mealLast = t.getLong("mealLast");
            }
            CompoundTag avg = t.getCompound("stockAvg");
            for (String item : avg.getAllKeys()) s.stockAvg.put(item, avg.getDouble(item));
            s.carryServings = t.contains("carry") ? t.getDouble("carry") : -1;
            s.hourIndex = t.contains("hour") ? t.getLong("hour") : Long.MIN_VALUE;
            s.day = t.contains("day") ? t.getLong("day") : -1;
            if (t.contains("walkMean")) s.walking = new dev.concord.sim.econ.TravelModule.Walking(t.getDouble("walkMean"), t.getDouble("walkSd"));
            s.coinName = t.getString("coinName");
            s.coinFace = dev.concord.sim.coin.CoinFace.clean(t.getString("coinFace"));
            s.struck = t.getLong("struck");
            CompoundTag cw = t.getCompound("coinWages");
            for (String prof : cw.getAllKeys()) s.coinWages.put(prof, cw.getInt(prof));
            s.coinWorth = t.getDouble("coinWorth");
            s.coinGot = t.contains("coinGot") ? t.getDouble("coinGot") : 1;
            s.hallShut = t.getBoolean("hallShut");
            stacks(t.getList("till", Tag.TAG_COMPOUND), registries, s.till);
            s.birthStreak = t.getInt("birthStreak");
            s.birthFirst = t.contains("birthFirst") ? t.getDouble("birthFirst") : Double.NaN;
            d.settlements.put(UUID.fromString(k), s);
        }
        CompoundTag mains = tag.getCompound("mainCrops");
        for (String seed : mains.getAllKeys()) d.mainCrops.put(seed, mains.getString(seed));
        CompoundTag ct = tag.getCompound("colonies");
        for (String k : ct.getAllKeys()) {
            CompoundTag t = ct.getCompound(k);
            ColonyEcon c = new ColonyEcon();
            doubles(t.getCompound("labour"), c.labour);
            CompoundTag in = t.getCompound("inputs");
            for (String item : in.getAllKeys()) c.inputs.put(item, amounts(in.getCompound(item)));
            CompoundTag waiting = t.getCompound("waiting");
            for (String pos : waiting.getAllKeys()) {
                CompoundTag e = waiting.getCompound(pos);
                c.waiting.put(Long.parseLong(pos), new dev.concord.sim.econ.ColonyLabour.Waiting(e.getDouble("ticks"), amounts(e.getCompound("used"))));
            }
            c.day = t.contains("day") ? t.getLong("day") : -1;
            d.colonies.put(UUID.fromString(k), c);
        }
        return d;
    }
}
