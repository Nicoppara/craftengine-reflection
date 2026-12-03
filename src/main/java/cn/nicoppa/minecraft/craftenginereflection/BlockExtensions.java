package cn.nicoppa.minecraft.craftenginereflection;

import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

public final class BlockExtensions {
    private final Bindings bindings;
    private final Supplier<BlockAccess> blocks;
    private final RegistrationAccess registrations;
    private final Class<?> nativeBehavior;
    private final Class<?> definitionType;
    private final Class<?> stateType;
    private final Class<?> posType;
    private final Bindings.Call definitionId;
    private final Bindings.Call configValues;
    private final Bindings.Call contextWorld;
    private final Bindings.Call contextPos;
    private final Bindings.Call contextPlayer;
    private final Bindings.Call platformPlayer;
    private final Bindings.Call contextHand;
    private final Bindings.Call contextFace;
    private final Bindings.Call secondaryUse;
    private final Bindings.Call posX;
    private final Bindings.Call posY;
    private final Bindings.Call posZ;
    private final Bindings.Call platformWorld;
    private final Method useWithItem;
    private final Method useWithoutItem;
    private final Map<Plugin, ChunkCallbacks> fallbacks = new ConcurrentHashMap<>();
    private final Map<BlockBehavior.Result, Object> nativeResults = new EnumMap<>(BlockBehavior.Result.class);
    private final Bindings.Call behaviorConstructor;
    private final @Nullable EntityBindings entityBindings;
    private final @Nullable Bindings.MissingMember missingEntityMember;

    BlockExtensions(Bindings bindings, Supplier<BlockAccess> blocks, RegistrationAccess registrations) {
        this.bindings = bindings;
        this.blocks = blocks;
        this.registrations = registrations;
        this.nativeBehavior = bindings.type("bukkit.block.behavior.BukkitBlockBehavior");
        Class<?> factory = bindings.type("core.block.behavior.BlockBehaviorFactory");
        Method create = declared(factory, "create");
        this.definitionType = create.getParameterTypes()[0];
        Class<?> config = create.getParameterTypes()[1];
        this.configValues = Map.class.isAssignableFrom(config) ? null : Bindings.virtualCall(config, "values");
        this.definitionId = Bindings.virtualCall(this.definitionType, "id");
        this.stateType = bindings.type("core.block.ImmutableBlockState");
        this.posType = bindings.type("core.world.BlockPos");
        Class<?> context = bindings.type("core.world.context.UseOnContext");
        this.contextWorld = Bindings.virtualCall(context, "getLevel");
        this.contextPos = Bindings.virtualCall(context, "getClickedPos");
        this.contextPlayer = Bindings.virtualCall(context, "getPlayer");
        this.platformPlayer = Bindings.virtualCall(this.contextPlayer.returnType(), "platformPlayer");
        this.contextHand = Bindings.virtualCall(context, "getHand");
        this.contextFace = Bindings.virtualCall(context, "getClickedFace");
        this.secondaryUse = Bindings.virtualCall(context, "isSecondaryUseActive");
        this.posX = Bindings.virtualCall(this.posType, "x");
        this.posY = Bindings.virtualCall(this.posType, "y");
        this.posZ = Bindings.virtualCall(this.posType, "z");
        this.platformWorld = Bindings.virtualCall(this.contextWorld.returnType(), "platformWorld");
        this.useWithItem = method(this.nativeBehavior, "useOnBlock", context, this.stateType);
        this.useWithoutItem = method(this.nativeBehavior, "useWithoutItem", context, this.stateType);
        Bindings.Call resultByName = Bindings.staticCall(this.useWithItem.getReturnType(), "valueOf", String.class);
        for (BlockBehavior.Result result : BlockBehavior.Result.values()) {
            this.nativeResults.put(result, resultByName.call(result.name()));
        }
        this.behaviorConstructor = generateBehavior(null);
        EntityBindings available = null;
        Bindings.MissingMember missing = null;
        try {
            available = bindEntityControllers();
        } catch (Bindings.MissingMember e) {
            missing = e;
        }
        this.entityBindings = available;
        this.missingEntityMember = missing;
    }

