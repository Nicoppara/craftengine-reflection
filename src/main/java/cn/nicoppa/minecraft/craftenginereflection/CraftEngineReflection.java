package cn.nicoppa.minecraft.craftenginereflection;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import org.bukkit.plugin.Plugin;

public final class CraftEngineReflection {
    private final ItemAccess items;
    private final CraftEngineMembers members;
    private final Bindings bindings;
    private final ConcurrentMap<Class<?>, Object> features = new ConcurrentHashMap<>();

    private CraftEngineReflection(ClassLoader loader, ItemAccess items) {
        this.items = items;
        this.members = new CraftEngineMembers(loader);
        this.bindings = new Bindings(this.members);
    }

    /**
     * 使用服务端加载的 CE 插件绑定 API。宿主需声明对 CraftEngine 的插件依赖。
     *
     * @throws IllegalArgumentException 传入的插件不是 CraftEngine
     * @throws IllegalStateException 当前 CE 的物品构建接口无法绑定
     */
    public static CraftEngineReflection connect(Plugin craftEngine) {
        Objects.requireNonNull(craftEngine, "craftEngine");
        if (!"CraftEngine".equals(craftEngine.getName())) {
            throw new IllegalArgumentException("需要传入 CraftEngine 插件实例");
        }

        try {
            ClassLoader loader = craftEngine.getClass().getClassLoader();
            return new CraftEngineReflection(loader, ItemProxy.bind(loader));
        } catch (ReflectiveOperationException | IllegalStateException | LinkageError e) {
            throw new IllegalStateException("无法绑定 CE " + craftEngine.getDescription().getVersion()
                    + " 的物品构建接口: " + e.getMessage(), e);
        }
    }

    public ItemAccess items() {
        return this.items;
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
