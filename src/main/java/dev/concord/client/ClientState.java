package dev.concord.client;

import dev.concord.network.ClaimsPayload;
import dev.concord.network.MarksPayload;
import dev.concord.network.StockpileViewPayload;

import dev.concord.room.Box;
import net.minecraft.core.BlockPos;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomOutline;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;

/** What the client currently knows about claims and marks. Reset on logout. */
public final class ClientState {
    /** The stress view: the latest loads round a player holding the tachometer, and when they came. */
    private static java.util.Map<Long, dev.concord.network.StressPayload.Entry> stress = java.util.Map.of();
    private static java.util.List<net.minecraft.core.BlockPos> jams = java.util.List.of();
    private static java.util.List<dev.concord.network.StressPayload.Link> stressLinks = java.util.List.of();
    private static long stressAt;
    private static boolean stressPinned;

    public static void setStress(dev.concord.network.StressPayload p) {
        java.util.Map<Long, dev.concord.network.StressPayload.Entry> m = new java.util.HashMap<>();
        for (dev.concord.network.StressPayload.Entry e : p.parts()) m.put(e.pos().asLong(), e);
        stress = m;
        jams = p.jams();
        stressLinks = p.links();
        stressPinned = p.pinned();
        stressAt = System.currentTimeMillis();
    }

    /** The stress view's parts, or none once it's gone stale (the tool put away, or out of reach). */
    public static java.util.Map<Long, dev.concord.network.StressPayload.Entry> stress() {
        return System.currentTimeMillis() - stressAt > 2000 ? java.util.Map.of() : stress;
    }

    /** Whether the stress view stays up with the tachometer put away. */
    public static boolean stressPinned() {
        return stressPinned && System.currentTimeMillis() - stressAt <= 2000;
    }

    public static java.util.List<dev.concord.network.StressPayload.Link> stressLinks() {
        return System.currentTimeMillis() - stressAt > 2000 ? java.util.List.of() : stressLinks;
    }

    public static java.util.List<net.minecraft.core.BlockPos> jams() {
        return System.currentTimeMillis() - stressAt > 2000 ? java.util.List.of() : jams;
    }

    /** The flue view: the latest flue steps round a player holding the pressure gauge, and when they came. */
    private static dev.concord.network.FlueViewPayload flues;
    private static long fluesAt;

    public static void setFlues(dev.concord.network.FlueViewPayload p) {
        flues = p;
        fluesAt = System.currentTimeMillis();
    }

    /** The flue view's steps, or none once it's gone stale (the gauge put away, or out of reach). */
    public static java.util.List<dev.concord.network.FlueViewPayload.Step> flues() {
        return flues == null || System.currentTimeMillis() - fluesAt > 2500 ? java.util.List.of() : flues.steps();
    }

    /** The places the flue view writes a liquid network's pressure at. */
    public static java.util.List<dev.concord.network.FlueViewPayload.Joint> joints() {
        return flues().isEmpty() ? java.util.List.of() : flues.joints();
    }

    public static boolean fluesPinned() {
        return !flues().isEmpty() && flues.pinned();
    }

    /** Names given to structures, by controller position (from the admin snapshot). */
    private static final java.util.Map<Long, String> NAMES = new java.util.HashMap<>();
    /** Client-side cap on a typed name; the server cuts to its own limit. */
    public static final int NAME_MAX = 32;

    /** Read from the integrated server's thread too (item names), so it's a concurrent map. */
    private static final Map<String, Double> LORE = new java.util.concurrent.ConcurrentHashMap<>();

    /** How far the player's colony reads each mineral it has come across (from the server). */
    public static void lore(Map<String, Double> done) {
        LORE.clear();
        LORE.putAll(done);
    }

