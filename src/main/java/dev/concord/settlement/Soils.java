package dev.concord.settlement;

import dev.concord.sim.soil.Soil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;

/**
 * Soil water in the world (irrigation): on the plots of settlements' farms, farmland's moisture is the
 * soil's water, rising and falling by Soil's rules in place of vanilla's (wet within 4 blocks of water,
 * dry otherwise), and their crops grow by it. Farmland anywhere else is vanilla's. Also a place's
 * climate from its biome, and the humidity map for the claim map's survey.
 */
public final class Soils {
    private Soils() {
    }

    /** Every plot of a dimension's farms, and when they were gathered (game time). */
    private record Plots(java.util.Set<Long> at, long when) {
    }

    private static final java.util.Map<String, Plots> PLOTS = new java.util.HashMap<>();
    /** How long the plots gathered are trusted (ticks): a plot tilled or marked since isn't ours until then. */
    private static final long FRESH = 100;

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.class, Soils::onGrow);
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> PLOTS.clear());
    }

    /** Whether a block of farmland is a plot of a settlement's farm. Asked on every farmland random tick: a set looked up, gathered afresh every few seconds. */
    public static boolean ours(ServerLevel level, BlockPos pos) {
        String dim = SettlementService.dimensionId(level);
        Plots p = PLOTS.get(dim);
        long now = level.getGameTime();
        if (p == null || now - p.when() > FRESH || now < p.when()) {
            dev.concord.data.ConcordData data = dev.concord.data.ConcordData.get(level.getServer());
            java.util.Set<Long> all = new java.util.HashSet<>();
            for (dev.concord.data.Settlement s : java.util.List.copyOf(data.allSettlements())) {
                for (BlockPos farm : Farms.farmsOf(level, data, s)) all.addAll(Farms.plots(level, data, dim, farm));
            }
            p = new Plots(all, now);
            PLOTS.put(dim, p);
        }
        return p.at().contains(dev.concord.room.RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** How far the nearest water is from a plot, level with it or a block up (blocks, as vanilla counts them: the larger of the two ways), within reach; 0 if there's none. */
    private static int water(ServerLevel level, BlockPos pos, int reach) {
        int best = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int d = Math.max(Math.abs(dx), Math.abs(dz));
                if (d == 0 || best != 0 && d >= best) continue;
                for (int dy = 0; dy <= 1; dy++) {
                    if (level.getFluidState(p.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz)).is(net.minecraft.tags.FluidTags.WATER)) best = d;
                }
            }
        }
        return best;
    }

    /** A field's soil for the Farm screen: its plots by level, how many have water within reach, and what it loses a day (L). */
    public static dev.concord.network.FarmViewPayload.Soil reading(ServerLevel level, java.util.List<BlockPos> plots) {
        int[] levels = new int[Soil.FULL + 1];
        int reached = 0;
        double loss = 0;
        for (BlockPos plot : plots) {
            net.minecraft.world.level.block.state.BlockState soil = level.getBlockState(plot);
            if (!(soil.getBlock() instanceof net.minecraft.world.level.block.FarmBlock)) continue;
            levels[soil.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE)]++;
            Soil.Climate c = climate(level, plot);
            if (water(level, plot, c.reach()) > 0 || channel(level, plot, true) != null) reached++;
            net.minecraft.world.level.block.Block crop = level.getBlockState(plot.above()).getBlock();
            loss += Soil.drink(thirst(crop), crop instanceof net.minecraft.world.level.block.CropBlock) + c.evaporation();
        }
        java.util.List<Integer> counts = new java.util.ArrayList<>();
        for (int n : levels) counts.add(n);
        int speed = level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING);
        return new dev.concord.network.FarmViewPayload.Soil(counts, reached, (int) Math.round(Soil.litresADay(loss, speed)));
    }

    /** The share of a channel run's water a plot takes on its tick: small, so a run holds about a minute of what it's fed and gives it out evenly. */
    private static final double CHANNEL_SHARE = 1 / 32.0;

    /** The nearest irrigation channel to a plot, level with it or a block up or down, within its range; null if there's none. wet: only one with water in it. */
    private static BlockPos channel(ServerLevel level, BlockPos pos, boolean wet) {
        int range = dev.concord.block.ChannelBlock.RANGE, best = Integer.MAX_VALUE;
        BlockPos found = null;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -range; dx <= range; dx++) {
            for (int dz = -range; dz <= range; dz++) {
                int d = Math.max(Math.abs(dx), Math.abs(dz));
                if (d == 0 || d >= best) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    net.minecraft.world.level.block.state.BlockState s = level.getBlockState(p.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz));
                    if (s.getBlock() instanceof dev.concord.block.ChannelBlock && (!wet || s.getValue(dev.concord.block.ChannelBlock.WET))) {
                        best = d;
                        found = p.immutable();
                    }
                }
            }
        }
        return found;
    }

    /** How thirsty a crop is, wheat 1 (placeholders). */
    public static double thirst(net.minecraft.world.level.block.Block crop) {
        return crop == net.minecraft.world.level.block.Blocks.CARROTS || crop == net.minecraft.world.level.block.Blocks.POTATOES ? 1.2 : 1;
    }

    /**
     * A block of farmland's random tick. False if it isn't a settlement's plot (vanilla's rule runs).
     * On one, its soil's water moves by Soil's rules: rain falling on it, the water near it, its crop
     * drinking and its climate drying it. It never turns back to dirt for being dry: it's a worked field.
     */
    public static boolean tick(net.minecraft.world.level.block.state.BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!ours(level, pos)) return false;
        int was = state.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE);
        Soil.Climate c = climate(level, pos);
        net.minecraft.world.level.block.state.BlockState above = level.getBlockState(pos.above());
        boolean growing = above.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop && !crop.isMaxAge(above);
        double in = level.isRainingAt(pos.above()) ? Soil.rain(c) : 0;
        // A channel puts on what it's fed, wanted or not: the soil takes what it can and the rest runs off.
        BlockPos channel = channel(level, pos, true);
        if (channel != null) in += dev.concord.liquid.LiquidStores.takeFromChannel(level, channel, CHANNEL_SHARE).kg() / Soil.LITRES_A_LEVEL;
        double out = Soil.drink(thirst(above.getBlock()), growing) + c.evaporation();
        int now = Soil.step(was, new Soil.Flows(in, out), c.held(water(level, pos, c.reach())), random.nextDouble());
        if (now != was) level.setBlock(pos, state.setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, now), 2);
        return true;
    }

    /** How far round a player holding the soil probe its plots are shown (blocks, across and up or down). */
    private static final int VIEW_RANGE = 12, VIEW_HEIGHT = 4, VIEW_MOST = 2048;

    /** Players holding the soil probe: every settlement plot round them, as it stands (the soil view). */
    public static void view(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            if (!p.getMainHandItem().is(dev.concord.ConcordRegistry.SOIL_PROBE.get())
                    && !p.getOffhandItem().is(dev.concord.ConcordRegistry.SOIL_PROBE.get())) continue;
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, survey(level, p.blockPosition()));
        }
    }

    /**
     * The settlement plots round a place, each with what waters it. One pass over the box (the plots'
     * reach out to a channel's range beyond them) finds the plots, the wet channels and the water;
     * each plot then takes its nearest, as its tick would. Unloaded columns are left out.
     */
    static dev.concord.network.SoilViewPayload survey(ServerLevel level, BlockPos at) {
        int pad = Math.max(dev.concord.block.ChannelBlock.RANGE, Soil.reach(1)), r = VIEW_RANGE + pad;
        java.util.List<BlockPos> plots = new java.util.ArrayList<>(), channels = new java.util.ArrayList<>(), waters = new java.util.ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int x = at.getX() + dx, z = at.getZ() + dz;
                if (!level.hasChunkAt(p.set(x, at.getY(), z))) continue;
                boolean inner = Math.abs(dx) <= VIEW_RANGE && Math.abs(dz) <= VIEW_RANGE;
                for (int dy = -VIEW_HEIGHT - 1; dy <= VIEW_HEIGHT + 1; dy++) {
                    net.minecraft.world.level.block.state.BlockState s = level.getBlockState(p.set(x, at.getY() + dy, z));
                    if (s.getBlock() instanceof dev.concord.block.ChannelBlock && s.getValue(dev.concord.block.ChannelBlock.WET)) channels.add(p.immutable());
                    else if (s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) waters.add(p.immutable());
                    else if (inner && Math.abs(dy) <= VIEW_HEIGHT && s.getBlock() instanceof net.minecraft.world.level.block.FarmBlock
                            && plots.size() < VIEW_MOST && ours(level, p)) plots.add(p.immutable());
                }
            }
        }
        int speed = level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING);
        java.util.List<dev.concord.network.SoilViewPayload.Plot> out = new java.util.ArrayList<>();
        for (BlockPos plot : plots) {
            Soil.Climate c = climate(level, plot);
            // As Soils.water and Soils.channel look: water level with it or a block up, a channel a block up or down.
            int water = nearest(waters, plot, 0, 1, c.reach()), channel = nearest(channels, plot, -1, 1, dev.concord.block.ChannelBlock.RANGE);
            net.minecraft.world.level.block.state.BlockState above = level.getBlockState(plot.above());
            boolean growing = above.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop && !crop.isMaxAge(above);
            double loss = Soil.drink(thirst(above.getBlock()), growing) + c.evaporation();
            out.add(new dev.concord.network.SoilViewPayload.Plot(plot, level.getBlockState(plot).getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE),
                    c.held(water), water, channel, (int) Math.round(Soil.litresADay(loss, speed))));
        }
        return new dev.concord.network.SoilViewPayload(out);
    }

    /** The nearest of these to a plot (blocks, the larger of the two ways across) so far up or down from it, within reach; 0 if none. */
    private static int nearest(java.util.List<BlockPos> of, BlockPos plot, int below, int above, int reach) {
        int best = 0;
        for (BlockPos q : of) {
            int dy = q.getY() - plot.getY();
            if (dy < below || dy > above) continue;
            int d = Math.max(Math.abs(q.getX() - plot.getX()), Math.abs(q.getZ() - plot.getZ()));
            if (d >= 1 && d <= reach && (best == 0 || d < best)) best = d;
        }
        return best;
    }

    /** A crop about to grow on a settlement's plot only does as often as its soil's water lets it. */
    public static void onGrow(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos plot = event.getPos().below();
        net.minecraft.world.level.block.state.BlockState soil = level.getBlockState(plot);
        if (!(soil.getBlock() instanceof net.minecraft.world.level.block.FarmBlock) || !ours(level, plot)) return;
        if (level.random.nextDouble() >= growth(soil)) event.setResult(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.Result.DO_NOT_GROW);
    }

    /** How much of its full speed a crop on this farmland grows at. */
    public static double growth(net.minecraft.world.level.block.state.BlockState farmland) {
        return Soil.growth(farmland.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE));
    }

    /** Whether a world is flat: one biome everywhere, so its climate and ground water are made up from its seed instead (the owner's ask, for testing). */
    public static boolean flat(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof net.minecraft.world.level.levelgen.FlatLevelSource;
    }

    /** A flat world's climate at a place: from its seed, in patches a couple of hundred blocks across. Asks nothing of the level but its seed, so any thread may. */
    public static Soil.Climate made(ServerLevel level, int x, int z) {
        long seed = level.getSeed();
        return Soil.made(dev.concord.world.Noise.fbm(seed ^ 0xC11A7EL, x / 160.0, z / 160.0), dev.concord.world.Noise.fbm(seed ^ 0x4EA7EDL, x / 240.0, z / 240.0));
    }

    /** A place's climate: its biome's rainfall and temperature (made up, in a flat world). */
    public static Soil.Climate climate(LevelReader level, BlockPos pos) {
        if (level instanceof ServerLevel sl && flat(sl)) return made(sl, pos.getX(), pos.getZ());
        return climate(level.getBiome(pos));
    }

    private static Soil.Climate climate(net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome) {
        double rainfall;
        try {
            rainfall = biome.value().modifiableBiomeInfo().get().climateSettings().downfall();
        } catch (RuntimeException e) {
            rainfall = 0.4;
        }
        return new Soil.Climate(rainfall, biome.value().getBaseTemperature());
    }

    /** How humid it is over the square of chunks round a player, at sea level; far out only every few chunks are looked at. */
    public static dev.concord.network.HumidityMapPayload map(ServerPlayer player, int radius) {
        int r = net.minecraft.util.Mth.clamp(radius, 1, dev.concord.network.ClaimsPayload.DEPOSIT_RADIUS);
        int step = r <= 24 ? 1 : r <= 48 ? 2 : r <= 96 ? 4 : 8;
        ServerLevel level = player.serverLevel();
        ChunkPos centre = player.chunkPosition();
        int across = dev.concord.network.WaterMapPayload.across(r, step), n = 2 * r + 1;
        byte[] humidity = new byte[across * across];
        // Straight from the generator: a wide map is thousands of chunks, most never loaded.
        var source = level.getChunkSource();
        var biomes = source.getGenerator().getBiomeSource();
        var sampler = source.randomState().sampler();
        int y = net.minecraft.core.QuartPos.fromBlock(level.getSeaLevel());
        boolean flat = flat(level);
        for (int sz = 0; sz < across; sz++) {
            for (int sx = 0; sx < across; sx++) {
                ChunkPos chunk = new ChunkPos(centre.x - r + Math.min(n - 1, sx * step + step / 2), centre.z - r + Math.min(n - 1, sz * step + step / 2));
                Soil.Climate c = flat ? made(level, chunk.getMiddleBlockX(), chunk.getMiddleBlockZ())
                        : climate(biomes.getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(chunk.getMiddleBlockX()), y,
                        net.minecraft.core.QuartPos.fromBlock(chunk.getMiddleBlockZ()), sampler));
                humidity[sz * across + sx] = (byte) Math.round(255 * c.humidity());
            }
        }
        return new dev.concord.network.HumidityMapPayload(centre.toLong(), r, step, humidity);
    }
}
