package dev.concord.client;

import dev.concord.client.ui.Table;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.PenViewPayload;
import dev.concord.sim.Husbandry;
import dev.concord.network.PenViewPayload.Row;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A pen (WorkedScreen): what's wrong with its fence, if anything (Show gaps outlines them in the
 * world), its pasture and its trough, and its herd: each kind of animal on its ground, grown and
 * young, and how well fed (hover: what it eats).
 */
public class PenScreen extends WorkedScreen {
    private PenViewPayload view;
    private Button show;
    private static final int SHORT = 0xFFE0C060, HUNGRY = 0xFFFF6060;
    private final Table<dev.concord.network.StaffView.Worker> workers = staffTable();

    private final Table<Row> herd = new Table<Row>(Row::kind)
            .unselectable()
            .empty(Component.translatable("concord.screen.pen.no_animals"))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.animal"), 0,
                    r -> animal(r.kind()).getString()))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.have"), 50, r -> String.valueOf(r.have())).right())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.young"), 50, r -> String.valueOf(r.young()))
                    .colour(r -> r.young() > 0 ? WHITE : GREY).right())
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.pen.col.keep"), 70,
                    r -> dev.concord.client.ui.Cell.stepper(String.valueOf(r.keep() == Husbandry.AS_IS ? r.have() + r.young() : r.keep()),
                            r.keep() == Husbandry.AS_IS ? GREY : WHITE, (dir, big) -> net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                                    new dev.concord.network.PenPayload(pos(), r.kind(), big ? dir * 5 : dir))))
                    .tip(r -> List.of(Component.translatable(r.keep() == Husbandry.AS_IS ? "concord.screen.pen.tip.keep_unset" : "concord.screen.pen.tip.keep"))).centre())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.fed"), 60,
                    r -> Component.translatable("concord.screen.pen.fed." + Husbandry.fedness(r.fed())).getString())
                    .colour(r -> switch (Husbandry.fedness(r.fed())) {
                        case "well" -> WHITE;
                        case "short" -> SHORT;
                        default -> HUNGRY;
                    })
                    .tip(PenScreen::eats).right())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.gives"), 100, PenScreen::gives)
                    .colour(r -> r.gives().what().isEmpty() || !Husbandry.fedness(r.fed()).equals("well") ? GREY : WHITE)
                    .tip(r -> r.gives().what().isEmpty() || Husbandry.fedness(r.fed()).equals("well") ? List.of()
                            : List.of(Component.translatable("concord.screen.pen.tip.underfed"))).right());

    /** A kind's name: one of the four's, or its entity's own. */
    private static Component animal(String kind) {
        net.minecraft.resources.ResourceLocation at = Husbandry.byId(kind) != null ? null : net.minecraft.resources.ResourceLocation.tryParse(kind);
        return at == null ? Component.translatable("concord.animal." + kind)
                : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(at).getDescription();
    }

    /** "Milk 3 a day", or a dash: nothing (a pig, the young, or they're not well fed). */
    private static String gives(Row r) {
        if (r.gives().what().isEmpty() || !Husbandry.fedness(r.fed()).equals("well")) return "\u2014";
        double d = r.gives().daily();
        String n = d == Math.rint(d) ? String.valueOf((long) d) : String.format(java.util.Locale.ROOT, "%.1f", d);
        return Component.translatable("concord.screen.pen.gives." + r.gives().what(), n).getString();
    }

    /** What a kind eats and how much of it it's getting. */
    private static List<Component> eats(Row r) {
        net.minecraft.network.chat.MutableComponent fodder = Component.empty();
        for (int i = 0; i < r.diet().fodder().size(); i++) {
            if (i > 0) fodder.append(", ");
            fodder.append(ClientState.goodName(r.diet().fodder().get(i)));
        }
        String daily = r.diet().daily() == Math.rint(r.diet().daily()) ? String.valueOf((long) r.diet().daily())
                : String.format(java.util.Locale.ROOT, "%.1f", r.diet().daily());
        return List.of(Component.translatable(r.diet().grazes() ? "concord.screen.pen.tip.grazes" : "concord.screen.pen.tip.eats", daily, fodder),
                Component.translatable("concord.screen.pen.tip.getting", Math.round(r.fed() * 100)).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    private Component pasture() {
        if (!view.body().state().equals("pen")) return null;
        return view.feed().winter() ? Component.translatable("concord.screen.pen.pasture_winter", view.body().ground())
                : Component.translatable("concord.screen.pen.pasture", view.feed().grass(), view.body().ground());
    }

    private Component fodder() {
        if (view.body().rows().isEmpty()) return null;
        net.minecraft.network.chat.MutableComponent held = Component.empty();
        for (dev.concord.network.FarmViewPayload.Held h : view.feed().trough()) {
            if (!held.getSiblings().isEmpty()) held.append(", ");
            held.append(h.count() + " ").append(ClientState.goodName(h.item()));
        }
        return view.feed().trough().isEmpty() ? Component.translatable("concord.screen.pen.fodder_none", view.feed().holds())
                : Component.translatable("concord.screen.pen.fodder", held, view.feed().holds());
    }

    public PenScreen(PenViewPayload view) {
        super(Component.translatable("block.concord.pen"));
        this.view = view;
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(PenViewPayload view) {
        this.view = view;
    }

    @Override
    protected String name() {
        return view.place().name();
    }

    @Override
    protected String settlement() {
        return view.place().settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.pen.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.pen";
    }

    @Override
    protected String refreshKey() {
        return "pen";
    }

    @Override
    protected Component problem() {
        return switch (view.body().state()) {
            case "open" -> view.body().gaps().isEmpty() ? Component.translatable("concord.screen.pen.problem.unfenced")
                    : Component.translatable("concord.screen.pen.problem.open", view.body().gaps().size());
            case "none" -> Component.translatable("concord.screen.pen.problem.none");
            case "way_out" -> Component.translatable("concord.screen.pen.problem.way_out");
            default -> view.feed().wants().isEmpty() ? null : Component.translatable("concord.screen.pen.problem." + view.feed().wants());
        };
    }

    @Override
    protected List<Tab> own() {
        herd.setRows(view.body().rows());
        return List.of(new Tab("herd", Component.translatable("concord.screen.pen.herd"),
                line(this::pasture, GREY), line(this::fodder, GREY), table(herd)));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.pen.workers", view.staff().workers().size(), view.staff().wanted()), table(workers));
    }

    @Override
    protected FarmViewPayload.Sharing sharing() {
        return view.sharing();
    }

    @Override
    protected String selfKey() {
        return "concord.screen.pen.share.self";
    }

    @Override
    protected Button second() {
        show = dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.pen.show_gaps"), b -> {
            ClientState.highlight(view.body().gaps(), true);
            onClose();
        }).bounds(0, 0, 150, 20).build();
        return show;
    }

    @Override
    protected boolean secondShown() {
        return !view.body().gaps().isEmpty();
    }
}
