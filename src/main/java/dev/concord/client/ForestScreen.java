package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Table;
import dev.concord.network.ForestPayload;
import dev.concord.network.ForestViewPayload;
import dev.concord.network.ForestViewPayload.Stands;
import dev.concord.network.ForestViewPayload.Tree;
import dev.concord.network.StaffView.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * A forester's lodge (WorkedScreen): Trees (each species' share of the stands, in steps, and whether
 * it's coppiced or felled; conifers are fell only), Stands by species (saplings, stools growing
 * back, and what's ready to cut; hover for the rest), its foresters, and how it shares out what it cuts.
 */
public class ForestScreen extends WorkedScreen {
    private ForestViewPayload view;

    private final Table<Tree> trees = new Table<Tree>(Tree::sapling)
            .unselectable()
            .column(Table.Column.<Tree>cells(Component.translatable("concord.screen.forest.col.species"), 0,
                    t -> Cell.item(stack(t.sapling()), species(t.sapling()), t.percent() > 0 ? WHITE : GREY)))
            .column(Table.Column.<Tree>cells(Component.translatable("concord.screen.forest.col.share"), 64,
                    t -> Cell.stepper(t.percent() + "%", WHITE, (dir, big) -> send("share", t.sapling(), dir))).centre())
            .column(Table.Column.<Tree>cells(Component.translatable("concord.screen.forest.col.cut"), 90,
                    t -> !t.coppices() ? Cell.text(label("concord.screen.forest.fell_only"), DIM)
                            : Cell.link(label(t.coppiced() ? "concord.screen.forest.coppice" : "concord.screen.forest.fell"), LINK,
                            () -> send("coppice", t.sapling(), 0)))
                    .tip(t -> List.of(Component.translatable(!t.coppices() ? "concord.screen.forest.tip.fell_only"
                            : t.coppiced() ? "concord.screen.forest.tip.coppice" : "concord.screen.forest.tip.fell").withColor(GREY))));

    private final Table<Worker> workers = staffTable(true);
    private final Table<dev.concord.network.StaffView.Choice> tools = toolTable();

    private final Table<Stands> stands = new Table<Stands>(Stands::sapling)
            .unselectable()
            .column(Table.Column.<Stands>cells(Component.translatable("concord.screen.forest.col.species"), 0,
                    s -> s.sapling().isEmpty() ? Cell.text(label("concord.screen.forest.empty"), GREY)
                            : Cell.item(stack(s.sapling()), species(s.sapling()), WHITE)))
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.stands"), 50, s -> String.valueOf(s.stands())).right())
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.saplings"), 56, s -> count(s, s.saplings()))
                    .colour(s -> GREY).right())
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.growing"), 56, s -> count(s, s.growing()))
                    .colour(s -> GREY).right()
                    .headerTip(List.of(Component.translatable("concord.screen.forest.tip.growing").withColor(GREY))))
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.ready"), 50, s -> count(s, s.ready()))
                    .colour(s -> s.ready() > 0 ? WHITE : GREY).right()
                    .tip(s -> s.sapling().isEmpty() ? List.of() : List.of(Component.translatable("concord.screen.forest.tip.ready").withColor(GREY))));

    public ForestScreen(ForestViewPayload view) {
        super(Component.translatable("block.concord.forester_lodge"));
        this.view = view;
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(ForestViewPayload view) {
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
        return "concord.screen.forest.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.lodge";
    }

    @Override
    protected String refreshKey() {
        return "forest";
    }

    @Override
    protected Component problem() {
        return view.problem().key().isEmpty() ? null : Component.translatable("concord.screen.forest.problem." + view.problem().key());
    }

    @Override
    protected List<Tab> own() {
        trees.setRows(view.body().trees());
        stands.setRows(view.body().stands());
        return List.of(new Tab("trees", Component.translatable("concord.screen.forest.trees"), table(trees)),
                new Tab("stands", Component.translatable("concord.screen.forest.stands", standCount()),
                        line(() -> view.problem().unreachable() <= 0 ? null
                                : Component.translatable("concord.screen.forest.tip.unreachable", view.problem().unreachable()), GREY),
                        table(stands)));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.body().staff().workers());
        tools.setRows(view.body().staff().tools());
        return new Tab("workers", Component.translatable("concord.screen.forest.workers", view.body().staff().workers().size(), view.body().staff().wanted()),
                table(workers), table(tools));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return view.sharing();
    }

    @Override
    protected String selfKey() {
        return "concord.screen.forest.share.self";
    }

    private static ItemStack stack(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(at));
    }

    /** "Oak", from the sapling's id. */
    private static String species(String sapling) {
        String path = sapling.substring(sapling.indexOf(':') + 1).replace("_sapling", "");
        return Component.translatable("concord.species." + path).getString();
    }

    private static String count(Stands s, int n) {
        return s.sapling().isEmpty() ? "" : String.valueOf(n);
    }

    private static String label(String key) {
        return Component.translatable(key).getString();
    }

    private void send(String action, String sapling, int step) {
        PacketDistributor.sendToServer(new ForestPayload(view.pos(), action, sapling, step));
    }

    private int standCount() {
        int n = 0;
        for (Stands s : view.body().stands()) n += s.stands();
        return n;
    }
}
