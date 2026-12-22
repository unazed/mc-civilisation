package dev.concord.client;

import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.ClaimsPayload;
import dev.concord.network.DebugPathPayload;
import dev.concord.network.DebugShowPayload;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.HighlightPayload;
import dev.concord.network.HouseViewPayload;
import dev.concord.network.MarksPayload;
import dev.concord.network.OpenFoundingScreenPayload;
import dev.concord.network.StockpileViewPayload;
import dev.concord.network.StructureInfoPayload;
import net.minecraft.client.Minecraft;

/** Entry points called from network handlers. Only ever loaded on the client. */
public final class ClientHooks {
    private ClientHooks() {
    }

    public static void openFounding(OpenFoundingScreenPayload payload) {
        Minecraft.getInstance().setScreen(new FoundingScreen(payload));
    }

    /** The villager the next admin snapshot should open on (see AdminFocusPayload), or null. */
    private static dev.concord.network.AdminFocusPayload focus;

    public static void onAdminFocus(dev.concord.network.AdminFocusPayload payload) {
        focus = payload;
    }

    public static void journal(dev.concord.network.JournalPayload payload) {
        JournalScreen.got(payload);
    }

    /** Opens the admin menu, or refreshes it in place (keeping the tab) if it's already open. */
    public static void openAdmin(AdminSnapshotPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientState.names(payload);
        dev.concord.network.AdminFocusPayload on = focus;
        focus = null;
        if (mc.screen instanceof AdminScreen open) {
            open.update(payload);
            if (on != null) open.profile(on.settlement(), on.villager());
        } else if (on != null) {
            AdminScreen screen = new AdminScreen(payload);
            mc.setScreen(screen);
            screen.profile(on.settlement(), on.villager());
        } else if (!ClientState.lateRefresh("admin", net.minecraft.core.BlockPos.ZERO)) {
            // Built for another page than the one the menu opens on: ask for that one, and open with it.
            if (AdminScreen.covers(payload, AdminScreen.lastPath())) mc.setScreen(new AdminScreen(payload));
            else ClientState.refreshAdmin(AdminScreen.lastPath());
        }
    }

