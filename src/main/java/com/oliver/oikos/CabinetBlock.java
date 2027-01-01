package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/** Decorative cabinets store their entire appearance in the ordinary block state. */
public class CabinetBlock extends FurnitureBlock {
    public enum Part implements StringIdentifiable {
        SINGLE("single"), LOWER("lower"), UPPER("upper"),
        BASE("base"), EXTRA("extra"), MIDDLE("middle"), CROWN("crown");

        private final String name;

        Part(String name) {
            this.name = name;
        }

        @Override
        public String asString() {
            return name;
        }

        private boolean head() {
            return this == UPPER || this == CROWN;
        }

        private boolean hasAbove() {
            return this == LOWER || this == MIDDLE || this == BASE || this == EXTRA;
        }

        private boolean hasBelow() {
            return head() || this == EXTRA || this == MIDDLE;
        }
    }

    public static final EnumProperty<Part> PART = EnumProperty.of("part", Part.class);
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final IntProperty DISPLAY = IntProperty.of("display", 0, 9);
    public static final BooleanProperty INLAY = BooleanProperty.of("inlay");
    // Glassware is the fourth kitchen display but was added after the other nine.
    private static final int[] NEXT_IN_ROOM = {1, 2, 9, 4, 5, 3, 7, 8, 6, 0};
    private final String wood, style;

    static CabinetBlock create(Settings settings, String wood, String style) {
        return switch (style) {
            case "georgian", "gothic" -> new Inlaid(settings, wood, style);
            default -> new CabinetBlock(settings, wood, style);
        };
    }

