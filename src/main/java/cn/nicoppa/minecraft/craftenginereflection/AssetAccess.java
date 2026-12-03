package cn.nicoppa.minecraft.craftenginereflection;

import java.util.Map;
import java.util.List;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

public final class AssetAccess {
    private final Bindings bindings;
    private final Bindings.Call loadedFurniture;
    private final Bindings.Call furnitureByEntity;
    private final Bindings.Call furnitureId;
    private final Bindings.Call furnitureEntity;
    private final Bindings.Call placeFurniture;
    private final Bindings.Call removeFurniture;
    private final Bindings.Call rayTraceFurniture;
    private final Bindings.Call loadedImages;
    private final Bindings.Call imageById;
    private final Bindings.Call miniMessage;
    private final Bindings.Call codePoint;
    private final Bindings.Call modelMappings;

    AssetAccess(Bindings bindings) {
        this.bindings = bindings;
        Class<?> furniture = bindings.type("bukkit.api.CraftEngineFurniture");
        this.loadedFurniture = Bindings.staticCall(furniture, "loadedFurniture");
        this.furnitureByEntity = Bindings.staticCall(furniture, "getLoadedFurnitureByMetaEntity", Entity.class);
        this.furnitureId = Bindings.virtualCall(this.furnitureByEntity.returnType(), "id");
        this.furnitureEntity = Bindings.virtualCall(this.furnitureByEntity.returnType(), "bukkitEntity");
        this.placeFurniture = Bindings.staticCall(furniture, "place", Location.class, bindings.keyType(),
                String.class, boolean.class);
        this.removeFurniture = Bindings.staticCall(furniture, "remove", Entity.class, boolean.class, boolean.class);
        this.rayTraceFurniture = Bindings.staticCall(furniture, "rayTrace", Player.class, double.class);

        Class<?> images = bindings.type("bukkit.api.CraftEngineImages");
        this.loadedImages = Bindings.staticCall(images, "loadedImages");
        this.imageById = Bindings.staticCall(images, "byId", bindings.keyType());
        this.miniMessage = Bindings.virtualCall(this.imageById.returnType(), "miniMessageAt", int.class, int.class);
        this.codePoint = Bindings.virtualCall(this.imageById.returnType(), "codepointAt", int.class, int.class);

        this.modelMappings = bindings.firstStaticCall(List.of("core.item.network.ItemModelMappings",
                "core.item.processor.ObfuscatedItemModelProcessor"), "getMappings", Map.class);
    }

    public Set<NamespacedKey> furnitureIds() {
        return this.bindings.keys(((Map<?, ?>) this.loadedFurniture.call()).keySet());
    }

    public @Nullable NamespacedKey furnitureId(Entity entity) {
        Object furniture = this.furnitureByEntity.call(entity);
        return furniture == null ? null : this.bindings.key(this.furnitureId.call(furniture));
    }

    /** 放置家具并返回对应的 Bukkit 基础实体。 */
    public @Nullable Entity placeFurniture(Location location, NamespacedKey id, String variant, boolean sound) {
        return entity(this.placeFurniture.call(location, this.bindings.ceKey(id), variant, sound));
    }

    public boolean removeFurniture(Entity entity, boolean sound, boolean dropLoot) {
        return (boolean) this.removeFurniture.call(entity, sound, dropLoot);
    }

    public @Nullable Entity rayTraceFurniture(Player player, double distance) {
        return entity(this.rayTraceFurniture.call(player, distance));
    }

    public Set<NamespacedKey> imageIds() {
        return this.bindings.keys(((Map<?, ?>) this.loadedImages.call()).keySet());
    }

    public @Nullable String imageMiniMessage(NamespacedKey id, int x, int y) {
        Object image = this.imageById.call(this.bindings.ceKey(id));
        return image == null ? null : (String) this.miniMessage.call(image, x, y);
    }

    public @Nullable Integer imageCodePoint(NamespacedKey id, int x, int y) {
        Object image = this.imageById.call(this.bindings.ceKey(id));
        return image == null ? null : (int) this.codePoint.call(image, x, y);
    }

    public boolean supportsModelMappings() {
        return this.modelMappings != null;
    }

    /** 读取当前资源包的模型映射。该 ID 没有映射时返回 null。 */
    public @Nullable NamespacedKey mappedItemModel(NamespacedKey original) {
        if (!supportsModelMappings()) {
            throw new UnsupportedOperationException("当前 CE 不提供物品模型映射");
        }
        Map<?, ?> mappings = (Map<?, ?>) this.modelMappings.call();
        return this.bindings.key(mappings.get(this.bindings.ceKey(original)));
    }

    private @Nullable Entity entity(Object furniture) {
        return furniture == null ? null : (Entity) this.furnitureEntity.call(furniture);
    }
}
