package dev.concord.settlement;

import dev.concord.ConcordRegistry;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.Settlement;
import dev.concord.item.Coin;
import dev.concord.network.AdminSnapshotPayload.CurrencyView;
import dev.concord.network.CoinDesignPayload;
import dev.concord.sim.Techs;
import dev.concord.sim.coin.CoinFace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

import java.util.Optional;

/**
 * A settlement's coin (economy.md, Currency): its design, which its coining benches strike, how many were struck
 * today, and its treasury (its own coins in its stockpiles). Nobody's paid in it yet.
 */
public final class Mint {
    public static final String COPPER = "concord:copper_coin";

    private Mint() {
    }

    /** Whether an item's a coin, of any metal: money, not one of the goods it's paid for. */
    public static boolean coin(String item) {
        return Economy.item(item) instanceof dev.concord.item.CoinItem;
    }

    private static Optional<Settlement> at(ServerLevel level, BlockPos pos) {
        return ConcordData.get(level.getServer()).claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(pos));
    }

    /** A coin as it's struck at a place: with the design of the settlement there, or plain outside any. */
    public static ItemStack stamp(ServerLevel level, BlockPos pos, ItemStack coin) {
        at(level, pos).ifPresent(s -> {
            SettlementEcon se = EconomyData.get(level.getServer()).settlement(s.id());
            String colony = ConcordData.get(level.getServer()).colony(s.colonyId()).map(c -> c.name()).orElse("");
            coin.set(ConcordRegistry.COIN.get(), new Coin(s.id(), se.coinName, se.coinFace, s.name(), colony));
        });
        return coin;
    }

    /** So many coins were struck at a place. */
    public static void struck(ServerLevel level, BlockPos pos, int n) {
        at(level, pos).ifPresent(s -> {
            EconomyData eco = EconomyData.get(level.getServer());
            eco.settlement(s.id()).struck += n;
            eco.setDirty();
        });
    }

    /** Whether a stack is a settlement's own coin. */
    static boolean own(Settlement s, ItemStack stack) {
        Coin c = stack.get(ConcordRegistry.COIN.get());
        return c != null && c.settlement().equals(s.id());
    }

    public static CurrencyView view(ServerLevel level, ConcordData data, Settlement s) {
        if (!data.colony(s.colonyId()).map(c -> c.research().isDone(Techs.COINAGE.id())).orElse(false)) return CurrencyView.NONE;
        EconomyData eco = EconomyData.get(level.getServer());
        SettlementEcon se = eco.settlement(s.id());
        return new CurrencyView(true, se.coinName, se.coinFace, Economy.labour(level, eco.colony(s.colonyId()), COPPER),
                Economy.treasury(level, data, s), se.struck);
    }

    /** The chief's design for the coins struck from now on. */
    public static void design(ServerPlayer player, CoinDesignPayload p) {
        ConcordData data = ConcordData.get(player.server);
        Settlement s = data.settlement(p.settlement()).orElse(null);
        if (s == null || !data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())
                && c.research().isDone(Techs.COINAGE.id())).orElse(false)) return;
        EconomyData eco = EconomyData.get(player.server);
        SettlementEcon se = eco.settlement(s.id());
        String name = net.minecraft.util.StringUtil.filterText(p.name()).strip();
        se.coinName = name.substring(0, Math.min(CoinFace.NAME, name.length()));
        se.coinFace = CoinFace.clean(p.face());
        eco.setDirty();
    }
}