    private CabinetBlock(Settings settings, String wood, String style) {
        super(settings.nonOpaque());
        this.wood = wood;
        this.style = style;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(PART, Part.SINGLE)
                .with(OPEN, false).with(DISPLAY, 0));
    }

    // Block calls appendProperties before the constructor can assign style.
    // Only carved doors need a second set of states for the optional veneer.
    private static final class Inlaid extends CabinetBlock {
        private Inlaid(Settings settings, String wood, String style) {
            super(settings, wood, style);
            setDefaultState(getDefaultState().with(INLAY, true));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(INLAY);
        }
    }

    public String wood() {
        return wood;
    }

    public String style() {
        return style;
    }

    public static boolean inlay(BlockState state) {
        return state.contains(INLAY) && state.get(INLAY);
    }

    // Keep the saved 1.0.6/7 encoding. An upper block's own display number
    // denotes the next arrangement in its room, even after the pair is edited.
    public static int displayId(BlockState state) {
        int id = state.get(DISPLAY);
        return state.get(PART).head() ? NEXT_IN_ROOM[id] : id;
    }

    private static int previousInRoom(int id) {
        for (int i = 0; i < NEXT_IN_ROOM.length; i++) {
            if (NEXT_IN_ROOM[i] == id) return i;
        }
        throw new IllegalArgumentException("Unknown cabinet display " + id);
    }

    // When the stack changes shape, keep the same objects in this cell.
    public static BlockState withPart(BlockState state, Part part) {
        if (state.get(PART) == part) return state;
        int id = displayId(state);
        return state.with(PART, part).with(DISPLAY, part.head() ? previousInRoom(id) : id);
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, OPEN, DISPLAY);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return rotate(state, mirror.getRotation(state.get(FACING)));
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return placement(context.getWorld(), context.getBlockPos(), context.getHorizontalPlayerFacing());
    }

    BlockState placement(BlockView world, BlockPos pos, Direction playerFacing) {
        BlockState below = world.getBlockState(pos.down()), above = world.getBlockState(pos.up());
        Direction front = below.isOf(this) ? below.get(FACING)
                : above.isOf(this) ? above.get(FACING) : playerFacing.getOpposite();
        var placed = join(getDefaultState().with(FACING, front), below, above);
        // Only a newly placed block takes a complementary display.
        return switch (placed.get(PART)) {
            case UPPER, CROWN -> copyFront(placed, below).with(DISPLAY, displayId(below));
            case LOWER, MIDDLE, BASE, EXTRA -> placed.with(DISPLAY, previousInRoom(displayId(above)));
            case SINGLE -> placed;
        };
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (side.getAxis() != Direction.Axis.Y) return state;
        return join(state, world.getBlockState(pos.down()), world.getBlockState(pos.up()));
    }

    // As with panelling, each neighbour tells us whether the run continues
    // beyond it. A change never needs a scan down to the bottom cupboard.
    static BlockState join(BlockState state, BlockState below, BlockState above) {
        boolean down = matches(state, below), up = matches(state, above);
        return select(state, above, down, up, down && below.get(PART).hasBelow(), up && above.get(PART).hasAbove());
    }

    static BlockState select(BlockState state, BlockState above, boolean down, boolean up,
                             boolean twoBelow, boolean twoAbove) {
        if (!up) return withPart(state, !down ? Part.SINGLE : twoBelow ? Part.CROWN : Part.UPPER);
        if (twoAbove) return withPart(state, down ? Part.EXTRA : Part.BASE);
        // Only the two highest blocks form a pair. The head sets the
        // shared front and each block keeps its own visible display.
        return copyFront(withPart(state, down ? Part.MIDDLE : Part.LOWER), above);
    }

    static BlockState copyFront(BlockState state, BlockState source) {
        var copy = state.with(FACING, source.get(FACING)).with(OPEN, source.get(OPEN));
        return state.contains(INLAY) ? copy.with(INLAY, source.get(INLAY)) : copy;
    }

    static boolean matches(BlockState state, BlockState other) {
        return other != null && other.isOf(state.getBlock()) && other.get(FACING) == state.get(FACING);
    }

    // A single door below the pair never forwards edits across the rail.
    @Nullable
    static BlockPos partner(BlockView world, BlockPos pos, BlockState state) {
        Part part = state.get(PART);
        Part mate = switch (part) {
            case LOWER -> Part.UPPER;
            case UPPER -> Part.LOWER;
            case MIDDLE -> Part.CROWN;
            case CROWN -> Part.MIDDLE;
            default -> null;
        };
        if (mate == null) return null;
        BlockPos other = part.head() ? pos.down() : pos.up();
        var neighbour = world.getBlockState(other);
        return matches(state, neighbour) && neighbour.get(PART) == mate ? other : null;
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        // Vanilla's debug stick writes with FORCE_STATE, skipping neighbour
        // updates. Only changes to the physical doors need a partner update.
        if (world.isClient || !oldState.isOf(this) || oldState.get(PART) != state.get(PART)
                || copyFront(oldState, state) == oldState) return;
        BlockPos other = partner(world, pos, oldState);
        if (other == null) return;
        BlockState previous = world.getBlockState(other);
        BlockState mirrored = copyFront(previous, state);
        if (mirrored != previous) {
            world.setBlockState(other, mirrored, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
    }

    @Nullable
    static BooleanProperty interaction(BlockState state, Direction face, boolean sneaking,
                                       ItemStack mainHand, ItemStack offHand) {
        // Minecraft tries the main hand first, even when the stick is in the offhand.
        if (PrimaryUse.reserved(mainHand) || PrimaryUse.reserved(offHand)) return null;
        if (sneaking) {
            return face.getAxis().isHorizontal() && state.contains(INLAY) && mainHand.isEmpty() && offHand.isEmpty()
                    ? INLAY : null;
        }
        return face == state.get(FACING) ? OPEN : null;
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        Hand hand = Hand.MAIN_HAND;
        var property = interaction(state, hit.getSide(), player.isSneaking(),
                player.getMainHandStack(), player.getOffHandStack());
        if (property == null) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        BlockPos other = partner(world, pos, state);
        if (player.isSpectator() || !player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos)
                || other != null && !world.canPlayerModifyAt(player, other)) return ActionResult.FAIL;

        var changed = state.cycle(property);
        if (!world.setBlockState(pos, changed, Block.NOTIFY_ALL)) return ActionResult.FAIL;
        if (property == OPEN) {
            world.playSound(null, pos, changed.get(OPEN) ? SoundEvents.BLOCK_BARREL_OPEN : SoundEvents.BLOCK_BARREL_CLOSE,
                    SoundCategory.BLOCKS, .5f, 1f);
        } else {
            player.sendMessage(Text.translatable(inlay(changed) ? "oikos.inlay.on" : "oikos.inlay.off"), true);
        }
        return ActionResult.CONSUME;
    }
}
