package dev.projectionnetwork.mixin;

import dev.projectionnetwork.client.MaterialListClient;
import fi.dy.masa.litematica.gui.widgets.WidgetMaterialListEntry;
import fi.dy.masa.litematica.materials.MaterialListBase;
import fi.dy.masa.litematica.materials.MaterialListEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=WidgetMaterialListEntry.class,remap=false)
public abstract class MaterialRowMixin {
    @Shadow @Final private MaterialListEntry entry;
    @Shadow @Final private MaterialListBase materialList;

    @Redirect(method="postRenderHovered",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;"))
    private Component projection_network$availability(ItemStack stack) {
        int need = materialList.getMultiplier()==1 ? entry.getCountMissing()
                : (int)Math.min(Integer.MAX_VALUE,(long)entry.getCountTotal()*materialList.getMultiplier());
        return stack.getHoverName().copy().append(MaterialListClient.describe(stack,need,entry.getCountAvailable()));
    }
}
