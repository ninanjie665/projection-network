package dev.projectionnetwork.test;

import dev.projectionnetwork.storage.*;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.materials.*;
import java.math.BigInteger;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;

final class ProjectionCompatTest {
    static void verify(ClientGameTestContext context) {
        try(var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksDownload();
            BlockPos[] position=new BlockPos[1];
            world.getServer().runOnServer(server->{
                var player=world.getConnection().getServerPlayer();
                player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                var network=NetworkRepository.get(server).createOrBind(player.getUUID());
                try(var tx=network.inventory().begin()) {
                    tx.add(ItemKeys.of(new ItemStack(Items.OAK_LOG),server.registryAccess()),BigInteger.ONE);
                    tx.commit();
                }
                var pos=player.blockPosition().east(2);
                position[0]=pos;
                player.level().setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
                player.level().setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
            });
            var row=new MaterialListEntry(new ItemStack(Items.OAK_PLANKS),6,6,0,0);
            context.runOnClient(mc->{
                var list=new MaterialListBase(){
                    public String getName(){return "test";}
                    public String getTitle(){return "test";}
                    public void reCreateMaterialList(){}
                };
                list.setMaterialListEntries(List.of(row));
                DataManager.setMaterialList(list);
                try {
                    Class.forName("fi.dy.masa.litematica.util.EasyPlaceUtils");
                    Class.forName("fi.dy.masa.litematica.gui.widgets.WidgetMaterialListEntry");
                } catch(ClassNotFoundException missing) {throw new AssertionError(missing);}
            });
            context.waitFor(mc->row.getCountAvailable()==4);
            if(net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("litematica_printer")) {
                context.runOnClient(mc->{
                    var hit=new BlockHitResult(Vec3.atBottomCenterOf(position[0].above()),Direction.UP,position[0],false);
                    var placement=new me.aleksilassila.litematica.printer.implementation.PrinterPlacementContext(mc.player,hit,new ItemStack(Items.OAK_PLANKS),-1);
                    new me.aleksilassila.litematica.printer.implementation.actions.InteractActionImpl(placement).send(mc,mc.player);
                });
                context.waitFor(mc->mc.level.getBlockState(position[0].above()).is(Blocks.OAK_PLANKS));
                world.getServer().runOnServer(server->{
                    var player=world.getConnection().getServerPlayer();
                    var network=NetworkRepository.get(server).bound(player.getUUID());
                    if(!network.inventory().count(ItemKeys.of(new ItemStack(Items.OAK_PLANKS),server.registryAccess())).equals(BigInteger.valueOf(3)))throw new AssertionError("Printer placement debit");
                });
            }
            context.runOnClient(mc->DataManager.setMaterialList(null));
        }
    }
}
