package dev.concord;

import com.mojang.serialization.Codec;
import dev.concord.network.MarksPayload;
import dev.concord.room.Box;
import net.minecraft.Util;
import net.minecraft.network.codec.ByteBufCodecs;
import java.util.List;
import java.util.stream.IntStream;
import dev.concord.block.HouseBlock;
import dev.concord.block.StockpileBlock;
import dev.concord.debug.DebugToolItem;
import dev.concord.entity.ConcordVillager;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.minecraft.world.item.Rarity;
import dev.concord.block.TownHallBlock;
import dev.concord.menu.StockpileMenu;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import dev.concord.item.MarkingToolItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ConcordRegistry {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Concord.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Concord.MODID);
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Concord.MODID);

    // ---- data components ----

    private static final Codec<Box> BOX_CODEC = Codec.INT_STREAM.comapFlatMap(
            s -> Util.fixedSize(s, 6).map(a -> new Box(a[0], a[1], a[2], a[3], a[4], a[5])),
            b -> IntStream.of(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()));

    /** The controller a marking tool is bound to. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GlobalPos>> BOUND_CONTROLLER =
            COMPONENTS.registerComponentType("bound_controller",
                    b -> b.persistent(GlobalPos.CODEC).networkSynchronized(GlobalPos.STREAM_CODEC));

    /** The first corner of a box being marked. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BlockPos>> MARK_CORNER =
            COMPONENTS.registerComponentType("mark_corner",
                    b -> b.persistent(BlockPos.CODEC).networkSynchronized(BlockPos.STREAM_CODEC));

    /** The boxes being edited, unsaved until shift + left-click. Starts as the controller's saved boxes. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<List<Box>>> MARK_DRAFT =
            COMPONENTS.registerComponentType("mark_draft",
                    b -> b.persistent(BOX_CODEC.listOf()).networkSynchronized(MarksPayload.BOX_CODEC.apply(ByteBufCodecs.list())));

    /** A coin's settlement, name and face. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<dev.concord.item.Coin>> COIN =
            COMPONENTS.registerComponentType("coin",
                    b -> b.persistent(dev.concord.item.Coin.CODEC).networkSynchronized(dev.concord.item.Coin.STREAM_CODEC));

    // ---- blocks ----

    public static final DeferredBlock<TownHallBlock> TOWN_HALL = BLOCKS.register("town_hall",
            () -> new TownHallBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredBlock<dev.concord.power.ShaftBlock> SHAFT = BLOCKS.register("shaft",
            () -> new dev.concord.power.ShaftBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Gear.NONE));

    public static final DeferredBlock<dev.concord.power.ShaftBlock> COGWHEEL = BLOCKS.register("cogwheel",
            () -> new dev.concord.power.ShaftBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Gear.SMALL));

    public static final DeferredBlock<dev.concord.power.ShaftBlock> LARGE_COGWHEEL = BLOCKS.register("large_cogwheel",
            () -> new dev.concord.power.ShaftBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Gear.LARGE));

    public static final DeferredBlock<dev.concord.power.ShaftBlock> JOINERY_SHAFT = BLOCKS.register("joinery_shaft",
            () -> new dev.concord.power.ShaftBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Gear.NONE, dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.ShaftBlock> JOINERY_COGWHEEL = BLOCKS.register("joinery_cogwheel",
            () -> new dev.concord.power.ShaftBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Gear.SMALL, dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.ShaftBlock> JOINERY_LARGE_COGWHEEL = BLOCKS.register("joinery_large_cogwheel",
            () -> new dev.concord.power.ShaftBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Gear.LARGE, dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.GearboxBlock> JOINERY_GEARBOX = BLOCKS.register("joinery_gearbox",
            () -> new dev.concord.power.GearboxBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.5f, 3.0f)
                    .sound(SoundType.WOOD), dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.PulleyBlock> ROPE_PULLEY = BLOCKS.register("rope_pulley",
            () -> new dev.concord.power.PulleyBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<dev.concord.power.PulleyBlock> JOINERY_ROPE_PULLEY = BLOCKS.register("joinery_rope_pulley",
            () -> new dev.concord.power.PulleyBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.LargePulleyBlock> LARGE_ROPE_PULLEY = BLOCKS.register("large_rope_pulley",
            () -> new dev.concord.power.LargePulleyBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<dev.concord.power.LargePulleyBlock> JOINERY_LARGE_ROPE_PULLEY = BLOCKS.register("joinery_large_rope_pulley",
            () -> new dev.concord.power.LargePulleyBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.StepUpGearboxBlock> STEP_UP_GEARBOX = BLOCKS.register("step_up_gearbox",
            () -> new dev.concord.power.StepUpGearboxBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<dev.concord.power.StepUpGearboxBlock> JOINERY_STEP_UP_GEARBOX = BLOCKS.register("joinery_step_up_gearbox",
            () -> new dev.concord.power.StepUpGearboxBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion(), dev.concord.power.KineticBlock.Tier.JOINERY));

    public static final DeferredBlock<dev.concord.power.TakeUpBlock> TAKE_UP = BLOCKS.register("take_up",
            () -> new dev.concord.power.TakeUpBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.5f, 6.0f)
                    .sound(SoundType.METAL).noOcclusion().requiresCorrectToolForDrops()));

    public static final DeferredBlock<dev.concord.power.GearboxBlock> GEARBOX = BLOCKS.register("gearbox",
            () -> new dev.concord.power.GearboxBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)));

    public static final DeferredBlock<dev.concord.power.ClutchBlock> CLUTCH = BLOCKS.register("clutch",
            () -> new dev.concord.power.ClutchBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)));

    public static final DeferredBlock<dev.concord.power.FreewheelBlock> FREEWHEEL = BLOCKS.register("freewheel",
            () -> new dev.concord.power.FreewheelBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)));

    public static final DeferredBlock<dev.concord.power.FantailBlock> FANTAIL = BLOCKS.register("fantail",
            () -> new dev.concord.power.FantailBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<dev.concord.power.WallBearingBlock> WALL_BEARING = BLOCKS.register("wall_bearing",
            () -> new dev.concord.power.WallBearingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f, 6.0f)
                    .sound(SoundType.STONE).requiresCorrectToolForDrops()));

    public static final DeferredBlock<dev.concord.power.TestEngineBlock> TEST_ENGINE = BLOCKS.register("test_engine",
            () -> new dev.concord.power.TestEngineBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f)
                    .sound(SoundType.METAL)));

    public static final DeferredBlock<dev.concord.power.WaterWheelBlock> WATER_WHEEL = BLOCKS.register("water_wheel",
            () -> new dev.concord.power.WaterWheelBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<dev.concord.power.PaddleBlock> PADDLE = BLOCKS.register("paddle",
            () -> new dev.concord.power.PaddleBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD)));

    public static final DeferredBlock<dev.concord.power.BaffleBlock> BAFFLE = BLOCKS.register("baffle",
            () -> new dev.concord.power.BaffleBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD).forceSolidOn().noOcclusion()));

    public static final DeferredBlock<dev.concord.power.WindmillBlock> WINDMILL = BLOCKS.register("windmill",
            () -> new dev.concord.power.WindmillBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<dev.concord.power.SailBlock> SAIL = BLOCKS.register("sail",
            () -> new dev.concord.power.SailBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOL).strength(0.8f)
                    .sound(SoundType.WOOL)));

    public static final DeferredBlock<dev.concord.power.TestLoadBlock> TEST_LOAD = BLOCKS.register("test_load",
            () -> new dev.concord.power.TestLoadBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f)
                    .sound(SoundType.METAL)));

    // Creative test gear for liquids, gas and heat (no recipes): endless sources and sinks, and a heat source.
    private static DeferredBlock<dev.concord.block.FeedBlock> feed(String name, dev.concord.block.FeedBlock.Kind kind) {
        return BLOCKS.register(name, () -> new dev.concord.block.FeedBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                .strength(2.0f, 6.0f).sound(SoundType.METAL), kind));
    }

    public static final DeferredBlock<dev.concord.block.FeedBlock> LIQUID_SOURCE = feed("liquid_source", dev.concord.block.FeedBlock.Kind.LIQUID_SOURCE);
    public static final DeferredBlock<dev.concord.block.FeedBlock> LIQUID_SINK = feed("liquid_sink", dev.concord.block.FeedBlock.Kind.LIQUID_SINK);
    public static final DeferredBlock<dev.concord.block.FeedBlock> GAS_SOURCE = feed("gas_source", dev.concord.block.FeedBlock.Kind.GAS_SOURCE);
    public static final DeferredBlock<dev.concord.block.FeedBlock> GAS_SINK = feed("gas_sink", dev.concord.block.FeedBlock.Kind.GAS_SINK);
    public static final DeferredBlock<dev.concord.block.HeatSourceBlock> HEAT_SOURCE = BLOCKS.register("heat_source",
            () -> new dev.concord.block.HeatSourceBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f)
                    .sound(SoundType.METAL)));

    public static final DeferredBlock<dev.concord.block.LibraryBlock> LIBRARY = BLOCKS.register("library",
            () -> new dev.concord.block.LibraryBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredBlock<StockpileBlock> STOCKPILE = BLOCKS.register("stockpile",
            () -> new StockpileBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredBlock<HouseBlock> HOUSE = BLOCKS.register("house",
            () -> new HouseBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredBlock<dev.concord.block.FarmControllerBlock> FARM = BLOCKS.register("farm",
            () -> new dev.concord.block.FarmControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredBlock<dev.concord.block.ForesterLodgeBlock> FORESTER_LODGE = BLOCKS.register("forester_lodge",
            () -> new dev.concord.block.ForesterLodgeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    /** A pen's block, its controller: the ground its fence encloses is the pen (husbandry). */
    public static final DeferredBlock<dev.concord.block.PenBlock> PEN = BLOCKS.register("pen",
            () -> new dev.concord.block.PenBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    /** A charcoal clamp's stake, its controller (charcoal burning). */
    public static final DeferredBlock<dev.concord.block.ClampStakeBlock> CLAMP_STAKE = BLOCKS.register("clamp_stake",
            () -> new dev.concord.block.ClampStakeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.5f, 3.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));

    /** A charcoal kiln's crown, its controller: set in the roof of its chamber, a flue over it. */
    public static final DeferredBlock<dev.concord.block.KilnCrownBlock> KILN_CROWN = BLOCKS.register("kiln_crown",
            () -> new dev.concord.block.KilnCrownBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.STONE)
                    .pushReaction(PushReaction.BLOCK)));

    /** An air vent in a charcoal kiln's wall: a brick with a hole and a shutter. */
    public static final DeferredBlock<dev.concord.block.KilnVentBlock> KILN_VENT = BLOCKS.register("kiln_vent",
            () -> new dev.concord.block.KilnVentBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.STONE)));

    /** A shaft furnace's top, its controller: set on its shaft, a flue over it. */
    public static final DeferredBlock<dev.concord.block.ShaftFurnaceBlock> SHAFT_FURNACE = BLOCKS.register("shaft_furnace",
            () -> new dev.concord.block.ShaftFurnaceBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.STONE)
                    .pushReaction(PushReaction.BLOCK)));

    /** A shaft furnace's tuyere: at the foot of its wall, its air in and its copper out. */
    public static final DeferredBlock<dev.concord.block.TuyereBlock> TUYERE = BLOCKS.register("tuyere",
            () -> new dev.concord.block.TuyereBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.STONE)));

    /** A beehive coke oven's top, its controller: set in the roof of its chamber, a flue over it. */
    public static final DeferredBlock<dev.concord.block.BeehiveOvenBlock> BEEHIVE_OVEN = BLOCKS.register("beehive_oven",
            () -> new dev.concord.block.BeehiveOvenBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.SAND)
                    .strength(2.0f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.STONE)
                    .pushReaction(PushReaction.BLOCK)));

    /** A beehive oven's door: low in its wall, its air in and its coke out; water piped to it quenches the coke. */
    public static final DeferredBlock<dev.concord.block.BeehiveDoorBlock> BEEHIVE_DOOR = BLOCKS.register("beehive_door",
            () -> new dev.concord.block.BeehiveDoorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0f, 6.0f)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .lightLevel(s -> s.getValue(dev.concord.block.BeehiveDoorBlock.LIT) ? dev.concord.block.BeehiveDoorBlock.GLOWS : 0)
                    .pushReaction(PushReaction.BLOCK)));

    /** Firebricks: fireclay fired, what furnaces and ovens are lined with. */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> FIREBRICKS = BLOCKS.register("firebricks",
            () -> new net.minecraft.world.level.block.Block(BlockBehaviour.Properties.ofFullCopy(net.minecraft.world.level.block.Blocks.BRICKS).mapColor(MapColor.SAND)));

    /** A by-product oven's offtake, set in its roof: its raw gas into the pipes. */
    public static final DeferredBlock<dev.concord.block.OfftakeBlock> OFFTAKE = BLOCKS.register("offtake",
            () -> new dev.concord.block.OfftakeBlock(BlockBehaviour.Properties.ofFullCopy(net.minecraft.world.level.block.Blocks.BRICKS).mapColor(MapColor.SAND)));
    /** A by-product oven's heating wall: burns coal gas, heats the oven's walls. */
    public static final DeferredBlock<dev.concord.block.HeatingWallBlock> HEATING_WALL = BLOCKS.register("heating_wall",
            () -> new dev.concord.block.HeatingWallBlock(BlockBehaviour.Properties.ofFullCopy(net.minecraft.world.level.block.Blocks.BRICKS).mapColor(MapColor.SAND)
                    .lightLevel(s -> s.getValue(dev.concord.block.HeatingWallBlock.LIT) ? 7 : 0)));

    /** A gas burner: a firebox for piped coal gas, heating what touches it. */
    public static final DeferredBlock<dev.concord.block.GasBurnerBlock> GAS_BURNER = BLOCKS.register("gas_burner",
            () -> new dev.concord.block.GasBurnerBlock(castIron().lightLevel(s -> s.getValue(dev.concord.block.HeatingWallBlock.LIT) ? 7 : 0)));
    /** A tar still's pot, set over a firebox or a heating wall: its controller. */
    public static final DeferredBlock<dev.concord.block.TarStillBlock> TAR_STILL = BLOCKS.register("tar_still",
            () -> new dev.concord.block.TarStillBlock(castIron()));
    /** A tar still's worm tub: cooling water through a coil its vapour condenses in. */
    public static final DeferredBlock<dev.concord.block.StillWormBlock> STILL_WORM = BLOCKS.register("still_worm",
            () -> new dev.concord.block.StillWormBlock(castIron()));
    /** A tar still's receiver, one cut each (the wrench sets which). */
    public static final DeferredBlock<dev.concord.block.StillReceiverBlock> STILL_RECEIVER = BLOCKS.register("still_receiver",
            () -> new dev.concord.block.StillReceiverBlock(castIron()));
    /** A tar still's pitch bay: its pitch drawn in hot, set in a few minutes, broken out. */
    public static final DeferredBlock<dev.concord.block.PitchBayBlock> PITCH_BAY = BLOCKS.register("pitch_bay",
            () -> new dev.concord.block.PitchBayBlock(BlockBehaviour.Properties.ofFullCopy(net.minecraft.world.level.block.Blocks.BRICKS)));

    /** Coal levelled in a bed on a beehive oven's floor. No item: laid with coal. */
    public static final DeferredBlock<dev.concord.block.CoalBedBlock> COAL_BED = BLOCKS.register("coal_bed",
            () -> new dev.concord.block.CoalBedBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(0.6f)
                    .sound(SoundType.GRAVEL)
                    .noOcclusion()
                    .pushReaction(PushReaction.DESTROY)));

    /** A coal bed once it's coked: drawn, its share of the oven's coke. No item. */
    public static final DeferredBlock<dev.concord.block.CokeBedBlock> COKE_BED = BLOCKS.register("coke_bed",
            () -> new dev.concord.block.CokeBedBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.6f)
                    .sound(SoundType.GRAVEL)
                    .noOcclusion()
                    .pushReaction(PushReaction.DESTROY)));

    /** A log charred in a clamp: broken, a charcoal if it yields. No item: a clamp makes them. */
    public static final DeferredBlock<dev.concord.block.CharredStackBlock> CHARRED_STACK = BLOCKS.register("charred_stack",
            () -> new dev.concord.block.CharredStackBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(0.8f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.DESTROY)));

    /** A coppiced tree's stump growing back (forestry): no item, a forester leaves it. */
    public static final DeferredBlock<dev.concord.block.CoppiceStoolBlock> COPPICE_STOOL = BLOCKS.register("coppice_stool",
            () -> new dev.concord.block.CoppiceStoolBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.0f)
                    .sound(SoundType.WOOD)
                    .noCollission()
                    .noOcclusion()
                    .randomTicks()
                    .pushReaction(PushReaction.DESTROY)));

    public static final DeferredBlock<dev.concord.block.StudyDeskBlock> STUDY_DESK = BLOCKS.register("study_desk",
            () -> new dev.concord.block.StudyDeskBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)));

    public static final DeferredBlock<dev.concord.block.WorkbenchBlock> WORKBENCH = BLOCKS.register("workbench",
            () -> new dev.concord.block.WorkbenchBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    public static final DeferredBlock<dev.concord.block.GranaryBlock> GRANARY = BLOCKS.register("granary",
            () -> new dev.concord.block.GranaryBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)));

    /** A market's controller, and the counter it's served at (settlement/Markets). */
    public static final DeferredBlock<dev.concord.block.MarketBlock> MARKET = BLOCKS.register("market",
            () -> new dev.concord.block.MarketBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)));
    public static final DeferredBlock<dev.concord.block.MarketCounterBlock> MARKET_COUNTER = BLOCKS.register("market_counter",
            () -> new dev.concord.block.MarketCounterBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    public static final DeferredBlock<dev.concord.block.WorkshopBlock> WORKSHOP = BLOCKS.register("workshop",
            () -> new dev.concord.block.WorkshopBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    public static final DeferredBlock<dev.concord.block.QuernBlock> QUERN = BLOCKS.register("quern",
            () -> new dev.concord.block.QuernBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE)
                    .strength(2.0f, 6.0f)
                    .sound(SoundType.STONE)));

    public static final DeferredBlock<dev.concord.block.KneadingTroughBlock> KNEADING_TROUGH = BLOCKS.register("kneading_trough",
            () -> new dev.concord.block.KneadingTroughBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    public static final DeferredBlock<dev.concord.block.StampBatteryBlock> STAMP_BATTERY = BLOCKS.register("stamp_battery",
            () -> new dev.concord.block.StampBatteryBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /** A washing table: crushed ore washed to its concentrate under running water, by hand or off a shaft. */
    public static final DeferredBlock<dev.concord.block.WashingTableBlock> WASHING_TABLE = BLOCKS.register("washing_table",
            () -> new dev.concord.block.WashingTableBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f, 3.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /** A solar still: salty water in from a tank beside it, fresh water out into the tank under it, salt left behind. */
    public static final DeferredBlock<dev.concord.block.SolarStillBlock> SOLAR_STILL = BLOCKS.register("solar_still",
            () -> new dev.concord.block.SolarStillBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.5f, 2.0f)
                    .sound(SoundType.GLASS)
                    .noOcclusion()));

    public static final DeferredBlock<dev.concord.block.FireboxBlock> FIREBOX = BLOCKS.register("firebox",
            () -> new dev.concord.block.FireboxBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(3.0f, 6.0f)
                    .sound(SoundType.STONE)
                    .lightLevel(s -> s.getValue(dev.concord.block.FireboxBlock.LIT) ? 13 : 0)));

    /** Flue pipe in three bores of the same iron (slice 3 of heat). */
    public static final DeferredBlock<dev.concord.block.FlueBlock> FLUE_SMALL = flue("flue_small", 0.1);
    public static final DeferredBlock<dev.concord.block.FlueBlock> FLUE_MEDIUM = flue("flue_medium", 0.2);
    public static final DeferredBlock<dev.concord.block.FlueBlock> FLUE_LARGE = flue("flue_large", 0.4);

    private static DeferredBlock<dev.concord.block.FlueBlock> flue(String id, double bore) {
        return BLOCKS.register(id, () -> new dev.concord.block.FlueBlock(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).strength(2.0f, 6.0f).sound(SoundType.METAL).noOcclusion(), bore));
    }

    /**
     * Liquid pipes: every material's ladder of bores (sim/flows/PipeMaterial), by their names. The three
     * there were first (slice 4 of heat) keep theirs: wrought iron 25 and 50 mm, cast iron 100 mm.
     */
    public static final java.util.Map<String, DeferredBlock<dev.concord.block.PipeBlock>> PIPES = pipes();
    public static final DeferredBlock<dev.concord.block.PipeBlock> PIPE_SMALL = PIPES.get("pipe_small");
    public static final DeferredBlock<dev.concord.block.PipeBlock> PIPE_MEDIUM = PIPES.get("pipe_medium");
    public static final DeferredBlock<dev.concord.block.PipeBlock> PIPE_LARGE = PIPES.get("pipe_large");

    private static java.util.Map<String, DeferredBlock<dev.concord.block.PipeBlock>> pipes() {
        java.util.Map<String, DeferredBlock<dev.concord.block.PipeBlock>> out = new java.util.LinkedHashMap<>();
        for (var s : dev.concord.sim.flows.PipeMaterial.sizes()) {
            boolean wood = s.material() == dev.concord.sim.flows.PipeMaterial.WOOD;
            out.put(s.id(), BLOCKS.register(s.id(), () -> new dev.concord.block.PipeBlock(BlockBehaviour.Properties.of()
                    .mapColor(wood ? MapColor.WOOD : MapColor.METAL).strength(2.0f, wood ? 3.0f : 6.0f)
                    .sound(wood ? SoundType.WOOD : SoundType.METAL).noOcclusion(), s.bore(), s.material())));
        }
        return out;
    }

    /** The fitting two bores of pipe meet through. */
    public static final DeferredBlock<dev.concord.block.PipeReducerBlock> PIPE_REDUCER = BLOCKS.register("pipe_reducer",
            () -> new dev.concord.block.PipeReducerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f).sound(SoundType.METAL).noOcclusion()));

    public static final DeferredBlock<dev.concord.block.PipePortBlock> PIPE_PORT = BLOCKS.register("pipe_port",
            () -> new dev.concord.block.PipePortBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f, 6.0f).sound(SoundType.STONE)));
    public static final DeferredBlock<dev.concord.block.TankBlock> TANK = BLOCKS.register("tank",
            () -> new dev.concord.block.TankBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f).sound(SoundType.WOOD)));
    public static final DeferredBlock<dev.concord.block.IntakeBlock> INTAKE = BLOCKS.register("intake",
            () -> new dev.concord.block.IntakeBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.0f, 6.0f).sound(SoundType.METAL).noOcclusion()));

    public static final DeferredBlock<dev.concord.block.ChannelBlock> CHANNEL = BLOCKS.register("channel",
            () -> new dev.concord.block.ChannelBlock(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_ORANGE).strength(1.5f, 4.0f).sound(SoundType.STONE).noOcclusion()));

    // Steam: a boiler's front and its shell of riveted plate (steam/).
    private static BlockBehaviour.Properties plate() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(4.0f, 8.0f).sound(SoundType.METAL).requiresCorrectToolForDrops();
    }

    public static final DeferredBlock<dev.concord.steam.BoilerBlock> BOILER = BLOCKS.register("boiler",
            () -> new dev.concord.steam.BoilerBlock(plate()));
    public static final DeferredBlock<dev.concord.steam.BoilerShellBlock> BOILER_SHELL = BLOCKS.register("boiler_shell",
            () -> new dev.concord.steam.BoilerShellBlock(plate()));
    public static final DeferredBlock<dev.concord.steam.BoilerPortBlock> BOILER_FEED = BLOCKS.register("boiler_feed",
            () -> new dev.concord.steam.BoilerPortBlock(plate(), true));
    public static final DeferredBlock<dev.concord.steam.BoilerPortBlock> STEAM_VALVE = BLOCKS.register("steam_valve",
            () -> new dev.concord.steam.BoilerPortBlock(plate(), false));
    public static final DeferredBlock<dev.concord.steam.SafetyValveBlock> SAFETY_VALVE = BLOCKS.register("safety_valve",
            () -> new dev.concord.steam.SafetyValveBlock(plate()));
    public static final DeferredBlock<dev.concord.steam.BlowdownValveBlock> BLOWDOWN_VALVE = BLOCKS.register("blowdown_valve",
            () -> new dev.concord.steam.BlowdownValveBlock(plate()));

    // Steam engines: beds, cylinders, guides, the governor and the flywheel (steam/, power/FlywheelBlock).
    private static BlockBehaviour.Properties castIron() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_RED).strength(4.0f, 8.0f).sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion();
    }

    public static final DeferredBlock<dev.concord.steam.EngineBedBlock> ENGINE_BED = BLOCKS.register("engine_bed",
            () -> new dev.concord.steam.EngineBedBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.CylinderBlock> SMALL_CYLINDER = BLOCKS.register("small_cylinder",
            () -> new dev.concord.steam.CylinderBlock(castIron(), dev.concord.sim.kinetics.SteamEngine.Size.SMALL));
    public static final DeferredBlock<dev.concord.steam.CylinderBlock> LARGE_CYLINDER = BLOCKS.register("large_cylinder",
            () -> new dev.concord.steam.CylinderBlock(castIron(), dev.concord.sim.kinetics.SteamEngine.Size.LARGE));
    public static final DeferredBlock<dev.concord.steam.CrossheadGuideBlock> CROSSHEAD_GUIDE = BLOCKS.register("crosshead_guide",
            () -> new dev.concord.steam.CrossheadGuideBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.GovernorBlock> GOVERNOR = BLOCKS.register("governor",
            () -> new dev.concord.steam.GovernorBlock(castIron()));
    public static final DeferredBlock<dev.concord.power.FlywheelBlock> FLYWHEEL = BLOCKS.register("flywheel",
            () -> new dev.concord.power.FlywheelBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.CondenserBlock> CONDENSER = BLOCKS.register("condenser",
            () -> new dev.concord.steam.CondenserBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.WaterBoxBlock> WATER_BOX = BLOCKS.register("condenser_water_box",
            () -> new dev.concord.steam.WaterBoxBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.HotwellBlock> HOTWELL = BLOCKS.register("hotwell",
            () -> new dev.concord.steam.HotwellBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.SteamTrapBlock> STEAM_TRAP = BLOCKS.register("steam_trap",
            () -> new dev.concord.steam.SteamTrapBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.GasOutletBlock> GAS_OUTLET = BLOCKS.register("gas_outlet",
            () -> new dev.concord.steam.GasOutletBlock(castIron()));
    public static final DeferredBlock<dev.concord.steam.TarTapBlock> TAR_TAP = BLOCKS.register("tar_tap",
            () -> new dev.concord.steam.TarTapBlock(castIron()));

    public static final DeferredBlock<dev.concord.block.PumpBlock> PUMP = BLOCKS.register("pump",
            () -> new dev.concord.block.PumpBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.METAL)));
    /** A stop valve: a cock in a pipe run, opened or shut with the wrench. */
    public static final DeferredBlock<dev.concord.block.StopValveBlock> STOP_VALVE = BLOCKS.register("stop_valve",
            () -> new dev.concord.block.StopValveBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.METAL).noOcclusion()));
    public static final DeferredBlock<dev.concord.block.CheckValveBlock> CHECK_VALVE = BLOCKS.register("check_valve",
            () -> new dev.concord.block.CheckValveBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0f, 6.0f).sound(SoundType.METAL).noOcclusion()));
    public static final DeferredBlock<dev.concord.block.WellBlock> WELL = BLOCKS.register("well",
            () -> new dev.concord.block.WellBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f, 6.0f).sound(SoundType.STONE)));

    public static final DeferredBlock<dev.concord.block.BlowerBlock> BLOWER = BLOCKS.register("blower",
            () -> new dev.concord.block.BlowerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD).strength(2.0f, 3.0f).sound(SoundType.WOOD)));

    public static final DeferredBlock<dev.concord.block.FluePortBlock> FLUE_PORT = BLOCKS.register("flue_port",
            () -> new dev.concord.block.FluePortBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED).strength(2.0f, 6.0f).sound(SoundType.STONE)));

    /** A forge: a brick hearth on a firebox, where metal is brought to a working heat. */
    public static final DeferredBlock<dev.concord.block.ForgeBlock> FORGE = BLOCKS.register("forge",
            () -> new dev.concord.block.ForgeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f)
                    .sound(SoundType.STONE)
                    .requiresCorrectToolForDrops()
                    .lightLevel(s -> s.getValue(dev.concord.block.ForgeBlock.LIT) ? 11 : 0)));
    /** A smith's anvil: hot metal hammered into tools by hand. */
    public static final DeferredBlock<dev.concord.block.SmithsAnvilBlock> SMITHS_ANVIL = BLOCKS.register("smiths_anvil",
            () -> new dev.concord.block.SmithsAnvilBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(4.0f, 12.0f)
                    .sound(SoundType.ANVIL)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));

    /** A coining bench: billets struck into coins by hand. */
    public static final DeferredBlock<dev.concord.block.CoiningBenchBlock> COINING_BENCH = BLOCKS.register("coining_bench",
            () -> new dev.concord.block.CoiningBenchBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /** A tailor's bench: leather sewn into clothes by hand. */
    public static final DeferredBlock<dev.concord.block.TailorsBenchBlock> TAILORS_BENCH = BLOCKS.register("tailors_bench",
            () -> new dev.concord.block.TailorsBenchBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    public static final DeferredBlock<dev.concord.block.OvenBlock> OVEN = BLOCKS.register("oven",
            () -> new dev.concord.block.OvenBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.0f, 6.0f)
                    .lightLevel(s -> s.getValue(dev.concord.block.OvenBlock.LIT) ? 13 : 0)
                    .sound(SoundType.STONE)));

    public static final DeferredBlock<dev.concord.block.MineBlock> MINE = BLOCKS.register("mine",
            () -> new dev.concord.block.MineBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.5f, 6.0f)
                    .sound(SoundType.WOOD)
                    .pushReaction(PushReaction.BLOCK)));

    // ---- items ----

    public static final DeferredItem<BlockItem> TOWN_HALL_ITEM = ITEMS.registerSimpleBlockItem("town_hall", TOWN_HALL);

    public static final DeferredItem<BlockItem> HOUSE_ITEM = ITEMS.registerSimpleBlockItem("house", HOUSE);

    public static final DeferredItem<BlockItem> STUDY_DESK_ITEM = ITEMS.registerSimpleBlockItem("study_desk", STUDY_DESK);
    public static final DeferredItem<BlockItem> LIBRARY_ITEM = ITEMS.registerSimpleBlockItem("library", LIBRARY);
    public static final DeferredItem<BlockItem> SHAFT_ITEM = ITEMS.registerSimpleBlockItem("shaft", SHAFT);
    public static final DeferredItem<BlockItem> COGWHEEL_ITEM = ITEMS.registerSimpleBlockItem("cogwheel", COGWHEEL);
    public static final DeferredItem<BlockItem> LARGE_COGWHEEL_ITEM = ITEMS.registerSimpleBlockItem("large_cogwheel", LARGE_COGWHEEL);
    public static final DeferredItem<BlockItem> ROPE_PULLEY_ITEM = ITEMS.registerSimpleBlockItem("rope_pulley", ROPE_PULLEY);
    public static final DeferredItem<BlockItem> JOINERY_ROPE_PULLEY_ITEM = ITEMS.registerSimpleBlockItem("joinery_rope_pulley", JOINERY_ROPE_PULLEY);
    public static final DeferredItem<BlockItem> LARGE_ROPE_PULLEY_ITEM = ITEMS.registerSimpleBlockItem("large_rope_pulley", LARGE_ROPE_PULLEY);
    public static final DeferredItem<BlockItem> JOINERY_LARGE_ROPE_PULLEY_ITEM = ITEMS.registerSimpleBlockItem("joinery_large_rope_pulley", JOINERY_LARGE_ROPE_PULLEY);
    public static final DeferredItem<BlockItem> STEP_UP_GEARBOX_ITEM = ITEMS.registerSimpleBlockItem("step_up_gearbox", STEP_UP_GEARBOX);
    public static final DeferredItem<BlockItem> JOINERY_STEP_UP_GEARBOX_ITEM = ITEMS.registerSimpleBlockItem("joinery_step_up_gearbox", JOINERY_STEP_UP_GEARBOX);
    public static final DeferredItem<BlockItem> TAKE_UP_ITEM = ITEMS.registerSimpleBlockItem("take_up", TAKE_UP);
    public static final DeferredItem<BlockItem> GEARBOX_ITEM = ITEMS.registerSimpleBlockItem("gearbox", GEARBOX);
    public static final DeferredItem<BlockItem> JOINERY_SHAFT_ITEM = ITEMS.registerSimpleBlockItem("joinery_shaft", JOINERY_SHAFT);
    public static final DeferredItem<BlockItem> JOINERY_COGWHEEL_ITEM = ITEMS.registerSimpleBlockItem("joinery_cogwheel", JOINERY_COGWHEEL);
    public static final DeferredItem<BlockItem> JOINERY_LARGE_COGWHEEL_ITEM = ITEMS.registerSimpleBlockItem("joinery_large_cogwheel", JOINERY_LARGE_COGWHEEL);
    public static final DeferredItem<BlockItem> JOINERY_GEARBOX_ITEM = ITEMS.registerSimpleBlockItem("joinery_gearbox", JOINERY_GEARBOX);
    public static final DeferredItem<BlockItem> CLUTCH_ITEM = ITEMS.registerSimpleBlockItem("clutch", CLUTCH);
    public static final DeferredItem<BlockItem> WALL_BEARING_ITEM = ITEMS.registerSimpleBlockItem("wall_bearing", WALL_BEARING);
    public static final DeferredItem<BlockItem> FREEWHEEL_ITEM = ITEMS.registerSimpleBlockItem("freewheel", FREEWHEEL);
    public static final DeferredItem<BlockItem> FANTAIL_ITEM = ITEMS.registerSimpleBlockItem("fantail", FANTAIL);
    public static final DeferredItem<BlockItem> TEST_ENGINE_ITEM = ITEMS.registerSimpleBlockItem("test_engine", TEST_ENGINE);
    public static final DeferredItem<BlockItem> TEST_LOAD_ITEM = ITEMS.registerSimpleBlockItem("test_load", TEST_LOAD);
    public static final DeferredItem<BlockItem> LIQUID_SOURCE_ITEM = ITEMS.registerSimpleBlockItem("liquid_source", LIQUID_SOURCE);
    public static final DeferredItem<BlockItem> LIQUID_SINK_ITEM = ITEMS.registerSimpleBlockItem("liquid_sink", LIQUID_SINK);
    public static final DeferredItem<BlockItem> GAS_SOURCE_ITEM = ITEMS.registerSimpleBlockItem("gas_source", GAS_SOURCE);
    public static final DeferredItem<BlockItem> GAS_SINK_ITEM = ITEMS.registerSimpleBlockItem("gas_sink", GAS_SINK);
    public static final DeferredItem<BlockItem> HEAT_SOURCE_ITEM = ITEMS.registerSimpleBlockItem("heat_source", HEAT_SOURCE);
    public static final DeferredItem<BlockItem> WATER_WHEEL_ITEM = ITEMS.registerSimpleBlockItem("water_wheel", WATER_WHEEL);
    public static final DeferredItem<BlockItem> PADDLE_ITEM = ITEMS.registerSimpleBlockItem("paddle", PADDLE);
    public static final DeferredItem<BlockItem> BAFFLE_ITEM = ITEMS.registerSimpleBlockItem("baffle", BAFFLE);
    public static final DeferredItem<BlockItem> WINDMILL_ITEM = ITEMS.registerSimpleBlockItem("windmill", WINDMILL);
    public static final DeferredItem<BlockItem> SAIL_ITEM = ITEMS.registerSimpleBlockItem("sail", SAIL);

    public static final DeferredItem<BlockItem> WORKBENCH_ITEM = ITEMS.registerSimpleBlockItem("workbench", WORKBENCH);

    public static final DeferredItem<BlockItem> FARM_ITEM = ITEMS.registerSimpleBlockItem("farm", FARM);

    public static final DeferredItem<BlockItem> FORESTER_LODGE_ITEM = ITEMS.registerSimpleBlockItem("forester_lodge", FORESTER_LODGE);
    public static final DeferredItem<BlockItem> CLAMP_STAKE_ITEM = ITEMS.registerSimpleBlockItem("clamp_stake", CLAMP_STAKE);
    public static final DeferredItem<BlockItem> PEN_ITEM = ITEMS.registerSimpleBlockItem("pen", PEN);
    public static final DeferredItem<BlockItem> KILN_CROWN_ITEM = ITEMS.registerSimpleBlockItem("kiln_crown", KILN_CROWN);
    public static final DeferredItem<BlockItem> KILN_VENT_ITEM = ITEMS.registerSimpleBlockItem("kiln_vent", KILN_VENT);
    public static final DeferredItem<BlockItem> SHAFT_FURNACE_ITEM = ITEMS.registerSimpleBlockItem("shaft_furnace", SHAFT_FURNACE);
    public static final DeferredItem<BlockItem> TUYERE_ITEM = ITEMS.registerSimpleBlockItem("tuyere", TUYERE);
    public static final DeferredItem<BlockItem> BEEHIVE_OVEN_ITEM = ITEMS.registerSimpleBlockItem("beehive_oven", BEEHIVE_OVEN);
    public static final DeferredItem<BlockItem> BEEHIVE_DOOR_ITEM = ITEMS.registerSimpleBlockItem("beehive_door", BEEHIVE_DOOR);
    public static final DeferredItem<BlockItem> FIREBRICKS_ITEM = ITEMS.registerSimpleBlockItem("firebricks", FIREBRICKS);
    /** A firebrick: fireclay fired in a furnace. Four make firebricks; one mends a firebox as a brick does. */
    public static final DeferredItem<Item> FIREBRICK = ITEMS.register("firebrick", () -> new Item(new Item.Properties()));
    /** Coke, from a beehive oven: a fuel that hardly smokes (the fuel table's), and later what smelts iron. */
    public static final DeferredItem<Item> COKE = ITEMS.register("coke", () -> new Item(new Item.Properties()));

    public static final DeferredItem<BlockItem> STOCKPILE_ITEM = ITEMS.registerSimpleBlockItem("stockpile", STOCKPILE);

    public static final DeferredItem<BlockItem> GRANARY_ITEM = ITEMS.registerSimpleBlockItem("granary", GRANARY);

    public static final DeferredItem<BlockItem> MARKET_ITEM = ITEMS.registerSimpleBlockItem("market", MARKET);
    public static final DeferredItem<BlockItem> MARKET_COUNTER_ITEM = ITEMS.registerSimpleBlockItem("market_counter", MARKET_COUNTER);

    public static final DeferredItem<BlockItem> WORKSHOP_ITEM = ITEMS.registerSimpleBlockItem("workshop", WORKSHOP);

    public static final DeferredItem<BlockItem> QUERN_ITEM = ITEMS.registerSimpleBlockItem("quern", QUERN);

    public static final DeferredItem<BlockItem> OVEN_ITEM = ITEMS.registerSimpleBlockItem("oven", OVEN);
    public static final DeferredItem<BlockItem> FORGE_ITEM = ITEMS.registerSimpleBlockItem("forge", FORGE);
    public static final DeferredItem<BlockItem> SMITHS_ANVIL_ITEM = ITEMS.registerSimpleBlockItem("smiths_anvil", SMITHS_ANVIL);
    public static final DeferredItem<BlockItem> COINING_BENCH_ITEM = ITEMS.registerSimpleBlockItem("coining_bench", COINING_BENCH);
    public static final DeferredItem<BlockItem> TAILORS_BENCH_ITEM = ITEMS.registerSimpleBlockItem("tailors_bench", TAILORS_BENCH);
    public static final DeferredItem<dev.concord.item.CoinItem> COPPER_COIN = ITEMS.register("copper_coin", () -> new dev.concord.item.CoinItem(new Item.Properties()));
    /** Copper brought to a working heat on a forge, for the anvil. */
    public static final DeferredItem<Item> COPPER_BILLET = ITEMS.register("copper_billet", () -> new Item(new Item.Properties()));
    /** Tin, and bronze (copper with an eighth of tin: sim/Alloys), tapped from a shaft furnace charged with both ores; bronze at a working heat. */
    public static final DeferredItem<Item> TIN_INGOT = ITEMS.register("tin_ingot", () -> new Item(new Item.Properties()));
    public static final DeferredItem<Item> BRONZE_INGOT = ITEMS.register("bronze_ingot", () -> new Item(new Item.Properties()));
    /** What iron ore leaves a shaft furnace as (sim/Smelting), and the same heated on a forge to be hammered into wrought iron. */
    public static final DeferredItem<Item> IRON_BLOOM = ITEMS.register("iron_bloom", () -> new Item(new Item.Properties()));
    public static final DeferredItem<Item> HOT_IRON_BLOOM = ITEMS.register("hot_iron_bloom", () -> new Item(new Item.Properties()));
    public static final DeferredItem<Item> BRONZE_BILLET = ITEMS.register("bronze_billet", () -> new Item(new Item.Properties()));
    public static final DeferredItem<BlockItem> KNEADING_TROUGH_ITEM = ITEMS.registerSimpleBlockItem("kneading_trough", KNEADING_TROUGH);

    public static final DeferredItem<BlockItem> STAMP_BATTERY_ITEM = ITEMS.registerSimpleBlockItem("stamp_battery", STAMP_BATTERY);
    public static final DeferredItem<BlockItem> WASHING_TABLE_ITEM = ITEMS.registerSimpleBlockItem("washing_table", WASHING_TABLE);
    public static final DeferredItem<BlockItem> SOLAR_STILL_ITEM = ITEMS.registerSimpleBlockItem("solar_still", SOLAR_STILL);

    public static final DeferredItem<BlockItem> FIREBOX_ITEM = ITEMS.registerSimpleBlockItem("firebox", FIREBOX);
    public static final DeferredItem<BlockItem> FLUE_SMALL_ITEM = ITEMS.registerSimpleBlockItem("flue_small", FLUE_SMALL);
    public static final DeferredItem<BlockItem> FLUE_MEDIUM_ITEM = ITEMS.registerSimpleBlockItem("flue_medium", FLUE_MEDIUM);
    public static final DeferredItem<BlockItem> FLUE_LARGE_ITEM = ITEMS.registerSimpleBlockItem("flue_large", FLUE_LARGE);
    public static final DeferredItem<BlockItem> FLUE_PORT_ITEM = ITEMS.registerSimpleBlockItem("flue_port", FLUE_PORT);
    public static final java.util.Map<String, DeferredItem<BlockItem>> PIPE_ITEMS = pipeItems();

    private static java.util.Map<String, DeferredItem<BlockItem>> pipeItems() {
        java.util.Map<String, DeferredItem<BlockItem>> out = new java.util.LinkedHashMap<>();
        PIPES.forEach((id, block) -> out.put(id, ITEMS.registerSimpleBlockItem(id, block)));
        return out;
    }

    public static final DeferredItem<BlockItem> PIPE_REDUCER_ITEM = ITEMS.registerSimpleBlockItem("pipe_reducer", PIPE_REDUCER);
    /**
     * The metals pipes are made of (the owner's ask, 2026-12-11), ahead of the works that make them: pig
     * iron as it's tapped and cast, wrought iron puddled from it, lead, and copper refined. Until those
     * works exist the Workbench makes them from what there is (Construction).
     */
    public static final DeferredItem<Item> PIG_IRON = ITEMS.register("pig_iron", () -> new Item(new Item.Properties()));
    public static final DeferredItem<Item> WROUGHT_IRON = ITEMS.register("wrought_iron", () -> new Item(new Item.Properties()));
    public static final DeferredItem<Item> LEAD_INGOT = ITEMS.register("lead_ingot", () -> new Item(new Item.Properties()));
    public static final DeferredItem<BlockItem> PIPE_PORT_ITEM = ITEMS.registerSimpleBlockItem("pipe_port", PIPE_PORT);
    public static final DeferredItem<BlockItem> TANK_ITEM = ITEMS.registerSimpleBlockItem("tank", TANK);
    public static final DeferredItem<BlockItem> INTAKE_ITEM = ITEMS.registerSimpleBlockItem("intake", INTAKE);
    public static final DeferredItem<BlockItem> CHANNEL_ITEM = ITEMS.registerSimpleBlockItem("channel", CHANNEL);
    public static final DeferredItem<BlockItem> BLOWER_ITEM = ITEMS.registerSimpleBlockItem("blower", BLOWER);
    public static final DeferredItem<BlockItem> PUMP_ITEM = ITEMS.registerSimpleBlockItem("pump", PUMP);
    public static final DeferredItem<BlockItem> CHECK_VALVE_ITEM = ITEMS.registerSimpleBlockItem("check_valve", CHECK_VALVE);
    public static final DeferredItem<BlockItem> STOP_VALVE_ITEM = ITEMS.registerSimpleBlockItem("stop_valve", STOP_VALVE);
    public static final DeferredItem<BlockItem> WELL_ITEM = ITEMS.registerSimpleBlockItem("well", WELL);
    public static final DeferredItem<BlockItem> BOILER_ITEM = ITEMS.registerSimpleBlockItem("boiler", BOILER);
    public static final DeferredItem<BlockItem> BOILER_SHELL_ITEM = ITEMS.registerSimpleBlockItem("boiler_shell", BOILER_SHELL);
    public static final DeferredItem<BlockItem> BOILER_FEED_ITEM = ITEMS.registerSimpleBlockItem("boiler_feed", BOILER_FEED);
    public static final DeferredItem<BlockItem> STEAM_VALVE_ITEM = ITEMS.registerSimpleBlockItem("steam_valve", STEAM_VALVE);
    public static final DeferredItem<BlockItem> BLOWDOWN_VALVE_ITEM = ITEMS.registerSimpleBlockItem("blowdown_valve", BLOWDOWN_VALVE);
    public static final DeferredItem<BlockItem> SAFETY_VALVE_ITEM = ITEMS.registerSimpleBlockItem("safety_valve", SAFETY_VALVE);
    public static final DeferredItem<BlockItem> ENGINE_BED_ITEM = ITEMS.registerSimpleBlockItem("engine_bed", ENGINE_BED);
    public static final DeferredItem<BlockItem> SMALL_CYLINDER_ITEM = ITEMS.registerSimpleBlockItem("small_cylinder", SMALL_CYLINDER);
    public static final DeferredItem<BlockItem> LARGE_CYLINDER_ITEM = ITEMS.registerSimpleBlockItem("large_cylinder", LARGE_CYLINDER);
    public static final DeferredItem<BlockItem> CROSSHEAD_GUIDE_ITEM = ITEMS.registerSimpleBlockItem("crosshead_guide", CROSSHEAD_GUIDE);
    public static final DeferredItem<BlockItem> GOVERNOR_ITEM = ITEMS.registerSimpleBlockItem("governor", GOVERNOR);
    public static final DeferredItem<BlockItem> FLYWHEEL_ITEM = ITEMS.registerSimpleBlockItem("flywheel", FLYWHEEL);
    public static final DeferredItem<BlockItem> CONDENSER_ITEM = ITEMS.registerSimpleBlockItem("condenser", CONDENSER);
    public static final DeferredItem<BlockItem> WATER_BOX_ITEM = ITEMS.registerSimpleBlockItem("condenser_water_box", WATER_BOX);
    public static final DeferredItem<BlockItem> HOTWELL_ITEM = ITEMS.registerSimpleBlockItem("hotwell", HOTWELL);
    public static final DeferredItem<BlockItem> STEAM_TRAP_ITEM = ITEMS.registerSimpleBlockItem("steam_trap", STEAM_TRAP);
    public static final DeferredItem<BlockItem> GAS_OUTLET_ITEM = ITEMS.registerSimpleBlockItem("gas_outlet", GAS_OUTLET);
    public static final DeferredItem<BlockItem> TAR_TAP_ITEM = ITEMS.registerSimpleBlockItem("tar_tap", TAR_TAP);
    public static final DeferredItem<BlockItem> OFFTAKE_ITEM = ITEMS.registerSimpleBlockItem("offtake", OFFTAKE);
    public static final DeferredItem<BlockItem> HEATING_WALL_ITEM = ITEMS.registerSimpleBlockItem("heating_wall", HEATING_WALL);
    public static final DeferredItem<BlockItem> GAS_BURNER_ITEM = ITEMS.registerSimpleBlockItem("gas_burner", GAS_BURNER);
    public static final DeferredItem<BlockItem> TAR_STILL_ITEM = ITEMS.registerSimpleBlockItem("tar_still", TAR_STILL);
    public static final DeferredItem<BlockItem> STILL_WORM_ITEM = ITEMS.registerSimpleBlockItem("still_worm", STILL_WORM);
    public static final DeferredItem<BlockItem> STILL_RECEIVER_ITEM = ITEMS.registerSimpleBlockItem("still_receiver", STILL_RECEIVER);
    public static final DeferredItem<BlockItem> PITCH_BAY_ITEM = ITEMS.registerSimpleBlockItem("pitch_bay", PITCH_BAY);
    /** Coal-tar pitch, set in a still's pitch bay. */
    public static final DeferredItem<Item> PITCH = ITEMS.register("pitch", () -> new Item(new Item.Properties()));
    /** An empty barrel, and one full of each liquid that goes in barrels (settlement/Barrels). */
    public static final DeferredItem<Item> BARREL = ITEMS.register("barrel", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final java.util.Map<String, DeferredItem<Item>> FULL_BARRELS = new java.util.LinkedHashMap<>();

    static {
        for (String f : dev.concord.settlement.Barrels.LIQUIDS) {
            FULL_BARRELS.put(f, ITEMS.register(f + "_barrel", () -> new dev.concord.item.BarrelItem(f, new Item.Properties().stacksTo(4))));
        }
    }

    /** A gasholder's tank: those set against each other hold coal gas at a steady pressure (liquid/Gasholders). */
    public static final DeferredBlock<dev.concord.block.GasholderBlock> GASHOLDER = BLOCKS.register("gasholder",
            () -> new dev.concord.block.GasholderBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.5f, 6.0f).sound(SoundType.METAL)));
    public static final DeferredItem<BlockItem> GASHOLDER_ITEM = ITEMS.registerSimpleBlockItem("gasholder", GASHOLDER);

    /** A barrel stand: fills barrels from the pipes, or empties them into them, to and from the store it's set against. */
    public static final DeferredBlock<dev.concord.block.BarrelStandBlock> BARREL_STAND = BLOCKS.register("barrel_stand",
            () -> new dev.concord.block.BarrelStandBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f, 3.0f).sound(SoundType.WOOD).noOcclusion()));
    public static final DeferredItem<BlockItem> BARREL_STAND_ITEM = ITEMS.registerSimpleBlockItem("barrel_stand", BARREL_STAND);

    public static final DeferredItem<BlockItem> MINE_ITEM = ITEMS.registerSimpleBlockItem("mine", MINE);

    /** Milled wheat: what a Quern makes and a Kneading Trough works into dough. */
    public static final DeferredItem<net.minecraft.world.item.Item> FLOUR = ITEMS.registerSimpleItem("flour");

    /** Flour and water kneaded: what an Oven bakes. */
    public static final DeferredItem<net.minecraft.world.item.Item> DOUGH = ITEMS.registerSimpleItem("dough");

    /** A boiler's fusible plug: a brass plug with a tin core, fitted in its crown; it melts if the water drops below it. */
    public static final DeferredItem<dev.concord.steam.FusiblePlugItem> FUSIBLE_PLUG = ITEMS.register("fusible_plug",
            () -> new dev.concord.steam.FusiblePlugItem(new Item.Properties()));

    /** What a firebox's grate is raked of: half a kilo of it an item. */
    public static final DeferredItem<net.minecraft.world.item.Item> ASH = ITEMS.registerSimpleItem("ash");

    /** A drive rope: 8 m of manila, strung between rope pulleys with the wrench. */
    public static final DeferredItem<dev.concord.item.DriveRopeItem> DRIVE_ROPE = ITEMS.register("drive_rope",
            () -> new dev.concord.item.DriveRopeItem(new Item.Properties()));

    /**
     * What a stamp battery makes of minerals (the chains page's crushing steps), each with the
     * mineral it's made of: its name stays in signs until the colony has read that mineral in full.
     */
    public static final java.util.Map<String, String> CRUSHED_FROM = Util.make(new java.util.LinkedHashMap<>(), m -> {
        m.put("crushed_cassiterite", "cassiterite");
        m.put("crushed_malachite", "malachite");
        m.put("crushed_gold_ore", "gold");
        m.put("quartz_sand", "quartz");
        m.put("pumice_powder", "pumice");
        m.put("obsidian_grit", "obsidian");
        m.put("garnet_abrasive", "garnet");
    });
    public static final List<String> CRUSHED_IDS = List.copyOf(CRUSHED_FROM.keySet());

    public static final java.util.Map<String, DeferredItem<Item>> CRUSHED = crushed();

    /** Washed cassiterite: what a Washing Table leaves of the crushed ore, for the smelter to come. */
    public static final DeferredItem<Item> TIN_CONCENTRATE = ITEMS.register("tin_concentrate", () -> new dev.concord.item.MineralItem(new Item.Properties()));

    /** Washed malachite: richer than the ore as mined, so a furnace gives more copper for it and less slag. */
    public static final DeferredItem<Item> COPPER_CONCENTRATE = ITEMS.register("copper_concentrate", () -> new dev.concord.item.MineralItem(new Item.Properties()));
    /** Slag: the rock a furnace melts out of its ore, and the copper it holds back. */
    public static final DeferredItem<Item> SLAG = ITEMS.registerSimpleItem("slag");

    /** Salt: what a Solar Still's pan is left with, a kilogram an item. */
    public static final DeferredItem<Item> SALT = ITEMS.registerSimpleItem("salt");

    private static java.util.Map<String, DeferredItem<Item>> crushed() {
        java.util.Map<String, DeferredItem<Item>> items = new java.util.LinkedHashMap<>();
        for (String id : CRUSHED_IDS) items.put(id, ITEMS.register(id, () -> new dev.concord.item.MineralItem(new Item.Properties())));
        return java.util.Collections.unmodifiableMap(items);
    }

    /**
     * Raw minerals as they come out of the ground: every mineral the deposit families name
     * ({@code data/concord/concord/family}), under the same id, in the order the creative tab shows
     * them. None is a vanilla item: coal comes as lignite, bituminous coal and anthracite, redstone's
     * mineral is cinnabar, and gold, diamond, quartz, amethyst, basalt and obsidian are the mod's own.
     */
    public static final List<String> MINERAL_IDS = List.of(
            "hematite", "magnetite", "limonite", "siderite", "pyrite", "chalcopyrite", "malachite", "galena",
            "sphalerite", "cassiterite", "wolframite", "chromite", "pentlandite", "bauxite", "pyrolusite",
            "gold", "placer_gold", "cinnabar", "graphite", "sulfur", "peat", "lignite", "bituminous_coal",
            "anthracite", "halite", "sylvite", "gypsum", "borax", "nitre", "fluorite", "limestone", "dolomite",
            "marble", "basalt", "obsidian", "pumice", "fireclay", "kaolin", "mica", "quartz", "amethyst",
            "beryl", "garnet", "jade", "lazurite", "diamond");

    public static final java.util.Map<String, DeferredItem<Item>> MINERALS = minerals();

    private static java.util.Map<String, DeferredItem<Item>> minerals() {
        java.util.Map<String, DeferredItem<Item>> items = new java.util.LinkedHashMap<>();
        for (String id : MINERAL_IDS) items.put(id, ITEMS.register(id, () -> new dev.concord.item.MineralItem(new Item.Properties())));
        return java.util.Collections.unmodifiableMap(items);
    }

    // ---- creative tab ----

    public static final DeferredRegister<net.minecraft.world.item.CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Concord.MODID);

    /** Everything the mod adds, in one tab. */
    public static final DeferredHolder<net.minecraft.world.item.CreativeModeTab, net.minecraft.world.item.CreativeModeTab> TAB =
            TABS.register("concord", () -> net.minecraft.world.item.CreativeModeTab.builder()
                    .title(net.minecraft.network.chat.Component.translatable("itemGroup.concord"))
                    .icon(() -> ConcordRegistry.TOWN_HALL_ITEM.get().getDefaultInstance())
                    .displayItems((params, out) -> {
                        out.accept(TOWN_HALL_ITEM);
                        out.accept(STOCKPILE_ITEM);
                        out.accept(HOUSE_ITEM);
                        out.accept(FARM_ITEM);
                        out.accept(FORESTER_LODGE_ITEM);
                        out.accept(PEN_ITEM);
                        out.accept(CLAMP_STAKE_ITEM);
                        out.accept(KILN_CROWN_ITEM);
                        out.accept(KILN_VENT_ITEM);
                        out.accept(SHAFT_FURNACE_ITEM);
                        out.accept(TUYERE_ITEM);
                        out.accept(BEEHIVE_OVEN_ITEM);
                        out.accept(BEEHIVE_DOOR_ITEM);
                        out.accept(OFFTAKE_ITEM);
                        out.accept(HEATING_WALL_ITEM);
                        out.accept(GAS_BURNER_ITEM);
                        out.accept(TAR_STILL_ITEM);
                        out.accept(STILL_WORM_ITEM);
                        out.accept(STILL_RECEIVER_ITEM);
                        out.accept(PITCH_BAY_ITEM);
                        out.accept(FIREBRICKS_ITEM);
                        out.accept(GRANARY_ITEM);
                        out.accept(WORKSHOP_ITEM);
                        out.accept(MARKET_ITEM);
                        out.accept(MARKET_COUNTER_ITEM);
                        out.accept(QUERN_ITEM);
                        out.accept(KNEADING_TROUGH_ITEM);
                        out.accept(OVEN_ITEM);
                        out.accept(FORGE_ITEM);
                        out.accept(SMITHS_ANVIL_ITEM);
                        out.accept(COINING_BENCH_ITEM);
                        out.accept(TAILORS_BENCH_ITEM);
                        out.accept(COPPER_COIN);
                        out.accept(COPPER_BILLET);
                        out.accept(TIN_INGOT);
                        out.accept(BRONZE_INGOT);
                        out.accept(BRONZE_BILLET);
                        out.accept(IRON_BLOOM);
                        out.accept(HOT_IRON_BLOOM);
                        out.accept(STAMP_BATTERY_ITEM);
                        out.accept(WASHING_TABLE_ITEM);
                        out.accept(FIREBOX_ITEM);
                        out.accept(ConcordRegistry.FLUE_SMALL_ITEM);
                        out.accept(ConcordRegistry.FLUE_MEDIUM_ITEM);
                        out.accept(ConcordRegistry.FLUE_LARGE_ITEM);
                        out.accept(ConcordRegistry.FLUE_PORT_ITEM);
                        out.accept(ConcordRegistry.BLOWER_ITEM);
                        PIPE_ITEMS.values().forEach(out::accept);
                        out.accept(PIPE_REDUCER_ITEM);
                        out.accept(ConcordRegistry.PIPE_PORT_ITEM);
                        out.accept(ConcordRegistry.TANK_ITEM);
                        out.accept(ConcordRegistry.INTAKE_ITEM);
                        out.accept(ConcordRegistry.CHANNEL_ITEM);
                        out.accept(ConcordRegistry.PUMP_ITEM);
                        out.accept(ConcordRegistry.CHECK_VALVE_ITEM);
                        out.accept(ConcordRegistry.STOP_VALVE_ITEM);
                        out.accept(ConcordRegistry.BARREL_STAND_ITEM);
                        out.accept(ConcordRegistry.SOLAR_STILL_ITEM);
                        out.accept(ConcordRegistry.GASHOLDER_ITEM);
                        out.accept(ConcordRegistry.WELL_ITEM);
                        out.accept(ConcordRegistry.BOILER_ITEM);
                        out.accept(ConcordRegistry.BOILER_SHELL_ITEM);
                        out.accept(ConcordRegistry.BOILER_FEED_ITEM);
                        out.accept(ConcordRegistry.STEAM_VALVE_ITEM);
                        out.accept(ConcordRegistry.BLOWDOWN_VALVE_ITEM);
                        out.accept(ConcordRegistry.SAFETY_VALVE_ITEM);
                        out.accept(ConcordRegistry.ENGINE_BED_ITEM);
                        out.accept(ConcordRegistry.SMALL_CYLINDER_ITEM);
                        out.accept(ConcordRegistry.LARGE_CYLINDER_ITEM);
                        out.accept(ConcordRegistry.CROSSHEAD_GUIDE_ITEM);
                        out.accept(ConcordRegistry.GOVERNOR_ITEM);
                        out.accept(ConcordRegistry.FLYWHEEL_ITEM);
                        out.accept(ConcordRegistry.CONDENSER_ITEM);
                        out.accept(ConcordRegistry.WATER_BOX_ITEM);
                        out.accept(ConcordRegistry.HOTWELL_ITEM);
                        out.accept(ConcordRegistry.STEAM_TRAP_ITEM);
                        out.accept(ConcordRegistry.GAS_OUTLET_ITEM);
                        out.accept(ConcordRegistry.TAR_TAP_ITEM);
                        out.accept(ConcordRegistry.FUSIBLE_PLUG);
                        out.accept(MINE_ITEM);
                        out.accept(LIBRARY_ITEM);
                        out.accept(SHAFT_ITEM);
                        out.accept(COGWHEEL_ITEM);
                        out.accept(LARGE_COGWHEEL_ITEM);
                        out.accept(ROPE_PULLEY_ITEM);
                        out.accept(LARGE_ROPE_PULLEY_ITEM);
                        out.accept(DRIVE_ROPE);
                        out.accept(TAKE_UP_ITEM);
                        out.accept(GEARBOX_ITEM);
                        out.accept(STEP_UP_GEARBOX_ITEM);
                        out.accept(JOINERY_SHAFT_ITEM);
                        out.accept(JOINERY_COGWHEEL_ITEM);
                        out.accept(JOINERY_LARGE_COGWHEEL_ITEM);
                        out.accept(JOINERY_GEARBOX_ITEM);
                        out.accept(JOINERY_STEP_UP_GEARBOX_ITEM);
                        out.accept(JOINERY_ROPE_PULLEY_ITEM);
                        out.accept(JOINERY_LARGE_ROPE_PULLEY_ITEM);
                        out.accept(CLUTCH_ITEM);
                        out.accept(FREEWHEEL_ITEM);
                        out.accept(WALL_BEARING_ITEM);
                        out.accept(TEST_ENGINE_ITEM);
                        out.accept(TEST_LOAD_ITEM);
                        out.accept(LIQUID_SOURCE_ITEM);
                        out.accept(LIQUID_SINK_ITEM);
                        out.accept(GAS_SOURCE_ITEM);
                        out.accept(GAS_SINK_ITEM);
                        out.accept(HEAT_SOURCE_ITEM);
                        out.accept(WATER_WHEEL_ITEM);
                        out.accept(PADDLE_ITEM);
                        out.accept(BAFFLE_ITEM);
                        out.accept(WINDMILL_ITEM);
                        out.accept(SAIL_ITEM);
                        out.accept(FANTAIL_ITEM);
                        out.accept(ConcordRegistry.TACHOMETER.get());
                        out.accept(STUDY_DESK_ITEM);
                        out.accept(WORKBENCH_ITEM);
                        out.accept(ConcordRegistry.MARKING_TOOL);
                        out.accept(ConcordRegistry.PROSPECTORS_PICK);
                        out.accept(ConcordRegistry.DEBUG_TOOL);
                        out.accept(FLOUR);
                        out.accept(ASH);
                        out.accept(ConcordRegistry.THERMOMETER);
                        out.accept(ConcordRegistry.PRESSURE_GAUGE);
                        out.accept(ConcordRegistry.SOIL_PROBE);
                        out.accept(ConcordRegistry.COPPER_PICK);
                        out.accept(ConcordRegistry.COPPER_FELLING_AXE);
                        out.accept(ConcordRegistry.COPPER_HOE);
                        out.accept(ConcordRegistry.BRONZE_PICK);
                        out.accept(ConcordRegistry.BRONZE_AXE);
                        out.accept(ConcordRegistry.BRONZE_HOE);
                        out.accept(ConcordRegistry.WRENCH);
                        MINERALS.values().forEach(out::accept);
                        out.accept(COKE);
                        out.accept(PIG_IRON);
                        out.accept(WROUGHT_IRON);
                        out.accept(LEAD_INGOT);
                        out.accept(PITCH);
                        out.accept(BARREL);
                        FULL_BARRELS.values().forEach(out::accept);
                        out.accept(FIREBRICK);
                        CRUSHED.values().forEach(out::accept);
                        out.accept(TIN_CONCENTRATE);
                        out.accept(COPPER_CONCENTRATE);
                        out.accept(SLAG);
                        out.accept(SALT);
                    })
                    .build());

    // ---- entities ----

    /** Things of Concord's kept on another mod's block entity. */
    public static final DeferredRegister<net.neoforged.neoforge.attachment.AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(net.neoforged.neoforge.registries.NeoForgeRegistries.ATTACHMENT_TYPES, Concord.MODID);
    /** What a workshop's workers have brought to a Farmer's Delight station and it hasn't taken in yet (compat/FarmersDelight). */
    public static final java.util.function.Supplier<net.neoforged.neoforge.attachment.AttachmentType<net.neoforged.neoforge.items.ItemStackHandler>> LARDER =
            ATTACHMENTS.register("larder", () -> net.neoforged.neoforge.attachment.AttachmentType.serializable(() -> new net.neoforged.neoforge.items.ItemStackHandler(9)).build());

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, Concord.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<ConcordVillager>> VILLAGER = ENTITIES.register("villager",
            () -> EntityType.Builder.of(ConcordVillager::new, MobCategory.MISC)
                    .sized(0.6f, 1.95f)
                    .eyeHeight(1.62f)
                    .clientTrackingRange(10)
                    .build("villager"));

    // ---- menus ----

    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Concord.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<StockpileMenu>> STOCKPILE_MENU =
            MENUS.register("stockpile", () -> IMenuTypeExtension.create(StockpileMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> QUERN_MENU = MENUS.register("quern",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.QUERN, id, inv, extra)));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> TROUGH_MENU = MENUS.register("kneading_trough",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.TROUGH, id, inv, extra)));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> OVEN_MENU = MENUS.register("oven",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.OVEN, id, inv, extra)));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> FIREBOX_MENU = MENUS.register("firebox",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.FIREBOX, id, inv, extra)));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> STAMPS_MENU = MENUS.register("stamp_battery",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.STAMPS, id, inv, extra)));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> FORGE_MENU = MENUS.register("forge",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.FORGE, id, inv, extra)));
    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> ANVIL_MENU = MENUS.register("smiths_anvil",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.ANVIL, id, inv, extra)));
    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> COINING_MENU = MENUS.register("coining_bench",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.COINING, id, inv, extra)));
    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> TAILOR_MENU = MENUS.register("tailors_bench",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.TAILOR, id, inv, extra)));

    public static final DeferredHolder<MenuType<?>, MenuType<dev.concord.menu.MachineMenu>> WASHING_MENU = MENUS.register("washing_table",
            () -> IMenuTypeExtension.create((id, inv, extra) -> new dev.concord.menu.MachineMenu(dev.concord.menu.MachineMenu.Kind.WASHING, id, inv, extra)));

    // ---- block entities ----

    public static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Concord.MODID);

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.BoilerBlockEntity>> BOILER_ENTITY =
            BLOCK_ENTITIES.register("boiler", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.BoilerBlockEntity::new, BOILER.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.BoilerPortBlockEntity>> BOILER_PORT_ENTITY =
            BLOCK_ENTITIES.register("boiler_port", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.BoilerPortBlockEntity::new, BOILER_FEED.get(), STEAM_VALVE.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.BlowdownValveBlockEntity>> BLOWDOWN_VALVE_ENTITY =
            BLOCK_ENTITIES.register("blowdown_valve", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.BlowdownValveBlockEntity::new, BLOWDOWN_VALVE.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.EngineBedBlockEntity>> ENGINE_BED_ENTITY =
            BLOCK_ENTITIES.register("engine_bed", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.EngineBedBlockEntity::new, ENGINE_BED.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.CylinderBlockEntity>> CYLINDER_ENTITY =
            BLOCK_ENTITIES.register("cylinder", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.CylinderBlockEntity::new, SMALL_CYLINDER.get(), LARGE_CYLINDER.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.CondenserBlockEntity>> CONDENSER_ENTITY =
            BLOCK_ENTITIES.register("condenser", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.CondenserBlockEntity::new, CONDENSER.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.WaterBoxBlockEntity>> WATER_BOX_ENTITY =
            BLOCK_ENTITIES.register("condenser_water_box", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.WaterBoxBlockEntity::new, WATER_BOX.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.HotwellBlockEntity>> HOTWELL_ENTITY =
            BLOCK_ENTITIES.register("hotwell", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.HotwellBlockEntity::new, HOTWELL.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.SteamTrapBlockEntity>> STEAM_TRAP_ENTITY =
            BLOCK_ENTITIES.register("steam_trap", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.SteamTrapBlockEntity::new, STEAM_TRAP.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.TankBlockEntity>> TANK_ENTITY =
            BLOCK_ENTITIES.register("tank", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.TankBlockEntity::new, TANK.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.IntakeBlockEntity>> INTAKE_ENTITY =
            BLOCK_ENTITIES.register("intake", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.IntakeBlockEntity::new, INTAKE.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.PumpBlockEntity>> PUMP_ENTITY =
            BLOCK_ENTITIES.register("pump", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.PumpBlockEntity::new, PUMP.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.WellBlockEntity>> WELL_ENTITY =
            BLOCK_ENTITIES.register("well", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.WellBlockEntity::new, WELL.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.BlowerBlockEntity>> BLOWER_ENTITY =
            BLOCK_ENTITIES.register("blower", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.BlowerBlockEntity::new, BLOWER.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.QuernBlockEntity>> QUERN_ENTITY =
            BLOCK_ENTITIES.register("quern", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.QuernBlockEntity::new, QUERN.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.ForgeBlockEntity>> FORGE_ENTITY =
            BLOCK_ENTITIES.register("forge", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.ForgeBlockEntity::new, FORGE.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.SmithsAnvilBlockEntity>> SMITHS_ANVIL_ENTITY =
            BLOCK_ENTITIES.register("smiths_anvil", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.SmithsAnvilBlockEntity::new, SMITHS_ANVIL.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.CoiningBenchBlockEntity>> COINING_BENCH_ENTITY =
            BLOCK_ENTITIES.register("coining_bench", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.CoiningBenchBlockEntity::new, COINING_BENCH.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.TailorsBenchBlockEntity>> TAILORS_BENCH_ENTITY =
            BLOCK_ENTITIES.register("tailors_bench", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.TailorsBenchBlockEntity::new, TAILORS_BENCH.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.KneadingTroughBlockEntity>> KNEADING_TROUGH_ENTITY =
            BLOCK_ENTITIES.register("kneading_trough", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.KneadingTroughBlockEntity::new, KNEADING_TROUGH.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.OvenBlockEntity>> OVEN_ENTITY =
            BLOCK_ENTITIES.register("oven", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.OvenBlockEntity::new, OVEN.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.KilnBlockEntity>> KILN_ENTITY =
            BLOCK_ENTITIES.register("kiln", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.KilnBlockEntity::new, KILN_CROWN.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.ShaftFurnaceBlockEntity>> SHAFT_FURNACE_ENTITY =
            BLOCK_ENTITIES.register("shaft_furnace", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.ShaftFurnaceBlockEntity::new, SHAFT_FURNACE.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.BeehiveOvenBlockEntity>> BEEHIVE_OVEN_ENTITY =
            BLOCK_ENTITIES.register("beehive_oven", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.BeehiveOvenBlockEntity::new, BEEHIVE_OVEN.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.BeehiveDoorBlockEntity>> BEEHIVE_DOOR_ENTITY =
            BLOCK_ENTITIES.register("beehive_door", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.BeehiveDoorBlockEntity::new, BEEHIVE_DOOR.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.OfftakeBlockEntity>> OFFTAKE_ENTITY =
            BLOCK_ENTITIES.register("offtake", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.OfftakeBlockEntity::new, OFFTAKE.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.GasBurnerBlockEntity>> GAS_BURNER_ENTITY =
            BLOCK_ENTITIES.register("gas_burner", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.GasBurnerBlockEntity::new, GAS_BURNER.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.TarStillBlockEntity>> TAR_STILL_ENTITY =
            BLOCK_ENTITIES.register("tar_still", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.TarStillBlockEntity::new, TAR_STILL.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.StillWormBlockEntity>> STILL_WORM_ENTITY =
            BLOCK_ENTITIES.register("still_worm", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.StillWormBlockEntity::new, STILL_WORM.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.GasholderBlockEntity>> GASHOLDER_ENTITY =
            BLOCK_ENTITIES.register("gasholder", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.GasholderBlockEntity::new, GASHOLDER.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.WashingTableBlockEntity>> WASHING_TABLE_ENTITY =
            BLOCK_ENTITIES.register("washing_table", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.WashingTableBlockEntity::new, WASHING_TABLE.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.SolarStillBlockEntity>> SOLAR_STILL_ENTITY =
            BLOCK_ENTITIES.register("solar_still", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.SolarStillBlockEntity::new, SOLAR_STILL.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.BarrelStandBlockEntity>> BARREL_STAND_ENTITY =
            BLOCK_ENTITIES.register("barrel_stand", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.BarrelStandBlockEntity::new, BARREL_STAND.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.StillReceiverBlockEntity>> STILL_RECEIVER_ENTITY =
            BLOCK_ENTITIES.register("still_receiver", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.StillReceiverBlockEntity::new, STILL_RECEIVER.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.PitchBayBlockEntity>> PITCH_BAY_ENTITY =
            BLOCK_ENTITIES.register("pitch_bay", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.PitchBayBlockEntity::new, PITCH_BAY.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.HeatingWallBlockEntity>> HEATING_WALL_ENTITY =
            BLOCK_ENTITIES.register("heating_wall", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.HeatingWallBlockEntity::new, HEATING_WALL.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.GasOutletBlockEntity>> GAS_OUTLET_ENTITY =
            BLOCK_ENTITIES.register("gas_outlet", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.GasOutletBlockEntity::new, GAS_OUTLET.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.steam.TarTapBlockEntity>> TAR_TAP_ENTITY =
            BLOCK_ENTITIES.register("tar_tap", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.steam.TarTapBlockEntity::new, TAR_TAP.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.FireboxBlockEntity>> FIREBOX_ENTITY =
            BLOCK_ENTITIES.register("firebox", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.FireboxBlockEntity::new, FIREBOX.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.ShaftMachineBlockEntity>> STAMP_BATTERY_ENTITY =
            BLOCK_ENTITIES.register("stamp_battery", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of((pos, state) -> new dev.concord.block.ShaftMachineBlockEntity(ConcordRegistry.STAMP_BATTERY_ENTITY.get(), pos, state,
                            dev.concord.block.StampBatteryBlock.MACHINE, dev.concord.block.StampBatteryBlock.CRUSH), STAMP_BATTERY.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.power.KineticBlockEntity>> KINETIC_ENTITY =
            BLOCK_ENTITIES.register("kinetic", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.power.KineticBlockEntity::new, SHAFT.get(), COGWHEEL.get(), LARGE_COGWHEEL.get(), GEARBOX.get(), CLUTCH.get(), FREEWHEEL.get(), WALL_BEARING.get(), TAKE_UP.get(),
                            JOINERY_SHAFT.get(), JOINERY_COGWHEEL.get(), JOINERY_LARGE_COGWHEEL.get(), JOINERY_GEARBOX.get(), FLYWHEEL.get(),
                            STEP_UP_GEARBOX.get(), JOINERY_STEP_UP_GEARBOX.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.power.PulleyBlockEntity>> PULLEY_ENTITY =
            BLOCK_ENTITIES.register("rope_pulley", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.power.PulleyBlockEntity::new, ROPE_PULLEY.get(), JOINERY_ROPE_PULLEY.get(),
                            LARGE_ROPE_PULLEY.get(), JOINERY_LARGE_ROPE_PULLEY.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.power.TestBenchBlockEntity>> TEST_ENTITY =
            BLOCK_ENTITIES.register("test_bench", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.power.TestBenchBlockEntity::new, TEST_ENGINE.get(), TEST_LOAD.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.FeedBlockEntity>> FEED_ENTITY =
            BLOCK_ENTITIES.register("feed", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.FeedBlockEntity::new, LIQUID_SOURCE.get(), LIQUID_SINK.get(), GAS_SOURCE.get(), GAS_SINK.get()).build(null));
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.block.HeatSourceBlockEntity>> HEAT_SOURCE_ENTITY =
            BLOCK_ENTITIES.register("heat_source", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.block.HeatSourceBlockEntity::new, HEAT_SOURCE.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.power.WheelBlockEntity>> WHEEL_ENTITY =
            BLOCK_ENTITIES.register("water_wheel", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.power.WheelBlockEntity::new, WATER_WHEEL.get()).build(null));

    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>,
            net.minecraft.world.level.block.entity.BlockEntityType<dev.concord.power.WindmillBlockEntity>> WINDMILL_ENTITY =
            BLOCK_ENTITIES.register("windmill", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(dev.concord.power.WindmillBlockEntity::new, WINDMILL.get()).build(null));

    /** The engineer's tool: the stress view while held, a part's numbers when used on it. */
    public static final DeferredItem<dev.concord.item.TachometerItem> TACHOMETER = ITEMS.register("tachometer",
            () -> new dev.concord.item.TachometerItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<DebugToolItem> DEBUG_TOOL = ITEMS.register("debug_tool",
            () -> new DebugToolItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    public static final DeferredItem<MarkingToolItem> MARKING_TOOL = ITEMS.register("marking_tool",
            () -> new MarkingToolItem(new Item.Properties().stacksTo(1)));

    /** Reads what the ground under a clicked block holds. Made at the Workbench once Mining is researched. */
    public static final DeferredItem<dev.concord.item.ProspectorsPickItem> PROSPECTORS_PICK = ITEMS.register("prospectors_pick",
            () -> new dev.concord.item.ProspectorsPickItem(new Item.Properties().stacksTo(1)));

    /** Reads a block's temperature: held, above the hotbar; used on it, its readings and chart. Made at the Workbench once Baking is researched. */
    public static final DeferredItem<dev.concord.item.ThermometerItem> THERMOMETER = ITEMS.register("thermometer",
            () -> new dev.concord.item.ThermometerItem(new Item.Properties().stacksTo(1)));

    /** Reads a flue's pressure and flow, a firebox's draught, or the smoke in the air. Made at the Workbench once Baking is researched. */
    public static final DeferredItem<dev.concord.item.PressureGaugeItem> PRESSURE_GAUGE = ITEMS.register("pressure_gauge",
            () -> new dev.concord.item.PressureGaugeItem(new Item.Properties().stacksTo(1)));

    /** Held, shows every settlement plot round by its soil's water, and the aimed one's numbers above the hotbar. Made at the Workbench once Plumbing is researched. */
    public static final DeferredItem<Item> SOIL_PROBE = ITEMS.register("soil_probe", () -> new Item(new Item.Properties().stacksTo(1)));
    /** Copper as a tool's material: between stone and iron, and it digs what stone digs. */
    public static final net.minecraft.world.item.Tier COPPER_TIER = new net.neoforged.neoforge.common.SimpleTier(
            net.minecraft.tags.BlockTags.INCORRECT_FOR_STONE_TOOL, 190, 5.0f, 1.5f, 8,
            () -> net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.world.item.Items.COPPER_INGOT));
    /** Copper tools: real ones (a pickaxe, an axe, a hoe, in the game's tags), made for villagers' work (settlement/Toolkits). */
    public static final DeferredItem<Item> COPPER_PICK = ITEMS.register("copper_pickaxe", () -> new net.minecraft.world.item.PickaxeItem(COPPER_TIER,
            new Item.Properties().attributes(net.minecraft.world.item.PickaxeItem.createAttributes(COPPER_TIER, 1.0f, -2.8f))));
    public static final DeferredItem<Item> COPPER_FELLING_AXE = ITEMS.register("copper_axe", () -> new net.minecraft.world.item.AxeItem(COPPER_TIER,
            new Item.Properties().attributes(net.minecraft.world.item.AxeItem.createAttributes(COPPER_TIER, 7.0f, -3.2f))));
    public static final DeferredItem<Item> COPPER_HOE = ITEMS.register("copper_hoe", () -> new net.minecraft.world.item.HoeItem(COPPER_TIER,
            new Item.Properties().attributes(net.minecraft.world.item.HoeItem.createAttributes(COPPER_TIER, -1.0f, -2.0f))));

    /** Bronze: harder than copper and longer lived, a little short of iron (softened: a good tin bronze is about wrought iron's match). */
    public static final net.minecraft.world.item.Tier BRONZE_TIER = new net.neoforged.neoforge.common.SimpleTier(
            net.minecraft.tags.BlockTags.INCORRECT_FOR_IRON_TOOL, 230, 5.75f, 2.0f, 12,
            () -> net.minecraft.world.item.crafting.Ingredient.of(BRONZE_INGOT.get()));
    public static final DeferredItem<Item> BRONZE_PICK = ITEMS.register("bronze_pickaxe", () -> new net.minecraft.world.item.PickaxeItem(BRONZE_TIER,
            new Item.Properties().attributes(net.minecraft.world.item.PickaxeItem.createAttributes(BRONZE_TIER, 1.0f, -2.8f))));
    public static final DeferredItem<Item> BRONZE_AXE = ITEMS.register("bronze_axe", () -> new net.minecraft.world.item.AxeItem(BRONZE_TIER,
            new Item.Properties().attributes(net.minecraft.world.item.AxeItem.createAttributes(BRONZE_TIER, 6.5f, -3.15f))));
    public static final DeferredItem<Item> BRONZE_HOE = ITEMS.register("bronze_hoe", () -> new net.minecraft.world.item.HoeItem(BRONZE_TIER,
            new Item.Properties().attributes(net.minecraft.world.item.HoeItem.createAttributes(BRONZE_TIER, -1.5f, -1.5f))));

    /** Turns a block to a side picked on the face it's used on, or sneaking, opens and closes that side's connection (block/Wrenchable). */
    public static final DeferredItem<dev.concord.item.WrenchItem> WRENCH = ITEMS.register("wrench",
            () -> new dev.concord.item.WrenchItem(new Item.Properties().stacksTo(1)));

    private ConcordRegistry() {
    }

    static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        TABS.register(modBus);
        MENUS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        ATTACHMENTS.register(modBus);
        modBus.addListener(EntityAttributeCreationEvent.class,
                e -> e.put(VILLAGER.get(), ConcordVillager.createAttributes().build()));
    }
}
