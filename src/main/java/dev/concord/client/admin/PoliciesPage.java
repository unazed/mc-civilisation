package dev.concord.client.admin;

import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.SetPolicyPayload;
import dev.concord.sim.Policies;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's policies, each a button cycling its options, and copying them to every settlement. */
public final class PoliciesPage implements Page {
    /** How long "apply to all" waits for its confirming second click. */
    private static final long CONFIRM_MS = 4000;
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private long confirmUntil;
    private boolean confirmShown;

    public PoliciesPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
    }

    @Override
    public String widgetKey() {
        // The confirm prompt lapsing changes the button, so it's part of the key.
        boolean confirming = System.currentTimeMillis() < confirmUntil;
        return settlement(data, id).map(s -> s.policies().toString()).orElse("") + confirming + data.get().settlements().size();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        int y = a.y() + 20;
        for (Policies.Policy p : Policies.ALL) {
            String chosen = s.policy(p.id());
            ui.add(Button.builder(Component.translatable("concord.policy." + p.id() + "." + chosen), b -> {
                int i = p.options().indexOf(chosen);
                String next = p.options().get((i + 1) % p.options().size());
                PacketDistributor.sendToServer(new SetPolicyPayload(id, p.id(), next, false));
            }).bounds(a.right() - 150, y, 150, 20).build());
            y += 44;
        }
        confirmShown = System.currentTimeMillis() < confirmUntil;
        Component label = confirmShown
                ? Component.translatable("concord.screen.admin.apply_all_confirm", data.get().settlements().size()).withStyle(ChatFormatting.RED)
                : Component.translatable("concord.screen.admin.apply_all");
        Button apply = ui.add(Button.builder(label, b -> {
            if (System.currentTimeMillis() < confirmUntil) {
                confirmUntil = 0;
                PacketDistributor.sendToServer(new SetPolicyPayload(id, "", "", true));
            } else {
                confirmUntil = System.currentTimeMillis() + CONFIRM_MS;
            }
            ui.rebuild();
        }).bounds(a.x(), y + 4, Math.min(a.w(), 320), 20).build());
        apply.active = data.get().settlements().size() > 1;
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        if (confirmShown && System.currentTimeMillis() >= confirmUntil) ui.rebuild(); // let the prompt lapse
        var font = ui.font();
        g.drawString(font, name(s), a.x(), a.y(), GOLD);
        int y = a.y() + 20;
        for (Policies.Policy p : Policies.ALL) {
            String chosen = s.policy(p.id());
            g.drawString(font, Component.translatable("concord.policy." + p.id()), a.x(), y + 6, WHITE);
            int dy = y + 24;
            for (FormattedCharSequence line : font.split(Component.translatable("concord.policy." + p.id() + "." + chosen + ".desc"), a.w())) {
                g.drawString(font, line, a.x(), dy, GREY);
                dy += 10;
            }
            y += 44;
        }
    }
}
