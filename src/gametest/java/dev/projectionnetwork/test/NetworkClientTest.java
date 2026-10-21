package dev.projectionnetwork.test;

import dev.projectionnetwork.client.NetworkScreen;
import dev.projectionnetwork.storage.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.item.*;
import com.mojang.blaze3d.platform.InputConstants;
import java.math.BigInteger;

public class NetworkClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksDownload();
            world.getServer().runOnServer(server -> {
                var player=world.getConnection().getServerPlayer();
                var repo=NetworkRepository.get(server); var network=repo.createOrBind(player.getUUID());
                try(var tx=network.inventory().begin()) {
                    tx.add(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess()),BigInteger.valueOf(128));
                    tx.add(ItemKeys.of(new ItemStack(Items.DIAMOND),server.registryAccess()),BigInteger.TEN.pow(30)); tx.commit();
                }
                repo.changed(); player.getInventory().setItem(player.getInventory().getSelectedSlot(),new ItemStack(Items.IRON_INGOT,32));
            });
            context.getInput().pressKey(InputConstants.KEY_N);
            context.waitForScreen(NetworkScreen.class); context.waitTicks(20);
            context.takeScreenshot("network-inventory");
            context.clickScreenButton("存入主手"); context.waitTicks(20);
            world.getServer().runOnServer(server -> {
                var player=world.getConnection().getServerPlayer();
                var stock=NetworkRepository.get(server).bound(player.getUUID()).inventory();
                if(!stock.count(ItemKeys.of(new ItemStack(Items.IRON_INGOT),server.registryAccess())).equals(BigInteger.valueOf(32)))
                    throw new IllegalStateException("UI deposit did not reach server");
            });
            context.clickScreenButton("库存 → 配方"); context.waitTicks(20); context.takeScreenshot("network-recipes");
            context.clickScreenButton("配方 → 工作台"); context.waitTicks(20); context.takeScreenshot("network-workbench");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        }
    }
}
