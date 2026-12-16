package dev.concord.client;

import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.ClampViewPayload;
import dev.concord.network.StaffView.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A charcoal clamp (the approved mock-up): where it is (the top line, with a bar while it burns or
 * cools; open to the air, hover it to outline the gaps), its charge, the share of the burn watched
 * and the charcoal to expect, its colliers, and how it shares out its charcoal once Logistics is
 * researched. Refreshes every second.
 */
public class ClampScreen extends WorkedScreen {
    private static final int LINE = 12, LABEL = 70, EMBER = 0xFFE07A30;

    private ClampViewPayload view;
    private boolean outlined;
    private final Table<Worker> workers = staffTable();

    public ClampScreen(ClampViewPayload view) {
        super(Component.translatable("block.concord.clamp_stake"));
        this.view = view;
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(ClampViewPayload view) {
        this.view = view;
    }

    @Override
    protected String name() {
        return view.name();
    }

    @Override
    protected String settlement() {
        return view.settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.clamp.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.clamp";
    }

    @Override
    protected String refreshKey() {
        return "clamp";
    }

    @Override
    protected List<Tab> own() {
        return List.of(new Tab("burn", Component.translatable("concord.screen.clamp.tab.burn"),
                drawn(() -> LINE + 4 + (watched() ? 3 : 1) * LINE, this::burn)));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.body().staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.clamp.workers", view.body().staff().workers().size(), view.body().staff().wanted()),
                table(workers));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return view.sharing();
    }

    @Override
    protected String selfKey() {
        return "concord.screen.clamp.share.self";
    }

    private String state() {
        return view.body().state();
    }

    private boolean burning() {
        return state().equals("burning") || state().equals("cooling");
    }

    private boolean watched() {
        return burning() || state().startsWith("out");
    }

    /** The top line's words. */
    private Component headline() {
        ClampViewPayload.Burn b = view.body().burn();
        ClampViewPayload.Charge c = view.body().charge();
        String key = "concord.screen.clamp.state." + state();
        return switch (state()) {
            case "burning" -> Component.translatable(key, (int) Math.floor(b.days()) + 1, String.format(java.util.Locale.ROOT, "%.1f", b.length()));
            case "open", "out" -> Component.translatable(key, c.leaks().size());
            case "to_open" -> Component.translatable(key, c.charred());
            case "restacking" -> Component.translatable(key, c.cells() - c.missing(), c.cells());
            default -> Component.translatable(key);
        };
    }

    private int headColour() {
        return switch (state()) {
            case "open", "no_charge", "out" -> RED;
            case "burning", "cooling" -> EMBER;
            default -> WHITE;
        };
    }

    /** How far through the burn (or the cooling) it is, 0 to 1. */
    private double progress() {
        ClampViewPayload.Burn b = view.body().burn();
        if (state().equals("burning")) return b.length() <= 0 ? 0 : Math.min(1, b.days() / b.length());
        return b.cool() <= 0 ? 0 : Math.min(1, Math.max(0, b.days() - b.length()) / b.cool());
    }

    /** The state it's in (with how far through a burn), then its charge and, once lit, how it's been tended and what to expect. */
    private void burn(GuiGraphics g, Rect r) {
        int left = r.x(), headY = r.y();
        Component head = headline();
        g.drawString(font, head, left, headY + 2, headColour());
        if (burning()) {
            int bx = left + 190, bw = 90, by = headY + 3;
            double p = progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, state().equals("burning") ? EMBER : 0xFF808080);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, r.right() - font.width(pct), headY + 2, GREY);
        }
        boolean overHead = new Rect(left, headY, font.width(head), LINE).contains(mouseX(), mouseY());
        List<BlockPos> leaks = view.body().charge().leaks();
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(List.of(Component.translatable("concord.screen.clamp.tip.leaks").withColor(GREY)));
        } else {
            outlined = false;
        }
        ClampViewPayload.Charge c = view.body().charge();
        ClampViewPayload.Burn b = view.body().burn();
        int y = headY + LINE + 4;
        row(g, y, "concord.screen.clamp.charge", Component.translatable(c.leaks().isEmpty() ? "concord.screen.clamp.charge.sealed"
                : "concord.screen.clamp.charge.open", c.logs(), c.leaks().size()).getString());
        if (watched()) {
            row(g, y + LINE, "concord.screen.clamp.tended", Component.translatable("concord.screen.clamp.tended.value",
                    Math.round(b.tended() * 100)).getString());
            row(g, y + 2 * LINE, "concord.screen.clamp.expect", Component.translatable("concord.screen.clamp.expect.value", b.expect()).getString());
            if (new Rect(left, y + LINE, r.w(), LINE).contains(mouseX(), mouseY())) {
                tooltip(List.of(Component.translatable("concord.screen.clamp.tip.tended").withColor(GREY)));
            }
        }
    }

    private void row(GuiGraphics g, int y, String label, String value) {
        g.drawString(font, Component.translatable(label), left(), y + 2, GREY);
        g.drawString(font, value, left() + LABEL, y + 2, WHITE);
    }
}
