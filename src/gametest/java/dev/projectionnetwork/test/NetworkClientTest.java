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
        click(context,x,y,button,false);
    }
    private static void click(ClientGameTestContext context,int x,int y,int button,boolean shift){
        context.waitFor(mc->{if(((Long)field(mc.gui.screen(),"pending"))!=0L)return false;var s=mc.gui.screen();float z=Math.min(1f,Math.min((s.width-12f)/242f,(s.height-8f)/350f));
            double ox=(s.width-240*z)/2+28*z,oy=(s.height-350*z)/2;
            var e=new MouseButtonEvent(ox+x*z,oy+y*z,new MouseButtonInfo(button==0?1:3,shift?1:0));s.mouseClicked(e,false);s.mouseReleased(e);return true;
        });context.waitTicks(10);context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
    }
    private static Object field(Object target,String name){try{var f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static ItemStack first(ClientGameTestContext context){
        return context.computeOnClient(mc->{var rows=(List<?>)field(mc.gui.screen(),"rows");if(rows.isEmpty())throw new IllegalStateException("UI has no server rows");return (ItemStack)field(rows.getFirst(),"stack");});
    }
    @Override public void runTest(ClientGameTestContext context){
        net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave savedWorld;
        final java.util.UUID[] networkId=new java.util.UUID[1];
        try(var world=context.worldBuilder().create()){
            savedWorld=world.getWorldSave();
            world.getConnection().waitForChunksDownload();
            world.getServer().runOnServer(server->{var player=world.getConnection().getServerPlayer();var repo=NetworkRepository.get(server);var n=repo.createOrBind(player.getUUID());
                try(var tx=n.inventory().begin()){
                    tx.add(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess()),BigInteger.valueOf(128));
                    tx.add(ItemKeys.of(new ItemStack(Items.DIAMOND),server.registryAccess()),BigInteger.TEN.pow(30));tx.commit();}
                networkId[0]=n.id();repo.changed();player.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,32));player.inventoryMenu.broadcastChanges();
            });
            context.getInput().pressKey(InputConstants.KEY_N);context.waitForScreen(NetworkScreen.class);context.waitTicks(40);
            context.runOnClient(mc->{int fields=0;for(var child:mc.gui.screen().children()){if(child instanceof net.minecraft.client.gui.components.EditBox)fields++;if(child instanceof net.minecraft.client.gui.components.Button button&&List.of("合成","预览","递归开","递归关","取","存","全","批","+","−").contains(button.getMessage().getString()))throw new IllegalStateException("Removed transfer button is still visible");}if(fields!=1)throw new IllegalStateException("Quantity box still present");});
            context.waitTicks(100);context.takeScreenshot("network-before-deposit");
            // Real scaled player-slot click, rather than calling the inventory service from the test.
            click(context,30,307,1);
            context.runOnClient(mc->{if(mc.player.inventoryMenu.getCarried().getCount()!=16||mc.player.getInventory().getItem(0).getCount()!=16)throw new IllegalStateException("Right split cursor not synchronized");});
            context.takeScreenshot("network-cursor-split");
            click(context,48,307,1);
            context.runOnClient(mc->{if(mc.player.getInventory().getItem(1).getCount()!=1||mc.player.inventoryMenu.getCarried().getCount()!=15)throw new IllegalStateException("Right place did not move one");});
            click(context,30,307,0);click(context,30,307,0,true);click(context,48,307,0,true);
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var stock=NetworkRepository.get(server).bound(p.getUUID()).inventory();
                if(!stock.count(ItemKeys.of(new ItemStack(Items.IRON_INGOT),server.registryAccess())).equals(BigInteger.valueOf(32)))throw new IllegalStateException("Slot click failed to deposit 32 iron");});
            click(context,-15,40,0);if(!first(context).is(Items.IRON_INGOT))throw new IllegalStateException("Quantity ascending did not show smallest first: "+first(context));
            click(context,-15,63,0);if(!first(context).is(Items.DIAMOND))throw new IllegalStateException("Quantity descending did not show huge count first");
            context.takeScreenshot("network-quantity-descending");
            click(context,-15,40,0);context.takeScreenshot("network-name-sorting");
            // Ordinary search remains separate from the sort controls.
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("oak_log"));
            context.waitTicks(25);if(!first(context).is(Items.OAK_LOG))throw new IllegalStateException("ID search failed");
            click(context,19,36,0);click(context,36,174,0);
            click(context,36,174,1);
            context.runOnClient(mc->{if(!((String[])field(mc.gui.screen(),"gridKeys"))[0].isEmpty())throw new IllegalStateException("Right click failed to clear template");});
            click(context,36,174,0);context.takeScreenshot("network-crafting-grid");
            // Return carried logs to network; the template consumes no physical items.
            click(context,19,36,0);click(context,130,197,1);
            context.runOnClient(mc->{if(!mc.player.inventoryMenu.getCarried().is(Items.OAK_PLANKS)||mc.player.inventoryMenu.getCarried().getCount()!=1)throw new IllegalStateException("Result did not reach real mouse cursor");});
            click(context,30,307,0);
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var stock=NetworkRepository.get(server).bound(p.getUUID()).inventory();
                if(!stock.count(ItemKeys.of(new ItemStack(Items.OAK_PLANKS),server.registryAccess())).equals(BigInteger.valueOf(3)))throw new IllegalStateException("Demand result click did not leave three surplus planks");
                if(!p.getInventory().getItem(0).is(Items.OAK_PLANKS)||p.getInventory().getItem(0).getCount()!=1)throw new IllegalStateException("Demand result click did not deliver one plank");
                if(!stock.count(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess())).equals(BigInteger.valueOf(127)))throw new IllegalStateException("Craft debit incorrect");});
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue(""));context.waitTicks(20);
            click(context,-15,133,0);context.takeScreenshot("network-recipe-browser");
            context.runOnClient(mc->{mc.getWindow().setWindowed(1280,900);mc.options.guiScale().set(2);mc.resizeGui();});
            context.waitTicks(30);context.takeScreenshot("network-large-window");
            click(context,-15,40,0);click(context,-15,63,0);
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            for(var dimension:List.of(net.minecraft.world.level.Level.NETHER,net.minecraft.world.level.Level.END)){
                world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    var target=server.getLevel(dimension);if(target==null)throw new IllegalStateException("Missing vanilla dimension");
                    p.teleportTo(target,0.5,120,0.5,java.util.Set.of(),0,0,true);
                });
                context.waitFor(mc->mc.level!=null&&mc.level.dimension().equals(dimension));world.getConnection().waitForChunksDownload();context.waitTicks(20);
                context.setScreen(NetworkScreen::new);context.waitTicks(20);context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
                context.runOnClient(mc->{if(!field(mc.gui.screen(),"network").equals(networkId[0].toString()))throw new IllegalStateException("Dimension UI opened a different network");
                    ((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("minecraft:oak_planks");});
                context.waitTicks(20);if(!first(context).is(Items.OAK_PLANKS))throw new IllegalStateException("Dimension UI cannot query original stock");
                click(context,19,36,1);
                world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var n=NetworkRepository.get(server).bound(p.getUUID());
                    int expected=dimension.equals(net.minecraft.world.level.Level.NETHER)?1:0;
                    if(!n.inventory().count(ItemKeys.of(new ItemStack(Items.OAK_PLANKS),server.registryAccess())).equals(BigInteger.valueOf(expected)))throw new IllegalStateException("Cross dimension UI withdrawal failed");});
                context.takeScreenshot(dimension.equals(net.minecraft.world.level.Level.NETHER)?"network-nether":"network-end");context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            }
        }
        try(var reopened=savedWorld.open()){
            reopened.getConnection().waitForChunksDownload();
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();var n=NetworkRepository.get(server).bound(p.getUUID());
                if(!n.id().equals(networkId[0]))throw new IllegalStateException("Normal world reopen changed network UUID");
                if(n.inventory().count(ItemKeys.of(new ItemStack(Items.OAK_PLANKS),server.registryAccess())).signum()!=0)throw new IllegalStateException("Normal reopen lost cross dimension changes");
                int planks=0;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.OAK_PLANKS))planks+=p.getInventory().getItem(i).getCount();
                if(planks!=4||!p.inventoryMenu.getCarried().isEmpty())throw new IllegalStateException("Closing GUI with held items lost or duplicated planks");
                if(!n.inventory().count(ItemKeys.of(new ItemStack(Items.DIAMOND),server.registryAccess())).equals(BigInteger.TEN.pow(30)))throw new IllegalStateException("Normal reopen lost huge stock");
            });
            context.setScreen(NetworkScreen::new);context.waitTicks(25);context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
            context.runOnClient(mc->{if(!field(mc.gui.screen(),"network").equals(networkId[0].toString()))throw new IllegalStateException("Reopened UI lost binding");});
            context.takeScreenshot("network-after-reopen");
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("crafting_table"));context.waitTicks(25);
            if(!first(context).is(Items.CRAFTING_TABLE))throw new IllegalStateException("Missing stock recipe target is absent from search");
            click(context,19,36,0,true);
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();boolean found=false;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.CRAFTING_TABLE))found=true;if(!found)throw new IllegalStateException("Zero stock take did not recursively deliver crafting table");});
            context.takeScreenshot("network-demand-crafted");
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("minecraft:oak_log"));context.waitTicks(25);
            click(context,19,36,0);
            context.runOnClient(mc->{if(mc.player.inventoryMenu.getCarried().getCount()!=64)throw new IllegalStateException("Expected carried log stack before disconnect");});
            // Leave the world with the terminal open and physical items on the cursor.
        }
        try(var reopened=savedWorld.open()){
            reopened.getConnection().waitForChunksDownload();
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();var n=NetworkRepository.get(server).bound(p.getUUID());
                String key=ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess());
                int logs=0;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.OAK_LOG))logs+=p.getInventory().getItem(i).getCount();
                if(!p.inventoryMenu.getCarried().isEmpty()||logs!=64||!n.inventory().count(key).equals(BigInteger.valueOf(62)))throw new IllegalStateException("Disconnect with cursor failed persistence conservation: inventory="+logs+" network="+n.inventory().count(key));
            });
        }
    }
}


