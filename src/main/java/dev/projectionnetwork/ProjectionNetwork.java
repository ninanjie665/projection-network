package dev.projectionnetwork;

import dev.projectionnetwork.machine.*;
import dev.projectionnetwork.network.Protocol;
import dev.projectionnetwork.network.MachineProtocol;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import dev.projectionnetwork.storage.NetworkRepository;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ProjectionNetwork implements ModInitializer {
    public static final String ID = "projection_network";
    public static final Logger LOG = LoggerFactory.getLogger(ID);
    public static final Item CORE = Registry.register(BuiltInRegistries.ITEM, id("network_core"), new Item(itemProperties("network_core").stacksTo(1)) {
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (!level.isClientSide()) {
                var repository = NetworkRepository.get(level.getServer());
                if(!repository.available()){player.sendSystemMessage(Component.literal(repository.unavailableReason()));return InteractionResult.FAIL;}
                var network = repository.createOrBind(player.getUUID());
                player.getItemInHand(hand).shrink(1);
                player.sendSystemMessage(Component.literal("网络已绑定，按 N 打开仓库"));
                LOG.info("Player {} bound network {}", player.getUUID(), network.id());
            }
            return InteractionResult.SUCCESS;
        }
    });
    public static final Item NETWORK_TOTEM=Registry.register(BuiltInRegistries.ITEM,id("network_totem"),new Item(itemProperties("network_totem").stacksTo(1)));
    public static final Item QUIVER=Registry.register(BuiltInRegistries.ITEM,id("network_quiver"),new Item(itemProperties("network_quiver").stacksTo(1)){
        @Override public InteractionResult use(Level level,Player player,InteractionHand hand){
            if(player instanceof net.minecraft.server.level.ServerPlayer p)dev.projectionnetwork.gear.GearProtocol.openQuiver(p,hand);
            return InteractionResult.SUCCESS;
        }
    });
    public static final MachineBlock ABSORBER = registerMachine("absorber", false);
    public static final MachineBlock EXPORTER = registerMachine("exporter", true);
    public static final MachineBlock MONITOR = registerMachine("flow_monitor", false);
    public static final BlockEntityType<MachineEntity> MACHINE_TYPE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("machine"),
            FabricBlockEntityTypeBuilder.create(MachineEntity::new, ABSORBER, EXPORTER, MONITOR).build());
    public static final CreativeModeTab TAB = Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id("main"),
            FabricCreativeModeTab.builder().title(Component.translatable("itemGroup.projection_network"))
                    .icon(() -> new ItemStack(CORE)).displayItems((parameters, entries) -> {
                        entries.accept(CORE); entries.accept(ABSORBER); entries.accept(EXPORTER); entries.accept(MONITOR);entries.accept(NETWORK_TOTEM);entries.accept(QUIVER);
                    }).build());
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(ID, path); }
    private static Item.Properties itemProperties(String name) { return new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id(name))); }
    private static MachineBlock registerMachine(String name, boolean exporter) {
        var block = new MachineBlock(BlockBehaviour.Properties.of().strength(3.0f).setId(ResourceKey.create(Registries.BLOCK, id(name))), exporter);
        Registry.register(BuiltInRegistries.BLOCK, id(name), block);
        Registry.register(BuiltInRegistries.ITEM, id(name), new BlockItem(block, itemProperties(name).useBlockDescriptionPrefix()));
        return block;
    }
    @Override public void onInitialize() {
        dev.projectionnetwork.gear.GearProtocol.register();
        Protocol.register();
        MachineProtocol.register();
        dev.projectionnetwork.network.MaterialListProtocol.register();
        dev.projectionnetwork.placement.PlacementProtocol.register();
        ServerLifecycleEvents.SERVER_STARTED.register(NetworkRepository::get);
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{
            var repository=NetworkRepository.get(server);
            if(!repository.available())handler.player.sendSystemMessage(Component.literal(repository.unavailableReason()));
        });
        ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> NetworkRepository.get(server).save());
        // Remove the crash guard only after vanilla has finished saving players and chunks.
        ServerLifecycleEvents.SERVER_STOPPED.register(NetworkRepository::close);
        LOG.info("Projection Network initializing for Minecraft 26.3");
    }
}
