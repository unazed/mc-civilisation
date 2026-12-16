package dev.concord.client;

import dev.concord.client.ui.Table;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.PenViewPayload;
import dev.concord.network.PenViewPayload.Row;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A pen (WorkedScreen): what's wrong with its fence, if anything (Show gaps outlines them in the
 * world), and its herd: each kind of animal on its ground, grown and young.
 */
public class PenScreen extends WorkedScreen {
    private PenViewPayload view;
    private Button show;

    private final Table<Row> herd = new Table<Row>(Row::kind)
            .unselectable()
            .empty(Component.translatable("concord.screen.pen.no_animals"))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.animal"), 0,
                    r -> Component.translatable("concord.animal." + r.kind()).getString()))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.have"), 50, r -> String.valueOf(r.have())).right())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.pen.col.young"), 50, r -> String.valueOf(r.young()))
                    .colour(r -> r.young() > 0 ? WHITE : GREY).right());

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
        if (show != null) show.active = !view.gaps().isEmpty();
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
        return switch (view.state()) {
            case "open" -> view.gaps().isEmpty() ? Component.translatable("concord.screen.pen.problem.unfenced")
                    : Component.translatable("concord.screen.pen.problem.open", view.gaps().size());
            case "none" -> Component.translatable("concord.screen.pen.problem.none");
            default -> null;
        };
    }

    @Override
    protected List<Tab> own() {
        herd.setRows(view.rows());
        return List.of(new Tab("herd", Component.translatable("concord.screen.pen.herd"),
                line(() -> view.state().equals("pen") ? Component.translatable("concord.screen.pen.ground", view.ground()) : null, GREY),
                table(herd)));
    }

    @Override
    protected Tab workers() {
        return null;
    }

    @Override
    protected FarmViewPayload.Sharing sharing() {
        return null;
    }

    @Override
    protected Button second() {
        show = dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.pen.show_gaps"), b -> {
            ClientState.highlight(view.gaps(), true);
            onClose();
        }).bounds(0, 0, 150, 20).build();
        show.active = !view.gaps().isEmpty();
        return show;
    }
}
