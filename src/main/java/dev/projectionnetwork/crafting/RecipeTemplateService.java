package dev.projectionnetwork.crafting;

import dev.projectionnetwork.storage.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import java.math.BigInteger;
import java.util.*;

/** Read-only selection from server recipes and the entire network, never a client-supplied item. */
public final class RecipeTemplateService {
    public static List<String> select(ServerLevel level,NetworkRepository.Network network,String id){
        return plan(level,network,id).keys();
    }
    public record Plan(List<String> keys,int crafted,boolean incomplete){}
    public static Plan plan(ServerLevel level, NetworkRepository.Network network,String id){
        var service=new CraftingService(level);
        var recipe=service.recipes().stream().filter(r->r.id().equals(id)).findFirst()
                .orElseThrow(()->new IllegalArgumentException("仅支持服务器中可排列的3×3工作台配方"));
        var result=new ArrayList<>(Collections.nCopies(9,""));
        var needed=new TreeMap<Integer,net.minecraft.world.item.crafting.Ingredient>();
        for(int i=0;i<recipe.slots().size();i++){
            int cell=i/recipe.width()*3+i%recipe.width();
            recipe.slots().get(i).ifPresent(ingredient->needed.put(cell,ingredient));
        }
        int crafted=0;
        try(var tx=network.inventory().begin()){
            var stock=new LinkedHashMap<String,ItemStack>();
            tx.keys().stream().sorted().forEach(k->stock.put(k,ItemKeys.decode(k,level.registryAccess())));
            // Reserve direct ingredients before spending any of them on intermediates.
            for(var cell:needed.entrySet())for(var entry:stock.entrySet()){
                if(cell.getValue().test(entry.getValue())&&tx.remove(entry.getKey(),BigInteger.ONE)){
                    result.set(cell.getKey(),entry.getKey());break;
                }
            }
            service.beginTemplatePlan();
            for(var cell:needed.entrySet()){
                if(!result.get(cell.getKey()).isEmpty())continue;
                String key=service.reserveIngredient(tx,cell.getValue());
                if(!key.isEmpty()){result.set(cell.getKey(),key);crafted|=1<<cell.getKey();}
            }
        }
        boolean incomplete=needed.keySet().stream().anyMatch(i->result.get(i).isEmpty());
        if(!incomplete){
            var grid=result.stream().map(k->k.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(k,level.registryAccess())).toList();
            var input=CraftingInput.of(3,3,grid);
            if(!recipe.recipe().matches(input,level)||recipe.recipe().assemble(input).isEmpty())
                throw new IllegalArgumentException("当前组件组合不符合所选配方");
        }
        return new Plan(result,crafted,incomplete);
    }
}
