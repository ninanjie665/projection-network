package dev.projectionnetwork.mixin;

import dev.projectionnetwork.placement.PlacementProtocol;
import me.aleksilassila.litematica.printer.guides.Guide;
import me.aleksilassila.litematica.printer.guides.placement.PlacementGuide;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=Guide.class,remap=false)
public abstract class PrinterSupplyMixin {
    @Inject(method="getSlotWithItem",at=@At("RETURN"),cancellable=true)
    private void projection_network$networkSlot(LocalPlayer player, ItemStack required, CallbackInfoReturnable<Integer> result) {
        if (result.getReturnValueI()==-1 && (Object)this instanceof PlacementGuide
                && required.getItem() instanceof BlockItem && dev.projectionnetwork.client.MaterialListClient.canAttempt(player,required)
                && ClientPlayNetworking.canSend(PlacementProtocol.Request.TYPE)) {
            result.setReturnValue(player.getInventory().getSelectedSlot());
        }
    }
}
