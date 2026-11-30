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
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                    }
                }));

        registrar.playToServer(ClaimsRequestPayload.TYPE, ClaimsRequestPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer player) {
                        PacketDistributor.sendToPlayer(player,
                                ClaimsPayload.around(player, payload.radius(), payload.openMap()));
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
                        menu.handle(payload.action(), payload.item());
                    }
                }));

        registrar.playToServer(RefreshPayload.TYPE, RefreshPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer player)
                            || !(player.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
                    if (payload.screen().equals("admin")) {
                        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
                        return;
                    }
                    // Block screens only while the player is still near the block (and it's loaded).
                    if (!level.isLoaded(payload.pos()) || player.distanceToSqr(payload.pos().getCenter()) > 16 * 16) return;
                    switch (payload.screen()) {
                        case "workbench" -> dev.concord.settlement.Construction.refresh(player, level, payload.pos());
                        case "farm" -> dev.concord.block.FarmControllerBlock.sendView(player, level, payload.pos(), true);
                        case "house" -> dev.concord.block.HouseBlock.sendView(player, level, payload.pos(), true);
                        default -> {
                        }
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

        registrar.playToClient(FarmViewPayload.TYPE, FarmViewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.openFarm(payload)));

        registrar.playToClient(HighlightPayload.TYPE, HighlightPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onHighlight(payload)));

        registrar.playToClient(MarksPayload.TYPE, MarksPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> ClientHooks.onMarks(payload)));
    }
}
