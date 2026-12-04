package cn.nicoppa.minecraft.craftenginereflection;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import org.bukkit.plugin.Plugin;

public final class CraftEngineReflection {
    private final String version;
    private final CraftEngineMembers members;
    private final Bindings bindings;
    private final ConcurrentMap<Class<?>, Object> features = new ConcurrentHashMap<>();

    private CraftEngineReflection(ClassLoader loader, String version) {
        this.version = version;
        this.members = new CraftEngineMembers(loader);
        this.bindings = new Bindings(this.members);
    }

    // 使用服务端加载的 CE 插件绑定 API，宿主需要声明对 CraftEngine 的插件依赖
    // 插件名称与 CraftEngine 不符时抛出 IllegalArgumentException
    public static CraftEngineReflection connect(Plugin craftEngine) {
        Objects.requireNonNull(craftEngine, "craftEngine");
        if (!"CraftEngine".equals(craftEngine.getName())) {
            throw new IllegalArgumentException("需要传入 CraftEngine 插件实例");
        }

        return new CraftEngineReflection(craftEngine.getClass().getClassLoader(),
                craftEngine.getDescription().getVersion());
    }

    // 首次调用时绑定物品接口，绑定失败时抛出 IllegalStateException
    public ItemAccess items() {
        return feature(ItemAccess.class, bindings -> {
            try {
                return ItemProxy.bind(bindings);
            } catch (ReflectiveOperationException | IllegalStateException | LinkageError e) {
                throw new IllegalStateException("无法绑定 CE " + this.version
                        + " 的物品接口，原因是 " + e.getMessage(), e);
            }
        });
    }

    public CraftEngineMembers members() {
        return this.members;
    }

    public BlockAccess blocks() {
        return feature(BlockAccess.class, BlockProxy::new);
    }

    public AssetAccess assets() {
        return feature(AssetAccess.class, AssetAccess::new);
    }

    public EventAccess events() {
        return feature(EventAccess.class, EventAccess::new);
    }

    public ResourceAccess resources() {
        return feature(ResourceAccess.class, ResourceAccess::new);
    }

    public RegistrationAccess registrations() {
        return feature(RegistrationAccess.class, RegistrationAccess::new);
    }

    public NetworkAccess network() {
        return feature(NetworkAccess.class, NetworkAccess::new);
    }

    public BlockExtensions blockExtensions() {
        RegistrationAccess registrations = registrations();
        return feature(BlockExtensions.class, bindings -> new BlockExtensions(bindings, this::blocks, registrations));
    }

    private <T> T feature(Class<T> type, Function<Bindings, T> factory) {
        return type.cast(this.features.computeIfAbsent(type, ignored -> factory.apply(this.bindings)));
    }
}
