package dev.concord.client.admin;

import dev.concord.ConcordRegistry;
import dev.concord.client.CoinDesignScreen;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.UiContext;
import dev.concord.item.Coin;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.CurrencyView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's coin (a tab of {@link EconomyPage}, once Coinage is researched): what one takes to make, how many are in the stockpiles and were struck today, and its design. */
public final class CurrencyPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;

    private record Row(String key, Cell label, String value) {
    }

    private final Table<Row> table = new Table<Row>(Row::key).form()
            .column(Table.Column.<Row>cells(Component.empty(), 130, Row::label))
            .column(new Table.Column<Row>(Component.empty(), 90, Row::value).right());

    public CurrencyPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
    }

    private CurrencyView view() {
        return settlement(data, id).map(s -> s.stats().currency()).orElse(CurrencyView.NONE);
    }

    private static Component text(String key) {
        return Component.translatable("concord.screen.admin.currency." + key);
    }

    @Override
    public void init(UiContext ui, Rect a) {
        ui.add(FlatButton.of(text("design"), b -> {
            Minecraft mc = Minecraft.getInstance();
            CurrencyView v = view();
            mc.setScreen(new CoinDesignScreen(mc.screen, id, v.name(), v.face()));
        }).bounds(a.x(), a.y() + 3 * Table.ROW + 8, 60, 16).build());
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        CurrencyView v = view();
        ItemStack coin = new ItemStack(ConcordRegistry.COPPER_COIN.get());
        coin.set(ConcordRegistry.COIN.get(), new Coin(id, v.name(), v.face()));
        table.setRows(List.of(
                new Row("coin", Cell.named(coin, coin.getHoverName(), WHITE, 0),
                        Component.translatable("concord.screen.admin.currency.made", String.format(Locale.ROOT, "%.2f", v.made())).getString()),
                new Row("treasury", Cell.text(text("treasury").getString(), GREY), String.format(Locale.ROOT, "%,d", v.treasury())),
                new Row("struck", Cell.text(text("struck").getString(), GREY), String.format(Locale.ROOT, "%,d", v.struck()))));
        table.render(g, ui, new Rect(a.x(), a.y(), Math.min(a.w(), 240), 3 * Table.ROW + 4));
    }
}
