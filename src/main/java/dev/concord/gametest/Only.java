package dev.concord.gametest;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Running some of the game tests: {@code runGameTestServer -Ptests=herder,walk} keeps only the
 * tests whose method's name (lower case; not the class's) has one of the words in it. Neither vanilla nor
 * NeoForge has such a switch (only namespaces), and the test server copies its list as it's made,
 * so the list is cut on the server itself as it's about to start, before its batches are made.
 */
public final class Only {
    private Only() {
    }

    @SuppressWarnings("unchecked")
    public static void filter(MinecraftServer server) {
        List<String> words = new ArrayList<>();
        for (String w : System.getProperty("concord.tests", "").split(",")) if (!w.isBlank()) words.add(w.trim().toLowerCase(Locale.ROOT));
        if (words.isEmpty() || !(server instanceof GameTestServer)) return;
        try {
            java.lang.reflect.Field f = GameTestServer.class.getDeclaredField("testFunctions");
            f.setAccessible(true);
            List<TestFunction> tests = (List<TestFunction>) f.get(server);
            int all = tests.size();
            tests.removeIf(t -> words.stream().noneMatch(t.testName().toLowerCase(Locale.ROOT)::contains));
            Yard.LOG.info("-Ptests={}: {} of {} tests", String.join(",", words), tests.size(), all);
        } catch (ReflectiveOperationException e) {
            Yard.LOG.warn("-Ptests couldn't cut the tests: all of them run", e);
        }
    }
}
