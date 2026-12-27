package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.block.QuernBlockEntity;
import dev.concord.menu.MachineMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * A Quern's or an Oven's screen, laid out like a furnace's: what goes in on the left, an arrow
 * that fills as it's worked, what comes out on the right; an oven's fuel under its flour with a
 * flame between. A locked one shows just that, to look at; a machine on its own has the
 * player's inventory below.
 */
public class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    private static final int LABEL = 0x404040;
    private static final int EMPTY = 0xFF8B8B8B, DONE = 0xFFFFFFFF, FIRE = 0xFFE8742A, GLOW = 0xFFF7D23C;
    private static final int ARROW_X = 81, ARROW_W = 22, FLAME_X = 57, FLAME_H = 14;
    private final int arrowY, flameY, flameX;
    /** The flame's shape, as rows of x, y, width, height. */
    private static final int[][] FLAME = {{6, 0, 2, 2}, {6, 2, 4, 1}, {4, 3, 6, 2}, {4, 5, 8, 1}, {2, 6, 10, 5}, {4, 11, 6, 3}};

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = MachineMenu.width(menu.kind());
        int middle = MachineMenu.middle(menu.kind()), inv = MachineMenu.invY(menu.kind());
        arrowY = middle;
        // An oven's flame sits under its flour; a firebox's between its fuel and ash.
        flameX = menu.kind() == MachineMenu.Kind.FIREBOX ? 18 : FLAME_X;
        flameY = menu.kind() == MachineMenu.Kind.FIREBOX ? middle : middle + 20;
        imageHeight = menu.locked() ? MachineMenu.bottom(menu.kind()) + 8 : inv + 82;
        inventoryLabelY = inv - 11;
        inventoryLabelX = (imageWidth - 176) / 2 + 8;
    }

    private final dev.concord.client.ui.Chart chart = new dev.concord.client.ui.Chart(0.25, 3);
    private java.util.List<Component> tip;
    private int mx, my, ticks;

    private boolean charted() {
        return menu.kind() == MachineMenu.Kind.FIREBOX;
    }

    /** The firebox's chart, in screen coordinates. */
    private dev.concord.client.ui.Rect chartRect() {
        return new dev.concord.client.ui.Rect(leftPos + 8, topPos + MachineMenu.chartY() + 9, imageWidth - 16, MachineMenu.CHART_H - 13);
    }

    private boolean heated() {
        return menu.kind() == MachineMenu.Kind.OVEN || menu.kind() == MachineMenu.Kind.FORGE;
    }

    /**
     * An anvil's kinds of tool, or a tailor's bench's clothes (the owner's layout, 2026-12-22): a slim panel hung on the right of the
     * frame, a square a kind with something of it drawn in, the one it's on sunk. Only on its own: in a
     * workshop the flow page says what it makes, and the panel isn't there.
     */
    private static final int KIND = 20, KIND_PAD = 4, KIND_RIGHT = 3;

    private boolean picks() {
        return MachineMenu.picks(menu.kind()) && menu.reading(1) >= 0 && !menu.makes().isEmpty();
    }

    private dev.concord.client.ui.Rect kindsPanel() {
        int n = menu.makes().size();
        return new dev.concord.client.ui.Rect(leftPos + imageWidth + 2, topPos, KIND + 2 * KIND_PAD + KIND_RIGHT, n * KIND + (n - 1) * 2 + 2 * KIND_PAD);
    }

    private dev.concord.client.ui.Rect kindRect(int i) {
        var p = kindsPanel();
        return new dev.concord.client.ui.Rect(p.x() + KIND_PAD, p.y() + KIND_PAD + i * (KIND + 2), KIND, KIND);
    }

    /** The kind under the mouse, or -1. */
    private int kindAt(double x, double y) {
        if (!picks()) return -1;
        for (int i = 0; i < menu.makes().size(); i++) if (kindRect(i).contains(x, y)) return i;
        return -1;
    }

    private static net.minecraft.world.item.ItemStack kindIcon(String make) {
        String id = make.substring(make.indexOf('|') + 1);
        return new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)));
    }

    /** A kind's name: a tool tag's ("Pickaxe"), else the thing's own. */
    private static Component kindName(String make) {
        String kind = make.substring(0, make.indexOf('|'));
        String key = "concord.anvil.kind." + kind;
        return net.minecraft.client.resources.language.I18n.exists(key) ? Component.translatable(key) : kindIcon(make).getHoverName();
    }

    /** A firebox's Rake button, on its grate's row (its own machine only). */
    private dev.concord.client.ui.FlatButton rake;
    private static final int RAKE_W = 34, ROW = 11;

    @Override
    protected void init() {
        super.init();
        if (charted()) ClientState.refresh("heat", menu.pos());
        rake = null;
        if (menu.kind() == MachineMenu.Kind.FIREBOX && !menu.locked()) {
            rake = addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.firebox.rake"), b -> {
                if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, MachineMenu.RAKE);
            }).bounds(leftPos + imageWidth - 8 - RAKE_W, topPos + 18, RAKE_W, 12).build());
        }
    }

    /** How many reading rows a firebox shows now: fire, burning, air, grate, and its draught and what it heats when it has them. */
    private int rows() {
        return 4 + (menu.reading(8) != -1000 ? 1 : 0) + (menu.reading(5) >= 0 ? 1 : 0);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (charted() && ++ticks % 20 == 0) ClientState.refresh("heat", menu.pos());
    }

    /** What the kit's Chart asks of its host: the font, the mouse, a tooltip. */
    private final dev.concord.client.ui.UiContext ui = new dev.concord.client.ui.UiContext() {
        @Override
        public net.minecraft.client.gui.Font font() {
            return font;
        }

        @Override
        public int mouseX() {
            return mx;
        }

        @Override
        public int mouseY() {
            return my;
        }

        @Override
        public <T extends net.minecraft.client.gui.components.AbstractWidget> T add(T widget) {
            return widget;
        }

        @Override
        public void tooltip(java.util.List<Component> lines) {
            tip = lines;
        }

        @Override
        public void navigate(String path, String focus) {
        }

        @Override
        public void rebuild() {
        }

        @Override
        public void popup(dev.concord.client.ui.Popup popup) {
        }
    };

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (charted() && chart.scroll(chartRect(), x, y, scrollY)) return true;
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int kind = kindAt(x, y);
        if (kind >= 0 && button == 0) {
            if (!menu.locked() && minecraft != null && minecraft.gameMode != null) {
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, MachineMenu.PICK + kind);
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
            }
            return true;
        }
        if (charted() && button == 0 && chart.press(chartRect(), x, y)) return true;
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (charted() && chart.drag(chartRect(), x)) return true;
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (charted() && chart.release()) return true;
        return super.mouseReleased(x, y, button);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        StockpileScreen.panel(g, x, y, imageWidth, imageHeight);
        if (charted()) g.fill(x + 7, y + MachineMenu.chartY(), x + imageWidth - 7, y + MachineMenu.chartY() + MachineMenu.CHART_H, 0xFF1B1B1B);
        Slot out = menu.output();
        for (Slot s : menu.slots) {
            if (s == out && menu.kind() != MachineMenu.Kind.FIREBOX) StockpileScreen.inset(g, x + s.x - 5, y + s.y - 5, 26, 26);
            else StockpileScreen.inset(g, x + s.x - 1, y + s.y - 1, 18, 18);
        }
        if (menu.kind() != MachineMenu.Kind.FIREBOX) {
            arrow(g, x + ARROW_X, y + arrowY, ARROW_W, EMPTY);
            arrow(g, x + ARROW_X, y + arrowY, Mth.ceil(menu.progress() * ARROW_W), DONE);
        }
        if (heated() || menu.kind() == MachineMenu.Kind.FIREBOX) {
            flame(g, x + flameX, y + flameY, FLAME_H, EMPTY);
            int lit = Mth.ceil(menu.flame() * FLAME_H);
            flame(g, x + flameX, y + flameY, lit, FIRE);
            int core = Math.min(lit, 6);
            if (core > 0) g.fill(x + flameX + 5, y + flameY + FLAME_H - core, x + flameX + 9, y + flameY + FLAME_H, GLOW);
        }
    }

    /** The fluids beside the screen (the FluidTray): a trough's or a washing table's water; none for the rest. */
    private java.util.List<dev.concord.client.ui.FluidTray.Entry> fluids() {
        if (menu.kind() != MachineMenu.Kind.TROUGH && menu.kind() != MachineMenu.Kind.WASHING) return java.util.List.of();
        int ml = menu.reading(1), per = menu.reading(2), holds = Math.max(1, menu.reading(3));
        java.util.List<Component> tip = new java.util.ArrayList<>();
        if (ml > 0) tip.add(dev.concord.client.ui.FluidTray.temperature(menu.reading(menu.kind() == MachineMenu.Kind.WASHING ? 6 : 4) / 10.0));
        if (per > 0) tip.add(Rows.row("batches", ml / per, dev.concord.client.ui.FluidTray.litres(per / 1000.0)));
        var water = new dev.concord.client.ui.FluidTray.Entry(Component.translatable("concord.fluid.water"),
                dev.concord.client.ui.FluidTray.colour("water"), ml / 1000.0, holds / 1000.0, per / 1000.0,
                dev.concord.client.ui.FluidTray.formula("water", java.util.List.of(), tip));
        if (menu.kind() != MachineMenu.Kind.WASHING) return java.util.List.of(water);
        // A washing table's tailings beside its water: what's waiting to run off.
        return java.util.List.of(water, new dev.concord.client.ui.FluidTray.Entry(Component.translatable("concord.fluid.tailings"),
                dev.concord.client.ui.FluidTray.colour("tailings"), menu.reading(4) / 1000.0, Math.max(1, menu.reading(5)) / 1000.0, 0,
                dev.concord.client.ui.FluidTray.formula("water", java.util.List.of("silt"), menu.reading(4) > 0
                        ? java.util.List.of(dev.concord.client.ui.FluidTray.temperature(menu.reading(7) / 10.0), Component.translatable("concord.washing_table.tailings"))
                        : java.util.List.of(Component.translatable("concord.washing_table.tailings")))));
    }

    /** Where the tray sits, or null with no fluids: beside the panel, which stays centred. */
    private dev.concord.client.ui.Rect tray() {
        int n = fluids().size();
        return n == 0 ? null : dev.concord.client.ui.FluidTray.place(width, leftPos, topPos, imageWidth, imageHeight, n);
    }

    @Override
    protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        var t = tray();
        return super.hasClickedOutside(x, y, left, top, button) && (t == null || !t.contains(x, y)) && !(picks() && kindsPanel().contains(x, y));
    }

    /** An arrow pointing right, 22 by 16, drawn as far as so many columns. */
    private static void arrow(GuiGraphics g, int x, int y, int columns, int colour) {
        for (int c = 0; c < Math.min(columns, ARROW_W); c++) {
            int half = c < 14 ? 2 : 6 - (c - 14) * 6 / 8;
            g.fill(x + c, y + 8 - half, x + c + 1, y + 8 + Math.max(half, 1), colour);
        }
    }

    /** The flame, its lowest so many rows. */
    private static void flame(GuiGraphics g, int x, int y, int rows, int colour) {
        int top = FLAME_H - Math.min(rows, FLAME_H);
        for (int[] r : FLAME) {
            int from = Math.max(r[1], top), to = r[1] + r[3];
            if (from < to) g.fill(x + r[0], y + from, x + r[0] + r[2], y + to, colour);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, LABEL, false);
        if (menu.kind() == MachineMenu.Kind.FIREBOX) {
            readings(g);
            // What it's made of and the most it takes; once cracked, how sound it still is.
            int sound = menu.reading(10);
            Component m = Component.translatable("concord.material." + dev.concord.block.FireboxBlockEntity.MATERIAL);
            Component t = sound < 100 ? Component.translatable("concord.firebox.sound", m, sound) : Component.translatable("concord.firebox.material", m, menu.reading(11));
            g.drawString(font, t, imageWidth - 8 - font.width(t), titleLabelY, sound < 100 ? 0xB02020 : LABEL, false);
        }
        if (heated()) {
            String t = menu.reading(1) + " °C";
            g.drawString(font, t, imageWidth - 8 - font.width(t), titleLabelY, menu.reading(1) >= menu.reading(2) ? 0xB05000 : LABEL, false);
        }
        if (!menu.locked()) {
            g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL, false);
            return;
        }
        String worker = minecraft == null || minecraft.level == null ? "" : switch (minecraft.level.getBlockEntity(menu.pos())) {
            case QuernBlockEntity q -> q.worker();
            case dev.concord.block.KneadingTroughBlockEntity t -> t.worker();
            case dev.concord.block.WashingTableBlockEntity t -> t.worker();
            case null, default -> "";
        };
        if (!worker.isEmpty()) {
            String who = font.plainSubstrByWidth(worker, 90);
            g.drawString(font, who, imageWidth - 8 - font.width(who), titleLabelY, LABEL, false);
        }
    }

    private static final int DIM_LABEL = 0x707070, VALUE = 0x202020, AMBER = 0x8A5A00;
    private static final String[] LABELS = {"fire", "burning", "air", "draught", "heating", "grate"};

    /** A firebox's readings beside its slots, a label and its value a row: fire, burning, air, its draught and what it heats when it has them, how far its grate is choked. */
    private void readings(GuiGraphics g) {
        int x = READ_X, y = 18, vx = valueX();
        int state = menu.reading(6);
        y = row(g, x, vx, y, "fire", Component.translatable(state == 1 ? "concord.firebox.fire" : state == 2 ? "concord.firebox.too_cold" : "concord.firebox.out", menu.reading(1)),
                state == 1 ? VALUE : LABEL);
        y = row(g, x, vx, y, "burning", Component.translatable("concord.firebox.burning", String.format(java.util.Locale.ROOT, "%.1f", menu.reading(2) / 1000.0)), VALUE);
        y = row(g, x, vx, y, "air", Component.translatable("concord.firebox.air", String.format(java.util.Locale.ROOT, "%.1f", menu.reading(3) / 10.0)), VALUE);
        if (menu.reading(8) != -1000) y = row(g, x, vx, y, "draught", Component.translatable("concord.firebox.draught", menu.reading(8), menu.reading(9)), VALUE);
        int dir = menu.reading(5);
        if (dir >= 0 && minecraft != null && minecraft.level != null) {
            var at = menu.pos().relative(net.minecraft.core.Direction.values()[dir]);
            y = row(g, x, vx, y, "heating", Component.translatable("concord.firebox.heating", minecraft.level.getBlockState(at).getBlock().getName(), menu.reading(7)), VALUE);
        }
        int choke = menu.reading(4);
        row(g, x, vx, y, "grate", grate(), choke >= 25 ? AMBER : VALUE);
    }

    private static final int READ_X = 44;

    /** Where the readings' values start: past the widest label. */
    private int valueX() {
        int vx = READ_X;
        for (String l : LABELS) vx = Math.max(vx, READ_X + font.width(Component.translatable("concord.firebox.label." + l)) + 10);
        return vx;
    }

    /** How far the grate's choked. */
    private Component grate() {
        return Component.translatable("concord.firebox.grate", menu.reading(4));
    }

    private int row(GuiGraphics g, int x, int vx, int y, String label, Component value, int colour) {
        g.drawString(font, Component.translatable("concord.firebox.label." + label), x, y, DIM_LABEL, false);
        g.drawString(font, value, vx, y, colour, false);
        return y + ROW;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (rake != null) {
            // On the grate's row (the last), straight after its words; there's something to rake once an ash item's worth is on the grate.
            rake.setX(leftPos + valueX() + font.width(grate()) + 6);
            rake.setY(topPos + 18 + (rows() - 1) * ROW - 2);
            rake.active = menu.reading(4) >= 25;
        }
        super.render(g, mouseX, mouseY, partialTick);
        if (picks()) {
            java.util.List<String> makes = menu.makes();
            var p = kindsPanel();
            StockpileScreen.panel(g, p.x(), p.y(), p.w(), p.h());
            int over = kindAt(mouseX, mouseY);
            for (int i = 0; i < makes.size(); i++) {
                var r = kindRect(i);
                boolean on = i == menu.reading(1);
                StockpileScreen.inset(g, r.x(), r.y(), r.w(), r.h());
                // The one it's on is sunk and lit; the rest stand as buttons do.
                g.fill(r.x() + 1, r.y() + 1, r.right() - 1, r.bottom() - 1, on ? 0xFFFFFFFF : i == over ? 0xFFDADADA : 0xFFC6C6C6);
                if (on) g.renderOutline(r.x(), r.y(), r.w(), r.h(), 0xFF373737);
                g.renderItem(kindIcon(makes.get(i)), r.x() + 2, r.y() + 2);
            }
            if (over >= 0 && menu.getCarried().isEmpty()) g.renderTooltip(font, kindName(makes.get(over)), mouseX, mouseY);
        }
        if (charted()) {
            mx = mouseX;
            my = mouseY;
            tip = null;
            dev.concord.network.HeatReadingPayload r = ClientState.heat(menu.pos());
            if (r != null) chart.render(g, ui, chartRect(), HeatChart.panes(r), HeatChart.CLOCK);
            if (tip != null && menu.getCarried().isEmpty()) g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
        // The tray beside the panel, under any tooltip.
        var t = tray();
        java.util.List<Component> lines = t == null ? null : dev.concord.client.ui.FluidTray.render(g, font, t, fluids(), mouseX, mouseY);
        renderTooltip(g, mouseX, mouseY);
        if (lines != null && menu.getCarried().isEmpty()) g.renderComponentTooltip(font, lines, mouseX, mouseY);
        if (heated() && menu.getCarried().isEmpty()
                && isHovering(flameX, flameY, 12, FLAME_H, mouseX, mouseY)) {
            g.renderComponentTooltip(font, java.util.List.of(Rows.row("heat", menu.reading(1)),
                    Rows.row(menu.kind() == MachineMenu.Kind.FORGE ? "works_at" : "bakes_at", menu.reading(2))), mouseX, mouseY);
        }
    }
}
