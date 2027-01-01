package com.oliver.oikos.mixin.cabinet;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.World;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.oliver.oikos.BathroomBlock;
import com.oliver.oikos.CabinetBlock;
import com.oliver.oikos.DebugStickProperties;
import com.oliver.oikos.Oikos;
import com.oliver.oikos.PictureLightBlock;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DebugStickItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import java.util.Collection;

/** Keep vanilla property selection, permissions, and forward/reverse cycling. */
@Mixin(DebugStickItem.class)
abstract class DebugStickItemMixin {
    private static final String USE = "use(Lnet/minecraft/entity/player/PlayerEntity;Lnet/minecraft/block/BlockState;"
            + "Lnet/minecraft/world/WorldAccess;Lnet/minecraft/util/math/BlockPos;ZLnet/minecraft/item/ItemStack;)Z";

    // Filter the stored result so ERYDON can still redirect the state manager calls.
    @ModifyVariable(method = USE, at = @At(value = "STORE", ordinal = 0), ordinal = 0)
    private Collection<Property<?>> oikos$controls(Collection<Property<?>> properties, PlayerEntity player,
                                                   BlockState state, WorldAccess world, BlockPos pos) {
        return DebugStickProperties.visible(properties, state, world, pos);
    }

    // A stick remembers a property per block ID, even across different stack
    // positions. Re-select instead of applying an edit to an unrelated field.
    @ModifyVariable(method = USE, at = @At(value = "STORE", ordinal = 0), ordinal = 0)
    private Property<?> oikos$remembered(Property<?> selected, @Local(ordinal = 0) Collection<Property<?>> controls,
                                         @Local(argsOnly = true) BlockState state,
                                         @Local(argsOnly = true) LocalBooleanRef update) {
        if (selected != null && !controls.contains(selected)
                && Oikos.MOD_ID.equals(Registries.BLOCK.getId(state.getBlock()).getNamespace())) {
            update.set(false);
            return null;
        }
        return selected;
    }

    // Keep vanilla cycling (including sneaking) and permissions. Intercept
    // its one write before the clicked cell can get out of step with the rest.
    @WrapOperation(method = USE, at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/WorldAccess;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"))
    private boolean oikos$cluster(WorldAccess access, BlockPos pos, BlockState next, int flags,
                                   Operation<Boolean> original, @Local(argsOnly = true) PlayerEntity player,
                                   @Local(argsOnly = true) BlockState state) {
        if (state.getBlock() instanceof PictureLightBlock light && light.fixture().deskLamp()
                && state.get(PictureLightBlock.FACING) != next.get(PictureLightBlock.FACING)) {
            return original.call(access, pos, DebugStickProperties.turnDeskLamp(state, player.shouldCancelInteraction()), flags);
        }
        // Never fall through to a forced write on one half of a stale or unverified fixture.
        if (state.getBlock() instanceof BathroomBlock && (!(player instanceof ServerPlayerEntity)
                || !(access instanceof World) || access.getBlockState(pos) != state)) return false;
        if (player instanceof ServerPlayerEntity server && access instanceof World world) {
            Boolean handled = DebugStickProperties.editCluster(server, world, pos, next);
            if (handled != null) return handled;
        }
        return original.call(access, pos, next, flags);
    }

    // Both the select and update messages include a property name and a value.
    // At this point the world contains the selected block's final state. Send
    // a nested translation so each player gets the name in their own language.
    @ModifyArgs(method = USE,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/text/Text;translatable("
                    + "Ljava/lang/String;[Ljava/lang/Object;)Lnet/minecraft/text/MutableText;"))
    private void oikos$displayName(Args args, PlayerEntity player, BlockState original, WorldAccess world,
                                   BlockPos pos, boolean update, ItemStack stack) {
        if (!Oikos.MOD_ID.equals(Registries.BLOCK.getId(original.getBlock()).getNamespace())) return;
        Object[] values = args.get(1);
        if (values.length != 2) return;
        var current = world.getBlockState(pos);
        if (!current.isOf(original.getBlock())) return;
        if (current.contains(PictureLightBlock.DIAGONAL) && PictureLightBlock.FACING.getName().equals(values[0])) {
            values[1] = DebugStickProperties.deskHeading(current);
        } else if (original.getBlock() instanceof CabinetBlock && CabinetBlock.DISPLAY.getName().equals(values[0])) {
            values[1] = Text.translatable("oikos.display." + CabinetBlock.displayId(current));
        } else if (update) {
            // A wide assembly flips instead of turning sideways. A refused edit
            // leaves the previous value in place. Report the actual server state.
            var property = current.getBlock().getStateManager().getProperty(values[0].toString());
            if (property != null) values[1] = oikos$value(current, property);
        }
    }

    private static <T extends Comparable<T>> String oikos$value(BlockState state, Property<T> property) {
        return property.name(state.get(property));
    }
}
