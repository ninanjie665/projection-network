package dev.projectionnetwork.client;

import com.google.gson.*;
import dev.projectionnetwork.network.Protocol;
import dev.projectionnetwork.storage.ItemKeys;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import java.util.*;

public final class NetworkScreen extends Screen {
    private record Row(String key, ItemStack stack, String name, String count, String detail) {}
    private static long sequence;
    private final List<Row> rows = new ArrayList<>();
    private final List<Button> actions = new ArrayList<>();
    private EditBox search, quantity;
    private int page, pages = 1, ticks;
    private boolean recipes, recursive = true;
    private String selected = "", message = "正在连接服务器…", network = "未绑定", stats = "";
    private long pending, sentAt;
    private int left, panelWidth, rowHeight;
    public NetworkScreen() { super(Component.literal("Projection Network")); }
    @Override protected void init() {
        String oldQuery = search == null ? "" : search.getValue(), oldQuantity = quantity == null ? "1" : quantity.getValue();
        clearWidgets(); actions.clear();
        panelWidth = Math.min(720, width - 20); left = (width - panelWidth) / 2; rowHeight = Math.max(16, Math.min(24, (height - 150) / 6));
        search = addRenderableWidget(new EditBox(font, left, 29, panelWidth - 158, 20, Component.literal("搜索名称或ID")));
        search.setMaxLength(100); search.setValue(oldQuery); search.setHint(Component.literal("搜索名称或物品ID"));
        button("搜索", left + panelWidth - 152, 29, 48, () -> { page = 0; send("query"); });
        button(recipes ? "配方 → 库存" : "库存 → 配方", left + panelWidth - 100, 29, 100, () -> { recipes = !recipes; page = 0; selected = ""; rows.clear(); init(); });
        int bottom = height - 92;
        quantity = addRenderableWidget(new EditBox(font, left, bottom, 72, 20, Component.literal("取出件数/合成次数"))); quantity.setMaxLength(256); quantity.setValue(oldQuantity);
        if (!recipes) {
            action("取出指定", left + 76, bottom, 72, () -> send("take"));
            action("取出全部", left + 152, bottom, 72, () -> send("take_all"));
            action("本页批量取出", left + 228, bottom, 92, () -> send("take_batch"));
            action("存入主手", left, bottom + 24, 80, () -> send("deposit"));
            action("存入背包", left + 84, bottom + 24, 80, () -> send("deposit_all"));
        } else {
            action("材料规划", left + 76, bottom, 80, () -> send("preview"));
            action("执行合成", left + 160, bottom, 80, () -> send("craft"));
            button(recursive ? "递归：开" : "递归：关", left, bottom + 24, 88, () -> { recursive = !recursive; init(); });
        }
        button("‹", left + panelWidth - 78, bottom + 24, 24, () -> { page = Math.max(0, page - 1); send("query"); });
        button("›", left + panelWidth - 50, bottom + 24, 24, () -> { page = Math.min(pages - 1, page + 1); send("query"); });
        button("×", left + panelWidth - 22, bottom + 24, 22, this::onClose);
        rebuildRows();
        if (pending == 0) send("query");
    }
    private void button(String label, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x,y,w,20).build());
    }
    private void action(String label, int x, int y, int w, Runnable action) {
        var button = addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x,y,w,20).build()); actions.add(button);
    }
    private void rebuildRows() {
        // Row widgets are rebuilt only with the rest of the screen, so old hit targets cannot persist.
        for (int i = 0; i < Protocol.PAGE_SIZE; i++) {
            final int index = i;
            int x = left + (i / 6) * (panelWidth / 2), y = 57 + (i % 6) * rowHeight;
            var button = addRenderableWidget(Button.builder(Component.literal(""), b -> { if (index < rows.size()) selected = rows.get(index).key; }).bounds(x,y,panelWidth / 2 - 4,rowHeight - 1).build());
            button.setTooltip(Tooltip.create(Component.literal("选择物品/配方；鼠标悬停查看完整信息")));
        }
    }
    private void send(String action) {
        if (pending != 0) return;
        if (!ClientPlayNetworking.canSend(Protocol.Request.TYPE)) { message = "通信失败：服务器未安装匹配的 Projection Network"; return; }
        if (Set.of("take", "take_all", "craft", "preview").contains(action) && selected.isEmpty()) { message = "请先选择一项物品或配方"; return; }
        var request = new JsonObject(); request.addProperty("seq", ++sequence); request.addProperty("action", action);
        request.addProperty("q", search.getValue()); request.addProperty("page", page); request.addProperty("recipes", recipes);
        request.addProperty("recursive", recursive); request.addProperty("key", selected); request.addProperty("n", quantity.getValue());
        if (action.equals("take_batch")) { var keys = new JsonArray(); rows.forEach(row -> keys.add(row.key)); request.add("keys", keys); }
        if (request.toString().length() > 32700) { message = "该物品组件或批量请求太大，无法传输；请改为单项操作"; return; }
        pending = sequence; sentAt = System.currentTimeMillis();
        if (!action.equals("query")) message = "等待服务器确认…";
        ClientPlayNetworking.send(new Protocol.Request(request.toString()));
    }
    public void receive(String json) {
        try {
            var response = JsonParser.parseString(json).getAsJsonObject();
            if (response.get("seq").getAsLong() != pending) return;
            pending = 0;
            String status = response.get("message").getAsString();
            if (!status.equals("已同步") || message.startsWith("正在") || message.startsWith("通信")) message = status;
            if (response.has("error")) return;
            network = response.get("network").getAsString(); page = response.get("page").getAsInt(); pages = response.get("pages").getAsInt();
            stats = response.get("types").getAsString() + " 种 / 第 " + (page + 1) + "/" + pages + " 页" + (response.has("total") ? " / 总数 " + response.get("total").getAsString() : " / 数量框表示合成次数");
            rows.clear();
            for (var value : response.getAsJsonArray("rows")) {
                var row = value.getAsJsonObject();
                rows.add(new Row(row.get("key").getAsString(), ItemKeys.decode(row.get("item").getAsString(), minecraft.level.registryAccess()), row.get("name").getAsString(), row.get("count").getAsString(), row.get("detail").getAsString()));
            }
        } catch (RuntimeException e) { pending = 0; message = "服务器数据解析失败：" + e.getMessage(); }
    }
    @Override public void tick() {
        ticks++;
        if (pending != 0 && System.currentTimeMillis() - sentAt > 5000) { pending = 0; message = "通信超时：结果未知，请刷新核对；不会自动重试存取操作"; }
        actions.forEach(b -> b.active = pending == 0);
        if (ticks % 40 == 0 && pending == 0) send("query");
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0,0,width,height,0xF0101726);
        graphics.text(font, "PROJECTION NETWORK  /  " + (recipes ? "自动合成" : "跨维度仓库"), left, 8, 0xFF70E0DD);
        graphics.text(font, font.plainSubstrByWidth(stats, panelWidth), left, 20, 0xFF9BAFCB);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i); int x = left + (i / 6) * (panelWidth / 2), y = 57 + (i % 6) * rowHeight;
            if (selected.equals(row.key)) graphics.fill(x,y,x+2,y+rowHeight-1,0xFF63E8C2);
            graphics.item(row.stack, x + 4,y + Math.max(0,(rowHeight-16)/2));
            graphics.text(font, font.plainSubstrByWidth(row.name + " ×" + row.count, panelWidth/2-32), x+24,y+Math.max(2,(rowHeight-9)/2),0xFFFFFFFF);
            if (mouseX >= x && mouseX < x + panelWidth/2 - 4 && mouseY >= y && mouseY < y + rowHeight) {
                var lines = new ArrayList<Component>(Screen.getTooltipFromItem(minecraft, row.stack));
                lines.add(Component.literal("数量：" + row.count)); lines.add(Component.literal(row.detail));
                graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
            }
        }
        int y = height - 43;
        for (var line : font.split(Component.literal(message), panelWidth)) { graphics.text(font,line,left,y,0xFFFFD591); y += 10; if (y > height - 12) break; }
        graphics.text(font, "网络 " + network, left, height - 11,0xFF7186A3);
    }
    @Override public boolean isPauseScreen() { return false; }
}
