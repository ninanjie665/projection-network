package dev.projectionnetwork.mixin;

import dev.projectionnetwork.gear.NetworkGear;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ProjectileWeaponItem.class)
abstract class DrawMixin {
    @Inject(method="draw",at=@At("HEAD"),cancellable=true)
    private static void projectionNetwork$draw(ItemStack weapon,ItemStack ammo,LivingEntity shooter,CallbackInfoReturnable<List<ItemStack>> result){
        var network=NetworkGear.draw(weapon,ammo,shooter);if(network!=null)result.setReturnValue(network);
    }
}