    public record Definition(NamespacedKey id, Map<String, Object> config) {
        public Definition {
            config = Collections.unmodifiableMap(new LinkedHashMap<>(config));
        }
    }

    /** 在 CE 解析资源包前注册。 */
    public void register(NamespacedKey id, Function<Definition, BlockBehavior> behavior) {
        register(id, behavior, null, false, null);
    }

    /** 当前 CE 是否提供完整的方块实体控制器入口。 */
    public boolean supportsEntityControllers() {
        return this.entityBindings != null;
    }

    /** 注册一个为每个已放置方块创建持久化控制器的行为。 */
    public void registerEntity(Plugin owner, NamespacedKey id, Function<Definition, BlockBehavior> behavior,
                               Function<Definition, BlockController> controller, boolean tick) {
        Objects.requireNonNull(owner, "owner");
        EntityBindings entity = requireEntityControllers();
        ChunkCallbacks fallback = !entity.legacy && entity.nativeUnload == null
                ? this.fallbacks.computeIfAbsent(owner, ChunkCallbacks::new)
                : null;
        register(id, behavior, Objects.requireNonNull(controller, "controller"), tick, fallback);
    }

    /** 在已加载的区块中查找该行为的控制器。 */
    public @Nullable BlockController controller(Block block, NamespacedKey behaviorId) {
        EntityBindings entity = requireEntityControllers();
        Object nativeController = this.blocks.get().loadedController(block);
        if (nativeController instanceof Carrier carrier) {
            return carrier.ceReflectionController().ownedBy(behaviorId);
        }
        if (nativeController == null || entity.compose == null) {
            return null;
        }
        BlockController[] found = new BlockController[1];
        Consumer<Carrier> collect = carrier -> {
            BlockController value = carrier.ceReflectionController().ownedBy(behaviorId);
            if (value != null) {
                found[0] = value;
            }
        };
        entity.compose.call(nativeController, Carrier.class, collect);
        return found[0];
    }

