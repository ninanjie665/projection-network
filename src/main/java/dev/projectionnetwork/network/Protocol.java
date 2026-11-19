package dev.projectionnetwork.network;

import com.google.gson.*;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.crafting.CraftingService;
import dev.projectionnetwork.crafting.GridCraftingService;
import dev.projectionnetwork.storage.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import java.math.BigInteger;
import java.util.*;

public final class Protocol {
    public static final int PAGE_SIZE = 54;
    public record Close() implements CustomPacketPayload {
        public static final Type<Close> TYPE = new Type<>(ProjectionNetwork.id("close"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Close> CODEC=StreamCodec.unit(new Close());
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Request(String json) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ProjectionNetwork.id("request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf,p) -> buf.writeUtf(p.json, 32700), buf -> new Request(buf.readUtf(32700)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Response(String json) implements CustomPacketPayload {
        public static final Type<Response> TYPE = new Type<>(ProjectionNetwork.id("response"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Response> CODEC = StreamCodec.of((buf,p) -> buf.writeUtf(p.json, 250000), buf -> new Response(buf.readUtf(250000)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    private record Session(long sequence, long tick, int requests) {}
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();
    private record QueryCache(UUID network,long revision,QueryOptions options,boolean recipes,Object recipeManager,List<JsonObject> rows,BigInteger total) {}
    private static final Map<ServerPlayer,QueryCache> QUERIES = new WeakHashMap<>();
    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Close.TYPE, Close.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Close.TYPE,(payload,context)->{
            var player=context.player();
            // Close is independent of throttling/pending queries and never closes another menu.
            ContainerInteraction.close(player);
            if(player.containerMenu==player.inventoryMenu)player.inventoryMenu.broadcastFullState();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->ContainerInteraction.close(handler.player));
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((entity,source,damage)->{
            if(entity instanceof ServerPlayer player)ContainerInteraction.close(player);
            return true;
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server->server.getPlayerList().getPlayers().forEach(ContainerInteraction::close));
        PayloadTypeRegistry.clientboundPlay().register(Response.TYPE, Response.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (payload, context) -> handle(context.player(), payload));
    }
    private static void handle(ServerPlayer player, Request payload) {
        long sequence = 0;
        String action = "invalid";
        var response = new JsonObject();
        try {
            var request = JsonParser.parseString(payload.json).getAsJsonObject();
            sequence = request.get("seq").getAsLong();
            long tick = player.level().getGameTime();
            var previous = SESSIONS.get(player);
            if (sequence < 1 || (previous != null && sequence <= previous.sequence)) throw new IllegalArgumentException("重复或过期请求，未执行");
            int burst = previous != null && tick - previous.tick < 20 ? previous.requests + 1 : 1;
            SESSIONS.put(player, new Session(sequence, previous != null && burst > 1 ? previous.tick : tick, burst));
            if (burst > 40) throw new IllegalArgumentException("操作过快，请稍后重试");
            action = string(request, "action", 30);
            // Validate the complete envelope before any operation can mutate inventory.
            var options = QueryOptions.read(request);
            var gridKeys=new ArrayList<String>();
            if(request.has("grid")) {
                var grid=request.getAsJsonArray("grid"); if(grid.size()!=9) throw new IllegalArgumentException("工作台格子数量不正确");
                for(var value:grid) { String key=value.getAsString(); if(key.length()>24000) throw new IllegalArgumentException("物品数据过大"); gridKeys.add(key); }
            }
            int page = Math.max(0, Math.min(100000000, request.get("page").getAsInt()));
            boolean recipes = request.get("recipes").getAsBoolean();
            var repository = NetworkRepository.get(player.level().getServer());
            if(!repository.available()){response.addProperty("paused",true);throw new IllegalStateException(repository.unavailableReason());}
            var network = repository.bound(player.getUUID());
            String message = "已同步";
            switch (action) {
                case "query" -> {}
                case "template" -> {
                    var plan=dev.projectionnetwork.crafting.RecipeTemplateService.plan(player.level(),network,string(request,"recipe",256));
                    var keys=plan.keys();response.addProperty("crafted",plan.crafted());response.addProperty("incomplete",plan.incomplete());
                    gridKeys.clear();gridKeys.addAll(keys);var template=new JsonArray();keys.forEach(template::add);response.add("template",template);
                    message=plan.incomplete()?"材料不足，缺少的位置已留空":"配方已填入模板，未消耗材料";
                }
                case "click" -> {
                    ContainerInteraction.validate(player,string(request,"cursor",80));
                    String area=string(request,"area",16);
                    int button=request.get("button").getAsInt();
                    if(button!=0&&button!=1)throw new IllegalArgumentException("鼠标按键无效");
                    boolean right=button==1,shift=request.get("shift").getAsBoolean();
                    message=switch(area){
                        case "inventory" -> ContainerInteraction.inventory(player,repository,request.get("slot").getAsInt(),right,shift,string(request,"slotToken",80));
                        case "network","output" -> ContainerInteraction.network(player,repository,string(request,"key",24000),right,shift,gridKeys,area.equals("output"));
                        default -> throw new IllegalArgumentException("点击区域无效");
                    };
                }
                case "deposit", "deposit_all" -> message = "实际存入 " + InventoryService.deposit(player, repository, action.equals("deposit_all")) + " 件";
                case "drag_deposit" -> {
                    var slots=request.getAsJsonObject("slots");
                    if(slots.size()>36)throw new IllegalArgumentException("槽位过多");
                    long moved=0;
                    for(var entry:slots.entrySet()){
                        int slot=Integer.parseInt(entry.getKey());
                        if(slot<0||slot>=36)throw new IllegalArgumentException("背包槽位无效");
                        var stack=player.getInventory().getItem(slot);
                        if(!stack.isEmpty()&&ContainerInteraction.token(stack,player.registryAccess()).equals(entry.getValue().getAsString()))
                            moved+=InventoryService.depositSlot(player,repository,slot,ItemKeys.of(stack,player.registryAccess()),stack.getCount());
                    }
                    message="实际存入 "+moved+" 件";
                }
                case "deposit_slot" -> message="实际存入 "+InventoryService.depositSlot(player,repository,request.get("slot").getAsInt(),string(request,"key",24000),Integer.parseInt(string(request,"n",6)))+" 件";
                case "wheel_take" -> message="取出 "+InventoryService.withdraw(player,repository,string(request,"key",24000),BigInteger.ONE)+" 件";
                case "take", "take_all" -> {
                    String key = string(request, "key", 24000);
                    BigInteger wanted = action.equals("take_all") ? network.inventory().count(key) : new BigInteger(string(request, "n", 256));
                    if(wanted.signum()==0&&action.equals("take_all"))message="库存为0；点击物品可尝试自动合成";
                    else message=InventoryService.fulfill(player,repository,List.of(new InventoryService.Delivery(key,wanted,"",List.of())));
                }
                case "grid_take" -> {
                    var result=GridCraftingService.previewOutput(player.level(),gridKeys);
                    if(result.isEmpty())throw new IllegalArgumentException("当前排列没有匹配配方");
                    message=InventoryService.fulfill(player,repository,List.of(new InventoryService.Delivery(ItemKeys.of(result,player.registryAccess()),new BigInteger(string(request,"n",256)),"",gridKeys)));
                }
                case "take_queue" -> {
                    var targets=request.getAsJsonObject("queue");if(targets.size()>32)throw new IllegalArgumentException("每批最多32个目标");
                    var deliveries=new ArrayList<InventoryService.Delivery>();
                    for(var entry:targets.entrySet()){
                        if(entry.getKey().length()>24000||entry.getValue().getAsString().length()>256)throw new IllegalArgumentException("取出队列参数过大");
                        deliveries.add(new InventoryService.Delivery(entry.getKey(),new BigInteger(entry.getValue().getAsString()),"",List.of()));
                    }
                    message=InventoryService.fulfill(player,repository,deliveries);
                }
                case "take_batch" -> {
                    var keys = request.getAsJsonArray("keys"); if (keys.size() > PAGE_SIZE) throw new IllegalArgumentException("每批最多一页");
                    long actual = 0;
                    for (var value : keys) { var key = value.getAsString(); var count = network.inventory().count(key); if (count.signum() > 0) actual += InventoryService.withdraw(player, repository, key, count); }
                    message = "批量实际取出 " + actual + " 件；其余留在网络";
                }
                case "craft", "preview" -> {
                    var service = new CraftingService(player.level());
                    var targets=new LinkedHashMap<String,Integer>();
                    if(request.has("queue")) request.getAsJsonObject("queue").entrySet().forEach(e->targets.put(e.getKey(),e.getValue().getAsInt()));
                    else targets.put(string(request,"key",256),Integer.parseInt(string(request,"n",6)));
                    var result = service.craftMany(repository, network, targets, request.get("recursive").getAsBoolean(), action.equals("preview"));
                    message = result.message();
                }
                case "grid_craft", "grid_preview" -> {
                    var grid = request.getAsJsonArray("grid");
                    if (grid.size() != 9) throw new IllegalArgumentException("工作台格子数量不正确");
                    var keys = new ArrayList<String>(); for (var value : grid) keys.add(value.getAsString());
                    message = GridCraftingService.craft(player.level(), repository, network, keys, Integer.parseInt(string(request,"n",6)), action.equals("grid_preview"));
                }
                default -> throw new IllegalArgumentException("未知操作");
            }
            response.addProperty("message", message);

            response.addProperty("revision", network.inventory().revision());
            var cached=QUERIES.get(player);
            var manager=player.level().getServer().getRecipeManager();
            boolean reuse=cached!=null&&cached.network.equals(network.id())&&cached.revision==network.inventory().revision()
                    &&cached.options.equals(options)&&cached.recipes==recipes&&cached.recipeManager==manager;
            var rows = reuse?new ArrayList<>(cached.rows):new ArrayList<JsonObject>();
            BigInteger total=reuse?cached.total:BigInteger.ZERO;
            if (!reuse && recipes) {
                var service = new CraftingService(player.level());
                for (var recipe : service.recipes()) {
                    if (!options.matches(recipe.output(),recipe.id())) continue;
                    String outputKey=ItemKeys.of(recipe.output(), player.registryAccess());
                    if(rows.stream().anyMatch(r->r.get("key").getAsString().equals(outputKey)))continue;
                    var row = new JsonObject(); row.addProperty("key", outputKey); row.addProperty("item", outputKey);
                    row.addProperty("name", recipe.output().getHoverName().getString()); row.addProperty("count", network.inventory().count(outputKey).toString());
                    row.addProperty("order",BuiltInRegistries.ITEM.getId(recipe.output().getItem()));
                    var layout=new JsonArray(); for(int cell=0;cell<9;cell++) {
                        int x=cell%3,y=cell/3;
                        var ingredient=(x<recipe.width()&&y<recipe.height())?recipe.slots().get(y*recipe.width()+x):Optional.<net.minecraft.world.item.crafting.Ingredient>empty();
                        var sample=ingredient.flatMap(i->i.items().findFirst()).map(net.minecraft.world.item.ItemStack::new).orElse(net.minecraft.world.item.ItemStack.EMPTY);
                        layout.add(sample.isEmpty()?"":ItemKeys.of(sample,player.registryAccess()));
                    } row.add("grid",layout);row.addProperty("recipe",recipe.id());
                    row.addProperty("detail", "按需取出；库存不足时尝试递归合成，材料在取出时核对 | "+recipe.id() + " | " + recipe.slots().stream().flatMap(Optional::stream).map(i -> i.items().limit(3).map(h -> h.value().getDefaultInstance().getHoverName().getString()).reduce((a,b) -> a + "/" + b).orElse("?")).reduce((a,b) -> a + ", " + b).orElse(""));
                    rows.add(row);
                }
            } else if (!reuse) {
                for (var entry : network.inventory().snapshot().entrySet()) {
                    total = total.add(entry.getValue());
                    var stack = ItemKeys.decode(entry.getKey(), player.registryAccess());
                    if (!options.matches(stack,"")) continue;
                    var row = new JsonObject(); row.addProperty("key", entry.getKey()); row.addProperty("item", entry.getKey());
                    row.addProperty("name", stack.getHoverName().getString()); row.addProperty("count", entry.getValue().toString());
                    row.addProperty("order",BuiltInRegistries.ITEM.getId(stack.getItem()));
                    row.addProperty("detail", stack.getComponentsPatch().toString()); rows.add(row);
                }
                // A search can select a missing item even though the network has never stocked it.
                if(!options.query().isEmpty()){
                    var seen=new HashSet<String>();rows.forEach(r->seen.add(r.get("key").getAsString()));
                    for(var recipe:new CraftingService(player.level()).recipes()){
                        if(!options.matches(recipe.output(),recipe.id()))continue;
                        String key=ItemKeys.of(recipe.output(),player.registryAccess());if(!seen.add(key))continue;
                        var row=new JsonObject();row.addProperty("key",key);row.addProperty("item",key);row.addProperty("name",recipe.output().getHoverName().getString());
                        row.addProperty("count",network.inventory().count(key).toString());row.addProperty("order",BuiltInRegistries.ITEM.getId(recipe.output().getItem()));
                        row.addProperty("detail","暂无现货；可尝试按需合成，材料在取出时核对 | "+recipe.id());rows.add(row);
                    }
                }
            }
            if(!recipes) response.addProperty("total",total.toString());
            if(!reuse){rows.sort(options.comparator());QUERIES.put(player,new QueryCache(network.id(),network.inventory().revision(),options,recipes,manager,List.copyOf(rows),total));}
            if(!gridKeys.isEmpty()) {
                try {
                    var output=GridCraftingService.previewOutput(player.level(),gridKeys);
                    response.addProperty("gridOutput",output.isEmpty()?"":ItemKeys.of(output,player.registryAccess()));
                    response.addProperty("gridOutputCount",output.getCount());
                } catch(RuntimeException e) { response.addProperty("gridOutput","");response.addProperty("gridError",e.getMessage()); }
            }
            // Component-heavy items use smaller pages rather than making the whole page inaccessible.
            var starts=new ArrayList<Integer>();starts.add(0);int bytes=0,items=0;
            for(int i=0;i<rows.size();i++){
                int size=rows.get(i).toString().length()+1;
                if(items>0&&(items>=PAGE_SIZE||bytes+size>180000)){starts.add(i);bytes=0;items=0;}
                bytes+=size;items++;
            }
            int pages = starts.size(); page = Math.min(page, pages - 1);
            var selected = new JsonArray();
            for (int i = starts.get(page); i < (page+1<pages?starts.get(page+1):rows.size()); i++) selected.add(rows.get(i));
            response.add("rows", selected); response.addProperty("page", page); response.addProperty("pages", pages); response.addProperty("types", rows.size());
            if (!action.equals("query") && !action.equals("preview")) ProjectionNetwork.LOG.info("Network {} player {} action {}: {}", network.id(), player.getUUID(), action, message);
        } catch (Exception e) {
            boolean paused=response.has("paused"); response = new JsonObject();response.addProperty("paused",paused); response.addProperty("message", "操作失败：" + e.getMessage()); response.addProperty("error", true);
            ProjectionNetwork.LOG.warn("Request {} from {} failed: {}", action, player.getUUID(), e.toString());
        }
        response.addProperty("seq", sequence);
        // Vanilla packets arrive before this acknowledgement, including after stale-click rejection.
        if(player.containerMenu==player.inventoryMenu)player.inventoryMenu.broadcastFullState();
        String body = response.toString();
        if (body.length() > 250000) {
            var error = new JsonObject(); error.addProperty("seq", sequence); error.addProperty("error", true); error.addProperty("message", "操作已处理，但本页物品组件太大，无法传输；请缩小搜索范围后查询实际库存"); body = error.toString();
        }
        ServerPlayNetworking.send(player, new Response(body));
    }
    private static String string(JsonObject object, String field, int max) {
        var value = object.get(field).getAsString(); if (value.length() > max) throw new IllegalArgumentException("参数过长：" + field); return value;
    }
}
