package dev.concord.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.math.Axis;
import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.network.ClaimsPayload;
import dev.concord.network.ClaimsRequestPayload;
import dev.concord.network.TravelPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.FormattedCharSequence;
import dev.concord.network.StructureInfoPayload;
import dev.concord.network.StructureQueryPayload;
import dev.concord.room.Box;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A top-down map of the chunks around the player: the terrain as the client has seen it (like a
 * vanilla map), with claims tinted and outlined in their settlement's colour, Town Halls, and the
 * player as an arrow. North is up. Scroll or use − / + to zoom.
 */
public class ClaimMapScreen extends Screen {
    private static final ResourceLocation TERRAIN = ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_map_terrain");
    private static final ResourceLocation DEPOSITS = ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_map_deposits");
    private static final ResourceLocation WIND = ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_map_wind");
    /** The wind layer's streaks. */
    private static final int STREAK = 0xFF5AA9E6;
    private static final int MIN_RADIUS = 2, MAX_RADIUS = 16;
    /** Deposit layer key: abundance steps and their labels. */
    private static final double[] KEY = {0.85, 0.6, 0.35, 0.15};
    private static final int LEGEND = 170;
    private static final int PANEL_BG = 0xC0101010, LINE = 0xFF3A3A3A, UNEXPLORED = 0xFF1C1C1C;

    private DynamicTexture terrain, depositTexture, windTexture;
    private int depositSize, windSize;
    private dev.concord.network.WindMapPayload windBuilt;
    private dev.concord.network.DepositMapPayload depositsBuilt;
    private int terrainSize;
    /** The view the terrain texture was built for, so it's rebuilt when the data changes. */
    private ClaimsPayload built;

    private int panelX, panelY, panelW, panelH;
    /** The structure picked by clicking, and its details once the server answers. */
    private BlockPos selected;
    private StructureInfoPayload info;
    /** Clickable legend rows from the last frame: x, y, width, height, and the settlement's Town Hall. */
    private record LegendRow(int x, int y, int w, int h, BlockPos hall, boolean travel) {
    }

    private final List<LegendRow> legendRows = new ArrayList<>();
    private LegendRow hoveredRow;
    /** Pixels per chunk (fractional: the map square stays the same size at every zoom), the square's corner and size, chunks across. */
    private double cell;
    private int gridX, gridY, mapSize, n;

    public ClaimMapScreen() {
        super(Component.translatable("concord.screen.map.title"));
    }

