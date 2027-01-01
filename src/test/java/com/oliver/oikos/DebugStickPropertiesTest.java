package com.oliver.oikos;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DebugStickPropertiesTest {
    @BeforeAll
    static void register() {
        BookshelfBlockTest.registerFurniture();
    }

    private static List<String> controls(BlockState state) {
        return DebugStickProperties.visible(state.getBlock().getStateManager().getProperties(), state,
                EmptyBlockView.INSTANCE, BlockPos.ORIGIN).stream().map(Property::getName).toList();
    }

    @Test
    void bathroomControlsKeepBothHalvesOfEveryPairTogether() {
        assertEquals(15, Oikos.BATHROOMS.size());
        for (var block : Oikos.BATHROOMS) {
            for (var state : block.getStateManager().getStates()) {
                var expected = switch (block.fixture()) {
                    case BATH -> block.path().equals("georgian_bath") ? List.of("bronze", "on") : List.of("on");
                    case SHOWER -> List.of("on");
                    case SINK -> List.of("facing", "large", "offset", "on", "pedestal");
                    case TOILET, BIDET -> List.of("facing", "on");
                };
                assertEquals(expected, controls(state), block::path);
            }
        }
    }

    @Test
    void lightControlsHideUnneededRotationAndAutomaticSuspensionParts() {
        for (var light : Oikos.LIGHTS) {
            boolean rotate = light.fixture().pendant() || light.wallMounted()
                    || light.deskMounted() && light.fixture() != LightFixture.GOTHIC_TABLE
                    && light.fixture() != LightFixture.MODERN_TABLE;
            for (var state : light.getStateManager().getStates()) {
                var expected = new java.util.ArrayList<>(rotate ? List.of("facing", "lit") : List.of("lit"));
                if (light.fixture() == LightFixture.MODERN_TABLE || light.fixture() == LightFixture.GOTHIC_TABLE) expected.add("shade");
                if (light.fixture() == LightFixture.MODERN_TABLE || light.fixture() == LightFixture.GEORGIAN_TABLE) expected.add("silk");
                if (light.fixture().picture()) expected.add(0, "extended");
                if (light.wallMounted()) expected.add("offset");
                if (!light.fixture().spotlight()) expected.add("size");
                assertEquals(expected, controls(state));
            }
        }
    }

    @Test
    void chairHalvesFoldIntoOneSetOfControls() {
        for (var chair : Oikos.CHAIRS) {
            for (var state : chair.getStateManager().getStates()) {
                assertTrue(state.contains(ChairBlock.HALF));
                // Even if a support disappeared, the player can pull a tucked chair out.
                assertEquals(state.get(ChairBlock.TUCKED) ? List.of("facing", "tucked") : List.of("facing"),
                        controls(state));
            }
        }
    }

    @Test
    void automaticStackPartsStayOutOfTheCycleAndDecoratedFacesKeepTheirInlaySwitch() {
        for (var cabinet : Oikos.CABINETS) {
            var expected = switch (cabinet.style()) {
                case "georgian", "gothic" -> List.of("display", "facing", "inlay", "open");
                default -> List.of("display", "facing", "open");
            };
            for (var state : cabinet.getStateManager().getStates()) {
                assertTrue(state.contains(CabinetBlock.PART));
                assertEquals(expected, controls(state));
            }
        }
        for (var panel : Oikos.PANELLING) {
            for (var state : panel.getStateManager().getStates()) {
                boolean plain = switch (panel.style()) {
                    case "modern" -> true;
                    case "georgian" -> switch (PanellingBlock.storedPart(state)) {
                        case DADO, EXTRA -> true;
                        default -> false;
                    };
                    default -> false;
                };
                assertEquals(plain ? List.of("facing", "layers") : List.of("facing", "inlay", "layers"),
                        controls(state));
            }
        }
    }

    @Test
    void doorSwingIsInternalAndUnrelatedBlocksKeepTheirProperties() {
        for (var id : Registries.BLOCK.getIds()) {
            if (!id.getNamespace().equals(Oikos.MOD_ID)) continue;
            var block = Registries.BLOCK.get(id);
            if (block instanceof BookshelfDoorBlock) {
                for (var state : block.getStateManager().getStates()) {
                    assertTrue(state.contains(BookshelfDoorBlock.SWING_BACK));
                    assertEquals(List.of("facing", "open"), controls(state));
                }
            } else if (block instanceof BookshelfBlock) {
                assertEquals(List.of("facing"), controls(block.getDefaultState()));
            }
        }
        // Vanilla doors share the very same HALF property as the chairs.
        for (var block : List.of(Blocks.OAK_DOOR, Blocks.WHITE_BED, Blocks.OAK_STAIRS, Blocks.STONE)) {
            var properties = block.getStateManager().getProperties();
            assertSame(properties, DebugStickProperties.visible(properties, block.getDefaultState(),
                    EmptyBlockView.INSTANCE, BlockPos.ORIGIN));
        }
    }
}
