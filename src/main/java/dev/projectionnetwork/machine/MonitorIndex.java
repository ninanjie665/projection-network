package dev.projectionnetwork.machine;

import com.mojang.serialization.Codec;
import dev.projectionnetwork.ProjectionNetwork;
import java.util.*;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Stored in the overworld so opening the read-only monitor never loads a remote chunk. */
public final class MonitorIndex {
    private static final AttachmentType<Map<String,List<GlobalPos>>> POSITIONS=AttachmentRegistry.createPersistent(
            ProjectionNetwork.id("placed_monitors"),Codec.unboundedMap(Codec.STRING,GlobalPos.CODEC.listOf()));
    public static void register(){
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity,world)->{
            if(entity instanceof MachineEntity machine)update(machine,true);
        });
    }
    public static void update(MachineEntity machine,boolean add){
        if(!machine.getBlockState().is(ProjectionNetwork.MONITOR)||machine.owner==null||!(machine.getLevel() instanceof ServerLevel world))return;
        var storage=world.getServer().overworld();
        var old=storage.getAttachedOrElse(POSITIONS,Map.of());
        String owner=machine.owner.toString();var pos=GlobalPos.of(world.dimension(),machine.getBlockPos());
        var positions=old.getOrDefault(owner,List.of());
        if(positions.contains(pos)==add)return;
        var updated=new ArrayList<>(positions);if(add)updated.add(pos);else updated.remove(pos);
        var map=new HashMap<>(old);if(updated.isEmpty())map.remove(owner);else map.put(owner,List.copyOf(updated));
        storage.setAttached(POSITIONS,Map.copyOf(map));
    }
    public static boolean has(ServerPlayer player){
        var server=player.level().getServer();
        for(var location:server.overworld().getAttachedOrElse(POSITIONS,Map.of()).getOrDefault(player.getUUID().toString(),List.of())){
            var world=server.getLevel(location.dimension());if(world==null)continue;
            if(!world.hasChunkAt(location.pos()))return true;
            if(world.getBlockEntity(location.pos()) instanceof MachineEntity m && m.getBlockState().is(ProjectionNetwork.MONITOR)&&player.getUUID().equals(m.owner))return true;
        }
        return false;
    }
}
