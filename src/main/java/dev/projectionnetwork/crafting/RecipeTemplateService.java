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
        var recipe=new CraftingService(level).recipes().stream().filter(r->r.id().equals(id)).findFirst()
                .orElseThrow(()->new IllegalArgumentException("仅支持服务器中可排列的3×3工作台配方"));
        var stock=network.inventory().snapshot();var used=new HashMap<String,BigInteger>();
        var decoded=new LinkedHashMap<String,ItemStack>();stock.keySet().forEach(k->decoded.put(k,ItemKeys.decode(k,level.registryAccess())));
        var result=new ArrayList<>(Collections.nCopies(9,""));
        for(int i=0;i<recipe.slots().size();i++){
            var optional=recipe.slots().get(i);if(optional.isEmpty())continue;var ingredient=optional.get();
            String selected=decoded.entrySet().stream().filter(e->ingredient.test(e.getValue())&&stock.get(e.getKey()).compareTo(used.getOrDefault(e.getKey(),BigInteger.ZERO))>0)
                    .map(Map.Entry::getKey).findFirst().orElseGet(()->ingredient.items().findFirst().map(h->ItemKeys.of(new ItemStack(h),level.registryAccess()))
                    .orElseThrow(()->new IllegalArgumentException("配方材料为空")));
            result.set(i/recipe.width()*3+i%recipe.width(),selected);used.merge(selected,BigInteger.ONE,BigInteger::add);
        }
        var input=CraftingInput.of(3,3,result.stream().map(k->k.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(k,level.registryAccess())).toList());
        if(!recipe.recipe().matches(input,level)||recipe.recipe().assemble(input).isEmpty())throw new IllegalArgumentException("当前材料不能组成此配方");
        return result;
    }
}
