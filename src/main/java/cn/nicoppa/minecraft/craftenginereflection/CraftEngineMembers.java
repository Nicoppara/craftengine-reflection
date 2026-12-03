package cn.nicoppa.minecraft.craftenginereflection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Objects;

/** 使用当前 CE 插件的类加载器绑定类和公开成员。 */
public final class CraftEngineMembers {
    static final String ROOT = "net.momirealms.craftengine.";
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    private final ClassLoader loader;

    CraftEngineMembers(ClassLoader loader) {
        this.loader = loader;
    }

    /** 接受 CE 包内的相对类名或完整的 JVM 类名。 */
    public Class<?> type(String name) throws ClassNotFoundException {
        Objects.requireNonNull(name, "name");
        String binaryName = name.startsWith("core.") || name.startsWith("bukkit.")
                || name.startsWith("proxy.") || name.startsWith("libraries.") ? ROOT + name : name;
        return Class.forName(binaryName, false, this.loader);
    }

    public MethodHandle staticMethod(Class<?> owner, String name, MethodType type)
            throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findStatic(owner, name, type));
    }

    public MethodHandle virtualMethod(Class<?> owner, String name, MethodType type)
            throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findVirtual(owner, name, type));
    }

    public MethodHandle constructor(Class<?> owner, Class<?>... parameters) throws ReflectiveOperationException {
        return bindConstructor(owner, MethodType.methodType(void.class, parameters));
    }

    public MethodHandle getter(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findGetter(owner, name, type));
    }

    public MethodHandle staticGetter(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findStaticGetter(owner, name, type));
    }

    public MethodHandle setter(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findSetter(owner, name, type));
    }

    public MethodHandle staticSetter(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findStaticSetter(owner, name, type));
    }

    /** 运行时模块允许访问时，返回用于查找声明成员的 Lookup。 */
    public MethodHandles.Lookup declaredLookup(Class<?> owner) throws IllegalAccessException {
        return privateLookup(owner);
    }

    static MethodHandle bindConstructor(Class<?> owner, MethodType descriptor) throws ReflectiveOperationException {
        return withLookup(owner, lookup -> lookup.findConstructor(owner, descriptor));
    }

    static MethodHandle unreflect(Method method) throws IllegalAccessException {
        try {
            return LOOKUP.unreflect(method);
        } catch (IllegalAccessException publicAccess) {
            try {
                return privateLookup(method.getDeclaringClass()).unreflect(method);
            } catch (IllegalAccessException privateAccess) {
                privateAccess.addSuppressed(publicAccess);
                throw privateAccess;
            }
        }
    }

    private static MethodHandle withLookup(Class<?> owner, MemberLookup action) throws ReflectiveOperationException {
        try {
            return action.find(LOOKUP);
        } catch (IllegalAccessException publicAccess) {
            try {
                return action.find(privateLookup(owner));
            } catch (IllegalAccessException privateAccess) {
                privateAccess.addSuppressed(publicAccess);
                throw privateAccess;
            }
        }
    }

    private static MethodHandles.Lookup privateLookup(Class<?> owner) throws IllegalAccessException {
        return MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
    }

    @FunctionalInterface
    private interface MemberLookup {
        MethodHandle find(MethodHandles.Lookup lookup) throws ReflectiveOperationException;
    }

    /** 实现运行时接口。默认方法也交给调用处理器。 */
    public <T> T interfaceProxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