    /**
     * Whether an item's formula can be shown (sim/Formulas): a mineral's, or that of something made of
     * one, only once the player's colony has read the mineral in full; anything else always.
     */
    public static boolean formulaRead(net.minecraft.resources.ResourceLocation at) {
        if (!at.getNamespace().equals(dev.concord.Concord.MODID)) return true;
        String path = at.getPath(), from = dev.concord.ConcordRegistry.CRUSHED_FROM.get(path);
        if (path.equals("tin_concentrate")) from = "cassiterite";
        if (path.equals("copper_concentrate")) from = "malachite";
        if (from == null && !dev.concord.ConcordRegistry.MINERAL_IDS.contains(path)) return true;
        Double done = LORE.get(dev.concord.Concord.MODID + ":" + (from == null ? path : from));
        return done != null && done >= dev.concord.sim.mining.Lore.COST;
    }

    /**
     * An item's name as the player can read it: a mineral of the mod's in signs as far as their
     * colony hasn't read it (all of it, if it's never been come across); something made of one
     * (crushed ore) all in signs until that mineral is read in full; anything else plain.
     */
    public static net.minecraft.network.chat.Component goodName(String id) {
        net.minecraft.resources.ResourceLocation at = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (at != null && !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(at)
                && net.minecraft.client.resources.language.I18n.exists("concord.group." + at.getPath())) {
            return net.minecraft.network.chat.Component.translatable("concord.group." + at.getPath()); // a grouped import: Fuel, Crushables
        }
        if (at == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(at)) return net.minecraft.network.chat.Component.literal(id);
        String name = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(at).getDescription().getString();
        String from = at.getNamespace().equals(dev.concord.Concord.MODID) ? dev.concord.ConcordRegistry.CRUSHED_FROM.get(at.getPath()) : null;
        if (from != null) {
            Double read = LORE.get(dev.concord.Concord.MODID + ":" + from);
            return dev.concord.Glyphs.name(name, read != null && read >= dev.concord.sim.mining.Lore.COST ? 1 : -1);
        }
        if (!at.getNamespace().equals(dev.concord.Concord.MODID) || !dev.concord.ConcordRegistry.MINERAL_IDS.contains(at.getPath())) {
            return net.minecraft.network.chat.Component.literal(name);
        }
        Double done = LORE.get(id);
        return dev.concord.Glyphs.name(name, done == null ? -1 : done / dev.concord.sim.mining.Lore.COST);
    }

