package dev.concord.client;

import dev.concord.client.admin.Admin;
import dev.concord.client.admin.BuildingsPage;
import dev.concord.client.admin.JobsPage;
import dev.concord.client.admin.OverviewPage;
import dev.concord.client.admin.PeoplePage;
import dev.concord.client.admin.PoliciesPage;
import dev.concord.client.admin.ResearchPage;
import dev.concord.client.admin.SummaryPage;
import dev.concord.client.admin.TimetablesPage;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.ShellScreen;
import dev.concord.client.ui.Sidebar;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The administration menu: the colony's pages, then each settlement's (summary, people, jobs,
 * buildings, logistics, policies) in the sidebar. Remembers the open page between visits.
 * <p>
 * The server builds the snapshot for the page that's open (sim/AdminPages): every settlement in
 * brief, plus what that page needs of its own. Moving to a page the snapshot doesn't cover asks for
 * it and moves once it's here, so a page never shows without its data.
 */
public class AdminScreen extends ShellScreen {
    private static String lastPath = Admin.overview();
    private AdminSnapshotPayload snapshot;
    private int ticks;
    /** A page asked for and not moved to yet (its data is on its way), and the focus to open it with. */
    private String pending, pendingFocus;

    public AdminScreen(AdminSnapshotPayload snapshot) {
        super(Component.translatable("concord.screen.admin.title"), lastPath);
        this.snapshot = snapshot;
        // With several settlements, only the capital starts unfolded.
        if (snapshot.settlements().size() > 1) {
            for (SettlementView s : snapshot.settlements()) {
                if (!s.summary().capital() && !lastPath.startsWith(s.summary().id().toString())) sidebar.fold(s.summary().id().toString());
            }
        }
    }

    /** The page the menu opens on. */
    public static String lastPath() {
        return lastPath;
    }

    /** Whether a snapshot has everything the page at path shows. */
    public static boolean covers(AdminSnapshotPayload snapshot, String path) {
        if (path == null || !snapshot.hasColony() || dev.concord.sim.AdminPages.covers(snapshot.page(), path)) return true;
        // A page of a settlement that's gone isn't shown at all (the menu falls back to the first page).
        UUID id = dev.concord.sim.AdminPages.of(path).settlement();
        return snapshot.settlements().stream().noneMatch(s -> s.summary().id().equals(id));
    }

    /**
     * New data from the server: keep the page and its state; rebuild the widgets only if they'd
     * change. Moves to the page waiting for it once it covers that; one that doesn't cover the
     * open page (the answer to a request since overtaken) is dropped, as one that does follows.
     */
    public void update(AdminSnapshotPayload snapshot) {
        if (pending != null && covers(snapshot, pending)) {
            this.snapshot = snapshot;
            String to = pending, focus = pendingFocus;
            pending = null;
            pendingFocus = null;
            super.navigate(to, focus);
            return;
        }
        if (!covers(snapshot, path())) return;
        String before = shapeKey();
        this.snapshot = snapshot;
        dataChanged(before);
    }

    @Override
    public void navigate(String path, String focus) {
        if (covers(snapshot, path)) {
            pending = null;
            pendingFocus = null;
            super.navigate(path, focus);
        } else {
            pending = path;
            pendingFocus = focus;
        }
        ClientState.refreshAdmin(pending != null ? pending : path());
    }

    /** Opens a villager's profile: their settlement's People page, them picked, on Summary. */
    public void profile(UUID settlement, UUID villager) {
        dev.concord.client.admin.PeoplePage.showSummary();
        sidebar.unfold(settlement.toString());
        navigate(Admin.page(settlement, "people"), villager.toString());
    }

    @Override
    protected List<Sidebar.Node> tree() {
        List<Sidebar.Node> out = new ArrayList<>();
        if (!snapshot.hasColony()) return out;
        out.add(Sidebar.Node.group("colony", Component.literal(snapshot.colonyName())));
        out.add(Sidebar.Node.page(Admin.overview(), Component.translatable("concord.screen.admin.tab.overview"), "colony"));
        out.add(Sidebar.Node.page(Admin.research(), Component.translatable("concord.screen.admin.tab.research"), "colony"));
        if (snapshot.timetables().unlocked()) {
            out.add(Sidebar.Node.page(Admin.timetables(), Component.translatable("concord.screen.admin.tab.timetables"), "colony"));
        }
        out.add(Sidebar.Node.action(Component.translatable("concord.screen.admin.tab.map"), "colony", () -> {
            onClose();
            ConcordClient.openMap();
        }));
        for (SettlementView s : snapshot.settlements()) {
            String g = s.summary().id().toString();
            out.add(Sidebar.Node.group(g, Component.literal(Admin.name(s))));
            for (String p : new String[]{"summary", "people", "jobs", "wages", "market", "buildings", "logistics", "policies"}) {
                Component label = p.equals("people")
                        ? Component.translatable("concord.screen.admin.page.people", s.villagers().size())
                        : Component.translatable("concord.screen.admin.page." + p);
                out.add(Sidebar.Node.page(Admin.page(s.summary().id(), p), label, g));
            }
        }
        return out;
    }

    @Override
    protected Page createPage(String path) {
        if (path.equals(Admin.overview())) return new OverviewPage(() -> snapshot);
        if (path.equals(Admin.research())) return new ResearchPage(() -> snapshot);
        if (path.equals(Admin.timetables())) return new TimetablesPage(() -> snapshot);
        int slash = path.indexOf('/');
        UUID id = UUID.fromString(path.substring(0, slash));
        return switch (path.substring(slash + 1)) {
            case "summary" -> new SummaryPage(() -> snapshot, id, this);
            case "people" -> new PeoplePage(() -> snapshot, id);
            case "jobs" -> new JobsPage(() -> snapshot, id);
            case "wages" -> new dev.concord.client.admin.WagesPage(() -> snapshot, id);
            case "market" -> new dev.concord.client.admin.MarketPage(() -> snapshot, id);
            case "buildings" -> new BuildingsPage(() -> snapshot, id);
            case "logistics" -> new dev.concord.client.admin.LogisticsPage(() -> snapshot, id);
            case "policies" -> new PoliciesPage(() -> snapshot, id);
            default -> null;
        };
    }

    @Override
    protected void footer(int y) {
        int bw = 96;
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose()).bounds(width / 2 - bw / 2, y, bw, 20).build());
    }

    @Override
    protected void renderEmpty(GuiGraphics g) {
        g.drawCenteredString(font, Component.translatable("concord.screen.admin.no_colony"), width / 2, 60, Admin.GREY);
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refreshAdmin(pending != null ? pending : path());
    }

    @Override
    public void removed() {
        dev.concord.client.ui.TitleEdit.stop();
        if (path() != null) lastPath = path();
        ClientState.closed("admin", net.minecraft.core.BlockPos.ZERO);
    }
}
