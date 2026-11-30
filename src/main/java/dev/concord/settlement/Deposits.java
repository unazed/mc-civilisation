package dev.concord.settlement;

import com.mojang.logging.LogUtils;
import dev.concord.debug.DebugLog;
import dev.concord.world.BiomeProbe;
import dev.concord.world.DepositField;
import dev.concord.world.Family;
import dev.concord.world.Json;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The resource layer in a running game: families loaded from data
 * ({@code data/<namespace>/concord/family/<id>.json}), and one {@link DepositField} per dimension,
 * seeded from the world seed, with biomes read from the generator (so it works for chunks that
 * haven't been generated yet).
 */
public final class Deposits {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static List<Family> families = List.of();
    private static final Map<ResourceKey<Level>, DepositField> FIELDS = new HashMap<>();

    private Deposits() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(AddReloadListenerEvent.class, e -> e.addListener((ResourceManagerReloadListener) Deposits::reload));
    }

    private static void reload(ResourceManager rm) {
        List<Family> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Resource> e : rm.listResources("concord/family", p -> p.getPath().endsWith(".json")).entrySet()) {
            String path = e.getKey().getPath();
            String id = e.getKey().getNamespace() + ":" + path.substring("concord/family/".length(), path.length() - ".json".length());
            try (Reader r = e.getValue().openAsReader()) {
                StringBuilder b = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = r.read(buf)) > 0; ) b.append(buf, 0, n);
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) Json.parse(b.toString());
                out.add(Family.fromJson(id, m));
            } catch (Exception ex) {
                LOGGER.error("Couldn't read resource family {}", e.getKey(), ex);
            }
        }
        out.sort(Comparator.comparing(Family::id));
        families = List.copyOf(out);
        FIELDS.clear();
        LOGGER.info("Loaded {} resource families", families.size());
    }

    public static List<Family> families() {
        return families;
    }

    /** The dimension's deposit layer (deposits are cached inside it as they're looked at). */
    public static DepositField field(ServerLevel level) {
        return FIELDS.computeIfAbsent(level.dimension(), k ->
                new DepositField(level.getSeed() ^ k.location().toString().hashCode() * 0x9E3779B97F4A7C15L, probe(level)));
    }

    /** Biome tags at a column, read from the generator's biome source at sea level. */
    private static BiomeProbe probe(ServerLevel level) {
        BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        int qy = QuartPos.fromBlock(level.getSeaLevel());
        Map<Holder<Biome>, Set<String>> tags = new IdentityHashMap<>();
        return (x, z) -> {
            Holder<Biome> b = source.getNoiseBiome(QuartPos.fromBlock(x), qy, QuartPos.fromBlock(z), sampler);
            synchronized (tags) {
                return tags.computeIfAbsent(b, h -> h.tags().map(t -> t.location().toString()).collect(Collectors.toUnmodifiableSet()));
            }
        };
    }

    /** Who may see the deposit layer before surveying exists: operators, creative players, or with the debug log on. */
    public static boolean canView(ServerPlayer player) {
        return player.hasPermissions(2) || player.isCreative() || DebugLog.ENABLED;
    }
}