    @Override
    protected void init() {
        panelW = Math.min(width - 24, 600);
        panelH = height - 24;
        panelX = (width - panelW) / 2;
        panelY = 12;
        int by = panelY + panelH - 28;
        int right = panelX + panelW - 10;
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.literal("−"), b -> zoom(1)).bounds(panelX + 10, by, 20, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.literal("+"), b -> zoom(-1)).bounds(panelX + 34, by, 20, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(right - 80, by, 80, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.map.refresh"), b -> request())
                .bounds(right - 166, by, 80, 20).build());

        // Layer toggles, top of the right column.
        int lx = panelX + panelW - LEGEND, ly = panelY + 28, lw = (LEGEND - 14) / 2;
        layerButton("claims", lx, ly, lw, ClientState.layerClaims, () -> ClientState.layerClaims = !ClientState.layerClaims);
        layerButton("structures", lx + lw + 4, ly, lw, ClientState.layerStructures,
                () -> ClientState.layerStructures = !ClientState.layerStructures);
        Button appeal = layerButton("appeal", lx, ly + 18, lw, false, () -> {});
        Button pollution = layerButton("pollution", lx + lw + 4, ly + 18, lw, false, () -> {});
        appeal.active = false;
        pollution.active = false;
        appeal.setTooltip(Tooltip.create(Component.translatable("concord.screen.map.layer.later")));
        pollution.setTooltip(Tooltip.create(Component.translatable("concord.screen.map.layer.later")));
        if (canSeeDeposits()) {
            layerButton("deposits", lx, ly + 36, lw, ClientState.layerDeposits, () -> {
                ClientState.layerDeposits = !ClientState.layerDeposits;
                if (ClientState.mapRadius > maxRadius()) ClientState.mapRadius = MAX_RADIUS;
                request();
            });
            layerButton("wind", lx + lw + 4, ly + 36, lw, ClientState.layerWind, () -> {
                ClientState.layerWind = !ClientState.layerWind;
                if (ClientState.mapRadius > maxRadius()) ClientState.mapRadius = MAX_RADIUS;
                request();
            });
            if (ClientState.layerDeposits) {
                addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.literal("◂"), b -> family(-1)).bounds(lx, ly + 54, 16, 16).build());
                addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.literal("▸"), b -> family(1)).bounds(lx + LEGEND - 26, ly + 54, 16, 16).build());
            }
        }

        if (selected != null) {
            int py = panelY + panelH - 62;
            addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.map.back"), b -> select(null))
                    .bounds(lx, py, LEGEND - 10, 20).build());
            if (info != null && info.travel()) {
                BlockPos target = selected;
                addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.map.travel_button"), b -> {
                    PacketDistributor.sendToServer(new TravelPayload(target));
                    onClose();
                }).bounds(lx, py - 22, LEGEND - 10, 20).build());
            }
        }
    }

    private Button layerButton(String id, int x, int y, int w, boolean on, Runnable toggle) {
        Component label = Component.translatable("concord.screen.map.layer." + id)
                .withStyle(on ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY);
        return addRenderableWidget(dev.concord.client.ui.FlatButton.of(label, b -> {
            toggle.run();
            rebuildWidgets();
        }).bounds(x, y, w, 16).build());
    }

    private void select(BlockPos pos) {
        selected = pos;
        info = null;
        if (pos != null) PacketDistributor.sendToServer(new StructureQueryPayload(pos));
        rebuildWidgets();
    }

    /** The server's answer to a structure click. */
    public void showInfo(StructureInfoPayload payload) {
        if (payload.pos().equals(selected)) {
            info = payload;
            rebuildWidgets();
        }
    }

    /** The deposit layer is for operators, creative players and debug runs until surveying exists (the server checks too). */
    private boolean canSeeDeposits() {
        return minecraft.player != null && (minecraft.player.hasPermissions(2) || minecraft.player.isCreative()
                || Boolean.getBoolean("concord.debugChat"));
    }

    private int maxRadius() {
        return ClientState.layerDeposits || ClientState.layerWind ? ClaimsPayload.DEPOSIT_RADIUS : MAX_RADIUS;
    }

    private void family(int step) {
        int count = ClientState.deposits == null ? 1 : Math.max(1, ClientState.deposits.families().size());
        ClientState.depositFamily = Math.floorMod(ClientState.depositFamily + step, count);
        PacketDistributor.sendToServer(new dev.concord.network.DepositMapRequestPayload(ClientState.depositFamily, ClientState.mapRadius));
    }

    private void zoom(int step) {
        // Bigger steps further out, so the wide deposit view doesn't take forty clicks.
        int by = Math.max(1, ClientState.mapRadius / 8);
        int r = Mth.clamp(ClientState.mapRadius + step * by, MIN_RADIUS, maxRadius());
        if (r != ClientState.mapRadius) {
            ClientState.mapRadius = r;
            request();
        }
    }

    private static void request() {
        PacketDistributor.sendToServer(new ClaimsRequestPayload(ClientState.mapRadius, true));
        if (ClientState.layerDeposits) {
            PacketDistributor.sendToServer(new dev.concord.network.DepositMapRequestPayload(ClientState.depositFamily, ClientState.mapRadius));
        }
        if (ClientState.layerWind) PacketDistributor.sendToServer(new dev.concord.network.WindMapRequestPayload(ClientState.mapRadius));
    }

    private void layout(ClaimsPayload claims) {
        n = 2 * claims.radius() + 1;
        int mapArea = Math.min(panelH - 70, panelW - LEGEND - 30);
        mapSize = mapArea;
        cell = mapArea / (double) n;
        gridX = panelX + 12;
        gridY = panelY + 30;
    }

    // ---- terrain ----

    /**
     * Paints every column the client has loaded into a texture, 1 pixel per block, shaded like a
     * vanilla map. Chunks the client hasn't loaded stay dark (the grey is the same in ABGR).
     */
    private void buildTerrain(ClaimsPayload claims) {
        ClientLevel level = minecraft.level;
        // One pixel per block up close; fewer far out, so the texture stays small.
        int ppc = Mth.clamp(1024 / n, 1, 16);
        int size = n * ppc;
        if (terrain == null || terrainSize != size) {
            if (terrain != null) minecraft.getTextureManager().release(TERRAIN);
            terrain = new DynamicTexture(new NativeImage(size, size, true));
            terrainSize = size;
            minecraft.getTextureManager().register(TERRAIN, terrain);
        }
        NativeImage img = terrain.getPixels();
        if (img == null || level == null) return;
        ChunkPos centre = new ChunkPos(claims.centre());
        int r = claims.radius();
        int x0 = (centre.x - r) * 16, z0 = (centre.z - r) * 16;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int step = 16 / ppc;
        for (int cx = 0; cx < n; cx++) {
            for (int cz = 0; cz < n; cz++) {
                boolean loaded = level.getChunkSource().hasChunk(centre.x - r + cx, centre.z - r + cz);
                for (int bx = 0; bx < ppc; bx++) {
                    for (int bz = 0; bz < ppc; bz++) {
                        int px = cx * ppc + bx, pz = cz * ppc + bz;
                        int wx = x0 + cx * 16 + bx * step + step / 2, wz = z0 + cz * 16 + bz * step + step / 2;
                        img.setPixelRGBA(px, pz, loaded ? colourAt(level, p, wx, wz) : UNEXPLORED);
                    }
                }
            }
        }
        terrain.upload();
        built = claims;
    }

    /** Map colour of a column (ABGR), shaded by slope like vanilla maps; water by depth. */
    private static int colourAt(ClientLevel level, BlockPos.MutableBlockPos p, int x, int z) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int min = level.getMinBuildHeight();
        BlockState state = level.getBlockState(p.set(x, y, z));
        // Skip blocks maps don't draw (glass, air above leaves...).
        while (y > min && state.getMapColor(level, p) == MapColor.NONE) {
            state = level.getBlockState(p.set(x, --y, z));
        }
        MapColor colour = state.getMapColor(level, p);
        if (colour == MapColor.NONE) return UNEXPLORED;
        MapColor.Brightness b;
        if (!state.getFluidState().isEmpty()) {
            int depth = 0;
            while (depth < 12 && !level.getBlockState(p.set(x, y - depth - 1, z)).getFluidState().isEmpty()) depth++;
            b = depth < 2 ? MapColor.Brightness.HIGH : depth < 5 ? MapColor.Brightness.NORMAL
                    : depth < 9 ? MapColor.Brightness.LOW : MapColor.Brightness.LOWEST;
        } else {
            int north = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1) - 1;
            b = y > north ? MapColor.Brightness.HIGH : y < north ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
        }
        return colour.calculateRGBColor(b);
    }

    /** The family's colour (RGB): spread round the colour wheel by its index. */
    private static int familyColour(int index) {
        float hue = (index * 0.618034f) % 1f;
        return java.awt.Color.HSBtoRGB(hue, 0.85f, 0.95f) & 0xFFFFFF;
    }

    /** ABGR pixel for an abundance: clear when there's none, more opaque the richer. */
    private static int depositPixel(int rgb, double a) {
        if (a < 0.02) return 0;
        int alpha = (int) (70 + 175 * a);
        int r = (rgb >> 16) & 0xFF, gr = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return alpha << 24 | b << 16 | gr << 8 | r;
    }

    /** One pixel per chunk, the family's colour, opacity by abundance. */
    private void buildDeposits(dev.concord.network.DepositMapPayload d) {
        int size = 2 * d.radius() + 1;
        if (depositTexture == null || depositSize != size) {
            if (depositTexture != null) minecraft.getTextureManager().release(DEPOSITS);
            depositTexture = new DynamicTexture(new NativeImage(size, size, true));
            depositSize = size;
            minecraft.getTextureManager().register(DEPOSITS, depositTexture);
        }
        NativeImage img = depositTexture.getPixels();
        if (img == null) return;
        int rgb = familyColour(d.family());
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) img.setPixelRGBA(x, z, depositPixel(rgb, d.at(x, z)));
        }
        depositTexture.upload();
        depositsBuilt = d;
    }

    /** A pixel a sample: white where it's calmest, black where it's windiest. */
    private void buildWind(dev.concord.network.WindMapPayload w) {
        int size = w.size();
        if (windTexture == null || windSize != size) {
            if (windTexture != null) minecraft.getTextureManager().release(WIND);
            windTexture = new DynamicTexture(new NativeImage(size, size, true));
            windSize = size;
            minecraft.getTextureManager().register(WIND, windTexture);
        }
        NativeImage img = windTexture.getPixels();
        if (img == null) return;
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int v = 255 - (int) Math.round(w.shade(x, z) * 255);
                img.setPixelRGBA(x, z, 0xE0000000 | v << 16 | v << 8 | v);
            }
        }
        windTexture.upload();
        windBuilt = w;
    }

    /** Streaks the way it blows, longer where it's windier, about a dozen across. */
    private void drawStreaks(GuiGraphics g, dev.concord.network.WindMapPayload w) {
        int size = w.size();
        int every = Math.max(1, Math.round(size / 12f));
        double px = mapSize / (double) size;
        for (int sz = every / 2; sz < size; sz += every) {
            for (int sx = every / 2; sx < size; sx += every) {
                double[] t = dev.concord.sim.wind.Wind.toward(w.from(sx, sz));
                double len = every * px * (0.35 + 0.3 * w.shade(sx, sz));
                double cx = gridX + (sx + 0.5) * px, cy = gridY + (sz + 0.5) * px;
                double ax = cx - t[0] * len / 2, ay = cy - t[1] * len / 2;
                int steps = (int) Math.ceil(len);
                for (int i = 0; i <= steps; i++) {
                    double f = i / (double) Math.max(1, steps);
                    int x = (int) Math.round(ax + t[0] * len * f), y = (int) Math.round(ay + t[1] * len * f);
                    g.fill(x, y, x + 1, y + 1, STREAK);
                }
                // The head: two short barbs back from the downwind end.
                double hx = ax + t[0] * len, hy = ay + t[1] * len;
                for (int side = -1; side <= 1; side += 2) {
                    double bx = -t[0] * 0.8 + side * -t[1] * 0.6, by = -t[1] * 0.8 + side * t[0] * 0.6;
                    for (int i = 1; i <= 3; i++) {
                        int x = (int) Math.round(hx + bx * i), y = (int) Math.round(hy + by * i);
                        g.fill(x, y, x + 1, y + 1, STREAK);
                    }
                }
            }
        }
    }

    private static final String[] POINTS = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};

    private static Component compass(double from) {
        return Component.translatable("concord.compass." + POINTS[dev.concord.sim.wind.Wind.point(from)]);
    }

    /** The wind's key under its button: the shades' scale and today's prevailing direction. */
    private void drawWindKey(GuiGraphics g) {
        if (!canSeeDeposits() || !ClientState.layerWind) return;
        int lx = panelX + panelW - LEGEND, y = windKeyTop();
        dev.concord.network.WindMapPayload w = ClientState.wind;
        int bw = LEGEND - 10;
        for (int i = 0; i < bw; i++) {
            int v = 255 - Math.round(i * 255f / (bw - 1));
            g.fill(lx + i, y, lx + i + 1, y + 6, 0xFF000000 | v << 16 | v << 8 | v);
        }
        g.renderOutline(lx - 1, y - 1, bw + 2, 8, 0xFF606060);
        if (w == null) return;
        String lo = String.format(java.util.Locale.ROOT, "%.1f", w.scale().lo()), hi = String.format(java.util.Locale.ROOT, "%.1f m/s", w.scale().hi());
        g.drawString(font, lo, lx, y + 9, 0xFF909090);
        g.drawString(font, hi, lx + bw - font.width(hi), y + 9, 0xFF909090);
        g.drawString(font, Component.translatable("concord.screen.map.wind_from", compass(w.scale().from())), lx, y + 20, 0xFF909090);
    }

    private int windKeyTop() {
        return panelY + 28 + 56 + (ClientState.layerDeposits ? 38 : 0);
    }

    @Override
    public void removed() {
        if (terrain != null) {
            minecraft.getTextureManager().release(TERRAIN);
            terrain = null;
        }
        if (depositTexture != null) {
            minecraft.getTextureManager().release(DEPOSITS);
            depositTexture = null;
        }
        if (windTexture != null) {
            minecraft.getTextureManager().release(WIND);
            windTexture = null;
        }
        super.removed();
    }

    // ---- drawing ----

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG);
        g.renderOutline(panelX, panelY, panelW, panelH, LINE);
        g.fill(panelX, panelY + 22, panelX + panelW, panelY + 23, LINE);
        g.fill(panelX + panelW - LEGEND - 8, panelY + 23, panelX + panelW - LEGEND - 7, panelY + panelH - 36, LINE);
        g.fill(panelX, panelY + panelH - 36, panelX + panelW, panelY + panelH - 35, LINE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, title, panelX + 10, panelY + 8, 0xFFFFD27F);
        if (minecraft != null && minecraft.level != null) {
            long time = minecraft.level.getDayTime();
            dev.concord.sim.Calendar.Date date = dev.concord.sim.Calendar.of(time);
            g.drawString(font, Component.translatable("concord.screen.map.date", dev.concord.sim.Timetables.clock(time),
                    Component.translatable("concord.day." + date.weekday()), date.day(),
                    Component.translatable("concord.month." + date.month()), date.year()), panelX + 18 + font.width(title), panelY + 8, 0xFF909090);
        }

        ClaimsPayload claims = ClientState.map().payload();
        if (claims == null) {
            g.drawCenteredString(font, Component.translatable("concord.screen.map.loading"), width / 2, height / 2, 0xA0A0A0);
            return;
        }
        layout(claims);
        if (built != claims) buildTerrain(claims);
        String zoom = Component.translatable("concord.screen.map.zoom", n, n).getString();
        g.drawString(font, zoom, panelX + panelW - LEGEND - 14 - font.width(zoom), panelY + 8, 0xFF909090);

        ChunkPos centre = new ChunkPos(claims.centre());
        int r = claims.radius();
        int size = mapSize;

        // Terrain, with unexplored chunks dark underneath.
        g.fill(gridX - 1, gridY - 1, gridX + size + 1, gridY + size + 1, 0xFF000000);
        g.fill(gridX, gridY, gridX + size, gridY + size, UNEXPLORED);
        if (terrain != null) {
            g.blit(TERRAIN, gridX, gridY, size, size, 0, 0, terrainSize, terrainSize, terrainSize, terrainSize);
        }

        // Deposits, when they're for this view.
        dev.concord.network.DepositMapPayload dep = ClientState.layerDeposits ? ClientState.deposits : null;
        if (dep != null && (dep.centre() != claims.centre() || dep.radius() != r)) dep = null;
        if (dep != null) {
            if (depositsBuilt != dep) buildDeposits(dep);
            // Plain blit draws partly transparent pixels as solid; blend so the terrain shows through.
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            g.blit(DEPOSITS, gridX, gridY, size, size, 0, 0, depositSize, depositSize, depositSize, depositSize);
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        }

        // Wind, when it's for this view.
        dev.concord.network.WindMapPayload wind = ClientState.layerWind && canSeeDeposits() ? ClientState.wind : null;
        if (wind != null && (wind.centre() != claims.centre() || wind.radius() != r)) wind = null;
        if (wind != null) {
            if (windBuilt != wind) buildWind(wind);
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            g.blit(WIND, gridX, gridY, size, size, 0, 0, windSize, windSize, windSize, windSize);
            com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            drawStreaks(g, wind);
        }

        // Faint chunk grid, then claims: a tint and a solid edge where the owner changes.
        if (cell >= 6) {
            for (int i = 1; i < n; i++) {
                g.fill(px(i), gridY, px(i) + 1, gridY + size, 0x18000000);
                g.fill(gridX, py(i), gridX + size, py(i) + 1, 0x18000000);
            }
        }
        int edge = cell >= 10 ? 2 : 1;
        for (ClaimsPayload.Cell c : ClientState.layerClaims ? claims.cells() : List.<ClaimsPayload.Cell>of()) {
            ChunkPos cp = new ChunkPos(c.chunk());
            int dx = cp.x - centre.x + r, dz = cp.z - centre.z + r;
            if (dx < 0 || dz < 0 || dx >= n || dz >= n) continue;
            int x = px(dx), y = py(dz), cw = px(dx + 1) - x, ch = py(dz + 1) - y;
            ClaimsPayload.Owner o = claims.owners().get(c.owner());
            int rgb = o.colour() & 0xFFFFFF;
            g.fill(x, y, x + cw, y + ch, 0x60000000 | rgb);
            int solid = 0xFF000000 | rgb;
            if (owner(claims, cp.x, cp.z - 1) != c.owner()) g.fill(x, y, x + cw, y + edge, solid);
            if (owner(claims, cp.x, cp.z + 1) != c.owner()) g.fill(x, y + ch - edge, x + cw, y + ch, solid);
            if (owner(claims, cp.x - 1, cp.z) != c.owner()) g.fill(x, y, x + edge, y + ch, solid);
            if (owner(claims, cp.x + 1, cp.z) != c.owner()) g.fill(x + cw - edge, y, x + cw, y + ch, solid);
        }

        int hover = hoverChunk(mouseX, mouseY, claims);
        ClaimsPayload.Structure hoverStructure = ClientState.layerStructures ? structureAt(mouseX, mouseY, claims) : null;

        // Structures: footprint of their working space when zoomed in enough, and their block as an icon.
        if (ClientState.layerStructures) {
            float scale = (float) (cell / 16);
            int ox = (centre.x - r) * 16, oz = (centre.z - r) * 16;
            if (cell >= 8) {
                for (ClaimsPayload.Structure st : claims.structures()) {
                    boolean sel = st.pos().equals(selected);
                    for (Box b : st.footprint()) {
                        int x1 = gridX + Math.round((b.minX() - ox) * scale), z1 = gridY + Math.round((b.minZ() - oz) * scale);
                        int x2 = gridX + Math.round((b.maxX() + 1 - ox) * scale), z2 = gridY + Math.round((b.maxZ() + 1 - oz) * scale);
                        g.fill(x1, z1, x2, z2, sel ? 0x50FFD27F : 0x30FFFFFF);
                        g.renderOutline(x1, z1, Math.max(1, x2 - x1), Math.max(1, z2 - z1), sel ? 0xFFFFD27F : 0xB0FFFFFF);
                    }
                }
            }
            float iconScale = Mth.clamp((float) (cell / 16), 0.5f, 0.75f);
            for (ClaimsPayload.Structure st : claims.structures()) {
                float sx = structureX(st, centre, r), sy = structureY(st, centre, r);
                boolean sel = st.pos().equals(selected);
                if (sel || st == hoverStructure) {
                    int ring = (int) (9 * iconScale + 3);
                    g.fill((int) sx - ring, (int) sy - ring, (int) sx + ring, (int) sy + ring, sel ? 0xA0FFD27F : 0x60FFFFFF);
                }
                g.pose().pushPose();
                g.pose().translate(sx, sy, 100);
                g.pose().scale(iconScale, iconScale, 1f);
                g.renderItem(icon(st), -8, -8);
                g.pose().popPose();
            }
        }

        // The player, as an arrow pointing where they're looking.
        if (minecraft.player != null) {
            double px = gridX + (minecraft.player.getX() - (centre.x - r) * 16) * cell / 16.0;
            double pz = gridY + (minecraft.player.getZ() - (centre.z - r) * 16) * cell / 16.0;
            g.pose().pushPose();
            g.pose().translate(px, pz, 200);
            g.pose().mulPose(Axis.ZP.rotationDegrees(minecraft.player.getYRot() + 180f));
            arrow(g);
            g.pose().popPose();
        }

        // Compass.
        g.drawCenteredString(font, "N", gridX + size / 2, gridY - 10, 0xFFFFFFFF);
        g.drawCenteredString(font, "S", gridX + size / 2, gridY + size + 3, 0xFF909090);
        g.drawString(font, "W", gridX - 8, gridY + size / 2 - 4, 0xFF909090);
        g.drawString(font, "E", gridX + size + 3, gridY + size / 2 - 4, 0xFF909090);

        hoveredRow = null;
        drawDepositKey(g);
        drawWindKey(g);
        if (selected != null) {
            drawInfo(g);
        } else {
            drawLegend(g, claims, mouseX, mouseY);
        }

        // What's under the mouse.
        if (hoveredRow != null) {
            g.renderComponentTooltip(font, List.of(Component.translatable(hoveredRow.travel()
                    ? "concord.screen.map.legend_hint_travel" : "concord.screen.map.legend_hint")), mouseX, mouseY);
        } else if (hoverStructure != null) {
            List<Component> lines = new ArrayList<>();
            lines.add(icon(hoverStructure).getHoverName().copy().withStyle(ChatFormatting.WHITE));
            if (hoverStructure.owner() >= 0) {
                lines.add(Component.literal(claims.owners().get(hoverStructure.owner()).settlement()).withStyle(ChatFormatting.GRAY));
            }
            lines.add(Component.translatable("concord.screen.map.structure_hint").withStyle(ChatFormatting.DARK_GRAY));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (hover >= 0) {
            int cx = centre.x - r + hover % n, cz = centre.z - r + hover / n;
            int idx = owner(claims, cx, cz);
            List<Component> lines = new ArrayList<>();
            if (idx < 0) {
                lines.add(Component.translatable("concord.screen.map.unclaimed").withStyle(ChatFormatting.GRAY));
            } else {
                ClaimsPayload.Owner o = claims.owners().get(idx);
                lines.add(Component.literal(o.settlement() + (o.capital() ? " ★" : "")).withStyle(ChatFormatting.WHITE));
                lines.add(Component.translatable("concord.screen.map.colony", o.colony()).withStyle(ChatFormatting.GRAY));
            }
            if (dep != null) {
                double a = dep.at(hover % n, hover / n);
                String fam = Component.translatable(familyKey(dep)).getString();
                Component band;
                if (minecraft.level != null && minecraft.level.getChunkSource().hasChunk(cx, cz)) {
                    int ground = minecraft.level.getHeight(Heightmap.Types.WORLD_SURFACE, cx * 16 + 8, cz * 16 + 8);
                    band = Component.translatable("concord.screen.map.deposit_y", ground - dep.band().max(), ground - dep.band().min());
                } else {
                    band = Component.translatable("concord.screen.map.deposit_depth", dep.band().min(), dep.band().max());
                }
                lines.add(Component.literal(fam + " " + Math.round(a * 100) + "% · ").append(band)
                        .withColor(0xFF000000 | familyColour(dep.family())));
            }
            if (wind != null) {
                double sp = mapSize / (double) wind.size();
                int sx = Mth.clamp((int) ((mouseX - gridX) / sp), 0, wind.size() - 1), sz = Mth.clamp((int) ((mouseY - gridY) / sp), 0, wind.size() - 1);
                lines.add(Component.translatable("concord.screen.map.wind_here",
                        String.format(java.util.Locale.ROOT, "%.1f", wind.speed(sx, sz)), compass(wind.from(sx, sz))).withColor(0xFF000000 | STREAK));
            }
            lines.add(Component.translatable("concord.screen.map.chunk", cx, cz, cx * 16, cz * 16).withStyle(ChatFormatting.DARK_GRAY));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** A small white arrow with a dark outline, pointing up before rotation. */
    private static void arrow(GuiGraphics g) {
        for (int k = 0; k < 6; k++) {
            g.fill(-k - 1, -5 + k, k + 2, -4 + k + 1, 0xFF000000);
        }
        g.fill(-3, 1, 4, 3, 0xFF000000);
        for (int k = 0; k < 5; k++) {
            g.fill(-k, -4 + k, k + 1, -3 + k, 0xFFFFFFFF);
        }
        g.fill(-2, 1, 3, 2, 0xFFFFFFFF);
    }

    private static String familyKey(dev.concord.network.DepositMapPayload d) {
        if (d.families().isEmpty()) return "concord.screen.map.no_families";
        return "concord.family." + d.families().get(d.family()).replace(':', '.');
    }

    /** Where the legend starts: under the layer buttons, and the deposit picker and key when shown. */
    private int legendTop() {
        int y = panelY + 70;
        if (canSeeDeposits()) y += 18;
        if (canSeeDeposits() && ClientState.layerDeposits) y += 38;
        if (canSeeDeposits() && ClientState.layerWind) y += 32;
        return y;
    }

    /** The deposit picker's name and the abundance key, under the Deposits button. */
    private void drawDepositKey(GuiGraphics g) {
        if (!canSeeDeposits() || !ClientState.layerDeposits) return;
        int lx = panelX + panelW - LEGEND, ly = panelY + 28;
        dev.concord.network.DepositMapPayload d = ClientState.deposits;
        String name = d == null ? "…" : Component.translatable(familyKey(d)).getString();
        name = font.plainSubstrByWidth(name, LEGEND - 50);
        g.drawCenteredString(font, name, lx + (LEGEND - 10) / 2, ly + 58, 0xFFFFFFFF);
        int rgb = d == null ? 0xFFFFFF : familyColour(d.family());
        int kx = lx, ky = ly + 76, w = (LEGEND - 10) / KEY.length;
        for (double k : KEY) {
            int abgr = depositPixel(rgb, k);
            int argb = (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
            g.fill(kx, ky, kx + 8, ky + 8, UNEXPLORED);
            g.fill(kx, ky, kx + 8, ky + 8, argb);
            g.drawString(font, Math.round(k * 100) + "%", kx + 10, ky, 0xFF909090);
            kx += w;
        }
    }

    private void drawLegend(GuiGraphics g, ClaimsPayload claims, int mouseX, int mouseY) {
        int x = panelX + panelW - LEGEND, y = legendTop();
        legendRows.clear();
        int bottom = panelY + panelH - 44;
        if (claims.owners().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.map.none"), x, y, 0xFF909090);
            y += 16;
        } else {
            Map<String, List<ClaimsPayload.Owner>> byColony = new LinkedHashMap<>();
            for (ClaimsPayload.Owner o : claims.owners()) {
                byColony.computeIfAbsent(o.colony(), k -> new ArrayList<>()).add(o);
            }
            for (Map.Entry<String, List<ClaimsPayload.Owner>> e : byColony.entrySet()) {
                if (y > bottom - 24) break;
                boolean mine = e.getValue().get(0).mine();
                String colony = font.plainSubstrByWidth(e.getKey(), LEGEND - 40);
                g.drawString(font, colony, x, y, 0xFFFFD27F);
                if (mine) g.drawString(font, Component.translatable("concord.screen.map.yours"), x + font.width(colony) + 4, y, 0xFF909090);
                y += 12;
                for (ClaimsPayload.Owner o : e.getValue()) {
                    if (y > bottom - 12) break;
                    // Every row picks its settlement's Town Hall; your own can be travelled to from the panel.
                    LegendRow row = new LegendRow(x, y - 1, LEGEND - 10, 11, o.hall(), o.travel());
                    legendRows.add(row);
                    if (mouseX >= row.x() && mouseX < row.x() + row.w() && mouseY >= row.y() && mouseY < row.y() + row.h()) {
                        g.fill(row.x(), row.y(), row.x() + row.w(), row.y() + row.h(), 0x30FFFFFF);
                        hoveredRow = row;
                    }
                    g.fill(x + 4, y, x + 12, y + 8, 0xFF000000 | o.colour());
                    g.renderOutline(x + 4, y, 8, 8, 0xFF000000);
                    String name = font.plainSubstrByWidth(o.settlement(), LEGEND - 34) + (o.capital() ? " ★" : "");
                    g.drawString(font, name, x + 16, y, 0xFFFFFFFF);
                    y += 11;
                }
                y += 6;
            }
        }
        // Key.
        int ky = Math.max(y + 4, bottom - 30);
        g.fill(x, ky - 6, x + LEGEND - 10, ky - 5, LINE);
        g.fill(x + 4, ky, x + 12, ky + 8, UNEXPLORED);
        g.renderOutline(x + 4, ky, 8, 8, 0xFF606060);
        g.drawString(font, Component.translatable("concord.screen.map.key.unexplored"), x + 16, ky, 0xFF909090);
        ky += 11;
        g.pose().pushPose();
        g.pose().translate(x + 8, ky + 4, 0);
        g.pose().scale(0.5f, 0.5f, 1f);
        g.renderItem(new ItemStack(ConcordRegistry.TOWN_HALL_ITEM.get()), -8, -8);
        g.pose().popPose();
        g.drawString(font, Component.translatable("concord.screen.map.key.structure"), x + 16, ky, 0xFF909090);
        ky += 11;
        g.pose().pushPose();
        g.pose().translate(x + 8, ky + 4, 0);
        arrow(g);
        g.pose().popPose();
        g.drawString(font, Component.translatable("concord.screen.map.key.you"), x + 16, ky, 0xFF909090);
    }

    private static int owner(ClaimsPayload claims, int cx, int cz) {
        return ClientState.map().ownerIndex(ChunkPos.asLong(cx, cz));
    }

    private int chunkIndex(int cx, int cz, ChunkPos centre, int r) {
        int dx = cx - centre.x + r, dz = cz - centre.z + r;
        return dx < 0 || dz < 0 || dx >= n || dz >= n ? -1 : dz * n + dx;
    }

    /** Screen x of the west edge of the i-th chunk column (and py for rows), rounded so neighbours meet exactly. */
    private int px(int i) {
        return gridX + (int) Math.round(i * cell);
    }

    private int py(int i) {
        return gridY + (int) Math.round(i * cell);
    }

    /** Index (row * n + column) of the chunk under the mouse, or -1. */
    private int hoverChunk(double mx, double my, ClaimsPayload claims) {
        if (cell <= 0 || mx < gridX || my < gridY || mx >= gridX + mapSize || my >= gridY + mapSize) return -1;
        return (int) ((my - gridY) / cell) * n + (int) ((mx - gridX) / cell);
    }

    private float structureX(ClaimsPayload.Structure st, ChunkPos centre, int r) {
        return (float) (gridX + (st.pos().getX() - (centre.x - r) * 16 + 0.5) * cell / 16);
    }

    private float structureY(ClaimsPayload.Structure st, ChunkPos centre, int r) {
        return (float) (gridY + (st.pos().getZ() - (centre.z - r) * 16 + 0.5) * cell / 16);
    }

    /** The structure whose icon is under the mouse, nearest first. */
    private ClaimsPayload.Structure structureAt(double mx, double my, ClaimsPayload claims) {
        ChunkPos centre = new ChunkPos(claims.centre());
        int r = claims.radius();
        float reach = Math.max(6, 9 * Mth.clamp((float) (cell / 16), 0.5f, 0.75f) + 2);
        ClaimsPayload.Structure best = null;
        double bestD = reach * reach;
        for (ClaimsPayload.Structure st : claims.structures()) {
            double dx = mx - structureX(st, centre, r), dy = my - structureY(st, centre, r);
            double d = dx * dx + dy * dy;
            if (d <= bestD) {
                bestD = d;
                best = st;
            }
        }
        return best;
    }

    private static ItemStack icon(ClaimsPayload.Structure st) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(st.block())));
    }

    /** The selected structure's details, in place of the legend. */
    private void drawInfo(GuiGraphics g) {
        int x = panelX + panelW - LEGEND, y = legendTop();
        if (info == null) {
            g.drawString(font, Component.translatable("concord.screen.map.loading"), x, y, 0xFF909090);
            return;
        }
        for (Component line : info.lines()) {
            for (FormattedCharSequence part : font.split(line, LEGEND - 12)) {
                g.drawString(font, part, x, y, 0xFFFFFFFF);
                y += 10;
            }
            y += 2;
        }
        y += 4;
        for (FormattedCharSequence part : font.split(Component.translatable("concord.screen.map.locate_hint"), LEGEND - 12)) {
            g.drawString(font, part, x, y, 0xFF707070);
            y += 10;
        }
    }

    // ---- input ----

    /** Click a structure for its details (ctrl-click to point it out in the world); click elsewhere to go back. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0 && selected == null) {
            for (LegendRow row : legendRows) {
                if (mouseX >= row.x() && mouseX < row.x() + row.w() && mouseY >= row.y() && mouseY < row.y() + row.h()) {
                    select(row.hall());
                    return true;
                }
            }
        }
        ClaimsPayload claims = ClientState.map().payload();
        if (button != 0 || claims == null || hoverChunk(mouseX, mouseY, claims) < 0) return false;
        ClaimsPayload.Structure st = ClientState.layerStructures ? structureAt(mouseX, mouseY, claims) : null;
        if (st != null && hasControlDown()) {
            ClientState.highlight(List.of(st.pos()), false);
            onClose();
            return true;
        }
        select(st == null ? null : st.pos());
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            zoom(scrollY > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
