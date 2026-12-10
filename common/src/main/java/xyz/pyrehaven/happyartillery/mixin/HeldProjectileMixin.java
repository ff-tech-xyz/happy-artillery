package xyz.pyrehaven.happyartillery.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.pyrehaven.happyartillery.Controls;

import java.util.function.Predicate;

/**
 * Wraps (rather than redirects) the ammo test: a wrap reads the same on every MixinExtras
 * version that Fabric and NeoForge 26.1-26.4 ship, and stacks with other mods' wraps.
 */
@Mixin(ProjectileWeaponItem.class)
abstract class HeldProjectileMixin {
    @WrapOperation(
            method = "getHeldProjectile",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/function/Predicate;test(Ljava/lang/Object;)Z"),
            require = 2)
    private static boolean happyArtillery$excludeControlFromHeldProjectiles(
            Predicate<ItemStack> vanillaSelection, Object candidate, Operation<Boolean> original) {
        return Controls.allowsProjectileSelection((ItemStack) candidate,
                stack -> original.call(vanillaSelection, stack));
    }
}
