package dev.projectionnetwork.network;

import com.google.gson.*;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.machine.*;
import dev.projectionnetwork.storage.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Configuration is scoped to the exact machine opened by this player on the server. */
public final class MachineProtocol {
    public record Request(String json) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ProjectionNetwork.id("machine_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of((b,p)->b.writeUtf(p.json,512),b->new Request(b.readUtf(512)));
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(String json) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ProjectionNetwork.id("machine_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC = StreamCodec.of((b,p)->b.writeUtf(p.json,100000),b->new State(b.readUtf(100000)));
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    private static final class Session {
        final UUID token = UUID.randomUUID();
        final MachineEntity machine;
        int page;
        long sequence, lastTick, windowTick;
        int requests;
        Session(MachineEntity machine,long tick){this.machine=machine;lastTick=windowTick=tick;}
    }
    private static final Map<ServerPlayer,Session> SESSIONS = new WeakHashMap<>();
    public static void register(){
        MonitorIndex.register();
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE,State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(payload,context)->handle(context.player(),payload.json));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->SESSIONS.remove(handler.player));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server->SESSIONS.clear());
    }
    public static void open(ServerPlayer player,MachineEntity machine){
        validate(player,machine);
        MonitorIndex.update(machine,true);
        var repo=NetworkRepository.get(player.level().getServer());
        if(machine.network==null&&repo.available()){
            try{machine.network=repo.bound(player.getUUID()).id();machine.setChanged();}catch(IllegalStateException ignored){}
        }
        var session=new Session(machine,player.level().getGameTime());SESSIONS.put(player,session);
        send(player,session,true,"");
    }
    public static void remote(ServerPlayer player){
        try{
            validateRemote(player);
            var session=new Session(null,player.level().getGameTime());
            SESSIONS.put(player,session);send(player,session,true,"");
        }catch(IllegalStateException e){player.sendSystemMessage(net.minecraft.network.chat.Component.literal(e.getMessage()));}
    }
    private static void validateRemote(ServerPlayer player){
        if(!player.isAlive()||player.isSpectator()||player.containerMenu!=player.inventoryMenu)throw new IllegalStateException("请先关闭容器");
        if(!MonitorIndex.has(player))throw new IllegalStateException("请先放置自己的流量监视器");
        NetworkRepository.get(player.level().getServer()).bound(player.getUUID());
    }
    private static void validateSession(ServerPlayer player,Session session){
        if(session.machine==null)validateRemote(player);else validate(player,session.machine);
    }
    public static void validate(ServerPlayer player,MachineEntity machine){
        var pos=machine.getBlockPos();
        if(!player.isAlive()||player.isSpectator()||!player.getUUID().equals(machine.owner))throw new IllegalStateException("只有存活且非旁观模式的放置者可以配置这台机器");
        if(machine.isRemoved()||machine.getLevel()!=player.level()||!player.level().hasChunkAt(pos)
                ||player.level().getBlockEntity(pos)!=machine||player.distanceToSqr(pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5)>64)
            throw new IllegalStateException("机器已移除或超出8格配置距离");
        if(player.containerMenu!=player.inventoryMenu)throw new IllegalStateException("请先关闭其他容器");
    }
    /** Only server-selected inventory stacks can become a filter; the client never supplies an item key. */
    public static void configure(ServerPlayer player,MachineEntity machine,String action,int value){
        validate(player,machine);
        boolean exporter=((MachineBlock)machine.getBlockState().getBlock()).exporter;
        switch(action){
            case "query" -> {}
            case "enabled" -> {if(value!=0&&value!=1)throw new IllegalArgumentException("开关值无效");machine.enabled=value==1;machine.status=machine.enabled?"等待下一轮运行":"已停用";}
            case "radius" -> {if(exporter||value<1||value>8)throw new IllegalArgumentException("吸收范围应为1至8格");machine.radius=value;}
            case "limit" -> {if(!exporter||value<1||value>64)throw new IllegalArgumentException("每轮数量应为1至64");machine.outputLimit=value;}
            case "direction" -> {
                if(!exporter||value<0||value>=6)throw new IllegalArgumentException("方向无效");
                player.level().setBlock(machine.getBlockPos(),machine.getBlockState().setValue(MachineBlock.FACING,net.minecraft.core.Direction.values()[value]),3);
            }
            case "filter" -> {
                if(value<0||value>=36)throw new IllegalArgumentException("背包槽位无效");
                var stack=player.getInventory().getItem(value);
                if(stack.isEmpty())throw new IllegalArgumentException("该背包格为空");
                String key=ItemKeys.of(stack,player.registryAccess());
                if(java.util.Arrays.asList(machine.filters).contains(key))return;
                int slot=java.util.Arrays.asList(machine.filters).indexOf(null);
                if(slot<0)throw new IllegalArgumentException("过滤槽已满");
                if(key.length()+java.util.Arrays.stream(machine.filters).filter(Objects::nonNull).mapToInt(String::length).sum()>12000)throw new IllegalArgumentException("过滤物品组件过大");
                machine.filters[slot]=key;
            }
            case "clear" -> java.util.Arrays.fill(machine.filters,null);
            case "remove" -> {if(value<0||value>=machine.filters.length)throw new IllegalArgumentException("过滤格无效");machine.filters[value]=null;}
            case "mode" -> {if(value!=0&&value!=1)throw new IllegalArgumentException("名单模式无效");machine.whitelist=value==1;}
            case "bind" -> machine.network=NetworkRepository.get(player.level().getServer()).bound(player.getUUID()).id();
            default -> throw new IllegalArgumentException("未知配置操作");
        }
        if(!action.equals("query"))machine.setChanged();
    }
    private static void handle(ServerPlayer player,String json){
        Session session=SESSIONS.get(player);
        if(session==null)return;
        try{
            var request=JsonParser.parseString(json).getAsJsonObject();
            if(!session.token.toString().equals(request.get("token").getAsString()))return;
            long sequence=request.get("seq").getAsLong(),tick=player.level().getGameTime();
            if(sequence<=session.sequence)throw new IllegalArgumentException("过期配置请求");
            session.sequence=sequence;
            if(tick-session.lastTick>1200)throw new IllegalStateException("配置会话已过期，请重新打开");
            if(tick-session.windowTick>=20){session.windowTick=tick;session.requests=0;}
            if(++session.requests>20)throw new IllegalArgumentException("配置操作过快");
            session.lastTick=tick;
            String action=request.get("action").getAsString();
            if(action.equals("close")){SESSIONS.remove(player);return;}
            if(session.machine==null||session.machine.getBlockState().is(ProjectionNetwork.MONITOR)){
                validateSession(player,session);
                if(action.equals("page")) session.page=Math.max(0,request.get("value").getAsInt());
                else if(!action.equals("query"))throw new IllegalArgumentException("监视器仅支持查看");
            }else configure(player,session.machine,action,request.get("value").getAsInt());
            send(player,session,false,action.equals("query")?"":"配置已保存");
        }catch(RuntimeException e){
            try{validateSession(player,session);send(player,session,false,e.getMessage());}
            catch(RuntimeException invalid){SESSIONS.remove(player);var state=new JsonObject();state.addProperty("token",session.token.toString());state.addProperty("closed",true);state.addProperty("message",invalid.getMessage());ServerPlayNetworking.send(player,new State(state.toString()));}
        }
    }
    private static void send(ServerPlayer player,Session session,boolean open,String message){
        var m=session.machine;var state=new JsonObject();
        state.addProperty("open",open);state.addProperty("token",session.token.toString());state.addProperty("seq",session.sequence);
        state.addProperty("exporter",m!=null&&((MachineBlock)m.getBlockState().getBlock()).exporter);
        var filters=new JsonArray();
        if(m!=null){
            state.addProperty("enabled",m.enabled);state.addProperty("radius",m.radius);state.addProperty("limit",m.outputLimit);
            state.addProperty("direction",m.getBlockState().getValue(MachineBlock.FACING).ordinal());
            for(String key:m.filters)filters.add(key==null?"":key);
            state.addProperty("whitelist",m.whitelist);
        }
        state.add("filters",filters);
        var repo=NetworkRepository.get(player.level().getServer());
        boolean monitor=m==null||m.getBlockState().is(ProjectionNetwork.MONITOR);
        state.addProperty("monitor",monitor);
        state.addProperty("bound",m==null||m.network!=null);
        state.addProperty("available",repo.available());
        if(monitor){
            var network=m==null?repo.accessible(player.getUUID()):repo.available()&&m.network!=null?repo.authorized(m.network,player.getUUID()):null;
            var rates=network!=null?FlowRates.rates(network,FlowRates.now()):Map.<Integer,long[]>of();
            int pages=Math.max(1,(rates.size()+8)/9);
            session.page=Math.min(session.page,pages-1);
            state.addProperty("page",session.page);state.addProperty("pages",pages);
            var rows=new JsonArray();
            rates.entrySet().stream().skip(session.page*9L).limit(9).forEach(e->{
                var row=new JsonArray();row.add(e.getKey());row.add(e.getValue()[0]);row.add(e.getValue()[1]);rows.add(row);
            });
            state.add("rates",rows);
        }
        state.addProperty("status",repo.available()?(m==null?"":m.status):repo.unavailableReason());state.addProperty("message",message);
        ServerPlayNetworking.send(player,new State(state.toString()));
    }
}