    /** Opens the debug villager editor, or refreshes it if it's open on that villager. */
    public static void openVillagerDebug(dev.concord.network.VillagerDebugPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof VillagerDebugScreen open && open.villager().equals(payload.header().id())) {
            open.update(payload);
        } else if (payload.header().opening()) {
            mc.setScreen(new VillagerDebugScreen(payload));
        }
    }

    public static void openHouse(HouseViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof HouseScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("house", payload.pos())) {
            mc.setScreen(new HouseScreen(payload));
        }
    }

    /** Opens the Workbench, or refreshes it in place after building something. */
    public static void openWorkbench(dev.concord.network.WorkbenchViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof WorkbenchScreen open && open.pos().equals(payload.workbench())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("workbench", payload.workbench())) {
            mc.setScreen(new WorkbenchScreen(payload));
        }
    }

    public static void openFarm(FarmViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof FarmScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("farm", payload.pos())) {
            mc.setScreen(new FarmScreen(payload));
        }
    }

    public static void openWorkshop(dev.concord.network.WorkshopViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof WorkshopScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("workshop", payload.pos())) {
            mc.setScreen(new WorkshopScreen(payload));
        }
    }

    public static void openSource(dev.concord.network.SourceViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof SourceScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("source", payload.pos())) {
            mc.setScreen(new SourceScreen(payload));
        }
    }

    public static void openTestBench(dev.concord.network.TestBenchViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TestBenchScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("test", payload.pos())) {
            mc.setScreen(new TestBenchScreen(payload));
        }
    }

    /** Stored for whatever shows it; the thermometer's popup opens only when asked to (a refresh doesn't). */
    public static void onHeatReading(dev.concord.network.HeatReadingPayload payload) {
        ClientState.setHeat(payload);
        Minecraft mc = Minecraft.getInstance();
        int kind = payload.kind();
        if (!payload.open()) return;
        if (kind == dev.concord.network.HeatReadingPayload.WELL) {
            if (!(mc.screen instanceof WellScreen open && open.pos().equals(payload.pos()))) mc.setScreen(new WellScreen(payload.pos()));
        } else if (kind == dev.concord.network.HeatReadingPayload.ENGINE) {
            if (!(mc.screen instanceof EngineScreen open && open.pos().equals(payload.pos()))) mc.setScreen(new EngineScreen(payload.pos()));
        } else if (kind == dev.concord.network.HeatReadingPayload.CONDENSER) {
            if (!(mc.screen instanceof CondenserScreen open && open.pos().equals(payload.pos()))) mc.setScreen(new CondenserScreen(payload.pos()));
        } else if (kind == dev.concord.network.HeatReadingPayload.BOILER) {
            if (!(mc.screen instanceof BoilerScreen open && open.pos().equals(payload.pos()))) mc.setScreen(new BoilerScreen(payload.pos()));
        } else if (kind == dev.concord.network.HeatReadingPayload.TANK) {
            if (!(mc.screen instanceof TankScreen open && open.pos().equals(payload.pos()))) mc.setScreen(new TankScreen(payload.pos()));
        } else if (!(mc.screen instanceof ThermometerScreen open && open.pos().equals(payload.pos()) && open.kind() == kind)) {
            mc.setScreen(new ThermometerScreen(payload.pos(), kind));
        }
    }

    public static void openMine(dev.concord.network.MineViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof MineScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("mine", payload.pos())) {
            mc.setScreen(new MineScreen(payload));
        }
    }

    public static void openForest(dev.concord.network.ForestViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ForestScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("forest", payload.pos())) {
            mc.setScreen(new ForestScreen(payload));
        }
    }

    public static void openMarket(dev.concord.network.ShopViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof MarketScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("market", payload.pos())) {
            mc.setScreen(new MarketScreen(payload));
        }
    }

    public static void openPen(dev.concord.network.PenViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof PenScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("pen", payload.pos())) {
            mc.setScreen(new PenScreen(payload));
        }
    }

    public static void openClamp(dev.concord.network.ClampViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ClampScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("clamp", payload.pos())) {
            mc.setScreen(new ClampScreen(payload));
        }
    }

    public static void openKiln(dev.concord.network.KilnViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof KilnScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("kiln", payload.pos())) {
            mc.setScreen(new KilnScreen(payload));
        }
    }

    public static void openStill(dev.concord.network.StillViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TarStillScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("still", payload.pos())) {
            mc.setScreen(new TarStillScreen(payload));
        }
    }

    public static void openFurnace(dev.concord.network.SmelterViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof SmelterScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("furnace", payload.pos())) {
            mc.setScreen(new SmelterScreen(payload));
        }
    }

    public static void openBeehive(dev.concord.network.BeehiveViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof BeehiveScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("beehive", payload.pos())) {
            mc.setScreen(new BeehiveScreen(payload));
        }
    }

    public static void openGranary(dev.concord.network.GranaryViewPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof GranaryScreen open && open.pos().equals(payload.pos())) {
            open.update(payload);
        } else if (!ClientState.lateRefresh("granary", payload.pos())) {
            mc.setScreen(new GranaryScreen(payload));
        }
    }

    public static void onMarket(dev.concord.network.MarketPayload payload) {
        ClientState.market = payload;
    }

    public static void onWalkTrace(dev.concord.network.WalkTracePayload payload) {
        ClientState.trace(payload.legs());
    }

    public static void onHighlight(HighlightPayload payload) {
        ClientState.highlight(payload.blocks(), payload.red());
    }

    public static void onDepositMap(dev.concord.network.DepositMapPayload payload) {
        ClientState.deposits = payload;
        ClientState.depositFamily = payload.family();
    }

    public static void onClaims(ClaimsPayload payload) {
        if (!payload.openMap()) {
            ClientState.borders().set(payload);
            return;
        }
        ClientState.map().set(payload);
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ClaimMapScreen)) {
            mc.setScreen(new ClaimMapScreen());
            // The survey view left on from last time is for where the player was then: ask for it here.
            Survey view = Survey.of(ClientState.surveyView);
            if (view != null) view.request(payload.radius());
        }
    }

    public static void onClaimPath(dev.concord.network.ClaimPathPayload payload) {
        if (Minecraft.getInstance().screen instanceof ClaimMapScreen map) map.showPath(payload);
    }

    public static void onMarks(MarksPayload payload) {
        ClientState.setMarks(payload);
    }

    public static void onStockpileView(StockpileViewPayload payload) {
        ClientState.setStockpile(payload);
    }

    public static void onDebugShow(DebugShowPayload payload) {
        DebugView.show(payload);
    }

    public static void onDebugPath(DebugPathPayload payload) {
        DebugView.path(payload);
    }

    public static void onStructureInfo(StructureInfoPayload payload) {
        if (Minecraft.getInstance().screen instanceof ClaimMapScreen map) {
            map.showInfo(payload);
        }
    }
}
