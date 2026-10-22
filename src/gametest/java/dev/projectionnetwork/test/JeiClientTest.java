package dev.projectionnetwork.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

public final class JeiClientTest implements FabricClientGameTest {
    public void runTest(ClientGameTestContext context){
        if(FabricLoader.getInstance().isModLoaded("jei"))JeiTransferAcceptance.run(context);
    }
}
