package dev.projectionnetwork.machine;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.storage.*;
import net.fabricmc.fabric.api.transfer.v1.item.*;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import java.math.BigInteger;
import java.util.UUID;

public final class MachineEntity extends BlockEntity {
    public UUID owner, network;
    public static final int FILTER_SLOTS = 36;
    public final String[] filters = new String[FILTER_SLOTS];
    public boolean whitelist;
    public boolean accepts(String key) {
        return whitelist == java.util.Arrays.asList(filters).contains(key);
    }
    public String status = "等待绑定";
    public boolean enabled = true;
    public int radius = 4, outputLimit = 64;
    private long lastErrorLog;
    public MachineEntity(BlockPos pos, BlockState state) { super(ProjectionNetwork.MACHINE_TYPE, pos, state); }
    @Override protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (owner != null) output.putString("owner", owner.toString());
        if (network != null) output.putString("network", network.toString());
        output.putBoolean("whitelist", whitelist);
        for (int i=0; i<filters.length; i++) if(filters[i]!=null) output.putString("filter"+i,filters[i]);
        output.putBoolean("enabled", enabled);
        output.putInt("radius", radius);
        output.putInt("outputLimit", outputLimit);
    }
    @Override protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        try { owner = input.getString("owner").map(UUID::fromString).orElse(null); network = input.getString("network").map(UUID::fromString).orElse(null); }
        catch (IllegalArgumentException e) { owner = null; network = null; ProjectionNetwork.LOG.error("Invalid machine binding at {}", worldPosition, e); }
        String legacy=input.getStringOr("filter", "");
        whitelist=input.getBooleanOr("whitelist", !legacy.isEmpty());
        for(int i=0;i<filters.length;i++) filters[i]=input.getString("filter"+i).orElse(i==0&&!legacy.isEmpty()?legacy:null);
        enabled = input.getBooleanOr("enabled", true);
        radius = Math.clamp(input.getIntOr("radius", 4), 1, 8);
        outputLimit = Math.clamp(input.getIntOr("outputLimit", 64), 1, 64);
    }
    @Override public void preRemoveSideEffects(BlockPos pos,BlockState state){
        MonitorIndex.update(this,false);
        super.preRemoveSideEffects(pos,state);
    }
    public static void tick(Level level, BlockPos pos, BlockState state, MachineEntity machine) {
        if (!machine.enabled) { machine.status = "已停用"; return; }
        if (machine.owner == null || machine.network == null) { machine.status = "等待绑定"; return; }
        if (Math.floorMod(level.getGameTime() + pos.asLong(), 10) != 0) return;
        try {
            var repository = NetworkRepository.get(level.getServer());
            if(!repository.available()){machine.status=repository.unavailableReason();return;}
            var network = repository.authorized(machine.network, machine.owner);
            if (((MachineBlock)state.getBlock()).exporter) machine.output(level, pos, state, repository, network);
            else machine.absorb(level, pos, repository, network);
        } catch (RuntimeException e) {
            machine.status = "错误：" + e.getMessage();
            if (level.getGameTime() - machine.lastErrorLog > 200) {
                ProjectionNetwork.LOG.error("Machine {} failed: {}", pos, e.toString()); machine.lastErrorLog = level.getGameTime();
            }
        }
    }
    private void absorb(Level level, BlockPos pos, NetworkRepository repository, NetworkRepository.Network network) {
        for (var entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(radius), e -> e.isAlive() && !e.getItem().isEmpty())) {
            var stack = entity.getItem();
            String key = ItemKeys.of(stack, level.registryAccess());
            if(!accepts(key)) continue;
            try (var tx = network.inventory().begin()) { tx.add(key, BigInteger.valueOf(stack.getCount())); tx.commit(); }
            FlowRates.record(network,FlowRates.now(),stack,stack.getCount(),true);
            entity.discard(); repository.changed();
        }
        status = "运行中";
    }
    private void output(Level level, BlockPos pos, BlockState state, NetworkRepository repository, NetworkRepository.Network network) {
        var direction = state.getValue(MachineBlock.FACING); var targetPos = pos.relative(direction);
        if (!level.hasChunkAt(targetPos)) { status = "目标区块未加载"; return; }
        var target = ItemStorage.SIDED.find(level, targetPos, direction.getOpposite());
        if (target == null) { status = "没有可接收的容器"; return; }
        var stock = network.inventory().snapshot();
        for (var entry : stock.entrySet()) {
            if (!accepts(entry.getKey())) continue;
            var stack = ItemKeys.decode(entry.getKey(), level.registryAccess());
            long wanted = entry.getValue().min(BigInteger.valueOf(Math.min(outputLimit, stack.getMaxStackSize()))).longValueExact();
            try (var transfer = Transaction.openOuter(); var tx = network.inventory().begin()) {
                long accepted = target.insert(ItemVariant.of(stack), wanted, transfer);
                if (accepted == 0) continue;
                if (!tx.remove(entry.getKey(), BigInteger.valueOf(accepted))) throw new IllegalStateException("Concurrent inventory mutation");
                // Both sides execute synchronously on the server thread. Restore ledger if the external commit fails.
                tx.commit();
                try { transfer.commit(); } catch (RuntimeException e) { network.inventory().restore(stock); throw e; }
                FlowRates.record(network,FlowRates.now(),stack,accepted,false);
                repository.changed(); status = "已输出 " + accepted; return;
            }
        }
        status = "无匹配物品或目标已满";
    }
}
