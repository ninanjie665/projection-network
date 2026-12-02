package dev.projectionnetwork.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.network.MaterialListProtocol;
import dev.projectionnetwork.storage.ItemKeys;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.materials.MaterialListEntry;
import fi.dy.masa.litematica.materials.MaterialListUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.item.ItemStack;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Optional bridge: network stock is added to Litematica's normal player-inventory availability. */
public final class MaterialListClient {
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final Map<Long, List<String>> PENDING = new HashMap<>();
    private static final Map<String, Counts> NETWORK_COUNTS = new HashMap<>();
    private record Counts(int stock, int craft, boolean limited) {}
    public static String describe(ItemStack stack, int need, int available) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return "";
        var row = NETWORK_COUNTS.get(ItemKeys.of(stack,level.registryAccess()));
        return row == null ? "" : "  网络现货 " + row.stock + " · 可合成 " + row.craft
                + (row.limited ? "（估算下限）" : " · 还缺 " + Math.max(0,need-available));
    }
    private static long lastRequestTick = Long.MIN_VALUE;

    private MaterialListClient() {}

    private static final Map<String,Long> shortages = new HashMap<>();
    public static boolean canAttempt(net.minecraft.client.player.LocalPlayer player,ItemStack stack) {
        if(shortages.isEmpty())return true;
        long now = player.level().getGameTime();
        shortages.values().removeIf(until -> now >= until || until-now > 40);
        return !shortages.containsKey(ItemKeys.of(stack,player.registryAccess()));
    }

    public static void initialize() {
        ClientPlayNetworking.registerGlobalReceiver(dev.projectionnetwork.placement.PlacementProtocol.Shortage.TYPE,
                (packet,context)->shortages.put(packet.key(),context.player().level().getGameTime()+40));
        ClientPlayNetworking.registerGlobalReceiver(MaterialListProtocol.Response.TYPE, (packet, context) -> {
            var data = JsonParser.parseString(packet.json()).getAsJsonObject();
            long sequence = data.get("seq").getAsLong();
            var keys = PENDING.remove(sequence);
            if (keys == null) return;
            if (!data.get("available").getAsBoolean()) {
                NETWORK_COUNTS.clear();
                applyToCurrentList(context.client());
                return;
            }
            var counts = data.getAsJsonArray("counts");
            if (counts.size() != keys.size()) return;
            for (int i = 0; i < keys.size(); i++) {
                var row = counts.get(i).getAsJsonArray();
                NETWORK_COUNTS.put(keys.get(i),new Counts(row.get(0).getAsInt(),row.get(1).getAsInt(),row.get(2).getAsBoolean()));
            }
            applyToCurrentList(context.client());
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.level == null || !ClientPlayNetworking.canSend(MaterialListProtocol.Request.TYPE)) return;
            long tick = client.level.getGameTime();
            if (lastRequestTick != Long.MIN_VALUE && tick >= lastRequestTick && tick - lastRequestTick < 40) return;
            var list = DataManager.getMaterialList();
            if (list == null) return;
            var keys = new ArrayList<String>();
            var values = new JsonArray();
            MaterialListUtils.updateAvailableCounts(list.getMaterialsAll(), client.player);
            try {
                for (MaterialListEntry entry : list.getMaterialsAll()) {
                    ItemStack stack = entry.getStack();
                    if (stack.isEmpty()) continue;
                    String key = ItemKeys.of(stack, client.level.registryAccess());
                    long need = list.getMultiplier()==1 ? entry.getCountMissing() : (long)entry.getCountTotal()*list.getMultiplier();
                    keys.add(key);
                    var row = new JsonArray(); row.add(key);
                    row.add((int)Math.clamp(need-entry.getCountAvailable(),0,Integer.MAX_VALUE));
                    values.add(row);
                }
            } catch (RuntimeException invalidMaterial) { return; }
            lastRequestTick = tick;
            if (keys.size() > 1024 || values.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 29_900) return;
            long sequence = SEQUENCE.incrementAndGet();
            var request = new JsonObject(); request.addProperty("seq", sequence);
            request.add("keys", values);
            PENDING.put(sequence, List.copyOf(keys));
            while (PENDING.size() > 4) PENDING.remove(PENDING.keySet().iterator().next());

            ClientPlayNetworking.send(new MaterialListProtocol.Request(request.toString()));
        });
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            shortages.clear(); PENDING.clear(); NETWORK_COUNTS.clear(); lastRequestTick = Long.MIN_VALUE;
        });
    }

    private static void applyToCurrentList(net.minecraft.client.Minecraft client) {
        if (client.player == null || client.level == null) return;
        var list = DataManager.getMaterialList();
        if (list == null) return;
        var entries = list.getMaterialsAll();
        MaterialListUtils.updateAvailableCounts(entries, client.player);
        for (MaterialListEntry entry : entries) {
            ItemStack stack = entry.getStack();
            if (stack.isEmpty()) continue;
            try {
                String key = ItemKeys.of(stack, client.level.registryAccess());
                var row = NETWORK_COUNTS.get(key);
                if (row == null) continue;
                long combined = (long) entry.getCountAvailable() + row.stock + row.craft;
                entry.setCountAvailable((int) Math.min(Integer.MAX_VALUE, combined));
            } catch (RuntimeException ignored) { }
        }
        list.recreateFilteredList();
    }
}
