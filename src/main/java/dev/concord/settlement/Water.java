package dev.concord.settlement;

import dev.concord.block.TankBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.RoomScanner;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Thirst;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drinking water (sim/Thirst): a settlement's villagers drink at their sittings from the fresh
 * water in the tanks at its Town Hall, standing in the Hall's working space or lining it. Fill them
 * by pipe (a well, a pump) or however else a tank is filled. Nothing is saved here: the water is
 * the tanks', and how well each villager was watered is on their record.
 */
public final class Water {
    private Water() {
    }

    /** How long the Hall's tanks are trusted for (ticks): finding them scans the Hall's room. */
    private static final long FRESH = 200;

    private record Tanks(List<BlockPos> at, long when) {
    }

    private static final Map<UUID, Tanks> TANKS = new HashMap<>();

    /** The tanks at a settlement's Town Hall: in its working space or against it. Empty if the Hall's room is broken. */
    public static List<BlockPos> tanks(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        Tanks t = TANKS.get(s.id());
        if (t != null && now - t.when < FRESH && now >= t.when) return t.at;
        Set<BlockPos> found = new LinkedHashSet<>();
        if (level.isLoaded(s.townHall())) {
            for (long c : Accessories.hallWorking(level, data, s)) {
                BlockPos p = new BlockPos(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof TankBlockEntity) found.add(p);
                for (Direction d : Direction.values()) {
                    BlockPos q = p.relative(d);
                    if (level.isLoaded(q) && level.getBlockEntity(q) instanceof TankBlockEntity) found.add(q);
                }
            }
        }
        List<BlockPos> at = List.copyOf(found);
        TANKS.put(s.id(), new Tanks(at, now));
        return at;
    }

    /** Fresh water on hand at the Hall (litres). */
    public static double onHand(ServerLevel level, ConcordData data, Settlement s) {
        return dev.concord.liquid.LiquidStores.freshIn(level, tanks(level, data, s), Thirst.FRESH);
    }

    /**
     * The villagers at a sitting drink: each wants what they've built up since they last drank, the
     * Hall's water is shared between them, and each remembers how well it met their want.
     */
    public static void drink(ServerLevel level, ConcordData data, Settlement s, List<VillagerRecord> due, int history) {
        if (due.isEmpty()) return;
        long now = level.getGameTime();
        double[] wants = new double[due.size()];
        double total = 0;
        for (int i = 0; i < wants.length; i++) {
            wants[i] = Thirst.wanted(now, due.get(i).drank());
            total += wants[i];
        }
        List<BlockPos> tanks = total <= 0 ? List.of() : tanks(level, data, s); // nobody thirsty: the Hall isn't looked over for tanks
        double got = total <= 0 || tanks.isEmpty() ? 0 : dev.concord.liquid.LiquidStores.drawFresh(level, tanks, Thirst.FRESH, total).kg();
        double[] each = Thirst.pour(wants, got);
        for (int i = 0; i < wants.length; i++) {
            VillagerRecord v = due.get(i);
            data.setVillagerWater(v, Loyalty.remember(v.water(), Thirst.met(each[i], wants[i]), history), now);
        }
    }

    /** A villager's water part of loyalty. */
    public static double factor(VillagerRecord v) {
        return Thirst.factor(v.water());
    }

    /** The cells of the tanks counted, for anything that wants to show them. */
    public static List<BlockPos> known(Settlement s) {
        Tanks t = TANKS.get(s.id());
        return t == null ? List.of() : new ArrayList<>(t.at);
    }
}
