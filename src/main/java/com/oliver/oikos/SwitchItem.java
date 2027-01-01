package com.oliver.oikos;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.Item.TooltipContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public final class SwitchItem extends BlockItem {
    public SwitchItem(SwitchBlock block, Settings settings) {
        super(block, settings.maxCount(1));
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        if (player instanceof ServerPlayerEntity server) {
            int slot = hand == Hand.OFF_HAND ? 40 : SwitchRack.handSlot(server);
            SwitchNetwork.open(server, slot, null);
        }
        return TypedActionResult.success(player.getStackInHand(hand), world.isClient);
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        var player = context.getPlayer();
        var pos = context.getBlockPos();
        var state = context.getWorld().getBlockState(pos);
        var stack = context.getStack();
        if (stack.getCount() != 1 || stack.contains(net.minecraft.component.DataComponentTypes.BLOCK_STATE)) return ActionResult.FAIL;
        var data = SwitchData.read(stack);
        if (data != null) {
            // Sneaking with a configured switch bypasses Block.onUse.
            if (player != null && player.isSneaking() && state.getBlock() instanceof SwitchBlock) {
                return addToPlate(context, player, state, data);
            }
            var target = new net.minecraft.item.ItemPlacementContext(context).getBlockPos();
            if (!data.dimension().equals(context.getWorld().getRegistryKey().getValue())
                    || !SwitchNetwork.near(target, data.lights())) {
                if (context.getWorld().isClient && player != null)
                    player.sendMessage(Text.translatable("oikos.switch.mount_distance"), true);
                return ActionResult.FAIL;
            }
            return super.useOnBlock(context);
        }
        return player == null ? ActionResult.PASS : use(context.getWorld(), player, context.getHand()).getResult();
    }

    private ActionResult addToPlate(ItemUsageContext context, PlayerEntity player, BlockState state, SwitchData data) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        if (player.isSpectator() || !player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos))
            return ActionResult.FAIL;
        int key = state.get(SwitchBlock.COUNT);
        String reason = !state.isOf(getBlock()) ? "match_style" : key == SwitchLayout.MAX ? "plate_full"
                : !data.dimension().equals(world.getRegistryKey().getValue()) || !SwitchNetwork.near(pos, data.lights())
                ? "mount_distance" : null;
        if (reason != null) {
            if (world.isClient) player.sendMessage(Text.translatable("oikos.switch." + reason), true);
            return ActionResult.FAIL;
        }
        if (world.isClient) return ActionResult.SUCCESS;
        if (!(world.getBlockEntity(pos) instanceof SwitchBlockEntity plate)) return ActionResult.FAIL;
        var next = state.with(SwitchBlock.COUNT, key + 1);
        if (!world.setBlockState(pos, next, Block.NOTIFY_LISTENERS)) return ActionResult.FAIL;
        plate.setData(key, data);
        if (!player.isCreative()) context.getStack().decrement(1);
        world.playSound(null, pos, SoundEvents.BLOCK_METAL_PLACE, SoundCategory.BLOCKS, .65f, 1.1f);
        return ActionResult.CONSUME;
    }

    // Copy only the validated switch data. Ignore any attached generic BlockEntityTag.
    @Override
    protected boolean postPlacement(BlockPos pos, World world, @Nullable PlayerEntity player, ItemStack stack,
                                    BlockState state) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof SwitchBlockEntity plate) {
            plate.setData(SwitchData.read(stack));
            return true;
        }
        return false;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> lines, TooltipType type) {
        var data = SwitchData.read(stack);
        if (data == null) {
            lines.add(Text.translatable("oikos.switch.unpaired").formatted(Formatting.GRAY));
        } else {
            lines.add(getName().copy().formatted(Formatting.GRAY));
            lines.add(Text.translatable("oikos.switch.linked", data.lights().size()).formatted(Formatting.GOLD));
            lines.add(Text.translatable("oikos.switch.edit").formatted(Formatting.GRAY));
            lines.add(Text.translatable("oikos.switch.combine").formatted(Formatting.GRAY));
        }
    }
}
