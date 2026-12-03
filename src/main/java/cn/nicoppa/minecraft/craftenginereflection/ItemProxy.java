package cn.nicoppa.minecraft.craftenginereflection;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

final class ItemProxy implements ItemAccess {
    private static final String CE_PACKAGE = "net.momirealms.craftengine.";
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    private final MethodHandle keyOf;
    private final MethodHandle byId;
    private final MethodHandle build;
    private final Bindings bindings;
    private final Bindings.Call customId;
    private final Bindings.Call loadedItems;
    private final Bindings.Call manager;
    private final Bindings.Call itemIdsByTag;
    private final Bindings.Call uniqueKey;

    private ItemProxy(ClassLoader loader, Class<?> items, MethodHandle keyOf, MethodHandle byId, MethodHandle build) {
        this.keyOf = keyOf.asType(MethodType.methodType(Object.class, String.class));
        this.byId = byId.asType(MethodType.methodType(Object.class, Object.class));
        this.build = build.asType(MethodType.methodType(ItemStack.class, Object.class, int.class));
        this.bindings = new Bindings(new CraftEngineMembers(loader));
        this.customId = Bindings.staticCall(items, "getCustomItemId", ItemStack.class);
        this.loadedItems = Bindings.staticCall(items, "loadedItems");
        Class<?> manager = this.bindings.type("bukkit.item.BukkitItemManager");
        this.manager = Bindings.staticCall(manager, "instance");
        this.itemIdsByTag = Bindings.virtualCall(manager, "itemIdsByTag", this.bindings.keyType());
        this.uniqueKey = Bindings.virtualCall(this.bindings.type("core.util.UniqueKey"), "key");
    }

    static ItemProxy bind(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> key = Class.forName(CE_PACKAGE + "core.util.Key", false, loader);
        Class<?> items = Class.forName(CE_PACKAGE + "bukkit.api.CraftEngineItems", false, loader);
        MethodHandle keyOf = LOOKUP.findStatic(key, "of", MethodType.methodType(key, String.class));

        Method byIdMethod = items.getMethod("byId", key);
        Class<?> definition = byIdMethod.getReturnType();
        MethodHandle byId = LOOKUP.findStatic(items, "byId", MethodType.methodType(definition, key));
        MethodHandle build = switch (definition.getName()) {
            case CE_PACKAGE + "core.item.CustomItem" -> LOOKUP.findVirtual(
                    definition, "buildItemStack", MethodType.methodType(Object.class, int.class));
            case CE_PACKAGE + "bukkit.item.BukkitItemDefinition" -> bindBukkitBuild(loader, definition);
            default -> throw new NoSuchMethodException("CraftEngineItems.byId(Key) 返回 " + definition.getName());
        };
        return new ItemProxy(loader, items, keyOf, byId, build);
    }

    private static MethodHandle bindBukkitBuild(ClassLoader loader, Class<?> definition)
            throws ReflectiveOperationException {
        Class<?> context = Class.forName(CE_PACKAGE + "core.item.ItemBuildContext", false, loader);
        MethodHandle empty = LOOKUP.findStatic(context, "empty", MethodType.methodType(context));
        MethodHandle build = LOOKUP.findVirtual(definition, "buildBukkitItem",
                MethodType.methodType(ItemStack.class, context, int.class));
        return MethodHandles.collectArguments(build, 1, empty);
    }

    @Override
    public @Nullable ItemStack create(NamespacedKey id, int amount) {
        Objects.requireNonNull(id, "id");
        if (amount < 1) {
            throw new IllegalArgumentException("物品数量必须大于 0");
        }

        try {
            Object key = (Object) this.keyOf.invokeExact(id.toString());
            Object definition = (Object) this.byId.invokeExact(key);
            return definition == null ? null : (ItemStack) this.build.invokeExact(definition, amount);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("CE 物品构建失败: " + id, e);
        }
    }

    @Override
    public @Nullable NamespacedKey id(ItemStack stack) {
        return this.bindings.key(this.customId.call(Objects.requireNonNull(stack, "stack")));
    }

    @Override
    public Set<NamespacedKey> registeredIds() {
        return this.bindings.keys(((Map<?, ?>) this.loadedItems.call()).keySet());
    }

    @Override
    public Set<NamespacedKey> idsInTag(NamespacedKey tag) {
        Collection<?> items = (Collection<?>) this.itemIdsByTag.call(this.manager.call(), this.bindings.ceKey(tag));
        Set<NamespacedKey> result = new LinkedHashSet<>();
        for (Object item : items) {
            result.add(this.bindings.key(this.uniqueKey.call(item)));
        }
        return Set.copyOf(result);
    }
}
