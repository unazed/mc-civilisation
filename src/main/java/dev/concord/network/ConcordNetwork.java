package dev.concord.network;

import dev.concord.client.ClientHooks;
import dev.concord.data.ConcordData;
import dev.concord.menu.StockpileMenu;
import dev.concord.settlement.Marking;
import dev.concord.settlement.PolicyService;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Travel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ConcordNetwork {
    private static final String VERSION = "1";

    private ConcordNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);

        registrar.playToServer(FoundSettlementPayload.TYPE, FoundSettlementPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        SettlementService.found(player, payload.pos(), payload.colonyName(), payload.settlementName(), payload.settlers());
                    }
                }));

        registrar.playToServer(RequestAdminPayload.TYPE, RequestAdminPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        AdminSnapshotPayload.viewing(player, payload.page());
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(ClaimsRequestPayload.TYPE, ClaimsRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        PacketDistributor.sendToPlayer(player,
                                ClaimsPayload.around(player, at(payload.centre()), payload.radius(), payload.openMap()));
                    }
                }));

        registrar.playToServer(ClaimWantPayload.TYPE, ClaimWantPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Claims.want(player, payload.chunk());
                }));

        registrar.playToServer(ClaimPathRequestPayload.TYPE, ClaimPathRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer player)) return;
                    ClaimPathPayload path = dev.concord.settlement.Claims.path(player, payload.chunk());
                    if (path != null) PacketDistributor.sendToPlayer(player, path);
                }));
        registrar.playToClient(ClaimPathPayload.TYPE, ClaimPathPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onClaimPath(payload)));

        registrar.playToServer(DepositMapRequestPayload.TYPE, DepositMapRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player && dev.concord.settlement.Deposits.canView(player)) {
                        PacketDistributor.sendToPlayer(player, depositMap(player, payload.family(), at(payload.centre()), payload.radius()));
                    }
                }));

        registrar.playToServer(WindMapRequestPayload.TYPE, WindMapRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player && dev.concord.settlement.Deposits.canView(player)) {
                        PacketDistributor.sendToPlayer(player, windMap(player, at(payload.centre()), payload.radius()));
                    }
                }));

        registrar.playToServer(WaterMapRequestPayload.TYPE, WaterMapRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player && dev.concord.settlement.Deposits.canView(player)) {
                        dev.concord.liquid.Wells.survey(player, at(payload.centre()), payload.radius());
                    }
                }));

        registrar.playToServer(HumidityMapRequestPayload.TYPE, HumidityMapRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player && dev.concord.settlement.Deposits.canView(player)) {
                        PacketDistributor.sendToPlayer(player, dev.concord.settlement.Soils.map(player, at(payload.centre()), payload.radius()));
                    }
                }));

        registrar.playToServer(SaveMarksPayload.TYPE, SaveMarksPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        Marking.save(player);
                    }
                }));

        registrar.playToServer(TravelPayload.TYPE, TravelPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        Travel.toTownHall(player, payload.hall());
                    }
                }));

        registrar.playToServer(StockpileActionPayload.TYPE, StockpileActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player && player.containerMenu instanceof StockpileMenu menu
                            && menu.stillValid(player)) {
                        menu.handle(payload.action(), payload.item(), payload.pos());
                    }
                }));

        registrar.playToServer(JournalAskPayload.TYPE, JournalAskPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Journals.ask(player, payload.read());
                }));
        registrar.playToClient(JournalPayload.TYPE, JournalPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.journal(payload)));

        registrar.playToServer(RefreshPayload.TYPE, RefreshPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer player)
                            || !(player.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
                    // Block screens only while the player is still near the block (and it's loaded).
                    if (!level.isLoaded(payload.pos()) || player.distanceToSqr(payload.pos().getCenter()) > 16 * 16) return;
                    switch (payload.screen()) {
                        case "workbench" -> dev.concord.settlement.Construction.refresh(player, level, payload.pos());
                        case "farm" -> dev.concord.block.FarmControllerBlock.sendView(player, level, payload.pos(), true);
                        case "workshop" -> dev.concord.settlement.Workshops.sendView(player, level, payload.pos());
                        case "mine" -> dev.concord.block.MineBlock.sendView(player, level, payload.pos(), true);
                        case "forest" -> dev.concord.block.ForesterLodgeBlock.sendView(player, level, payload.pos(), true);
                        case "clamp" -> dev.concord.block.ClampStakeBlock.sendView(player, level, payload.pos(), true);
                        case "pen" -> dev.concord.block.PenBlock.sendView(player, level, payload.pos(), true);
                        case "market" -> dev.concord.settlement.Markets.sendView(player, level, payload.pos(), true);
                        case "kiln" -> dev.concord.block.KilnCrownBlock.sendView(player, level, payload.pos(), true);
                        case "beehive" -> dev.concord.block.BeehiveOvenBlock.sendView(player, level, payload.pos(), true);
                        case "furnace" -> dev.concord.settlement.Smelters.sendView(player, level, payload.pos(), true);
                        case "still" -> dev.concord.settlement.TarStills.send(player, level, payload.pos(), true);
                        case "test" -> dev.concord.power.TestBench.sendView(player, level, payload.pos());
                        case "source" -> dev.concord.block.TestSources.sendView(player, level, payload.pos());
                        case "house" -> dev.concord.block.HouseBlock.sendView(player, level, payload.pos(), true);
                        case "granary" -> dev.concord.settlement.Granary.refresh(player, level, payload.pos());
                        case "heat" -> dev.concord.heat.Heat.sendReading(player, level, payload.pos(), false);
                        case "tank" -> dev.concord.liquid.LiquidReadouts.sendTank(player, level, payload.pos(), false);
                        case "well" -> dev.concord.liquid.WellDraws.sendWell(player, level, payload.pos(), false);
                        case "boiler" -> dev.concord.steam.BoilerView.send(player, level, payload.pos(), false);
                        case "engine" -> dev.concord.steam.EngineView.send(player, level, payload.pos(), false);
                        case "condenser" -> dev.concord.steam.CondenserView.send(player, level, payload.pos(), false);
                        case "gauge" -> dev.concord.heat.Flues.sendReading(player, level, payload.pos(), false);
                        default -> {
                        }
                    }
                }));

        registrar.playToServer(GranaryActionPayload.TYPE, GranaryActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player && player.distanceToSqr(payload.granary().getCenter()) <= 16 * 16) {
                        dev.concord.settlement.Granary.adjust(player, payload.granary(), payload.item(), payload.steps());
                    }
                }));

        registrar.playToServer(WageActionPayload.TYPE, WageActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Wages.act(player, payload);
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(CoinDesignPayload.TYPE, CoinDesignPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Mint.design(player, payload);
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(MarketRequestPayload.TYPE, MarketRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.MarketHistory.send(player, payload.settlement(), payload.item());
                    }
                }));

        registrar.playToServer(LocatePayload.TYPE, LocatePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Villagers.locate(player, payload.villager(), payload.show());
                    }
                }));

        registrar.playToServer(WalkRequestPayload.TYPE, WalkRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Walking.trace(player, payload);
                    }
                }));

        registrar.playToServer(LinkPayload.TYPE, LinkPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Logistics.act(player, payload);
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(SourcePayload.TYPE, SourcePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.block.TestSources.act(player, payload);
                }));

        registrar.playToServer(TestBenchPayload.TYPE, TestBenchPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.power.TestBench.act(player, payload);
                }));

        registrar.playToServer(MinePayload.TYPE, MinePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Mines.act(player, payload);
                }));

        registrar.playToServer(SmelterPayload.TYPE, SmelterPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Smelters.act(player, payload);
                }));
        registrar.playToServer(BeehivePayload.TYPE, BeehivePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Beehives.act(player, payload);
                }));
        registrar.playToServer(StillPayload.TYPE, StillPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.TarStills.act(player, payload);
                }));

        registrar.playToServer(KilnPayload.TYPE, KilnPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Kilns.act(player, payload);
                }));

        registrar.playToServer(ShopPayload.TYPE, ShopPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Markets.act(player, payload);
                }));
        registrar.playToServer(PenPayload.TYPE, PenPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Pens.act(player, payload);
                }));

        registrar.playToServer(ForestPayload.TYPE, ForestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Forests.act(player, payload);
                }));

        registrar.playToServer(KeepPayload.TYPE, KeepPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Workshops.keep(player, payload);
                }));

        registrar.playToServer(FlowPayload.TYPE, FlowPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Workshops.edit(player, payload);
                }));

        registrar.playToServer(GroupPayload.TYPE, GroupPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.settlement.Groups.act(player, payload);
                }));

        registrar.playToServer(RulePayload.TYPE, RulePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Logistics.edit(player, payload);
                    }
                }));

        registrar.playToServer(FarmMixPayload.TYPE, FarmMixPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Planting.adjust(player, payload.farm(), payload.crop(), payload.step());
                    }
                }));

        registrar.playToServer(BuildPayload.TYPE, BuildPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Construction.build(player, payload.workbench(), payload.block());
                    }
                }));

        registrar.playToServer(ResearchActionPayload.TYPE, ResearchActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Research.act(player, payload.tech(), payload.action());
                    }
                }));

        registrar.playToServer(VillagerDebugActionPayload.TYPE, VillagerDebugActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.debug.VillagerDebug.act(player, payload);
                }));

        registrar.playToClient(VillagerDebugPayload.TYPE, VillagerDebugPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openVillagerDebug(payload)));

        registrar.playToServer(TimetableActionPayload.TYPE, TimetableActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Timetabling.act(player, payload);
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(JobActionPayload.TYPE, JobActionPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Jobs.act(player, payload.settlement(), payload.pos(), payload.villager(), payload.action());
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(RenamePayload.TYPE, RenamePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.Naming.rename(player, payload);
                        // Villagers are renamed from the admin menu: show it straight away.
                        if (!payload.villager().equals(RenamePayload.NONE)) {
                            PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                        }
                    }
                }));

        registrar.playToServer(SetPolicyPayload.TYPE, SetPolicyPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        PolicyService.handle(player, payload);
                    }
                }));

        registrar.playToServer(DisbandPayload.TYPE, DisbandPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        ConcordData data = ConcordData.get(player.server);
                        data.settlement(payload.settlement())
                                .filter(s -> data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())).orElse(false))
                                .ifPresent(s -> SettlementService.disband(player.server, s, payload.moves()));
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(StructureQueryPayload.TYPE, StructureQueryPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        dev.concord.settlement.StructureInfo.send(player, payload.pos());
                    }
                }));

        // Client handlers live in lambdas, so ClientHooks (and its screen classes) is only
        // loaded when a packet actually arrives on a client, never on a dedicated server.
        registrar.playToClient(OpenFoundingScreenPayload.TYPE, OpenFoundingScreenPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openFounding(payload)));

        registrar.playToClient(AdminSnapshotPayload.TYPE, AdminSnapshotPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openAdmin(payload)));

        registrar.playToClient(ClaimsPayload.TYPE, ClaimsPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onClaims(payload)));

        registrar.playToClient(StockpileViewPayload.TYPE, StockpileViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onStockpileView(payload)));

        registrar.playToClient(DebugShowPayload.TYPE, DebugShowPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onDebugShow(payload)));

        registrar.playToClient(DebugPathPayload.TYPE, DebugPathPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onDebugPath(payload)));

        registrar.playToClient(StructureInfoPayload.TYPE, StructureInfoPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onStructureInfo(payload)));

        registrar.playToClient(HouseViewPayload.TYPE, HouseViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openHouse(payload)));

        registrar.playToClient(WorkbenchViewPayload.TYPE, WorkbenchViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openWorkbench(payload)));

        registrar.playToClient(MarketPayload.TYPE, MarketPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onMarket(payload)));

        registrar.playToClient(GranaryViewPayload.TYPE, GranaryViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openGranary(payload)));

        registrar.playToClient(LorePayload.TYPE, LorePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.lore(payload.done())));

        registrar.playToClient(SourceViewPayload.TYPE, SourceViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openSource(payload)));

        registrar.playToClient(TestBenchViewPayload.TYPE, TestBenchViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openTestBench(payload)));

        registrar.playToClient(MineViewPayload.TYPE, MineViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openMine(payload)));

        registrar.playToClient(ForestViewPayload.TYPE, ForestViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openForest(payload)));
        registrar.playToClient(ShopViewPayload.TYPE, ShopViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openMarket(payload)));
        registrar.playToClient(PenViewPayload.TYPE, PenViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openPen(payload)));
        registrar.playToClient(ClampViewPayload.TYPE, ClampViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openClamp(payload)));
        registrar.playToClient(KilnViewPayload.TYPE, KilnViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openKiln(payload)));
        registrar.playToClient(SmelterViewPayload.TYPE, SmelterViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openFurnace(payload)));
        registrar.playToClient(BeehiveViewPayload.TYPE, BeehiveViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openBeehive(payload)));
        registrar.playToClient(StillViewPayload.TYPE, StillViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openStill(payload)));

        registrar.playToClient(WorkshopViewPayload.TYPE, WorkshopViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openWorkshop(payload)));

        registrar.playToClient(FarmViewPayload.TYPE, FarmViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openFarm(payload)));

        registrar.playToClient(AdminFocusPayload.TYPE, AdminFocusPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onAdminFocus(payload)));

        registrar.playToClient(WalkTracePayload.TYPE, WalkTracePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onWalkTrace(payload)));

        registrar.playToClient(AirPayload.TYPE, AirPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.setAir(payload)));
        registrar.playToClient(HeatReadingPayload.TYPE, HeatReadingPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onHeatReading(payload)));

        registrar.playToServer(VisualsHelloPayload.TYPE, VisualsHelloPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) dev.concord.heat.Flues.wantPlumes(player);
                }));

        registrar.playToClient(PlumesPayload.TYPE, PlumesPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientPlumes.set(payload)));

        registrar.playToClient(FlueViewPayload.TYPE, FlueViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.setFlues(payload)));

        registrar.playToClient(SoilViewPayload.TYPE, SoilViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.SoilView.set(payload)));

        registrar.playToClient(StressPayload.TYPE, StressPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.setStress(payload)));

        registrar.playToClient(HighlightPayload.TYPE, HighlightPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onHighlight(payload)));

        registrar.playToClient(DepositMapPayload.TYPE, DepositMapPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onDepositMap(payload)));

        registrar.playToClient(WindMapPayload.TYPE, WindMapPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.wind = payload));

        registrar.playToClient(WaterMapPayload.TYPE, WaterMapPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.water = payload));

        registrar.playToClient(HumidityMapPayload.TYPE, HumidityMapPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.humidity = payload));

        registrar.playToClient(MarketMealsPayload.TYPE, MarketMealsPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> dev.concord.client.ClientState.marketMeals = payload));

        registrar.playToClient(MarksPayload.TYPE, MarksPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onMarks(payload)));
    }

    /** The chunk a map is asked for round, kept inside the world. */
    private static net.minecraft.world.level.ChunkPos at(long centre) {
        int most = net.minecraft.world.level.Level.MAX_LEVEL_SIZE / 16;
        return new net.minecraft.world.level.ChunkPos(net.minecraft.util.Mth.clamp(net.minecraft.world.level.ChunkPos.getX(centre), -most, most),
                net.minecraft.util.Mth.clamp(net.minecraft.world.level.ChunkPos.getZ(centre), -most, most));
    }

    /** The wind over a square of chunks, at the reference height. */
    private static WindMapPayload windMap(ServerPlayer player, net.minecraft.world.level.ChunkPos centre, int radius) {
        int r = net.minecraft.util.Mth.clamp(radius, 1, ClaimsPayload.DEPOSIT_RADIUS);
        int sub = r <= 32 ? 4 : r <= 64 ? 2 : 1;
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        double base = dev.concord.power.Winds.base(level);
        double spread = dev.concord.sim.wind.Wind.LOCAL;
        float lo = (float) (base * (1 - spread)), hi = (float) (base * (1 + spread));
        int size = (2 * r + 1) * sub;
        byte[] speeds = new byte[size * size], froms = new byte[size * size];
        double x0 = (centre.x - r) * 16.0, z0 = (centre.z - r) * 16.0, step = 16.0 / sub;
        for (int sz = 0; sz < size; sz++) {
            for (int sx = 0; sx < size; sx++) {
                double x = x0 + (sx + 0.5) * step, z = z0 + (sz + 0.5) * step;
                double v = dev.concord.power.Winds.plain(level, x, z);
                double t = hi > lo ? (v - lo) / (hi - lo) : 0;
                speeds[sz * size + sx] = (byte) Math.round(net.minecraft.util.Mth.clamp(t, 0, 1) * 255);
                froms[sz * size + sx] = (byte) ((int) Math.floor(dev.concord.power.Winds.from(level, x, z) / (Math.PI * 2) * 256) & 0xFF);
            }
        }
        float today = (float) (dev.concord.power.Winds.still(level) ? 0 : dev.concord.power.Winds.of(level).from(dev.concord.power.Winds.day(level)));
        return new WindMapPayload(centre.toLong(), r, sub, new WindMapPayload.Scale(lo, hi, today), speeds, froms);
    }

    /** One family's abundance over a square of chunks. */
    private static DepositMapPayload depositMap(ServerPlayer player, int family, net.minecraft.world.level.ChunkPos centre, int radius) {
        java.util.List<dev.concord.world.Family> families = dev.concord.settlement.Deposits.families();
        java.util.List<String> ids = families.stream().map(dev.concord.world.Family::id).toList();
        int r = net.minecraft.util.Mth.clamp(radius, 1, ClaimsPayload.DEPOSIT_RADIUS);
        if (families.isEmpty()) {
            return new DepositMapPayload(ids, 0, centre.toLong(), r, new byte[(2 * r + 1) * (2 * r + 1)], new DepositMapPayload.Band(0, 0));
        }
        int f = Math.floorMod(family, families.size());
        dev.concord.world.Family fam = families.get(f);
        dev.concord.world.DepositField field = dev.concord.settlement.Deposits.field(player.serverLevel());
        int n = 2 * r + 1;
        byte[] values = new byte[n * n];
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                double a = field.abundance(fam, centre.x - r + dx, centre.z - r + dz);
                values[dz * n + dx] = (byte) Math.round(a * 255);
            }
        }
        return new DepositMapPayload(ids, f, centre.toLong(), r, values, new DepositMapPayload.Band(fam.depth()[0], fam.depth()[1]));
    }
}
