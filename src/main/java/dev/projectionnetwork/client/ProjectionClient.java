package dev.projectionnetwork.client;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.gear.GearProtocol;
import dev.projectionnetwork.gear.NetworkGear;
import dev.projectionnetwork.network.Protocol;
import dev.projectionnetwork.network.MachineProtocol;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;

public final class ProjectionClient implements ClientModInitializer {
    private static String totemCount="0";
    private static String watch="",received="",arrows="0";
    @Override public void onInitializeClient() {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("litematica")) MaterialListClient.initialize();
        var category=KeyMapping.Category.register(ProjectionNetwork.id("keys"));
        var monitor=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.projection_network.monitor",InputConstants.KEY_J,category));
        var key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.projection_network.open", InputConstants.KEY_N, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while(monitor.consumeClick())if(client.player!=null&&client.gui.screen()==null&&ClientPlayNetworking.canSend(GearProtocol.Request.TYPE))ClientPlayNetworking.send(new GearProtocol.Request("monitor","",0));
            while(key.consumeClick()){
                if(client.player!=null&&client.gui.screen()==null&&ClientPlayNetworking.canSend(GearProtocol.Request.TYPE))
                    ClientPlayNetworking.send(new GearProtocol.Request("terminal","",0));
            }
        });
        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack,ctx,flag,lines)->{
            if(stack.is(ProjectionNetwork.QUIVER)){
                var mc=net.minecraft.client.Minecraft.getInstance();String selected=NetworkGear.selection(stack);
                var arrow=net.minecraft.world.item.ItemStack.EMPTY;
                if(!selected.isEmpty()&&selected.length()<=24000&&mc.level!=null){
                    try{arrow=dev.projectionnetwork.storage.ItemKeys.decode(selected,mc.level.registryAccess());}
                    catch(RuntimeException invalid){selected="";}
                }else selected="";
                if(!selected.equals(watch)&&ClientPlayNetworking.canSend(GearProtocol.Watch.TYPE)){
                    watch=selected;ClientPlayNetworking.send(new GearProtocol.Watch(selected));
                }
                lines.add(net.minecraft.network.chat.Component.literal("当前箭种："+(arrow.isEmpty()?"无":arrow.getHoverName().getString())).withStyle(net.minecraft.ChatFormatting.GOLD));
                if(!arrow.isEmpty())lines.add(net.minecraft.network.chat.Component.literal("网络库存："+(selected.equals(received)?arrows:"…")).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            if(stack.is(ProjectionNetwork.NETWORK_TOTEM))lines.add(net.minecraft.network.chat.Component.literal("网络不死图腾："+totemCount).withStyle(net.minecraft.ChatFormatting.GRAY));
        });
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->{
            watch=received="";arrows="0";totemCount="0";NetworkGear.clientHasAmmo=false;
        });
        ClientPlayNetworking.registerGlobalReceiver(GearProtocol.State.TYPE,(packet,ctx)->{
            var data=com.google.gson.JsonParser.parseString(packet.json()).getAsJsonObject();var mc=ctx.client();
            switch(data.get("type").getAsString()){
                case "terminal" -> {if(mc.gui.screen()==null)mc.gui.setScreen(new NetworkScreen());}
                case "stock" -> {received=data.get("watch").getAsString();arrows=data.get("arrows").getAsString();totemCount=data.get("count").getAsString();NetworkGear.clientHasAmmo=data.get("ammo").getAsBoolean();}
                case "quiver" -> {
                    if(mc.gui.screen()==null&&mc.mouseHandler.isRightPressed())mc.gui.setScreen(new QuiverScreen(data));
                    else ClientPlayNetworking.send(new GearProtocol.Request("close",data.get("token").getAsString(),0));
                }
                case "quiver_page" -> {
                    if(mc.gui.screen() instanceof QuiverScreen q)q.refresh(data);
                    else ClientPlayNetworking.send(new GearProtocol.Request("close",data.get("token").getAsString(),0));
                }
                case "done" -> {if(mc.gui.screen() instanceof QuiverScreen)mc.gui.setScreen(null);}
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(Protocol.Response.TYPE, (payload, context) -> {
            if (context.client().gui.screen() instanceof NetworkScreen screen) screen.receive(payload.json());
        });
        ClientPlayNetworking.registerGlobalReceiver(MachineProtocol.State.TYPE, (payload, context) -> {
            var state=com.google.gson.JsonParser.parseString(payload.json()).getAsJsonObject();
            if(state.has("open")&&state.get("open").getAsBoolean())context.client().gui.setScreen(new MachineScreen(payload.json()));
            else if(context.client().gui.screen() instanceof MachineScreen screen)screen.receive(payload.json());
        });
    }
}
