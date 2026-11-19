package dev.projectionnetwork.client;

import com.google.gson.*;
import dev.projectionnetwork.network.MachineProtocol;
import dev.projectionnetwork.storage.ItemKeys;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Compact configuration; inventory slots select templates and never move physical items. */
public final class MachineScreen extends Screen {
    private final String token;
    private final boolean exporter;
    private JsonObject state;
    private ItemStack[] filterIcons=new ItemStack[0];
    private void refreshFilters(){
        var keys=state.getAsJsonArray("filters");filterIcons=new ItemStack[keys.size()];
        for(int i=0;i<keys.size();i++){String key=keys.get(i).getAsString();
            filterIcons[i]=key.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(key,minecraft.level.registryAccess());}
    }
    private long sequence,pending;
    private int ticks;
    private boolean closed;
    private static final int W=196;
    private int panelHeight(){return monitor()?240:246;}
    private boolean monitor(){return state.get("monitor").getAsBoolean();}
    private float scale,ox,oy;
    public MachineScreen(String json){super(Component.literal("机器配置"));state=JsonParser.parseString(json).getAsJsonObject();token=state.get("token").getAsString();exporter=state.get("exporter").getAsBoolean();}
    @Override protected void init(){
        clearWidgets();tips.clear();refreshFilters();scale=Math.min(1f,Math.min((width-8f)/(monitor()?W:W+25),(height-8f)/panelHeight()));ox=(width-(monitor()?W:W+25)*scale)/2;oy=(height-panelHeight()*scale)/2;
        if(monitor()){
            int page=state.get("page").getAsInt();
            add("上一页",8,210,54,()->send("page",page-1)).active=page>0;
            add("下一页",134,210,54,()->send("page",page+1)).active=page+1<state.get("pages").getAsInt();return;
        }
        boolean enabled=state.get("enabled").getAsBoolean(),white=state.get("whitelist").getAsBoolean();
        control(enabled?"开":"停",28,"运行状态 · "+(enabled?"已开启":"已停用"),()->send("enabled",enabled?0:1));
        control(white?"白":"黑",52,white?"白名单":"黑名单",()->send("mode",white?0:1));
        control("绑",76,"重新绑定网络",()->send("bind",0));
        if(exporter)control(direction(state.get("direction").getAsInt()),100,"切换输出方向",()->send("direction",(state.get("direction").getAsInt()+1)%6));
        String field=exporter?"limit":"radius";int max=exporter?64:8;
        add("−",17,28,20,()->send(field,Math.max(1,state.get(field).getAsInt()-1)));
        add("+",159,28,20,()->send(field,Math.min(max,state.get(field).getAsInt()+1)));
    }
    private final java.util.Map<Button,String> tips=new java.util.HashMap<>();
    private void control(String label,int y,String tip,Runnable action){tips.put(add(label,W+3,y,22,action),tip);}
    private Button add(String label,int x,int y,int w,Runnable action){return addRenderableWidget(new NetworkButton(label,x,y,w,20,()->{if(pending==0)action.run();}));}
    private void send(String action,int value){
        if(closed||!ClientPlayNetworking.canSend(MachineProtocol.Request.TYPE))return;
        var r=new JsonObject();r.addProperty("token",token);r.addProperty("seq",++sequence);r.addProperty("action",action);r.addProperty("value",value);
        pending=sequence;ticks=0;ClientPlayNetworking.send(new MachineProtocol.Request(r.toString()));
    }
    public void receive(String json){
        var r=JsonParser.parseString(json).getAsJsonObject();if(!token.equals(r.get("token").getAsString()))return;
        if(r.has("closed")){closed=true;minecraft.player.sendSystemMessage(Component.literal(r.get("message").getAsString()));onClose();return;}
        if(r.get("seq").getAsLong()<pending)return;
        pending=0;state=r;String msg=r.get("message").getAsString();if(!msg.isEmpty()&&!msg.equals("配置已保存"))minecraft.player.sendSystemMessage(Component.literal(msg));init();
    }
    @Override public void tick(){if(++ticks>=(monitor()?20:40)&&pending==0&&!closed)send("query",0);if(pending!=0&&ticks>100){pending=0;minecraft.player.sendSystemMessage(Component.literal("通信超时，请重新打开确认设置"));}}
    private static String direction(int ordinal){return new String[]{"下","上","北","南","西","东"}[ordinal];}
    private double x(double x){return (x-ox)/scale;}private double y(double y){return (y-oy)/scale;}
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        var local=new MouseButtonEvent(x(e.x()),y(e.y()),e.buttonInfo());if(super.mouseClicked(local,twice))return true;
        int sx=(int)x(e.x())-17,sy=(int)y(e.y())-160;
        if(!monitor()&&!closed&&pending==0&&sx>=0&&sx<162){
            int fy=(int)y(e.y())-70;
            if(fy>=0&&fy<72){send("remove",fy/18*9+sx/18);return true;}
            int slot=sy>=0&&sy<54?9+sy/18*9+sx/18:sy>=58&&sy<76?sx/18:-1;
            if(slot>=0){send("filter",slot);return true;}
        }return false;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){return super.mouseReleased(new MouseButtonEvent(x(e.x()),y(e.y()),e.buttonInfo()));}
    @Override public void mouseMoved(double x,double y){super.mouseMoved(x(x),y(y));}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(0,0,width,height,0x48101920);g.pose().pushMatrix();g.pose().translate(ox,oy).scale(scale);
        NetworkScreen.bevel(g,0,0,W,panelHeight(),false);
        if(monitor()){
            g.text(font,"网络流量监视器",8,10,0xFFF4EFE2,false);
            g.fill(5,26,W-5,41,0xB3111A20);
            g.text(font,"物品",8,30,0xFFFFE4B4,false);g.text(font,"± 个/s",96,30,0xFFFFE4B4,false);g.text(font,"净 个/s",149,30,0xFFFFE4B4,false);
            int y=45;
            for(var value:state.getAsJsonArray("rates")){
                g.fill(5,y-1,W-5,y+17,(y-45)%36==0?0x8048545D:0x85141D23);
                var row=value.getAsJsonArray();
                var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(row.get(0).getAsInt()).getDefaultInstance();
                g.item(item,8,y);g.text(font,font.plainSubstrByWidth(item.getHoverName().getString(),66),27,y+4,0xFFF4EFE2,false);
                long input=row.get(1).getAsLong(),out=row.get(2).getAsLong(),net=input-out;
                rate(g,"+"+input,110,y,0xFF82E3A6,0.8f);
                rate(g,"-"+out,110,y+9,0xFFFF8987,0.8f);
                rate(g,(net>0?"+":"")+net,162,y+4,net>0?0xFF82E3A6:net<0?0xFFFF8987:0xFFBEC8CA,1f);
                g.fill(8,y+17,W-8,y+18,0x655F717B);
                y+=18;
            }
            if(y==45){
                String idle=state.get("available").getAsBoolean()?"最近一秒无流量":"网络已暂停";
                if(!state.get("bound").getAsBoolean())idle="请使用核心绑定后重新打开";
                g.text(font,idle,12,y,0xFFB9C5C8,false);
            }
            g.text(font,(state.get("page").getAsInt()+1)+"/"+state.get("pages").getAsInt(),82,216,0xFFFFE4B4,false);
            super.extractRenderState(g,(int)x(mouseX),(int)y(mouseY),delta);g.pose().popMatrix();return;
        }
        g.text(font,exporter?"投影网络输出器":"投影网络吸收器",8,10,0xFFFFE4B4,false);
        String amount=exporter?"每轮 "+state.get("limit").getAsInt()+" 件":"吸收范围 "+state.get("radius").getAsInt()+" 格";
        g.text(font,amount,(W-font.width(amount))/2,34,0xFFFFE4B4,false);
        g.text(font,"过滤槽 · 点击移除",17,57,0xFFFFE4B4,false);
        ItemStack hovered=ItemStack.EMPTY;
        for(int i=0;i<filterIcons.length;i++){int xx=17+i%9*18,yy=70+i/9*18;
            NetworkScreen.bevel(g,xx,yy,18,18,true);
            var icon=filterIcons[i];
            if(!icon.isEmpty())g.item(icon,xx+1,yy+1);
            else {g.fill(xx+6,yy+8,xx+12,yy+9,0xFF617079);g.fill(xx+8,yy+9,xx+10,yy+10,0xFF617079);}
            if(x(mouseX)>=xx&&x(mouseX)<xx+18&&y(mouseY)>=yy&&y(mouseY)<yy+18)hovered=icon;
        }
        g.text(font,"物品栏 · 点击添加过滤",17,148,0xFFFFE4B4,false);
        for(int i=0;i<36;i++){int xx=17+i%9*18,y=(i<9?218:160+(i/9-1)*18);NetworkScreen.bevel(g,xx,y,18,18,true);
            var stack=minecraft.player.getInventory().getItem(i);if(!stack.isEmpty()){g.item(stack,xx+1,y+1);g.itemDecorations(font,stack,xx+1,y+1);}
            if(x(mouseX)>=xx&&x(mouseX)<xx+18&&y(mouseY)>=y&&y(mouseY)<y+18)hovered=stack;
        }

        super.extractRenderState(g,(int)x(mouseX),(int)y(mouseY),delta);g.pose().popMatrix();
        for(var tip:tips.entrySet())if(tip.getKey().isMouseOver(x(mouseX),y(mouseY)))g.setTooltipForNextFrame(font,Component.literal(tip.getValue()),mouseX,mouseY);
        if(!hovered.isEmpty())g.setComponentTooltipForNextFrame(font,Screen.getTooltipFromItem(minecraft,hovered),mouseX,mouseY);

    }
    private void rate(GuiGraphicsExtractor g,String value,int center,int y,int color,float maxScale){
        float size=Math.min(maxScale,48f/Math.max(1,font.width(value)));
        g.pose().pushMatrix();g.pose().translate(center,y).scale(size);
        g.text(font,value,-font.width(value)/2,0,color,false);g.pose().popMatrix();
    }
    @Override public void removed(){if(!closed)send("close",0);super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}
