package dev.concord.client;

import dev.concord.network.FarmViewPayload;
import dev.concord.network.FarmViewPayload.Crop;
import dev.concord.network.FarmViewPayload.Field;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A farm: its crop mix, its farmers (skill, patch, load against capacity, what they're doing),
 * then each field (connected plots) with its crops: how many are ripe and when the rest will be
 * (hover for the yield). Click a farmer or a field to outline it in the world (a field's
 * unreachable plots in red, if any). Scrolls; refreshes every second.
 */
public class FarmScreen extends Screen {
    private static final int WIDTH = 360, ROW = 11, CROPS_TOP = 30, CROP_ROW = 13;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060,
            GREEN = 0xFF80E080, YELLOW = 0xFFE0C060;

    /**
     * One drawn line: field it belongs to (-1 none), whether it's the field's (clickable) header, a
     * hover tooltip, extra columns (at x offsets, may be null), and plots to outline when clicked.
     */
    private record Line(Component text, int colour, int indent, int field, boolean header, List<Component> tip,
                        List<Col> cols, List<BlockPos> outline) {
        Line(Component text, int colour, int indent, int field, boolean header, List<Component> tip) {
            this(text, colour, indent, field, header, tip, null, null);
        }

        boolean clickable() {
            return header || outline != null;
        }
    }

    /** A column: text at x (right-aligned to x if right). */
    private record Col(Component text, int x, int colour, boolean right) {
    }

    private FarmViewPayload view;
    private final List<Line> lines = new ArrayList<>();
    private Button show;
    private int scroll;
    private int ticks;

    public FarmScreen(FarmViewPayload view) {
        super(Component.translatable("block.concord.farm"));
        this.view = view;
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(FarmViewPayload view) {
        boolean same = mixKey(view).equals(mixKey(this.view));
        this.view = view;
        if (!same) {
            rebuildWidgets(); // the crop buttons moved or changed
            return;
        }
        buildLines();
        scroll = Math.min(scroll, Math.max(0, lines.size() - visibleRows()));
        if (show != null) show.active = !unreachable().isEmpty();
    }

    private static String mixKey(FarmViewPayload v) {
        StringBuilder b = new StringBuilder();
        for (FarmViewPayload.CropRow c : v.crops()) b.append(c.id()).append('=').append(c.target()).append(';');
        return b.toString();
    }

    /** Where the scrolling part (workers and fields) starts: under the crop mix. */
    private int top() {
        return CROPS_TOP + CROP_ROW * (view.crops().size() + 1) + 8;
    }

    private int total() {
        return view.crops().stream().mapToInt(FarmViewPayload.CropRow::target).sum();
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("farm", view.pos());
    }

    @Override
    public void removed() {
        ClientState.closed("farm", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
    }

    private List<BlockPos> unreachable() {
        List<BlockPos> out = new ArrayList<>();
        for (Field f : view.fields()) out.addAll(f.unreachable());
        return out;
    }

    private void buildLines() {
        lines.clear();
        if (!view.problem().isEmpty()) {
            lines.add(new Line(Component.translatable(view.problem()), RED, 0, -1, false, null));
            lines.add(new Line(Component.empty(), WHITE, 0, -1, false, null));
        }
        workers();
        lines.add(new Line(Component.empty(), WHITE, 0, -1, false, null));
        if (view.fields().isEmpty()) {
            lines.add(new Line(Component.translatable("concord.screen.farm.no_fields"), GREY, 0, -1, false, null));
        }
        for (int i = 0; i < view.fields().size(); i++) {
            Field f = view.fields().get(i);
            Component head = Component.translatable("concord.screen.farm.field", i + 1, f.plots().size());
            if (f.empty() > 0) head = head.copy().append(" · ").append(Component.translatable("concord.screen.farm.empty", f.empty()));
            if (f.noSeeds()) head = head.copy().append(" · ").append(Component.translatable("concord.screen.farm.no_seeds").withColor(RED));
            if (!f.unreachable().isEmpty()) {
                head = head.copy().append(" · ").append(Component.translatable("concord.screen.farm.unreachable", f.unreachable().size()).withColor(RED));
            }
            if (!f.tenders().isEmpty()) head = head.copy().append(Component.literal(" · " + String.join(", ", f.tenders())).withColor(GREY));
            lines.add(new Line(head, GOLD, 0, i, true, null));
            for (Crop c : f.crops()) {
                Component eta = c.ticksToRipe() == 0 ? Component.translatable("concord.screen.farm.eta_ready")
                        : c.ticksToRipe() < 0 ? Component.translatable("concord.screen.farm.eta_dark")
                        : Component.translatable("concord.screen.farm.eta", minutes(c.ticksToRipe()));
                lines.add(new Line(Component.literal(c.name() + " ×" + c.plots() + " · ")
                        .append(Component.translatable("concord.screen.farm.ripe", c.ripe(), c.plots())).append(" · ").append(eta),
                        c.ticksToRipe() < 0 ? YELLOW : WHITE, 8, i, false,
                        List.of(Component.translatable("concord.screen.farm.yield", c.yield()))));
                if (!c.fits()) lines.add(new Line(Component.translatable("concord.screen.farm.no_room"), RED, 16, i, false, null));
            }
            lines.add(new Line(Component.empty(), WHITE, 0, -1, false, null));
        }
    }

    private static final int SKILL_X = 70, PATCH_X = 140, LOAD_X = 292, STATUS_X = 300;

    /** The workers table: who, how skilled, their patch, its load against what they can carry, and what they're doing. */
    private void workers() {
        FarmViewPayload.Staff staff = view.staff();
        double load = staff.load(), capacity = staff.capacity();
        Component loadText = Component.translatable("concord.screen.farm.load", Math.round(load), Math.round(capacity));
        lines.add(new Line(Component.translatable("concord.screen.farm.workers", staff.workers().size(), staff.wanted()), GOLD, 0, -1, false, null,
                List.of(new Col(loadText, WIDTH, load > capacity + 0.5 ? RED : GREY, true)), null));
        if (staff.workers().isEmpty()) {
            lines.add(new Line(Component.translatable("concord.screen.farm.no_workers"), YELLOW, 8, -1, false, null));
            return;
        }
        for (FarmViewPayload.Worker w : staff.workers()) {
            List<String> fields = new ArrayList<>();
            for (String f : w.patch().fields()) {
                fields.add(f.endsWith("*") ? Component.translatable("concord.screen.farm.part", f.substring(0, f.length() - 1)).getString() : f);
            }
            Component patch = fields.isEmpty() ? Component.translatable("concord.screen.farm.no_patch")
                    : Component.translatable(fields.size() == 1 ? "concord.screen.farm.patch_one" : "concord.screen.farm.patch_many", String.join(", ", fields));
            List<Component> tip = new ArrayList<>();
            tip.add(Component.translatable("concord.screen.farm.tip.plots", w.patch().plots().size()).withColor(GOLD));
            for (String c : w.patch().crops()) tip.add(Component.literal(c));
            tip.add(carryTip(w.carry()));
            lines.add(new Line(Component.literal(w.name()), WHITE, 8, -1, false, tip, List.of(
                    new Col(Component.translatable("concord.skill." + w.skill()), SKILL_X, GREY, false),
                    new Col(patch, PATCH_X, fields.isEmpty() ? YELLOW : WHITE, false),
                    new Col(Component.literal(Math.round(w.load()) + " / " + Math.round(w.capacity())), LOAD_X, GREY, true),
                    new Col(Component.translatable("concord.farmer." + w.status()), STATUS_X,
                            w.status().equals("waiting") || w.status().equals("tending") ? GREY : w.status().equals("off_duty") || w.status().equals("away") ? 0xFF707070 : GREEN, false)),
                    w.patch().plots().isEmpty() ? null : w.patch().plots()));
        }
    }

    /** "32 × 1.25 skill × 1.10 productivity = 44", leaving out parts that are 1. */
    private static Component carryTip(FarmViewPayload.Capacity c) {
        StringBuilder b = new StringBuilder(String.valueOf(Math.round(c.base())));
        part(b, c.skill(), "concord.screen.farm.tip.skill");
        part(b, c.dayShare(), "concord.screen.farm.tip.hours");
        part(b, c.productivity(), "concord.screen.farm.tip.productivity");
        b.append(" = ").append(Math.round(c.total()));
        return Component.literal(b.toString()).withColor(GREY);
    }

    private static void part(StringBuilder b, double v, String key) {
        if (Math.abs(v - 1) < 0.005) return;
        b.append(" × ").append(String.format(java.util.Locale.ROOT, "%.2f", v)).append(' ').append(Component.translatable(key).getString());
    }

    @Override
    protected void init() {
        buildLines();
        // The crop mix: -/+ per crop, in fixed rows above the scrolling part.
        int y = CROPS_TOP + CROP_ROW;
        for (FarmViewPayload.CropRow c : view.crops()) {
            Button less = Button.builder(Component.literal("-"), b -> mix(c.id(), -1)).bounds(left() + 110, y - 2, 12, 12).build();
            Button more = Button.builder(Component.literal("+"), b -> mix(c.id(), 1)).bounds(left() + 160, y - 2, 12, 12).build();
            less.active = c.target() > 0;
            more.active = total() < 100;
            addRenderableWidget(less);
            addRenderableWidget(more);
            y += CROP_ROW;
        }
        int by = height - 28;
        show = Button.builder(Component.translatable("concord.screen.farm.show_problems"), b -> {
            ClientState.highlight(unreachable(), true);
            onClose();
        }).bounds(width / 2 - 154, by, 150, 20).build();
        show.active = !unreachable().isEmpty();
        addRenderableWidget(show);
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 + 4, by, 150, 20).build());
    }

    private void mix(String crop, int step) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.FarmMixPayload(view.pos(), crop, step));
    }

    private static String minutes(int ticks) {
        double m = ticks / 1200.0;
        return m < 1 ? "<1 min" : Math.round(m) + " min";
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + WIDTH + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, WIDTH + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    private int visibleRows() {
        return Math.max(1, (bottom() - top()) / ROW);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int left = left();
        g.drawCenteredString(font, Component.translatable("concord.screen.farm.title", view.settlement()), width / 2, 12, GOLD);
        // Crop mix.
        int cy = CROPS_TOP;
        g.drawString(font, Component.translatable("concord.screen.farm.crops"), left, cy, GOLD);
        g.drawString(font, Component.translatable("concord.screen.farm.col.target"), left + 122, cy, GREY);
        g.drawString(font, Component.translatable("concord.screen.farm.col.now"), left + 200, cy, GREY);
        g.drawString(font, Component.translatable("concord.screen.farm.col.seeds"), left + 250, cy, GREY);
        cy += CROP_ROW;
        for (FarmViewPayload.CropRow c : view.crops()) {
            g.drawString(font, c.name(), left + 8, cy, c.target() > 0 ? WHITE : GREY);
            String t = c.target() + "%";
            g.drawString(font, t, left + 141 - font.width(t) / 2, cy, c.target() > 0 ? WHITE : GREY);
            boolean off = Math.abs(c.now() - c.target()) > 10;
            g.drawString(font, c.now() + "%", left + 200, cy, off ? YELLOW : GREY);
            g.drawString(font, String.valueOf(c.seeds()), left + 250, cy, c.seeds() == 0 && c.target() > 0 ? RED : GREY);
            cy += CROP_ROW;
        }
        g.fill(left, top() - 5, left + WIDTH, top() - 4, 0xFF3A3A3A);
        int hovered = rowAt(mouseX, mouseY);
        int y = top();
        for (int i = scroll; i < lines.size() && y + ROW <= bottom(); i++, y += ROW) {
            Line l = lines.get(i);
            if (l.clickable() && i == hovered) g.fill(left - 2, y - 2, left + WIDTH, y + ROW - 2, 0x30FFFFFF);
            g.drawString(font, l.text(), left + l.indent(), y, l.colour());
            if (l.cols() != null) {
                for (Col c : l.cols()) g.drawString(font, c.text(), left + c.x() - (c.right() ? font.width(c.text()) : 0), y, c.colour());
            }
        }
        if (lines.size() > visibleRows()) {
            int track = bottom() - top(), h = Math.max(10, track * visibleRows() / lines.size());
            int maxScroll = lines.size() - visibleRows();
            int ty = top() + (track - h) * scroll / Math.max(1, maxScroll);
            g.fill(left + WIDTH + 4, ty, left + WIDTH + 6, ty + h, 0xFF808080);
        }
        if (hovered >= 0) {
            Line l = lines.get(hovered);
            if (l.tip() != null && (l.cols() != null || mouseX < left + l.indent() + font.width(l.text()))) {
                g.renderComponentTooltip(font, l.tip(), mouseX, mouseY);
            }
        }
    }

    private int rowAt(double mouseX, double mouseY) {
        int left = left();
        if (mouseX < left || mouseX >= left + WIDTH || mouseY < top() - 1 || mouseY >= bottom()) return -1;
        int i = scroll + (int) ((mouseY - top() + 1) / ROW);
        return i < lines.size() ? i : -1;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, lines.size() - visibleRows());
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY) * 3));
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int i = rowAt(mouseX, mouseY);
        if (button != 0 || i < 0 || !lines.get(i).clickable()) return false;
        if (lines.get(i).outline() != null) { // a farmer's patch
            ClientState.highlight(lines.get(i).outline(), false);
            onClose();
            return true;
        }
        Field f = view.fields().get(lines.get(i).field());
        // Show it (its unreachable plots, if any), then step out of the way so it can be seen.
        ClientState.highlight(f.unreachable().isEmpty() ? f.plots() : f.unreachable(), !f.unreachable().isEmpty());
        onClose();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