    private void register(NamespacedKey id, Function<Definition, BlockBehavior> behavior,
                          @Nullable Function<Definition, BlockController> controller, boolean tick,
                          @Nullable ChunkCallbacks fallback) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(behavior, "behavior");
        EntityBindings entity = controller == null ? null : requireEntityControllers();
        Object type = entity == null || entity.registerLegacyType == null ? null
                : entity.registerLegacyType.call(this.bindings.ceKey(id));
        this.registrations.register(RegistrationAccess.Kind.BLOCK_BEHAVIOR, id, args -> {
            Definition definition = definition(args[0], args[1]);
            Supplier<BlockController> create = controller == null ? null : () -> controller.apply(definition);
            BehaviorBridge bridge = new BehaviorBridge(id, Objects.requireNonNull(behavior.apply(definition)), create,
                    type, tick, fallback, entity);
            Bindings.Call constructor = entity == null ? this.behaviorConstructor : entity.behaviorConstructor;
            return constructor.call(args[0], bridge);
        });
    }

    private Definition definition(Object block, Object config) {
        Object values = this.configValues == null ? config : this.configValues.call(config);
        Map<String, Object> map = new LinkedHashMap<>();
        ((Map<?, ?>) values).forEach((key, value) -> map.put((String) key, value));
        return new Definition(this.bindings.key(this.definitionId.call(block)), map);
    }

    private Bindings.Call generateBehavior(@Nullable EntityBindings entity) {
        AdapterSubclass code = entity == null
                ? new AdapterSubclass(this.nativeBehavior, BehaviorBridge.class)
                : new AdapterSubclass(this.nativeBehavior, BehaviorBridge.class, entity.behavior);
        code.constructor(this.definitionType);
        try {
            code.delegate(this.useWithItem, "useWithItem", false);
            code.delegate(this.useWithoutItem, "useWithoutItem", false);
            if (entity != null && entity.legacy) {
                code.delegate(method(entity.behavior, "blockEntityType", this.stateType), "entityType", false);
                code.delegate(method(entity.behavior, "createBlockEntity", this.posType, this.stateType),
                        "legacyEntity", false);
                code.delegate(method(entity.behavior, "createSyncBlockEntityTicker", entity.worldType,
                        this.stateType, entity.legacyType), "legacyTicker", false);
            } else if (entity != null) {
                code.delegate(method(entity.behavior, "createBlockEntityController", entity.nativeEntity),
                        "modernController", false);
                code.delegate(method(entity.behavior, "initControllerId", int.class), "initControllerId", false);
            }
            return constructor(code.define(), this.definitionType, BehaviorBridge.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("无法生成 CE 方块行为适配类", e);
        }
    }

    private Bindings.Call generateController(EntityBindings entity) {
        AdapterSubclass code = new AdapterSubclass(entity.nativeController, EntityBridge.class, Carrier.class);
        Class<?>[] parameters = entity.legacy ? new Class<?>[]{entity.legacyType, this.posType, this.stateType}
                : new Class<?>[]{entity.nativeEntity};
        code.constructor(parameters);
        code.bridgeAccessor("ceReflectionController");
        try {
            code.delegate(declaredMethod(entity.nativeController, "saveCustomData", entity.tagType), "save", false);
            code.delegate(method(entity.nativeController, "loadCustomData", entity.tagType), "load", false);
            if (entity.legacy) {
                code.delegate(method(entity.nativeController, "setValid", boolean.class), "setValid", true);
                code.delegate(method(entity.nativeController, "preRemove"), "remove", true);
            } else {
                if (entity.nativeLoad != null) {
                    code.delegate(entity.nativeLoad, "activate", false);
                }
                if (entity.nativeUnload != null) {
                    code.delegate(entity.nativeUnload, "deactivate", false);
                }
                code.delegate(method(entity.nativeController, "onRemove"), "remove", false);
                code.delegate(method(entity.nativeController, "createBlockEntityTicker", entity.worldType, this.stateType),
                        "modernTicker", false);
            }
            Class<?>[] args = java.util.Arrays.copyOf(parameters, parameters.length + 1);
            args[parameters.length] = EntityBridge.class;
            return constructor(code.define(), args);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("无法生成 CE 方块实体适配类", e);
        }
    }

    private Object ticker(Class<?> tickerType) {
        return java.lang.reflect.Proxy.newProxyInstance(tickerType.getClassLoader(),
                new Class<?>[]{tickerType}, (instance, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(instance, method, args);
                    }
                    return switch (method.getName()) {
                        case "tick" -> {
                            ((Carrier) args[3]).ceReflectionController().tick();
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(instance);
                        case "equals" -> instance == args[0];
                        case "toString" -> "CraftEngineReflection 方块实体定时器";
                        default -> throw new UnsupportedOperationException(method.toString());
                    };
                });
    }

    private static Method declared(Class<?> factory, String name) {
        for (Method method : factory.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 2) {
                return method;
            }
        }
        throw new IllegalStateException("缺少 CE 工厂回调 " + factory.getName() + "." + name);
    }

    private static Method method(Class<?> type, String name, Class<?>... args) {
        Method method = optionalMethod(type, name, args);
        if (method == null) {
            throw new Bindings.MissingMember("缺少 CE 回调 " + type.getName() + "." + name);
        }
        return method;
    }

    private static Method declaredMethod(Class<?> type, String name, Class<?>... args) {
        try {
            return type.getDeclaredMethod(name, args);
        } catch (NoSuchMethodException e) {
            throw new Bindings.MissingMember("缺少 CE 回调 " + type.getName() + "." + name, e);
        }
    }

    private static @Nullable Method optionalMethod(Class<?> type, String name, Class<?>... args) {
        try {
            return type.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Bindings.Call constructor(Class<?> type, Class<?>... args) {
        try {
            return new Bindings.Call(CraftEngineMembers.LOOKUP.findConstructor(type,
                    MethodType.methodType(void.class, args)));
        } catch (NoSuchMethodException e) {
            throw new Bindings.MissingMember("缺少 CE 构造器 " + type.getName(), e);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("无法访问 CE 构造器 " + type.getName(), e);
        }
    }

    private EntityBindings requireEntityControllers() {
        if (this.entityBindings == null) {
            throw new UnsupportedOperationException("当前 CE 不支持方块实体控制器", this.missingEntityMember);
        }
        return this.entityBindings;
    }

    private EntityBindings bindEntityControllers() {
        Class<?> modern = this.bindings.optionalType("core.block.behavior.EntityBlock");
        Class<?> legacy = this.bindings.optionalType("core.block.behavior.EntityBlockBehavior");
        Bindings.MissingMember modernMissing = null;
        if (modern != null) {
            try {
                return new EntityBindings(modern, false);
            } catch (Bindings.MissingMember e) {
                modernMissing = e;
            }
        }
        if (legacy != null) {
            return new EntityBindings(legacy, true);
        }
        if (modernMissing != null) {
            throw modernMissing;
        }
        throw new Bindings.MissingMember("缺少 CE 方块实体行为接口");
    }

    private final class EntityBindings {
        private final Class<?> behavior;
        private final boolean legacy;
        private final Class<?> nativeController;
        private final Class<?> nativeEntity = bindings.type("core.block.entity.BlockEntity");
        private final Class<?> worldType = bindings.type("core.world.CEWorld");
        private final Class<?> tagType = bindings.type("libraries.nbt.CompoundTag");
        private final Class<?> tickerType = bindings.type("core.block.entity.tick.BlockEntityTicker");
        private final Class<?> legacyType;
        private final Method nativeLoad;
        private final Method nativeUnload;
        private final Bindings.Call compose;
        private final Bindings.Call registerLegacyType;
        private final Bindings.Call entityWorld = Bindings.virtualCall(this.nativeEntity, "world");
        private final Bindings.Call ceWorldWorld = Bindings.virtualCall(this.worldType, "world");
        private final Bindings.Call markDirty = Bindings.virtualCall(this.worldType, "blockEntityChanged", posType);
        private final Bindings.Call entityPos = Bindings.virtualCall(this.nativeEntity, "pos");
        private final Bindings.Call emptyTag = constructor(this.tagType);
        private final Bindings.Call readTag = Bindings.virtualCall(this.tagType, "getCompound", String.class);
        private final Bindings.Call writeTag = Bindings.virtualCall(this.tagType, "put", String.class,
                bindings.type("libraries.nbt.Tag"));
        private final StateTag.Access tagAccess = new StateTag.Access(this.tagType);
        private final Bindings.Call behaviorConstructor;
        private final Bindings.Call entityConstructor;

        EntityBindings(Class<?> behavior, boolean legacy) {
            this.behavior = behavior;
            this.legacy = legacy;
            this.nativeController = legacy ? this.nativeEntity : bindings.type("core.block.entity.BlockEntityController");
            this.legacyType = legacy ? bindings.type("core.block.entity.BlockEntityType") : null;
            this.nativeLoad = legacy ? null : optionalMethod(this.nativeController, "onLoad");
            this.nativeUnload = legacy ? null : optionalMethod(this.nativeController, "onUnload");
            this.compose = legacy ? null : Bindings.optionalCall(this.nativeController, "let", false,
                    Class.class, Consumer.class);
            this.registerLegacyType = legacy ? Bindings.staticCall(bindings.type("core.block.entity.BlockEntityTypes"),
                    "register", bindings.keyType()) : null;
            this.behaviorConstructor = generateBehavior(this);
            this.entityConstructor = generateController(this);
        }
    }

    interface Carrier {
        EntityBridge ceReflectionController();
    }

    final class BehaviorBridge {
        private final NamespacedKey id;
        private final BlockBehavior behavior;
        private final Supplier<BlockController> controller;
        private final Object type;
        private final Object ticker;
        private final ChunkCallbacks fallback;
        private final EntityBindings entityBindings;

        BehaviorBridge(NamespacedKey id, BlockBehavior behavior, @Nullable Supplier<BlockController> controller,
                       Object type, boolean tick, @Nullable ChunkCallbacks fallback, @Nullable EntityBindings entityBindings) {
            this.id = id;
            this.behavior = behavior;
            this.controller = controller;
            this.type = type;
            this.ticker = tick ? ticker(entityBindings.tickerType) : null;
            this.fallback = fallback;
            this.entityBindings = entityBindings;
        }

        public Object useWithItem(Object context, Object state) {
            return interact(context, false);
        }

        public Object useWithoutItem(Object context, Object state) {
            return interact(context, true);
        }

        private Object interact(Object context, boolean emptyHand) {
            World world = (World) platformWorld.call(contextWorld.call(context));
            Object pos = contextPos.call(context);
            Block block = world.getBlockAt((int) posX.call(pos), (int) posY.call(pos), (int) posZ.call(pos));
            Object player = contextPlayer.call(context);
            EquipmentSlot hand = ((Enum<?>) contextHand.call(context)).name().equals("OFF_HAND")
                    ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
            BlockFace face = BlockFace.valueOf(((Enum<?>) contextFace.call(context)).name());
            BlockBehavior.Interaction interaction = new BlockBehavior.Interaction(block,
                    player == null ? null : (Player) platformPlayer.call(player), hand, face, emptyHand,
                    (boolean) secondaryUse.call(context), this.controller == null ? null : controller(block, this.id));
            return nativeResults.get(Objects.requireNonNull(this.behavior.interact(interaction), "interaction result"));
        }

        public Object entityType(Object state) {
            return this.type;
        }

        public Object legacyEntity(Object pos, Object state) {
            EntityBridge bridge = new EntityBridge(this.id, this.controller.get(), pos, this.ticker, null,
                    this.entityBindings);
            Object entity = this.entityBindings.entityConstructor.call(this.type, pos, state, bridge);
            bridge.entity = entity;
            return entity;
        }

        public Object legacyTicker(Object world, Object state, Object type) {
            return this.ticker;
        }

        public Object modernController(Object entity) {
            EntityBridge bridge = new EntityBridge(this.id, this.controller.get(), this.entityBindings.entityPos.call(entity),
                    this.ticker, this.fallback, this.entityBindings);
            bridge.entity = entity;
            return this.entityBindings.entityConstructor.call(entity, bridge);
        }

        public void initControllerId(int id) {
            // 查找时按行为命名空间键筛选组合控制器
        }
    }

    final class EntityBridge implements BlockEntityContext {
        private final NamespacedKey id;
        private final BlockController controller;
        private final Object pos;
        private final Object ticker;
        private final ChunkCallbacks fallback;
        private final EntityBindings entityBindings;
        private Object entity;
        private boolean active;
        private ChunkAddress address;

        EntityBridge(NamespacedKey id, BlockController controller, Object pos, Object ticker,
                     @Nullable ChunkCallbacks fallback, EntityBindings entityBindings) {
            this.id = id;
            this.controller = Objects.requireNonNull(controller, "方块实体控制器");
            this.entityBindings = entityBindings;
            this.pos = pos;
            this.ticker = ticker;
            this.fallback = fallback;
        }

        BlockController ownedBy(NamespacedKey id) {
            return this.id.equals(id) ? this.controller : null;
        }

        public void save(Object root) {
            Object data = this.entityBindings.emptyTag.call();
            this.controller.save(new StateTag(this.entityBindings.tagAccess, data));
            this.entityBindings.writeTag.call(root, this.id.toString(), data);
        }

        public void load(Object root) {
            Object data = this.entityBindings.readTag.call(root, this.id.toString());
            this.controller.load(new StateTag(this.entityBindings.tagAccess, data == null ? this.entityBindings.emptyTag.call() : data));
        }

        public void setValid(boolean valid) {
            if (valid) {
                activate();
            } else {
                deactivate();
            }
        }

        public void activate() {
            if (!this.active) {
                if (this.fallback != null) {
                    World world = bukkitWorld();
                    if (world == null || !this.fallback.owner.isEnabled()) {
                        return;
                    }
                    this.address = new ChunkAddress(world.getUID(), x() >> 4, z() >> 4);
                    this.fallback.track(this.address, this);
                }
                this.active = true;
                this.controller.onLoad(this);
            }
        }

        public void deactivate() {
            if (this.active) {
                this.active = false;
                if (this.address != null) {
                    this.fallback.untrack(this.address, this);
                    this.address = null;
                }
                this.controller.onUnload(this);
            }
        }

        public void remove() {
            this.controller.onRemove(this);
            if (this.fallback != null) {
                deactivate();
            }
        }

        public Object modernTicker(Object world, Object state) {
            if (this.entityBindings.nativeLoad == null) {
                // CE 26.5 在实体激活时调用 ticker 工厂，即使最终没有启用 ticker
                activate();
            }
            return this.ticker;
        }

        void tick() {
            this.controller.tick(this);
        }

        @Override
        public int x() {
            return (int) posX.call(this.pos);
        }

        @Override
        public int y() {
            return (int) posY.call(this.pos);
        }

        @Override
        public int z() {
            return (int) posZ.call(this.pos);
        }

        @Override
        public @Nullable Block block() {
            World world = bukkitWorld();
            return world == null ? null : world.getBlockAt(x(), y(), z());
        }

        private @Nullable World bukkitWorld() {
            Object world = this.entityBindings.entityWorld.call(this.entity);
            return world == null ? null : (World) platformWorld.call(this.entityBindings.ceWorldWorld.call(world));
        }

        @Override
        public boolean markDirty() {
            Object world = this.entityBindings.entityWorld.call(this.entity);
            if (world == null) {
                return false;
            }
            this.entityBindings.markDirty.call(world, this.pos);
            return true;
        }
    }

    private record ChunkAddress(UUID world, int x, int z) { }

    private final class ChunkCallbacks implements Listener {
        private final Plugin owner;
        private final ConcurrentMap<ChunkAddress, Set<EntityBridge>> chunks = new ConcurrentHashMap<>();

        ChunkCallbacks(Plugin owner) {
            this.owner = owner;
            owner.getServer().getPluginManager().registerEvents(this, owner);
        }

        void track(ChunkAddress address, EntityBridge controller) {
            this.chunks.compute(address, (key, controllers) -> {
                Set<EntityBridge> set = controllers == null ? ConcurrentHashMap.newKeySet() : controllers;
                set.add(controller);
                return set;
            });
        }

        void untrack(ChunkAddress address, EntityBridge controller) {
            this.chunks.computeIfPresent(address, (key, controllers) -> {
                controllers.remove(controller);
                return controllers.isEmpty() ? null : controllers;
            });
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onUnload(ChunkUnloadEvent event) {
            ChunkAddress address = new ChunkAddress(event.getWorld().getUID(), event.getChunk().getX(),
                    event.getChunk().getZ());
            Set<EntityBridge> controllers = this.chunks.remove(address);
            if (controllers != null) {
                controllers.forEach(EntityBridge::deactivate);
            }
        }

        @EventHandler
        public void onDisable(PluginDisableEvent event) {
            if (event.getPlugin() == this.owner) {
                this.chunks.clear();
                fallbacks.remove(this.owner, this);
                HandlerList.unregisterAll(this);
            }
        }
    }
}
