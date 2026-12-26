package dev.concord.network;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.settlement.SettlementService;
import io.netty.buffer.ByteBuf;
import dev.concord.block.ControllerBlock;
import dev.concord.room.Box;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Server to client: who owns each claimed chunk in a square of the map.
 * Unclaimed chunks are simply absent from the cell list.
 */
public record ClaimsPayload(String dimension, long centre, int radius, List<Owner> owners, List<Cell> cells,
                            Extra extra) implements CustomPacketPayload {

    /**
     * A structure (controller) in view: its block id, position, owner index (-1 if outside any
     * claim) and its working boundary, for drawing its footprint.
     */
    public record Structure(String block, BlockPos pos, int owner, List<Box> footprint) {
        public static final StreamCodec<ByteBuf, Structure> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Structure::block,
                BlockPos.STREAM_CODEC, Structure::pos,
                ByteBufCodecs.VAR_INT, Structure::owner,
                MarksPayload.BOX_CODEC.apply(ByteBufCodecs.list()), Structure::footprint,
                Structure::new);
    }

    /**
     * How the viewer's own settlement (its index in the owners) is growing: its chunks and the most it may have, the chunks
     * wanted, and the next with the ticks until it's claimed (-1: there's none).
     */
    public record Growth(int owner, int chunks, int cap, List<Long> wanted, long next, int ticks) {
        public static final StreamCodec<ByteBuf, Growth> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Growth::owner,
                ByteBufCodecs.VAR_INT, Growth::chunks,
                ByteBufCodecs.VAR_INT, Growth::cap,
                ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), Growth::wanted,
                ByteBufCodecs.VAR_LONG, Growth::next,
                ByteBufCodecs.VAR_INT, Growth::ticks,
                Growth::new);
    }

    /** Whether this answer should open the map, the structures in view, and how the viewer's settlements are growing. */
    public record Extra(boolean openMap, List<Structure> structures, List<Growth> growth) {
        public static final StreamCodec<ByteBuf, Extra> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Extra::openMap,
                Structure.STREAM_CODEC.apply(ByteBufCodecs.list()), Extra::structures,
                Growth.STREAM_CODEC.apply(ByteBufCodecs.list()), Extra::growth,
                Extra::new);
    }

    public boolean openMap() {
        return extra.openMap();
    }

    public List<Structure> structures() {
        return extra.structures();
    }

    public List<Growth> growth() {
        return extra.growth();
    }

    /**
     * One settlement that appears in this view. colour is 0xRRGGBB (shared hue per colony, a
     * slightly different shade per settlement). hall is its Town Hall. flags: MINE, TRAVEL, CAPITAL.
     */
    public record Owner(String settlement, String colony, int colour, int flags, BlockPos hall) {
        public static final int MINE = 1, TRAVEL = 2, CAPITAL = 4;

        public static final StreamCodec<ByteBuf, Owner> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Owner::settlement,
                ByteBufCodecs.STRING_UTF8, Owner::colony,
                ByteBufCodecs.INT, Owner::colour,
                ByteBufCodecs.VAR_INT, Owner::flags,
                BlockPos.STREAM_CODEC, Owner::hall,
                Owner::new);

        /** Belongs to the player viewing the map. */
        public boolean mine() {
            return (flags & MINE) != 0;
        }

        /** The viewer may travel to this Town Hall from the map. */
        public boolean travel() {
            return (flags & TRAVEL) != 0;
        }

        public boolean capital() {
            return (flags & CAPITAL) != 0;
        }
    }

    /** A claimed chunk (ChunkPos long) and the index of its owner in the owners list. */
    public record Cell(long chunk, int owner) {
        public static final StreamCodec<ByteBuf, Cell> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Cell::chunk,
                ByteBufCodecs.VAR_INT, Cell::owner,
                Cell::new);
    }

    public static final Type<ClaimsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claims"));

    public static final StreamCodec<ByteBuf, ClaimsPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ClaimsPayload::dimension,
            ByteBufCodecs.VAR_LONG, ClaimsPayload::centre,
            ByteBufCodecs.VAR_INT, ClaimsPayload::radius,
            Owner.STREAM_CODEC.apply(ByteBufCodecs.list()), ClaimsPayload::owners,
            Cell.STREAM_CODEC.apply(ByteBufCodecs.list()), ClaimsPayload::cells,
            Extra.STREAM_CODEC, ClaimsPayload::extra,
            ClaimsPayload::new);

    /** Furthest the map zooms out with the deposit layer on, in chunks. */
    public static final int DEPOSIT_RADIUS = 128;

    public static ClaimsPayload around(ServerPlayer player, ChunkPos centre, int requestedRadius, boolean openMap) {
        // Wider for the deposit layer, which those allowed to see it can zoom far out on.
        int max = dev.concord.settlement.Deposits.canView(player) ? DEPOSIT_RADIUS : ConcordConfig.MAX_VIEW_RADIUS.get();
        int r = Mth.clamp(requestedRadius, 1, Math.max(max, ConcordConfig.MAX_VIEW_RADIUS.get()));
        ConcordData data = ConcordData.get(player.server);
        String dim = SettlementService.dimensionId(player.level());
        UUID me = player.getUUID();

        Map<UUID, Integer> ownerIndex = new HashMap<>();
        List<Owner> owners = new ArrayList<>();
        List<Cell> cells = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                long chunk = ChunkPos.asLong(centre.x + dx, centre.z + dz);
                Optional<Settlement> s = data.claimOwner(dim, chunk);
                if (s.isEmpty()) {
                    continue;
                }
                cells.add(new Cell(chunk, ownerOf(data, s.get(), me, owners, ownerIndex)));
            }
        }
        // The viewer's own settlements in this dimension are always listed, even far out of view,
        // so the legend can take them there.
        List<Growth> growth = new ArrayList<>();
        List<Structure> structures = new ArrayList<>();
        // For the borders in the world, asked for every few seconds, whose claims they are is all there is to it.
        if (!openMap) return new ClaimsPayload(dim, centre.toLong(), r, owners, cells, new Extra(false, structures, growth));
        data.colonyOf(me).ifPresent(colony -> {
            for (Settlement s : data.settlementsOf(colony)) {
                if (s.dimension().equals(dim)) growth.add(dev.concord.settlement.Claims.view(player.serverLevel(), data, s, ownerOf(data, s, me, owners, ownerIndex)));
            }
        });
        // Structures: every controller with a working boundary in the square, if its chunk is loaded.
        ServerLevel level = player.serverLevel();
        int minX = (centre.x - r) * 16, maxX = (centre.x + r) * 16 + 15, minZ = (centre.z - r) * 16, maxZ = (centre.z + r) * 16 + 15;
        for (BlockPos c : data.controllersIn(dim)) {
            if (c.getX() < minX || c.getX() > maxX || c.getZ() < minZ || c.getZ() > maxZ || !level.isLoaded(c)) continue;
            Block block = level.getBlockState(c).getBlock();
            if (!(block instanceof ControllerBlock)) continue;
            Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(c));
            int idx = s.map(st -> ownerIndex.getOrDefault(st.id(), -1)).orElse(-1);
            structures.add(new Structure(BuiltInRegistries.BLOCK.getKey(block).toString(), c, idx, data.marks(dim, c)));
        }
        return new ClaimsPayload(dim, centre.toLong(), r, owners, cells, new Extra(openMap, structures, growth));
    }

    /** Index of a settlement in the owners list, adding it if it isn't there yet. */
    private static int ownerOf(ConcordData data, Settlement settlement, UUID me, List<Owner> owners, Map<UUID, Integer> index) {
        Integer idx = index.get(settlement.id());
        if (idx != null) return idx;
        Colony colony = data.colony(settlement.colonyId()).orElse(null);
        boolean mine = colony != null && colony.owner().equals(me);
        int flags = (mine ? Owner.MINE : 0) | (mine && ConcordConfig.TELEPORT_ENABLED.get() ? Owner.TRAVEL : 0)
                | (settlement.capital() ? Owner.CAPITAL : 0);
        owners.add(new Owner(settlement.name(), colony == null ? "" : colony.name(),
                colourOf(settlement.colonyId(), settlement.id()), flags, settlement.townHall()));
        index.put(settlement.id(), owners.size() - 1);
        return owners.size() - 1;
    }

    /**
     * A stable colour per colony (its hue), shaded a little per settlement so neighbouring
     * settlements of one colony can still be told apart.
     */
    private static int colourOf(UUID colony, UUID settlement) {
        float hue = (colony.hashCode() & 0xFFFF) / 65535f;
        float value = 0.95f - (Math.floorMod(settlement.hashCode(), 3)) * 0.13f;
        return Mth.hsvToRgb(hue, 0.65f, value);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
