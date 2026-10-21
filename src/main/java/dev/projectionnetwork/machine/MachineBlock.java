package dev.projectionnetwork.machine;

import com.mojang.serialization.MapCodec;
import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.storage.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;

public final class MachineBlock extends BaseEntityBlock {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;
    public final boolean exporter;
    public MachineBlock(Properties properties, boolean exporter) {
        super(properties); this.exporter = exporter;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) { return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite()); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new MachineEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() ? null : createTickerHelper(type, ProjectionNetwork.MACHINE_TYPE, MachineEntity::tick);
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (!level.isClientSide() && placer instanceof Player player && level.getBlockEntity(pos) instanceof MachineEntity machine) {
            machine.owner = player.getUUID(); machine.setChanged();
            try { machine.network = NetworkRepository.get(level.getServer()).bound(player.getUUID()).id(); }
            catch (IllegalStateException e) { player.sendSystemMessage(Component.literal(e.getMessage())); }
        }
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return configure(ItemStack.EMPTY, state, level, pos, player);
    }
    @Override protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return configure(stack, state, level, pos, player);
    }
    private InteractionResult configure(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof MachineEntity machine)) return InteractionResult.PASS;
        if (!player.getUUID().equals(machine.owner)) { player.sendSystemMessage(Component.literal("只有放置者可以配置这台机器")); return InteractionResult.FAIL; }
        try {
            machine.network = NetworkRepository.get(level.getServer()).bound(player.getUUID()).id();
            if (player.isShiftKeyDown()) {
                var next = Direction.values()[(state.getValue(FACING).ordinal() + 1) % Direction.values().length];
                level.setBlock(pos, state.setValue(FACING, next), 3);
            } else if (exporter) machine.filter = stack.isEmpty() ? "" : ItemKeys.of(stack, level.registryAccess());
            machine.setChanged();
            player.sendSystemMessage(Component.literal("已绑定；方向 " + level.getBlockState(pos).getValue(FACING) + (exporter ? "；过滤 " + (machine.filter.isEmpty() ? "任意物品" : stack.getHoverName().getString()) : "；半径4格/每10tick") + "；状态 " + machine.status));
        } catch (RuntimeException e) { player.sendSystemMessage(Component.literal(e.getMessage())); }
        return InteractionResult.SUCCESS;
    }
}
