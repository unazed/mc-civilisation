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
 * player as an arrow. North is up. Scroll or use − / + to zoom, drag to move it. The side column is the Map tab
 * (claims and structures, the settlements, a picked structure's details) and, for those who may see
 * them, the Survey tab: the survey views (one on at a time) and the panel of the one that's on.
 */
public class ClaimMapScreen extends Screen {
    private static final ResourceLocation TERRAIN = ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_map_terrain");
    private static final int MIN_RADIUS = 2, MAX_RADIUS = 16;
    /** A survey view's row in the Survey tab's list. */
    private static final int VIEW_ROW = 12;
    private static final int LEGEND = 170;
    private static final int PANEL_BG = 0xC0101010, LINE = 0xFF3A3A3A, UNEXPLORED = 0xFF1C1C1C;

    private DynamicTexture terrain;
    /** The side column's tabs (Map, Survey), for those who may see the survey views; else null. */
    private dev.concord.client.ui.Tabs tabs;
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
    /** The map square's corner; the grid's is this and however far it's being dragged. */
    private int frameX, frameY;
    /** The mouse is down on the map: where, whether it has moved enough to be a drag, and how far the map is off by (pixels). */
    private boolean pressed, dragged;
    private double pressX, pressY, offX, offY;
    /** The map on screen last frame: its centre and radius, so a drag carries on over the new one. */
    private long lastCentre;
    private int lastRadius = -1;
    /** A map asked for while dragging hasn't come yet. */
    private boolean asked;
    /** A wanted chunk whose path stays up (clicked), the one last asked about, and the answer. */
    private Long pinned, pathOf;
    private dev.concord.network.ClaimPathPayload path;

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
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.map.centre"), b -> {
            ClientState.mapDragged = null;
            request();
        }).bounds(panelX + 58, by, 50, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(right - 80, by, 80, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.map.refresh"), b -> request())
                .bounds(right - 166, by, 80, 20).build());

        // The side column: its tabs, then the Map tab's layer toggles or the survey view's own buttons.
        int lx = panelX + panelW - LEGEND, lw = (LEGEND - 14) / 2;
        tabs = canSeeDeposits() ? new dev.concord.client.ui.Tabs("claim_map", List.of(
                Component.translatable("concord.screen.map.tab.map"), Component.translatable("concord.screen.map.tab.survey"))) : null;
        if (surveyOpen()) {
            Survey view = survey();
            if (view != null) view.widgets(this::addRenderableWidget, this::rebuildWidgets, lx, surveyPanelTop(), LEGEND - 10);
            return;
        }
        int ly = sideTop();
        layerButton("claims", lx, ly, lw, ClientState.layerClaims, () -> ClientState.layerClaims = !ClientState.layerClaims);
        layerButton("structures", lx + lw + 4, ly, lw, ClientState.layerStructures,
                () -> ClientState.layerStructures = !ClientState.layerStructures);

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
        // A picked structure's details are on the Map tab.
        if (pos != null && tabs != null) tabs.open(0);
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

    /** The survey view that's on, for those who may see them. */
    private Survey survey() {
        return canSeeDeposits() ? Survey.of(ClientState.surveyView) : null;
    }

    /** Whether the side column shows the Survey tab. */
    private boolean surveyOpen() {
        return tabs != null && tabs.open() == 1;
    }

    /** Where the side column's own content starts: under its tabs, if it has them. */
    private int sideTop() {
        return panelY + 28 + (tabs == null ? 0 : dev.concord.client.ui.Tabs.HEIGHT + 2);
    }

    private dev.concord.client.ui.Rect tabStrip() {
        return new dev.concord.client.ui.Rect(panelX + panelW - LEGEND, panelY + 28, LEGEND - 10, dev.concord.client.ui.Tabs.HEIGHT);
    }

    /** Where the survey view's panel starts: under the list of views and a line. */
    private int surveyPanelTop() {
        return sideTop() + Survey.ALL.size() * VIEW_ROW + 8;
    }

    private dev.concord.client.ui.Rect viewRow(int i) {
        return new dev.concord.client.ui.Rect(panelX + panelW - LEGEND, sideTop() + i * VIEW_ROW, LEGEND - 10, VIEW_ROW - 1);
    }

    /** Turns a survey view on, or off if it's the one that's on. */
    private void pick(Survey view) {
        ClientState.surveyView = view.id().equals(ClientState.surveyView) ? "" : view.id();
        if (ClientState.mapRadius > maxRadius()) ClientState.mapRadius = MAX_RADIUS;
        request();
        rebuildWidgets();
    }

    private int maxRadius() {
        return survey() != null ? ClaimsPayload.DEPOSIT_RADIUS : MAX_RADIUS;
    }

    /** What the kit's tabs ask of a screen: the font and the mouse. */
    private dev.concord.client.ui.UiContext ui(int mouseX, int mouseY) {
        return new dev.concord.client.ui.UiContext() {
            @Override
            public net.minecraft.client.gui.Font font() {
                return font;
            }

            @Override
            public int mouseX() {
                return mouseX;
            }

            @Override
            public int mouseY() {
                return mouseY;
            }

            @Override
            public <T extends net.minecraft.client.gui.components.AbstractWidget> T add(T widget) {
                return addRenderableWidget(widget);
            }

            @Override
            public void tooltip(List<Component> lines) {
            }

            @Override
            public void navigate(String path, String focus) {
            }

            @Override
            public void rebuild() {
                rebuildWidgets();
            }

            @Override
            public void popup(dev.concord.client.ui.Popup popup) {
            }
        };
    }

    private void zoom(int step) {
        // Bigger steps further out, so a wide survey view doesn't take forty clicks.
        int by = Math.max(1, ClientState.mapRadius / 8);
        int r = Mth.clamp(ClientState.mapRadius + step * by, MIN_RADIUS, maxRadius());
        if (r != ClientState.mapRadius) {
            ClientState.mapRadius = r;
            request();
        }
    }

    private static void request() {
        PacketDistributor.sendToServer(new ClaimsRequestPayload(ClientState.mapCentre(), ClientState.mapRadius, true));
        // The server only answers those who may see it.
        Survey view = Survey.of(ClientState.surveyView);
        if (view != null) view.request(ClientState.mapRadius);
    }

    private void layout(ClaimsPayload claims) {
        n = 2 * claims.radius() + 1;
        int mapArea = Math.min(panelH - 70, panelW - LEGEND - 30);
        mapSize = mapArea;
        cell = mapArea / (double) n;
        frameX = panelX + 12;
        frameY = panelY + 30;
        if (lastRadius != claims.radius()) {
            offX = offY = 0;
        } else if (lastCentre != claims.centre()) {
            offX = pressed ? offX + (ChunkPos.getX(claims.centre()) - ChunkPos.getX(lastCentre)) * cell : 0;
            offY = pressed ? offY + (ChunkPos.getZ(claims.centre()) - ChunkPos.getZ(lastCentre)) * cell : 0;
        }
        lastCentre = claims.centre();
        lastRadius = claims.radius();
        gridX = frameX + (int) Math.round(offX);
        gridY = frameY + (int) Math.round(offY);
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

    @Override
    public void removed() {
        if (terrain != null) {
            minecraft.getTextureManager().release(TERRAIN);
            terrain = null;
        }
        for (Survey view : Survey.ALL) view.close();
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
            dev.concord.sim.Calendar.Date date = dev.concord.compat.Seasons.date(minecraft.level);
            g.drawString(font, Component.translatable("concord.screen.map.date", dev.concord.sim.Timetables.clock(time),
                    Component.translatable("concord.day." + date.weekday()), date.day(),
                    Component.translatable(dev.concord.compat.Seasons.monthKey(date.month())), date.year()), panelX + 18 + font.width(title), panelY + 8, 0xFF909090);
        }

        ClaimsPayload claims = ClientState.map().payload();
        if (claims == null) {
            g.drawCenteredString(font, Component.translatable("concord.screen.map.loading"), width / 2, height / 2, 0xA0A0A0);
            return;
        }
        layout(claims);
        if (built != claims) {
            buildTerrain(claims);
            asked = false;
            pathOf = null; // another map: the path may have changed with it
        }
        String zoom = Component.translatable("concord.screen.map.zoom", n, n).getString();
        g.drawString(font, zoom, panelX + panelW - LEGEND - 14 - font.width(zoom), panelY + 8, 0xFF909090);

        ChunkPos centre = new ChunkPos(claims.centre());
        int r = claims.radius();
        int size = mapSize;

        // Terrain, with unexplored chunks dark underneath.
        g.fill(frameX - 1, frameY - 1, frameX + size + 1, frameY + size + 1, 0xFF000000);
        g.fill(frameX, frameY, frameX + size, frameY + size, UNEXPLORED);
        g.enableScissor(frameX, frameY, frameX + size, frameY + size);
        if (terrain != null) {
            g.blit(TERRAIN, gridX, gridY, size, size, 0, 0, terrainSize, terrainSize, terrainSize, terrainSize);
        }

        // The survey view that's on, over the terrain.
        Survey view = survey();
        Survey.Area area = new Survey.Area(gridX, gridY, size, claims.centre(), r);
        if (view != null) view.draw(g, area);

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

        if (ClientState.layerClaims) for (ClaimsPayload.Growth w : claims.growth()) {
            outline(g, new java.util.HashSet<>(w.wanted()), centre, r, 0xFFFFD27F);
            if (w.ticks() >= 0) dashes(g, w.next(), centre, r, 0xFF000000 | claims.owners().get(w.owner()).colour());
        }

        int hover = hoverChunk(mouseX, mouseY, claims);
        Long pointed = hover < 0 ? null : wanted(claims, ChunkPos.asLong(centre.x - r + hover % n, centre.z - r + hover / n));
        if (pinned != null && wanted(claims, pinned) == null) pinned = null;
        Long shown = !ClientState.layerClaims ? null : pointed != null ? pointed : pinned;
        if (shown != null) {
            // One answer does for its whole group.
            if (pathOf == null || !shown.equals(pathOf) && (path == null || !path.group().contains(shown))) {
                pathOf = shown;
                PacketDistributor.sendToServer(new dev.concord.network.ClaimPathRequestPayload(shown));
            }
            if (path != null && path.group().contains(shown)) drawPath(g, centre, r);
        }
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

        g.disableScissor();

        // Compass.
        g.drawCenteredString(font, "N", frameX + size / 2, frameY - 10, 0xFFFFFFFF);
        g.drawCenteredString(font, "S", frameX + size / 2, frameY + size + 3, 0xFF909090);
        g.drawString(font, "W", frameX - 8, frameY + size / 2 - 4, 0xFF909090);
        g.drawString(font, "E", frameX + size + 3, frameY + size / 2 - 4, 0xFF909090);

        hoveredRow = null;
        if (tabs != null) tabs.render(g, ui(mouseX, mouseY), tabStrip());
        if (surveyOpen()) {
            legendRows.clear();
            drawSurvey(g, view, mouseX, mouseY);
        } else if (selected != null) {
            drawInfo(g);
        } else {
            drawLegend(g, claims, mouseX, mouseY);
        }

        // What's under the mouse.
        if (dragged) return;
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
                long at = ChunkPos.asLong(cx, cz);
                for (ClaimsPayload.Growth w : claims.growth()) {
                    if (w.ticks() >= 0 && w.next() == at) lines.add(Component.translatable("concord.screen.map.claimed_in", time(w.ticks())).withStyle(ChatFormatting.WHITE));
                }
                if (pointed != null && path != null && path.group().contains(at)) {
                    if (path.path().isEmpty()) {
                        lines.add(Component.translatable("concord.screen.map.no_path").withStyle(ChatFormatting.WHITE));
                    } else {
                        lines.add((path.group().size() > 1 ? Component.translatable("concord.screen.map.all_reached_in", path.group().size(), time(path.ticks()))
                                : Component.translatable("concord.screen.map.reached_in", time(path.ticks()))).withStyle(ChatFormatting.WHITE));
                        lines.add(Component.translatable("concord.screen.map.path_needs", path.path().size(), path.people()).withStyle(ChatFormatting.GRAY));
                    }
                }
                if (wantable(claims, cx, cz)) {
                    boolean wanted = claims.growth().stream().anyMatch(w -> w.wanted().contains(at));
                    lines.add(Component.translatable(wanted ? "concord.screen.map.unwant_hint" : "concord.screen.map.want_hint").withStyle(ChatFormatting.DARK_GRAY));
                }
            } else {
                ClaimsPayload.Owner o = claims.owners().get(idx);
                lines.add(Component.literal(o.settlement() + (o.capital() ? " ★" : "")).withStyle(ChatFormatting.WHITE));
                lines.add(Component.translatable("concord.screen.map.colony", o.colony()).withStyle(ChatFormatting.GRAY));
            }
            if (view != null) view.hover(area, hover % n, hover / n, mouseX, mouseY, lines);
            lines.add(Component.translatable("concord.screen.map.chunk", cx, cz, cx * 16, cz * 16).withStyle(ChatFormatting.DARK_GRAY));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** Chunks outlined just inside their edges, those side by side as one shape. */
    private void outline(GuiGraphics g, java.util.Set<Long> chunks, ChunkPos centre, int r, int colour) {
        for (long c : chunks) {
            int cx = ChunkPos.getX(c), cz = ChunkPos.getZ(c), dx = cx - centre.x + r, dz = cz - centre.z + r;
            if (dx < 0 || dz < 0 || dx >= n || dz >= n) continue;
            int x1 = px(dx), y1 = py(dz), x2 = px(dx + 1), y2 = py(dz + 1);
            boolean north = chunks.contains(ChunkPos.asLong(cx, cz - 1)), south = chunks.contains(ChunkPos.asLong(cx, cz + 1));
            boolean west = chunks.contains(ChunkPos.asLong(cx - 1, cz)), east = chunks.contains(ChunkPos.asLong(cx + 1, cz));
            if (!north) g.fill(x1, y1, x2, y1 + 1, colour);
            if (!south) g.fill(x1, y2 - 1, x2, y2, colour);
            if (!west) g.fill(x1, y1, x1 + 1, y2, colour);
            if (!east) g.fill(x2 - 1, y1, x2, y2, colour);
            // Where the shape turns inward, its two edges meet in this chunk's corner.
            if (north && west && !chunks.contains(ChunkPos.asLong(cx - 1, cz - 1))) g.fill(x1, y1, x1 + 1, y1 + 1, colour);
            if (north && east && !chunks.contains(ChunkPos.asLong(cx + 1, cz - 1))) g.fill(x2 - 1, y1, x2, y1 + 1, colour);
            if (south && west && !chunks.contains(ChunkPos.asLong(cx - 1, cz + 1))) g.fill(x1, y2 - 1, x1 + 1, y2, colour);
            if (south && east && !chunks.contains(ChunkPos.asLong(cx + 1, cz + 1))) g.fill(x2 - 1, y2 - 1, x2, y2, colour);
        }
    }

    /** A chunk outlined in dashes, just inside its edges. */
    private void dashes(GuiGraphics g, long chunk, ChunkPos centre, int r, int colour) {
        int dx = ChunkPos.getX(chunk) - centre.x + r, dz = ChunkPos.getZ(chunk) - centre.z + r;
        if (dx < 0 || dz < 0 || dx >= n || dz >= n) return;
        int x1 = px(dx), y1 = py(dz), x2 = px(dx + 1), y2 = py(dz + 1), dash = 3, step = 5;
        for (int x = x1; x < x2; x += step) {
            g.fill(x, y1, Math.min(x2, x + dash), y1 + 1, colour);
            g.fill(x, y2 - 1, Math.min(x2, x + dash), y2, colour);
        }
        for (int y = y1; y < y2; y += step) {
            g.fill(x1, y, x1 + 1, Math.min(y2, y + dash), colour);
            g.fill(x2 - 1, y, x2, Math.min(y2, y + dash), colour);
        }
    }

    /** "2 days", or hours when it's under one. */
    private static Component time(long ticks) {
        long days = Math.round(ticks / 24000.0), hours = Math.max(1, Math.round(ticks / 1000.0));
        boolean d = hours >= 24;
        long many = d ? days : hours;
        return Component.translatable("concord.screen.map." + (d ? "day" : "hour") + (many == 1 ? "" : "s"), many);
    }

    /** The chunk, if one of the viewer's settlements wants it, or null. */
    private static Long wanted(ClaimsPayload claims, long chunk) {
        for (ClaimsPayload.Growth w : claims.growth()) if (w.wanted().contains(chunk)) return chunk;
        return null;
    }

    /** The server's answer to how a claim would grow to a wanted chunk. */
    public void showPath(dev.concord.network.ClaimPathPayload payload) {
        path = payload;
    }

    /** The chunks on the way to a wanted group, in order: fainter past what its people allow, numbered where there's room. */
    private void drawPath(GuiGraphics g, ChunkPos centre, int r) {
        for (int i = 0; i < path.path().size(); i++) {
            long c = path.path().get(i);
            int dx = ChunkPos.getX(c) - centre.x + r, dz = ChunkPos.getZ(c) - centre.z + r;
            if (dx < 0 || dz < 0 || dx >= n || dz >= n) continue;
            boolean allowed = i < path.allowed();
            g.fill(px(dx), py(dz), px(dx + 1), py(dz + 1), allowed ? 0x60FFD27F : 0x28FFD27F);
            if (cell < 12) continue;
            String at = Integer.toString(i + 1);
            float scale = Math.min(1, (float) (cell - 4) / Math.max(12, font.width(at)));
            g.pose().pushPose();
            g.pose().translate(gridX + (dx + 0.5) * cell, gridY + (dz + 0.5) * cell, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, at, -font.width(at) / 2, -4, allowed ? 0xFFFFFFFF : 0xFFB0B0B0);
            g.pose().popPose();
        }
    }

    /** Whether a chunk's free and near enough one of the viewer's Town Halls to be wanted. */
    private static boolean wantable(ClaimsPayload claims, int cx, int cz) {
        if (owner(claims, cx, cz) >= 0) return false;
        int reach = dev.concord.settlement.Claims.REACH;
        for (ClaimsPayload.Growth w : claims.growth()) {
            ChunkPos hall = new ChunkPos(claims.owners().get(w.owner()).hall());
            if (Math.max(Math.abs(hall.x - cx), Math.abs(hall.z - cz)) <= reach) return true;
        }
        return false;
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

    /** Where the legend starts: under the Map tab's layer buttons. */
    private int legendTop() {
        return sideTop() + 22;
    }

    /** The Survey tab: the views, the one that's on lit, and under a line that one's own panel. */
    private void drawSurvey(GuiGraphics g, Survey on, int mouseX, int mouseY) {
        int x = panelX + panelW - LEGEND, w = LEGEND - 10;
        for (int i = 0; i < Survey.ALL.size(); i++) {
            Survey view = Survey.ALL.get(i);
            dev.concord.client.ui.Rect row = viewRow(i);
            boolean lit = view == on;
            if (lit) g.fill(row.x(), row.y(), row.right(), row.bottom(), 0x40FFFFFF);
            else if (row.contains(mouseX, mouseY)) g.fill(row.x(), row.y(), row.right(), row.bottom(), 0x20FFFFFF);
            g.drawString(font, Component.translatable("concord.screen.map.view." + view.id()), row.x() + 4, row.y() + 2, lit ? 0xFFFFFFFF : 0xFF9A9A9A);
        }
        if (on == null) return;
        int top = surveyPanelTop();
        g.fill(x, top - 5, x + w, top - 4, LINE);
        on.panel(g, font, x, top, w);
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
                    for (ClaimsPayload.Growth w : claims.growth()) {
                        if (claims.owners().get(w.owner()) != o || y > bottom - 12) continue;
                        g.drawString(font, Component.translatable("concord.screen.map.chunks", w.chunks(), w.cap()), x + 16, y, w.chunks() >= w.cap() ? 0xFFE0C060 : 0xFF909090);
                        y += 11;
                    }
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
        if (cell <= 0 || mx < frameX || my < frameY || mx >= frameX + mapSize || my >= frameY + mapSize) return -1;
        if (mx < gridX || my < gridY || mx >= gridX + mapSize || my >= gridY + mapSize) return -1; // dragged past what's been sent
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
        if (button == 0 && tabs != null && tabs.click(ui((int) mouseX, (int) mouseY), tabStrip(), mouseX, mouseY)) {
            rebuildWidgets();
            return true;
        }
        if (button == 0 && surveyOpen()) {
            for (int i = 0; i < Survey.ALL.size(); i++) {
                if (viewRow(i).contains(mouseX, mouseY)) {
                    pick(Survey.ALL.get(i));
                    return true;
                }
            }
            Survey view = survey();
            if (view != null && view.click(font, panelX + panelW - LEGEND, surveyPanelTop(), LEGEND - 10, mouseX, mouseY)) return true;
        }
        if (button == 0 && selected == null && !surveyOpen()) {
            for (LegendRow row : legendRows) {
                if (mouseX >= row.x() && mouseX < row.x() + row.w() && mouseY >= row.y() && mouseY < row.y() + row.h()) {
                    select(row.hall());
                    return true;
                }
            }
        }
        ClaimsPayload claims = ClientState.map().payload();
        if (claims != null && button == 1 && hoverChunk(mouseX, mouseY, claims) >= 0) {
            ChunkPos centre = new ChunkPos(claims.centre());
            int at = hoverChunk(mouseX, mouseY, claims), cx = centre.x - claims.radius() + at % n, cz = centre.z - claims.radius() + at / n;
            if (!wantable(claims, cx, cz)) return false;
            PacketDistributor.sendToServer(new dev.concord.network.ClaimWantPayload(ChunkPos.asLong(cx, cz)));
            request();
            return true;
        }
        if (button != 0 || claims == null || hoverChunk(mouseX, mouseY, claims) < 0) return false;
        // A click or the start of a drag: which, is known once it moves or lets go.
        pressed = true;
        dragged = false;
        pressX = mouseX;
        pressY = mouseY;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (!pressed || button != 0) return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        if (!dragged) {
            if (Math.hypot(mouseX - pressX, mouseY - pressY) < 3) return true;
            dragged = true;
            dx = mouseX - pressX;
            dy = mouseY - pressY;
        }
        offX += dx;
        offY += dy;
        // New ground as it comes in, an eighth of the map at a time; a survey view's waits for the drag to end.
        if (!asked && survey() == null && Math.max(Math.abs(offX), Math.abs(offY)) >= Math.max(1, n / 8) * cell) moveTo();
        return true;
    }

    /** Asks for the map round wherever it's been dragged to; false if that's where it is. */
    private boolean moveTo() {
        int x = (int) Math.round(-offX / cell), z = (int) Math.round(-offY / cell);
        if (x == 0 && z == 0) return false;
        ClientState.mapDragged = ChunkPos.asLong(ChunkPos.getX(lastCentre) + x, ChunkPos.getZ(lastCentre) + z);
        asked = true;
        request();
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!pressed || button != 0) return super.mouseReleased(mouseX, mouseY, button);
        pressed = false;
        if (!dragged) return clickMap(mouseX, mouseY);
        dragged = false;
        if (!moveTo()) offX = offY = 0;
        return true;
    }

    /** A click on the map: a structure's details, or a wanted chunk's path kept up; anywhere else puts both away. */
    private boolean clickMap(double mouseX, double mouseY) {
        ClaimsPayload claims = ClientState.map().payload();
        int over = claims == null ? -1 : hoverChunk(mouseX, mouseY, claims);
        if (over < 0) return false;
        ChunkPos centre = new ChunkPos(claims.centre());
        ClaimsPayload.Structure st = ClientState.layerStructures ? structureAt(mouseX, mouseY, claims) : null;
        if (st != null && hasControlDown()) {
            ClientState.highlight(List.of(st.pos()), false);
            onClose();
            return true;
        }
        pinned = st != null ? null : wanted(claims, ChunkPos.asLong(centre.x - claims.radius() + over % n, centre.z - claims.radius() + over / n));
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
