package dev.concord.client.admin;

import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Tabs;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's economy, in tabs: its coin (once Coinage is researched), its wages, and its goods' prices over time. */
public final class EconomyPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final Page currency, wages, prices;
    /** The strip without a coin and with one: kept apart, so neither remembers the other's place. */
    private final Tabs before = new Tabs("admin:economy", List.of(label("wages"), label("prices"))),
            after = new Tabs("admin:economy:coin", List.of(label("currency"), label("wages"), label("prices")));

    public EconomyPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        currency = new CurrencyPage(data, id);
        wages = new WagesPage(data, id);
        prices = new PricesPage(data, id);
    }

    private static Component label(String tab) {
        return Component.translatable("concord.screen.admin.economy." + tab);
    }

    private boolean coined() {
        return settlement(data, id).map(s -> s.stats().currency().on()).orElse(false);
    }

    private Tabs tabs() {
        return coined() ? after : before;
    }

    private Page open() {
        return (coined() ? List.of(currency, wages, prices) : List.of(wages, prices)).get(tabs().open());
    }

    @Override
    public void init(UiContext ui, Rect a) {
        open().init(ui, inner(a));
    }

    @Override
    public String widgetKey() {
        return coined() + ":" + tabs().open() + ":" + open().widgetKey();
    }

    private static Rect strip(Rect a) {
        return a.below(ROW + 6, 0);
    }

    private static Rect inner(Rect a) {
        return strip(a).below(Tabs.HEIGHT, 4);
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        settlement(data, id).ifPresent(s -> g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD));
        tabs().render(g, ui, strip(a));
        open().render(g, ui, inner(a));
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (tabs().click(ui, strip(a), x, y)) {
            ui.rebuild();
            return true;
        }
        return open().click(ui, inner(a), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return open().scroll(ui, inner(a), x, y, amount);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return open().drag(ui, inner(a), x, y);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        return open().release(ui, inner(a));
    }
}
