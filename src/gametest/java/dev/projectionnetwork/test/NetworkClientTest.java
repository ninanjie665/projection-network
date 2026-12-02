package dev.projectionnetwork.test;

import dev.projectionnetwork.client.NetworkScreen;
import dev.projectionnetwork.client.MachineScreen;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.machine.*;
import dev.projectionnetwork.network.MachineProtocol;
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
        context.waitFor(mc->{if(((Long)field(mc.gui.screen(),"pending"))!=0L)return false;var s=mc.gui.screen();float z=Math.min(1f,Math.min((s.width-12f)/240f,(s.height-8f)/304f));
            double ox=(s.width-184*z)/2,oy=(s.height-304*z)/2;
            var bounds=((NetworkScreen)s).panelBounds();if(Math.abs(bounds.getX()+bounds.getWidth()/2.0-s.width/2.0)>1)throw new IllegalStateException("Main panel is not centered");
            var e=new MouseButtonEvent(ox+x*z,oy+y*z,new MouseButtonInfo(button==0?1:3,shift?1:0));s.mouseClicked(e,false);s.mouseReleased(e);return true;
        });context.waitTicks(10);context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
    }
    private static Object field(Object target,String name){try{var f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void machineClick(ClientGameTestContext context,int x,int y){
        context.waitFor(mc->{if(((Long)field(mc.gui.screen(),"pending"))!=0L)return false;var s=mc.gui.screen();
            int height=246;
            float scale=Math.min(1f,Math.min((s.width-8f)/221,(s.height-8f)/height));
            var e=new MouseButtonEvent((s.width-221*scale)/2+x*scale,(s.height-height*scale)/2+y*scale,new MouseButtonInfo(1,0));
            s.mouseClicked(e,false);s.mouseReleased(e);return true;});context.waitTicks(8);context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
    }
    private static ItemStack first(ClientGameTestContext context){
        return context.computeOnClient(mc->{var rows=(List<?>)field(mc.gui.screen(),"rows");if(rows.isEmpty())throw new IllegalStateException("UI has no server rows");return (ItemStack)field(rows.getFirst(),"stack");});
    }
    @Override public void runTest(ClientGameTestContext context){
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("litematica")) ProjectionCompatTest.verify(context);
        net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave savedWorld;
        final java.util.UUID[] networkId=new java.util.UUID[1];
        final net.minecraft.core.BlockPos[] persistedMachine=new net.minecraft.core.BlockPos[1];
        try(var world=context.worldBuilder().create()){
            savedWorld=world.getWorldSave();
            world.getConnection().waitForChunksDownload();
            context.getInput().pressKey(InputConstants.KEY_N);context.waitTicks(15);
            context.runOnClient(mc->{if(mc.gui.screen()!=null)throw new AssertionError("Unbound player opened terminal");});
            world.getServer().runOnServer(server->{var player=world.getConnection().getServerPlayer();var repo=NetworkRepository.get(server);var n=repo.createOrBind(player.getUUID());
                try(var tx=n.inventory().begin()){
                    tx.add(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess()),BigInteger.valueOf(128));
                    tx.add(ItemKeys.of(new ItemStack(Items.DIAMOND),server.registryAccess()),BigInteger.TEN.pow(30));tx.commit();}
                networkId[0]=n.id();repo.changed();player.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,32));player.inventoryMenu.broadcastChanges();
            });
            context.getInput().pressKey(InputConstants.KEY_N);context.waitForScreen(NetworkScreen.class);context.waitTicks(40);
            context.runOnClient(mc->{int fields=0;for(var child:mc.gui.screen().children()){if(child instanceof net.minecraft.client.gui.components.EditBox)fields++;if(child instanceof net.minecraft.client.gui.components.Button button&&List.of("合成","预览","递归开","递归关","取","存","全","批","+","−").contains(button.getMessage().getString()))throw new IllegalStateException("Removed transfer button is still visible");}if(fields!=1)throw new IllegalStateException("Quantity box still present");});
            context.waitTicks(100);context.takeScreenshot("network-before-deposit");
            if(net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("itemscroller")){
                var pixel=context.computeOnClient(mc->{var s=mc.gui.screen();float z=(Float)field(s,"scale");
                    return new double[]{((Float)field(s,"originX")+14*z)*mc.getWindow().getWidth()/s.width,
                        ((Float)field(s,"originY")+287*z)*mc.getWindow().getHeight()/s.height};});
                context.getInput().setCursorPos(pixel[0],pixel[1]);context.waitTicks(3);
                for(int delta:new int[]{1,-1}){
                    context.getInput().scroll(delta);context.waitTicks(12);
                    context.runOnClient(mc->{int count=mc.player.getInventory().getItem(0).getCount();
                        if(count!=(delta==1?31:32))throw new IllegalStateException("Single-item wheel transfer failed: "+count);});
                }
            }
            // Real scaled player-slot click, rather than calling the inventory service from the test.
            click(context,14,287,1);
            context.runOnClient(mc->{if(mc.player.inventoryMenu.getCarried().getCount()!=16||mc.player.getInventory().getItem(0).getCount()!=16)throw new IllegalStateException("Right split cursor not synchronized");});
            context.takeScreenshot("network-cursor-split");
            click(context,32,287,1);
            context.runOnClient(mc->{if(mc.player.getInventory().getItem(1).getCount()!=1||mc.player.inventoryMenu.getCarried().getCount()!=15)throw new IllegalStateException("Right place did not move one");});
            click(context,14,287,0);
            var pixels=context.computeOnClient(mc->{var s=mc.gui.screen();float z=(Float)field(s,"scale");
                return new double[]{((Float)field(s,"originX")+14*z)*mc.getWindow().getWidth()/s.width,
                        ((Float)field(s,"originY")+287*z)*mc.getWindow().getHeight()/s.height,18*z*mc.getWindow().getWidth()/s.width};});
            var input=context.getInput();input.setCursorPos(pixels[0],pixels[1]);input.holdShift();input.holdMouse(1);context.waitTicks(2);
            input.setCursorPos(pixels[0]+pixels[2],pixels[1]);context.waitTicks(3);input.releaseMouse(1);input.releaseShift();context.waitTicks(12);
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var stock=NetworkRepository.get(server).bound(p.getUUID()).inventory();
                if(!FlowRates.rates(NetworkRepository.get(server).bound(p.getUUID()),FlowRates.now()).isEmpty())throw new AssertionError("Manual deposit counted as machine input");
                if(!stock.count(ItemKeys.of(new ItemStack(Items.IRON_INGOT),server.registryAccess())).equals(BigInteger.valueOf(32)))throw new IllegalStateException("Slot click failed to deposit 32 iron");});
            click(context,-15,40,0);if(!first(context).is(Items.IRON_INGOT))throw new IllegalStateException("Quantity ascending did not show smallest first: "+first(context));
            click(context,-15,63,0);if(!first(context).is(Items.DIAMOND))throw new IllegalStateException("Quantity descending did not show huge count first");
            context.takeScreenshot("network-quantity-descending");
            click(context,-15,40,0);context.takeScreenshot("network-name-sorting");
            // Ordinary search remains separate from the sort controls.
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("oak_log"));
            context.waitTicks(25);if(!first(context).is(Items.OAK_LOG))throw new IllegalStateException("ID search failed");
            click(context,19,36,0);click(context,16,161,0);
            click(context,16,161,1);
            context.runOnClient(mc->{if(!((String[])field(mc.gui.screen(),"gridKeys"))[0].isEmpty())throw new IllegalStateException("Right click failed to clear template");});
            click(context,16,161,0);context.takeScreenshot("network-crafting-grid");
            // Return carried logs to network; the template consumes no physical items.
            click(context,19,36,0);click(context,123,178,1);
            context.runOnClient(mc->{if(!mc.player.inventoryMenu.getCarried().is(Items.OAK_PLANKS)||mc.player.inventoryMenu.getCarried().getCount()!=1)throw new IllegalStateException("Result did not reach real mouse cursor");});
            click(context,14,287,0);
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
                context.runOnClient(mc->{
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
            if(first(context).isEmpty())throw new IllegalStateException("Reopened UI lost stock");
            context.takeScreenshot("network-after-reopen");
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("crafting_table"));context.waitTicks(25);
            if(!first(context).is(Items.CRAFTING_TABLE))throw new IllegalStateException("Missing stock recipe target is absent from search");
            click(context,19,36,0,true);
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();boolean found=false;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.CRAFTING_TABLE))found=true;if(!found)throw new IllegalStateException("Zero stock take did not recursively deliver crafting table");});
            context.takeScreenshot("network-demand-crafted");
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("minecraft:oak_log"));context.waitTicks(25);
            click(context,19,36,0);
            context.runOnClient(mc->{if(mc.player.inventoryMenu.getCarried().getCount()!=64)throw new IllegalStateException("Expected carried log stack before disconnect");});
            // Settle the real cursor before opening machine configuration.
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);context.waitTicks(10);
            for(boolean exporter:List.of(false,true)){
                reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();var pos=p.blockPosition().below();
                    p.level().setBlockAndUpdate(pos,(exporter?ProjectionNetwork.EXPORTER:ProjectionNetwork.ABSORBER).defaultBlockState());
                    var m=(MachineEntity)p.level().getBlockEntity(pos);m.owner=p.getUUID();m.network=networkId[0];
                    if(exporter)persistedMachine[0]=pos;
                    MachineProtocol.open(p,m);
                });
                context.waitForScreen(MachineScreen.class);context.waitTicks(10);
                machineClick(context,207,38);
                machineClick(context,exporter?25:167,38);
                if(exporter){machineClick(context,207,110);machineClick(context,23,225);}
                reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();var m=(MachineEntity)p.level().getBlockEntity(p.blockPosition().below());
                    if(m.enabled)throw new IllegalStateException("Machine GUI toggle did not reach server");
                    if(exporter){if(m.outputLimit!=63||m.filters[0]==null||m.getBlockState().getValue(MachineBlock.FACING)!=net.minecraft.core.Direction.SOUTH)throw new IllegalStateException("Exporter GUI direction/filter failed");}
                    else if(m.radius!=5)throw new IllegalStateException("Absorber GUI range failed");
                });
                context.takeScreenshot(exporter?"machine-exporter":"machine-absorber");
                context.getInput().pressKey(InputConstants.KEY_ESCAPE);context.waitTicks(10);
                // Reopen through block interaction and check persisted server settings in the UI.
                reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();var pos=p.blockPosition().below();
                    var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false);
                    p.level().getBlockState(pos).useWithoutItem(p.level(),p,hit);
                });
                context.waitForScreen(MachineScreen.class);context.waitTicks(10);
                context.runOnClient(mc->{var state=(com.google.gson.JsonObject)field(mc.gui.screen(),"state");if(state.get("enabled").getAsBoolean())throw new IllegalStateException("Reopened machine lost disabled state");});
                context.getInput().pressKey(InputConstants.KEY_ESCAPE);context.waitTicks(5);
            }
            reopened.getServer().runOnServer(server->{
                var p=reopened.getConnection().getServerPlayer();var pos=p.blockPosition().above(2);
                p.level().setBlockAndUpdate(pos,ProjectionNetwork.MONITOR.defaultBlockState());
                var m=(MachineEntity)p.level().getBlockEntity(pos);m.owner=p.getUUID();m.network=networkId[0];
                var network=NetworkRepository.get(server).bound(p.getUUID());
                FlowRates.record(network,FlowRates.now(),new ItemStack(Items.IRON_INGOT),2,true);
                FlowRates.record(network,FlowRates.now(),new ItemStack(Items.IRON_INGOT),1,false);
                FlowRates.record(network,FlowRates.now(),new ItemStack(Items.GOLD_INGOT),1000,true);
                FlowRates.record(network,FlowRates.now(),new ItemStack(Items.COPPER_INGOT),30,false);
                ProjectionNetwork.MONITOR.setPlacedBy(p.level(),pos,m.getBlockState(),p,new ItemStack(ProjectionNetwork.MONITOR));
            });
            context.getInput().pressKey(InputConstants.KEY_J);
            context.waitForScreen(MachineScreen.class);
            context.runOnClient(mc->{var r=(com.google.gson.JsonObject)field(mc.gui.screen(),"state");
                if(!r.get("monitor").getAsBoolean()||r.getAsJsonArray("rates").asList().stream().noneMatch(row->row.getAsJsonArray().get(1).getAsLong()==2&&row.getAsJsonArray().get(2).getAsLong()==1))throw new AssertionError("Monitor input row missing");
            });
            context.takeScreenshot("flow-monitor");context.getInput().pressKey(InputConstants.KEY_ESCAPE);context.waitTicks(5);
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();p.level().removeBlock(p.blockPosition().above(2),false);});
            context.getInput().pressKey(InputConstants.KEY_J);context.waitTicks(10);
            context.runOnClient(mc->{if(mc.gui.screen()!=null)throw new AssertionError("Removed monitor still granted remote access");});
            context.runOnClient(mc->{
                net.minecraft.world.item.CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(),true,mc.level.registryAccess());
                if(ProjectionNetwork.TAB.getDisplayItems().size()!=6||!ProjectionNetwork.TAB.contains(new ItemStack(ProjectionNetwork.CORE))||!ProjectionNetwork.TAB.contains(new ItemStack(ProjectionNetwork.ABSORBER))||!ProjectionNetwork.TAB.contains(new ItemStack(ProjectionNetwork.EXPORTER)))throw new IllegalStateException("Creative tab entries missing");
            });
            reopened.getServer().runOnServer(server->reopened.getConnection().getServerPlayer().setGameMode(net.minecraft.world.level.GameType.CREATIVE));context.waitTicks(10);
            context.runOnClient(mc->{
                var screen=new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(mc.player,mc.level.enabledFeatures(),true);mc.gui.setScreen(screen);
                if(!((net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen)screen).setSelectedTab(ProjectionNetwork.TAB))throw new IllegalStateException("Could not select creative tab");
            });context.waitTicks(20);
            context.runOnClient(mc->{var screen=(net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen)mc.gui.screen();if(screen.getSelectedTab()!=ProjectionNetwork.TAB)throw new IllegalStateException("Creative tab selection was lost");});
            context.takeScreenshot("creative-projection-network");context.getInput().pressKey(InputConstants.KEY_ESCAPE);context.waitTicks(5);
            reopened.getServer().runOnServer(server->{
                var p=reopened.getConnection().getServerPlayer();var repo=NetworkRepository.get(server);
                var stock=repo.bound(p.getUUID()).inventory();
                try(var tx=stock.begin()){
                    tx.add(ItemKeys.of(new ItemStack(Items.ARROW),p.registryAccess()),BigInteger.valueOf(384));
                    for(var potion : List.of(net.minecraft.world.item.alchemy.Potions.HEALING, net.minecraft.world.item.alchemy.Potions.POISON,
                            net.minecraft.world.item.alchemy.Potions.SWIFTNESS, net.minecraft.world.item.alchemy.Potions.SLOWNESS,
                            net.minecraft.world.item.alchemy.Potions.STRENGTH, net.minecraft.world.item.alchemy.Potions.REGENERATION,
                            net.minecraft.world.item.alchemy.Potions.WEAKNESS)) {
                        var arrow = net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.TIPPED_ARROW, potion);
                        tx.add(ItemKeys.of(arrow,p.registryAccess()),BigInteger.valueOf(32));
                    }
                    tx.add(ItemKeys.of(new ItemStack(Items.SPECTRAL_ARROW),p.registryAccess()),BigInteger.valueOf(17));
                    tx.add(ItemKeys.of(new ItemStack(Items.TOTEM_OF_UNDYING),p.registryAccess()),BigInteger.valueOf(6253));
                    tx.commit();
                }
                repo.changed();p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new ItemStack(ProjectionNetwork.QUIVER));
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                p.inventoryMenu.broadcastChanges();
            });
            context.waitTicks(8);
            context.runOnClient(mc->mc.player.setXRot(-30));
            context.getInput().holdMouse(3);
            context.waitFor(mc->mc.gui.screen()!=null&&mc.gui.screen().getClass().getSimpleName().equals("QuiverScreen"));
            context.waitTicks(8);
            var wheel=context.computeOnClient(mc->{
                var screen=mc.gui.screen();
                var state=(com.google.gson.JsonObject)field(screen,"state");
                if(state.get("pages").getAsInt()!=2)throw new AssertionError("Wheel page count");
                var rows=state.getAsJsonArray("rows");
                int index=0;
                while(!ItemKeys.decode(rows.get(index).getAsJsonObject().get("item").getAsString(),mc.level.registryAccess()).is(Items.SPECTRAL_ARROW))index++;
                double a=index*Math.PI/4;
                float scale=(Float)field(screen,"scale");
                return new double[]{(screen.width/2f+72*scale*Math.sin(a))*mc.getWindow().getWidth()/screen.width,
                        (screen.height/2f-72*scale*Math.cos(a))*mc.getWindow().getHeight()/screen.height};
            });
            context.getInput().scroll(-1);
            context.waitFor(mc->((com.google.gson.JsonObject)field(mc.gui.screen(),"state")).get("page").getAsInt()==1);
            context.getInput().scroll(1);
            context.waitFor(mc->((com.google.gson.JsonObject)field(mc.gui.screen(),"state")).get("page").getAsInt()==0);
            context.getInput().setCursorPos(wheel[0],wheel[1]);context.waitTicks(3);
            context.takeScreenshot("network-quiver");
            context.runOnClient(mc->{
                var lines=net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc,new ItemStack(ProjectionNetwork.NETWORK_TOTEM));
                if(lines.stream().noneMatch(line->line.getString().contains("6253")))throw new AssertionError("Exact network totem count missing");
            });
            context.getInput().releaseMouse(3);
            context.waitFor(mc->mc.gui.screen()==null);
            context.waitFor(mc->net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc,mc.player.getOffhandItem()).stream().anyMatch(line->line.getString().contains("网络库存：17")));
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();
                String key=dev.projectionnetwork.gear.NetworkGear.selected(p,p.getOffhandItem());
                if(!ItemKeys.decode(key,p.registryAccess()).is(Items.SPECTRAL_ARROW))throw new AssertionError("Quiver selection missing");
            });
            context.waitTicks(5);
            context.getInput().holdMouse(3);context.waitFor(mc->mc.gui.screen()!=null&&mc.gui.screen().getClass().getSimpleName().equals("QuiverScreen"));
            context.getInput().setCursorPos(context.computeOnClient(mc->mc.getWindow().getWidth()/2.0),context.computeOnClient(mc->mc.getWindow().getHeight()/2.0));
            context.waitTicks(2);context.getInput().releaseMouse(3);context.waitFor(mc->mc.gui.screen()==null);
            context.waitFor(mc->net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc,mc.player.getOffhandItem()).stream().anyMatch(line->line.getString().equals("当前箭种：无")));
            // Leave the world with the terminal open and physical items on the cursor.
            context.setScreen(NetworkScreen::new);context.waitTicks(20);
            context.runOnClient(mc->((net.minecraft.client.gui.components.EditBox)field(mc.gui.screen(),"search")).setValue("minecraft:oak_log"));context.waitTicks(25);
            int logsSlot=context.computeOnClient(mc->{for(int i=0;i<36;i++)if(mc.player.getInventory().getItem(i).is(Items.OAK_LOG)&&mc.player.getInventory().getItem(i).getCount()==64)return i;throw new IllegalStateException("Settled cursor logs missing");});
            click(context,8+logsSlot%9*18+6,logsSlot<9?287:222+(logsSlot/9-1)*18+6,0,true);
            click(context,19,36,0);
            context.runOnClient(mc->{if(mc.player.inventoryMenu.getCarried().getCount()!=64)throw new IllegalStateException("Disconnect cursor not restored");});
        }
        try(var reopened=savedWorld.open()){
            reopened.getConnection().waitForChunksDownload();
            reopened.getServer().runOnServer(server->{var p=reopened.getConnection().getServerPlayer();var n=NetworkRepository.get(server).bound(p.getUUID());
                String key=ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess());
                int logs=0;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.OAK_LOG))logs+=p.getInventory().getItem(i).getCount();
                if(!p.inventoryMenu.getCarried().isEmpty()||logs!=64||!n.inventory().count(key).equals(BigInteger.valueOf(62)))throw new IllegalStateException("Disconnect with cursor failed persistence conservation: inventory="+logs+" network="+n.inventory().count(key));
                var machine=(MachineEntity)p.level().getBlockEntity(persistedMachine[0]);
                if(machine==null||machine.enabled||machine.outputLimit!=63||machine.filters[0]==null||!machine.network.equals(networkId[0])||machine.getBlockState().getValue(MachineBlock.FACING)!=net.minecraft.core.Direction.SOUTH)throw new IllegalStateException("Machine settings did not survive full world save/reopen");
            });
        }
        // Reproduce the user's crash: a stale marker exists before integrated-server startup.
        try {
            var dir=savedWorld.getSaveDirectory().resolve("projection-network");
            var data=dir.resolve("networks.json");var marker=dir.resolve("session-active.json");
            byte[] original=java.nio.file.Files.readAllBytes(data);
            java.nio.file.Files.writeString(marker,"simulated interrupted session");
            try(var reopened=savedWorld.open()){
                reopened.getConnection().waitForChunksDownload();
                reopened.getServer().runOnServer(server->{
                    var repo=NetworkRepository.get(server);var p=reopened.getConnection().getServerPlayer();
                    if(repo.available())throw new IllegalStateException("Stale-marker world unexpectedly enabled network access");
                    repo.save();
                    // Core use must report the recovery status instead of throwing into the tick loop.
                    dev.projectionnetwork.ProjectionNetwork.CORE.use(p.level(),p,net.minecraft.world.InteractionHand.MAIN_HAND);
                });
                context.setScreen(NetworkScreen::new);context.waitTicks(25);
                context.waitFor(mc->((Long)field(mc.gui.screen(),"pending"))==0L);
                context.runOnClient(mc->{if(!field(mc.gui.screen(),"message").toString().contains("投影网络暂停"))throw new IllegalStateException("Paused network status not shown in terminal");});
                context.takeScreenshot("network-recovery-paused");context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            }
            if(!java.util.Arrays.equals(original,java.nio.file.Files.readAllBytes(data)))throw new IllegalStateException("Paused world startup/save rewrote network data");
            if(!java.nio.file.Files.readString(marker).equals("simulated interrupted session"))throw new IllegalStateException("Paused world close removed the unresolved marker");
        }catch(java.io.IOException e){throw new IllegalStateException("Recovery regression fixture failed",e);}
    }
}
