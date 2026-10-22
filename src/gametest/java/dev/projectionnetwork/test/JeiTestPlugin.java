package dev.projectionnetwork.test;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.Identifier;

public final class JeiTestPlugin implements IModPlugin {
    static volatile IJeiRuntime runtime;
    public Identifier getPluginUid(){return Identifier.fromNamespaceAndPath("projection_network_test","jei");}
    public void onRuntimeAvailable(IJeiRuntime value){runtime=value;}
    public void onRuntimeUnavailable(){runtime=null;}
}
