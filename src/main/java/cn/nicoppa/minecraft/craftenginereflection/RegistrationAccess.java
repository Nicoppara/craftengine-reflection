package cn.nicoppa.minecraft.craftenginereflection;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

public final class RegistrationAccess {
    private final Bindings bindings;

    RegistrationAccess(Bindings bindings) {
        this.bindings = bindings;
    }

    public enum Kind {
        BLOCK_BEHAVIOR("core.block.behavior.BlockBehaviors", "core.block.behavior.BlockBehaviorFactory"),
        ITEM_BEHAVIOR("core.item.behavior.ItemBehaviors", "core.item.behavior.ItemBehaviorFactory"),
        FUNCTION("core.plugin.context.CommonFunctions", "core.plugin.context.function.FunctionFactory"),
        CONDITION("core.plugin.context.CommonConditions", "core.plugin.context.condition.ConditionFactory"),
        LOOT_FUNCTION("core.loot.function.LootFunctions", "core.loot.function.LootFunctionFactory"),
        ITEM_PROCESSOR("core.item.processor.ItemProcessors", "core.item.processor.ItemProcessorFactory",
                "core.item.ItemProcessorFactory");

        private final String registry;
        private final String factory;
        private final String fallback;

        Kind(String registry, String factory) {
            this(registry, factory, null);
        }

        Kind(String registry, String factory, String fallback) {
            this.registry = registry;
            this.factory = factory;
            this.fallback = fallback;
        }
    }

    /** 将回调适配为当前 CE 的工厂接口。回调需返回 CE 对象。 */
    public void register(Kind kind, NamespacedKey id, Function<Object[], Object> factory) {
        Objects.requireNonNull(factory, "factory");
        Class<?> type = this.bindings.optionalType(kind.factory);
        if (type == null && kind.fallback != null) {
            type = this.bindings.type(kind.fallback);
        }
        if (type == null) {
            throw new UnsupportedOperationException("当前 CE 不支持此工厂：" + kind);
        }
        Class<?> registry = this.bindings.type(kind.registry);
        Object adapter = proxy(type, (instance, method, args) -> factory.apply(args));
        Bindings.staticCall(registry, "register", this.bindings.keyType(), type)
                .call(this.bindings.ceKey(id), adapter);
    }

    /** 注册原地修改 Bukkit 物品堆的 CE 物品处理器。 */
    public void registerItemProcessor(NamespacedKey id, Consumer<ItemStack> processor) {
        Objects.requireNonNull(processor, "processor");
        Class<?> processorType = this.bindings.type("core.item.processor.ItemProcessor");
        Class<?> item = this.bindings.type("core.item.Item");
        Class<?> context = this.bindings.type("core.item.ItemBuildContext");
        Function<Object, ItemStack> toBukkit = itemConverter(item);
        Bindings.Call legacyApply = Bindings.optionalCall(processorType, "apply", false, item, context);
        Object adapter;
        if (legacyApply != null) {
            adapter = proxy(processorType, (instance, method, args) -> {
                processor.accept(toBukkit.apply(args[0]));
                return args[0];
            });
        } else {
            Bindings.virtualCall(processorType, "apply", context);
            Bindings.Call get = Bindings.virtualCall(context, "item");
            adapter = proxy(processorType, (instance, method, args) -> {
                processor.accept(toBukkit.apply(get.call(args[0])));
                return null;
            });
        }
        register(Kind.ITEM_PROCESSOR, id, ignored -> adapter);
    }

    /** 在 CE 加载资源包前注册配置解析器。 */
    public boolean registerConfigParser(InvocationHandler parser) {
        Class<?> engine = this.bindings.type("core.plugin.CraftEngine");
        Class<?> type = this.bindings.type("core.plugin.config.ConfigParser");
        Bindings.Call packManager = Bindings.virtualCall(engine, "packManager");
        Object manager = packManager.call(Bindings.staticCall(engine, "instance").call());
        return (boolean) Bindings.virtualCall(packManager.returnType(), "registerConfigSectionParser", type)
                .call(manager, proxy(type, Objects.requireNonNull(parser, "parser")));
    }

    private Function<Object, ItemStack> itemConverter(Class<?> item) {
        Class<?> stacks = this.bindings.type("bukkit.util.ItemStackUtils");
        Bindings.Call direct = Bindings.optionalCall(stacks, "getBukkitStack", true, item);
        if (direct != null) {
            return value -> (ItemStack) direct.call(value);
        }
        Bindings.Call minecraftItem = Bindings.optionalCall(item, "minecraftItem", false);
        if (minecraftItem != null) {
            Bindings.Call mirror = Bindings.staticCall(stacks, "getBukkitStack", Object.class);
            return value -> (ItemStack) mirror.call(minecraftItem.call(value));
        }
        Bindings.Call get = Bindings.virtualCall(item, "getItem");
        return value -> (ItemStack) get.call(value);
    }

    private static Object proxy(Class<?> type, InvocationHandler handler) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (instance, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(type, instance, method, args);
            }
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(instance, method, args);
            }
            return handler.invoke(instance, method, args == null ? new Object[0] : args);
        });
    }

    private static Object objectMethod(Class<?> type, Object instance, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> instance == args[0];
            case "hashCode" -> System.identityHashCode(instance);
            case "toString" -> "CraftEngineReflection 代理 " + type.getName();
            default -> throw new UnsupportedOperationException(method.toString());
        };
    }
}
