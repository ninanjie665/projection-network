package dev.projectionnetwork.crafting;

import dev.projectionnetwork.core.Ledger;
import dev.projectionnetwork.storage.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import java.math.BigInteger;
import java.util.*;

/** Uses live server recipes, including matches/assemble/remainders, inside one stock transaction. */
public final class CraftingService {
    public record RecipeView(String id, CraftingRecipe recipe, ItemStack output, int width, int height, List<Optional<Ingredient>> slots) {}
    public record Result(int crafts, int output, String message) {}
    private final ServerLevel level;
    private record Catalog(Collection<RecipeHolder<?>> source, List<RecipeView> entries) {}
    private static final Map<ServerLevel,Catalog> catalogs = new WeakHashMap<>();
    private final List<RecipeView> recipes;
    private final Map<String,ItemStack> decoded = new HashMap<>();
    private int nodes;
    private long deadline = System.nanoTime() + 100_000_000L;
    private String shortage = "没有可用配方";

    public CraftingService(ServerLevel level) {
        this.level = level;
        var source = level.getServer().getRecipeManager().getRecipes();
        synchronized (catalogs) {
            var catalog = catalogs.get(level);
            if (catalog == null || catalog.source() != source) {
                catalog = new Catalog(source, buildCatalog(level, source));
                catalogs.put(level, catalog);
            }
            recipes = catalog.entries();
        }
    }
    private static List<RecipeView> buildCatalog(ServerLevel level, Collection<RecipeHolder<?>> source) {
        var recipes = new ArrayList<RecipeView>();
        for (var holder : source) {
            if (!(holder.value() instanceof CraftingRecipe recipe)) continue;
            if (recipe.placementInfo().isImpossibleToPlace()) continue;
            List<Optional<Ingredient>> slots;
            int width, height;
            if (recipe instanceof ShapedRecipe shaped) {
                slots = shaped.getIngredients(); width = shaped.getWidth(); height = shaped.getHeight();
            } else {
                var ingredients = recipe.placementInfo().ingredients();
                if (ingredients.isEmpty() || ingredients.size() > 9) continue;
                width = Math.min(3, ingredients.size()); height = (ingredients.size() + width - 1) / width;
                slots = new ArrayList<>(); ingredients.forEach(i -> slots.add(Optional.of(i)));
                while (slots.size() < width * height) slots.add(Optional.empty());
            }
            if (width > 3 || height > 3) continue;
            var example = new ArrayList<ItemStack>();
            for (var slot : slots) example.add(slot.flatMap(i -> i.items().findFirst()).map(ItemStack::new).orElse(ItemStack.EMPTY));
            var input = CraftingInput.of(width, height, example);
            if (!recipe.matches(input, level)) continue;
            var output = recipe.assemble(input);
            if (!output.isEmpty()) recipes.add(new RecipeView(holder.id().identifier().toString(), recipe, output, width, height, slots));
        }
        recipes.sort(Comparator.comparing(RecipeView::id));
        return List.copyOf(recipes);
    }
    public List<RecipeView> recipes() { return recipes; }
    /** Start one planning budget for a multi-target operation. Repeated ensure calls share it. */
    public void beginBudget() { nodes = 0; deadline = System.nanoTime() + 100_000_000L; }
    private ItemStack prototype(String key) {
        return decoded.computeIfAbsent(key, k -> ItemKeys.decode(k,level.registryAccess()));
    }
    /** Fill a requested stock shortfall inside the caller's delivery transaction. */
    public void ensureAvailable(Ledger<String>.Transaction tx,String key,BigInteger wanted,String preferredRecipe) {
        ensure(tx,key,wanted,preferredRecipe);
    }
    private void ensure(Ledger<String>.Transaction tx,String key,BigInteger wanted,String preferredRecipe) {
        if(tx.count(key).compareTo(wanted)>=0)return;
        var target=ItemKeys.decode(key,level.registryAccess());
        var candidates=recipes.stream().filter(r->ItemStack.isSameItemSameComponents(r.output,target))
            .filter(r->preferredRecipe.isEmpty()||r.id.equals(preferredRecipe)).toList();
        if(candidates.isEmpty())throw new IllegalArgumentException("库存不足，且没有可自动合成此组件类型的工作台配方："+target.getHoverName().getString());
        int crafts=0;
        while(tx.count(key).compareTo(wanted)<0){
            if(++crafts>256)throw new IllegalArgumentException("本次缺口需要超过256次合成，请减少取出数量；未扣除材料");
            boolean made=false;
            for(var candidate:candidates){
                var before=tx.checkpoint();var count=tx.count(key);
                if(make(candidate,tx,new HashSet<>(),true,0)&&tx.count(key).compareTo(count)>0){made=true;break;}
                tx.rewind(before);
            }
            if(!made)throw new IllegalArgumentException("材料不足，无法补齐 "+target.getHoverName().getString()+"，缺少 "+wanted.subtract(tx.count(key))+" 件；材料："+shortage+"；未扣除材料");
        }
    }
    /** Exact manual grid handles component-dependent special recipes; output is still authoritative. */
    public void ensureGridAvailable(Ledger<String>.Transaction tx,List<String> keys,String outputKey,BigInteger wanted) {
        if(keys.size()!=9)throw new IllegalArgumentException("工作台需要9格");
        var grid=keys.stream().map(k->k.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(k,level.registryAccess()).copyWithCount(1)).toList();
        var input=CraftingInput.of(3,3,grid);
        var holder=level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level)
            .orElseThrow(()->new IllegalArgumentException("当前排列没有匹配配方"));
        var recipe=holder.value();int crafts=0;
        while(tx.count(outputKey).compareTo(wanted)<0){
            budget(0);if(++crafts>256)throw new IllegalArgumentException("本次缺口需要超过256次合成，请减少取出数量");
            var missing=new ArrayList<String>();
            for(String ingredient:keys)if(!ingredient.isEmpty()&&!tx.remove(ingredient,BigInteger.ONE))missing.add(ingredient);
            for(String ingredient:missing){
                ensure(tx,ingredient,BigInteger.ONE,"");
                if(!tx.remove(ingredient,BigInteger.ONE))throw new IllegalStateException("材料预留失败");
            }
            if(!recipe.matches(input,level))throw new IllegalArgumentException("工作台配方已改变");
            var result=recipe.assemble(input);
            if(result.isEmpty()||!ItemKeys.of(result,level.registryAccess()).equals(outputKey))throw new IllegalArgumentException("产物组件已变化");
            tx.add(outputKey,BigInteger.valueOf(result.getCount()));
            for(var remainder:recipe.getRemainingItems(input))if(!remainder.isEmpty())tx.add(ItemKeys.of(remainder,level.registryAccess()),BigInteger.valueOf(remainder.getCount()));
        }
    }
    public Result craft(NetworkRepository repository, NetworkRepository.Network network, String id, int count, boolean recursive, boolean preview) {
        return craftMany(repository,network,Map.of(id,count),recursive,preview);
    }
    public Result craftMany(NetworkRepository repository, NetworkRepository.Network network, Map<String,Integer> targets, boolean recursive, boolean preview) {
        if(targets.isEmpty() || targets.size()>32) throw new IllegalArgumentException("队列需要1–32个目标");
        int total=0;
        var jobs=new LinkedHashMap<RecipeView,Integer>();
        for(var entry:targets.entrySet()) {
            int count=entry.getValue();
            if(count<1 || count>256 || (total+=count)>256) throw new IllegalArgumentException("每批合成总次数须为1–256；大任务请分批执行");
            var recipe=recipes.stream().filter(r->r.id.equals(entry.getKey())).findFirst().orElseThrow(()->new IllegalArgumentException("配方不存在、已变化或需要特殊工作台输入"));
            jobs.put(recipe,count);
        }
        beginBudget();
        int completed = 0; int output = 0;
        try (var tx = network.inventory().begin()) {
            for(var job:jobs.entrySet()) for (int i = 0; i < job.getValue(); i++) {
                var recipe=job.getKey();
                if (!make(recipe, tx, new HashSet<>(), recursive, 0)) {
                    return new Result(completed, output, "材料不足/无法规划：" + shortage + "；可合成 " + completed + " 次；未扣除任何材料");
                }
                completed++; output += recipe.output.getCount();
            }
            if (!preview) { tx.commit(); repository.changed(); }
        }
        return new Result(completed, output, (preview ? "规划可行（尚未扣除）：" : "已提交：") + completed + " 次，产物 " + output + " 件");
    }
    void beginTemplatePlan(){beginBudget();}
    String reserveIngredient(Ledger<String>.Transaction tx,Ingredient ingredient){
        for(String key:tx.keys())if(ingredient.test(ItemKeys.decode(key,level.registryAccess()))&&tx.remove(key,BigInteger.ONE))return key;
        if(tx.keys().isEmpty())return "";
        for(boolean recursive:new boolean[]{false,true})for(var candidate:recipes){
            if(!ingredient.test(candidate.output()))continue;
            var before=tx.checkpoint();
            if(make(candidate,tx,new HashSet<>(),recursive,0)){
                for(String key:tx.keys())if(tx.count(key).compareTo(before.getOrDefault(key,BigInteger.ZERO))>0
                        &&ingredient.test(ItemKeys.decode(key,level.registryAccess()))&&tx.remove(key,BigInteger.ONE))return key;
            }
            tx.rewind(before);
        }
        return "";
    }
    private void budget(int depth) {
        if (++nodes > 10000 || depth > 32 || System.nanoTime() > deadline)
            throw new IllegalStateException("合成规划达到计算保护（深度32/10000节点/100ms），未提交；请减少批量或预先制作中间材料");
    }
    private boolean make(RecipeView recipe, Ledger<String>.Transaction tx, Set<String> active, boolean recursive, int depth) {
        budget(depth);
        if (!active.add(recipe.id)) { shortage = "循环依赖 " + recipe.id; return false; }
        var checkpoint = tx.checkpoint();
        try {
            if (fill(recipe, 0, new ArrayList<>(), tx, active, recursive, depth)) return true;
            tx.rewind(checkpoint); return false;
        } finally { active.remove(recipe.id); }
    }
    private boolean fill(RecipeView recipe, int slot, List<ItemStack> grid, Ledger<String>.Transaction tx, Set<String> active, boolean recursive, int depth) {
        budget(depth);
        if (slot == recipe.slots.size()) {
            var input = CraftingInput.of(recipe.width, recipe.height, grid);
            if (!recipe.recipe.matches(input, level)) { shortage = "实际材料不符合配方 " + recipe.id; return false; }
            var result = recipe.recipe.assemble(input);
            if (result.isEmpty()) return false;
            tx.add(ItemKeys.of(result, level.registryAccess()), BigInteger.valueOf(result.getCount()));
            for (var remainder : recipe.recipe.getRemainingItems(input)) {
                if (!remainder.isEmpty()) tx.add(ItemKeys.of(remainder, level.registryAccess()), BigInteger.valueOf(remainder.getCount()));
            }
            return true;
        }
        var optional = recipe.slots.get(slot);
        if (optional.isEmpty()) {
            grid.add(ItemStack.EMPTY); boolean ok = fill(recipe, slot + 1, grid, tx, active, recursive, depth); grid.removeLast(); return ok;
        }
        var ingredient = optional.get();
        var before = tx.checkpoint();
        for (String key : tx.keys()) {
            var stack = prototype(key);
            if (!ingredient.test(stack)) continue;
            tx.remove(key, BigInteger.ONE); grid.add(stack.copyWithCount(1));
            if (fill(recipe, slot + 1, grid, tx, active, recursive, depth)) { grid.removeLast(); return true; }
            grid.removeLast(); tx.rewind(before);
        }
        if (recursive) for (var candidate : recipes) {
            if (!ingredient.test(candidate.output) || active.contains(candidate.id)) continue;
            if (make(candidate, tx, active, true, depth + 1)) {
                // Select the actual produced component variant, not the catalog's example.
                for (String key : tx.keys()) {
                    var stack = prototype(key);
                    if (!ingredient.test(stack) || tx.count(key).compareTo(before.getOrDefault(key, BigInteger.ZERO)) <= 0) continue;
                    var produced = tx.checkpoint(); tx.remove(key, BigInteger.ONE); grid.add(stack.copyWithCount(1));
                    if (fill(recipe, slot + 1, grid, tx, active, true, depth)) { grid.removeLast(); return true; }
                    grid.removeLast(); tx.rewind(produced);
                }
            }
            tx.rewind(before);
        }
        shortage = ingredient.items().limit(5).map(h -> h.value().getDefaultInstance().getHoverName().getString()).reduce((a,b) -> a + "/" + b).orElse("未知材料");
        return false;
    }
}
