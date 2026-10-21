package dev.projectionnetwork.crafting;

import dev.projectionnetwork.storage.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import java.math.BigInteger;
import java.util.*;

/** Exact 3x3 inputs also support dynamic vanilla recipes (dyes, maps, fireworks, repair, etc.). */
public final class GridCraftingService {
    public static ItemStack previewOutput(ServerLevel level, List<String> keys) {
        if(keys.size()!=9) throw new IllegalArgumentException("工作台需要9个格子");
        var grid=new ArrayList<ItemStack>();
        for(var key:keys) grid.add(key.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(key,level.registryAccess()).copyWithCount(1));
        var input=CraftingInput.of(3,3,grid);
        return level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level)
            .map(holder->holder.value().assemble(input)).orElse(ItemStack.EMPTY);
    }
    public static String craft(ServerLevel level, NetworkRepository repository, NetworkRepository.Network network, List<String> keys, int times, boolean preview) {
        if (keys.size() != 9 || times < 1 || times > 256) throw new IllegalArgumentException("工作台需要9个格子；合成次数须为1–256");
        var grid = new ArrayList<ItemStack>();
        for (var key : keys) {
            if (key.isEmpty()) { grid.add(ItemStack.EMPTY); continue; }
            if (network.inventory().count(key).signum() == 0) throw new IllegalArgumentException("工作台所选物品已不在网络中");
            grid.add(ItemKeys.decode(key, level.registryAccess()).copyWithCount(1));
        }
        var input = CraftingInput.of(3,3,grid);
        var holder = level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow(() -> new IllegalArgumentException("当前工作台排列没有匹配的真实配方"));
        var recipe = holder.value();
        long outputCount = 0; String outputName = "";
        try (var tx = network.inventory().begin()) {
            for (int i = 0; i < times; i++) {
                for (var key : keys) if (!key.isEmpty() && !tx.remove(key, BigInteger.ONE))
                    return "材料不足：最多可合成 " + i + " 次；整批未提交";
                if (!recipe.matches(input, level)) throw new IllegalStateException("配方已变化，整批未提交");
                var output = recipe.assemble(input);
                if (output.isEmpty()) throw new IllegalStateException("配方没有产物，整批未提交");
                tx.add(ItemKeys.of(output, level.registryAccess()), BigInteger.valueOf(output.getCount()));
                for (var remainder : recipe.getRemainingItems(input)) if (!remainder.isEmpty())
                    tx.add(ItemKeys.of(remainder, level.registryAccess()), BigInteger.valueOf(remainder.getCount()));
                outputCount += output.getCount(); outputName = output.getHoverName().getString();
            }
            if (!preview) { tx.commit(); repository.changed(); }
        }
        return (preview ? "工作台预览（未扣除）" : "工作台已提交") + "：" + outputName + " × " + outputCount + "；配方 " + holder.id().identifier();
    }
}
