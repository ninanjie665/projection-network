package dev.projectionnetwork.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class NetworkButton extends Button {
    NetworkButton(String label,int x,int y,int w,int h,Runnable press) {
        super(x,y,w,h,Component.literal(label),b->press.run(),DEFAULT_NARRATION);
    }
    @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
        boolean lit=active&&(isHoveredOrFocused());
        int x=getX(),y=getY(),w=getWidth(),h=getHeight();
        g.fill(x,y,x+w,y+h,lit?0xFFFFC570:0xFF61717A);
        g.fill(x+1,y+1,x+w-1,y+h-1,lit?0xFF63452D:0xFF26323B);
        var font=Minecraft.getInstance().font;
        g.centeredText(font,getMessage(),x+w/2,y+(h-font.lineHeight)/2+1,active?0xFFFFE4B4:0xFF829098);
    }
}
