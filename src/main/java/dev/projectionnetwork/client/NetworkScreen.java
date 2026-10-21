package dev.projectionnetwork.client;

import com.google.gson.*;
import dev.projectionnetwork.network.Protocol;
import dev.projectionnetwork.storage.ItemKeys;
import dev.projectionnetwork.storage.ContainerInteraction;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import java.math.BigInteger;
import java.text.Collator;
import java.util.*;

/** Recipe cells are templates. All item transfers are confirmed by the server. */
public final class NetworkScreen extends Screen {
    private record Row(String key, ItemStack stack, String count, String detail, List<String> grid) {}
    private static long sequence;
    private static String savedSort="name";
    private static boolean savedDescending;
    private final List<Row> rows=new ArrayList<>();
    private final List<Button> actions=new ArrayList<>();
    private final Map<Button,String> tips=new LinkedHashMap<>();
    private final String[] gridKeys={"","","","","","","","",""};
    private final ItemStack[] gridStacks=new ItemStack[9];
    private final List<Integer> nameOrder=new ArrayList<>();
    private final Map<Integer,String> localNames=new HashMap<>();
    private EditBox search;
    private Button sortButton,directionButton,modeButton;
    private String selected="",template="",message="正在连接服务器…",network="未绑定",stats="";
    private ItemStack output=ItemStack.EMPTY;
    private boolean recipes,queryDirty;
    private int page,pages=1,ticks,debounce;
    private long pending,sentAt;
    private String pendingAction="";
    private float scale=1,originX,originY;
    private static final int PANEL_WIDTH=212,PANEL_HEIGHT=350;
    public NetworkScreen(){super(Component.literal("投影网络"));Arrays.fill(gridStacks,ItemStack.EMPTY);}
    @Override protected void init(){
        String q=search==null?"":search.getValue();
        clearWidgets();actions.clear();tips.clear();
        scale=Math.min(1f,Math.min((width-12f)/(PANEL_WIDTH+30f),(height-8f)/PANEL_HEIGHT));
        originX=(width-(PANEL_WIDTH+28)*scale)/2+28*scale;originY=(height-PANEL_HEIGHT*scale)/2;
        search=addRenderableWidget(new EditBox(font,72,8,130,16,Component.literal("搜索名称或ID")));
        search.setMaxLength(100);search.setValue(q);search.setHint(Component.literal("输入以搜索…"));
        search.setResponder(value->{page=0;debounce=6;queryDirty=true;});
        sortButton=button(sortLabel(),-26,31,23,20,()->{savedSort=savedSort.equals("name")?"count":"name";sortButton.setMessage(Component.literal(sortLabel()));changedQuery();},"切换按名称 / 数量排序（全仓库排序后分页）");
        directionButton=button(directionLabel(),-26,54,23,20,()->{savedDescending=!savedDescending;directionButton.setMessage(Component.literal(directionLabel()));changedQuery();},"切换升序 / 降序");
        button("▲",-26,77,23,20,()->page(-1),"上一页；也可在仓库滚动滚轮");
        button("▼",-26,100,23,20,()->page(1),"下一页");
        modeButton=button(recipes?"库":"配",-26,123,23,20,()->{recipes=!recipes;selected="";rows.clear();modeButton.setMessage(Component.literal(recipes?"库":"配"));changedQuery();},"切换库存 / 原版工作台配方");
        button("清空",88,166,34,16,()->{setGrid(Collections.nCopies(9,""));selected="";queryDirty=true;},"清空合成模板，不消耗物品");
        if(localNames.isEmpty()){
            for(var item:BuiltInRegistries.ITEM)localNames.put(BuiltInRegistries.ITEM.getId(item),item.getDefaultInstance().getHoverName().getString());
            nameOrder.addAll(localNames.keySet());var collator=Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
            nameOrder.sort(Comparator.<Integer,String>comparing(localNames::get,collator).thenComparingInt(Integer::intValue));
        }
        queryDirty=true;
    }
    private String sortLabel(){return savedSort.equals("name")?"名":"量";}
    private String directionLabel(){return savedDescending?"↓":"↑";}
    private Button button(String label,int x,int y,int w,int h,Runnable run,String tip){
        var b=addRenderableWidget(Button.builder(Component.literal(label),unused->run.run()).bounds(x,y,w,h).build());actions.add(b);tips.put(b,tip);return b;
    }
    private void changedQuery(){page=0;queryDirty=true;debounce=0;}
    private void page(int delta){page=Math.clamp(page+delta,0,pages-1);queryDirty=true;}
    private void setGrid(List<String> keys){
        for(int i=0;i<9;i++){gridKeys[i]=keys.get(i);gridStacks[i]=keys.get(i).isEmpty()?ItemStack.EMPTY:ItemKeys.decode(keys.get(i),minecraft.level.registryAccess());}output=ItemStack.EMPTY;
    }
    private void send(String action){send(action,null);}
    private void send(String action,JsonObject extras){
        if(pending!=0&&!(pendingAction.equals("query")&&!action.equals("query"))){message="请等待服务器确认当前操作";return;}
        if(!ClientPlayNetworking.canSend(Protocol.Request.TYPE)){message="通信失败：服务器未安装匹配模组";return;}
        var req=new JsonObject();req.addProperty("seq",++sequence);req.addProperty("action",action);
        req.addProperty("q",search.getValue());req.addProperty("page",page);req.addProperty("recipes",recipes);
        req.addProperty("key",selected);req.addProperty("sort",savedSort);req.addProperty("descending",savedDescending);
        var order=new JsonArray();if(savedSort.equals("name"))nameOrder.forEach(order::add);req.add("nameOrder",order);
        var matches=new JsonArray();String q=search.getValue().strip().toLowerCase(Locale.ROOT);
        if(!q.isEmpty())localNames.forEach((id,name)->{if(name.toLowerCase(Locale.ROOT).contains(q))matches.add(id);});req.add("nameMatches",matches);
        var grid=new JsonArray();for(String key:gridKeys)grid.add(key);req.add("grid",grid);
        if(extras!=null)extras.entrySet().forEach(e->req.add(e.getKey(),e.getValue()));
        if(req.toString().length()>32700){req.remove("nameOrder");req.remove("nameMatches");}
        if(req.toString().length()>32700){message="请求的物品组件过大，请减少模板/批量项目后重试";return;}
        pending=sequence;pendingAction=action;sentAt=System.currentTimeMillis();queryDirty=false;if(!action.equals("query"))message="等待服务器确认…";
        ClientPlayNetworking.send(new Protocol.Request(req.toString()));
    }
    public void receive(String json){
        try{var r=JsonParser.parseString(json).getAsJsonObject();if(r.get("seq").getAsLong()!=pending)return;pending=0;
            String status=r.get("message").getAsString();if(!status.equals("已同步")||message.startsWith("正在")||message.startsWith("通信"))message=status;
            if(r.has("error")||queryDirty)return;
            network=r.get("network").getAsString();page=r.get("page").getAsInt();pages=r.get("pages").getAsInt();
            stats=r.get("types").getAsString()+" 种  "+(page+1)+"/"+pages+" 页  "+(savedSort.equals("name")?"名称":"数量")+(savedDescending?"↓":"↑");
            rows.clear();for(var v:r.getAsJsonArray("rows")){var row=v.getAsJsonObject();var grid=new ArrayList<String>();
                if(row.has("grid"))for(var key:row.getAsJsonArray("grid"))grid.add(key.getAsString());
                rows.add(new Row(row.get("key").getAsString(),ItemKeys.decode(row.get("item").getAsString(),minecraft.level.registryAccess()),row.get("count").getAsString(),row.get("detail").getAsString(),grid));}
            String key=r.has("gridOutput")?r.get("gridOutput").getAsString():"";
            output=key.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(key,minecraft.level.registryAccess()).copyWithCount(r.get("gridOutputCount").getAsInt());
        }catch(RuntimeException e){pending=0;message="数据解析失败："+e.getMessage();}
    }
    @Override public void tick(){
        ticks++;if(debounce>0)debounce--;if(pending!=0&&System.currentTimeMillis()-sentAt>5000){pending=0;message="通信超时：结果未知，请查询库存；不会自动重试存取";}
        if(pending==0&&((queryDirty&&debounce==0)||ticks%40==0))send("query");
    }
    private double lx(double x){return (x-originX)/scale;}private double ly(double y){return (y-originY)/scale;}
    private MouseButtonEvent local(MouseButtonEvent e){return new MouseButtonEvent(lx(e.x()),ly(e.y()),e.buttonInfo());}
    private static boolean in(double x,double y,int a,int b,int w,int h){return x>=a&&x<a+w&&y>=b&&y<b+h;}
    private void click(String area,int slot,String key,MouseButtonEvent event){
        var extra=new JsonObject();extra.addProperty("area",area);extra.addProperty("slot",slot);extra.addProperty("key",key);
        extra.addProperty("button",event.button()==3?1:0);extra.addProperty("shift",event.hasShiftDown());
        try{
            extra.addProperty("cursor",ContainerInteraction.token(minecraft.player.inventoryMenu.getCarried(),minecraft.level.registryAccess()));
            if(slot>=0)extra.addProperty("slotToken",ContainerInteraction.token(minecraft.player.getInventory().getItem(slot),minecraft.level.registryAccess()));
            send("click",extra);
        }catch(RuntimeException ex){message=ex.getMessage();}
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        double x=lx(e.x()),y=ly(e.y());if(super.mouseClicked(local(e),twice))return true;
        if(pending!=0&&!pendingAction.equals("query"))return false;if(e.button()!=1&&e.button()!=3)return false;
        if(in(x,y,10,27,180,120)){int i=(int)(y-27)/20*9+(int)(x-10)/20;
            String key="";if(i<rows.size()){var row=rows.get(i);key=row.key;selected=key;template=key;
                // Alt-click copies a recipe template without transferring physical items.
                if(e.hasAltDown()&&!row.grid.isEmpty()){setGrid(row.grid);queryDirty=true;message="已填入配方模板；点击结果格拿取";return true;}
            }
            click("network",-1,key,e);return true;
        }
        if(in(x,y,28,166,54,54)){int i=(int)(y-166)/18*3+(int)(x-28)/18;
            var held=minecraft.player.inventoryMenu.getCarried();
            gridKeys[i]=e.button()==3?"":held.isEmpty()?template:ItemKeys.of(held,minecraft.level.registryAccess());
            gridStacks[i]=gridKeys[i].isEmpty()?ItemStack.EMPTY:ItemKeys.decode(gridKeys[i],minecraft.level.registryAccess());
            output=ItemStack.EMPTY;queryDirty=true;message="模板不消耗持物；材料取自网络，右键清空";return true;
        }
        if(in(x,y,119,185,28,28)){if(!output.isEmpty())click("output",-1,"",e);return true;}
        int slot=-1;if(in(x,y,24,242,162,54))slot=9+(int)(y-242)/18*9+(int)(x-24)/18;else if(in(x,y,24,300,162,18))slot=(int)(x-24)/18;
        if(slot>=0){click("inventory",slot,"",e);return true;}
        if(in(x,y,194,27,9,120)){page=Math.clamp((int)((y-27)*pages/120),0,pages-1);queryDirty=true;return true;}return false;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){return super.mouseReleased(local(e));}
    @Override public boolean mouseDragged(MouseButtonEvent e,double x,double y){return super.mouseDragged(local(e),x/scale,y/scale);}
    @Override public void mouseMoved(double x,double y){super.mouseMoved(lx(x),ly(y));}
    @Override public boolean mouseScrolled(double x,double y,double a,double b){if(in(lx(x),ly(y),10,27,194,120)&&pending==0){page(b>0?-1:1);return true;}return super.mouseScrolled(lx(x),ly(y),a,b);}
    private static void bevel(GuiGraphicsExtractor g,int x,int y,int w,int h,boolean inset){
        g.fill(x,y,x+w,y+h,inset?0xFF8B8B8B:0xFFC6C6C6);int light=inset?0xFF373737:0xFFFFFFFF,dark=inset?0xFFFFFFFF:0xFF555555;
        g.fill(x,y,x+w,y+1,light);g.fill(x,y,x+1,y+h,light);g.fill(x,y+h-1,x+w,y+h,dark);g.fill(x+w-1,y,x+w,y+h,dark);
    }
    private void item(GuiGraphicsExtractor g,ItemStack stack,int x,int y,String count){
        if(stack.isEmpty())return;g.item(stack,x,y);
        if(count!=null&&!count.equals("1")){String label=compact(count);float s=Math.min(1f,18f/Math.max(1,font.width(label)));
            g.pose().pushMatrix();g.pose().translate(x+17,y+10).scale(s);g.text(font,label,-font.width(label),0,0xFFFFFFFF);g.pose().popMatrix();
        }else g.itemDecorations(font,stack,x,y);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(0,0,width,height,0xA0101010);double mx=lx(mouseX),my=ly(mouseY);List<Component> tooltip=null;
        g.pose().pushMatrix();g.pose().translate(originX,originY).scale(scale);g.fill(-2,-2,PANEL_WIDTH+2,PANEL_HEIGHT+2,0xFF181818);bevel(g,0,0,PANEL_WIDTH,PANEL_HEIGHT,false);
        g.text(font,recipes?"物品目录":"投影网络",10,11,0xFF404040,false);
        for(int i=0;i<Protocol.PAGE_SIZE;i++){int x=10+i%9*20,y=27+i/9*20;bevel(g,x,y,20,20,true);
            if(i<rows.size()){var row=rows.get(i);if(row.key.equals(selected))g.fill(x+1,y+1,x+19,y+19,0xFFB6C8E5);item(g,row.stack,x+2,y+2,row.count);
                if(in(mx,my,x,y,20,20)){g.fill(x+1,y+1,x+19,y+19,0x40FFFFFF);tooltip=new ArrayList<>(Screen.getTooltipFromItem(minecraft,row.stack));tooltip.add(Component.literal("库存数量："+row.count));tooltip.add(Component.literal(row.detail));tooltip.add(Component.literal("左键取一组，右键取半组；持物点击存入；Shift 快速转移"));if(!row.grid.isEmpty())tooltip.add(Component.literal("Alt + 左键填入3×3模板"));}}}
        bevel(g,194,27,9,120,true);int thumb=pages<=1?116:Math.max(8,116/pages),ty=29+(pages<=1?0:page*(116-thumb)/(pages-1));bevel(g,196,ty,5,thumb,false);
        g.text(font,font.plainSubstrByWidth(stats,194),10,150,0xFF404040,false);
        for(int i=0;i<9;i++){int x=28+i%3*18,y=166+i/3*18;bevel(g,x,y,18,18,true);item(g,gridStacks[i],x+1,y+1,null);
            if(in(mx,my,x,y,18,18))tooltip=List.of(Component.literal(gridStacks[i].isEmpty()?"合成模板：点击设置；右键清空":gridStacks[i].getHoverName().getString()+"（模板，不占用物品）"));}
        g.fill(88,196,106,201,0xFF8B8B8B);for(int i=0;i<8;i++)g.fill(105+i,191+i,106+i,206-i,0xFF8B8B8B);
        bevel(g,119,185,28,28,true);item(g,output,125,191,Integer.toString(output.getCount()));
        if(in(mx,my,119,185,28,28)&&!output.isEmpty()){tooltip=new ArrayList<>(Screen.getTooltipFromItem(minecraft,output));tooltip.add(Component.literal("左键取一次产量，右键取1件；Shift 送入背包"));}
        g.text(font,"缺货自动补齐",88,220,0xFF666666,false);g.text(font,"物品栏",24,231,0xFF404040,false);
        for(int i=0;i<36;i++){int x=24+i%9*18,y=i<9?300:242+(i/9-1)*18;bevel(g,x,y,18,18,true);var stack=minecraft.player.getInventory().getItem(i);item(g,stack,x+1,y+1,null);
            if(in(mx,my,x,y,18,18)&&!stack.isEmpty()){tooltip=new ArrayList<>(Screen.getTooltipFromItem(minecraft,stack));tooltip.add(Component.literal("左键拿放 / 交换；右键拆半 / 放1件；Shift 存入网络"));}}
        g.text(font,font.plainSubstrByWidth(message,192),10,323,0xFF433C20,false);
        g.text(font,"网络 "+(network.length()>12?network.substring(0,12)+"…":network)+(pending!=0?"  同步中":""),10,338,0xFF666666,false);
        super.extractRenderState(g,(int)mx,(int)my,delta);for(var tip:tips.entrySet())if(tip.getKey().isMouseOver(mx,my))tooltip=List.of(Component.literal(tip.getValue()));
        g.pose().popMatrix();
        var carried=minecraft.player.inventoryMenu.getCarried();
        if(!carried.isEmpty()){g.item(carried,mouseX-8,mouseY-8);g.itemDecorations(font,carried,mouseX-8,mouseY-8);return;}
        if(in(mx,my,10,321,192,15))g.setTooltipForNextFrame(font,font.split(Component.literal(message),280),mouseX,mouseY);
        else if(tooltip!=null)g.setComponentTooltipForNextFrame(font,tooltip,mouseX,mouseY);
    }
    @Override public void removed(){
        super.removed();
        if(minecraft.player!=null&&minecraft.player.containerMenu==minecraft.player.inventoryMenu&&ClientPlayNetworking.canSend(Protocol.Close.TYPE))
            ClientPlayNetworking.send(new Protocol.Close());
    }
    @Override public boolean isPauseScreen(){return false;}
    private static String compact(String number){
        BigInteger n=new BigInteger(number);if(n.compareTo(BigInteger.valueOf(1000))<0)return number;String[] units={"","k","M","G","T","P","E"};int group=(number.length()-1)/3;
        if(group>=units.length)return number.charAt(0)+"e"+(number.length()-1);int whole=number.length()-group*3;return number.substring(0,whole)+(whole==1?"."+number.charAt(whole):"")+units[group];
    }
}
