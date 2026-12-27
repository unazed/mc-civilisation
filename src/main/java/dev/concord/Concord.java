package dev.concord;

import dev.concord.debug.DebugToolItem;
import dev.concord.debug.PathTracker;
import com.mojang.logging.LogUtils;
import dev.concord.network.ConcordNetwork;
import dev.concord.settlement.ClaimProtection;
import dev.concord.settlement.SettlementIntegrity;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import org.slf4j.Logger;

@Mod(Concord.MODID)
public final class Concord {
    public static final String MODID = "concord";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Concord(IEventBus modBus, ModContainer container) {
        ConcordRegistry.register(modBus);
        modBus.addListener(ConcordNetwork::register);
        modBus.addListener(Concord::addToCreativeTabs);

        // Server config lives in each world's serverconfig folder, so it's chosen per world.
        container.registerConfig(ModConfig.Type.SERVER, ConcordConfig.SPEC);

        ClaimProtection.register(NeoForge.EVENT_BUS);
        SettlementIntegrity.register(NeoForge.EVENT_BUS);
        DevTweaks.register(NeoForge.EVENT_BUS);
        DebugToolItem.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener(dev.concord.item.WrenchItem::onLeftClick);
        NeoForge.EVENT_BUS.addListener(dev.concord.settlement.Beehives::onUse);
        dev.concord.settlement.ChunkLoading.registerModBus(modBus);
        dev.concord.settlement.ChunkLoading.registerGameBus(NeoForge.EVENT_BUS);
        dev.concord.settlement.SettlementService.register(NeoForge.EVENT_BUS);
        TickSchedule.register(NeoForge.EVENT_BUS); // every system's level tick, in its order
        dev.concord.settlement.Journals.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Meals.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Economy.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Access.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Traces.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Forecasts.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Deposits.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Processes.register(NeoForge.EVENT_BUS);
        dev.concord.compat.Kitchen.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Fuels.register(NeoForge.EVENT_BUS);
        dev.concord.heat.Heat.register(NeoForge.EVENT_BUS);
        dev.concord.liquid.Fluids.register(NeoForge.EVENT_BUS);
        dev.concord.liquid.Liquids.register(NeoForge.EVENT_BUS);
        dev.concord.steam.Boilers.register(NeoForge.EVENT_BUS);
        dev.concord.steam.Engines.register(NeoForge.EVENT_BUS);
        dev.concord.steam.Condensers.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Soils.register(NeoForge.EVENT_BUS);
        dev.concord.settlement.Mines.register(NeoForge.EVENT_BUS);
        dev.concord.power.Power.register(NeoForge.EVENT_BUS);
        PathTracker.register(NeoForge.EVENT_BUS);
        dev.concord.network.AdminSnapshotPayload.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.server.ServerAboutToStartEvent.class, e -> dev.concord.gametest.Only.filter(e.getServer()));
        // What these remember belongs to one world (the rest clear their own, in their register).
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            dev.concord.settlement.Walking.forget();
            dev.concord.settlement.Travel.forget();
            dev.concord.settlement.Unseen.clear();
            dev.concord.settlement.WorkPlan.clear();
            dev.concord.settlement.Markets.clear();
            dev.concord.settlement.Errands.clear();
            dev.concord.settlement.Hearths.clear();
            dev.concord.settlement.Homes.clear();
            dev.concord.settlement.Claims.clear();
            dev.concord.settlement.Toolkits.clear();
            dev.concord.settlement.Stranded.clear();
            dev.concord.settlement.TarStills.clear();
            dev.concord.sim.Timed.clearAll(); // what's been seen of kilns, clamps and ovens (they were never cleared)
            dev.concord.liquid.Gasholders.clear();
        });
        dev.concord.command.ConcordCommands.register(NeoForge.EVENT_BUS);
    }

    private static void addToCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ConcordRegistry.TOWN_HALL_ITEM);
            event.accept(ConcordRegistry.STOCKPILE_ITEM);
            event.accept(ConcordRegistry.HOUSE_ITEM);
            event.accept(ConcordRegistry.FARM_ITEM);
            event.accept(ConcordRegistry.FORESTER_LODGE_ITEM);
            event.accept(ConcordRegistry.PEN_ITEM);
            event.accept(ConcordRegistry.MARKET_ITEM);
            event.accept(ConcordRegistry.MARKET_COUNTER_ITEM);
            event.accept(ConcordRegistry.CLAMP_STAKE_ITEM);
            event.accept(ConcordRegistry.KILN_CROWN_ITEM);
            event.accept(ConcordRegistry.KILN_VENT_ITEM);
            event.accept(ConcordRegistry.SHAFT_FURNACE_ITEM);
            event.accept(ConcordRegistry.TUYERE_ITEM);
            event.accept(ConcordRegistry.BEEHIVE_OVEN_ITEM);
            event.accept(ConcordRegistry.BEEHIVE_DOOR_ITEM);
            event.accept(ConcordRegistry.GRANARY_ITEM);
            event.accept(ConcordRegistry.WORKSHOP_ITEM);
            event.accept(ConcordRegistry.QUERN_ITEM);
            event.accept(ConcordRegistry.KNEADING_TROUGH_ITEM);
            event.accept(ConcordRegistry.OVEN_ITEM);
            event.accept(ConcordRegistry.FORGE_ITEM);
            event.accept(ConcordRegistry.SMITHS_ANVIL_ITEM);
            event.accept(ConcordRegistry.COINING_BENCH_ITEM);
            event.accept(ConcordRegistry.TAILORS_BENCH_ITEM);
            event.accept(ConcordRegistry.FIREBOX_ITEM);
            event.accept(ConcordRegistry.STAMP_BATTERY_ITEM);
            event.accept(ConcordRegistry.WASHING_TABLE_ITEM);
            event.accept(ConcordRegistry.MINE_ITEM);
            event.accept(ConcordRegistry.STUDY_DESK_ITEM);
            event.accept(ConcordRegistry.WORKBENCH_ITEM);
        } else if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(ConcordRegistry.FLOUR);
            event.accept(ConcordRegistry.FIREBRICK);
            event.accept(ConcordRegistry.COKE);
        } else if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(ConcordRegistry.MARKING_TOOL);
            event.accept(ConcordRegistry.PROSPECTORS_PICK);
            event.accept(ConcordRegistry.DEBUG_TOOL);
        }
    }
}
