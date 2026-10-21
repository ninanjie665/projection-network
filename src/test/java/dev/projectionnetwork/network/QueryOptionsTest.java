package dev.projectionnetwork.network;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.math.BigInteger;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class QueryOptionsTest {
    private static JsonObject row(String name,String count,int order){
        var r=new JsonObject();r.addProperty("name",name);r.addProperty("key",name);r.addProperty("count",count);r.addProperty("order",order);return r;
    }
    private static QueryOptions options(String sort,boolean descending){
        var r=new JsonObject();r.addProperty("q","");r.addProperty("sort",sort);r.addProperty("descending",descending);return QueryOptions.read(r);
    }
    @Test void quantityUsesArbitraryPrecisionInsteadOfLexicalOrder(){
        var rows=new ArrayList<>(List.of(row("a","100",0),row("b","9",1),row("c",BigInteger.TEN.pow(80).toString(),2)));
        rows.sort(options("count",false).comparator());assertEquals(List.of("9","100",BigInteger.TEN.pow(80).toString()),rows.stream().map(r->r.get("count").getAsString()).toList());
        rows.sort(options("count",true).comparator());assertEquals("c",rows.getFirst().get("key").getAsString());
    }
    @Test void nameAndDirectionAreIndependentOfSearch(){
        var rows=new ArrayList<>(List.of(row("Zinc","1",0),row("apple","99",1),row("Birch","9",2)));
        rows.sort(options("name",false).comparator());assertEquals(List.of("apple","Birch","Zinc"),rows.stream().map(r->r.get("name").getAsString()).toList());
        rows.sort(options("name",true).comparator());assertEquals("Zinc",rows.getFirst().get("name").getAsString());
        assertEquals("",options("count",true).query());
    }
    @Test void sortingPrecedesPageSlicing(){
        var rows=new ArrayList<JsonObject>();for(int i=0;i<130;i++)rows.add(row("item"+i,Integer.toString(i),i));Collections.reverse(rows);
        rows.sort(options("count",false).comparator());assertEquals("54",rows.subList(54,108).getFirst().get("count").getAsString());assertEquals("129",rows.getLast().get("count").getAsString());
    }
    @Test void localizedNameOrderAndStableTies(){
        var req=new JsonObject();req.addProperty("q","");req.addProperty("sort","name");var order=new JsonArray();order.add(2);order.add(0);req.add("nameOrder",order);
        var rows=new ArrayList<>(List.of(row("oak","1",0),row("birch-b","2",2),row("birch-a","4",2)));
        rows.sort(QueryOptions.read(req).comparator());assertEquals("birch-a",rows.getFirst().get("key").getAsString());assertEquals("oak",rows.getLast().get("key").getAsString());
    }
    @Test void invalidSortRejected(){assertThrows(IllegalArgumentException.class,()->options("registry-order",false));}
}
