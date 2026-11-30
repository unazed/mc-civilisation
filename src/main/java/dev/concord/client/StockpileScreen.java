package dev.concord.client;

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
 * A scrollable grid of everything in the stockpile, one cell per item type with short counts,
 * then one empty cell per free container. A search box filters by name.
 */
public class StockpileScreen extends AbstractContainerScreen<StockpileMenu> {
    private static final int COLS = 9;
    private static final int ROWS = 6;
    private static final int GRID_X = 8;
    private static final int GRID_Y = 18;
    private static final int BAR_X = 174;

    private static final int PANEL = 0xFFC6C6C6;
    private static final int SLOT = 0xFF8B8B8B;
    private static final int SLOT_DARK = 0xFF373737;
    private static final int SLOT_LIGHT = 0xFFFFFFFF;
    private static final int SHADOW = 0xFF555555;
    /** Grid cells with no container behind them, darker than a usable slot. */
    private static final int UNUSED = 0xFF5E5E5E;

    private static final NumberFormat EXACT = NumberFormat.getIntegerInstance(Locale.ROOT);

    private EditBox search;
    private int scrollRow;

    /** A grid cell: one of an entry (an item type), a mixed container, or a free container. */
    private record Cell(StockpileViewPayload.Entry entry, StockpileViewPayload.Mixed mixed, BlockPos free) {
        List<BlockPos> positions() {
            if (entry != null) return entry.containers();
            if (mixed != null) return List.of(mixed.pos());
            return List.of(free);
        }
    }

