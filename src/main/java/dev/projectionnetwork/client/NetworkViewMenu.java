package dev.projectionnetwork.client;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** Client presentation handle for recipe viewers, never installed as player.containerMenu.
 * Physical items remain in the vanilla inventoryMenu and use the existing server protocol. */
public final class NetworkViewMenu extends AbstractContainerMenu {
    public NetworkScreen screen;
    public NetworkViewMenu(){super(null,0);}
    @Override public ItemStack quickMoveStack(Player player,int slot){return ItemStack.EMPTY;}
    @Override public boolean stillValid(Player player){return player.isAlive();}
}
