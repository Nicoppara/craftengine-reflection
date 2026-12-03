package cn.nicoppa.minecraft.craftenginereflection;

import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.jetbrains.annotations.Nullable;

final class BlockProxy implements BlockAccess {
    private final Bindings bindings;
    private final Bindings.Call loaded;
    private final Bindings.Call byId;
    private final Bindings.Call state;
    private final Bindings.Call owner;
    private final Bindings.Call value;
    private final Bindings.Call id;
    private final Bindings.Call property;
    private final Bindings.Call readProperty;
    private final Bindings.Call propertyName;
    private final Bindings.Call defaultState;
    private final Bindings.Call settings;
    private final Bindings.Call tags;
    private final Bindings.Call place;
    private final Bindings.Call remove;
    private final Bindings.Call worlds;
    private final Bindings.Call world;
    private final Bindings.Call ceWorld;
    private final Bindings.Call position;
    private final Bindings.Call entityIfLoaded;
    private final Bindings.Call controller;
    private final Bindings.Call markDirty;

    BlockProxy(Bindings bindings) {
        this.bindings = bindings;
        Class<?> api = bindings.type("bukkit.api.CraftEngineBlocks");
        this.loaded = Bindings.staticCall(api, "loadedBlocks");
        this.byId = Bindings.staticCall(api, "byId", bindings.keyType());
        Class<?> definition = this.byId.returnType();
        this.state = Bindings.staticCall(api, "getCustomBlockState", Block.class);
        this.owner = Bindings.virtualCall(this.state.returnType(), "owner");
        this.value = Bindings.virtualCall(this.owner.returnType(), "value");
        this.id = Bindings.virtualCall(definition, "id");
        this.property = Bindings.virtualCall(definition, "getProperty", String.class);
        this.readProperty = Bindings.virtualCall(this.state.returnType(), "get", this.property.returnType());
        this.propertyName = Bindings.virtualCall(this.property.returnType(), "valueName", Comparable.class);
        this.defaultState = Bindings.virtualCall(definition, "defaultState");
        this.settings = Bindings.virtualCall(this.state.returnType(), "settings");
        this.tags = Bindings.virtualCall(this.settings.returnType(), "tags");
        this.place = Bindings.staticCall(api, "place", Location.class, bindings.keyType(), boolean.class);
        this.remove = Bindings.staticCall(api, "remove", Block.class);

        Class<?> worlds = bindings.type("bukkit.world.BukkitWorldManager");
        this.worlds = Bindings.staticCall(worlds, "instance");
        this.world = Bindings.virtualCall(worlds, "getWorld", UUID.class);
        Class<?> ceWorldType = bindings.type("core.world.CEWorld");
        this.ceWorld = ceWorldType.isAssignableFrom(this.world.returnType()) ? null
                : Bindings.virtualCall(this.world.returnType(), "ceWorld");
        Class<?> pos = bindings.type("core.world.BlockPos");
        try {
            this.position = new Bindings.Call(CraftEngineMembers.bindConstructor(pos,
                    MethodType.methodType(void.class, int.class, int.class, int.class)));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("缺少 CE BlockPos 构造器", e);
        }
        this.entityIfLoaded = Bindings.virtualCall(ceWorldType, "getBlockEntityAtIfLoaded", pos);
        this.controller = bindController(bindings, this.entityIfLoaded.returnType());
        this.markDirty = Bindings.virtualCall(ceWorldType, "blockEntityChanged", pos);
    }

    @Override
    public Set<NamespacedKey> registeredIds() {
        return this.bindings.keys(((Map<?, ?>) this.loaded.call()).keySet());
    }

    @Override
    public @Nullable NamespacedKey id(Block block) {
        Object state = this.state.call(block);
        return state == null ? null : this.bindings.key(this.id.call(definition(state)));
    }

    @Override
    public @Nullable String property(Block block, String name) {
        Object state = this.state.call(block);
        if (state == null) {
            return null;
        }
        Object property = this.property.call(definition(state), name);
        return property == null ? null : (String) this.propertyName.call(property, this.readProperty.call(state, property));
    }

    @Override
    public Set<NamespacedKey> tags(NamespacedKey id) {
        Object definition = this.byId.call(this.bindings.ceKey(id));
        return definition == null ? Set.of()
                : this.bindings.keys((Set<?>) this.tags.call(this.settings.call(this.defaultState.call(definition))));
    }

    @Override
    public boolean place(Location location, NamespacedKey id, boolean playSound) {
        return (boolean) this.place.call(location, this.bindings.ceKey(id), playSound);
    }

    @Override
    public boolean remove(Block block) {
        return (boolean) this.remove.call(block);
    }

    @Override
    public boolean hasLoadedEntity(Block block) {
        return loadedEntity(block) != null;
    }

    @Override
    public @Nullable Object loadedController(Block block) {
        Object entity = loadedEntity(block);
        return entity == null || this.controller == null ? entity : this.controller.call(entity);
    }

    private @Nullable Object loadedEntity(Block block) {
        Object world = ceWorld(block);
        return world == null ? null : this.entityIfLoaded.call(world, position(block));
    }

    @Override
    public boolean markEntityDirty(Block block) {
        Object world = ceWorld(block);
        if (world == null) {
            return false;
        }
        Object pos = position(block);
        if (this.entityIfLoaded.call(world, pos) == null) {
            return false;
        }
        this.markDirty.call(world, pos);
        return true;
    }

    private Object definition(Object state) {
        return this.value.call(this.owner.call(state));
    }

    private Object ceWorld(Block block) {
        if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) {
            return null;
        }
        Object world = this.world.call(this.worlds.call(), block.getWorld().getUID());
        return world == null || this.ceWorld == null ? world : this.ceWorld.call(world);
    }

    private Object position(Block block) {
        return this.position.call(block.getX(), block.getY(), block.getZ());
    }

    private static @Nullable Bindings.Call bindController(Bindings bindings, Class<?> entity) {
        try {
            return new Bindings.Call(bindings.members().getter(entity, "controller", entity.getField("controller").getType()));
        } catch (NoSuchFieldException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法访问 CE 方块实体控制器", e);
        }
    }
}
