package dev.concord.client.admin;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.SetPolicyPayload;
import dev.concord.sim.Policies;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * A settlement's policies as a list: each a name, its choice (a dropdown) and what that choice
 * does. Copying them to every settlement is a button kept at the bottom of the page, under the list.
 */
public final class PoliciesPage implements Page {
    /** How long "apply to all" waits for its confirming second click. */
    private static final long CONFIRM_MS = 4000;
    private static final int BUTTON_H = 20;
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private long confirmUntil;
    private boolean confirmShown;
    private final Table<Policies.Policy> list = new Table<Policies.Policy>(Policies.Policy::id).form().rowHeight(14)
            .column(new Table.Column<Policies.Policy>(Component.empty(), 110, p -> Component.translatable("concord.policy." + p.id()).getString())
                    .colour(p -> WHITE))
            .column(Table.Column.<Policies.Policy>cells(Component.empty(), 90, this::choice))
            .column(new Table.Column<Policies.Policy>(Component.empty(), 0, this::describe).colour(p -> GREY));

    public PoliciesPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
    }

    private String chosen(Policies.Policy p) {
        return settlement(data, id).map(s -> s.policy(p.id())).orElse(p.defaultOption());
    }

    private Cell choice(Policies.Policy p) {
        String chosen = chosen(p);
        List<Component> options = p.options().stream().map(o -> (Component) Component.translatable("concord.policy." + p.id() + "." + o)).toList();
        return Cell.dropdown(Component.translatable("concord.policy." + p.id() + "." + chosen).getString(), LINK, options,
                p.options().indexOf(chosen), i -> PacketDistributor.sendToServer(new SetPolicyPayload(id, p.id(), p.options().get(i), false)));
    }

    private String describe(Policies.Policy p) {
        return Component.translatable("concord.policy." + p.id() + "." + chosen(p) + ".desc").getString();
    }

    /** The list's space: under the title, down to the button at the bottom. */
    private Rect listRect(Rect a) {
        return new Rect(a.x(), a.y() + ROW + 6, a.w(), Math.max(0, a.h() - ROW - 6 - BUTTON_H - 6));
    }

    @Override
    public String widgetKey() {
        // The confirm prompt lapsing changes the button, so it's part of the key.
        boolean confirming = System.currentTimeMillis() < confirmUntil;
        return "" + confirming + data.get().settlements().size();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        if (settlement(data, id).isEmpty()) return;
        confirmShown = System.currentTimeMillis() < confirmUntil;
        Component label = confirmShown
                ? Component.translatable("concord.screen.admin.apply_all_confirm", data.get().settlements().size()).withStyle(ChatFormatting.RED)
                : Component.translatable("concord.screen.admin.apply_all");
        Button apply = ui.add(FlatButton.of(label, b -> {
            if (System.currentTimeMillis() < confirmUntil) {
                confirmUntil = 0;
                PacketDistributor.sendToServer(new SetPolicyPayload(id, "", "", true));
            } else {
                confirmUntil = System.currentTimeMillis() + CONFIRM_MS;
            }
            ui.rebuild();
        }).bounds(a.x(), a.bottom() - BUTTON_H, Math.min(a.w(), 320), BUTTON_H).build());
        apply.active = data.get().settlements().size() > 1;
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        if (confirmShown && System.currentTimeMillis() >= confirmUntil) ui.rebuild(); // let the prompt lapse
        g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD);
        list.setRows(Policies.ALL);
        list.render(g, ui, listRect(a));
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        return list.click(ui, listRect(a), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return list.scroll(listRect(a), x, y, amount);
    }
}
