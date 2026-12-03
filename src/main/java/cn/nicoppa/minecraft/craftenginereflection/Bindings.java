package cn.nicoppa.minecraft.craftenginereflection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.bukkit.NamespacedKey;

final class Bindings {
    private final CraftEngineMembers members;
    private final Class<?> keyType;
    private final Call keyOf;
    private final Call namespace;
    private final Call value;

    Bindings(CraftEngineMembers members) {
        this.members = members;
        this.keyType = type("core.util.Key");
        this.keyOf = staticCall(this.keyType, "of", String.class);
        this.namespace = virtualCall(this.keyType, "namespace");
        this.value = virtualCall(this.keyType, "value");
    }

    CraftEngineMembers members() {
        return this.members;
    }

    Class<?> keyType() {
        return this.keyType;
    }

    Class<?> type(String name) {
        try {
            return this.members.type(name);
        } catch (ClassNotFoundException e) {
            throw new MissingMember("缺少 CE 类 " + name, e);
        }
    }

    Class<?> optionalType(String name) {
        try {
            return this.members.type(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    Call firstStaticCall(List<String> owners, String name, Class<?> result, Class<?>... parameters) {
        for (String candidate : owners) {
            Class<?> owner = optionalType(candidate);
            Call call = owner == null ? null : optionalCall(owner, name, true, parameters);
            if (call != null && result.isAssignableFrom(call.returnType())) {
                return call;
            }
        }
        return null;
    }

    Object ceKey(NamespacedKey id) {
        return this.keyOf.call(Objects.requireNonNull(id, "id").toString());
    }

    NamespacedKey key(Object key) {
        return key == null ? null : new NamespacedKey((String) this.namespace.call(key), (String) this.value.call(key));
    }

    Set<NamespacedKey> keys(Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<NamespacedKey> result = new LinkedHashSet<>();
        for (Object value : values) {
            result.add(key(value));
        }
        return Set.copyOf(result);
    }

    static Call staticCall(Class<?> owner, String name, Class<?>... parameters) {
        return call(owner, name, true, parameters);
    }

    static Call virtualCall(Class<?> owner, String name, Class<?>... parameters) {
        return call(owner, name, false, parameters);
    }

    static Call optionalCall(Class<?> owner, String name, boolean isStatic, Class<?>... parameters) {
        try {
            Method method = findMethod(owner, name, parameters);
            if (Modifier.isStatic(method.getModifiers()) != isStatic) {
                return null;
            }
            return new Call(CraftEngineMembers.unreflect(method));
        } catch (NoSuchMethodException e) {
            return null;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("无法访问 CE 成员 " + owner.getName() + "." + name, e);
        }
    }

    static Method findMethod(Class<?> owner, String name, Class<?>... parameters) throws NoSuchMethodException {
        try {
            return owner.getMethod(name, parameters);
        } catch (NoSuchMethodException missingPublicMethod) {
            for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
                try {
                    return type.getDeclaredMethod(name, parameters);
                } catch (NoSuchMethodException ignored) {
                    // 继续检查父类中声明的同签名方法。
                }
            }
            throw missingPublicMethod;
        }
    }

    private static Call call(Class<?> owner, String name, boolean isStatic, Class<?>[] parameters) {
        Call call = optionalCall(owner, name, isStatic, parameters);
        if (call == null) {
            throw new MissingMember("缺少 CE 成员 " + owner.getName() + "." + name);
        }
        return call;
    }

    static final class MissingMember extends IllegalStateException {
        MissingMember(String message) {
            super(message);
        }

        MissingMember(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static final class Call {
        private final MethodHandle handle;
        private final Class<?> returnType;

        Call(MethodHandle handle) {
            this.returnType = handle.type().returnType();
            this.handle = handle.asSpreader(Object[].class, handle.type().parameterCount())
                    .asType(MethodType.methodType(Object.class, Object[].class));
        }

        Class<?> returnType() {
            return this.returnType;
        }

        Object call(Object... args) {
            try {
                return callChecked(args);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("调用 CE 接口失败", e);
            }
        }

        Object callChecked(Object... args) throws Exception {
            try {
                return (Object) this.handle.invokeExact(args);
            } catch (Exception | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException("调用 CE 接口失败", e);
            }
        }
    }
}
