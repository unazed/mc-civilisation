package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.sim.Loyalty;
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
            double loyalty = Loyalty.score(Loyalty.foodFactor(v.meals()), homes.housing(v.id()), Economy.payFactor(level.getServer(), v),
                    Productivity.work(data, v));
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
        Trace.BirthCheck check = BirthModule.close(streak, Economy.servingsInStore(level, data, s), Economy.mealsPerDay(level, data, s),
                villagers.size(), eligible, rules, level.random::nextDouble, level.getGameTime(), s.id().toString(), se.day,
                Traces.probe());
        eco.setDirty();
        for (Trace.Check c : check.checks()) {
            if (c.due() < 0) continue;
            data.villager(UUID.fromString(c.villager())).ifPresent(v -> DebugLog.log(level.getServer(), "villager",
                    v.name() + " is expecting (projected " + Economy.fmt(c.projected()) + " d of food)"));
        }
    }

    /** Every pass: children whose time has come are born into their parent's settlement. */
    static void tick(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        for (VillagerRecord parent : List.copyOf(data.villagersOf(s))) {
            if (!parent.expecting() || now < parent.due()) continue;
            data.setDue(parent, -1);
            UUID id = UUID.randomUUID();
            Trace.Born born = BirthModule.born(parent.id().toString(), parent.foresight(), parent.optimism(), level.random::nextDouble,
                    ConcordConfig.births(), now, s.id().toString(), id.toString(), Traces.probe());
            VillagerRecord child = data.addVillager(s, id, Villagers.randomName(level), now, born.foresight(), born.optimism());
            data.setRestUntil(parent, born.parentRest());
            data.setRestUntil(child, born.childRest());
            data.setParent(child, parent, now);
            DebugLog.log(level.getServer(), "villager", child.name() + " was born to " + parent.name() + " in " + s.name());
            Villagers.tellOwner(level, data, s, Component.translatable("concord.villager.born", parent.name(), s.name(), child.name())
                    .withStyle(ChatFormatting.GREEN));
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
