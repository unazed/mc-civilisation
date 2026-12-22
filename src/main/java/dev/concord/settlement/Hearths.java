package dev.concord.settlement;

import dev.concord.block.FireboxBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Housing;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeping a House's fire in, as an errand (Errands): while its air's under what counts as warm and a firebox in it runs
 * low, one of those living there, picked at random from whoever's free, fetches fuel from the stockpiles, stokes it and
 * brings out its ash. Only what a House may burn (Groups: the coals and charcoal), never wood kept to build with.
 */
public final class Hearths {
    /** A firebox is topped up from under so many pieces to so many; and choked this far, it's raked. */
    static final int LOW = 4, FULL = 12;
    private static final double CHOKED = 0.1;
    /** How long whoever's picked has to set off, and once they have, to be done, before someone else may be (ticks). */
    private static final int SET_OFF = 1200, AWAY = 6000;

    /** Who's seeing to a House's fire, and until when it's theirs. */
    private record Turn(UUID villager, long until) {
    }

    private static final Map<BlockPos, Turn> TURNS = new HashMap<>();

    private Hearths() {
    }

    public static void clear() {
        TURNS.clear();
    }

    static final Errands.Errand ERRAND = new Errands.Errand() {
        @Override
        String doing() {
            return "stoking";
        }

        @Override
        boolean wants(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
            Homes.House h = home(s, v);
            return h != null && low(level, h) != null && fuel(level, data, s, h, low(level, h)) != null && theirs(level, data, s, v, h);
        }

        /** The colder it is at home the harder: from 0.5 when it's all but warm to 1. */
        @Override
        double pull(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
            Homes.House h = home(s, v);
            if (h == null) return 0;
            return 0.5 + 0.5 * Math.max(0, Math.min(1, (Housing.WARM - h.living().celsius()) / (Housing.WARM - Housing.COLD)));
        }

        /** To the nearest stockpile that has what it burns. */
        @Override
        Errands.Trip trip(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at, long free) {
            Homes.House h = home(s, v);
            FireboxBlockEntity f = h == null ? null : low(level, h);
            Item fuel = f == null ? null : fuel(level, data, s, h, f);
            Access.Destination fire = f == null ? null : Stores.by(level, f.getBlockPos());
            if (fuel == null || fire == null) return null;
            for (BlockPos c : Logistics.sourcePlaces(level, data, s, h.controller(), Planting.id(fuel))) {
                Stockpile sp = Stockpile.open(level, c).orElse(null);
                if (sp == null || sp.view().entries().stream().noneMatch(e -> e.count() > 0 && e.item().is(fuel))) continue;
                Access.Destination to = Jobs.stockpileDestination(level, data, s, c);
                double there = Errands.ticks(level, this, at, to, free);
                if (there < 0 || Errands.ticks(level, this, to.spots().get(0), fire, free - (long) there - takes()) < 0) continue;
                TURNS.put(h.controller(), new Turn(v.id(), level.getGameTime() + AWAY));
                return new Errands.Trip(this, to, c);
            }
            return null;
        }

        @Override
        int takes() {
            return 40;
        }

        /** One goes from each House: there's no crowd of them to spread. */
        @Override
        int spread() {
            return 1;
        }

        @Override
        Errands.Trip done(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos place) {
            Homes.House h = home(s, v);
            if (h != null && level.getBlockEntity(place) instanceof FireboxBlockEntity f) {
                stoke(level, f.lead(), hands);
                TURNS.remove(h.controller());
                Errands.over(this, v);
                return null;
            }
            FireboxBlockEntity f = h == null ? null : low(level, h);
            Access.Destination fire = f == null ? null : Stores.by(level, f.getBlockPos());
            if (fire != null && fetch(level, data, s, h, f, hands, place)) return new Errands.Trip(this, fire, f.getBlockPos());
            Errands.later(level, this, v);
            return null;
        }
    };

    /** The House they live in as it was last found, or null: none, or a makeshift bed. */
    private static Homes.House home(Settlement s, VillagerRecord v) {
        Homes.Bed bed = Homes.homeOf(v.id());
        return bed == null || bed.house() == null ? null : Homes.house(s, bed.house());
    }

