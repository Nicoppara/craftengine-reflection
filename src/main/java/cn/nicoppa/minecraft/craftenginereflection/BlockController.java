package cn.nicoppa.minecraft.craftenginereflection;

/** 每个已放置的 CE 方块实体使用一个控制器实例。 */
public interface BlockController {
    default void load(BlockEntityData data) { }

    default void save(BlockEntityData data) { }

    default void onLoad(BlockEntityContext context) { }

    default void onUnload(BlockEntityContext context) { }

    default void onRemove(BlockEntityContext context) { }

    default void tick(BlockEntityContext context) { }
}
