package cn.nicoppa.minecraft.craftenginereflection;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

public final class ResourceAccess {
    private final Bindings.Call engine;
    private final Bindings.Call reloading;
    private final Bindings.Call coordinator;
    private final Bindings.Call acquire;
    private final Class<?> busyException;
    private final Bindings.Call parseCompound;

    ResourceAccess(Bindings bindings) {
        Class<?> ce = bindings.type("core.plugin.CraftEngine");
        this.engine = Bindings.staticCall(ce, "instance");
        this.reloading = Bindings.virtualCall(ce, "isReloading");
        this.coordinator = Bindings.optionalCall(ce, "resourceOperations", false);
        Bindings.Call lease = this.coordinator == null ? null
                : Bindings.optionalCall(this.coordinator.returnType(), "acquire", false);
        this.acquire = lease != null && AutoCloseable.class.isAssignableFrom(lease.returnType()) ? lease : null;
        this.busyException = this.coordinator == null ? null
                : bindings.optionalType(this.coordinator.returnType().getName() + "$BusyException");
        Class<?> compound = bindings.optionalType("libraries.nbt.CompoundTag");
        this.parseCompound = compound == null ? null : bindings.firstStaticCall(List.of("core.util.TagParser"),
                "parseCompoundFully", compound, String.class);
    }

    public boolean isReloading() {
        return (boolean) this.reloading.call(this.engine.call());
    }

    public boolean supportsLease() {
        return this.acquire != null;
    }

    /** CE 正忙时返回 null。取得租约后由调用方关闭。 */
    public @Nullable AutoCloseable tryAcquire() {
        if (!supportsLease()) {
            throw new UnsupportedOperationException("当前 CE 不提供资源操作租约");
        }
        try {
            return (AutoCloseable) this.acquire.call(this.coordinator.call(this.engine.call()));
        } catch (IllegalStateException e) {
            if (this.busyException != null && this.busyException.isInstance(e)) {
                return null;
            }
            throw e;
        }
    }

    public boolean supportsSnbt() {
        return this.parseCompound != null;
    }

    /** 将 SNBT 解析为当前 CE 的复合标签，可传入已绑定的 CE 成员。 */
    public Object parseCompound(String snbt) {
        Objects.requireNonNull(snbt, "snbt");
        if (!supportsSnbt()) {
            throw new UnsupportedOperationException("当前 CE 不提供兼容的 SNBT 复合标签解析器");
        }
        return this.parseCompound.call(snbt);
    }
}
