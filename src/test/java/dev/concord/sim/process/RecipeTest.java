package dev.concord.sim.process;

import dev.concord.sim.Baking;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecipeTest {
    private static Recipe file(String name) throws Exception {
        return Recipe.parse("concord:" + name, Files.readString(Path.of("src/main/resources/data/concord/concord/recipe/" + name + ".json")));
    }

    @Test
    void theBakehousesFilesGiveTheNumbersItHadBefore() throws Exception {
        Baking.Rules r = Recipe.baking(List.of(file("milling"), file("kneading"), file("baking")), "concord:quern", "concord:kneading_trough", "concord:flour");
        assertEquals(Baking.STANDARD, r);
    }

    @Test
    void aRecipeReadsItsItemsAndEffort() {
        Recipe r = Recipe.parse("x:crush", """
                {"machine": "concord:stamp_battery", "inputs": [{"item": "concord:galena"}],
                 "outputs": [{"item": "concord:crushed_galena", "count": 2}], "effort": {"kind": "rotation", "amount": 2400}}""");
        assertEquals("concord:stamp_battery", r.machine());
        assertEquals(1, r.inputs().get(0).count(), 0);
        assertEquals(2, r.outputs().get(0).count(), 0);
        assertEquals(Recipe.Kind.ROTATION, r.effort().kind());
        assertEquals(2400, r.effort().amount(), 0);
    }

    @Test
    void aRecipeReadsTheLiquidsItTakesApartFromItsItems() throws Exception {
        Recipe dough = file("kneading");
        assertEquals(0.5, dough.litres("water"), 0);
        assertEquals(0, dough.litres("brine"), 0);
        assertEquals(1, dough.inputs().size()); // the flour: water's no item
        assertEquals(0, file("baking").litres("water"), 0);
        assertEquals(0, file("milling").litres("water"), 0);
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:d", """
                {"machine": "m", "fluids": [{"fluid": "water", "litres": 0}], "effort": {"kind": "heat", "amount": 1}}"""));
    }

    @Test
    void aBrokenRecipeSaysWhy() {
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:a", "{\"machine\": \"m\", \"effort\": {\"kind\": \"worker\", \"amount\": 0}}"));
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:b", "{\"machine\": \"m\", \"effort\": {\"kind\": \"magic\", \"amount\": 1}}"));
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:c", "{\"effort\": {\"kind\": \"heat\", \"amount\": 1}}"));
    }

    @Test
    void everyRecipeFileReadsAndTheStampBatterysAreOneInOneOutOffAShaft() throws Exception {
        int stamps = 0;
        try (var files = Files.list(Path.of("src/main/resources/data/concord/concord/recipe"))) {
            for (Path f : files.toList()) {
                String name = f.getFileName().toString().replace(".json", "");
                Recipe r = file(name);
                if (!r.machine().equals("concord:stamp_battery")) continue;
                stamps++;
                assertEquals(Recipe.Kind.ROTATION, r.effort().kind(), name);
                assertEquals(1, r.inputs().size(), name);
                assertEquals(1, r.outputs().size(), name);
            }
        }
        assertEquals(6, stamps);
        // A crushing's joules are its hours of hand work at the quern's rate: 0.02 h is 1200 J.
        assertEquals(0.05 * 60000, file("crushing_cassiterite").effort().amount(), 1e-9);
    }

    @Test
    void missingMachinesKeepTheStandardNumbers() {
        assertEquals(Baking.STANDARD, Recipe.baking(List.of(), "concord:quern", "concord:kneading_trough", "concord:flour"));
    }
}
