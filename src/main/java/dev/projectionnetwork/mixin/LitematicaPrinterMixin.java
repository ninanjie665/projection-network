package dev.projectionnetwork.mixin;

import dev.projectionnetwork.placement.PlacementProtocol;
import dev.projectionnetwork.storage.ItemKeys;
import me.aleksilassila.litematica.printer.actions.InteractAction;
import me.aleksilassila.litematica.printer.implementation.actions.InteractActionImpl;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=InteractActionImpl.class,remap=false)
public abstract class LitematicaPrinterMixin {
    @Inject(method="interact",at=@At("HEAD"),cancellable=true)
    private void projection_network$networkItem(Minecraft mc,LocalPlayer player,InteractionHand hand,BlockHitResult hit,CallbackInfo ci){
        var placement=((InteractAction)(Object)this).context;
        var required=placement.getItemInHand();
        if(required==null||!(required.getItem() instanceof net.minecraft.world.item.BlockItem)||mc.level==null)return;
        if(ItemStack.isSameItemSameComponents(required,player.getItemInHand(hand)))return;
        if(ClientPlayNetworking.canSend(PlacementProtocol.Request.TYPE)){
            try{
                var key=ItemKeys.of(required,mc.level.registryAccess());
                ClientPlayNetworking.send(new PlacementProtocol.Request(key,hit.getBlockPos(),placement.getClickedPos(),hit.getDirection(),hit.getLocation()));
            }catch(RuntimeException ignored){}
        }
        if(ClientPlayNetworking.canSend(PlacementProtocol.Request.TYPE) && required.getItem() instanceof net.minecraft.world.item.BlockItem) ci.cancel();
    }
}
