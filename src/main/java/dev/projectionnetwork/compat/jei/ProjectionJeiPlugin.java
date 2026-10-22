package dev.projectionnetwork.compat.jei;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.client.*;
import mezz.jei.api.*;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.handlers.*;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.*;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.registration.*;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.*;
import java.util.*;

/** Loaded by JEI's optional entrypoint only. No JEI types occur in common/client entrypoints. */
@JeiPlugin
public final class ProjectionJeiPlugin implements IModPlugin {
    @Override public Identifier getPluginUid(){return ProjectionNetwork.id("jei");}
    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration){
        registration.addGuiScreenHandler(NetworkScreen.class,screen->new IGuiProperties(){
            public Class<? extends net.minecraft.client.gui.screens.Screen> screenClass(){return NetworkScreen.class;}
            public int guiLeft(){return screen.panelBounds().getX();}public int guiTop(){return screen.panelBounds().getY();}
            public int guiXSize(){return screen.panelBounds().getWidth();}public int guiYSize(){return screen.panelBounds().getHeight();}
            public int screenWidth(){return screen.width;}public int screenHeight(){return screen.height;}
        });
        registration.addGuiContainerHandler(NetworkScreen.class,new IGuiContainerHandler<NetworkScreen>(){
            @Override public List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(NetworkScreen screen){return List.of(screen.toolbarBounds());}
            @Override public Optional<? extends mezz.jei.api.runtime.IClickableIngredient<?>> getClickableIngredientUnderMouse(mezz.jei.api.gui.builder.IClickableIngredientFactory factory,NetworkScreen screen,double x,double y){
                var stack=screen.hoveredItem(x,y);return stack.isEmpty()?Optional.empty():factory.createBuilder(stack).buildWithArea((int)x,(int)y,1,1);
            }
        });
        ProjectionNetwork.LOG.info("JEI optional terminal integration registered automatically");
    }
    @Override public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration){
        var helper=registration.getTransferHelper();
        registration.addRecipeTransferHandler(new IRecipeTransferHandler<NetworkViewMenu,RecipeHolder<CraftingRecipe>>(){
            public Class<? extends NetworkViewMenu> getContainerClass(){return NetworkViewMenu.class;}
            public Optional<MenuType<NetworkViewMenu>> getMenuType(){return Optional.empty();}
            public IRecipeType<RecipeHolder<CraftingRecipe>> getRecipeType(){return RecipeTypes.CRAFTING;}
            public IRecipeTransferError transferRecipe(NetworkViewMenu menu,RecipeHolder<CraftingRecipe> recipe,IRecipeSlotsView slots,Player player,boolean max,boolean transfer){
                if(menu.screen==null||!menu.screen.canAcceptRecipe())return helper.createUserErrorWithTooltip(Component.literal("请等待当前网络操作完成"));
                var value=recipe.value();
                if(value.placementInfo().isImpossibleToPlace()||value.placementInfo().ingredients().size()>9||(value instanceof ShapedRecipe shaped&&(shaped.getWidth()>3||shaped.getHeight()>3)))
                    return helper.createUserErrorWithTooltip(Component.literal("此配方不能自动填入3×3模板"));
                if(transfer)menu.screen.acceptRecipe(recipe.id().identifier().toString());return null;
            }
            @Override public IRecipeTransferError transferRecipe(IRecipeTransferContext<RecipeHolder<CraftingRecipe>,NetworkViewMenu> context,boolean transfer){
                var error=transferRecipe(context.getContainer(),context.getRecipe(),context.getRecipeSlots(),context.getPlayer(),context.isMaxTransfer(),transfer);
                if(transfer&&error==null)context.completeRecipeTransfer(RecipeTransferResult.SUCCESS);return error;
            }
        },RecipeTypes.CRAFTING);
    }
}
