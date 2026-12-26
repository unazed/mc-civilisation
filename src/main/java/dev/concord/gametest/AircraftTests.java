package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.sim.Techs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

/** Immersive Aircraft's recipes as Concord has them (data/immersive_aircraft): each wants a part its tech unlocks. */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class AircraftTests {
    private AircraftTests() {
    }

    @GameTest(template = Build.ROOM)
    public static void anAircraftWantsAPartItsTechUnlocks(GameTestHelper helper) {
        if (!ModList.get().isLoaded("immersive_aircraft")) {
            helper.succeed();
            return;
        }
        var recipes = helper.getLevel().getRecipeManager();
        Map.of("gyrodyne", "joinery_gearbox", "airship", "small_cylinder", "cargo_airship", "condenser",
                "biplane", "still_receiver", "quadrocopter", "still_receiver").forEach((craft, part) -> {
            var recipe = recipes.byKey(ResourceLocation.fromNamespaceAndPath("immersive_aircraft", craft));
            if (recipe.isEmpty()) helper.fail("no recipe for the " + craft);
            String id = Concord.MODID + ":" + part;
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
            if (recipe.get().value().getIngredients().stream().noneMatch(i -> i.test(stack))) helper.fail("the " + craft + " doesn't want a " + part);
            if (Techs.unlocking(id).isEmpty()) helper.fail("no tech unlocks the " + part);
        });
        for (var made : recipes.getRecipes()) {
            String out = BuiltInRegistries.ITEM.getKey(made.value().getResultItem(helper.getLevel().registryAccess()).getItem()).toString();
            if (List.of("warship", "bomb_bay", "rotary_cannon", "heavy_crossbow").stream().anyMatch(n -> out.equals("immersive_aircraft:" + n))) {
                helper.fail(out + " can be made (" + made.id() + ")");
            }
        }
        helper.succeed();
    }
}
