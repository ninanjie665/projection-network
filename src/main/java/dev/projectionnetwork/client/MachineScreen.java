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
    private String message="";
    private boolean closed;
    private static final int W=196;
    private int panelHeight(){return monitor()?240:312;}
    private boolean monitor(){return state.get("monitor").getAsBoolean();}
    private float scale,ox,oy;
    public MachineScreen(String json){super(Component.literal("机器配置"));state=JsonParser.parseString(json).getAsJsonObject();token=state.get("token").getAsString();exporter=state.get("exporter").getAsBoolean();}
    @Override protected void init(){
        clearWidgets();refreshFilters();scale=Math.min(1f,Math.min((width-8f)/W,(height-8f)/panelHeight()));ox=(width-W*scale)/2;oy=(height-panelHeight()*scale)/2;
        if(monitor()){
            int page=state.get("page").getAsInt();
            add("上一页",8,210,54,()->send("page",page-1));
            add("下一页",134,210,54,()->send("page",page+1));return;
        }
        add("运行："+(state.get("enabled").getAsBoolean()?"开启":"停用"),8,27,88,()->send("enabled",state.get("enabled").getAsBoolean()?0:1));
        add("重新绑定",100,27,88,()->send("bind",0));
        if(exporter){
            add("方向："+direction(state.get("direction").getAsInt()),8,51,88,()->send("direction",(state.get("direction").getAsInt()+1)%6));

        }
        add(state.get("whitelist").getAsBoolean()?"白名单":"黑名单",100,51,88,()->send("mode",state.get("whitelist").getAsBoolean()?0:1));
        int y=75;String field=exporter?"limit":"radius";int max=exporter?64:8;
        add("−",8,y,22,()->send(field,Math.max(1,state.get(field).getAsInt()-1)));
        add("+",166,y,22,()->send(field,Math.min(max,state.get(field).getAsInt()+1)));
        add("完成",132,286,56,this::onClose);
    }
    private void add(String text,int x,int y,int w,Runnable action){addRenderableWidget(Button.builder(Component.literal(text),b->{if(pending==0)action.run();}).bounds(x,y,w,20).build());}
    private void send(String action,int value){
        if(closed||!ClientPlayNetworking.canSend(MachineProtocol.Request.TYPE))return;
        var r=new JsonObject();r.addProperty("token",token);r.addProperty("seq",++sequence);r.addProperty("action",action);r.addProperty("value",value);
        pending=sequence;ticks=0;ClientPlayNetworking.send(new MachineProtocol.Request(r.toString()));
    }
    public void receive(String json){
        var r=JsonParser.parseString(json).getAsJsonObject();if(!token.equals(r.get("token").getAsString()))return;
        if(r.has("closed")){closed=true;message=r.get("message").getAsString();clearWidgets();add("关闭",132,panelHeight()-26,56,this::onClose);pending=0;return;}
        if(r.get("seq").getAsLong()<pending)return;
        pending=0;state=r;String msg=r.get("message").getAsString();if(!msg.isEmpty())message=msg;init();
    }
    @Override public void tick(){if(++ticks>=(monitor()?20:40)&&pending==0&&!closed)send("query",0);if(pending!=0&&ticks>100){pending=0;message="通信超时，请重新打开确认设置";}}
    private static String direction(int ordinal){return new String[]{"下","上","北","南","西","东"}[ordinal];}
    private double x(double x){return (x-ox)/scale;}private double y(double y){return (y-oy)/scale;}
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        var local=new MouseButtonEvent(x(e.x()),y(e.y()),e.buttonInfo());if(super.mouseClicked(local,twice))return true;
        int sx=(int)x(e.x())-17,sy=(int)y(e.y())-202;
        if(!monitor()&&!closed&&pending==0&&sx>=0&&sx<162){
            int fy=(int)y(e.y())-112;
            if(fy>=0&&fy<72){send("remove",fy/18*9+sx/18);return true;}
            int slot=sy>=0&&sy<54?9+sy/18*9+sx/18:sy>=58&&sy<76?sx/18:-1;
            if(slot>=0){send("filter",slot);return true;}
        }return false;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){return super.mouseReleased(new MouseButtonEvent(x(e.x()),y(e.y()),e.buttonInfo()));}
    @Override public void mouseMoved(double x,double y){super.mouseMoved(x(x),y(y));}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(0,0,width,height,0xA0101010);g.pose().pushMatrix();g.pose().translate(ox,oy).scale(scale);
        NetworkScreen.bevel(g,0,0,W,panelHeight(),false);
        if(monitor()){
            g.text(font,"网络流量监视器",8,10,0xFF303030,false);
            g.text(font,"物品",8,30,0xFF404040,false);g.text(font,"± 个/s",96,30,0xFF404040,false);g.text(font,"净 个/s",149,30,0xFF404040,false);
            int y=45;
            for(var value:state.getAsJsonArray("rates")){
                var row=value.getAsJsonArray();
                var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(row.get(0).getAsInt()).getDefaultInstance();
                g.item(item,8,y);g.text(font,font.plainSubstrByWidth(item.getHoverName().getString(),66),27,y+4,0xFF303030,false);
                long input=row.get(1).getAsLong(),out=row.get(2).getAsLong(),net=input-out;
                rate(g,"+"+input,110,y,0xFF196235,0.8f);
                rate(g,"-"+out,110,y+9,0xFF9B302B,0.8f);
                rate(g,(net>0?"+":"")+net,162,y+4,net>0?0xFF196235:net<0?0xFF9B302B:0xFF505050,1f);
                g.fill(8,y+17,W-8,y+18,0xFF969696);
                y+=18;
            }
            if(y==45){
                String idle=state.get("available").getAsBoolean()?"最近一秒无流量":"网络已暂停";
                if(!state.get("bound").getAsBoolean())idle="请使用核心绑定后重新打开";
                g.text(font,idle,12,y,0xFF555555,false);
            }
            g.text(font,(state.get("page").getAsInt()+1)+"/"+state.get("pages").getAsInt(),82,216,0xFF404040,false);
            super.extractRenderState(g,(int)x(mouseX),(int)y(mouseY),delta);g.pose().popMatrix();return;
        }
        g.text(font,exporter?"投影网络输出器":"投影网络吸收器",8,10,0xFF404040,false);
        String amount=exporter?"每轮 "+state.get("limit").getAsInt()+" 件":"吸收范围 "+state.get("radius").getAsInt()+" 格";
        g.text(font,amount,(W-font.width(amount))/2,81,0xFF404040,false);
        g.text(font,"过滤槽 · 点击移除",17,101,0xFF404040,false);
        ItemStack hovered=ItemStack.EMPTY;
        for(int i=0;i<filterIcons.length;i++){int xx=17+i%9*18,yy=112+i/9*18;
            NetworkScreen.bevel(g,xx,yy,18,18,true);
            var icon=filterIcons[i];
            if(!icon.isEmpty())g.item(icon,xx+1,yy+1);
            else {g.fill(xx+6,yy+8,xx+12,yy+9,0xFFABABAB);g.fill(xx+8,yy+9,xx+10,yy+10,0xFFABABAB);}
            if(x(mouseX)>=xx&&x(mouseX)<xx+18&&y(mouseY)>=yy&&y(mouseY)<yy+18)hovered=icon;
        }
        g.text(font,"物品栏 · 点击添加过滤",17,190,0xFF404040,false);
        for(int i=0;i<36;i++){int xx=17+i%9*18,y=(i<9?260:202+(i/9-1)*18);NetworkScreen.bevel(g,xx,y,18,18,true);
            var stack=minecraft.player.getInventory().getItem(i);if(!stack.isEmpty()){g.item(stack,xx+1,y+1);g.itemDecorations(font,stack,xx+1,y+1);}
            if(x(mouseX)>=xx&&x(mouseX)<xx+18&&y(mouseY)>=y&&y(mouseY)<y+18)hovered=stack;
        }
        g.text(font,font.plainSubstrByWidth(message.isEmpty()?state.get("status").getAsString():message,118),8,290,0xFF433C20,false);
        super.extractRenderState(g,(int)x(mouseX),(int)y(mouseY),delta);g.pose().popMatrix();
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
