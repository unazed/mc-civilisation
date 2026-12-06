package dev.concord.client.admin;

import dev.concord.client.ClientState;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.BuildingView;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's structures and whether each works; clicking one outlines it in the world. */
public final class BuildingsPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final Table<BuildingView> table;

    public BuildingsPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        table = new Table<BuildingView>(b -> b.pos().asLong())
                .column(new Table.Column<BuildingView>(Component.translatable("concord.screen.admin.col.structure"), 0, BuildingsPage::kind)
                        .sort(Comparator.comparing(BuildingsPage::kind)))
                .column(new Table.Column<BuildingView>(Component.translatable("concord.screen.admin.col.position"), 100,
                        b -> b.pos().getX() + " " + b.pos().getY() + " " + b.pos().getZ()).colour(b -> GREY))
                .column(new Table.Column<BuildingView>(Component.translatable("concord.screen.admin.col.status"), 0, BuildingsPage::status)
                        .colour(b -> b.ok() ? GREEN : RED).sort(Comparator.comparing(BuildingView::ok)))
                .onSelect(b -> {
                    if (b != null) ClientState.highlight(List.of(b.pos()), !b.ok());
                });
    }

    private static String kind(BuildingView b) {
        return b.name().isEmpty() ? Component.translatable(b.block()).getString() : b.name();
    }

    /** "key|arg|..." as concord.building.key (with a _bad variant when there's an extra problem count). */
    private static String status(BuildingView b) {
        String[] p = b.status().split("\\|");
        Object[] args = Arrays.copyOfRange(p, 1, p.length);
        String key = "concord.building." + p[0] + (p[0].equals("house") && args.length > 2 || (p[0].equals("farm") || p[0].equals("lodge")) && args.length > 1 ? "_bad" : "");
        return Component.translatable(key, args).getString();
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD);
        table.setRows(s.buildings());
        table.render(g, ui, a.below(ROW + 6, 0));
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        return table.click(ui, a.below(ROW + 6, 0), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return table.scroll(a.below(ROW + 6, 0), x, y, amount);
    }
}
