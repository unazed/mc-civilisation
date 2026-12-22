package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.VillagerRecord;
import dev.concord.network.TimetableActionPayload;
import dev.concord.sim.Timetables;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Changes to a colony's timetables from the admin menu, a day of a week at a time. Edits that would make a day invalid are ignored. */
public final class Timetabling {
    /** Longest timetable name. */
    public static final int NAME_MAX = 24;

    private Timetabling() {
    }

    /** Whether a name can be used for a new or renamed timetable. */
    public static boolean nameOk(Colony c, String name) {
        return !name.isBlank() && !name.startsWith(Timetables.Week.JOBS) && name.length() <= NAME_MAX && c.timetable(name).isEmpty();
    }

    public static void act(ServerPlayer player, TimetableActionPayload p) {
        ConcordData data = ConcordData.get(player.server);
        Optional<Colony> found = data.colonyOf(player.getUUID());
        if (found.isEmpty() || !Shifts.timekeeping(found.get())) return;
        Colony c = found.get();
        String name = p.timetable();
        switch (p.action()) {
            case "new" -> {
                String n = p.value().strip();
                if (nameOk(c, n)) data.putTimetable(c, Timetables.Week.of(new Timetables.Timetable(n, List.of(), dev.concord.ConcordConfig.MEAL_HOUR.get())));
            }
            case "rename" -> c.timetable(name).ifPresent(t -> {
                String n = p.value().strip();
                if (!nameOk(c, n)) return;
                List<VillagerRecord> on = new ArrayList<>();
                for (var s : data.settlementsOf(c)) for (VillagerRecord v : data.villagersOf(s)) if (v.timetable().equals(name)) on.add(v);
                data.removeTimetable(c, name);
                data.putTimetable(c, t.named(n));
                for (VillagerRecord v : on) data.setTimetable(v, n);
            });
            case "delete" -> {
                if (!name.isEmpty()) data.removeTimetable(c, name);
            }
            case "reset" -> {
                if (name.isEmpty() || Timetables.Week.job(name) != null) data.removeTimetable(c, name);
            }
            case "assign" -> data.villager(p.villager())
                    .filter(v -> data.settlement(v.settlementId()).map(s -> s.colonyId().equals(c.id())).orElse(false))
                    .filter(v -> name.isEmpty() || c.timetable(name).isPresent())
                    .ifPresent(v -> data.setTimetable(v, name));
            case "copy" -> week(c, name).filter(w -> ok(p.day())).ifPresent(w -> {
                Timetables.Week next = w;
                for (char ch : p.value().toCharArray()) {
                    if (ch >= '0' && ch < '0' + Timetables.DAYS) next = next.with(ch - '0', w.day(p.day()));
                }
                if (!next.equals(w)) data.putTimetable(c, next);
            });
            default -> week(c, name).filter(w -> ok(p.day()))
                    .flatMap(w -> edit(w.day(p.day()), p.action(), p.index()).map(t -> w.with(p.day(), t)))
                    .ifPresent(w -> data.putTimetable(c, w));
        }
    }

    /** The week an edit is to: a named timetable, a job's (as it stands, its own or not), or with no name the colony's standard week. */
    private static Optional<Timetables.Week> week(Colony c, String name) {
        var job = Timetables.Week.job(name);
        if (job != null) return Optional.of(Shifts.jobWeek(c, job).named(name));
        return name.isEmpty() ? Optional.of(Shifts.standardOf(c)) : c.timetable(name);
    }

    private static boolean ok(int day) {
        return day >= 0 && day < Timetables.DAYS;
    }

    /** A day after a block edit, or empty if the edit isn't allowed. */
    static Optional<Timetables.Timetable> edit(Timetables.Timetable t, String action, int index) {
        List<Timetables.Block> blocks = new ArrayList<>(t.blocks());
        if (action.equals("add_block")) {
            Optional<Timetables.Block> free = freeSlot(blocks);
            if (free.isEmpty()) return Optional.empty();
            blocks.add(free.get());
            blocks.sort(java.util.Comparator.comparingInt(Timetables.Block::start));
            return Optional.of(t.with(List.copyOf(blocks)));
        }
        if (action.equals("meal+") || action.equals("meal-")) {
            return Optional.of(new Timetables.Timetable(t.name(), t.blocks(), Math.floorMod(t.meal() + (action.equals("meal+") ? 1 : -1), 24)));
        }
        if (index < 0 || index >= blocks.size()) return Optional.empty();
        Timetables.Block b = blocks.remove(index);
        if (action.equals("remove")) return Optional.of(t.with(List.copyOf(blocks)));
        Timetables.Block next = action.startsWith("kind:") && Timetables.KINDS.contains(action.substring(5))
                ? new Timetables.Block(action.substring(5), b.start(), b.end()) : switch (action) {
            case "kind" -> nextKind(blocks, b);
            case "start+" -> new Timetables.Block(b.kind(), (b.start() + 1) % 24, b.end());
            case "start-" -> new Timetables.Block(b.kind(), (b.start() + 23) % 24, b.end());
            case "end+" -> new Timetables.Block(b.kind(), b.start(), b.end() % 24 + 1);
            case "end-" -> new Timetables.Block(b.kind(), b.start(), b.end() == 1 ? 24 : b.end() - 1);
            default -> null;
        };
        if (next == null || Timetables.problem(blocks, next) != null) return Optional.empty();
        blocks.add(index, next);
        return Optional.of(t.with(List.copyOf(blocks)));
    }

    /** The next kind that fits. */
    private static Timetables.Block nextKind(List<Timetables.Block> others, Timetables.Block b) {
        int i = Timetables.KINDS.indexOf(b.kind());
        for (int step = 1; step < Timetables.KINDS.size(); step++) {
            Timetables.Block c = new Timetables.Block(Timetables.KINDS.get((i + step) % Timetables.KINDS.size()), b.start(), b.end());
            if (Timetables.problem(others, c) == null) return c;
        }
        return null;
    }

    /** A new two-hour block of the first profession (farming) in the first free hours from 06:00, or a one-hour one if that's all there is. */
    static Optional<Timetables.Block> freeSlot(List<Timetables.Block> blocks) {
        for (int len = 2; len >= 1; len--) {
            for (int k = 0; k < 24; k++) {
                int start = (6 + k) % 24;
                int end = (start + len) % 24 == 0 ? 24 : (start + len) % 24;
                Timetables.Block b = new Timetables.Block(dev.concord.sim.Professions.ALL.get(0).block(), start, end);
                if (Timetables.problem(blocks, b) == null) return Optional.of(b);
            }
        }
        return Optional.empty();
    }
}
