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
    private long sequence,pending;
    private int ticks;
    private String message="";
    private boolean closed;
    private static final int W=196;
    private int panelHeight(){return exporter?270:244;}
    private int detailOffset(){return exporter?0:26;}
    private float scale,ox,oy;
    public MachineScreen(String json){super(Component.literal("机器配置"));state=JsonParser.parseString(json).getAsJsonObject();token=state.get("token").getAsString();exporter=state.get("exporter").getAsBoolean();}
    @Override protected void init(){
        clearWidgets();scale=Math.min(1f,Math.min((width-8f)/W,(height-8f)/panelHeight()));ox=(width-W*scale)/2;oy=(height-panelHeight()*scale)/2;
        add("运行："+(state.get("enabled").getAsBoolean()?"开启":"停用"),8,27,88,()->send("enabled",state.get("enabled").getAsBoolean()?0:1));
        add("重新绑定",100,27,88,()->send("bind",0));
        if(exporter){
            add("方向："+direction(state.get("direction").getAsInt()),8,51,88,()->send("direction",(state.get("direction").getAsInt()+1)%6));
            add("清除过滤",100,51,88,()->send("clear",0));
        }
        int y=exporter?75:51;String field=exporter?"limit":"radius";int max=exporter?64:8;
        add("−",8,y,22,()->send(field,Math.max(1,state.get(field).getAsInt()-1)));
        add("+",166,y,22,()->send(field,Math.min(max,state.get(field).getAsInt()+1)));
        add("完成",132,244-detailOffset(),56,this::onClose);
    }
    private void add(String text,int x,int y,int w,Runnable action){addRenderableWidget(Button.builder(Component.literal(text),b->{if(pending==0)action.run();}).bounds(x,y,w,20).build());}
    private void send(String action,int value){
        if(closed||!ClientPlayNetworking.canSend(MachineProtocol.Request.TYPE))return;
        var r=new JsonObject();r.addProperty("token",token);r.addProperty("seq",++sequence);r.addProperty("action",action);r.addProperty("value",value);
        pending=sequence;ticks=0;ClientPlayNetworking.send(new MachineProtocol.Request(r.toString()));
    }
    public void receive(String json){
        var r=JsonParser.parseString(json).getAsJsonObject();if(!token.equals(r.get("token").getAsString()))return;
        if(r.has("closed")){closed=true;message=r.get("message").getAsString();clearWidgets();add("关闭",132,244-detailOffset(),56,this::onClose);pending=0;return;}
        if(r.get("seq").getAsLong()<pending)return;
        pending=0;state=r;String msg=r.get("message").getAsString();if(!msg.isEmpty())message=msg;init();
    }
    @Override public void tick(){if(++ticks>=40&&pending==0&&!closed)send("query",0);if(pending!=0&&ticks>100){pending=0;message="通信超时，请重新打开确认设置";}}
    private static String direction(int ordinal){return new String[]{"下","上","北","南","西","东"}[ordinal];}
    private double x(double x){return (x-ox)/scale;}private double y(double y){return (y-oy)/scale;}
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        var local=new MouseButtonEvent(x(e.x()),y(e.y()),e.buttonInfo());if(super.mouseClicked(local,twice))return true;
        int sx=(int)x(e.x())-17,sy=(int)y(e.y())-160;
        if(exporter&&!closed&&pending==0&&e.button()==1&&sx>=0&&sx<162){
            int slot=sy>=0&&sy<54?9+sy/18*9+sx/18:sy>=58&&sy<76?sx/18:-1;
            if(slot>=0){send("filter",slot);return true;}
        }return false;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){return super.mouseReleased(new MouseButtonEvent(x(e.x()),y(e.y()),e.buttonInfo()));}
    @Override public void mouseMoved(double x,double y){super.mouseMoved(x(x),y(y));}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(0,0,width,height,0xA0101010);g.pose().pushMatrix();g.pose().translate(ox,oy).scale(scale);
        NetworkScreen.bevel(g,0,0,W,panelHeight(),false);
        g.text(font,exporter?"投影网络输出器":"投影网络吸收器",8,10,0xFF404040,false);
        int yy=exporter?81:57;String amount=exporter?"每轮 "+state.get("limit").getAsInt()+" 件":"吸收范围 "+state.get("radius").getAsInt()+" 格";
        g.text(font,amount,(W-font.width(amount))/2,yy,0xFF404040,false);
        if(exporter){
            NetworkScreen.bevel(g,8,101,18,18,true);
            String key=state.get("filter").getAsString();var stack=key.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(key,minecraft.level.registryAccess());
            if(!stack.isEmpty())g.item(stack,9,102);
            g.text(font,font.plainSubstrByWidth(stack.isEmpty()?"任意物品":stack.getHoverName().getString(),154),30,106,0xFF404040,false);
        }else g.text(font,"每10 tick检测，最多64个实体",8,78,0xFF555555,false);
        String network=state.get("network").getAsString();
        int offset=detailOffset();
        g.text(font,"网络 "+(network.length()>20?network.substring(0,20)+"…":network),8,124-offset,0xFF555555,false);
        g.text(font,font.plainSubstrByWidth(state.get("status").getAsString(),180),8,137-offset,0xFF555555,false);
        g.text(font,exporter?"点击背包物品设为过滤（不消耗）":"物品栏",17,149-offset,0xFF404040,false);
        ItemStack hovered=ItemStack.EMPTY;
        for(int i=0;i<36;i++){int xx=17+i%9*18,y=(i<9?218:160+(i/9-1)*18)-offset;NetworkScreen.bevel(g,xx,y,18,18,true);
            var stack=minecraft.player.getInventory().getItem(i);if(!stack.isEmpty()){g.item(stack,xx+1,y+1);g.itemDecorations(font,stack,xx+1,y+1);}
            if(x(mouseX)>=xx&&x(mouseX)<xx+18&&y(mouseY)>=y&&y(mouseY)<y+18)hovered=stack;
        }
        g.text(font,font.plainSubstrByWidth(message,120),8,248-offset,0xFF433C20,false);
        super.extractRenderState(g,(int)x(mouseX),(int)y(mouseY),delta);g.pose().popMatrix();
        if(!hovered.isEmpty())g.setComponentTooltipForNextFrame(font,Screen.getTooltipFromItem(minecraft,hovered),mouseX,mouseY);
        else if(exporter&&x(mouseX)>=8&&x(mouseX)<188&&y(mouseY)>=101&&y(mouseY)<119&&!state.get("filter").getAsString().isEmpty())g.setComponentTooltipForNextFrame(font,Screen.getTooltipFromItem(minecraft,ItemKeys.decode(state.get("filter").getAsString(),minecraft.level.registryAccess())),mouseX,mouseY);
        else if(y(mouseY)>=124-offset&&y(mouseY)<148-offset)g.setTooltipForNextFrame(font,font.split(Component.literal(network+" / "+state.get("status").getAsString()),280),mouseX,mouseY);
        else if(y(mouseY)>=244-offset&&!message.isEmpty())g.setTooltipForNextFrame(font,font.split(Component.literal(message),280),mouseX,mouseY);
    }
    @Override public void removed(){if(!closed)send("close",0);super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}
