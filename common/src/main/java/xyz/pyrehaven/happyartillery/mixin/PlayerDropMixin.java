package xyz.pyrehaven.happyartillery.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.pyrehaven.happyartillery.Controls;

/**
 * ServerPlayer.drop(ItemStack, boolean, ...) changed its last parameter in 26.3 (boolean to
 * Prediction). Both spellings are listed; exactly one exists in each supported version and
 * require = 1 still fails the game start if neither does.
 */
@Mixin(ServerPlayer.class)
abstract class PlayerDropMixin {
    @Inject(
            method = {
                    "drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)"
                            + "Lnet/minecraft/world/entity/item/ItemEntity;",
                    "drop(Lnet/minecraft/world/item/ItemStack;ZZ)"
                            + "Lnet/minecraft/world/entity/item/ItemEntity;"},
            at = @At("RETURN"),
            require = 1)
    private void happyArtillery$consumeMarkedDrop(CallbackInfoReturnable<ItemEntity> callback) {
        Controls.consumeDroppedControl(callback.getReturnValue());
    }
}
