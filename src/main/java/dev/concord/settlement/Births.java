package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.sim.econ.BirthModule;
import dev.concord.sim.econ.Trace;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Births in the game: BirthModule over a settlement's records, its checks at day close and its births on the pass. */
public final class Births {
    private Births() {
    }

    /** A settlement's day close, after payday: the streak rolls on and, with enough food for long enough, villagers check. */
    static void close(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, EconomyData.SettlementEcon se) {
        BirthModule.Rules rules = ConcordConfig.births();
        List<VillagerRecord> villagers = data.villagersOf(s);
        Homes.Result homes = Homes.compute(level, data, s);
        List<BirthModule.Adult> eligible = new ArrayList<>();
        for (VillagerRecord v : villagers) {
            if (v.expecting()) continue;
            double loyalty = Productivity.loyalty(level.getServer(), data, v, homes.housing(v.id())).score();
            eligible.add(new Adult(data, v, loyalty));
        }
        BirthModule.Streak streak = new BirthModule.Streak() {
            public int days() {
                return se.birthStreak;
            }

            public double first() {
                return se.birthFirst;
            }

            public void set(int days, double first) {
                se.birthStreak = days;
                se.birthFirst = first;
            }
        };
        Trace.BirthCheck check = BirthModule.close(streak, Economy.servingsHeld(level, data, s), Economy.mealsPerDay(level, data, s),
                villagers.size(), eligible, rules, level.random::nextDouble, level.getGameTime(), s.id().toString(), se.day,
                Traces.probe());
        eco.setDirty();
        for (Trace.Check c : check.checks()) {
            if (c.due() < 0) continue;
            data.villager(UUID.fromString(c.villager())).ifPresent(v -> DebugLog.log(level.getServer(), "villager",
                    v.name() + " is expecting (projected " + Economy.fmt(c.projected()) + " d of food)"));
        }
    }

