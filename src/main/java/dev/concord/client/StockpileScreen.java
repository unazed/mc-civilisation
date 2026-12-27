package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.client.ui.Picker;
import dev.concord.menu.StockpileMenu;
import dev.concord.network.StockpileActionPayload;
import dev.concord.network.StockpileActionPayload.Action;
import dev.concord.network.StockpileViewPayload;
import dev.concord.room.Amounts;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A stockpile, on two tabs. Items: a scrollable grid of everything in it, one cell per item type
 * with short counts. Containers: a row per container (what it is, its slots used, and a slot for
 * the item it's kept for; empty, it takes anything), lit up in the world while the mouse is on its
 * row. A search box filters either by name.
 */
public class StockpileScreen extends AbstractContainerScreen<StockpileMenu> {
    private static final int COLS = 9;
    private static final int ROWS = 6;
    private static final int GRID_X = 8;
    private static final int GRID_Y = 22;
    private static final int BAR_X = 174;
    /** The tabs, standing on the panel's top edge. */
    private static final int TAB_W = 62, TAB_H = 16, TAB_X = 6;
    /** A container's row: what it is and how full, then the slot for what it's kept for. */
    private static final int INFO_W = (COLS - 1) * 18;
    private static final int MOST_LINES = 10;

    private static final int PANEL = 0xFFC6C6C6;
    private static final int SLOT = 0xFF8B8B8B;
    private static final int SLOT_DARK = 0xFF373737;
    private static final int SLOT_LIGHT = 0xFFFFFFFF;
    private static final int SHADOW = 0xFF555555;
    /** Grid cells with nothing behind them, darker than a usable slot. */
    private static final int UNUSED = 0xFF5E5E5E;

    private static final NumberFormat EXACT = NumberFormat.getIntegerInstance(Locale.ROOT);

    /** The tab that's open, kept while the game runs. */
    private static boolean onContainers;

    private EditBox search;
    private int scrollRow;
    /** The list to choose what a container's kept for, while it's open. */
    private Picker picker;

    /** The stockpile's name in the title: click to rename it. Until the server's view catches up, what was typed. */
    private final dev.concord.client.ui.TitleEdit nameEdit = new dev.concord.client.ui.TitleEdit(84).flat(); // no wider than the room left of the search field
    private String typed;

    private String currentName() {
        if (typed != null) return typed;
        StockpileViewPayload view = ClientState.stockpile();
        return view == null ? null : view.name();
    }

    private Component shownTitle() {
        String name = currentName();
        StockpileViewPayload view = ClientState.stockpile();
        if (name == null || view == null) return title;
        return name.isEmpty() ? Component.translatable("concord.screen.stockpile.title", view.settlement()) : Component.literal(name);
    }

    public StockpileScreen(StockpileMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 194;
        imageHeight = StockpileMenu.INV_Y + 58 + 18 + 6;
        inventoryLabelY = StockpileMenu.INV_Y - 11;
        titleLabelY = 8;
        ClientState.setStockpile(null);
    }

    @Override
    protected void init() {
        super.init();
        // No border of its own: its field is drawn in renderBg, so the words sit in from its edge.
        search = new EditBox(font, leftPos + 102, topPos + 8, 80, 9, Component.translatable("concord.screen.stockpile.search"));
        search.setBordered(false);
        search.setHint(Component.translatable("concord.screen.stockpile.search").withStyle(ChatFormatting.GRAY));
        search.setTextColor(0xFFFFFF);
        search.setResponder(s -> scrollRow = 0);
        addRenderableWidget(search);
    }

    private String query() {
        return search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
    }

    private static boolean named(ItemStack item, String q) {
        return item.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q);
    }

    /** The Items tab's cells: each item type there is. */
    private List<StockpileViewPayload.Entry> cells() {
        List<StockpileViewPayload.Entry> out = new ArrayList<>();
        StockpileViewPayload view = ClientState.stockpile();
        if (view == null) return out;
        String q = query();
        for (StockpileViewPayload.Entry e : view.entries()) if (q.isEmpty() || named(e.item(), q)) out.add(e);
        return out;
    }

    /** The Containers tab's rows: each container, or those the search names (itself, what it's kept for, something in it). */
    private List<StockpileViewPayload.Container> containers() {
        List<StockpileViewPayload.Container> out = new ArrayList<>();
        StockpileViewPayload view = ClientState.stockpile();
        if (view == null) return out;
        String q = query();
        for (StockpileViewPayload.Container c : view.containers()) {
            boolean match = q.isEmpty() || named(c.block(), q) || !c.kept().isEmpty() && named(c.kept(), q);
            for (StockpileViewPayload.Content in : c.contents()) match |= named(in.item(), q);
            if (match) out.add(c);
        }
        return out;
    }

    /** Rows of the open tab that scroll off: the grid's, or the containers'. */
    private int maxScroll() {
        return onContainers ? Math.max(0, containers().size() - ROWS) : Math.max(0, (cells().size() + COLS - 1) / COLS - ROWS);
    }

    private boolean overGrid(double mx, double my) {
        return mx >= leftPos + GRID_X && mx < leftPos + GRID_X + COLS * 18 && my >= topPos + GRID_Y && my < topPos + GRID_Y + ROWS * 18;
    }

    /** Index into cells() under the mouse, -1 for an empty grid spot, -2 if not over the grid. */
    private int cellAt(double mx, double my, int count) {
        if (!overGrid(mx, my)) return -2;
        int gx = (int) Math.floor((mx - leftPos - GRID_X) / 18);
        int gy = (int) Math.floor((my - topPos - GRID_Y) / 18);
        int i = (scrollRow + gy) * COLS + gx;
        return i < count ? i : -1;
    }

    /** Index into containers() of the row under the mouse, or -1. */
    private int rowAt(double mx, double my, int count) {
        if (!overGrid(mx, my)) return -1;
        int i = scrollRow + (int) Math.floor((my - topPos - GRID_Y) / 18);
        return i < count ? i : -1;
    }

    /** Whether the mouse is on a row's slot for what it's kept for (the last column). */
    private boolean overKept(double mx) {
        return mx >= leftPos + GRID_X + INFO_W;
    }

    /** The tab under the mouse: 0 items, 1 containers, -1 neither. */
    private int tabAt(double mx, double my) {
        if (my < topPos - TAB_H + 2 || my >= topPos + 2) return -1;
        int i = (int) Math.floor((mx - leftPos - TAB_X) / TAB_W);
        return i == 0 || i == 1 ? i : -1;
    }

    // ---- drawing ----

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        for (int t = 0; t < 2; t++) if ((t == 1) != onContainers) tab(g, t, false); // the open one is drawn over the panel's edge
        panel(g, x, y, imageWidth, imageHeight);
        tab(g, onContainers ? 1 : 0, true);
        // The search field: black, clear of the panel's top edge, ending where the scrollbar ends.
        g.fill(x + 96, y + 5, x + BAR_X + 12, y + 19, search != null && search.isFocused() ? 0xFFFFFFFF : 0xFFA0A0A0);
        g.fill(x + 97, y + 6, x + BAR_X + 11, y + 18, 0xFF000000);
        for (Slot s : menu.slots) {
            slotFrame(g, x + s.x - 1, y + s.y - 1);
        }
        scrollRow = Mth.clamp(scrollRow, 0, maxScroll());
        // Scrollbar: a sunken track with a raised thumb.
        int barTop = y + GRID_Y, barH = ROWS * 18;
        inset(g, x + BAR_X, barTop, 12, barH);
        int max = maxScroll();
        int thumb = max == 0 ? 0 : (barH - 17) * scrollRow / max;
        raised(g, x + BAR_X + 1, barTop + thumb + 1, 10, 15, max > 0);

        boolean none;
        if (onContainers) none = rows(g, x, y);
        else none = grid(g, x, y);

        StockpileViewPayload view = ClientState.stockpile();
        if (view != null && none && search.getValue().isEmpty()) {
            Component msg = Component.translatable(view.containers().isEmpty() ? "concord.screen.stockpile.no_containers" : "concord.screen.stockpile.empty");
            List<net.minecraft.util.FormattedCharSequence> lines = font.split(msg, COLS * 18 - 8);
            int ty = y + GRID_Y + (ROWS * 18 - lines.size() * font.lineHeight) / 2;
            for (net.minecraft.util.FormattedCharSequence line : lines) {
                g.drawString(font, line, x + GRID_X + (COLS * 18 - font.width(line)) / 2, ty, 0xFFE0E0E0, true);
                ty += font.lineHeight;
            }
        }
    }

    /** The Items tab; whether there was nothing to show. */
    private boolean grid(GuiGraphics g, int x, int y) {
        List<StockpileViewPayload.Entry> cells = cells();
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                slotFrame(g, x + GRID_X + c * 18, y + GRID_Y + r * 18);
                int i = (scrollRow + r) * COLS + c;
                int cx = x + GRID_X + c * 18 + 1, cy = y + GRID_Y + r * 18 + 1;
                if (i >= cells.size()) {
                    g.fill(cx, cy, cx + 16, cy + 16, UNUSED);
                    continue;
                }
                g.renderItem(cells.get(i).item(), cx, cy);
                drawCount(g, cx, cy, cells.get(i).count());
            }
        }
        return cells.isEmpty();
    }

    /** The Containers tab; whether there was nothing to show. */
    private boolean rows(GuiGraphics g, int x, int y) {
        List<StockpileViewPayload.Container> rows = containers();
        for (int r = 0; r < ROWS; r++) {
            int rx = x + GRID_X, ry = y + GRID_Y + r * 18, i = scrollRow + r;
            inset(g, rx, ry, INFO_W, 18);
            slotFrame(g, rx + INFO_W, ry);
            if (i >= rows.size()) {
                g.fill(rx + 1, ry + 1, rx + INFO_W - 1, ry + 17, UNUSED);
                g.fill(rx + INFO_W + 1, ry + 1, rx + INFO_W + 17, ry + 17, UNUSED);
                continue;
            }
            StockpileViewPayload.Container c = rows.get(i);
            g.renderItem(c.block(), rx + 1, ry + 1);
            String used = c.used() + "/" + c.slots();
            int ux = rx + INFO_W - 4 - font.width(used);
            g.drawString(font, used, ux, ry + 5, c.used() >= c.slots() ? 0xFFFFD27F : 0xFFFFFFFF, true);
            g.drawString(font, font.plainSubstrByWidth(c.block().getHoverName().getString(), ux - (rx + 21) - 4), rx + 21, ry + 5, 0xFFFFFFFF, true);
            if (!c.kept().isEmpty()) g.renderItem(c.kept(), rx + INFO_W + 1, ry + 1);
        }
        return rows.isEmpty();
    }

    /** A tab standing on the panel's top edge: the open one runs into the panel, the other sits behind it. */
    private void tab(GuiGraphics g, int index, boolean open) {
        int x = leftPos + TAB_X + index * TAB_W, y = topPos - TAB_H + 2, w = TAB_W - 2, h = TAB_H + (open ? 2 : 0);
        g.fill(x + 1, y, x + w - 1, y + 1, 0xFF000000);
        g.fill(x, y + 1, x + 1, y + h, 0xFF000000);
        g.fill(x + w - 1, y + 1, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h, open ? PANEL : SLOT);
        g.fill(x + 1, y + 1, x + w - 2, y + 2, SLOT_LIGHT);
        g.fill(x + 1, y + 1, x + 2, y + h, SLOT_LIGHT);
        g.fill(x + w - 2, y + 2, x + w - 1, y + h, SHADOW);
        Component name = Component.translatable(index == 0 ? "concord.screen.stockpile.tab.items" : "concord.screen.stockpile.tab.containers");
        g.drawString(font, name, x + (w - font.width(name)) / 2, y + 4, open ? 0xFF404040 : 0xFFE0E0E0, false);
    }

    /** The standard container background: black outline, white top-left bevel, dark bottom-right bevel. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + 1, 0xFF000000);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, 0xFF000000);
        g.fill(x, y + 1, x + 1, y + h - 1, 0xFF000000);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 1, y + 1, x + w - 3, y + 3, SLOT_LIGHT);
        g.fill(x + 1, y + 1, x + 3, y + h - 3, SLOT_LIGHT);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, SHADOW);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, SHADOW);
        // Rounded inner corners, as in the vanilla textures.
        g.fill(x + 3, y + 3, x + 4, y + 4, SLOT_LIGHT);
        g.fill(x + w - 4, y + h - 4, x + w - 3, y + h - 3, SHADOW);
    }

    /** A sunken area (dark top-left, white bottom-right), like a slot. */
    static void inset(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, SLOT_LIGHT);
        g.fill(x, y, x + w - 1, y + h - 1, SLOT_DARK);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, SLOT);
    }

    /** A raised block (white top-left, dark bottom-right), like a scrollbar thumb. */
    private static void raised(GuiGraphics g, int x, int y, int w, int h, boolean enabled) {
        g.fill(x, y, x + w, y + h, SHADOW);
        g.fill(x, y, x + w - 1, y + h - 1, SLOT_LIGHT);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, enabled ? PANEL : SLOT);
    }

    private static void slotFrame(GuiGraphics g, int x, int y) {
        inset(g, x, y, 18, 18);
    }

    /** Small count in the corner, like item stacks. */
    private void drawCount(GuiGraphics g, int x, int y, long count) {
        String s = Amounts.shortFormat(count);
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.pose().scale(0.5f, 0.5f, 1f);
        int tx = (x + 16) * 2 - font.width(s) - 1, ty = (y + 16) * 2 - font.lineHeight + 1;
        g.drawString(font, s, tx, ty, 0xFFFFFFFF, true);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean open = picker != null; // nothing under the list reacts to the mouse
        super.render(g, open ? -1 : mouseX, open ? -1 : mouseY, partialTick);
        nameEdit.render(g, font, Component.literal(font.plainSubstrByWidth(shownTitle().getString(), 84)), leftPos + titleLabelX,
                topPos + titleLabelY, 0xFF404040, mouseX, mouseY);
        if (open) {
            picker.render(g, font, mouseX, mouseY, width, height);
            return;
        }
        if (onContainers) {
            List<StockpileViewPayload.Container> rows = containers();
            int i = rowAt(mouseX, mouseY, rows.size());
            if (i >= 0) {
                int hy = topPos + GRID_Y + (i - scrollRow) * 18 + 1;
                boolean kept = overKept(mouseX);
                int hx = leftPos + GRID_X + (kept ? INFO_W : 0) + 1;
                g.fill(hx, hy, hx + (kept ? 16 : INFO_W - 2), hy + 16, 0x80FFFFFF);
                // Lit up in the world for as long as the mouse is on its row.
                ClientState.highlight(List.of(rows.get(i).pos()), false);
                if (menu.getCarried().isEmpty()) g.renderComponentTooltip(font, kept ? keptTip(rows.get(i)) : rowTip(rows.get(i)), mouseX, mouseY);
            }
        } else {
            List<StockpileViewPayload.Entry> cells = cells();
            int i = cellAt(mouseX, mouseY, cells.size());
            if (i >= 0) {
                int c = i % COLS, r = i / COLS - scrollRow;
                int hx = leftPos + GRID_X + c * 18 + 1, hy = topPos + GRID_Y + r * 18 + 1;
                g.fill(hx, hy, hx + 16, hy + 16, 0x80FFFFFF);
                if (menu.getCarried().isEmpty()) {
                    // With its item, so its card shows as in any inventory.
                    g.renderComponentTooltip(font, tooltip(cells.get(i)), mouseX, mouseY, cells.get(i).item());
                }
            }
        }
        renderTooltip(g, mouseX, mouseY);
    }

    private List<Component> tooltip(StockpileViewPayload.Entry e) {
        List<Component> lines = new ArrayList<>(getTooltipFromContainerItem(e.item()));
        lines.add(Rows.row("stock", EXACT.format(e.count())).withStyle(ChatFormatting.AQUA));
        lines.add(Rows.row("stock_room", EXACT.format(e.capacity())).withStyle(ChatFormatting.AQUA));
        if (e.count() > 0) {
            lines.add(Component.translatable("concord.screen.stockpile.hint_take").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("concord.screen.stockpile.hint_shift").withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("concord.screen.stockpile.hint_locate").withStyle(ChatFormatting.GRAY));
        return lines;
    }

    /** A container's row: what and where it is, what it's kept for, and what's in it. */
    private List<Component> rowTip(StockpileViewPayload.Container c) {
        List<Component> lines = new ArrayList<>();
        lines.add(c.block().getHoverName());
        lines.add(Component.literal(c.pos().getX() + ", " + c.pos().getY() + ", " + c.pos().getZ()).withStyle(ChatFormatting.GRAY));
        lines.add(kept(c).withStyle(ChatFormatting.AQUA));
        int shown = 0;
        for (StockpileViewPayload.Content in : c.contents()) {
            if (shown++ == MOST_LINES) {
                lines.add(Component.translatable("concord.screen.stockpile.more", c.contents().size() - MOST_LINES).withStyle(ChatFormatting.GRAY));
                break;
            }
            lines.add(Rows.named(in.item().getHoverName(), Component.literal(EXACT.format(in.count()))));
        }
        lines.add(Component.translatable("concord.screen.stockpile.hint_locate").withStyle(ChatFormatting.GRAY));
        return lines;
    }

    private static net.minecraft.network.chat.MutableComponent kept(StockpileViewPayload.Container c) {
        return c.kept().isEmpty() ? Component.translatable("concord.screen.stockpile.anything")
                : Component.translatable("concord.screen.stockpile.kept_for", c.kept().getHoverName());
    }

    private List<Component> keptTip(StockpileViewPayload.Container c) {
        return List.of(kept(c), Component.translatable("concord.screen.stockpile.hint_keep").withStyle(ChatFormatting.GRAY),
                Component.translatable("concord.screen.stockpile.hint_keep_held").withStyle(ChatFormatting.GRAY));
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (picker != null) {
            Picker open = picker;
            if (open.click(font, mouseX, mouseY, width, height) && picker == open) picker = null;
            return true;
        }
        int tab = tabAt(mouseX, mouseY);
        if (tab >= 0) { // above the panel: without this it'd count as a click outside, and drop what's held
            if (button == 0 && (tab == 1) != onContainers) {
                onContainers = tab == 1;
                scrollRow = 0;
            }
            return true;
        }
        String name = currentName();
        if (button == 0 && name != null && nameEdit.click(font, mouseX, mouseY, name, Component.translatable("concord.structure.stockpile"),
                ClientState.NAME_MAX, n -> {
                    typed = n;
                    ClientState.renameStructure(menu.controller(), n);
                })) return true;
        if (!overGrid(mouseX, mouseY) || (button != 0 && button != 1)) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        ItemStack carried = menu.getCarried();
        if (onContainers) {
            List<StockpileViewPayload.Container> rows = containers();
            int i = rowAt(mouseX, mouseY, rows.size());
            StockpileViewPayload.Container c = i < 0 ? null : rows.get(i);
            if (c != null && button == 1 && hasControlDown()) {
                ClientState.highlight(List.of(c.pos()), false);
                onClose();
            } else if (c != null && overKept(mouseX)) {
                if (!carried.isEmpty()) keep(c.pos(), carried);
                else choose(c, (int) mouseX, (int) mouseY);
            } else if (!carried.isEmpty()) {
                send(button == 0 ? Action.INSERT_ALL : Action.INSERT_ONE, carried);
            }
            return true;
        }
        List<StockpileViewPayload.Entry> cells = cells();
        int i = cellAt(mouseX, mouseY, cells.size());
        StockpileViewPayload.Entry e = i >= 0 ? cells.get(i) : null;
        if (e != null && button == 1 && hasControlDown()) {
            // Show where these containers are, then step out of the way so they can be seen.
            ClientState.highlight(e.containers(), false);
            onClose();
            return true;
        }
        if (!carried.isEmpty()) {
            send(button == 0 ? Action.INSERT_ALL : Action.INSERT_ONE, carried);
            return true;
        }
        if (e == null || e.count() <= 0) return true;
        if (hasShiftDown()) {
            if (button == 0) send(Action.TAKE_TO_INVENTORY, e.item());
        } else {
            send(button == 0 ? Action.TAKE_STACK : Action.TAKE_HALF, e.item());
        }
        return true;
    }

    /** The list of what a container could be kept for: anything, or one of the items the stockpile has. */
    private void choose(StockpileViewPayload.Container c, int x, int y) {
        StockpileViewPayload view = ClientState.stockpile();
        if (view == null) return;
        List<Picker.Row> rows = new ArrayList<>();
        List<ItemStack> items = new ArrayList<>();
        rows.add(Picker.Row.pinned(Component.translatable("concord.screen.stockpile.choose_anything")));
        items.add(ItemStack.EMPTY);
        int current = 0;
        for (StockpileViewPayload.Entry e : view.entries()) {
            if (ItemStack.isSameItemSameComponents(e.item(), c.kept())) current = rows.size();
            rows.add(Picker.Row.of(e.item(), e.item().getHoverName(), Component.literal(Amounts.shortFormat(e.count()))));
            items.add(e.item());
        }
        picker = new Picker(x, y, rows, current, i -> keep(c.pos(), items.get(i)));
    }

    private static void send(Action action, ItemStack item) {
        PacketDistributor.sendToServer(new StockpileActionPayload(action, item.copyWithCount(1)));
    }

    /** Keeps a container for an item (empty: for nothing, so it takes anything). Nothing's stored or moved. */
    public static void keep(BlockPos container, ItemStack item) {
        PacketDistributor.sendToServer(new StockpileActionPayload(Action.KEEP, item.isEmpty() ? ItemStack.EMPTY : item.copyWithCount(1), container));
    }

    /** One container's slot for what it's kept for, where it is on the screen now. */
    public record KeptSlot(Rect2i area, BlockPos container) {
    }

    /** The kept-for slots on show (the Containers tab's), for dragging references in (JEI). */
    public List<KeptSlot> keptSlots() {
        List<KeptSlot> out = new ArrayList<>();
        if (!onContainers || picker != null) return out;
        List<StockpileViewPayload.Container> rows = containers();
        for (int r = 0; r < ROWS && scrollRow + r < rows.size(); r++) {
            out.add(new KeptSlot(new Rect2i(leftPos + GRID_X + INFO_W + 1, topPos + GRID_Y + r * 18 + 1, 16, 16), rows.get(scrollRow + r).pos()));
        }
        return out;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (picker != null) {
            picker.scroll(scrollY);
            return true;
        }
        if (overGrid(mouseX, mouseY) || isOverBar(mouseX, mouseY)) {
            scrollRow = Mth.clamp(scrollRow - (int) Math.signum(scrollY), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private boolean isOverBar(double mx, double my) {
        return mx >= leftPos + BAR_X && mx < leftPos + BAR_X + 12 && my >= topPos + GRID_Y && my < topPos + GRID_Y + ROWS * 18;
    }

    /** The tabs stand above the panel: a click there isn't one outside the screen (which throws what's held). */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int mouseButton) {
        return tabAt(mouseX, mouseY) < 0 && super.hasClickedOutside(mouseX, mouseY, guiLeft, guiTop, mouseButton);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (picker != null) { // every key is the list's while it's open
            Picker open = picker;
            if ((keyCode == 256 || open.key(keyCode)) && picker == open) picker = null;
            return true;
        }
        if (dev.concord.client.ui.TitleEdit.key(keyCode, scanCode, modifiers)) return true;
        // While typing a search, keys go to the box (so E doesn't close the screen). Escape still closes.
        if (search.isFocused() && keyCode != 256) {
            return search.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (picker != null) {
            picker.typed(c);
            return true;
        }
        if (dev.concord.client.ui.TitleEdit.typed(c, mods)) return true;
        return super.charTyped(c, mods);
    }

    @Override
    public void removed() {
        dev.concord.client.ui.TitleEdit.stop();
        super.removed();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF404040, false);
    }
}
