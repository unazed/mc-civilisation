package dev.concord.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.network.ClaimsRequestPayload;
import dev.concord.network.SaveMarksPayload;
import dev.concord.network.RequestAdminPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Client-only setup. Never loaded on a dedicated server. */
@Mod(value = Concord.MODID, dist = Dist.CLIENT)
public final class ConcordClient {
    private static final String CATEGORY = "key.categories.concord";
    public static final KeyMapping OPEN_ADMIN = new KeyMapping("key.concord.admin", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY);
    public static final KeyMapping OPEN_MAP = new KeyMapping("key.concord.map", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY);
    public static final KeyMapping OPEN_JOURNAL = new KeyMapping("key.concord.journal", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, CATEGORY);

    private static long lastBorderChunk = Long.MIN_VALUE;
    private static int ticksSinceBorderRequest;
    private static boolean saveSentThisPress;
    /** The stress view's mode moved on this press of attack: holding it fires the event every tick. */
    private static boolean cycledThisPress;

    public ConcordClient(IEventBus modBus, ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        dev.concord.item.MineralItem.namer(ClientState::goodName);
        modBus.addListener(ConcordClient::registerKeys);
        modBus.addListener(ConcordClient::registerScreens);
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class, e -> {
            e.registerEntityRenderer(ConcordRegistry.VILLAGER.get(), ConcordVillagerRenderer::new);
            e.registerBlockEntityRenderer(ConcordRegistry.KINETIC_ENTITY.get(), KineticRenderer::new);
            e.registerBlockEntityRenderer(ConcordRegistry.PULLEY_ENTITY.get(), RopeRenderer::new);
            e.registerBlockEntityRenderer(ConcordRegistry.WHEEL_ENTITY.get(), WheelRenderer::new);
            e.registerBlockEntityRenderer(ConcordRegistry.WINDMILL_ENTITY.get(), WindmillRenderer::new);
        });
        // The water in an irrigation channel takes its biome's colour, as water does.
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Block.class, e -> e.register(
                (state, level, pos, tint) -> level != null && pos != null ? net.minecraft.client.renderer.BiomeColors.getAverageWaterColor(level, pos) : 0xFF3F76E4,
                ConcordRegistry.CHANNEL.get()));
        // A coppice stool's shoots and tufts: its species' foliage (birch's fixed, oak and acacia by biome; cherry untinted).
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Block.class, e -> e.register(
                (state, level, pos, tint) -> tint != 0 ? -1
                        : state.getValue(dev.concord.block.CoppiceStoolBlock.SPECIES) == dev.concord.block.CoppiceStoolBlock.Species.BIRCH
                        ? net.minecraft.world.level.FoliageColor.getBirchColor()
                        : level != null && pos != null ? net.minecraft.client.renderer.BiomeColors.getAverageFoliageColor(level, pos)
                        : net.minecraft.world.level.FoliageColor.getDefaultColor(),
                ConcordRegistry.COPPICE_STOOL.get()));
        // Farmland between dry and wet: vanilla's dry soil, darkened by how damp it is (its blockstate is ours).
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Block.class, e -> e.register(
                (state, level, pos, tint) -> tint != 0 ? -1 : state.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE) >= dev.concord.sim.soil.Soil.MOIST
                        ? 0xFFB89E73 : 0xFFDBCCB3, net.minecraft.world.level.block.Blocks.FARMLAND));
        modBus.addListener(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional.class, e -> {
            e.register(KineticRenderer.SHAFT);
            e.register(KineticRenderer.COGWHEEL);
            e.register(KineticRenderer.LARGE_COGWHEEL);
            e.register(KineticRenderer.ROPE_PULLEY);
            e.register(KineticRenderer.JOINERY_SHAFT);
            e.register(KineticRenderer.JOINERY_COGWHEEL);
            e.register(KineticRenderer.JOINERY_LARGE_COGWHEEL);
            e.register(KineticRenderer.JOINERY_ROPE_PULLEY);
            e.register(KineticRenderer.FLYWHEEL);
            e.register(KineticRenderer.LARGE_ROPE_PULLEY);
            e.register(KineticRenderer.JOINERY_LARGE_ROPE_PULLEY);
            e.register(WheelRenderer.HUB);
            e.register(WheelRenderer.PADDLE);
            e.register(WheelRenderer.SPOKE);
            e.register(WindmillRenderer.SAIL);
        });
        modBus.addListener(CoinModel::bake);
        dev.concord.sim.JournalFigures.keys = name -> {
            KeyMapping key = name.equals("admin") ? OPEN_ADMIN : name.equals("map") ? OPEN_MAP : OPEN_JOURNAL;
            return key.isUnbound() ? net.minecraft.locale.Language.getInstance().getOrDefault("concord.key.unbound") : key.getTranslatedKeyMessage().getString();
        };
        CardTooltip.register(modBus);
        WornGround.register(modBus);
        NeoForge.EVENT_BUS.addListener(ConcordClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(ConcordClient::onItemTooltip);
        NeoForge.EVENT_BUS.addListener(WorldOverlay::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(ConcordClient::onLogout);
        NeoForge.EVENT_BUS.addListener(ConcordClient::onClickInput);
        NeoForge.EVENT_BUS.addListener(ConcordClient::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(ConcordClient::onContainerKey);
    }

    /** A walk drawn in the world goes when one of the mod's screens is opened. */
    private static void onScreenOpening(net.neoforged.neoforge.client.event.ScreenEvent.Opening event) {
        if (event.getNewScreen() != null && event.getNewScreen().getClass().getName().startsWith("dev.concord.")) {
            ClientState.clearTrace();
            ClientState.clearLocated();
        }
    }

    /** The journal's key over one of the mod's items, in any inventory or JEI's list, or a liquid or gas in JEI's: its page in the index. */
    private static void onContainerKey(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) {
        if (!OPEN_JOURNAL.matches(event.getKeyCode(), event.getScanCode())
                || !(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen)) return;
        for (var child : screen.children()) if (child instanceof net.minecraft.client.gui.components.EditBox box && box.canConsumeInput()) return;
        if (RichText.jei() && dev.concord.compat.jei.JeiLinks.typing()) return;
        var slot = screen.getSlotUnderMouse();
        var stack = slot != null ? slot.getItem() : RichText.jei() ? dev.concord.compat.jei.JeiLinks.hovered() : null;
        Minecraft mc = Minecraft.getInstance();
        String fluid = slot == null && RichText.jei() ? dev.concord.compat.jei.JeiLinks.hoveredFluid() : null;
        String thing = stack != null && !stack.isEmpty() && IndexPage.has(stack.getItem())
                ? net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString() : IndexPage.hasFluid(fluid) ? IndexPage.FLUID + fluid : null;
        if (thing == null || mc.player == null) return;
        event.setCanceled(true);
        mc.player.closeContainer();
        PacketDistributor.sendToServer(new dev.concord.network.JournalAskPayload(""));
        mc.setScreen(new JournalScreen(thing));
    }

    private static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_ADMIN);
        event.register(OPEN_MAP);
        event.register(OPEN_JOURNAL);
    }

    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ConcordRegistry.STOCKPILE_MENU.get(), StockpileScreen::new);
        event.register(ConcordRegistry.QUERN_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.OVEN_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.TROUGH_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.STAMPS_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.WASHING_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.FORGE_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.ANVIL_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.COINING_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.TAILOR_MENU.get(), MachineScreen::new);
        event.register(ConcordRegistry.FIREBOX_MENU.get(), MachineScreen::new);
    }

    /** An item's chemical formula under its name (sim/Formulas), a mineral's once it's been read. */
    private static void onItemTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        String formula = formula(event.getItemStack());
        if (formula == null) return;
        event.getToolTip().add(Math.min(1, event.getToolTip().size()),
                net.minecraft.network.chat.Component.literal(formula).withStyle(net.minecraft.ChatFormatting.YELLOW));
    }

    /** An item's formula as its tooltip shows it, or null. */
    static String formula(net.minecraft.world.item.ItemStack stack) {
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        return ClientState.formulaRead(id) ? dev.concord.sim.Formulas.item(id.toString()) : null;
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientState.reset();
        ClientPlumes.reset();
        DebugView.reset();
        lastBorderChunk = Long.MIN_VALUE;
    }

    /**
     * Shift + left-click with the marking tool saves its draft instead of hitting anything.
     * Holding the button fires this every tick, so it only sends once per press.
     */
    private static void onClickInput(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.isAttack() && mc.player != null && mc.player.isShiftKeyDown() && mc.player.getMainHandItem().is(ConcordRegistry.TACHOMETER.get())) {
            event.setCanceled(true);
            event.setSwingHand(false);
            if (!cycledThisPress) {
                cycledThisPress = true;
                StressView.cycle(mc);
            }
            return;
        }
        if (event.isAttack() && mc.player != null && mc.player.isShiftKeyDown() && mc.player.getMainHandItem().is(ConcordRegistry.PRESSURE_GAUGE.get())) {
            event.setCanceled(true);
            event.setSwingHand(false);
            if (!cycledThisPress) {
                cycledThisPress = true;
                FlueView.cycle(mc);
            }
            return;
        }
        if (!event.isAttack() || mc.player == null || !mc.player.isShiftKeyDown()
                || !(mc.player.getMainHandItem().is(ConcordRegistry.MARKING_TOOL.get())
                || mc.player.getOffhandItem().is(ConcordRegistry.MARKING_TOOL.get()))) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (!saveSentThisPress) {
            saveSentThisPress = true;
            PacketDistributor.sendToServer(SaveMarksPayload.INSTANCE);
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        DevWorld.tick(mc);
        HeatView.readout(mc);
        if (!mc.options.keyAttack.isDown()) {
            saveSentThisPress = false;
            cycledThisPress = false;
        }
        boolean inWorld = mc.player != null && mc.screen == null;
        if (inWorld) StressView.readout(mc);
        if (inWorld) SoilView.readout(mc);

        while (OPEN_ADMIN.consumeClick()) {
            if (inWorld) PacketDistributor.sendToServer(new RequestAdminPayload(AdminScreen.lastPath()));
        }
        while (OPEN_JOURNAL.consumeClick()) {
            if (!inWorld) continue;
            PacketDistributor.sendToServer(new dev.concord.network.JournalAskPayload(""));
            mc.setScreen(new JournalScreen());
        }
        while (OPEN_MAP.consumeClick()) {
            if (inWorld) openMap();
        }

        if (mc.player != null) {
            long chunk = mc.player.chunkPosition().toLong();
            ticksSinceBorderRequest++;
            if (chunk != lastBorderChunk || ticksSinceBorderRequest >= ClientState.BORDER_REFRESH_TICKS) {
                lastBorderChunk = chunk;
                ticksSinceBorderRequest = 0;
                PacketDistributor.sendToServer(new ClaimsRequestPayload(chunk, ClientState.BORDER_RADIUS, false));
            }
        }
    }

    public static void openMap() {
        ClientState.mapDragged = null;
        PacketDistributor.sendToServer(new ClaimsRequestPayload(ClientState.mapCentre(), ClientState.mapRadius, true));
    }

}