    /** Every pass: children whose time has come are born into their parent's settlement, and the old die. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        age(level, data, s);
        long now = level.getGameTime();
        for (VillagerRecord parent : List.copyOf(data.villagersOf(s))) {
            if (!parent.expecting() || now < parent.due()) continue;
            data.setDue(parent, -1);
            UUID id = UUID.randomUUID();
            Trace.Born born = BirthModule.born(parent.id().toString(), parent.foresight(), parent.optimism(), level.random::nextDouble,
                    ConcordConfig.births(), now, s.id().toString(), id.toString(), Traces.probe());
            VillagerRecord other = otherParent(level, data, s, parent, now);
            // The child takes one parent's surname, either at random.
            String surname = Villagers.surname(other != null && level.random.nextBoolean() ? other.name() : parent.name());
            VillagerRecord child = data.addVillager(s, id, Villagers.childName(level, surname), now, born.foresight(), born.optimism());
            data.setRestUntil(parent, born.parentRest());
            data.setRestUntil(child, born.childRest());
            data.setParent(child, parent, now);
            data.setOtherParent(child, other);
            data.log(s, "born", child.name(), parent.name(), s.name());
            DebugLog.log(level.getServer(), "villager", child.name() + " was born to " + parent.name()
                    + (other == null ? "" : " and " + other.name()) + " in " + s.name());
            Villagers.tellOwner(level, data, s, (other == null
                    ? Component.translatable("concord.villager.born", parent.name(), s.name(), child.name())
                    : Component.translatable("concord.villager.born_two", parent.name(), other.name(), s.name(), child.name()))
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    /**
     * The other parent of a child about to be born: an adult of the settlement at random, not the
     * parent, not still coming of age, and not the parent's own parent or child. Null if there's none.
     */
    private static VillagerRecord otherParent(ServerLevel level, ConcordData data, Settlement s, VillagerRecord parent, long now) {
        List<VillagerRecord> free = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.id().equals(parent.id()) || maturing(v, now)) continue;
            if (v.id().equals(parent.parent()) || v.id().equals(parent.otherParent())) continue;
            if (parent.id().equals(v.parent()) || parent.id().equals(v.otherParent())) continue;
            free.add(v);
        }
        return free.isEmpty() ? null : free.get(level.random.nextInt(free.size()));
    }

    // ---- old age ----

    /** Days in ticks. */
    private static long days(double d) {
        return Math.round(d * BirthModule.DAY);
    }

    /**
     * Every pass: villagers without an age get one (a lifespan around the configured days; the
     * colony-born are as old as they've been here, the rest some age between coming of age and
     * half a lifespan; a one-word name from before surnames gains one), and those past their
     * lifespan die of old age.
     */
    static void age(ServerLevel level, ConcordData data, Settlement s) {
        double mean = ConcordConfig.LIFESPAN_DAYS.get();
        long now = level.getGameTime();
        for (VillagerRecord v : List.copyOf(data.villagersOf(s))) {
            if (!v.aged()) {
                double spread = ConcordConfig.LIFESPAN_SPREAD.get();
                long life = days(Math.max(1, mean <= 0 ? 1 : mean + spread * (2 * level.random.nextDouble() - 1)));
                long birthday;
                if (v.bornAt() >= 0) {
                    birthday = v.bornAt();
                } else {
                    long from = days(ConcordConfig.BIRTHS_MATURITY.get()), to = Math.max(from, life / 2);
                    birthday = v.arrivedGameTime() - (from + (long) (level.random.nextDouble() * (to - from)));
                }
                data.setAge(v, birthday, life);
                if (Villagers.surname(v.name()).isEmpty()) data.renameVillager(v, v.name() + " " + Villagers.surnameFor(v.id()));
            }
            if (mean > 0 && !data.deathsOff() && now - v.birthday() >= v.lifespan()) Villagers.oldAge(level, data, s, v);
        }
    }

    /** Deaths are back on: whoever outlived their lifespan meanwhile gets a few days more, each their own, so they don't all go at once. */
    public static void reprieve(net.minecraft.server.MinecraftServer server, ConcordData data) {
        long now = server.overworld().getGameTime();
        double spread = Math.max(1, ConcordConfig.LIFESPAN_SPREAD.get());
        for (Settlement s : data.allSettlements()) for (VillagerRecord v : data.villagersOf(s)) {
            if (!v.aged() || now - v.birthday() < v.lifespan()) continue;
            data.setAge(v, v.birthday(), now - v.birthday() + days(1 + 2 * spread * server.overworld().random.nextDouble()));
        }
    }

    /** What the admin menu shows of a settlement's births. */
    public static dev.concord.network.AdminSnapshotPayload.BirthsView view(net.minecraft.server.MinecraftServer server, Settlement s) {
        BirthModule.Rules r = ConcordConfig.births();
        if (!r.enabled()) return dev.concord.network.AdminSnapshotPayload.BirthsView.OFF;
        return new dev.concord.network.AdminSnapshotPayload.BirthsView(true, EconomyData.get(server).settlement(s.id()).birthStreak,
                r.coverDays(), r.streakDays());
    }

    /** Ticks until a villager can check for a birth (newborns coming of age, parents resting; -1: not resting). */
    public static long restIn(VillagerRecord v, long now) {
        return v.restUntil() > now ? v.restUntil() - now : -1;
    }

    /** Whether a villager is resting because they're still coming of age (not after a birth of their own). */
    public static boolean maturing(VillagerRecord v, long now) {
        return v.bornAt() >= 0 && v.restUntil() > now
                && v.restUntil() <= v.bornAt() + Math.round(ConcordConfig.BIRTHS_MATURITY.get() * BirthModule.DAY);
    }

    /** Ticks until a villager's child is due (-1: not expecting). */
    public static long dueIn(VillagerRecord v, long now) {
        return v.expecting() ? Math.max(0, v.due() - now) : -1;
    }

    private record Adult(ConcordData data, VillagerRecord v, double loyalty) implements BirthModule.Adult {
        public String id() {
            return v.id().toString();
        }

        public double foresight() {
            return v.foresight();
        }

        public double optimism() {
            return v.optimism();
        }

        public long restUntil() {
            return v.restUntil();
        }

        public void expect(long due) {
            data.setDue(v, due);
        }
    }
}