    /** A firebox in a House that wants fuel, its grate's lead; null while it's warm there or they've enough. */
    private static FireboxBlockEntity low(ServerLevel level, Homes.House h) {
        if (h.living().celsius() >= Housing.WARM) return null;
        for (BlockPos p : h.fireboxes()) {
            if (level.isLoaded(p) && level.getBlockEntity(p) instanceof FireboxBlockEntity f
                    && (f.wantsKindling() || f.lead().count(FireboxBlockEntity.FUEL) < LOW)) return f.lead();
        }
        return null;
    }

    /** What the settlement has that the firebox would take now: the first a House may burn, or null. */
    private static Item fuel(ServerLevel level, ConcordData data, Settlement s, Homes.House h, FireboxBlockEntity f) {
        Map<String, Long> stock = Economy.stock(level, data, s);
        ItemStack in = f.stack(FireboxBlockEntity.FUEL);
        boolean kindling = f.wantsKindling();
        for (String id : Fuels.allowed(level, data, h.controller())) {
            Item item = Planting.item(id);
            var spec = item == null || stock.getOrDefault(id, 0L) <= 0 ? null : Fuels.spec(item);
            if (spec != null && (kindling || in.isEmpty() ? spec.kindles() || !kindling && f.lit() : in.is(item))) return item;
        }
        return null;
    }

    /** Whether seeing to it falls to them: whoever it fell to, while they still can, else one picked now of those living there who are free. */
    private static boolean theirs(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Homes.House h) {
        long now = level.getGameTime();
        Turn t = TURNS.get(h.controller());
        if (t != null && now < t.until() && t.until() - now <= AWAY && data.villager(t.villager()).filter(o -> free(level, data, s, o, h)).isPresent()) {
            return t.villager().equals(v.id());
        }
        List<UUID> free = new ArrayList<>();
        for (VillagerRecord o : data.villagersOf(s)) if (free(level, data, s, o, h)) free.add(o.id());
        if (free.isEmpty()) return false;
        UUID pick = free.get(level.random.nextInt(free.size()));
        TURNS.put(h.controller(), new Turn(pick, now + SET_OFF));
        return pick.equals(v.id());
    }

    private static boolean free(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Homes.House h) {
        Homes.House own = home(s, v);
        return own != null && own.controller().equals(h.controller()) && !Errands.waiting(level, ERRAND, v) && !Stranded.is(v.id())
                && Shifts.workingAt(level, v) == null && !Sleep.wantsRest(level, data, v);
    }

    /** At a stockpile: fuel into their hands, as much as the firebox is short of and they've room for. */
    private static boolean fetch(ServerLevel level, ConcordData data, Settlement s, Homes.House h, FireboxBlockEntity f, Carrier hands, BlockPos stockpile) {
        Item item = fuel(level, data, s, h, f);
        Stockpile sp = Stockpile.open(level, stockpile).orElse(null);
        int want = item == null ? 0 : Math.min(hands.room(), f.wantsKindling() ? TarStills.KINDLING : FULL - f.count(FireboxBlockEntity.FUEL));
        if (sp == null || want <= 0) return false;
        ItemStack got = sp.extract(new ItemStack(item), want);
        if (got.isEmpty()) return false;
        Economy.drew(level.getServer(), s, got, got.getCount(), EconomyData.USE);
        hands.carry(List.of(got));
        return true;
    }

    /** At the fire: what they've brought goes on it, or under fuel that won't catch by itself, and its ash into their hands to be carried in. */
    private static void stoke(ServerLevel level, FireboxBlockEntity f, Carrier hands) {
        for (ItemStack held : hands.carried()) {
            if (Fuels.spec(held.getItem()) == null) continue;
            for (ItemStack part : hands.uncarry(held.getItem(), held.getCount())) {
                if (f.wantsKindling() && f.kindle(part)) continue;
                int in = f.put(FireboxBlockEntity.FUEL, part);
                if (in < part.getCount()) hands.carry(List.of(part.copyWithCount(part.getCount() - in)));
            }
        }
        if (f.choke() >= CHOKED) f.rake(f.grateAsh());
        ItemStack ash = f.take(FireboxBlockEntity.ASH, Math.min(hands.room(), f.count(FireboxBlockEntity.ASH)));
        if (!ash.isEmpty()) hands.carry(List.of(ash));
        dev.concord.heat.Flues.changed(level, f.getBlockPos());
    }
}
