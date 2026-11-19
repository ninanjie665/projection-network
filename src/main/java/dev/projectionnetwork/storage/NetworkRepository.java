package dev.projectionnetwork.storage;

import com.google.gson.*;
import dev.projectionnetwork.core.Ledger;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;

/** One repository per server, independent of dimensions, chunks and core items. */
public final class NetworkRepository {
    public record Network(UUID id, UUID owner, Ledger<String> inventory) {}
    private static final Map<MinecraftServer, NetworkRepository> SERVERS = new WeakHashMap<>();
    private final Map<UUID, Network> networks = new LinkedHashMap<>();
    private final Map<UUID, UUID> bindings = new HashMap<>();
    private final Path file;
    private final Path sessionMarker;
    private boolean dirty;
    private String unavailableReason;

    private NetworkRepository(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("projection-network/networks.json");
        sessionMarker=file.resolveSibling("session-active.json");
        try {
            if(Files.exists(sessionMarker))throw new IllegalStateException("检测到上次网络未正常关闭，已暂停存取和机器以保护库存。请用同一时点的完整世界备份恢复，详见 RECOVERY.md。");
            load();
        }catch(RuntimeException e){
            // A failed repository is retained for this server lifetime. Never retry into an
            // empty ledger from BEFORE_SAVE, and never prevent vanilla world startup/saving.
            unavailableReason="投影网络暂停："+e.getMessage();
            networks.clear();bindings.clear();dirty=false;
            dev.projectionnetwork.ProjectionNetwork.LOG.error("{}; original network files preserved",unavailableReason,e);
        }
    }
    private boolean guardActive;
    private void protectWrite(){
        if(guardActive)return;
        try {
            Files.createDirectories(file.getParent());
            try(var channel=FileChannel.open(sessionMarker,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
                var bytes=ByteBuffer.wrap(("{\"started\":\""+java.time.Instant.now()+"\",\"purpose\":\"unclean-shutdown guard\"}").getBytes(StandardCharsets.UTF_8));
                while(bytes.hasRemaining())channel.write(bytes);channel.force(true);
            }
            guardActive=true;
        }catch(IOException e){throw new IllegalStateException("无法写入网络保护标记，已取消操作",e);}
    }
    public static NetworkRepository get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Network access outside server thread");
        return SERVERS.computeIfAbsent(server, NetworkRepository::new);
    }
    public static void close(MinecraftServer server) {
        var repository = SERVERS.get(server);
        if (repository != null) {
            if(!repository.available()){SERVERS.remove(server);return;}
            repository.save();
            try{if(repository.guardActive)Files.deleteIfExists(repository.sessionMarker);}catch(IOException e){throw new IllegalStateException("Cannot clear network recovery guard",e);}
            SERVERS.remove(server);
        }
    }
    public Network accessible(UUID player){
        return available()?networks.get(bindings.get(player)):null;
    }
    public Network bound(UUID player) {
        requireAvailable();
        Network network = networks.get(bindings.get(player));
        if (network == null || !network.owner.equals(player)) throw new IllegalStateException("请先右键使用网络核心绑定网络");
        return network;
    }
    public Network authorized(UUID id, UUID owner) {
        requireAvailable();
        var n = networks.get(id);
        if (n == null || !n.owner.equals(owner)) throw new IllegalStateException("网络不存在或没有访问权限");
        return n;
    }
    public Network createOrBind(UUID player) {
        requireAvailable();
        if (bindings.containsKey(player)) return bound(player);
        var existing = networks.values().stream().filter(n -> n.owner.equals(player)).findFirst();
        var network = existing.orElseGet(() -> new Network(UUID.randomUUID(), player, new Ledger<>(this::protectWrite)));
        protectWrite();
        networks.put(network.id, network); bindings.put(player, network.id); dirty = true;
        return network;
    }
    public boolean available(){return unavailableReason==null;}
    public String unavailableReason(){return unavailableReason;}
    private void requireAvailable(){if(!available())throw new IllegalStateException(unavailableReason);}
    public void changed() { requireAvailable();dirty = true; }
    private void load() {
        if (!Files.exists(file)) {
            if (Files.exists(file.resolveSibling("networks.json.bak")))
                throw new IllegalStateException("Network primary file missing; restore backup manually. Refusing to create empty storage.");
            return;
        }
        try {
            var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (root.get("format").getAsInt() != 1) throw new IOException("Unsupported network format");
            for (var value : root.getAsJsonArray("networks")) {
                var n = value.getAsJsonObject();
                var id = UUID.fromString(n.get("id").getAsString());
                var owner = UUID.fromString(n.get("owner").getAsString());
                var stock = new LinkedHashMap<String, BigInteger>();
                for (var entry : n.getAsJsonArray("items")) {
                    var e = entry.getAsJsonObject();
                    if (stock.put(e.get("key").getAsString(), new BigInteger(e.get("quantity").getAsString())) != null)
                        throw new IOException("Duplicate item key");
                }
                var ledger = new Ledger<String>(this::protectWrite); ledger.restore(stock);
                if (networks.put(id, new Network(id, owner, ledger)) != null) throw new IOException("Duplicate network UUID");
            }
            for (var entry : root.getAsJsonObject("bindings").entrySet()) {
                var owner = UUID.fromString(entry.getKey()); var id = UUID.fromString(entry.getValue().getAsString());
                authorized(id, owner); bindings.put(owner, id);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Projection Network storage is damaged/incompatible: " + file + ". Original preserved; refusing empty recovery.", e);
        }
    }
    public void save() {
        if (!available() || !dirty) return;
        var root = new JsonObject(); root.addProperty("format", 1);
        var list = new JsonArray(); root.add("networks", list);
        for (var n : networks.values()) {
            var data = new JsonObject(); data.addProperty("id", n.id.toString()); data.addProperty("owner", n.owner.toString());
            var items = new JsonArray(); data.add("items", items);
            n.inventory.snapshot().forEach((key, count) -> {
                var entry = new JsonObject(); entry.addProperty("key", key); entry.addProperty("quantity", count.toString()); items.add(entry);
            }); list.add(data);
        }
        var bindingData = new JsonObject(); bindings.forEach((p,n) -> bindingData.addProperty(p.toString(), n.toString()));
        root.add("bindings", bindingData);
        try {
            Files.createDirectories(file.getParent());
            var temp = file.resolveSibling("networks.json.tmp");
            try (var channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                var bytes = ByteBuffer.wrap(root.toString().getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            if (Files.exists(file)) Files.copy(file, file.resolveSibling("networks.json.bak"), StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) { throw new IllegalStateException("Network save failed; original snapshot preserved: " + file, e); }
    }
}
