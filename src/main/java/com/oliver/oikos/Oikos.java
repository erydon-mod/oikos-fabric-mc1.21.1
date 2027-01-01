package com.oliver.oikos;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntityType;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Oikos implements ModInitializer {
    public static final String MOD_ID = "oikos";
    public static final List<String> WOODS = List.of("walnut", "oak", "ebony");

    public static String inlayWood(String wood) {
        return wood.equals("oak") ? "walnut" : "oak";
    }

    public static List<CabinetBlock> CABINETS = List.of();
    public static List<PanellingBlock> PANELLING = List.of();
    public static Map<String, WineRackBlock> WINE_RACKS = Map.of();
    public static List<RailingBlock> RAILINGS = List.of();
    public static List<PanelDoorBlock> PANEL_DOORS = List.of();
    public static List<TableBlock> TABLES = List.of();
    public static List<BedroomFurniture> BEDROOM = List.of();
    public static List<ChairBlock> CHAIRS = List.of();
    public static List<SofaBlock> SOFAS = List.of();
    public static Map<String, Block> POLISHED = Map.of();
    public static List<PictureLightBlock> LIGHTS = List.of();
    public static PictureLightBlock GEORGIAN_PICTURE_LIGHT;
    public static List<CofferedCeilingBlock> COFFERS = List.of();
    public static Map<String, Block> JOINERY = Map.of();
    public static Map<String, WindowBlock> WINDOWS = Map.of();
    public static Map<String, SpiralStairBlock> SPIRALS = Map.of();
    public static List<CorniceBlock> CORNICES = List.of();
    public static Map<String, Block> PARQUET = Map.of();
    public record InlaidFloor(Block block, String pattern, String trim) {}
    public static Map<String, InlaidFloor> INLAID = Map.of();
    public static List<SwitchBlock> SWITCHES = List.of();
    public static BlockEntityType<SwitchBlockEntity> SWITCH_ENTITY;
    public static List<BathroomBlock> BATHROOMS = List.of();

    @Override
    public void onInitialize() {
        FamilyCompatibility.check();
        var furniture = new ArrayList<Item>();
        for (BookBinding binding : BookBinding.values()) {
            // Keep each binding together, shelves first, then their matching doors.
            var cases = new LinkedHashMap<String, BookshelfBlock>();
            for (String wood : WOODS) {
                String id = binding.shelfId(wood);
                var shelf = new BookshelfBlock(AbstractBlock.Settings.copy(Blocks.BOOKSHELF));
                cases.put(id, shelf);
                furniture.add(registerItem(id, shelf));
            }
            cases.forEach((id, shelf) -> furniture.add(registerItem(id + "_door",
                    new BookshelfDoorBlock(AbstractBlock.Settings.copy(Blocks.BOOKSHELF), shelf))));
        }
        var racks = new LinkedHashMap<String, WineRackBlock>();
        for (String wood : WOODS) {
            String id = wood + "_wine_rack";
            var rack = new WineRackBlock(woodSettings());
            racks.put(id, rack);
            furniture.add(registerItem(id, rack));
        }
        WINE_RACKS = Map.copyOf(racks);
        var cabinets = new ArrayList<CabinetBlock>();
        for (String wood : WOODS) {
            for (String style : List.of("modern", "georgian", "gothic", "glazed")) {
                var cabinet = CabinetBlock.create(AbstractBlock.Settings.copy(Blocks.BOOKSHELF), wood, style);
                cabinets.add(cabinet);
                furniture.add(registerItem(wood + "_" + style + "_cabinet", cabinet));
            }
        }
        CABINETS = List.copyOf(cabinets);
        var panels = new ArrayList<PanellingBlock>();
        for (String wood : WOODS) {
            for (String style : List.of("modern", "gothic", "georgian")) {
                var panel = PanellingBlock.create(AbstractBlock.Settings.copy(Blocks.BOOKSHELF), wood, style);
                panels.add(panel);
                furniture.add(registerItem(wood + "_" + style + "_panelling", panel));
            }
        }
        PANELLING = List.copyOf(panels);
        var doors = new ArrayList<PanelDoorBlock>();
        for (var panel : PANELLING) {
            var door = new PanelDoorBlock(woodSettings(), panel.wood(), panel.style());
            doors.add(door);
            furniture.add(registerItem(door.path(), door));
        }
        PANEL_DOORS = List.copyOf(doors);
        var chairs = new ArrayList<ChairBlock>();
        for (var design : ChairBlock.Design.values()) {
            for (String wood : WOODS) {
                var chair = new ChairBlock(AbstractBlock.Settings.copy(Blocks.BOOKSHELF), wood, design);
                chairs.add(chair);
                furniture.add(registerItem(chair.path(), chair));
            }
        }
        CHAIRS = List.copyOf(chairs);
        var sofas = new ArrayList<SofaBlock>();
        for (String style : List.of("modern", "georgian", "gothic")) {
            for (String wood : WOODS) {
                var sofa = new SofaBlock(woodSettings(), wood, style);
                sofas.add(sofa);
                furniture.add(registerItem(sofa.path(), sofa));
            }
        }
        SOFAS = List.copyOf(sofas);
        var tables = new ArrayList<TableBlock>();
        for (String style : List.of("modern", "georgian", "gothic")) {
            for (String wood : WOODS) {
                var table = new TableBlock(AbstractBlock.Settings.copy(Blocks.BOOKSHELF), wood, style);
                tables.add(table);
                furniture.add(registerItem(table.path(), table));
            }
        }
        TABLES = List.copyOf(tables);
        var bedroom = new ArrayList<BedroomFurniture>();
        for (String style : List.of("modern", "georgian", "gothic")) {
            for (String wood : WOODS) {
                bedroom.add(new FourPosterBedBlock(woodSettings(), wood, style));
                bedroom.add(new BedsideBlock(woodSettings(), wood, style));
                bedroom.add(new DressingTableBlock(woodSettings(), wood, style));
                bedroom.add(new MirrorBlock(woodSettings(), wood, style));
            }
        }
        BEDROOM = List.copyOf(bedroom);
        for (var piece : BEDROOM) furniture.add(registerItem(piece.path(), (Block) piece));
        var lights = new ArrayList<PictureLightBlock>();
        for (var fixture : LightFixture.values()) {
            var settings = AbstractBlock.Settings.create().strength(.5f).sounds(BlockSoundGroup.METAL);
            var light = PictureLightBlock.create(settings, fixture);
            if (fixture == LightFixture.GEORGIAN_PICTURE) GEORGIAN_PICTURE_LIGHT = light;
            lights.add(light);
            furniture.add(registerItem(fixture.id, light));
        }
        LIGHTS = List.copyOf(lights);
        var switches = new ArrayList<SwitchBlock>();
        for (String style : List.of("georgian", "gothic", "modern")) {
            var plate = new SwitchBlock(AbstractBlock.Settings.create().strength(.5f).sounds(BlockSoundGroup.METAL), style);
            var id = Identifier.of(MOD_ID, plate.path());
            switches.add(Registry.register(Registries.BLOCK, id, plate));
            furniture.add(Registry.register(Registries.ITEM, id, new SwitchItem(plate, new Item.Settings())));
        }
        SWITCHES = List.copyOf(switches);
        SWITCH_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, Identifier.of(MOD_ID, "light_switch"),
                FabricBlockEntityTypeBuilder.create(SwitchBlockEntity::new, switches.toArray(Block[]::new)).build());
        SwitchNetwork.register();
        ArchDoorEvents.register();
        var polished = new LinkedHashMap<String, Block>();
        for (var wood : WOODS) {
            var prefix = wood + "_polished_";
            var base = new Block(woodSettings());
            polished.put(prefix + "block", base);
            polished.put(prefix + "layer", WoodLayerBlock.create(woodSettings(), WoodLayerBlock.Kind.HORIZONTAL));
            polished.put(prefix + "layer_vertical", WoodLayerBlock.create(woodSettings(), WoodLayerBlock.Kind.VERTICAL));
            polished.put(prefix + "slice_vertical", WoodLayerBlock.create(woodSettings(), WoodLayerBlock.Kind.SLICE));
            polished.put(prefix + "stairs", new WoodStairsBlock(base.getDefaultState(), woodSettings()));
            polished.put(prefix + "stairs_shallow_bottom", new ShallowStairsBlock(base.getDefaultState(), woodSettings(), false));
            polished.put(prefix + "stairs_shallow_top", new ShallowStairsBlock(base.getDefaultState(), woodSettings(), true));
        }
        var building = new ArrayList<Item>();
        polished.forEach((id, block) -> building.add(registerItem(id, block)));
        var coffers = new ArrayList<CofferedCeilingBlock>();
        for (var style : List.of("georgian", "gothic", "modern")) {
            for (var wood : WOODS) {
                var ceiling = new CofferedCeilingBlock(woodSettings(), wood, style);
                coffers.add(ceiling);
                building.add(registerItem(ceiling.path(), ceiling));
            }
        }
        COFFERS = List.copyOf(coffers);
        POLISHED = Map.copyOf(polished);
        var cornices = new ArrayList<CorniceBlock>();
        for (var ceiling : COFFERS) {
            var trim = new CorniceBlock(woodSettings(), ceiling.wood(), ceiling.style());
            cornices.add(trim);
            building.add(registerItem(trim.path(), trim));
        }
        CORNICES = List.copyOf(cornices);
        var parquet = new LinkedHashMap<String, Block>();
        for (var pattern : List.of("oak_herringbone", "walnut_herringbone", "basketweave",
                "oak_floorboards", "walnut_floorboards", "ebony_herringbone", "ebony_floorboards")) {
            floorShapes((shape, block) -> parquet.put(pattern + "_" + shape, block));
        }
        parquet.forEach((id, block) -> building.add(registerItem(id, block)));
        PARQUET = Map.copyOf(parquet);

        // Every border fits the original two-wood basketweave field.
        var inlaid = new LinkedHashMap<String, InlaidFloor>();
        for (String wood : WOODS) {
            for (String finish : List.of("polished", "herringbone", "basketweave", "floorboards")) {
                String name = wood + "_" + finish;
                String pattern = switch (finish) {
                    case "polished" -> wood;
                    case "basketweave" -> finish;
                    default -> name;
                };
                for (String style : List.of("georgian", "gothic", "modern")) {
                    String trim = wood + "_" + style;
                    floorShapes((shape, block) -> inlaid.put(name + "_" + style + "_" + shape,
                            new InlaidFloor(block, pattern, trim)));
                }
            }
        }
        inlaid.forEach((id, floor) -> building.add(registerItem(id, floor.block())));
        INLAID = Map.copyOf(inlaid);
        var joinery = new LinkedHashMap<String, Block>();
        for (String wood : WOODS) {
            joinery.put(wood + "_blinds", new BlindBlock(woodSettings(), wood));
            for (String style : List.of("modern", "georgian", "gothic")) {
                for (String form : List.of("arch", "arch_layer", "alcove", "surround")) {
                    joinery.put(wood + "_" + style + "_" + form, JoineryBlock.create(woodSettings(), wood, style, form));
                }
            }
        }
        joinery.forEach((name, block) -> building.add(registerItem(name, block)));
        JOINERY = Map.copyOf(joinery);
        var windows = new LinkedHashMap<String, WindowBlock>();
        var spirals = new LinkedHashMap<String, SpiralStairBlock>();
        for (String wood : WOODS) {
            windows.put(wood + "_window_french_georgian", new WindowFrenchGeorgianBlock(woodSettings(), wood));
            for (String style : WindowGothicBlock.STYLES) {
                windows.put(wood + "_window_" + style, new WindowGothicBlock(woodSettings(), wood, style));
            }
            var spiral = new SpiralStairBlock(woodSettings(), wood);
            spirals.put(spiral.path(), spiral);
        }
        windows.forEach((name, block) -> building.add(registerItem(name, block)));
        spirals.forEach((name, block) -> building.add(registerItem(name, block)));
        WINDOWS = Map.copyOf(windows);
        SPIRALS = Map.copyOf(spirals);
        var railings = new ArrayList<RailingBlock>();
        for (String style : List.of("modern", "georgian", "gothic")) {
            for (String metal : List.of("bronze", "iron")) {
                var rail = new RailingBlock(AbstractBlock.Settings.copy(Blocks.IRON_BARS), metal, style);
                railings.add(rail);
                building.add(registerItem(rail.path(), rail));
            }
        }
        for (String wood : WOODS) {
            var wall = new RailingBlock(woodSettings(), wood, "wall");
            railings.add(wall);
            building.add(registerItem(wall.path(), wall));
        }
        RAILINGS = List.copyOf(railings);
        var bathrooms = new ArrayList<BathroomBlock>();
        for (String style : List.of("modern", "georgian", "gothic")) {
            for (var fixture : BathroomBlock.Fixture.values()) {
                bathrooms.add(BathroomBlock.create(style, fixture));
            }
        }
        BATHROOMS = List.copyOf(bathrooms);
        for (var block : bathrooms) furniture.add(registerItem(block.path(), block));
        SinkMigration.register();
        furniture.addAll(building);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.BUILDING_BLOCKS)
                .register(entries -> building.forEach(entries::add));
        Registry.register(Registries.ITEM_GROUP, Identifier.of(MOD_ID, "furniture"),
                FabricItemGroup.builder()
                        .displayName(Text.translatable("itemGroup.oikos.furniture"))
                        .icon(furniture.get(0)::getDefaultStack)
                        .entries((context, entries) -> furniture.forEach(entries::add))
                        .build());
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL)
                .register(entries -> furniture.forEach(entries::add));
    }

    private static void floorShapes(java.util.function.BiConsumer<String, Block> add) {
        var base = new Block(woodSettings());
        add.accept("block", base);
        add.accept("layer", WoodLayerBlock.create(woodSettings(), WoodLayerBlock.Kind.HORIZONTAL));
        add.accept("stairs", new WoodStairsBlock(base.getDefaultState(), woodSettings()));
    }

    private static AbstractBlock.Settings woodSettings() {
        return AbstractBlock.Settings.copy(Blocks.OAK_PLANKS);
    }

    private static Item registerItem(String path, Block furniture) {
        Identifier id = Identifier.of(MOD_ID, path);
        Block block = Registry.register(Registries.BLOCK, id, furniture);
        var settings = new Item.Settings();
        var item = block instanceof FourPosterBedBlock ? new BedroomItem(block, settings)
                : block instanceof BathroomBlock fixture ? fixture.item(settings)
                : block instanceof PanelDoorBlock ? new PanelDoorItem(block, settings) : new BlockItem(block, settings);
        return Registry.register(Registries.ITEM, id, item);
    }
}
