package dev.projectionnetwork.client;

import com.google.gson.JsonObject;
import dev.projectionnetwork.gear.GearProtocol;
import dev.projectionnetwork.storage.ItemKeys;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class QuiverScreen extends Screen {
    private JsonObject state;
    QuiverScreen(JsonObject state){super(Component.literal("网络箭袋"));this.state=state;}
    void refresh(JsonObject next){state=next;init();}
    private void send(String action,int value){ClientPlayNetworking.send(new GearProtocol.Request(action,state.get("token").getAsString(),value));}
    @Override protected void init(){
        clearWidgets();int x=width/2-99,y=height/2-72;int i=0;
        for(var value:state.getAsJsonArray("rows")){
            var row=value.getAsJsonObject();int slot=i++;
            var stack=ItemKeys.decode(row.get("item").getAsString(),minecraft.level.registryAccess());
            String name=(row.get("selected").getAsBoolean()?"✓ ":"")+stack.getHoverName().getString();
            var button=Button.builder(Component.literal(font.plainSubstrByWidth(name,108)),b->send("select",slot))
                    .bounds(x+26,y+24+slot*20,117,18).build();
            button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(stack.getHoverName().getString()+" × "+row.get("count").getAsString())));
            addRenderableWidget(button);
        }
        int page=state.get("page").getAsInt(),pages=state.get("pages").getAsInt();
        addRenderableWidget(Button.builder(Component.literal("◀"),b->send("page",page-1)).bounds(x+7,y+114,34,18).build()).active=page>0;
        addRenderableWidget(Button.builder(Component.literal("▶"),b->send("page",page+1)).bounds(x+157,y+114,34,18).build()).active=page+1<pages;
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt){
        int x=width/2-99,y=height/2-72;
        NetworkScreen.bevel(g,x,y,198,140,false);
        g.text(font,"网络箭袋 · 选择箭种",x+8,y+8,0xFF493423,false);
        int i=0;
        for(var value:state.getAsJsonArray("rows")){
            var row=value.getAsJsonObject();int yy=y+25+20*i++;
            g.item(ItemKeys.decode(row.get("item").getAsString(),minecraft.level.registryAccess()),x+7,yy);
            g.text(font,font.plainSubstrByWidth(row.get("count").getAsString(),46),x+146,yy+4,0xFF493423,false);
        }
        if(i==0)g.text(font,"网络中暂无箭矢",x+10,y+42,0xFF555555,false);
        g.centeredText(font,(state.get("page").getAsInt()+1)+"/"+state.get("pages").getAsInt(),width/2,y+119,0xFF444444);
        super.extractRenderState(g,mx,my,dt);
    }
    @Override public void removed(){if(ClientPlayNetworking.canSend(GearProtocol.Request.TYPE))send("close",0);}
    @Override public boolean isPauseScreen(){return false;}
}