    /** The stockpile's name in the title: click to rename it. Until the server's view catches up, what was typed. */
    private final dev.concord.client.ui.TitleEdit nameEdit = new dev.concord.client.ui.TitleEdit(110).flat();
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
        ClientState.setStockpile(null);
    }

    @Override
    protected void init() {
        super.init();
        search = new EditBox(font, leftPos + 96, topPos + 4, 90, 12, Component.translatable("concord.screen.stockpile.search"));
        search.setHint(Component.translatable("concord.screen.stockpile.search").withStyle(ChatFormatting.GRAY));
        search.setResponder(s -> scrollRow = 0);
        addRenderableWidget(search);
    }

    private List<Cell> cells() {
        List<Cell> out = new ArrayList<>();
        StockpileViewPayload view = ClientState.stockpile();
        if (view == null) {
            return out;
        }
        String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        for (StockpileViewPayload.Entry e : view.entries()) {
            if (q.isEmpty() || e.item().getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(new Cell(e, null, null));
            }
        }
        for (StockpileViewPayload.Mixed m : view.mixed()) {
            boolean match = q.isEmpty();
            for (StockpileViewPayload.Content c : m.contents()) {
                match |= c.item().getHoverName().getString().toLowerCase(Locale.ROOT).contains(q);
            }
            if (match) out.add(new Cell(null, m, null));
        }
        if (q.isEmpty()) {
            for (BlockPos p : view.free()) {
                out.add(new Cell(null, null, p));
            }
        }
        return out;
    }

    private int maxScroll(int count) {
        return Math.max(0, (count + COLS - 1) / COLS - ROWS);
    }

    /** Index into cells() under the mouse, -1 for an empty grid spot, -2 if not over the grid. */
    private int cellAt(double mx, double my, int count) {
        int gx = (int) Math.floor((mx - leftPos - GRID_X) / 18);
        int gy = (int) Math.floor((my - topPos - GRID_Y) / 18);
        if (gx < 0 || gx >= COLS || gy < 0 || gy >= ROWS) {
            return -2;
        }
        int i = (scrollRow + gy) * COLS + gx;
        return i < count ? i : -1;
    }

    // ---- drawing ----

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        panel(g, x, y, imageWidth, imageHeight);
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                slotFrame(g, x + GRID_X + c * 18, y + GRID_Y + r * 18);
            }
        }
        for (Slot s : menu.slots) {
            slotFrame(g, x + s.x - 1, y + s.y - 1);
        }

        List<Cell> cells = cells();
        scrollRow = Mth.clamp(scrollRow, 0, maxScroll(cells.size()));
        // Scrollbar: a sunken track with a raised thumb.
        int barTop = y + GRID_Y, barH = ROWS * 18;
        inset(g, x + BAR_X, barTop, 12, barH);
        int max = maxScroll(cells.size());
        int thumb = max == 0 ? 0 : (barH - 17) * scrollRow / max;
        raised(g, x + BAR_X + 1, barTop + thumb + 1, 10, 15, max > 0);

        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int i = (scrollRow + r) * COLS + c;
                int cx = x + GRID_X + c * 18 + 1, cy = y + GRID_Y + r * 18 + 1;
                if (i >= cells.size()) {
                    g.fill(cx, cy, cx + 16, cy + 16, UNUSED); // no container behind this cell
                    continue;
                }
                Cell cell = cells.get(i);
                if (cell.entry() != null) {
                    g.renderItem(cell.entry().item(), cx, cy);
                    drawCount(g, cx, cy, cell.entry().count());
                } else if (cell.mixed() != null) {
                    g.fill(cx, cy, cx + 16, cy + 16, 0xC0B02020);
                    List<StockpileViewPayload.Content> in = cell.mixed().contents();
                    if (!in.isEmpty()) {
                        long total = 0;
                        for (StockpileViewPayload.Content ct : in) total += ct.count();
                        g.renderItem(in.get(0).item(), cx, cy);
                        drawCount(g, cx, cy, total);
                    }
                }
                // A free container is left as a plain slot.
            }
        }

        StockpileViewPayload view = ClientState.stockpile();
        if (view != null && cells.isEmpty() && search.getValue().isEmpty()) {
            Component msg = Component.translatable("concord.screen.stockpile.no_containers");
            List<net.minecraft.util.FormattedCharSequence> lines = font.split(msg, COLS * 18 - 8);
            int ty = y + GRID_Y + (ROWS * 18 - lines.size() * font.lineHeight) / 2;
            for (net.minecraft.util.FormattedCharSequence line : lines) {
                g.drawString(font, line, x + GRID_X + (COLS * 18 - font.width(line)) / 2, ty, 0xFFE0E0E0, true);
                ty += font.lineHeight;
            }
        }
    }

    /** The standard container background: black outline, white top-left bevel, dark bottom-right bevel. */
    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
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
    private static void inset(GuiGraphics g, int x, int y, int w, int h) {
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
        super.render(g, mouseX, mouseY, partialTick);
        nameEdit.render(g, font, Component.literal(font.plainSubstrByWidth(shownTitle().getString(), 84)), leftPos + titleLabelX,
                topPos + titleLabelY, 0xFF404040, mouseX, mouseY);
        List<Cell> cells = cells();
        int i = cellAt(mouseX, mouseY, cells.size());
        if (i >= 0) {
            int c = i % COLS, r = i / COLS - scrollRow;
            int hx = leftPos + GRID_X + c * 18 + 1, hy = topPos + GRID_Y + r * 18 + 1;
            g.fill(hx, hy, hx + 16, hy + 16, 0x80FFFFFF);
            if (menu.getCarried().isEmpty()) {
                g.renderComponentTooltip(font, tooltip(cells.get(i)), mouseX, mouseY);
            }
        }
        renderTooltip(g, mouseX, mouseY);
    }

    private List<Component> tooltip(Cell cell) {
        List<Component> lines = new ArrayList<>();
        Component locate = Component.translatable("concord.screen.stockpile.hint_locate").withStyle(ChatFormatting.GRAY);
        if (cell.free() != null) {
            lines.add(Component.translatable("concord.screen.stockpile.free"));
            lines.add(Component.translatable("concord.screen.stockpile.free_hint").withStyle(ChatFormatting.GRAY));
            lines.add(locate);
            return lines;
        }
        if (cell.mixed() != null) {
            lines.add(Component.translatable("concord.screen.stockpile.mixed_title").withStyle(ChatFormatting.RED));
            for (StockpileViewPayload.Content c : cell.mixed().contents()) {
                lines.add(Component.translatable("concord.screen.stockpile.mixed_line",
                        EXACT.format(c.count()), c.item().getHoverName()).withStyle(ChatFormatting.GRAY));
            }
            lines.add(Component.translatable("concord.screen.stockpile.mixed_hint").withStyle(ChatFormatting.GRAY));
            lines.add(locate);
            return lines;
        }
        StockpileViewPayload.Entry e = cell.entry();
        lines.addAll(getTooltipFromContainerItem(e.item()));
        lines.add(Component.translatable("concord.screen.stockpile.stored",
                EXACT.format(e.count()), EXACT.format(e.capacity())).withStyle(ChatFormatting.AQUA));
        if (e.count() == 0) {
            lines.add(Component.translatable("concord.screen.stockpile.hint_unassign").withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(Component.translatable("concord.screen.stockpile.hint_take").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("concord.screen.stockpile.hint_shift").withStyle(ChatFormatting.GRAY));
        }
        lines.add(locate);
        return lines;
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        String name = currentName();
        if (button == 0 && name != null && nameEdit.click(font, mouseX, mouseY, name, Component.translatable("concord.structure.stockpile"),
                ClientState.NAME_MAX, n -> {
                    typed = n;
                    ClientState.renameStructure(menu.controller(), n);
                })) return true;
        List<Cell> cells = cells();
        int i = cellAt(mouseX, mouseY, cells.size());
        if (i == -2 || (button != 0 && button != 1)) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        Cell cell = i >= 0 ? cells.get(i) : null;
        if (cell != null && button == 1 && hasControlDown()) {
            // Show where these containers are, then step out of the way so they can be seen.
            ClientState.highlight(cell.positions(), cell.mixed() != null);
            onClose();
            return true;
        }
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            if (cell != null && cell.free() != null) {
                send(Action.ASSIGN_INSERT, carried);
            } else {
                send(button == 0 ? Action.INSERT_ALL : Action.INSERT_ONE, carried);
            }
            return true;
        }
        StockpileViewPayload.Entry e = cell == null ? null : cell.entry();
        if (e == null) {
            return true; // free and mixed containers can't be taken from
        }
        if (hasShiftDown()) {
            if (button == 1 && e.count() == 0) {
                send(Action.UNASSIGN, e.item());
            } else if (button == 0 && e.count() > 0) {
                send(Action.TAKE_TO_INVENTORY, e.item());
            }
        } else if (e.count() > 0) {
            send(button == 0 ? Action.TAKE_STACK : Action.TAKE_HALF, e.item());
        }
        return true;
    }

    private static void send(Action action, ItemStack item) {
        PacketDistributor.sendToServer(new StockpileActionPayload(action, item.copyWithCount(1)));
    }

    /** Screen areas of the free containers currently visible, for dragging references in (JEI). */
    public List<Rect2i> freeCellAreas() {
        List<Rect2i> out = new ArrayList<>();
        List<Cell> cells = cells();
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int i = (scrollRow + r) * COLS + c;
                if (i < cells.size() && cells.get(i).free() != null) {
                    out.add(new Rect2i(leftPos + GRID_X + c * 18 + 1, topPos + GRID_Y + r * 18 + 1, 16, 16));
                }
            }
        }
        return out;
    }

    /** Assigns a free container to an item without storing anything (used for JEI drags). */
    public static void assignGhost(ItemStack item) {
        send(Action.ASSIGN_GHOST, item);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (cellAt(mouseX, mouseY, Integer.MAX_VALUE) != -2 || isOverBar(mouseX, mouseY)) {
            scrollRow = Mth.clamp(scrollRow - (int) Math.signum(scrollY), 0, maxScroll(cells().size()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private boolean isOverBar(double mx, double my) {
        return mx >= leftPos + BAR_X && mx < leftPos + BAR_X + 12 && my >= topPos + GRID_Y && my < topPos + GRID_Y + ROWS * 18;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (dev.concord.client.ui.TitleEdit.key(keyCode, scanCode, modifiers)) return true;
        // While typing a search, keys go to the box (so E doesn't close the screen). Escape still closes.
        if (search.isFocused() && keyCode != 256) {
            return search.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int mods) {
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
