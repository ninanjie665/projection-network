package dev.projectionnetwork.storage;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import java.util.TreeMap;

/** Exact serialized component patch, not merely item registry ID. Count is normalized to one. */
public final class ItemKeys {
    private ItemKeys() {}
    public static String of(ItemStack stack, HolderLookup.Provider registry) {
        if (stack.isEmpty()) throw new IllegalArgumentException("Cannot store an empty stack");
        var json = ItemStack.CODEC.encodeStart(registry.createSerializationContext(JsonOps.INSTANCE), stack.copyWithCount(1)).getOrThrow();
        String key = canonical(json).toString();
        if (key.length() > 24000) throw new IllegalArgumentException("物品组件超过单项通信支持范围（24000字符），未存入；请减少书页/容器内容等组件数据");
        if (!ItemStack.isSameItemSameComponents(stack, decode(key, registry)))
            throw new IllegalArgumentException("物品数据组件无法无损保存，已拒绝存入");
        return key;
    }
    public static ItemStack decode(String key, HolderLookup.Provider registry) {
        return ItemStack.CODEC.parse(registry.createSerializationContext(JsonOps.INSTANCE), JsonParser.parseString(key)).getOrThrow();
    }
    private static JsonElement canonical(JsonElement json) {
        if (json.isJsonObject()) {
            var sorted = new TreeMap<String, JsonElement>(); json.getAsJsonObject().entrySet().forEach(e -> sorted.put(e.getKey(), canonical(e.getValue())));
            var result = new JsonObject(); sorted.forEach(result::add); return result;
        }
        if (json.isJsonArray()) { var result = new JsonArray(); json.getAsJsonArray().forEach(v -> result.add(canonical(v))); return result; }
        return json;
    }
}
