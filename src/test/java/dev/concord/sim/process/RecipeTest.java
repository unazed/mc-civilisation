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
        Baking.Rules r = Recipe.baking(List.of(file("milling"), file("baking")), "concord:quern", "concord:oven", "concord:flour");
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
    void aBrokenRecipeSaysWhy() {
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:a", "{\"machine\": \"m\", \"effort\": {\"kind\": \"worker\", \"amount\": 0}}"));
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:b", "{\"machine\": \"m\", \"effort\": {\"kind\": \"magic\", \"amount\": 1}}"));
        assertThrows(IllegalArgumentException.class, () -> Recipe.parse("x:c", "{\"effort\": {\"kind\": \"heat\", \"amount\": 1}}"));
    }

    @Test
    void missingMachinesKeepTheStandardNumbers() {
        assertEquals(Baking.STANDARD, Recipe.baking(List.of(), "concord:quern", "concord:oven", "concord:flour"));
    }
}
