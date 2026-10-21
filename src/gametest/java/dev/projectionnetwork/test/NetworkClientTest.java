package dev.projectionnetwork.test;

import dev.projectionnetwork.client.NetworkScreen;
import dev.projectionnetwork.storage.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.item.*;
import net.minecraft.client.input.*;
import com.mojang.blaze3d.platform.InputConstants;
import java.math.BigInteger;
import java.util.List;

public class NetworkClientTest implements FabricClientGameTest {
    private static void click(ClientGameTestContext context,int x,int y,int button){
        context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);context.waitTick();
        context.runOnClient(mc->{var s=mc.gui.screen();float z=Math.min(1f,Math.min((s.width-12f)/242f,(s.height-8f)/350f));
            double ox=(s.width-240*z)/2+28*z,oy=(s.height-350*z)/2;
            var e=new MouseButtonEvent(ox+x*z,oy+y*z,new MouseButtonInfo(button==0?1:3,0));boolean clicked=s.mouseClicked(e,false);s.mouseReleased(e);
            System.out.println("UI_CLICK "+x+","+y+" accepted="+clicked+" sort="+field(s,"savedSort")+" status="+field(s,"message"));
        });context.waitTicks(10);context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
    }
    private static Object field(Object target,String name){try{var f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static ItemStack first(ClientGameTestContext context){
        return context.computeOnClient(mc->{var rows=(List<?>)field(mc.gui.screen(),"rows");if(rows.isEmpty())throw new IllegalStateException("UI has no server rows");return (ItemStack)field(rows.getFirst(),"stack");});
    }
    @Override public void runTest(ClientGameTestContext context){
        try(var world=context.worldBuilder().create()){
            world.getConnection().waitForChunksDownload();
            world.getServer().runOnServer(server->{var player=world.getConnection().getServerPlayer();var repo=NetworkRepository.get(server);var n=repo.createOrBind(player.getUUID());
                try(var tx=n.inventory().begin()){
                    tx.add(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess()),BigInteger.valueOf(128));
                    tx.add(ItemKeys.of(new ItemStack(Items.DIAMOND),server.registryAccess()),BigInteger.TEN.pow(30));tx.commit();}
                repo.changed();player.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,32));player.inventoryMenu.broadcastChanges();
            });
            context.getInput().pressKey(InputConstants.KEY_N);context.waitForScreen(NetworkScreen.class);context.waitTicks(40);
            context.waitTicks(100);context.takeScreenshot("network-before-deposit");
            // Real scaled player-slot click, rather than calling the inventory service from the test.
            click(context,30,307,0);
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var stock=NetworkRepository.get(server).bound(p.getUUID()).inventory();
                if(!stock.count(ItemKeys.of(new ItemStack(Items.IRON_INGOT),server.registryAccess())).equals(BigInteger.valueOf(32)))throw new IllegalStateException("Slot click failed to deposit 32 iron");});
            click(context,-15,40,0);context.takeScreenshot("sort-debug");if(!first(context).is(Items.IRON_INGOT))throw new IllegalStateException("Quantity ascending did not show smallest first: "+first(context));
            click(context,-15,63,0);if(!first(context).is(Items.DIAMOND))throw new IllegalStateException("Quantity descending did not show huge count first");
            context.takeScreenshot("network-quantity-descending");
            click(context,-15,40,0);context.takeScreenshot("network-name-sorting");
            // Ordinary search remains separate from the sort controls.
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("oak_log"));
            context.waitTicks(25);if(!first(context).is(Items.OAK_LOG))throw new IllegalStateException("ID search failed");
            click(context,19,36,0);click(context,36,174,0);context.takeScreenshot("network-crafting-grid");
            click(context,176,228,0);
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var stock=NetworkRepository.get(server).bound(p.getUUID()).inventory();
                if(!stock.count(ItemKeys.of(new ItemStack(Items.OAK_PLANKS),server.registryAccess())).equals(BigInteger.valueOf(4)))throw new IllegalStateException("3x3 UI craft did not produce four planks");
                if(!stock.count(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess())).equals(BigInteger.valueOf(127)))throw new IllegalStateException("Craft debit incorrect");});
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue(""));context.waitTicks(20);
            click(context,-15,133,0);context.takeScreenshot("network-recipe-browser");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        }
    }
}

