package dev.projectionnetwork.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class PlacementMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage){}
    @Override public String getRefMapperConfig(){return null;}
    @Override public boolean shouldApplyMixin(String targetClassName,String mixinClassName){
        if(mixinClassName.endsWith("LitematicaEasyPlaceMixin") || mixinClassName.endsWith("MaterialRowMixin"))return FabricLoader.getInstance().isModLoaded("litematica");
        if(mixinClassName.endsWith("LitematicaPrinterMixin") || mixinClassName.endsWith("PrinterSupplyMixin"))return FabricLoader.getInstance().isModLoaded("litematica_printer");
        return true;
    }
    @Override public void acceptTargets(Set<String> mine,Set<String> others){}
    @Override public List<String> getMixins(){return null;}
    @Override public void preApply(String targetClassName,ClassNode targetClass,String mixinClassName,IMixinInfo mixinInfo){}
    @Override public void postApply(String targetClassName,ClassNode targetClass,String mixinClassName,IMixinInfo mixinInfo){}
}
