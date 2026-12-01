package dev.concord.client.admin;

import dev.concord.client.ClientState;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.VillagerView;
import dev.concord.network.AdminSnapshotPayload.WorkplaceView;
import dev.concord.network.JobActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * A settlement's workplaces: workers against what each is allowed, priority (click for a menu) and
 * cap (click either side of the number). The selected workplace's workers are listed on the right.
 */
public final class JobsPage implements Page {
    private static final int DETAIL = 150;
    /** Table | details: drag to resize. */
    private final dev.concord.client.ui.Split split = new dev.concord.client.ui.Split("admin:jobs", dev.concord.client.ui.Split.Keep.RIGHT, DETAIL, 120, 100, 10);
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final Table<WorkplaceView> table;
    private final Links links = new Links();

    public JobsPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        table = new Table<WorkplaceView>(w -> w.pos().asLong())
                .empty(Component.translatable("concord.screen.admin.no_workplaces"))
                .column(new Table.Column<WorkplaceView>(Component.translatable("concord.screen.admin.col.workplace"), 0, Admin::workplace)
                        .sort(Comparator.comparing(Admin::workplace)))
                .column(new Table.Column<WorkplaceView>(Component.translatable("concord.screen.admin.col.workers"), 56,
                        w -> days(w.days()) + " / " + w.allowed())
                        .colour(w -> w.missing() > 0 ? RED : WHITE)
                        .sort(Comparator.comparingDouble(w -> w.days() - w.allowed())).right()
                        .tip(JobsPage::staffTip))
                .column(Table.Column.<WorkplaceView>cells(Component.translatable("concord.screen.admin.col.priority"), 60,
                                w -> Cell.dropdown(priority(w.priority()), w.priority() == 2 ? GOLD : w.priority() == 0 ? DIM : WHITE,
                                        List.of(Component.literal(priority(2)), Component.literal(priority(1)), Component.literal(priority(0))),
                                        2 - w.priority(), i -> send(w.pos(), "priority:" + (2 - i))))
                        .sort(Comparator.comparingInt(WorkplaceView::priority)))
                .column(Table.Column.<WorkplaceView>cells(Component.translatable("concord.screen.admin.col.cap"), 56,
                                w -> Cell.stepper(w.cap() < 0 ? "–" : String.valueOf(w.cap()), w.cap() < 0 ? GREY : WHITE,
                                        (dir, big) -> send(w.pos(), dir < 0 ? "cap-" : "cap+")))
                        .tip(w -> List.of(Component.translatable("concord.screen.admin.tip.cap", w.want()))).centre())
                .onSelect(w -> {
                    if (w != null) ClientState.highlight(List.of(w.pos()), false);
                });
    }

    private UiContext ui;

    private void send(BlockPos pos, String action) {
        PacketDistributor.sendToServer(new JobActionPayload(id, pos, JobActionPayload.NONE, action));
    }

    @Override
    public void focus(String focus) {
        table.select(Long.parseLong(focus));
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        this.ui = ui;
        links.clear();
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        var font = ui.font();
        g.drawString(font, name(s), a.x(), a.y(), GOLD);
        Rect body = a.below(ROW + 6, 0);
        Rect list = split.left(body).top(body.h() - ROW - 6);
        table.setRows(s.jobs());
        table.render(g, ui, list);
        split.render(g, body, ui.mouseX(), ui.mouseY());

        // Who's free and who's short, under the table.
        int fy = body.bottom() - ROW + 2;
        List<VillagerView> free = s.villagers().stream().filter(v -> v.body().job().isEmpty()).toList();
        Component line = Component.translatable("concord.screen.admin.unemployed_short", free.size(), s.shortBy());
        g.drawString(font, line, list.x() + 2, fy, free.isEmpty() && s.shortBy() == 0 ? GREY : AMBER);
        List<Component> tip = new ArrayList<>();
        for (VillagerView v : free) tip.add(Component.translatable("concord.screen.admin.tip.free", v.name()));
        for (WorkplaceView w : s.jobs()) {
            int missing = w.missing();
            if (missing > 0) tip.add(Component.translatable("concord.screen.admin.tip.missing", workplace(w), missing).withColor(RED));
        }
        ui.tooltipIf(new Rect(list.x(), fy - 1, font.width(line) + 2, 10), tip);

        Rect d = split.right(body);
        WorkplaceView w = table.selected();
        if (w == null) {
            if (!s.jobs().isEmpty()) Page.wrapped(g, font, Component.translatable("concord.screen.admin.pick_workplace"), d.x(), d.y() + 2, d.w(), GREY);
            return;
        }
        int y = d.y() + 2;
        g.drawString(font, workplace(w), d.x(), y, GOLD);
        y += ROW + 4;
        List<VillagerView> workers = s.villagers().stream()
                .filter(v -> !v.body().job().isEmpty() && v.body().workplace().equals(w.pos()))
                .sorted(Comparator.comparing((VillagerView v) -> !v.body().pinned())).toList();
        if (workers.isEmpty()) g.drawString(font, Component.translatable("concord.screen.admin.nobody"), d.x(), y, GREY);
        for (VillagerView v : workers) {
            int lw = links.draw(g, ui, Component.literal(v.name()), d.x(), y, LINK, page(id, "people"), v.id().toString());
            if (v.body().pinned()) g.drawString(font, Component.translatable("concord.screen.admin.pinned"), d.x() + lw + 6, y, DIM);
            y += ROW;
        }
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        this.ui = ui;
        if (links.click(ui, x, y)) return true;
        Rect body = a.below(ROW + 6, 0);
        if (button == 0 && split.press(body, x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        return table.click(ui, split.left(body).top(body.h() - ROW - 6), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        Rect body = a.below(ROW + 6, 0);
        return table.scroll(split.left(body).top(body.h() - ROW - 6), x, y, amount);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return split.drag(a.below(ROW + 6, 0), x);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        if (!split.release()) return false;
        ui.rebuild();
        return true;
    }

    /** Worker-days to one decimal ("7", "6.9"). */
    private static String days(double d) {
        double r = Math.round(d * 10) / 10.0;
        return r == Math.floor(r) ? String.valueOf((long) r) : String.format(java.util.Locale.ROOT, "%.1f", r);
    }

    /** Who works here and how much of a standard day each gives it. */
    private static List<Component> staffTip(WorkplaceView w) {
        List<Component> out = new ArrayList<>();
        for (int i = 0; i < w.workers().size(); i++) {
            double d = i < w.staffed().days().size() ? w.staffed().days().get(i) : 0;
            out.add(Component.translatable("concord.screen.admin.tip.staff", w.workers().get(i), days(d)));
        }
        return out.isEmpty() ? null : out;
    }
}
