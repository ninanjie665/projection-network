package dev.projectionnetwork.client;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import dev.projectionnetwork.network.Protocol;
import dev.projectionnetwork.storage.ItemKeys;
import dev.projectionnetwork.storage.ContainerInteraction;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import java.math.BigInteger;
import java.text.Collator;
import java.util.*;

/** Recipe cells are templates. All item transfers are confirmed by the server. */
public final class NetworkScreen extends AbstractContainerScreen<NetworkViewMenu> {
    private record StockCountTooltip(String text) implements ClientTooltipComponent {
        private static final float SIZE=0.8f;
        public int getWidth(Font font){return (int)Math.ceil(font.width(text)*SIZE);}
        public int getHeight(Font font){return (int)Math.ceil(font.lineHeight*SIZE)+1;}
        public void extractText(GuiGraphicsExtractor g,Font font,int x,int y){
            g.pose().pushMatrix();g.pose().translate(x,y).scale(SIZE);g.text(font,text,0,0,0xFFAAAAAA,false);g.pose().popMatrix();
        }
    }
    private record Row(String key, ItemStack stack, String count, String detail, String recipe, List<String> grid) {}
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
    private String selected="",template="",message="正在连接服务器…",stats="";
    private int craftedMask;
    private boolean incomplete, paused;
    private ItemStack output=ItemStack.EMPTY;
    private boolean recipes,queryDirty;
    private int page,pages=1,ticks,debounce;
    private long pending,sentAt;
    private String pendingAction="";
    private String lastError="";
    private float scale=1,originX,originY;
    private static final int PANEL_WIDTH=184,PANEL_HEIGHT=304;
    public NetworkScreen(){super(new NetworkViewMenu(),Minecraft.getInstance().player.getInventory(),Component.literal("投影网络"),PANEL_WIDTH,PANEL_HEIGHT);menu.screen=this;Arrays.fill(gridStacks,ItemStack.EMPTY);}
    @Override protected void init(){
        String q=search==null?"":search.getValue();
        clearWidgets();actions.clear();tips.clear();
        scale=Math.min(1f,Math.min((width-12f)/(PANEL_WIDTH+56f),(height-8f)/PANEL_HEIGHT));
        originX=(width-PANEL_WIDTH*scale)/2;originY=(height-PANEL_HEIGHT*scale)/2;
        leftPos=(int)originX;topPos=(int)originY;
        search=addRenderableWidget(new EditBox(font,64,8,112,16,Component.literal("搜索名称或ID")));
        search.setMaxLength(100);search.setValue(q);search.setHint(Component.literal("输入以搜索…"));
        search.setResponder(value->{page=0;debounce=6;queryDirty=true;});
        sortButton=button(sortLabel(),-26,31,23,20,()->{savedSort=savedSort.equals("name")?"count":"name";sortButton.setMessage(Component.literal(sortLabel()));changedQuery();},"切换按名称 / 数量排序（全仓库排序后分页）");
        directionButton=button(directionLabel(),-26,54,23,20,()->{savedDescending=!savedDescending;directionButton.setMessage(Component.literal(directionLabel()));changedQuery();},"切换升序 / 降序");
        button("▲",-26,77,23,20,()->page(-1),"上一页；也可在仓库滚动滚轮");
        button("▼",-26,100,23,20,()->page(1),"下一页");
        modeButton=button(recipes?"库":"配",-26,123,23,20,()->{recipes=!recipes;selected="";rows.clear();modeButton.setMessage(Component.literal(recipes?"库":"配"));changedQuery();},"切换库存 / 原版工作台配方");
        button("清空",70,153,34,16,()->{setGrid(Collections.nCopies(9,""));selected="";queryDirty=true;},"清空合成模板，不消耗物品");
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
        craftedMask=0;incomplete=false;
        for(int i=0;i<9;i++){gridKeys[i]=keys.get(i);gridStacks[i]=keys.get(i).isEmpty()?ItemStack.EMPTY:ItemKeys.decode(keys.get(i),minecraft.level.registryAccess());}output=ItemStack.EMPTY;
    }
    public Rect2i panelBounds(){return new Rect2i((int)originX,(int)originY,(int)Math.ceil(PANEL_WIDTH*scale),(int)Math.ceil(PANEL_HEIGHT*scale));}
    public Rect2i toolbarBounds(){return new Rect2i((int)(originX-28*scale),(int)(originY+29*scale),(int)Math.ceil(27*scale),(int)Math.ceil(116*scale));}
    public boolean canAcceptRecipe(){return pending==0||pendingAction.equals("query");}
    public void acceptRecipe(String recipeId){
        if(!canAcceptRecipe())throw new IllegalStateException("请等待当前存取完成");
        var extra=new JsonObject();extra.addProperty("recipe",recipeId);send("template",extra);
    }
    public ItemStack hoveredItem(double mouseX,double mouseY){
        double x=lx(mouseX),y=ly(mouseY);
        if(in(x,y,8,27,162,108)){int i=(int)(y-27)/18*9+(int)(x-8)/18;return i<rows.size()?rows.get(i).stack:ItemStack.EMPTY;}
        if(in(x,y,8,153,54,54))return gridStacks[(int)(y-153)/18*3+(int)(x-8)/18];
        if(in(x,y,112,166,26,26))return output;
        int slot=in(x,y,8,222,162,54)?9+(int)(y-222)/18*9+(int)(x-8)/18:in(x,y,8,280,162,18)?(int)(x-8)/18:-1;
        return slot<0?ItemStack.EMPTY:minecraft.player.getInventory().getItem(slot);
    }
    private void send(String action){send(action,null);}
    private void send(String action,JsonObject extras){
        if(paused)return;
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
            if(r.has("paused")&&r.get("paused").getAsBoolean())paused=true;
            if(r.has("error")){if(!paused&&!status.equals(lastError))minecraft.player.sendSystemMessage(Component.literal(status));lastError=status;}else lastError="";
            if(r.has("error"))return;
            if(r.has("template")){var keys=new ArrayList<String>();r.getAsJsonArray("template").forEach(k->keys.add(k.getAsString()));setGrid(keys);craftedMask=r.get("crafted").getAsInt();incomplete=r.get("incomplete").getAsBoolean();queryDirty=false;}else if(queryDirty)return;
            page=r.get("page").getAsInt();pages=r.get("pages").getAsInt();
            stats=r.get("types").getAsString()+" 种  "+(page+1)+"/"+pages+" 页  "+(savedSort.equals("name")?"名称":"数量")+(savedDescending?"↓":"↑");
            rows.clear();for(var v:r.getAsJsonArray("rows")){var row=v.getAsJsonObject();var grid=new ArrayList<String>();
                if(row.has("grid"))for(var key:row.getAsJsonArray("grid"))grid.add(key.getAsString());
                rows.add(new Row(row.get("key").getAsString(),ItemKeys.decode(row.get("item").getAsString(),minecraft.level.registryAccess()),row.get("count").getAsString(),row.get("detail").getAsString(),row.has("recipe")?row.get("recipe").getAsString():"",grid));}
            String key=r.has("gridOutput")?r.get("gridOutput").getAsString():"";
            output=incomplete||key.isEmpty()?ItemStack.EMPTY:ItemKeys.decode(key,minecraft.level.registryAccess()).copyWithCount(r.get("gridOutputCount").getAsInt());
        }catch(RuntimeException e){pending=0;message="数据解析失败："+e.getMessage();}
    }
    @Override protected void containerTick(){
        ticks++;if(debounce>0)debounce--;if(pending!=0&&System.currentTimeMillis()-sentAt>5000){pending=0;message="通信超时：结果未知，请查询库存；不会自动重试存取";}
        flushDrag();
        if(!paused&&pending==0&&((queryDirty&&debounce==0)||ticks%40==0))send("query");
    }
    private double lx(double x){return (x-originX)/scale;}private double ly(double y){return (y-originY)/scale;}
    private MouseButtonEvent local(MouseButtonEvent e){return new MouseButtonEvent(lx(e.x()),ly(e.y()),e.buttonInfo());}
    private static boolean in(double x,double y,int a,int b,int w,int h){return x>=a&&x<a+w&&y>=b&&y<b+h;}
    private final Set<Integer> visitedDragSlots=new HashSet<>();
    private final Map<Integer,String> deposits=new LinkedHashMap<>();
    private boolean depositing;
    private double lastDragX,lastDragY;
    private static int inventorySlot(double x,double y){
        if(in(x,y,8,222,162,54))return 9+(int)(y-222)/18*9+(int)(x-8)/18;
        return in(x,y,8,280,162,18)?(int)(x-8)/18:-1;
    }
    private void collectDrag(double x,double y){
        int slot=inventorySlot(x,y);
        if(slot<0||!visitedDragSlots.add(slot))return;
        var stack=minecraft.player.getInventory().getItem(slot);
        if(!stack.isEmpty())deposits.putIfAbsent(slot,ContainerInteraction.token(stack,minecraft.level.registryAccess()));
    }
    private void flushDrag(){
        if(deposits.isEmpty()||pending!=0||paused)return;
        var slots=new JsonObject();deposits.forEach((i,token)->slots.addProperty(i.toString(),token));
        var extra=new JsonObject();extra.add("slots",slots);deposits.clear();send("drag_deposit",extra);
    }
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
        double x=lx(e.x()),y=ly(e.y());
        for(var child:children())if(child.mouseClicked(local(e),twice)){setFocused(child);if(e.button()==1)setDragging(true);return true;}
        setFocused(null);
        if(e.button()==1 && (e.hasShiftDown() || minecraft.hasShiftDown()) && inventorySlot(x,y)>=0 && minecraft.player.inventoryMenu.getCarried().isEmpty()){
            depositing=true;lastDragX=x;lastDragY=y;visitedDragSlots.clear();collectDrag(x,y);flushDrag();return true;
        }
        if(pending!=0&&!pendingAction.equals("query"))return false;if(e.button()!=1&&e.button()!=3)return false;
        if(in(x,y,8,27,162,108)){int i=(int)(y-27)/18*9+(int)(x-8)/18;
            String key="";if(i<rows.size()){var row=rows.get(i);key=row.key;selected=key;template=key;
                // Alt-click copies a recipe template without transferring physical items.
                if(e.hasAltDown()&&!row.grid.isEmpty()){acceptRecipe(row.recipe);return true;}
            }
            click("network",-1,key,e);return true;
        }
        if(in(x,y,8,153,54,54)){int i=(int)(y-153)/18*3+(int)(x-8)/18;
            var held=minecraft.player.inventoryMenu.getCarried();
            craftedMask=0;incomplete=false;
            gridKeys[i]=e.button()==3?"":held.isEmpty()?template:ItemKeys.of(held,minecraft.level.registryAccess());
            gridStacks[i]=gridKeys[i].isEmpty()?ItemStack.EMPTY:ItemKeys.decode(gridKeys[i],minecraft.level.registryAccess());
            output=ItemStack.EMPTY;queryDirty=true;message="模板不消耗持物；材料取自网络，右键清空";return true;
        }
        if(in(x,y,112,166,26,26)){if(!output.isEmpty())click("output",-1,"",e);return true;}
        int slot=-1;if(in(x,y,8,222,162,54))slot=9+(int)(y-222)/18*9+(int)(x-8)/18;else if(in(x,y,8,280,162,18))slot=(int)(x-8)/18;
        if(slot>=0){click("inventory",slot,"",e);return true;}
        if(in(x,y,173,27,7,108)){page=Math.clamp((int)((y-27)*pages/108),0,pages-1);queryDirty=true;return true;}return false;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){if(depositing){depositing=false;flushDrag();return true;}setDragging(false);return getFocused()!=null&&getFocused().mouseReleased(local(e));}
    @Override public boolean mouseDragged(MouseButtonEvent e,double x,double y){
        if(depositing){
            if(e.button()!=1||!(e.hasShiftDown()||minecraft.hasShiftDown())){depositing=false;return false;}
            double endX=lx(e.x()),endY=ly(e.y());
            int steps=Math.max(1,(int)Math.ceil(Math.max(Math.abs(endX-lastDragX),Math.abs(endY-lastDragY))/6));
            for(int i=1;i<=steps;i++)collectDrag(lastDragX+(endX-lastDragX)*i/steps,lastDragY+(endY-lastDragY)*i/steps);
            lastDragX=endX;lastDragY=endY;return true;
        }
        return getFocused()!=null&&getFocused().mouseDragged(local(e),x/scale,y/scale);}
    @Override public void mouseMoved(double x,double y){super.mouseMoved(lx(x),ly(y));}
    @Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical){
        double x=lx(mx),y=ly(my);
        if(vertical==0)return false;
        boolean warehouse=in(x,y,8,27,162,108);
        int direction=ScrollSettings.transfer(warehouse,vertical);
        if(direction!=0&&!recipes&&minecraft.player.inventoryMenu.getCarried().isEmpty()){
            int slot=in(x,y,8,222,162,54)?9+(int)(y-222)/18*9+(int)(x-8)/18:in(x,y,8,280,162,18)?(int)(x-8)/18:-1;
            var item=hoveredItem(mx,my);
            if((slot>=0||warehouse)&&!item.isEmpty()){
                if(!canAcceptRecipe())return true;
                var extra=new JsonObject();extra.addProperty("key",ItemKeys.of(item,minecraft.level.registryAccess()));
                boolean deposit=direction>0;
                if(deposit && slot<0){
                    for(int i=0;i<36;i++)if(ItemStack.isSameItemSameComponents(minecraft.player.getInventory().getItem(i),item)){slot=i;break;}
                }
                extra.addProperty("slot",slot);extra.addProperty("n",1);
                if(deposit){if(slot>=0)send("deposit_slot",extra);}else send("wheel_take",extra);
                return true;
            }
        }
        if(in(x,y,8,27,172,108)){page(vertical>0?-1:1);return true;}return false;
    }
    @Override public boolean keyPressed(KeyEvent e){if(e.key()==InputConstants.KEY_ESCAPE){onClose();return true;}return getFocused()!=null&&getFocused().keyPressed(e);}
    @Override public void onClose(){minecraft.gui.setScreen(null);}
    static void bevel(GuiGraphicsExtractor g,int x,int y,int w,int h,boolean inset){
        g.fill(x,y,x+w,y+h,inset?0xFF8B8B8B:0xFFC6C6C6);int light=inset?0xFF373737:0xFFFFFFFF,dark=inset?0xFFFFFFFF:0xFF555555;
        g.fill(x,y,x+w,y+1,light);g.fill(x,y,x+1,y+h,light);g.fill(x,y+h-1,x+w,y+h,dark);g.fill(x+w-1,y,x+w,y+h,dark);
    }
    private void item(GuiGraphicsExtractor g,ItemStack stack,int x,int y,String count){
        item(g,stack,x,y,count,1f);
    }
    private void item(GuiGraphicsExtractor g,ItemStack stack,int x,int y,String count,float countScale){
        if(stack.isEmpty())return;g.item(stack,x,y);
        if(count!=null&&(!count.equals("1")||countScale<1f)){String label=compact(count);float s=Math.min(countScale,18f/Math.max(1,font.width(label)));
            g.pose().pushMatrix();g.pose().translate(x+17,y+17-font.lineHeight*s).scale(s);g.text(font,label,-font.width(label),0,0xFFFFFFFF);g.pose().popMatrix();
        }else g.itemDecorations(font,stack,x,y);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(0,0,width,height,0xA0101010);double mx=lx(mouseX),my=ly(mouseY);List<Component> tooltip=null;String hoveredCount=null;
        g.pose().pushMatrix();g.pose().translate(originX,originY).scale(scale);g.fill(-2,-2,PANEL_WIDTH+2,PANEL_HEIGHT+2,0xFF181818);bevel(g,0,0,PANEL_WIDTH,PANEL_HEIGHT,false);
        g.text(font,recipes?"物品目录":"投影网络",8,11,0xFF404040,false);
        for(int i=0;i<Protocol.PAGE_SIZE;i++){int x=8+i%9*18,y=27+i/9*18;bevel(g,x,y,18,18,true);
            if(i<rows.size()){var row=rows.get(i);if(row.key.equals(selected))g.fill(x+1,y+1,x+17,y+17,0xFFB6C8E5);item(g,row.stack,x+1,y+1,row.count,0.65f);
                if(in(mx,my,x,y,18,18)){g.fill(x+1,y+1,x+17,y+17,0x40FFFFFF);tooltip=Screen.getTooltipFromItem(minecraft,row.stack);hoveredCount=row.count;}}}
        bevel(g,173,27,7,108,true);int thumb=pages<=1?104:Math.max(8,104/pages),ty=29+(pages<=1?0:page*(104-thumb)/(pages-1));bevel(g,175,ty,3,thumb,false);
        g.text(font,font.plainSubstrByWidth(paused?"仓库暂停 · 请核对世界备份":stats,168),8,138,0xFF404040,false);
        for(int i=0;i<9;i++){int x=8+i%3*18,y=153+i/3*18;bevel(g,x,y,18,18,true);if((craftedMask&(1<<i))!=0)g.fill(x+1,y+1,x+17,y+17,0xFF74B0BD);item(g,gridStacks[i],x+1,y+1,null);
            if(in(mx,my,x,y,18,18)&&!gridStacks[i].isEmpty())tooltip=Screen.getTooltipFromItem(minecraft,gridStacks[i]);}
        g.fill(77,178,95,183,0xFF8B8B8B);for(int i=0;i<8;i++)g.fill(94+i,173+i,95+i,188-i,0xFF8B8B8B);
        bevel(g,112,166,26,26,true);item(g,output,117,171,Integer.toString(output.getCount()));
        if(in(mx,my,112,166,26,26)&&!output.isEmpty())tooltip=Screen.getTooltipFromItem(minecraft,output);
        g.text(font,craftedMask!=0?"蓝格：可合成":"缺货自动补齐",70,199,0xFF666666,false);g.text(font,"物品栏",8,211,0xFF404040,false);
        for(int i=0;i<36;i++){int x=8+i%9*18,y=i<9?280:222+(i/9-1)*18;bevel(g,x,y,18,18,true);var stack=minecraft.player.getInventory().getItem(i);item(g,stack,x+1,y+1,null);
            if(in(mx,my,x,y,18,18)&&!stack.isEmpty())tooltip=Screen.getTooltipFromItem(minecraft,stack);}
        search.extractRenderState(g,(int)mx,(int)my,delta);for(var button:actions)button.extractRenderState(g,(int)mx,(int)my,delta);for(var tip:tips.entrySet())if(tip.getKey().isMouseOver(mx,my))tooltip=List.of(Component.literal(tip.getValue()));
        g.pose().popMatrix();
        // Viewers inject their foreground drawing into this vanilla hook. The presentation menu
        // has no carried stack; draw the real inventory cursor ourselves after their overlay.
        super.extractCarriedItem(g,mouseX,mouseY);
        var carried=minecraft.player.inventoryMenu.getCarried();
        if(!carried.isEmpty()){g.item(carried,mouseX-8,mouseY-8);g.itemDecorations(font,carried,mouseX-8,mouseY-8);return;}
        if(tooltip!=null&&hoveredCount!=null){
            var lines=new ArrayList<ClientTooltipComponent>();tooltip.forEach(line->lines.add(ClientTooltipComponent.create(line.getVisualOrderText())));
            // Wrap very large exact integers without shortening or losing any digits.
            String countText="库存数量："+hoveredCount;int maxWidth=Math.max(32,Math.min(240,width-24));
            int start=0;while(start<countText.length()){int end=start+1;while(end<countText.length()&&font.width(countText.substring(start,end+1))*StockCountTooltip.SIZE<=maxWidth)end++;
                lines.add(new StockCountTooltip(countText.substring(start,end)));start=end;}
            g.nextStratum();g.tooltip(font,lines,mouseX,mouseY,DefaultTooltipPositioner.INSTANCE,null,true);
        }else if(tooltip!=null)g.setComponentTooltipForNextFrame(font,tooltip,mouseX,mouseY);
    }
    @Override public void removed(){
        // Do not call AbstractContainerScreen.removed: this is not a physical server menu.
        if(minecraft.player!=null&&minecraft.player.containerMenu==minecraft.player.inventoryMenu&&ClientPlayNetworking.canSend(Protocol.Close.TYPE))
            ClientPlayNetworking.send(new Protocol.Close());
    }
    @Override public boolean isPauseScreen(){return false;}
    private static String compact(String number){
        BigInteger n=new BigInteger(number);if(n.compareTo(BigInteger.valueOf(1000))<0)return number;String[] units={"","k","M","G","T","P","E"};int group=(number.length()-1)/3;
        if(group>=units.length)return number.charAt(0)+"e"+(number.length()-1);int whole=number.length()-group*3;return number.substring(0,whole)+(number.charAt(whole)!='0'?"."+number.charAt(whole):"")+units[group];
    }
}
