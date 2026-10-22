package dev.projectionnetwork.client;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.network.Protocol;
import dev.projectionnetwork.network.MachineProtocol;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;

public final class ProjectionClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        var key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.projection_network.open", InputConstants.KEY_N, KeyMapping.Category.register(ProjectionNetwork.id("keys"))));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.consumeClick()) if (client.player != null && client.gui.screen() == null) client.gui.setScreen(new NetworkScreen());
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
