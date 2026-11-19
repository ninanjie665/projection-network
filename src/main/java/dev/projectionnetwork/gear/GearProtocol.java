package dev.projectionnetwork.gear;

import com.google.gson.*;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.storage.*;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

public final class GearProtocol {
    public record Request(String action,String token,int value) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ProjectionNetwork.id("gear_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->{b.writeUtf(p.action,12);b.writeUtf(p.token,40);b.writeInt(p.value);},b->new Request(b.readUtf(12),b.readUtf(40),b.readInt()));
        public Type<?> type(){return TYPE;}
    }
    public record State(String json) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ProjectionNetwork.id("gear_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((b,p)->b.writeUtf(p.json,250000),b->new State(b.readUtf(250000)));
        public Type<?> type(){return TYPE;}
    }
    private record Choice(String type,String key,String count){}
    private record Menu(InteractionHand hand,ItemStack bag,List<Choice> choices,String token,int page){}
    private static final Map<ServerPlayer,Menu> menus=new WeakHashMap<>();
    private static final Map<ServerPlayer,String> lastStatus=new WeakHashMap<>();
    public record Watch(String key) implements CustomPacketPayload {
        public static final Type<Watch> TYPE=new Type<>(ProjectionNetwork.id("quiver_stock"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Watch> CODEC=StreamCodec.of((b,p)->b.writeUtf(p.key,24000),b->new Watch(b.readUtf(24000)));
        public Type<?> type(){return TYPE;}
    }
    private static final Map<ServerPlayer,String> watched=new WeakHashMap<>();
    private static final int PAGE=8;
    private static void send(ServerPlayer p,JsonObject data){ServerPlayNetworking.send(p,new State(data.toString()));}
    private static JsonObject state(String type){var data=new JsonObject();data.addProperty("type",type);return data;}
    public static void register(){
        PayloadTypeRegistry.serverboundPlay().register(Watch.TYPE,Watch.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Watch.TYPE,(request,ctx)->watched.put(ctx.player(),request.key));
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE,State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->handle(ctx.player(),request));
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(server.getTickCount()%5!=0)return;
            for(var p:server.getPlayerList().getPlayers()){
                if(!ServerPlayNetworking.canSend(p,State.TYPE))continue;
                var n=NetworkGear.network(p);var bag=NetworkGear.quiver(p);
                boolean ammo=n!=null&&!bag.isEmpty()&&n.inventory().count(NetworkGear.selected(p,bag)).signum()>0;
                String count=NetworkGear.totems(p,n).count().toString();
                String key=watched.getOrDefault(p,"");
                String arrows=n==null||key.isEmpty()?"0":n.inventory().count(key).toString();
                String status=count+"/"+ammo+"/"+arrows+"/"+key;
                if(status.equals(lastStatus.get(p)))continue;
                lastStatus.put(p,status);var data=state("stock");data.addProperty("count",count);data.addProperty("ammo",ammo);data.addProperty("watch",key);data.addProperty("arrows",arrows);send(p,data);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{menus.remove(handler.player);lastStatus.remove(handler.player);watched.remove(handler.player);});
    }
    private static boolean bound(ServerPlayer p){
        if(NetworkGear.network(p)!=null)return true;
        var repo=NetworkRepository.get(p.level().getServer());
        p.sendSystemMessage(Component.literal(repo.available()?"请先使用网络核心绑定仓库":repo.unavailableReason()));return false;
    }
    public static void openQuiver(ServerPlayer p,InteractionHand hand){
        if(!bound(p)||!p.isAlive()||p.isSpectator())return;
        var bag=p.getItemInHand(hand);if(!bag.is(ProjectionNetwork.QUIVER))return;
        var current=menus.get(p);
        if(current!=null&&current.bag==bag&&current.hand==hand)return;
        var choices=new ArrayList<Choice>();
        NetworkGear.network(p).inventory().snapshot().forEach((key,count)->{
            var arrow=ItemKeys.decode(key,p.registryAccess());
            if(arrow.is(net.minecraft.tags.ItemTags.ARROWS))
                choices.add(new Choice(arrow.typeHolder().getRegisteredName(),key,count.toString()));
        });
        choices.sort(Comparator.comparing(Choice::type).thenComparing(Choice::key));page(p,hand,bag,choices,0,true);
    }
    private static void page(ServerPlayer p,InteractionHand hand,ItemStack bag,List<Choice> choices,int requested,boolean opening){
        int pages=Math.max(1,(choices.size()+PAGE-1)/PAGE),index=Math.clamp(requested,0,pages-1);
        String token=UUID.randomUUID().toString();menus.put(p,new Menu(hand,bag,choices,token,index));
        var data=state(opening?"quiver":"quiver_page");data.addProperty("token",token);data.addProperty("page",index);data.addProperty("pages",pages);
        var rows=new JsonArray();String selected=NetworkGear.selected(p,bag);
        for(var c:choices.subList(index*PAGE,Math.min(choices.size(),(index+1)*PAGE))){
            var row=new JsonObject();row.addProperty("item",c.key);row.addProperty("count",c.count);row.addProperty("selected",c.key.equals(selected));rows.add(row);
        }
        data.add("rows",rows);send(p,data);
    }
    private static void handle(ServerPlayer p,Request r){
        if(r.action.equals("monitor")){dev.projectionnetwork.network.MachineProtocol.remote(p);return;}
        if(r.action.equals("terminal")){
            if(bound(p)&&p.isAlive()&&!p.isSpectator()&&p.containerMenu==p.inventoryMenu)send(p,state("terminal"));
            return;
        }
        var menu=menus.get(p);
        if(menu==null||!menu.token.equals(r.token))return;
        menus.remove(p);
        if(r.action.equals("close"))return;
        if(!p.isAlive()||p.isSpectator()||p.getItemInHand(menu.hand)!=menu.bag||!bound(p)){send(p,state("done"));return;}
        if(r.action.equals("page")){page(p,menu.hand,menu.bag,menu.choices,r.value,false);return;}
        if(r.action.equals("clear")){NetworkGear.select(menu.bag,"");p.inventoryMenu.broadcastChanges();}
        int index=menu.page*PAGE+r.value;
        if(r.action.equals("select")&&r.value>=0&&r.value<PAGE&&index<menu.choices.size()){
            NetworkGear.select(menu.bag,menu.choices.get(index).key);p.inventoryMenu.broadcastChanges();
        }
        send(p,state("done"));
    }
}
