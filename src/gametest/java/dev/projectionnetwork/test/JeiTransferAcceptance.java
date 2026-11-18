package dev.projectionnetwork.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.projectionnetwork.client.NetworkScreen;
import dev.projectionnetwork.storage.*;
import mezz.jei.api.constants.RecipeTypes;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.item.*;
import java.math.BigInteger;
import java.util.*;

/** Uses actual mouse input through JEI; reflection only locates test-only button coordinates. */
final class JeiTransferAcceptance {
    private static Object field(Object target,String name){try{var f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static Object call(Object target,String name){try{return target.getClass().getMethod(name).invoke(target);}catch(ReflectiveOperationException e){throw new AssertionError(e);}}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void ready(ClientGameTestContext c){c.waitTicks(12);c.waitFor(mc->mc.gui.screen() instanceof NetworkScreen s&&(Long)field(s,"pending")==0L);}
    private static void mouse(ClientGameTestContext c,double x,double y){
        var pixel=c.computeOnClient(mc->new double[]{x*mc.getWindow().getWidth()/mc.gui.screen().width,y*mc.getWindow().getHeight()/mc.gui.screen().height});
        c.getInput().setCursorPos(pixel[0],pixel[1]);c.waitTicks(2);c.getInput().pressMouse(1);c.waitTicks(4);
    }
    private static void terminalClick(ClientGameTestContext c,int x,int y){
        var point=c.computeOnClient(mc->{var s=mc.gui.screen();float z=(Float)field(s,"scale");return new double[]{(Float)field(s,"originX")+x*z,(Float)field(s,"originY")+y*z};});
        mouse(c,point[0],point[1]);ready(c);
    }
    private static void transfer(ClientGameTestContext c,String id){
        ready(c);c.runOnClient(mc->{var runtime=JeiTestPlugin.runtime;var manager=runtime.getRecipeManager();
            var recipe=manager.createRecipeLookup(RecipeTypes.CRAFTING).get().filter(r->r.id().identifier().toString().equals(id)).findFirst().orElseThrow();
            runtime.getRecipesGui().showRecipes(manager.getRecipeCategory(RecipeTypes.CRAFTING),List.of(recipe),List.of());
        });c.waitTicks(12);
        var point=c.computeOnClient(mc->{var layouts=field(field(mc.gui.screen(),"layouts"),"recipeLayoutsWithButtons");
            var layout=((List<?>)layouts).getFirst();var buttons=(List<?>)field(layout,"buttons");var button=buttons.getFirst();
            check((Boolean)call(button,"isVisible"),"JEI plus button is absent");
            return new double[]{(Integer)call(button,"getX")+(Integer)call(button,"getWidth")/2.0,(Integer)call(button,"getY")+(Integer)call(button,"getHeight")/2.0};
        });
        c.takeScreenshot("jei-recipe-plus");mouse(c,point[0],point[1]);c.waitForScreen(NetworkScreen.class);ready(c);
        c.runOnClient(mc->check(((ItemStack)field(mc.gui.screen(),"output")).isEmpty()==id.equals("minecraft:diamond_block"),"JEI transfer did not produce a template preview"));
    }
    static void run(ClientGameTestContext c){
        c.restoreDefaultGameOptions();
        try(var world=c.worldBuilder().create()){
            world.getConnection().waitForChunksDownload();
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var repo=NetworkRepository.get(server);var n=repo.createOrBind(p.getUUID());
                try(var tx=n.inventory().begin()){tx.add(ItemKeys.of(new ItemStack(Items.SPRUCE_PLANKS),server.registryAccess()),BigInteger.valueOf(8));tx.add(ItemKeys.of(new ItemStack(Items.EMERALD),server.registryAccess()),BigInteger.valueOf(6253));tx.commit();}repo.changed();
            });
            c.waitFor(mc->JeiTestPlugin.runtime!=null,1200);
            c.getInput().pressKey(InputConstants.KEY_N);c.waitForScreen(NetworkScreen.class);ready(c);
            c.waitTicks(100);
            c.runOnClient(mc->{var s=(NetworkScreen)mc.gui.screen();var b=s.panelBounds();check(Math.abs(b.getX()+b.getWidth()/2.0-s.width/2.0)<=1,"Panel offset with JEI loaded");
                check(JeiTestPlugin.runtime.getIngredientListOverlay().isListDisplayed(),"JEI sidebar hidden on terminal");});
            c.takeScreenshot("jei-terminal-centered");
            var hover=c.computeOnClient(mc->{var s=mc.gui.screen();var rows=(List<?>)field(s,"rows");int index=0;while(!((ItemStack)field(rows.get(index),"stack")).is(Items.EMERALD))index++;
                check(field(rows.get(index),"count").equals("6253"),"Exact stock count lost");
                try{var compact=NetworkScreen.class.getDeclaredMethod("compact",String.class);compact.setAccessible(true);check(compact.invoke(null,"6253").equals("6.2k"),"Compact count format incorrect");}catch(ReflectiveOperationException e){throw new AssertionError(e);}
                float z=(Float)field(s,"scale");return new double[]{((Float)field(s,"originX")+(16+index%9*18)*z)*mc.getWindow().getWidth()/s.width,((Float)field(s,"originY")+(35+index/9*18)*z)*mc.getWindow().getHeight()/s.height};});
            c.getInput().setCursorPos(hover[0],hover[1]);c.waitTicks(8);c.takeScreenshot("jei-exact-stock-tooltip");
            transfer(c,"minecraft:crafting_table");
            c.runOnClient(mc->{var keys=(String[])field(mc.gui.screen(),"gridKeys");for(int i:new int[]{0,1,3,4})check(ItemKeys.decode(keys[i],mc.level.registryAccess()).is(Items.SPRUCE_PLANKS),"JEI template did not choose stocked spruce");});
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var n=NetworkRepository.get(server).bound(p.getUUID());
                check(n.inventory().count(ItemKeys.of(new ItemStack(Items.SPRUCE_PLANKS),server.registryAccess())).equals(BigInteger.valueOf(8)),"Plus click consumed ingredients");
                check(p.containerMenu==p.inventoryMenu,"Presentation handle replaced real inventory menu");});
            c.takeScreenshot("jei-transferred-template");terminalClick(c,123,178);
            c.runOnClient(mc->check(mc.player.inventoryMenu.getCarried().is(Items.CRAFTING_TABLE)&&mc.player.inventoryMenu.getCarried().getCount()==1,"Result click failed to craft table"));
            terminalClick(c,14,287);
            transfer(c,"minecraft:diamond_block");terminalClick(c,123,178);
            c.runOnClient(mc->{check(mc.player.inventoryMenu.getCarried().isEmpty(),"Missing ingredients created output");check(field(mc.gui.screen(),"message").toString().contains("材料不足"),"Missing ingredient error absent");});
            transfer(c,"minecraft:crafting_table");
            c.runOnClient(mc->{mc.getWindow().setWindowed(1280,900);mc.options.guiScale().set(2);mc.resizeGui();});ready(c);
            c.runOnClient(mc->{var s=(NetworkScreen)mc.gui.screen();var b=s.panelBounds();check(Math.abs(b.getX()+b.getWidth()/2.0-s.width/2.0)<=1,"Large window panel offset");check(JeiTestPlugin.runtime.getIngredientListOverlay().isListDisplayed(),"Large window sidebar hidden");});
            c.takeScreenshot("jei-large-centered");
            terminalClick(c,123,178);
            c.getInput().pressKey(InputConstants.KEY_ESCAPE);c.waitTicks(12);c.runOnClient(mc->check(mc.gui.screen()==null,"Escape did not close terminal"));
            world.getServer().runOnServer(server->{var p=world.getConnection().getServerPlayer();var n=NetworkRepository.get(server).bound(p.getUUID());
                check(n.inventory().snapshot().equals(Map.of(ItemKeys.of(new ItemStack(Items.EMERALD),server.registryAccess()),BigInteger.valueOf(6253))),"Crafting debit/conservation incorrect");int tables=0;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.CRAFTING_TABLE))tables+=p.getInventory().getItem(i).getCount();
                check(tables==2&&p.inventoryMenu.getCarried().isEmpty(),"Closing terminal lost or duplicated result");});
        }
    }
}
