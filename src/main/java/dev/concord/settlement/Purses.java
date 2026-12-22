package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.EconomyData.VillagerEcon;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.StockpileViewPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Villagers' purses: the coins themselves, out of the treasury at payday (their settlement's own, never
 * another's) and back into it when they're spent or their owner dies. On the way back they lie in the
 * till until a stockpile has room, so none are ever lost.
 */
public final class Purses {
    private Purses() {
    }

    private static void add(List<ItemStack> to, ItemStack coins) {
        ItemStack left = coins.copy();
        for (ItemStack in : to) {
            if (left.isEmpty()) return;
            if (!ItemStack.isSameItemSameComponents(in, left)) continue;
            int n = Math.min(left.getCount(), in.getMaxStackSize() - in.getCount());
            in.grow(n);
            left.shrink(n);
        }
        while (!left.isEmpty()) to.add(left.split(left.getMaxStackSize()));
    }

    private static int count(List<ItemStack> coins) {
        int n = 0;
        for (ItemStack c : coins) n += c.getCount();
        return n;
    }

    public static int count(VillagerEcon v) {
        return count(v.purse);
    }

    /** The settlement's coins that aren't in its stockpiles but are still about: in its villagers' purses and hands, and in the till. */
    static void about(ServerLevel level, ConcordData data, Settlement s, java.util.Map<String, Long> into) {
        EconomyData eco = EconomyData.get(level.getServer());
        List<ItemStack> coins = new ArrayList<>(eco.settlement(s.id()).till);
        for (VillagerRecord v : data.villagersOf(s)) {
            coins.addAll(eco.villager(v.id()).purse);
            coins.addAll(Logistics.carried(level, v));
        }
        for (ItemStack c : coins) if (Mint.own(s, c)) into.merge(Economy.id(c), (long) c.getCount(), Long::sum);
    }

    /** How many of the settlement's own coins these stockpiles hold. */
    static long held(Settlement s, List<Stockpile> in) {
        long n = 0;
        for (Stockpile sp : in) for (StockpileViewPayload.Entry e : sp.view().entries()) if (Mint.own(s, e.item())) n += e.count();
        return n;
    }

    /** Pays a villager up to so many of the settlement's own coins out of these stockpiles: how many there were. */
    static int pay(ServerLevel level, Settlement s, List<Stockpile> from, VillagerRecord v, int coins) {
        EconomyData eco = EconomyData.get(level.getServer());
        VillagerEcon ve = eco.villager(v.id());
        int left = coins;
        for (Stockpile sp : from) {
            if (left <= 0) break;
            for (StockpileViewPayload.Entry e : sp.view().entries()) {
                if (left <= 0) break;
                if (!Mint.own(s, e.item())) continue;
                ItemStack got = sp.extract(e.item(), left);
                left -= got.getCount();
                add(ve.purse, got);
            }
        }
        if (left < coins) {
            Economy.recount(s);
            eco.setDirty();
        }
        return coins - left;
    }

    /** So many coins out of a purse and into the till. */
    static void spend(ServerLevel level, Settlement s, VillagerEcon v, int coins) {
        SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
        for (Iterator<ItemStack> it = v.purse.iterator(); it.hasNext() && coins > 0; ) {
            ItemStack in = it.next();
            ItemStack part = in.split(coins);
            coins -= part.getCount();
            add(se.till, part);
            if (in.isEmpty()) it.remove();
        }
        bank(level, s, se);
    }

    /** They're dead: what was in their purse and their larder is the settlement's again. */
    static void inherit(ServerLevel level, VillagerRecord v) {
        EconomyData eco = EconomyData.get(level.getServer());
        VillagerEcon ve = eco.villager(v.id());
        Settlement s = ConcordData.get(level.getServer()).settlement(v.settlementId()).orElse(null);
        if (s == null || ve.purse.isEmpty() && ve.larder.isEmpty()) return;
        SettlementEcon se = eco.settlement(s.id());
        for (ItemStack c : ve.purse) add(se.till, c);
        ve.larder.forEach((item, n) -> add(se.till, new ItemStack(Economy.item(item), n)));
        ve.purse.clear();
        ve.larder.clear();
        eco.setDirty();
    }

    /** Something else on its way back to the stockpiles (a bowl eaten from at home). */
    static void keep(SettlementEcon se, ItemStack stack) {
        add(se.till, stack);
    }

    /** What's in the till goes into the stockpiles, as far as there's room. */
    static void bank(ServerLevel level, Settlement s, SettlementEcon se) {
        if (se.till.isEmpty()) return;
        List<ItemStack> left = new ArrayList<>(se.till);
        for (Stockpile sp : Stockpile.of(level, ConcordData.get(level.getServer()), s)) {
            left.replaceAll(sp::insert);
            left.removeIf(ItemStack::isEmpty);
            if (left.isEmpty()) break;
        }
        if (count(left) < count(se.till)) Economy.recount(s);
        se.till.clear();
        se.till.addAll(left);
        EconomyData.get(level.getServer()).setDirty();
    }
}
