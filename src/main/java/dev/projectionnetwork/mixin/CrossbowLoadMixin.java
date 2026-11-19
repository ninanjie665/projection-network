package dev.projectionnetwork.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.projectionnetwork.gear.NetworkGear;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CrossbowItem.class)
abstract class CrossbowLoadMixin {
    @WrapOperation(method="tryLoadProjectiles",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getProjectile(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack projectionNetwork$arrow(LivingEntity player,ItemStack weapon,Operation<ItemStack> original){
        return NetworkGear.projectile(player,weapon,original.call(player,weapon));
    }
}
