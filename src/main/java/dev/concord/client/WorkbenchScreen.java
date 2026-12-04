package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Tree;
import dev.concord.network.BuildPayload;
import dev.concord.network.WorkbenchViewPayload;
import dev.concord.network.WorkbenchViewPayload.Need;
import dev.concord.network.WorkbenchViewPayload.Option;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The Workbench: what it makes, in groups by system (buildings, machines, power, heat, water, tools)
 * that fold, one row each: its icon and name, its materials as need (have) against the stockpiles,
 * and Make once it's researched and affordable (else what it needs). In a group, what can be made
 * now comes first, then what's short, then what's locked. A search box filters by name and opens
 * every group with a match. Refreshes every second.
 */
public class WorkbenchScreen extends KitScreen {
    private static final int TOP = 46, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070,
            RED = 0xFFFF6060, GREEN = 0xFF80E080;
    /** Which groups are folded, kept for the session. */
    private static final Folds FOLDS = Folds.closed();

    private WorkbenchViewPayload view;
    private EditBox search;
    private int ticks;
    /** How many each group shows, as last listed. */
    private final java.util.Map<String, Integer> counts = new java.util.HashMap<>();

    private final Table<Tree.Row<String, Option>> table = new Table<Tree.Row<String, Option>>(Tree.Row::key)
            .headerless().unselectable().rowHeight(18)
            .column(Table.Column.<Tree.Row<String, Option>>cells(Component.empty(), 140, this::name))
            .column(Table.Column.<Tree.Row<String, Option>>cells(Component.empty(), 0, this::materials))
            .column(Table.Column.<Tree.Row<String, Option>>cells(Component.empty(), 70, this::action).right());

    public WorkbenchScreen(WorkbenchViewPayload view) {
        super(Component.translatable("block.concord.workbench"));
        this.view = view;
    }

    public net.minecraft.core.BlockPos pos() {
        return view.workbench();
    }

    public void update(WorkbenchViewPayload view) {
        this.view = view;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("workbench", view.workbench());
    }

    @Override
    public void removed() {
        ClientState.closed("workbench", view.workbench());
    }

    private int panel() {
        return Math.min(width - 20, 500);
    }

    private int left() {
        return (width - panel()) / 2;
    }

    private Rect area() {
        return new Rect(left(), TOP, panel(), height - 40 - TOP);
    }

    @Override
    protected void init() {
        String was = search == null ? "" : search.getValue();
        search = new EditBox(font, left(), 26, 160, 14, Component.translatable("concord.screen.workbench.search"));
        search.setHint(Component.translatable("concord.screen.workbench.search").withStyle(ChatFormatting.GRAY));
        search.setValue(was);
        addRenderableWidget(search);
        addRenderableWidget(FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 50, height - 28, 100, 20).build());
    }

    private String query() {
        return search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
    }

    /** 0 makeable now, 1 short of something, 2 locked: the order within a group. */
    private static int rank(Option o) {
        return !o.unlocked() ? 2 : o.affordable() ? 0 : 1;
    }

    private List<Tree.Row<String, Option>> rows() {
        String q = query();
        List<String> groups = new ArrayList<>();
        java.util.Map<String, List<Option>> in = new java.util.LinkedHashMap<>();
        for (String g : dev.concord.settlement.Construction.GROUPS) in.put(g, new ArrayList<>());
        for (Option o : view.options()) {
            if (!q.isEmpty() && !o.icon().getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
            in.computeIfAbsent(o.group(), k -> new ArrayList<>()).add(o);
        }
        counts.clear();
        in.forEach((g, list) -> {
            counts.put(g, list.size());
            list.sort(Comparator.comparingInt(WorkbenchScreen::rank)); // stable: the recipe order within a rank
            if (!list.isEmpty()) groups.add(g);
        });
        // Searching, every group with a match is open.
        return Tree.rows(groups, g -> g, in::get, q.isEmpty() ? FOLDS : Folds.open());
    }

    private Cell name(Tree.Row<String, Option> r) {
        if (r.isGroup()) {
            String label = Component.translatable("concord.screen.workbench.group." + r.group()).getString()
                    + " (" + counts.getOrDefault(r.group(), 0) + ")";
            return query().isEmpty() ? Cell.expander(FOLDS, r.group(), label, GOLD) : Cell.text("▾ " + label, GOLD);
        }
        Option o = r.child();
        return Cell.item(o.icon(), o.icon().getHoverName().getString(), o.unlocked() ? WHITE : GREY);
    }

    private Cell materials(Tree.Row<String, Option> r) {
        if (r.isGroup()) return Cell.text("", GREY);
        Option o = r.child();
        MutableComponent line = Component.empty();
        boolean first = true;
        for (Need n : o.needs()) {
            if (!first) line.append(Component.literal(" · ").withColor(DIM));
            first = false;
            int colour = !o.unlocked() ? DIM : n.have() >= n.count() ? GREEN : RED;
            line.append(Component.literal(n.count() + " ").append(Component.translatable(n.label()))
                    .append(" (" + n.have() + ")").withColor(colour));
        }
        return Cell.rich(line, WHITE);
    }

    private Cell action(Tree.Row<String, Option> r) {
        if (r.isGroup()) return Cell.text("", GREY);
        Option o = r.child();
        if (!o.unlocked()) {
            return Cell.text(Component.translatable("concord.screen.workbench.needs_tech",
                    Component.translatable("concord.tech." + o.tech())).getString(), DIM);
        }
        String make = Component.translatable("concord.screen.workbench.make").getString();
        if (!o.affordable()) return Cell.text(make, DIM);
        return Cell.link(make, Cell.LINK, () -> PacketDistributor.sendToServer(new BuildPayload(view.workbench(), o.block())));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left(), w = panel();
        g.fill(left - 10, 4, left + w + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, w + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + w + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        g.drawCenteredString(font, Component.translatable("concord.screen.workbench.title", view.settlement()), width / 2, 12, GOLD);
        table.setRows(rows());
        table.render(g, this, area());
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        return table.click(this, area(), x, y, button);
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        return table.scroll(area(), x, y, amount);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        // While typing a search, keys go to the box (so E doesn't close the screen). Escape still closes.
        if (search != null && search.isFocused() && key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            return search.keyPressed(key, scan, mods) || true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
