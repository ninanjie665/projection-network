package dev.projectionnetwork.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.projectionnetwork.gear.NetworkGear;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class TotemMixin {
    @ModifyExpressionValue(method="checkTotemDeathProtection",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack projectionNetwork$totem(ItemStack held){return NetworkGear.protect((LivingEntity)(Object)this,held);}
}
