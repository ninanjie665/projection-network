package dev.projectionnetwork.placement;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.storage.ItemKeys;
import dev.projectionnetwork.storage.NetworkRepository;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** A server-authoritative placement request. The client never reports stock or success. */
public final class PlacementProtocol {
    private PlacementProtocol() {}
    public record Request(String key, BlockPos clicked, BlockPos expected, Direction face, Vec3 hit) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ProjectionNetwork.id("place_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of(
                (b,p)->{b.writeUtf(p.key,24000);b.writeBlockPos(p.clicked);b.writeBlockPos(p.expected);b.writeEnum(p.face);b.writeDouble(p.hit.x);b.writeDouble(p.hit.y);b.writeDouble(p.hit.z);},
                b->new Request(b.readUtf(24000),b.readBlockPos(),b.readBlockPos(),b.readEnum(Direction.class),new Vec3(b.readDouble(),b.readDouble(),b.readDouble())));
        @Override public Type<?> type(){return TYPE;}
    }
    public record Shortage(String key) implements CustomPacketPayload {
        public static final Type<Shortage> TYPE = new Type<>(ProjectionNetwork.id("placement_shortage"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Shortage> CODEC = StreamCodec.of(
                (buf,p)->buf.writeUtf(p.key(),24000),buf->new Shortage(buf.readUtf(24000)));
        @Override public Type<?> type(){return TYPE;}
    }
    private static void reportShortage(ServerPlayer player,String key) {
        if(ServerPlayNetworking.canSend(player,Shortage.TYPE))ServerPlayNetworking.send(player,new Shortage(key));
    }
    public static void register(){
        PayloadTypeRegistry.clientboundPlay().register(Shortage.TYPE,Shortage.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->place(ctx.player(),request));
    }
    public static void place(ServerPlayer player,Request request){
        if(!player.isAlive()||player.isSpectator()||player.hasInfiniteMaterials())return;
        var level=player.level();
        var clicked=request.clicked();
        var hit=request.hit();
        if(!Double.isFinite(hit.x)||!Double.isFinite(hit.y)||!Double.isFinite(hit.z)
                ||hit.distanceToSqr(Vec3.atCenterOf(clicked))>3.0
                ||!player.isWithinBlockInteractionRange(clicked,0)
                ||!level.hasChunkAt(clicked)||!level.mayInteract(player,clicked))return;
        var repository=NetworkRepository.get(level.getServer());
        var network=repository.accessible(player.getUUID());
        if(network==null){reportShortage(player,request.key());return;}
        final ItemStack stored;
        try{
            stored=ItemKeys.decode(request.key(),player.registryAccess());
            if(!request.key().equals(ItemKeys.of(stored,player.registryAccess())))return;
        }catch(RuntimeException invalid){return;}
        if(!(stored.getItem() instanceof BlockItem))return;
        var hand=InteractionHand.MAIN_HAND;
        var original=player.getItemInHand(hand);
        var supplied=stored.copyWithCount(1);
        var debit=PlacementDebit.take(player,request.key());
        if(debit==null){reportShortage(player,request.key());return;}
        boolean success=false;
        try{
            player.setItemInHand(hand,supplied);
            var blockHit=new BlockHitResult(hit,request.face(),clicked,false);
            var target=new BlockPlaceContext(new UseOnContext(player,hand,blockHit)).getClickedPos();
            if(target.equals(request.expected()) && level.hasChunkAt(target) && level.getWorldBorder().isWithinBounds(target)&&level.mayInteract(player,target)
                    &&player.isWithinBlockInteractionRange(target,0)){
                var before=level.getBlockState(target);
                var result=player.gameMode.useItemOn(player,level,supplied,hand,blockHit);
                success=result.consumesAction() && supplied.isEmpty() && !level.getBlockState(target).equals(before);
            }
        }catch(RuntimeException failure){
            ProjectionNetwork.LOG.warn("Network placement failed",failure);
        }finally{
            player.setItemInHand(hand,original);
            if(success)debit.finish();else debit.refund();
        }
    }
}
