package dev.projectionnetwork.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.storage.NetworkRepository;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.WeakHashMap;

/** Small, read-only query used by the optional client-side Litematica integration. */
public final class MaterialListProtocol {
    private static final int MAX_KEYS = 1024;
    private static final int MAX_JSON = 30_000;
    private static final Map<ServerPlayer, Long> LAST_QUERY = new WeakHashMap<>();

    public record Request(String json) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ProjectionNetwork.id("material_list_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeUtf(packet.json, MAX_JSON), buf -> new Request(buf.readUtf(MAX_JSON)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Response(String json) implements CustomPacketPayload {
        public static final Type<Response> TYPE = new Type<>(ProjectionNetwork.id("material_list_response"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Response> CODEC = StreamCodec.of(
                (buf, packet) -> buf.writeUtf(packet.json, MAX_JSON), buf -> new Response(buf.readUtf(MAX_JSON)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private MaterialListProtocol() {}

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Response.TYPE, Response.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (packet, context) -> handle(context.player(), packet));
    }

    private static void handle(ServerPlayer player, Request packet) {
        try {
            if (packet.json().length() > MAX_JSON) return;
            var data = JsonParser.parseString(packet.json()).getAsJsonObject();
            long sequence = data.get("seq").getAsLong();
            long tick = player.level().getGameTime();
            Long previous = LAST_QUERY.get(player);
            if (sequence < 1 || previous != null && tick - previous < 20) return;
            LAST_QUERY.put(player, tick);
            var keys = data.getAsJsonArray("keys");
            if (keys.size() > MAX_KEYS) return;

            var reply = new JsonObject();
            reply.addProperty("seq", sequence);
            var counts = new JsonArray();
            var repository = NetworkRepository.get(player.level().getServer());
            if (repository.available()) {
                var network = repository.accessible(player.getUUID());
                if (network != null) {
                    reply.addProperty("available", true);
                    var demands = new java.util.LinkedHashMap<String,Integer>();
                    for (var value : keys) {
                        var row = value.getAsJsonArray();
                        String key = row.get(0).getAsString();
                        if (key.isEmpty() || key.length() > 24_000)
                            throw new IllegalArgumentException("Oversized material query");
                        demands.put(key, Math.max(0,row.get(1).getAsInt()));
                    }
                    var plan = dev.projectionnetwork.crafting.MaterialBudget.plan(player.level(),network,demands);
                    for (String key : demands.keySet()) {
                        var allocation = plan.get(key);
                        var row = new JsonArray();
                        row.add(network.inventory().count(key).min(java.math.BigInteger.valueOf(Integer.MAX_VALUE)).intValue());
                        row.add(allocation.craftable());
                        row.add(allocation.limited());
                        counts.add(row);
                    }
                }
            }
            if (!reply.has("available")) reply.addProperty("available", false);
            reply.add("counts", counts);
            ServerPlayNetworking.send(player, new Response(reply.toString()));
        } catch (RuntimeException ignored) {
            // Malformed or oversized optional queries must never interfere with normal play.
        }
    }
}
