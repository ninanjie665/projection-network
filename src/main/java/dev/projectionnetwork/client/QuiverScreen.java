package dev.projectionnetwork.client;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.gear.GearProtocol;
import dev.projectionnetwork.storage.ItemKeys;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

final class QuiverScreen extends Screen {
    private static final int RADIUS = 96;
    private static final int HUB = 47;
    private static final double STEP = Math.PI / 4;
    private static final Identifier BASE = texture("wheel"), FOCUS = texture("focus"), EQUIPPED = texture("equipped");
    private record Arrow(ItemStack stack, String count) {}
    private JsonObject state;
    private final List<Arrow> arrows = new ArrayList<>();
    private int equipped, keyboard = -1;
    private float scale;
    private boolean pending;

    QuiverScreen(JsonObject state) {
        super(Component.literal("网络箭袋"));
        this.state = state;
    }

    private static Identifier texture(String layer) {
        return ProjectionNetwork.id("textures/gui/quiver_" + layer + ".png");
    }

    void refresh(JsonObject next) {
        state = next;
        pending = false;
        init();
    }

    @Override protected void init() {
        scale = Math.min(1f, Math.min(width / 218f, height / 242f));
        arrows.clear();
        equipped = keyboard = -1;
        for (var value : state.getAsJsonArray("rows")) {
            var row = value.getAsJsonObject();
            var stack = ItemKeys.decode(row.get("item").getAsString(), minecraft.level.registryAccess());
            boolean selected = row.get("selected").getAsBoolean();
            if (selected) equipped = arrows.size();
            arrows.add(new Arrow(stack, row.get("count").getAsString()));
        }
    }

    private void send(String action, int value) {
        if (!ClientPlayNetworking.canSend(GearProtocol.Request.TYPE)) return;
        ClientPlayNetworking.send(new GearProtocol.Request(action, state.get("token").getAsString(), value));
    }

    private int sector(int index) { return index * 8 / arrows.size(); }

    private int hit(double x, double y) {
        double dx = (x - width / 2f) / scale, dy = (y - height / 2f) / scale;
        double radius = Math.hypot(dx, dy);
        if (radius < HUB) return -1;
        double angle = Math.atan2(dx, -dy) / STEP;
        int nearest = (int)Math.floor(angle + 0.5);
        if (Math.abs(angle - nearest) >= 22.0 / 45.0) return -1;
        for (int i = 0; i < arrows.size(); i++)
            if (sector(i) == Math.floorMod(nearest, 8)) return i;
        return -1;
    }

    private boolean page(int offset) {
        int target = state.get("page").getAsInt() + offset;
        if (pending || target < 0 || target >= state.get("pages").getAsInt()) return false;
        pending = true;
        send("page", target);
        return true;
    }

    private boolean select(int index) {
        if (pending || index < 0 || index >= arrows.size()) return false;
        pending = true;
        send("select", index);
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if(event.button()!=3)return false;
        if(pending){onClose();return true;}
        int index=keyboard>=0?keyboard:hit(event.x(),event.y());
        if(index>=0)return select(index);
        if(Math.hypot(event.x()-width/2f,event.y()-height/2f)<HUB*scale){
            pending=true;send("clear",0);
        }else onClose();
        return true;
    }

    @Override public void mouseMoved(double x, double y) { keyboard = -1; }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return vertical != 0 && page(vertical > 0 ? -1 : 1);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN)
            return page(key == InputConstants.KEY_PAGEUP ? -1 : 1);
        if (!arrows.isEmpty() && (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT)) {
            int from = keyboard >= 0 ? keyboard : equipped;
            keyboard = from < 0 ? 0 : Math.floorMod(from + (key == InputConstants.KEY_RIGHT ? 1 : -1), arrows.size());
            return true;
        }
        if (key == InputConstants.KEY_RETURN && keyboard >= 0) return select(keyboard);
        return super.keyPressed(event);
    }

    private void layer(GuiGraphicsExtractor g, Identifier texture, int sector) {
        g.pose().pushMatrix();
        g.pose().rotate((float)(sector * STEP));
        g.blit(texture, -RADIUS, -RADIUS, RADIUS, RADIUS, 0, 1, 0, 1);
        g.pose().popMatrix();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x66101920);
        g.pose().pushMatrix();
        g.pose().translate(width / 2f, height / 2f).scale(scale);
        int focus = keyboard >= 0 ? keyboard : hit(mx, my);
        layer(g, BASE, 0);
        if (focus >= 0) layer(g, FOCUS, sector(focus));
        if (equipped >= 0) layer(g, EQUIPPED, sector(equipped));
        for (int i = 0; i < arrows.size(); i++) {
            double angle = sector(i) * STEP;
            int x = (int)Math.round(72 * Math.sin(angle)), y = (int)Math.round(-72 * Math.cos(angle));
            Arrow arrow = arrows.get(i);
            g.item(arrow.stack(), x - 8, y - 11);
            g.centeredText(font, NetworkScreen.compact(arrow.count()), x, y + 7, 0xFFFFE4B4);
        }
        g.centeredText(font, title, 0, -113, 0xFFFFE4B4);
        int detail = focus;
        if (detail >= 0) {
            Arrow arrow = arrows.get(detail);
            g.item(arrow.stack(), -8, -29);
            var lines = font.split(arrow.stack().getHoverName(), 77);
            for (int i = 0; i < Math.min(2, lines.size()); i++)
                g.centeredText(font, lines.get(i), 0, -8 + i * 10, 0xFFF7F2E9);
            String count = "×" + arrow.count();
            g.pose().pushMatrix();
            g.pose().translate(0, 16).scale(Math.min(1f, 66f / font.width(count)));
            g.centeredText(font, count, 0, 0, 0xFFFFC570);
            g.pose().popMatrix();
        } else {
            g.item(new ItemStack(ProjectionNetwork.QUIVER), -8, -18);
            g.centeredText(font, arrows.isEmpty() ? "暂无箭矢" : "无", 0, 6, 0xFFFFE4B4);
        }
        int pages = state.get("pages").getAsInt();
        String hint = pages > 1 ? "松开右键确认  ·  滚轮翻页  " + (1 + state.get("page").getAsInt()) + "/" + pages
                                : "松开确认  ·  中心清除  ·  Esc 取消";
        g.centeredText(font, hint, 0, 104, 0xFFF0EEE7);
        g.pose().popMatrix();
    }

    @Override public void removed() { send("close", 0); }
    @Override public boolean isPauseScreen() { return false; }
}
