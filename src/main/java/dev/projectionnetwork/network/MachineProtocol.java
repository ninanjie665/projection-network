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
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC = StreamCodec.of((b,p)->b.writeUtf(p.json,32700),b->new State(b.readUtf(32700)));
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    private static final class Session {
        final UUID token = UUID.randomUUID();
        final MachineEntity machine;
        long sequence, lastTick, windowTick;
        int requests;
        Session(MachineEntity machine,long tick){this.machine=machine;lastTick=windowTick=tick;}
    }
    private static final Map<ServerPlayer,Session> SESSIONS = new WeakHashMap<>();
    public static void register(){
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE,State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(payload,context)->handle(context.player(),payload.json));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->SESSIONS.remove(handler.player));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server->SESSIONS.clear());
    }
    public static void open(ServerPlayer player,MachineEntity machine){
        validate(player,machine);
        var repo=NetworkRepository.get(player.level().getServer());
        if(machine.network==null&&repo.available()){
            try{machine.network=repo.bound(player.getUUID()).id();machine.setChanged();}catch(IllegalStateException ignored){}
        }
        var session=new Session(machine,player.level().getGameTime());SESSIONS.put(player,session);
        send(player,session,true,"");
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
                if(!exporter||value<0||value>=36)throw new IllegalArgumentException("背包槽位无效");
                var stack=player.getInventory().getItem(value);
                if(stack.isEmpty())throw new IllegalArgumentException("该背包格为空");
                machine.filter=ItemKeys.of(stack,player.registryAccess());
            }
            case "clear" -> {if(!exporter)throw new IllegalArgumentException("此机器无需过滤");machine.filter="";}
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
            configure(player,session.machine,action,request.get("value").getAsInt());
            send(player,session,false,action.equals("query")?"":"配置已保存");
        }catch(RuntimeException e){
            try{validate(player,session.machine);send(player,session,false,e.getMessage());}
            catch(RuntimeException invalid){SESSIONS.remove(player);var state=new JsonObject();state.addProperty("token",session.token.toString());state.addProperty("closed",true);state.addProperty("message",invalid.getMessage());ServerPlayNetworking.send(player,new State(state.toString()));}
        }
    }
    private static void send(ServerPlayer player,Session session,boolean open,String message){
        var m=session.machine;var state=new JsonObject();
        state.addProperty("open",open);state.addProperty("token",session.token.toString());state.addProperty("seq",session.sequence);
        state.addProperty("exporter",((MachineBlock)m.getBlockState().getBlock()).exporter);
        state.addProperty("enabled",m.enabled);state.addProperty("radius",m.radius);state.addProperty("limit",m.outputLimit);
        state.addProperty("direction",m.getBlockState().getValue(MachineBlock.FACING).ordinal());
        state.addProperty("filter",m.filter);state.addProperty("network",m.network==null?"未绑定":m.network.toString());
        var repo=NetworkRepository.get(player.level().getServer());
        state.addProperty("status",repo.available()?m.status:repo.unavailableReason());state.addProperty("message",message);
        ServerPlayNetworking.send(player,new State(state.toString()));
    }
}
