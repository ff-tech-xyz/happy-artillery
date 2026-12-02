package xyz.pyrehaven.happyartillery.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.pyrehaven.happyartillery.Controls;

import java.util.function.Predicate;

/** Wraps the inventory ammo test; see HeldProjectileMixin for why it is a wrap. */
@Mixin(Player.class)
abstract class PlayerProjectileMixin {
    @WrapOperation(
            method = "getProjectile",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/function/Predicate;test(Ljava/lang/Object;)Z"),
            require = 1)
    private boolean happyArtillery$excludeControlFromInventoryProjectiles(
            Predicate<ItemStack> vanillaSelection, Object candidate, Operation<Boolean> original) {
        return Controls.allowsProjectileSelection((ItemStack) candidate,
                stack -> original.call(vanillaSelection, stack));
    }
}
