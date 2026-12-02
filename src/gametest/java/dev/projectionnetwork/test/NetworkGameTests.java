package dev.projectionnetwork.test;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.crafting.CraftingService;
import dev.projectionnetwork.crafting.GridCraftingService;
import dev.projectionnetwork.machine.*;
import dev.projectionnetwork.storage.*;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import java.math.BigInteger;
import java.util.*;

public class NetworkGameTests {
    @GameTest(maxTicks=60) public void networkTotemProtectsOnce(GameTestHelper helper){
        var level=helper.getLevel();var p=helper.makeMockServerPlayerInLevel();p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var n=NetworkRepository.get(level.getServer()).createOrBind(p.getUUID());
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        add(helper,n,Items.TOTEM_OF_UNDYING,1);
        p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new ItemStack(ProjectionNetwork.NETWORK_TOTEM));
        p.hurtServer(level,p.damageSources().generic(),1000);
        check(p.isAlive()&&p.getHealth()==1&&p.getOffhandItem().is(ProjectionNetwork.NETWORK_TOTEM),"Network totem did not rescue the player");
        check(dev.projectionnetwork.gear.NetworkGear.totems(p,n).count().signum()==0,"Totem was not debited");
        helper.runAfterDelay(25,()->{p.hurtServer(level,p.damageSources().generic(),2000);
            check(!p.isAlive(),"Empty network protected player");helper.succeed();});
    }
    @GameTest public void networkAmmunitionThroughVanillaWeapons(GameTestHelper helper){
        var level=helper.getLevel();var p=helper.makeMockServerPlayerInLevel();p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var n=NetworkRepository.get(level.getServer()).createOrBind(p.getUUID());
        String key=ItemKeys.of(new ItemStack(Items.SPECTRAL_ARROW),p.registryAccess());
        add(helper,n,Items.SPECTRAL_ARROW,5);
        var bag=new ItemStack(ProjectionNetwork.QUIVER);dev.projectionnetwork.gear.NetworkGear.select(bag,key);p.getInventory().setItem(12,bag);
        var enchant=level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.INFINITY);
        int expected=5;
        for(boolean infinite:new boolean[]{false,true})for(var type:List.of(Items.BOW,Items.CROSSBOW)){
            var weapon=new ItemStack(type);if(infinite)weapon.enchant(enchant,1);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,weapon);
            if(type==Items.BOW){
                check(!type.releaseUsing(weapon,level,p,type.getUseDuration(weapon,p)),"Uncharged bow fired");
                check(type.releaseUsing(weapon,level,p,type.getUseDuration(weapon,p)-25),"Bow failed with network arrows");
            }else{
                type.onUseTick(level,p,weapon,type.getUseDuration(weapon,p)-40);
                check(CrossbowItem.isCharged(weapon),"Crossbow failed with network arrows");
                var ammo=weapon.get(DataComponents.CHARGED_PROJECTILES).itemCopies().findFirst().orElseThrow();
                check(ammo.is(Items.SPECTRAL_ARROW)&&ammo.has(DataComponents.INTANGIBLE_PROJECTILE)==infinite,"Charged arrow type/pickup incorrect");
            }
            if(!infinite)expected--;
            check(n.inventory().count(key).intValueExact()==expected,"Wrong network ammunition consumption");
        }
        check(FlowRates.rates(n,FlowRates.now()).isEmpty(),"Gear use counted as machine output");helper.succeed();
    }
    @GameTest(padding=12) public void absorberTakesEveryNearbyStackInOneCycle(GameTestHelper helper){
        var level=helper.getLevel();var n=fresh(helper);var pos=helper.absolutePos(new BlockPos(1,2,1));
        while(Math.floorMod(level.getGameTime()+pos.asLong(),10)!=0)pos=pos.above();
        level.setBlockAndUpdate(pos,ProjectionNetwork.ABSORBER.defaultBlockState());
        var machine=(MachineEntity)level.getBlockEntity(pos);machine.owner=n.owner();machine.network=n.id();
        var entities=new ArrayList<ItemEntity>();long expected=0;
        for(int i=0;i<193;i++){int count=1+i%64;expected+=count;
            var entity=new ItemEntity(level,pos.getX()+0.5,pos.getY()+1.5,pos.getZ()+0.5,new ItemStack(Items.GOLD_INGOT,count));
            entity.setNoGravity(true);entity.setDeltaMovement(0,0,0);level.addFreshEntity(entity);entities.add(entity);
        }
        var outside=new ItemEntity(level,pos.getX()+machine.radius+2.5,pos.getY()+0.5,pos.getZ()+0.5,new ItemStack(Items.GOLD_INGOT,7));level.addFreshEntity(outside);
        MachineEntity.tick(level,pos,level.getBlockState(pos),machine);
        check(entities.stream().noneMatch(ItemEntity::isAlive),"Absorber left nearby entities after one cycle");
        check(n.inventory().count(ItemKeys.of(new ItemStack(Items.GOLD_INGOT),level.registryAccess())).equals(BigInteger.valueOf(expected)),"Unlimited absorption lost/duplicated stack counts");
        check(outside.isAlive(),"Absorber ignored configured radius");helper.succeed();
    }
    @GameTest public void recipeTemplatesSelectStockWithoutConsumingIt(GameTestHelper helper){
        var level=helper.getLevel();var n=fresh(helper);add(helper,n,Items.SPRUCE_PLANKS,4);add(helper,n,Items.OAK_LOG,1);
        var before=n.inventory().snapshot();long revision=n.inventory().revision();
        var grid=dev.projectionnetwork.crafting.RecipeTemplateService.select(level,n,"minecraft:crafting_table");
        for(int i=0;i<9;i++){boolean occupied=i==0||i==1||i==3||i==4;check(occupied?!grid.get(i).isEmpty()&&ItemKeys.decode(grid.get(i),level.registryAccess()).is(Items.SPRUCE_PLANKS):grid.get(i).isEmpty(),"Shaped transfer did not preserve layout / choose stocked alternative");}
        check(GridCraftingService.previewOutput(level,grid).is(Items.CRAFTING_TABLE),"Transferred template has wrong output");
        var shapeless=dev.projectionnetwork.crafting.RecipeTemplateService.select(level,n,"minecraft:oak_planks");
        check(shapeless.stream().filter(k->!k.isEmpty()).count()==1&&GridCraftingService.previewOutput(level,shapeless).is(Items.OAK_PLANKS),"Shapeless template incorrect");
        for(String id:List.of("minecraft:does_not_exist","minecraft:iron_ingot_from_smelting_iron_ore")){boolean rejected=false;try{dev.projectionnetwork.crafting.RecipeTemplateService.select(level,n,id);}catch(IllegalArgumentException expected){rejected=true;}check(rejected,"Invalid/noncrafting recipe accepted");}
        check(before.equals(n.inventory().snapshot())&&revision==n.inventory().revision(),"Template selection mutated stock");
        GridCraftingService.craft(level,NetworkRepository.get(level.getServer()),n,grid,1,false);
        check(n.inventory().count(ItemKeys.of(new ItemStack(Items.SPRUCE_PLANKS),level.registryAccess())).signum()==0,"Craft did not debit chosen alternative");helper.succeed();
    }
    @GameTest public void schematicMaterialsShareStockAndPlacementRefundsIngredients(GameTestHelper helper){
        var level=helper.getLevel();
        var player=helper.makeMockServerPlayerInLevel();
        var network=NetworkRepository.get(level.getServer()).createOrBind(player.getUUID());
        add(helper,network,Items.HOPPER,3);
        add(helper,network,Items.CHEST,5);
        add(helper,network,Items.IRON_INGOT,25);
        var before=network.inventory().snapshot();
        String hopper=ItemKeys.of(new ItemStack(Items.HOPPER),level.registryAccess());
        String ironBlock=ItemKeys.of(new ItemStack(Items.IRON_BLOCK),level.registryAccess());
        var needs=new LinkedHashMap<String,Integer>();
        needs.put(hopper,12);
        needs.put(ironBlock,3);
        var plan=dev.projectionnetwork.crafting.MaterialBudget.plan(level,network,needs);
        check(plan.get(hopper).stocked()==3 && plan.get(hopper).craftable()==5,"Expected 3 stocked and 5 craftable hoppers: "+plan);
        check(plan.get(ironBlock).craftable()==0,"Shared iron counted twice");
        check(network.inventory().snapshot().equals(before),"Preview altered stock");
        for(int i=0;i<3;i++)dev.projectionnetwork.placement.PlacementDebit.take(player,hopper).finish();
        var ingredients=network.inventory().snapshot();
        dev.projectionnetwork.placement.PlacementDebit.take(player,hopper).refund();
        check(network.inventory().snapshot().equals(ingredients),"Rejected hopper did not refund raw ingredients");
        for(int i=0;i<5;i++)dev.projectionnetwork.placement.PlacementDebit.take(player,hopper).finish();
        check(dev.projectionnetwork.placement.PlacementDebit.take(player,hopper)==null,"Ninth hopper should be unavailable");
        helper.succeed();
    }
    @GameTest public void partialRecursiveTemplate(GameTestHelper helper){
        var level=helper.getLevel();var network=fresh(helper);
        add(helper,network,Items.IRON_INGOT,1);
        add(helper,network,Items.IRON_NUGGET,18);
        var before=network.inventory().snapshot();
        var plan=dev.projectionnetwork.crafting.RecipeTemplateService.plan(level,network,"minecraft:iron_block");
        check(plan.incomplete()&&Integer.bitCount(plan.crafted())==2,"Two recursively craftable slots expected");
        check(plan.keys().stream().filter(k->!k.isEmpty()).count()==3,"Shortfall must leave six blanks");
        check(network.inventory().snapshot().equals(before),"Template spent real ingredients");
        helper.succeed();
    }
    @GameTest public void flowWindowAndCoreConsumption(GameTestHelper helper){
        var level=helper.getLevel();var player=helper.makeMockServerPlayerInLevel();
        var hand=net.minecraft.world.InteractionHand.OFF_HAND;
        player.setItemInHand(hand,new ItemStack(ProjectionNetwork.CORE));
        ProjectionNetwork.CORE.use(level,player,hand);
        check(player.getItemInHand(hand).isEmpty(),"Used core remained in offhand");
        var n=NetworkRepository.get(level.getServer()).bound(player.getUUID());
        var iron=new ItemStack(Items.IRON_INGOT);
        dev.projectionnetwork.storage.FlowRates.record(n,100,iron,1000,true);
        dev.projectionnetwork.storage.FlowRates.record(n,101,iron,14,false);
        var counts=dev.projectionnetwork.storage.FlowRates.rates(n,119).values().iterator().next();
        check(counts[0]==1000&&counts[1]==14,"Input/output rates were netted");
        check(dev.projectionnetwork.storage.FlowRates.rates(n,121).isEmpty(),"Expired rates retained");
        helper.succeed();
    }
    @GameTest public void unavailableRecipeTemplateDoesNotCreateMaterials(GameTestHelper helper){
        var level=helper.getLevel();var n=fresh(helper);var grid=dev.projectionnetwork.crafting.RecipeTemplateService.select(level,n,"minecraft:diamond_block");
        check(grid.size()==9&&grid.stream().allMatch(String::isEmpty),"Unavailable ingredients must be blank");
        boolean rejected=false;try{GridCraftingService.craft(level,NetworkRepository.get(level.getServer()),n,grid,1,false);}catch(IllegalArgumentException expected){rejected=true;}
        check(rejected&&n.inventory().snapshot().isEmpty(),"Missing materials created stock");helper.succeed();
    }
    @GameTest public void machineConfigurationPermissionsBoundsAndPersistence(GameTestHelper helper){
        var level=helper.getLevel();var p=helper.makeMockServerPlayerInLevel();
        var pos=helper.absolutePos(new BlockPos(1,2,1));
        p.teleportTo(level,pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5,Set.of(),0,0,true);
        var n=NetworkRepository.get(level.getServer()).createOrBind(p.getUUID());
        level.setBlockAndUpdate(pos,ProjectionNetwork.EXPORTER.defaultBlockState());
        var m=(MachineEntity)level.getBlockEntity(pos);m.owner=p.getUUID();
        var filter=new ItemStack(Items.DIAMOND,7);filter.set(DataComponents.CUSTOM_NAME,Component.literal("exact filter"));p.getInventory().setItem(4,filter);
        dev.projectionnetwork.network.MachineProtocol.configure(p,m,"bind",0);
        dev.projectionnetwork.network.MachineProtocol.configure(p,m,"filter",4);
        dev.projectionnetwork.network.MachineProtocol.configure(p,m,"limit",3);
        dev.projectionnetwork.network.MachineProtocol.configure(p,m,"direction",Direction.EAST.ordinal());
        dev.projectionnetwork.network.MachineProtocol.configure(p,m,"enabled",0);
        check(m.network.equals(n.id())&&!m.enabled&&m.outputLimit==3&&p.getInventory().getItem(4).getCount()==7,"Configuration consumed items or failed");
        check(m.filters[0].equals(ItemKeys.of(filter,p.registryAccess())),"Filter lost exact components");
        check(!m.accepts(m.filters[0]),"Blacklist accepted listed item");
        dev.projectionnetwork.network.MachineProtocol.configure(p,m,"mode",1);
        check(m.accepts(m.filters[0])&&!m.accepts(ItemKeys.of(new ItemStack(Items.STONE),p.registryAccess())),"Whitelist ignored components");
        var saved=m.saveWithFullMetadata(level.registryAccess());
        var loaded=(MachineEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos,m.getBlockState(),saved,level.registryAccess());
        check(loaded!=null&&loaded.whitelist&&!loaded.enabled&&loaded.outputLimit==3&&loaded.owner.equals(p.getUUID())&&loaded.network.equals(n.id())&&java.util.Arrays.equals(loaded.filters,m.filters),"Machine configuration not persisted");
        for(int value:new int[]{-1,0,65}){boolean rejected=false;try{dev.projectionnetwork.network.MachineProtocol.configure(p,m,"limit",value);}catch(IllegalArgumentException expected){rejected=true;}check(rejected&&m.outputLimit==3,"Invalid limit accepted");}
        var owner=m.owner;m.owner=UUID.randomUUID();boolean rejected=false;
        try{dev.projectionnetwork.network.MachineProtocol.configure(p,m,"enabled",1);}catch(IllegalStateException expected){rejected=true;}
        check(rejected&&!m.enabled,"Foreign configuration accepted");m.owner=owner;
        p.teleportTo(level,pos.getX()+30,pos.getY(),pos.getZ(),Set.of(),0,0,true);rejected=false;
        try{dev.projectionnetwork.network.MachineProtocol.configure(p,m,"clear",0);}catch(IllegalStateException expected){rejected=true;}
        check(rejected&&m.filters[0]!=null,"Remote configuration accepted");helper.succeed();
    }
    @GameTest(maxTicks=100,padding=10) public void machineEnabledRangeAndOutputLimit(GameTestHelper helper){
        var level=helper.getLevel();var n=fresh(helper);add(helper,n,Items.EMERALD,20);add(helper,n,Items.DIAMOND,8);
        var pos=helper.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,ProjectionNetwork.EXPORTER.defaultBlockState().setValue(MachineBlock.FACING,Direction.EAST));
        level.setBlockAndUpdate(pos.east(),Blocks.BARREL.defaultBlockState());
        var m=(MachineEntity)level.getBlockEntity(pos);m.owner=n.owner();m.network=n.id();m.enabled=false;m.outputLimit=3;m.whitelist=true;m.filters[0]=ItemKeys.of(new ItemStack(Items.EMERALD),level.registryAccess());
        var aPos=pos.offset(0,0,5);level.setBlockAndUpdate(aPos,ProjectionNetwork.ABSORBER.defaultBlockState());
        var a=(MachineEntity)level.getBlockEntity(aPos);a.owner=n.owner();a.network=n.id();a.radius=1;
        var entity=new ItemEntity(level,aPos.getX()+3.5,aPos.getY()+0.5,aPos.getZ()+0.5,new ItemStack(Items.IRON_INGOT,5));entity.setNoGravity(true);entity.setDeltaMovement(0,0,0);level.addFreshEntity(entity);
        helper.runAfterDelay(15,()->{
            check(((Container)level.getBlockEntity(pos.east())).isEmpty(),"Disabled exporter moved stock");check(entity.isAlive(),"Absorber ignored configured radius");
            m.enabled=true;a.radius=4;
        });
        helper.runAfterDelay(25,()->{
            m.enabled=false;
            var barrel=(Container)level.getBlockEntity(pos.east());check(barrel.getItem(0).is(Items.EMERALD)&&barrel.getItem(0).getCount()==3,"Output limit/filter incorrect");
        });
        helper.runAfterDelay(35,()->{check(!entity.isAlive(),"Expanded absorber radius not applied");var stock=NetworkRepository.get(level.getServer()).bound(n.owner()).inventory();
            check(stock.count(ItemKeys.of(new ItemStack(Items.EMERALD),level.registryAccess())).equals(BigInteger.valueOf(17)),"Limited export debit incorrect");
            check(stock.count(ItemKeys.of(new ItemStack(Items.DIAMOND),level.registryAccess())).equals(BigInteger.valueOf(8)),"Filter exported another item");
            check(stock.count(ItemKeys.of(new ItemStack(Items.IRON_INGOT),level.registryAccess())).equals(BigInteger.valueOf(5)),"Range transfer count incorrect");helper.succeed();});
    }
    @GameTest public void allModItemsHaveWorkingCraftingRecipes(GameTestHelper helper){
        var repo=NetworkRepository.get(helper.getLevel().getServer());var n=fresh(helper);
        add(helper,n,Items.IRON_INGOT,64);add(helper,n,Items.REDSTONE,16);add(helper,n,Items.DIAMOND,2);add(helper,n,Items.ENDER_PEARL,3);add(helper,n,Items.HOPPER,3);add(helper,n,Items.PISTON,1);
        var crafting=new CraftingService(helper.getLevel());
        for(var item:List.of(ProjectionNetwork.CORE,ProjectionNetwork.ABSORBER.asItem(),ProjectionNetwork.EXPORTER.asItem())){
            var recipe=crafting.recipes().stream().filter(r->r.output().is(item)).findFirst().orElseThrow();
            check(crafting.craft(repo,n,recipe.id(),1,false,false).crafts()==1,"Mod recipe failed");
            check(n.inventory().count(ItemKeys.of(new ItemStack(item),helper.getLevel().registryAccess())).equals(BigInteger.ONE),"Mod recipe output missing");
        }helper.succeed();
    }
    private static void cursorClick(net.minecraft.server.level.ServerPlayer p,NetworkRepository repo,int slot,boolean right,boolean shift){
        ContainerInteraction.validate(p,ContainerInteraction.token(p.inventoryMenu.getCarried(),p.registryAccess()));
        ContainerInteraction.inventory(p,repo,slot,right,shift,ContainerInteraction.token(p.getInventory().getItem(slot),p.registryAccess()));
    }
    @GameTest public void containerCursorConservesItemsAndRejectsStaleState(GameTestHelper helper){
        var repo=NetworkRepository.get(helper.getLevel().getServer());var p=helper.makeMockServerPlayerInLevel();var n=repo.createOrBind(p.getUUID());
        n.inventory().restore(Map.of());for(int i=0;i<36;i++)p.getInventory().setItem(i,ItemStack.EMPTY);p.inventoryMenu.setCarried(ItemStack.EMPTY);
        p.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,33));
        cursorClick(p,repo,0,true,false);check(p.inventoryMenu.getCarried().getCount()==17&&p.getInventory().getItem(0).getCount()==16,"Right pickup must split rounded up");
        cursorClick(p,repo,1,true,false);check(p.getInventory().getItem(1).getCount()==1&&p.inventoryMenu.getCarried().getCount()==16,"Right place must move one");
        cursorClick(p,repo,0,false,false);check(p.getInventory().getItem(0).getCount()==32&&p.inventoryMenu.getCarried().isEmpty(),"Left merge did not conserve count");
        p.getInventory().setItem(2,new ItemStack(Items.DIAMOND,2));cursorClick(p,repo,0,false,false);cursorClick(p,repo,2,false,false);
        check(p.inventoryMenu.getCarried().is(Items.DIAMOND)&&p.getInventory().getItem(2).getCount()==32,"Vanilla swap failed");cursorClick(p,repo,0,false,false);
        boolean rejected=false;try{ContainerInteraction.validate(p,"stale");}catch(IllegalStateException expected){rejected=true;}check(rejected,"Stale cursor accepted");
        rejected=false;try{ContainerInteraction.inventory(p,repo,2,false,true,"stale");}catch(IllegalStateException expected){rejected=true;}check(rejected&&n.inventory().snapshot().isEmpty(),"Stale slot mutated stock");
        cursorClick(p,repo,2,false,true);String iron=ItemKeys.of(new ItemStack(Items.IRON_INGOT),p.registryAccess());
        check(n.inventory().count(iron).equals(BigInteger.valueOf(32)),"Shift deposit failed");
        ContainerInteraction.network(p,repo,iron,true,false,List.of(),false);check(p.inventoryMenu.getCarried().getCount()==16,"Network right pickup not half stack");
        ContainerInteraction.network(p,repo,"",true,false,List.of(),false);check(n.inventory().count(iron).equals(BigInteger.valueOf(17))&&p.inventoryMenu.getCarried().getCount()==15,"Network right deposit not one");
        ContainerInteraction.network(p,repo,"",false,false,List.of(),false);
        check(n.inventory().count(iron).equals(BigInteger.valueOf(32))&&p.inventoryMenu.getCarried().isEmpty(),"Network left deposit not full cursor");
        ContainerInteraction.network(p,repo,iron,false,false,List.of(),false);p.doCloseContainer();
        int total=0;for(int i=0;i<36;i++)if(p.getInventory().getItem(i).is(Items.IRON_INGOT))total+=p.getInventory().getItem(i).getCount();
        check(total==33&&p.inventoryMenu.getCarried().isEmpty(),"Close lost cursor items");helper.succeed();
    }
    @GameTest public void cursorDemandCraftingRollbackAndFullInventory(GameTestHelper helper){
        var repo=NetworkRepository.get(helper.getLevel().getServer());var p=helper.makeMockServerPlayerInLevel();var n=repo.createOrBind(p.getUUID());
        n.inventory().restore(Map.of());for(int i=0;i<36;i++)p.getInventory().setItem(i,ItemStack.EMPTY);p.inventoryMenu.setCarried(ItemStack.EMPTY);
        add(helper,n,Items.OAK_LOG,2);String plank=ItemKeys.of(new ItemStack(Items.OAK_PLANKS),p.registryAccess()),log=ItemKeys.of(new ItemStack(Items.OAK_LOG),p.registryAccess());
        ContainerInteraction.network(p,repo,plank,true,false,List.of(),false);
        check(p.inventoryMenu.getCarried().getCount()==1&&n.inventory().count(plank).equals(BigInteger.valueOf(3)),"Zero-stock right click did not craft one and retain surplus");
        check(n.inventory().count(log).equals(BigInteger.ONE),"Demand recipe consumed extra logs");
        var grid=new ArrayList<>(Collections.nCopies(9,""));grid.set(0,log);
        ContainerInteraction.network(p,repo,"",false,false,grid,true);
        check(p.inventoryMenu.getCarried().getCount()==5&&n.inventory().count(plank).equals(BigInteger.valueOf(3))&&n.inventory().count(log).signum()==0,"Result cursor merge or shortfall crafting incorrect");
        var before=n.inventory().snapshot();boolean failed=false;try{ContainerInteraction.network(p,repo,"",false,false,grid,true);}catch(RuntimeException expected){failed=true;}
        check(failed&&before.equals(n.inventory().snapshot())&&p.inventoryMenu.getCarried().getCount()==5,"Failure partially committed cursor or materials");
        p.inventoryMenu.setCarried(ItemStack.EMPTY);n.inventory().restore(Map.of());add(helper,n,Items.OAK_LOG,2);
        for(int i=0;i<36;i++)p.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));before=n.inventory().snapshot();
        ContainerInteraction.network(p,repo,plank,false,true,List.of(),false);check(before.equals(n.inventory().snapshot()),"Full backpack shift craft consumed materials");
        ContainerInteraction.network(p,repo,plank,false,false,List.of(),false);check(p.inventoryMenu.getCarried().getCount()==4,"Cursor pickup wrongly requires backpack room");
        p.getInventory().setItem(0,new ItemStack(Items.OAK_PLANKS,63));cursorClick(p,repo,0,false,false);
        check(p.getInventory().getItem(0).getCount()==64&&p.inventoryMenu.getCarried().getCount()==3,"Partial slot merge lost cursor overflow");helper.succeed();
    }
    private static void check(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
    @GameTest public void fullBackpackCloseReturnsCursorAsWorldDrop(GameTestHelper helper){
        var repo=NetworkRepository.get(helper.getLevel().getServer());var p=helper.makeMockServerPlayerInLevel();repo.createOrBind(p.getUUID());
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var pos=helper.absolutePos(new BlockPos(0,2,0));p.teleportTo(helper.getLevel(),pos.getX()+0.5,pos.getY(),pos.getZ()+0.5,Set.of(),0,0,true);
        for(int i=0;i<36;i++)p.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));
        var held=new ItemStack(Items.EMERALD,7);held.set(DataComponents.CUSTOM_NAME,Component.literal("cursor close regression"));p.inventoryMenu.setCarried(held.copy());
        ContainerInteraction.validate(p,ContainerInteraction.token(held,p.registryAccess()));
        ContainerInteraction.close(p);ContainerInteraction.close(p);
        int dropped=helper.getLevel().getEntitiesOfClass(ItemEntity.class,p.getBoundingBox().inflate(5)).stream().map(ItemEntity::getItem)
                .filter(s->ItemStack.isSameItemSameComponents(s,held)).mapToInt(ItemStack::getCount).sum();
        check(dropped==7&&p.inventoryMenu.getCarried().isEmpty(),"Full backpack close count mismatch: dropped="+dropped+" carried="+p.inventoryMenu.getCarried()+"");helper.succeed();
    }
    @GameTest public void playerDeathSettlesActiveCursorBeforeLoot(GameTestHelper helper){
        var repo=NetworkRepository.get(helper.getLevel().getServer());var p=helper.makeMockServerPlayerInLevel();repo.createOrBind(p.getUUID());
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var pos=helper.absolutePos(new BlockPos(0,2,0));p.teleportTo(helper.getLevel(),pos.getX()+0.5,pos.getY(),pos.getZ()+0.5,Set.of(),0,0,true);for(int i=0;i<36;i++)p.getInventory().setItem(i,ItemStack.EMPTY);
        var held=new ItemStack(Items.EMERALD,5);held.set(DataComponents.CUSTOM_NAME,Component.literal("cursor death regression"));p.inventoryMenu.setCarried(held.copy());
        ContainerInteraction.validate(p,ContainerInteraction.token(held,p.registryAccess()));
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.hurtServer(helper.getLevel(),p.damageSources().genericKill(),1000);
        int dropped=helper.getLevel().getEntitiesOfClass(ItemEntity.class,p.getBoundingBox().inflate(5)).stream().map(ItemEntity::getItem)
                .filter(s->ItemStack.isSameItemSameComponents(s,held)).mapToInt(ItemStack::getCount).sum();
        int retained=0;for(int i=0;i<36;i++)if(ItemStack.isSameItemSameComponents(p.getInventory().getItem(i),held))retained+=p.getInventory().getItem(i).getCount();
        check(!p.isAlive()&&p.inventoryMenu.getCarried().isEmpty()&&dropped+retained==5,"Death count mismatch: alive="+p.isAlive()+" dropped="+dropped+" retained="+retained+" carried="+p.inventoryMenu.getCarried()+"");helper.succeed();
    }
    private static NetworkRepository.Network fresh(GameTestHelper helper) { return NetworkRepository.get(helper.getLevel().getServer()).createOrBind(UUID.randomUUID()); }
    private static void add(GameTestHelper helper, NetworkRepository.Network network, Item item, int count) {
        try (var tx = network.inventory().begin()) { tx.add(ItemKeys.of(new ItemStack(item), helper.getLevel().registryAccess()), BigInteger.valueOf(count)); tx.commit(); }
    }
    @GameTest public void componentIdentityAndBigNumbers(GameTestHelper helper) {
        var n = fresh(helper); var registry = helper.getLevel().registryAccess();
        var a = new ItemStack(Items.DIAMOND_SWORD); var b = a.copy(); b.setDamageValue(7);
        var c = a.copy(); c.set(DataComponents.CUSTOM_NAME, Component.literal("Persistent name"));
        var ka = ItemKeys.of(a,registry); var kb = ItemKeys.of(b,registry); var kc = ItemKeys.of(c,registry);
        check(!ka.equals(kb) && !ka.equals(kc), "Components merged");
        check(ItemStack.isSameItemSameComponents(c, ItemKeys.decode(kc,registry)), "Round trip lost components");
        try (var tx=n.inventory().begin()) { tx.add(ka,BigInteger.TEN.pow(80)); tx.add(kb,BigInteger.ONE); tx.commit(); }
        var repository = NetworkRepository.get(helper.getLevel().getServer()); repository.changed(); repository.save();
        NetworkRepository.close(helper.getLevel().getServer());
        var loaded = NetworkRepository.get(helper.getLevel().getServer()).bound(n.owner());
        check(loaded.id().equals(n.id()), "UUID changed after disk reload");
        check(loaded.inventory().count(ka).equals(BigInteger.TEN.pow(80)), "Huge count not persisted");
        for (var level : helper.getLevel().getServer().getAllLevels()) check(NetworkRepository.get(level.getServer()).bound(n.owner()) == loaded, "Dimension has a copy");
        helper.succeed();
    }
    @GameTest public void recursiveCraftingAndRollback(GameTestHelper helper) {
        var repository=NetworkRepository.get(helper.getLevel().getServer()); var n=fresh(helper);
        add(helper,n,Items.OAK_LOG,4);
        var service=new CraftingService(helper.getLevel());
        String table=service.recipes().stream().filter(r -> r.output().is(Items.CRAFTING_TABLE)).findFirst().orElseThrow().id();
        var result=service.craft(repository,n,table,2,true,false);
        check(result.crafts()==2,"Recursive table crafting failed: "+result.message());
        String key=ItemKeys.of(new ItemStack(Items.CRAFTING_TABLE),helper.getLevel().registryAccess());
        check(n.inventory().count(key).equals(BigInteger.TWO),"Craft results missing");
        var before=n.inventory().snapshot();
        service.craft(repository,n,table,256,true,false);
        check(before.equals(n.inventory().snapshot()),"Failed craft consumed stock");
        service.craft(repository,n,table,1,true,true);
        check(before.equals(n.inventory().snapshot()),"Preview mutated stock");
        helper.succeed();
    }
    @GameTest public void compressionAndDecompression(GameTestHelper helper) {
        var repository=NetworkRepository.get(helper.getLevel().getServer()); var n=fresh(helper); add(helper,n,Items.IRON_INGOT,18);
        var service=new CraftingService(helper.getLevel());
        var compress=service.recipes().stream().filter(r -> r.output().is(Items.IRON_BLOCK)).findFirst().orElseThrow();
        check(service.craft(repository,n,compress.id(),2,false,false).crafts()==2,"Compression failed");
        var split=service.recipes().stream().filter(r -> r.output().is(Items.IRON_INGOT) && r.output().getCount()==9).findFirst().orElseThrow();
        service.craft(repository,n,split.id(),2,false,false);
        check(n.inventory().count(ItemKeys.of(new ItemStack(Items.IRON_INGOT),helper.getLevel().registryAccess())).equals(BigInteger.valueOf(18)),"Compression did not conserve items");
        helper.succeed();
    }
    @GameTest public void cakeReturnsBuckets(GameTestHelper helper) {
        var repository=NetworkRepository.get(helper.getLevel().getServer()); var n=fresh(helper);
        add(helper,n,Items.MILK_BUCKET,3); add(helper,n,Items.SUGAR,2); add(helper,n,Items.EGG,1); add(helper,n,Items.WHEAT,3);
        var service=new CraftingService(helper.getLevel()); var cake=service.recipes().stream().filter(r -> r.output().is(Items.CAKE)).findFirst().orElseThrow();
        service.craft(repository,n,cake.id(),1,false,false);
        check(n.inventory().count(ItemKeys.of(new ItemStack(Items.BUCKET),helper.getLevel().registryAccess())).equals(BigInteger.valueOf(3)),"Remainders lost"); helper.succeed();
    }
    @GameTest public void dynamicRepairRecipePreservesOutputComponents(GameTestHelper helper) {
        var repo=NetworkRepository.get(helper.getLevel().getServer()); var n=fresh(helper); var registry=helper.getLevel().registryAccess();
        var a=new ItemStack(Items.IRON_PICKAXE); a.setDamageValue(200);
        var b=new ItemStack(Items.IRON_PICKAXE); b.setDamageValue(190);
        String ka=ItemKeys.of(a,registry), kb=ItemKeys.of(b,registry);
        try(var tx=n.inventory().begin()) { tx.add(ka,BigInteger.ONE); tx.add(kb,BigInteger.ONE); tx.commit(); }
        var grid=Arrays.asList(ka,kb,"","","","","","","");
        var before=n.inventory().snapshot();
        GridCraftingService.craft(helper.getLevel(),repo,n,grid,1,true);
        check(before.equals(n.inventory().snapshot()),"Dynamic preview consumed ingredients");
        String result=GridCraftingService.craft(helper.getLevel(),repo,n,grid,1,false);
        check(n.inventory().snapshot().size()==1,"Repair did not consume both tools: "+result);
        var repaired=ItemKeys.decode(n.inventory().snapshot().keySet().iterator().next(),registry);
        check(repaired.is(Items.IRON_PICKAXE)&&repaired.getDamageValue()<190,"Repair output damage is incorrect"); helper.succeed();
    }
    @GameTest public void permissionsRepeatBindingAndPlayerInventory(GameTestHelper helper) {
        var repo=NetworkRepository.get(helper.getLevel().getServer());
        var player=helper.makeMockServerPlayerInLevel(); var n=repo.createOrBind(player.getUUID());
        check(repo.createOrBind(player.getUUID()).id().equals(n.id()),"Repeated core use created a network");
        boolean denied=false; try { repo.authorized(n.id(),UUID.randomUUID()); } catch(IllegalStateException expected) { denied=true; }
        check(denied,"Foreign network access permitted");
        player.getInventory().setSelectedSlot(0); player.getInventory().setItem(0,new ItemStack(Items.GOLD_INGOT,64));
        check(InventoryService.deposit(player,repo,false)==64,"Player deposit count wrong");
        for(int i=0;i<36;i++)player.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));
        String gold=ItemKeys.of(new ItemStack(Items.GOLD_INGOT),player.registryAccess());
        check(InventoryService.withdraw(player,repo,gold,BigInteger.valueOf(64))==0,"Full player inventory accepted items");
        player.getInventory().setItem(0,new ItemStack(Items.GOLD_INGOT,61));
        check(InventoryService.withdraw(player,repo,gold,BigInteger.valueOf(64))==3,"Partial withdrawal not respected");
        check(n.inventory().count(gold).equals(BigInteger.valueOf(61)),"Unreceived items deducted"); helper.succeed();
    }
    @GameTest public void demandCraftingUsesStockThenOnlyShortfall(GameTestHelper helper) {
        var repo=NetworkRepository.get(helper.getLevel().getServer());var player=helper.makeMockServerPlayerInLevel();var n=repo.createOrBind(player.getUUID());
        for(int i=0;i<36;i++)player.getInventory().setItem(i,ItemStack.EMPTY);n.inventory().restore(Map.of());
        String log=ItemKeys.of(new ItemStack(Items.OAK_LOG),player.registryAccess()),plank=ItemKeys.of(new ItemStack(Items.OAK_PLANKS),player.registryAccess());
        add(helper,n,Items.OAK_LOG,2);add(helper,n,Items.OAK_PLANKS,1);
        var request=new InventoryService.Delivery(plank,BigInteger.valueOf(3),"",List.of());
        InventoryService.fulfill(player,repo,List.of(request));
        check(n.inventory().count(log).equals(BigInteger.ONE),"Demand crafting consumed extra logs");
        check(n.inventory().count(plank).equals(BigInteger.TWO),"Craft batch surplus was not stored");
        check(player.getInventory().getItem(0).is(Items.OAK_PLANKS)&&player.getInventory().getItem(0).getCount()==3,"Requested quantity not delivered");
        InventoryService.fulfill(player,repo,List.of(new InventoryService.Delivery(plank,BigInteger.TWO,"",List.of())));
        check(n.inventory().count(log).equals(BigInteger.ONE),"Existing stock triggered unnecessary crafting");
        var before=n.inventory().snapshot();int carried=player.getInventory().getItem(0).getCount();boolean rejected=false;
        try{InventoryService.fulfill(player,repo,List.of(new InventoryService.Delivery(plank,BigInteger.valueOf(100),"",List.of())));}catch(RuntimeException expected){rejected=true;}
        check(rejected&&before.equals(n.inventory().snapshot()),"Insufficient materials partially consumed network stock");
        check(player.getInventory().getItem(0).getCount()==carried,"Failed plan partially delivered items");
        for(int i=0;i<36;i++)player.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));
        InventoryService.fulfill(player,repo,List.of(request));check(before.equals(n.inventory().snapshot()),"Full backpack caused unnecessary crafting");helper.succeed();
    }
    @GameTest public void demandQueueSharesIntermediatesAndRollsBackAllGoals(GameTestHelper helper) {
        var repo=NetworkRepository.get(helper.getLevel().getServer());var player=helper.makeMockServerPlayerInLevel();var n=repo.createOrBind(player.getUUID());
        for(int i=0;i<36;i++)player.getInventory().setItem(i,ItemStack.EMPTY);n.inventory().restore(Map.of());add(helper,n,Items.OAK_LOG,2);
        String table=ItemKeys.of(new ItemStack(Items.CRAFTING_TABLE),player.registryAccess()),stick=ItemKeys.of(new ItemStack(Items.STICK),player.registryAccess());
        InventoryService.fulfill(player,repo,List.of(new InventoryService.Delivery(table,BigInteger.ONE,"",List.of()),new InventoryService.Delivery(stick,BigInteger.valueOf(4),"",List.of())));
        check(player.getInventory().getItem(0).is(Items.CRAFTING_TABLE),"Recursive table not delivered");
        check(player.getInventory().getItem(1).is(Items.STICK)&&player.getInventory().getItem(1).getCount()==4,"Shared intermediate sticks not delivered");
        var before=n.inventory().snapshot();boolean rejected=false;
        try{InventoryService.fulfill(player,repo,List.of(new InventoryService.Delivery(stick,BigInteger.ONE,"",List.of()),new InventoryService.Delivery(table,BigInteger.valueOf(20),"",List.of())));}catch(RuntimeException expected){rejected=true;}
        check(rejected&&before.equals(n.inventory().snapshot()),"Failed second target left first target committed");
        check(player.getInventory().getItem(1).getCount()==4,"Failed queue partially delivered");helper.succeed();
    }
    @GameTest public void recoveryGuardAndDamagedDataRefuseEmptyRecovery(GameTestHelper helper) throws Exception {
        var server=helper.getLevel().getServer();var repo=NetworkRepository.get(server);var n=fresh(helper);add(helper,n,Items.NETHERITE_INGOT,7);repo.changed();
        NetworkRepository.close(server);
        var dir=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("projection-network");
        var marker=dir.resolve("session-active.json");var data=dir.resolve("networks.json");String original=java.nio.file.Files.readString(data);
        try{
            java.nio.file.Files.writeString(marker,"simulated unclean shutdown");
            var paused=NetworkRepository.get(server);check(!paused.available(),"Unclean shutdown was silently accepted");
            check(paused==NetworkRepository.get(server),"Paused repository was repeatedly reinitialized");
            boolean refused=false;try{paused.createOrBind(UUID.randomUUID());}catch(IllegalStateException expected){refused=true;}
            check(refused,"Paused storage allowed creation of empty replacement network");
            refused=false;try{paused.bound(n.owner());}catch(IllegalStateException expected){refused=true;}
            check(refused,"Paused storage allowed inventory access");
            paused.save();NetworkRepository.close(server);
            check(java.nio.file.Files.readString(marker).equals("simulated unclean shutdown"),"Paused save/close deleted recovery marker");
            check(java.nio.file.Files.readString(data).equals(original),"Paused save/close overwrote inventory");
            java.nio.file.Files.delete(marker);
            java.nio.file.Files.writeString(data,"{broken json");refused=false;
            paused=NetworkRepository.get(server);check(!paused.available(),"Damaged storage was replaced by an empty network");
            paused.save();NetworkRepository.close(server);
            check(java.nio.file.Files.readString(data).equals("{broken json"),"Original damaged data overwritten");
        }finally{
            NetworkRepository.close(server);
            java.nio.file.Files.deleteIfExists(marker);java.nio.file.Files.writeString(data,original);NetworkRepository.get(server);
        }
        var loaded=NetworkRepository.get(server).bound(n.owner());
        check(loaded.id().equals(n.id()),"Recovery check changed UUID");
        check(loaded.inventory().count(ItemKeys.of(new ItemStack(Items.NETHERITE_INGOT),server.registryAccess())).equals(BigInteger.valueOf(7)),"Recovery check lost items");helper.succeed();
    }
    @GameTest public void sharedMaterialsAndCycleRollback(GameTestHelper helper) {
        var repo=NetworkRepository.get(helper.getLevel().getServer());var n=fresh(helper);add(helper,n,Items.OAK_LOG,2);
        var service=new CraftingService(helper.getLevel());
        String table=service.recipes().stream().filter(r->r.output().is(Items.CRAFTING_TABLE)).findFirst().orElseThrow().id();
        String sticks=service.recipes().stream().filter(r->r.output().is(Items.STICK)&&r.output().getCount()==4).findFirst().orElseThrow().id();
        var jobs=new LinkedHashMap<String,Integer>();jobs.put(table,1);jobs.put(sticks,2);
        var result=service.craftMany(repo,n,jobs,true,false);check(result.crafts()==3,"Shared intermediate planning failed: "+result.message());
        check(n.inventory().count(ItemKeys.of(new ItemStack(Items.CRAFTING_TABLE),helper.getLevel().registryAccess())).equals(BigInteger.ONE),"Table missing");
        check(n.inventory().count(ItemKeys.of(new ItemStack(Items.STICK),helper.getLevel().registryAccess())).equals(BigInteger.valueOf(8)),"Shared planks not used correctly");
        var empty=fresh(helper);String iron=service.recipes().stream().filter(r->r.output().is(Items.IRON_BLOCK)).findFirst().orElseThrow().id();
        try {service.craft(repo,empty,iron,1,true,false);}catch(IllegalStateException expected){check(expected.getMessage().contains("计算保护"),"Unexpected planner failure");}
        check(empty.inventory().snapshot().isEmpty(),"Compression cycle created items");helper.succeed();
    }
    @GameTest public void slotDepositsValidateExpectedComponents(GameTestHelper helper) {
        var repo=NetworkRepository.get(helper.getLevel().getServer());var player=helper.makeMockServerPlayerInLevel();var n=repo.createOrBind(player.getUUID());
        var stack=new ItemStack(Items.EMERALD,20);String key=ItemKeys.of(stack,player.registryAccess());player.getInventory().setItem(9,stack);
        check(InventoryService.depositSlot(player,repo,9,key,1)==1,"Right click deposit moved wrong count");
        check(player.getInventory().getItem(9).getCount()==19,"Player count incorrect");
        String wrong=ItemKeys.of(new ItemStack(Items.DIAMOND),player.registryAccess());boolean denied=false;
        try{InventoryService.depositSlot(player,repo,9,wrong,19);}catch(IllegalStateException expected){denied=true;}check(denied,"Stale client slot was accepted");
        check(n.inventory().count(key).equals(BigInteger.ONE),"Failed slot validation mutated storage");helper.succeed();
    }
    @GameTest(maxTicks=100,padding=8) public void exporterToBarrelAndHopper(GameTestHelper helper) {
        var level=helper.getLevel(); var n=fresh(helper); add(helper,n,Items.EMERALD,64);
        var pos=helper.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,ProjectionNetwork.EXPORTER.defaultBlockState().setValue(MachineBlock.FACING,Direction.EAST));
        level.setBlockAndUpdate(pos.east(),Blocks.BARREL.defaultBlockState());
        var machine=(MachineEntity)level.getBlockEntity(pos); machine.owner=n.owner(); machine.network=n.id();
        helper.runAfterDelay(15,()->{
            var container=(Container)level.getBlockEntity(pos.east()); check(container.getItem(0).getCount()==64,"Barrel not accepting");
            container.clearContent(); // Avoid testing the old barrel's dropped contents entering the new hopper.
            var current=NetworkRepository.get(level.getServer()).bound(n.owner()); add(helper,current,Items.EMERALD,32);
            level.setBlockAndUpdate(pos.east(),Blocks.HOPPER.defaultBlockState());
        });
        helper.runAfterDelay(35,()->{
            var container=(Container)level.getBlockEntity(pos.east()); check(container.getItem(0).getCount()==32,"Hopper not accepting");
            check(NetworkRepository.get(level.getServer()).bound(n.owner()).inventory().snapshot().isEmpty(),"Hopper did not debit exactly"); helper.succeed();
        });
    }
    @GameTest(maxTicks=100,padding=8) public void absorberConservesEntities(GameTestHelper helper) {
        var n=fresh(helper); var pos=helper.absolutePos(new BlockPos(1,2,1)); var level=helper.getLevel();
        level.setBlockAndUpdate(pos,ProjectionNetwork.ABSORBER.defaultBlockState());
        var machine=(MachineEntity)level.getBlockEntity(pos); machine.owner=n.owner(); machine.network=n.id();
        var entity=new ItemEntity(level,pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5,new ItemStack(Items.DIAMOND,37)); level.addFreshEntity(entity);
        helper.runAfterDelay(25,()->{
            check(!entity.isAlive(),"Entity not absorbed");
            check(NetworkRepository.get(level.getServer()).bound(n.owner()).inventory().count(ItemKeys.of(new ItemStack(Items.DIAMOND),level.registryAccess())).equals(BigInteger.valueOf(37)),"Absorber duplicated/lost items");
            helper.succeed();
        });
    }
    @GameTest(maxTicks=100,padding=8) public void exporterPartialChestAndFullTarget(GameTestHelper helper) {
        var n=fresh(helper); add(helper,n,Items.DIAMOND,64); var level=helper.getLevel(); var pos=helper.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(pos,ProjectionNetwork.EXPORTER.defaultBlockState().setValue(MachineBlock.FACING,Direction.EAST));
        level.setBlockAndUpdate(pos.east(),Blocks.CHEST.defaultBlockState());
        var machine=(MachineEntity)level.getBlockEntity(pos); machine.owner=n.owner(); machine.network=n.id();
        var container=(Container)level.getBlockEntity(pos.east());
        for(int i=0;i<container.getContainerSize();i++)container.setItem(i,new ItemStack(Items.COBBLESTONE,64));
        container.setItem(0,new ItemStack(Items.DIAMOND,60));
        helper.runAfterDelay(30,()->{
            check(container.getItem(0).getCount()==64,"Partial insertion failed");
            check(NetworkRepository.get(level.getServer()).bound(n.owner()).inventory().count(ItemKeys.of(new ItemStack(Items.DIAMOND),level.registryAccess())).equals(BigInteger.valueOf(60)),"Full chest caused loss/duplication"); helper.succeed();
        });
    }
}
