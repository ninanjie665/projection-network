package dev.projectionnetwork.mixin;

import dev.projectionnetwork.placement.PlacementProtocol;
import dev.projectionnetwork.storage.ItemKeys;
import fi.dy.masa.litematica.util.EntityUtils;
import fi.dy.masa.litematica.util.EasyPlaceUtils;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only loaded when Litematica is present; leaves its normal inventory path intact. */
@Mixin(value=EasyPlaceUtils.class,remap=false)
public abstract class LitematicaEasyPlaceMixin {
    @Unique private static BlockHitResult projection_network$click;
    @Unique private static BlockPos projection_network$expected;
    @Shadow private static BlockHitResult getClickPosition(BlockHitResult target,BlockState schematic,BlockState actual){throw new AssertionError();}

    @Redirect(method="handleEasyPlace",at=@At(value="INVOKE",target="Lfi/dy/masa/litematica/util/EasyPlaceUtils;getClickPosition(Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult projection_network$saveClick(BlockHitResult target,BlockState schematic,BlockState actual){
        projection_network$expected=target.getBlockPos();
        return projection_network$click=getClickPosition(target,schematic,actual);
    }
    @Redirect(method="handleEasyPlace",at=@At(value="INVOKE",target="Lfi/dy/masa/litematica/util/EntityUtils;getUsedHandForItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/InteractionHand;"))
    private static InteractionHand projection_network$useNetwork(Player player,ItemStack needed){
        var hand=EntityUtils.getUsedHandForItem(player,needed);
        if(hand!=null)return hand;
        var mc=Minecraft.getInstance();
        var click=projection_network$click;
        projection_network$click=null;
        if(mc.level==null||click==null
                ||!ClientPlayNetworking.canSend(PlacementProtocol.Request.TYPE))return null;
        try{
            var key=ItemKeys.of(needed,mc.level.registryAccess());
            ClientPlayNetworking.send(new PlacementProtocol.Request(key,click.getBlockPos(),projection_network$expected,click.getDirection(),click.getLocation()));
        }catch(RuntimeException ignored){}
        return null;
    }
}
