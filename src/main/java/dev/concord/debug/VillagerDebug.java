package dev.concord.debug;

import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.VillagerDebugActionPayload;
import dev.concord.network.VillagerDebugPayload;
import dev.concord.settlement.Homes;
import dev.concord.settlement.Jobs;
import dev.concord.settlement.Productivity;
import dev.concord.settlement.Research;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Villagers;
import dev.concord.sim.Loyalty;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The debug tool's villager editor: shift + right-click a villager. Operators only. */
public final class VillagerDebug {
    private static final long DAY = 24000;

    private VillagerDebug() {
    }

    public static void open(ServerPlayer player, UUID villager) {
        send(player, villager, true);
    }

    public static void act(ServerPlayer player, VillagerDebugActionPayload p) {
        if (!player.hasPermissions(2)) return;
        ConcordData data = ConcordData.get(player.server);
        Optional<VillagerRecord> found = data.villager(p.villager());
        if (found.isEmpty()) return;
        VillagerRecord v = found.get();
        double d = p.delta();
        switch (p.field()) {
            case "food" -> {
                double food = Math.max(0, Math.min(1.2, Loyalty.foodFactor(v.meals()) + d));
                double[] meals = new double[Math.max(1, v.meals().length == 0 ? ConcordConfig.MEAL_HISTORY.get() : v.meals().length)];
                Arrays.fill(meals, food);
                data.setVillagerMeals(v, meals);
            }
            case "fatigue" -> data.setFatigue(v, v.fatigue() + d, v.strainDays());
            case "strain" -> data.setFatigue(v, v.fatigue(), (int) Math.round(v.strainDays() + d));
            case "hours" -> data.setWorkToday(v, Math.round(v.workToday() + d * 1000));
            case "farmer" -> data.setWorked(v, dev.concord.sim.Professions.FARMER.work().id(), Math.round(v.worked(dev.concord.sim.Professions.FARMER.work().id()) + d * DAY));
            case "scholar" -> data.setWorked(v, dev.concord.sim.Professions.SCHOLAR.work().id(), Math.round(v.worked(dev.concord.sim.Professions.SCHOLAR.work().id()) + d * DAY));
            case "tenure" -> {
                ServerLevel level = player.serverLevel();
                long arrived = Math.min(level.getGameTime(), v.arrivedGameTime() - Math.round(d * DAY));
                data.setArrived(v, arrived);
            }
            case "timetable" -> data.setTimetable(v, p.value());
            case "pin" -> data.setPinned(v, !v.pinned() && v.workplace() != null);
            default -> {
            }
        }
        send(player, v.id(), false);
    }

    private static void send(ServerPlayer player, UUID id, boolean opening) {
        if (!player.hasPermissions(2)) return;
        ConcordData data = ConcordData.get(player.server);
        Optional<VillagerRecord> found = data.villager(id);
        if (found.isEmpty()) return;
        VillagerRecord v = found.get();
        Optional<Settlement> s = data.settlement(v.settlementId());
        Optional<Colony> c = s.flatMap(st -> data.colony(st.colonyId()));
        double food = Loyalty.foodFactor(v.meals());
        double housing = 0;
        long now = player.serverLevel().getGameTime();
        if (s.isPresent()) {
            ServerLevel level = Villagers.levelOf(player.server, s.get().dimension());
            if (level != null && level.isLoaded(s.get().townHall())) housing = Homes.compute(level, data, s.get()).housing(v.id());
        }
        double loyalty = Loyalty.score(food, housing, dev.concord.settlement.Economy.payFactor(player.server, v), Productivity.work(data, v),
                dev.concord.settlement.Water.factor(v));
        boolean keeping = c.map(Shifts::timekeeping).orElse(false);
        List<String> timetables = new ArrayList<>();
        if (keeping) c.get().timetables().forEach(t -> timetables.add(t.name()));
        PacketDistributor.sendToPlayer(player, new VillagerDebugPayload(
                new VillagerDebugPayload.Header(v.id(), v.name(), s.map(Settlement::name).orElse(""), loyalty, Productivity.multiplier(v), opening),
                new VillagerDebugPayload.Values(food, v.fatigue(), v.strainDays(), v.workToday() / 1000.0,
                        v.worked(dev.concord.sim.Professions.FARMER.work().id()) / (double) DAY, v.worked(dev.concord.sim.Professions.SCHOLAR.work().id()) / (double) DAY),
                new VillagerDebugPayload.Extra(Math.max(0, now - v.arrivedGameTime()) / (double) DAY, v.timetable(), timetables,
                        keeping, v.pinned(), v.workplace() != null)));
    }
}
