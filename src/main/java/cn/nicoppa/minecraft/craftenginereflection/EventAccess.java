package cn.nicoppa.minecraft.craftenginereflection;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

public final class EventAccess {
    private final Bindings bindings;
    private final Class<? extends Event> reloadEvent;
    private final Bindings.Call isFirstReload;
    private final Class<?> cacheEvent;
    private final Bindings.Call registerExternalPack;

    EventAccess(Bindings bindings) {
        this.bindings = bindings;
        this.reloadEvent = bindings.type("bukkit.api.event.CraftEngineReloadEvent").asSubclass(Event.class);
        this.isFirstReload = Bindings.virtualCall(this.reloadEvent, "isFirstReload");
        this.cacheEvent = bindings.optionalType("bukkit.api.event.AsyncResourcePackCacheEvent");
        this.registerExternalPack = this.cacheEvent == null ? null
                : Bindings.optionalCall(this.cacheEvent, "registerExternalResourcePack", false, Path.class);
    }

    /** 判断当前 CE 是否提供指定的 Bukkit 事件。 */
    public boolean supports(String eventName) {
        return this.bindings.optionalType("bukkit.api.event." + eventName) != null;
    }

    /** 转发 CE 重载通知，包括是否为首次加载。 */
    public Subscription onReload(Plugin owner, Consumer<Boolean> callback) {
        Objects.requireNonNull(callback, "callback");
        return listen(owner, this.reloadEvent, EventPriority.MONITOR, false,
                event -> callback.accept((boolean) this.isFirstReload.call(event)));
    }

    /** 回调在 CE 触发 Bukkit 事件的线程运行。 */
    public Subscription on(Plugin owner, String eventName, EventPriority priority,
                           boolean ignoreCancelled, Consumer<Event> callback) {
        Class<?> event = this.bindings.optionalType("bukkit.api.event." + eventName);
        if (event == null) {
            throw new UnsupportedOperationException("当前 CE 不支持此事件：" + eventName);
        }
        return listen(owner, event.asSubclass(Event.class), priority, ignoreCancelled, callback);
    }

    /** 当前 CE 是否允许在资源包缓存事件中添加外部包。 */
    public boolean supportsExternalPackRegistration() {
        return this.registerExternalPack != null;
    }

    /** 在 AsyncResourcePackCacheEvent 中注册外部资源包。 */
    public void addExternalPack(Event event, Path pack) {
        if (this.registerExternalPack == null) {
            throw new UnsupportedOperationException("当前 CE 不支持外部资源包注册");
        }
        if (!this.cacheEvent.isInstance(event)) {
            throw new IllegalArgumentException("需要传入 AsyncResourcePackCacheEvent");
        }
        this.registerExternalPack.call(event, pack);
    }

    private static Subscription listen(Plugin owner, Class<? extends Event> type, EventPriority priority,
                                       boolean ignoreCancelled, Consumer<Event> callback) {
        Objects.requireNonNull(callback, "callback");
        Listener listener = new Listener() { };
        owner.getServer().getPluginManager().registerEvent(type, listener, priority, (registered, event) -> {
            if (type.isInstance(event)) {
                callback.accept(event);
            }
        }, owner, ignoreCancelled);
        return () -> HandlerList.unregisterAll(listener);
    }

    @FunctionalInterface
    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }
}
