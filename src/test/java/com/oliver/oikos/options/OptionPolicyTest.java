package com.oliver.oikos.options;

import com.oliver.oikos.*;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.*;

import static net.minecraft.block.HorizontalFacingBlock.FACING;
import static org.junit.jupiter.api.Assertions.*;

class OptionPolicyTest {
    private static final BlockPos POS = new BlockPos(-16, 76, 15);
    private final Map<BlockPos, BlockState> cells = new HashMap<>();
    private final List<List<BlockState>> submissions = new ArrayList<>();
    private final BlockView world = (BlockView) Proxy.newProxyInstance(
            BlockView.class.getClassLoader(), new Class<?>[]{BlockView.class}, (proxy, method, args) -> {
                if (!method.getName().equals("getBlockState")) throw new AssertionError(method);
                return cells.getOrDefault(args[0], Blocks.AIR.getDefaultState());
            });

    @BeforeAll
    static void registerFurniture() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        if (!Registries.ITEM_GROUP.containsId(Identifier.of("oikos", "furniture"))) new Oikos().onInitialize();
    }

    // Exercise the same Java-only handoff between installed mods as OptionsClient.
    private Draft open(BlockState start) {
        cells.put(POS, start);
        assertTrue(Options.owns(start));
        assertEquals(POS, OptionPolicy.anchor(world, POS));
        Function<BlockState, List<Property<?>>> controls = s -> OptionPolicy.controls(world, POS, s);
        BiFunction<BlockState, Property<?>, List<BlockState>> choices =
                (s, p) -> OptionPolicy.choices(world, POS, s, p);
        BiFunction<BlockState, Property<?>, String> label = OptionsClient::value;
        Predicate<List<BlockState>> submit = path -> {
            assertSame(start, cells.get(POS));
            assertFalse(path.isEmpty());
            assertTrue(path.size() <= Options.MAX_STEPS);
            BlockState previous = start;
            for (var next : path) {
                var from = previous;
                assertNotSame(from, next);
                assertTrue(controls.apply(from).stream().anyMatch(p -> choices.apply(from, p).contains(next)));
                previous = next;
            }
            return submissions.add(path);
        };
        return new Draft(Map.of("state", start, "pos", POS, "controls", controls,
                "choices", choices, "label", label, "submit", submit));
    }

    @Test
    void panelSidesCoverAllLayoutsAndNeverRemoveTheLastFace() {
        for (var block : Oikos.PANELLING) {
            var defaults = block.getDefaultState();
            for (int mask = 1; mask <= 63; mask++) {
                var start = PanellingBlock.withFaces(defaults, mask).with(PanellingBlock.LAYERS, 3)
                        .with(PanellingBlock.WATERLOGGED, true);
                var draft = open(start);
                assertFalse(draft.controls().contains(FACING));
                assertEquals(start.contains(PanellingBlock.INLAY), draft.controls().contains(PanellingBlock.INLAY));
                assertTrue(OptionPolicy.choices(world, POS, start, FACING).isEmpty());
                for (var side : PanelSides.values()) {
                    var p = side.property;
                    assertTrue(draft.controls().contains(p));
                    assertEquals(side.selected(start) ? "On" : "Off", draft.value(p));
                    draft.cycle(p, 1);
                    var next = draft.state();
                    assertEquals(3, next.get(PanellingBlock.LAYERS));
                    assertTrue(next.get(PanellingBlock.WATERLOGGED));
                    assertSame(start, cells.get(POS));
                    if (side.required(start)) {
                        assertSame(start, next);
                        assertFalse(draft.changed());
                    } else {
                        int change = PanellingBlock.faceMask(next) ^ mask;
                        assertEquals(1, Integer.bitCount(change));
                        assertNotEquals(side.selected(start), side.selected(next));
                        draft.cycle(p, -1);
                        assertSame(start, draft.state());
                        assertFalse(draft.changed());
                    }
                }
                draft.reset();
                assertEquals(PanellingBlock.faceMask(defaults), PanellingBlock.faceMask(draft.state()));
                assertEquals(1, draft.state().get(PanellingBlock.LAYERS));
                assertTrue(draft.state().get(PanellingBlock.WATERLOGGED));
                assertSame(start, cells.get(POS));
                assertTrue(draft.apply());
                submissions.clear();
            }
        }
    }

    @Test
    void panelCornerFloorAndCeilingApplyAsOneDraft() {
        var start = Oikos.PANELLING.stream().filter(b -> b.style().equals("gothic")).findFirst().orElseThrow().getDefaultState();
        var draft = open(start);
        draft.cycle(PanelSides.EAST.property, 1);
        draft.cycle(PanelSides.CEILING.property, 1);
        draft.cycle(PanelSides.FLOOR.property, -1);
        draft.cycle(PanellingBlock.INLAY, 1);
        draft.cycle(PanellingBlock.LAYERS, 1);
        assertEquals(2 | 4 | 16 | 32, PanellingBlock.faceMask(draft.state()));
        assertFalse(draft.state().get(PanellingBlock.INLAY));
        assertEquals(2, draft.state().get(PanellingBlock.LAYERS));
        assertSame(start, cells.get(POS));
        assertTrue(submissions.isEmpty());
        assertTrue(draft.apply());
        assertEquals(1, submissions.size());
        assertEquals(5, submissions.get(0).size());
    }

    @Test
    void removeSofaWhileEditingCannotReadFacingFromAir() {
        var start = Oikos.SOFAS.get(0).getDefaultState();
        var draft = open(start);
        cells.remove(POS);
        assertTrue(OptionPolicy.choices(world, POS, start, FACING).isEmpty());
        draft.cycle(FACING, 1);
        assertSame(start, draft.state());
        draft.reset();
        assertTrue(submissions.isEmpty());
        assertTrue(cells.isEmpty());
    }

    @Test
    void sofaCombinesSilkAndFacingWithoutWritingDuringPreview() {
        assertFalse(Oikos.SOFAS.isEmpty());
        for (var sofa : Oikos.SOFAS) {
            var start = sofa.getDefaultState();
            var draft = open(start);
            assertEquals(List.of(SofaBlock.SILK, FACING), draft.controls());
            assertEquals(7, OptionPolicy.choices(world, POS, start, SofaBlock.SILK).size());
            draft.cycle(SofaBlock.SILK, 1);
            var dyed = draft.state();
            draft.cycle(FACING, -1);
            assertTrue(draft.changed());
            assertNotEquals(start.get(SofaBlock.SILK), dyed.get(SofaBlock.SILK));
            assertEquals(dyed.get(SofaBlock.SILK), draft.state().get(SofaBlock.SILK));
            assertNotEquals(start.get(FACING), draft.state().get(FACING));
            assertSame(start, cells.get(POS));
            assertTrue(submissions.isEmpty());
            assertTrue(draft.apply());
            assertEquals(List.of(List.of(dyed, draft.state())), submissions);
            submissions.clear();
        }
    }

    @Test
    void joinedSofaKeepsItsAxisThroughDyePreviewButSeparateSilksTurnFreely() {
        var start = Oikos.SOFAS.get(0).getDefaultState();
        var front = start.get(FACING);
        var beside = POS.offset(front.rotateYClockwise());
        cells.put(beside, start);
        var draft = open(start);
        draft.cycle(SofaBlock.SILK, 1);
        var dyed = draft.state();
        draft.cycle(FACING, 1);
        assertSame(dyed.with(FACING, front.getOpposite()), draft.state());
        assertTrue(draft.apply());
        cells.put(beside, dyed);
        assertEquals(4, OptionPolicy.choices(world, POS, start, FACING).size());
    }

    @Test
    void chairTuckDependsOnThePreviewFacingAndNeverOffersTheOtherHalf() {
        var start = Oikos.CHAIRS.get(0).getDefaultState();
        var draft = open(start);
        assertEquals(List.of(FACING), draft.controls());
        draft.cycle(FACING, 1);
        cells.put(POS.offset(draft.state().get(FACING)), Oikos.TABLES.get(0).getDefaultState());
        assertTrue(draft.controls().contains(ChairBlock.TUCKED));
        assertFalse(draft.controls().contains(ChairBlock.HALF));
        draft.cycle(ChairBlock.TUCKED, 1);
        assertTrue(draft.state().get(ChairBlock.TUCKED));
        assertTrue(draft.apply());
        assertEquals(2, submissions.get(0).size());
        draft.cycle(FACING, 1);
        assertFalse(draft.state().get(ChairBlock.TUCKED));
    }

    @Test
    void cabinetCombinesDisplayAndDoorsWhileResetPreservesItsSection() {
        var start = Oikos.CABINETS.get(0).getDefaultState().with(CabinetBlock.PART, CabinetBlock.Part.UPPER);
        var draft = open(start);
        assertFalse(draft.controls().contains(CabinetBlock.PART));
        draft.cycle(CabinetBlock.DISPLAY, 1);
        var display = draft.state();
        draft.cycle(CabinetBlock.OPEN, 1);
        assertNotEquals(start.get(CabinetBlock.DISPLAY), draft.state().get(CabinetBlock.DISPLAY));
        assertSame(display.cycle(CabinetBlock.OPEN), draft.state());
        assertTrue(draft.apply());
        assertEquals(List.of(List.of(display, draft.state())), submissions);
        var reset = open(draft.state());
        reset.reset();
        assertSame(start, reset.state());
        assertTrue(reset.apply());
        assertEquals(2, submissions.size());
    }

    @Test
    void everyLightCanEditPowerWithoutASwitchOrRoomSurvey() {
        assertFalse(Oikos.LIGHTS.isEmpty());
        for (var light : Oikos.LIGHTS) {
            var original = light.getDefaultState();
            var draft = open(original);
            assertTrue(draft.controls().contains(PictureLightBlock.LIT), original::toString);
            draft.cycle(PictureLightBlock.LIT, 1);
            assertSame(original.cycle(PictureLightBlock.LIT), draft.state());
            assertSame(original, cells.get(POS));
            assertTrue(draft.apply());
            assertEquals(List.of(List.of(draft.state())), submissions);
            submissions.clear();
        }
    }

    @Test
    void deskLampHasOneEightWayHeadingAndReversingToStartSendsNothing() {
        var start = Oikos.LIGHTS.stream().map(PictureLightBlock::getDefaultState)
                .filter(s -> s.contains(PictureLightBlock.DIAGONAL)).findFirst().orElseThrow();
        var draft = open(start);
        assertTrue(draft.controls().contains(FACING));
        assertFalse(draft.controls().contains(PictureLightBlock.DIAGONAL));
        Set<String> headings = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            assertTrue(headings.add(draft.value(FACING)));
            draft.cycle(FACING, -1);
        }
        assertSame(start, draft.state());
        assertFalse(draft.changed());
        assertTrue(draft.apply());
        assertTrue(submissions.isEmpty());
        var diagonal = open(start.with(PictureLightBlock.DIAGONAL, true));
        diagonal.reset();
        assertSame(start, diagonal.state());
    }

    @Test
    void automaticSpiralSectionsHaveNoMenuAndForeignBlocksAreNotOwned() {
        assertFalse(Oikos.SPIRALS.isEmpty());
        for (var spiral : Oikos.SPIRALS.values()) {
            for (var state : spiral.getStateManager().getStates()) {
                assertTrue(OptionPolicy.controls(world, POS, state).isEmpty());
            }
        }
        assertFalse(Options.owns(Blocks.OAK_STAIRS.getDefaultState()));
    }
}
