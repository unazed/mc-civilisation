package dev.concord.world;

import java.util.Set;

/** The biome tags at a column, as "namespace:path" strings. Lets the world layer run without Minecraft. */
@FunctionalInterface
public interface BiomeProbe {
    BiomeProbe NONE = (x, z) -> Set.of();

    Set<String> tagsAt(int blockX, int blockZ);
}
