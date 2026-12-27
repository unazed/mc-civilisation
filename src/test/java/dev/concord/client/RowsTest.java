package dev.concord.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A hover's rows (client/ui/Rows) read from the source: each has its words, and no words are left over. */
class RowsTest {
    private static final Path SOURCE = Path.of("src/main/java/dev/concord/client"), LANG = Path.of("src/main/resources/assets/concord/lang/en_us.json");

    @Test
    void everyRowHasItsWords() throws IOException {
        StringBuilder java = new StringBuilder();
        try (var files = Files.walk(SOURCE)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) java.append(Files.readString(p));
        }
        String lang = Files.readString(LANG);
        List<String> missing = new ArrayList<>();
        int found = 0;
        Matcher m = Pattern.compile("(?:Rows\\.)?\\b(row|value)\\(\"([a-z_]+)(?<!_)\"").matcher(java);
        while (m.find()) {
            if (!m.group().startsWith("Rows.")) continue;
            found++;
            if (m.group(1).equals("row") && !lang.contains("\"concord.row." + m.group(2) + "\":")) missing.add(m.group(2));
            if (!lang.contains("\"concord.row." + m.group(2) + ".value\":")) missing.add(m.group(2) + ".value");
        }
        assertTrue(found > 60, "rows found: " + found);
        assertEquals(List.of(), missing);

        // The other way: a row's words are somewhere in the source, whole or as a prefix and the rest ("demand_" + kind).
        List<String> unused = new ArrayList<>();
        Matcher w = Pattern.compile("\"concord\\.row\\.([a-z_]+)(?:\\.value)?\":").matcher(lang);
        while (w.find()) {
            String key = w.group(1);
            if (!java.toString().contains("\"" + key + "\"") && !java.toString().contains("\"concord.row." + key + "\"") && !key.startsWith("demand_")) unused.add(key);
        }
        assertEquals(List.of(), unused);
    }
}