    /** A good's icon, to go by its name: none for one whose name is still in signs, or for a group; fuel, food and tools by one of theirs. */
    public static net.minecraft.world.item.ItemStack goodIcon(String id) {
        if (id.equals(dev.concord.settlement.Logistics.FUEL) || id.equals("concord:fuel")) return new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHARCOAL);
        if (id.equals(dev.concord.settlement.Logistics.FOOD)) return new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD);
        if (id.equals(dev.concord.settlement.Logistics.TOOLS)) return new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
        net.minecraft.resources.ResourceLocation at = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (at == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(at)) return net.minecraft.world.item.ItemStack.EMPTY;
        if (at.getNamespace().equals(dev.concord.Concord.MODID)) {
            String from = dev.concord.ConcordRegistry.CRUSHED_FROM.get(at.getPath());
            String mineral = from != null ? from : dev.concord.ConcordRegistry.MINERAL_IDS.contains(at.getPath()) ? at.getPath() : null;
            Double read = mineral == null ? null : LORE.get(dev.concord.Concord.MODID + ":" + mineral);
            if (mineral != null && (read == null || read < dev.concord.sim.mining.Lore.COST)) return net.minecraft.world.item.ItemStack.EMPTY;
        }
        return new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(at));
    }

    /** A block's icon by its id (concord:farm) or its name's key (block.concord.farm). */
    public static net.minecraft.world.item.ItemStack blockIcon(String id) {
        String plain = id.startsWith("block.") ? id.substring(6).replaceFirst("\\.", ":") : id;
        net.minecraft.resources.ResourceLocation at = net.minecraft.resources.ResourceLocation.tryParse(plain);
        return at == null ? net.minecraft.world.item.ItemStack.EMPTY : new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(at));
    }

    public static void names(dev.concord.network.AdminSnapshotPayload snapshot) {
        NAMES.clear();
        for (var n : snapshot.colony().names()) NAMES.put(n.pos().asLong(), n.name());
    }

    /** A structure's name, or "". */
    public static String nameOf(net.minecraft.core.BlockPos pos) {
        return NAMES.getOrDefault(pos.asLong(), "");
    }

    /** A structure screen's title: "Name · Settlement", or the default title when it has no name. */
    public static net.minecraft.network.chat.Component title(String name, String defaultKey, String settlement) {
        return name.isEmpty() ? net.minecraft.network.chat.Component.translatable(defaultKey, settlement)
                : net.minecraft.network.chat.Component.translatable("concord.screen.named_title", name, settlement);
    }

    /** Asks the server to rename the structure at pos (blank: back to its kind). */
    public static void renameStructure(net.minecraft.core.BlockPos pos, String name) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(dev.concord.network.RenamePayload.structure(pos, name));
    }

    /** The last commodity history the server sent (Market page). */
    public static dev.concord.network.MarketPayload market;
    /** Servings eaten each hour, sent with the market history (the Market page's meal lines). */
    public static dev.concord.network.MarketMealsPayload marketMeals;
    /** Whether the Market page draws its meal lines; remembered for the session. */
    public static boolean marketMealLines;

    public static final int MAP_RADIUS = 8;
    /** The claim map's current zoom (radius in chunks); remembered between openings. */
    public static int mapRadius = MAP_RADIUS;
    /** The chunk the claim map was dragged to, or null while it's round the player. */
    public static Long mapDragged;

    /** The chunk the claim map is round. */
    public static long mapCentre() {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        return mapDragged != null ? mapDragged : player == null ? 0 : player.chunkPosition().toLong();
    }

    /** Claim map layers that are switched on; remembered between openings. */
    public static boolean layerClaims = true, layerStructures = true;
    /** The survey view that's on (a Survey's id; "" for none), remembered between openings. */
    public static String surveyView = "";
    /** The water view's measures that are ticked, and its latest map. */
    public static boolean waterDepth = true, waterRefill = true;
    public static dev.concord.network.WaterMapPayload water;
    /** The humidity view's latest map. */
    public static dev.concord.network.HumidityMapPayload humidity;
    /** The wind layer's latest map. */
    public static dev.concord.network.WindMapPayload wind;
    /** The family shown by the deposit layer (index into the server's list), and its latest map. */
    public static int depositFamily;
    public static dev.concord.network.DepositMapPayload deposits;
    public static final int BORDER_RADIUS = 6;
    /** Re-request claims this often (ticks) while borders are shown, even without moving chunk. */
    public static final int BORDER_REFRESH_TICKS = 100;

    /** Kept apart so the border refresh (smaller radius) never replaces what the open map is showing. */
    private static final ClaimsView mapView = new ClaimsView();
    private static final ClaimsView borderView = new ClaimsView();
    private static MarksPayload marks;
    /** The bound structure's room and its outline, worked out once when marks arrive. */
    private static Set<Long> room = Set.of();
    private static List<RoomOutline.Edge> roomEdges = List.of();
    /** Outline of the draft's working space (room cells inside the draft boxes), cached per draft. */
    private static List<Box> workingFor;
    private static List<RoomOutline.Edge> workingEdges = List.of();
    private static boolean bordersOn;
    /** Blocks to outline in the world for a few seconds (from the stockpile screen), and until when. */
    private static List<BlockPos> highlight = List.of();
    private static List<RoomOutline.Edge> highlightEdges = List.of();
    private static boolean highlightRed;
    private static long highlightUntil;
    public static final long HIGHLIGHT_MS = 5000;
    /** Walks drawn in the world (from a walking figure that was clicked), and until when. */
    private static List<dev.concord.network.WalkTracePayload.Leg> trace = List.of();
    private static long traceUntil;
    public static final long TRACE_MS = 30000;

    public static void trace(List<dev.concord.network.WalkTracePayload.Leg> legs) {
        trace = List.copyOf(legs);
        traceUntil = System.currentTimeMillis() + TRACE_MS;
    }

    /** The walks to draw right now, or none once the time is up (or one of the mod's screens was opened). */
    public static List<dev.concord.network.WalkTracePayload.Leg> traced() {
        return System.currentTimeMillis() < traceUntil ? trace : List.of();
    }

    public static float traceFade() {
        return Math.min(1f, (traceUntil - System.currentTimeMillis()) / 1000f);
    }

    public static void clearTrace() {
        trace = List.of();
        traceUntil = 0;
    }

    /** Asks for a walk to be shown, and steps out of the menu so it can be seen. */
    public static void showWalk(java.util.Optional<java.util.UUID> villager, BlockPos from, BlockPos to) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.WalkRequestPayload(villager, from, to));
        net.minecraft.client.Minecraft.getInstance().setScreen(null);
    }

    /** The villager made to glow from the People list, until one of the mod's screens opens again. */
    private static java.util.UUID located;

    /** Shows where a villager is: the menu closes and their body glows. */
    public static void locate(java.util.UUID villager) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.LocatePayload(villager, true));
        net.minecraft.client.Minecraft.getInstance().setScreen(null);
        located = villager; // after the menu's gone: closing it mustn't clear this
    }

    /** One of the mod's screens opened: a villager still glowing stops. */
    public static void clearLocated() {
        if (located == null) return;
        if (net.minecraft.client.Minecraft.getInstance().getConnection() != null) {
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.LocatePayload(located, false));
        }
        located = null;
    }

    private static final java.util.Map<Long, dev.concord.network.HeatReadingPayload> HEAT = new java.util.HashMap<>();

    /** A heat body's last readings (thermometer popup, firebox chart). */
    public static dev.concord.network.HeatReadingPayload heat(BlockPos pos) {
        return heat(pos, dev.concord.network.HeatReadingPayload.HEAT);
    }

    /** A block's last readings of a kind (HeatReadingPayload.HEAT, GAS, LIQUID, TANK or WELL). */
    public static dev.concord.network.HeatReadingPayload heat(BlockPos pos, int kind) {
        return HEAT.get(pos.asLong() * 8 + kind);
    }

    public static void setHeat(dev.concord.network.HeatReadingPayload payload) {
        if (HEAT.size() > 32) HEAT.clear();
        HEAT.put(payload.pos().asLong() * 8 + payload.kind(), payload);
    }

    private static dev.concord.network.AirPayload air;

    /** The air where the player stands, as a held thermometer last read it; null: not told yet. */
    public static dev.concord.network.AirPayload air() {
        return air;
    }

    public static void setAir(dev.concord.network.AirPayload payload) {
        air = payload;
    }

    /** When a screen last asked for fresh data, by screen kind and block. */
    private static final java.util.Map<String, Long> REFRESHES = new java.util.HashMap<>();

    /** Asks the server for a screen's data again (open screens do this every second). */
    public static void refresh(String screen, BlockPos pos) {
        REFRESHES.put(screen + "@" + pos.asLong(), System.currentTimeMillis());
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.RefreshPayload(screen, pos));
    }

    /** The admin menu's refresh ("admin" at BlockPos.ZERO for lateRefresh), for the page it's on or going to. */
    public static void refreshAdmin(String page) {
        REFRESHES.put("admin@" + BlockPos.ZERO.asLong(), System.currentTimeMillis());
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.RequestAdminPayload(page == null ? "" : page));
    }

    /**
     * Whether data arriving for a screen that isn't open is just the answer to a refresh sent
     * before it closed, so it shouldn't open the screen again.
     */
    public static boolean lateRefresh(String screen, BlockPos pos) {
        String key = screen + "@" + pos.asLong();
        Long sent = REFRESHES.get(key), closed = CLOSED.get(key);
        // Asked for while open, closed since, and only just: the answer was already on its way.
        return sent != null && closed != null && closed >= sent && System.currentTimeMillis() - closed < 1000;
    }

    private static final java.util.Map<String, Long> CLOSED = new java.util.HashMap<>();

    /** A refreshing screen closed. */
    public static void closed(String screen, BlockPos pos) {
        CLOSED.put(screen + "@" + pos.asLong(), System.currentTimeMillis());
    }

    public static void highlight(List<BlockPos> blocks, boolean red) {
        highlight = List.copyOf(blocks);
        java.util.Set<Long> cells = new java.util.HashSet<>();
        for (BlockPos b : blocks) cells.add(dev.concord.room.RoomScanner.pack(b.getX(), b.getY(), b.getZ()));
        highlightEdges = RoomOutline.edges(cells);
        highlightRed = red;
        highlightUntil = System.currentTimeMillis() + HIGHLIGHT_MS;
    }

    /** The blocks to outline right now, or empty once the time is up. */
    public static List<BlockPos> highlighted() {
        return System.currentTimeMillis() < highlightUntil ? highlight : List.of();
    }

    /** The highlighted blocks' outline: blocks side by side draw as one shape. */
    public static List<RoomOutline.Edge> highlightEdges() {
        return highlightEdges;
    }

    public static boolean highlightRed() {
        return highlightRed;
    }

    public static float highlightFade() {
        return Math.min(1f, (highlightUntil - System.currentTimeMillis()) / 1000f);
    }

    /** The last view of the open stockpile. */
    private static StockpileViewPayload stockpile;

    public static StockpileViewPayload stockpile() {
        return stockpile;
    }

    public static void setStockpile(StockpileViewPayload payload) {
        stockpile = payload;
    }

    private ClientState() {
    }

    public static ClaimsView map() {
        return mapView;
    }

    public static ClaimsView borders() {
        return borderView;
    }

    public static MarksPayload marks() {
        return marks;
    }

    public static void setMarks(MarksPayload payload) {
        marks = payload;
        room = new HashSet<>(payload.room());
        roomEdges = RoomOutline.edges(room);
        workingFor = null;
    }

    public static List<RoomOutline.Edge> workingEdges(List<Box> draft) {
        if (!draft.equals(workingFor)) {
            workingFor = draft;
            workingEdges = RoomOutline.edges(RoomBoxes.clip(room, draft));
        }
        return workingEdges;
    }

    public static List<RoomOutline.Edge> roomEdges() {
        return roomEdges;
    }

    public static boolean bordersOn() {
        return bordersOn;
    }

    public static void setBordersOn(boolean on) {
        bordersOn = on;
    }

    public static void reset() {
        LORE.clear();
        mapView.set(null);
        located = null;
        borderView.set(null);
        marks = null;
        room = Set.of();
        roomEdges = List.of();
        workingFor = null;
        workingEdges = List.of();
        bordersOn = false;
        stockpile = null;
        highlight = List.of();
        highlightEdges = List.of();
        clearTrace();
    }

    /** One claims snapshot plus a chunk-to-owner index for it. */
    public static final class ClaimsView {
        private ClaimsPayload payload;
        private final Map<Long, Integer> index = new HashMap<>();

        public ClaimsPayload payload() {
            return payload;
        }

        public void set(ClaimsPayload p) {
            payload = p;
            index.clear();
            if (p != null) {
                for (ClaimsPayload.Cell c : p.cells()) {
                    index.put(c.chunk(), c.owner());
                }
            }
        }

        /** Owner index for a chunk, or -1 if unclaimed (or not in view). */
        public int ownerIndex(long chunk) {
            return index.getOrDefault(chunk, -1);
        }
    }
}
