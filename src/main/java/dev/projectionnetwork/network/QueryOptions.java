package dev.projectionnetwork.network;

import com.google.gson.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.math.BigInteger;

/** Client localization hints affect presentation only, never permissions or quantities. */
public record QueryOptions(String query,String mode,String sort,boolean descending,Set<Integer> names,Map<Integer,Integer> ranks) {
    public static QueryOptions read(JsonObject request) {
        String q=request.get("q").getAsString().strip().toLowerCase(Locale.ROOT);
        String mode=request.has("searchMode")?request.get("searchMode").getAsString():"all";
        String sort=request.has("sort")?request.get("sort").getAsString():"name";
        if(q.length()>100 || !Set.of("all","name","id").contains(mode) || !Set.of("name","count").contains(sort))
            throw new IllegalArgumentException("搜索或排序参数无效");
        var names=new HashSet<Integer>(); var ranks=new HashMap<Integer,Integer>();
        if(request.has("nameMatches")) {
            var list=request.getAsJsonArray("nameMatches"); if(list.size()>32768) throw new IllegalArgumentException("名称提示过大");
            for(var value:list) names.add(value.getAsInt());
        }
        if(request.has("nameOrder")) {
            var list=request.getAsJsonArray("nameOrder"); if(list.size()>32768) throw new IllegalArgumentException("排序提示过大");
            for(int i=0;i<list.size();i++) ranks.putIfAbsent(list.get(i).getAsInt(),i);
        }
        return new QueryOptions(q,mode,sort,request.has("descending")&&request.get("descending").getAsBoolean(),names,ranks);
    }
    public boolean matches(ItemStack stack,String recipeId) {
        if(query.isEmpty())return true;
        String id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean name=stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(query)||names.contains(BuiltInRegistries.ITEM.getId(stack.getItem()));
        boolean byId=(id+" "+recipeId).toLowerCase(Locale.ROOT).contains(query);
        return switch(mode) {case "name"->name;case "id"->byId;default->name||byId;};
    }
    public Comparator<JsonObject> comparator() {
        Comparator<JsonObject> primary=sort.equals("name")
            ?Comparator.<JsonObject>comparingInt(r->ranks.getOrDefault(r.get("order").getAsInt(),Integer.MAX_VALUE))
                .thenComparing(r->r.get("name").getAsString(),String.CASE_INSENSITIVE_ORDER)
            :Comparator.comparing(r->new BigInteger(r.get("count").getAsString()));
        var result=primary.thenComparing(r->r.get("key").getAsString());
        return descending?result.reversed():result;
    }
}
