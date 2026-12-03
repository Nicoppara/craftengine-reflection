package cn.nicoppa.minecraft.craftenginereflection;

import java.util.Set;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.jetbrains.annotations.Nullable;

public interface BlockAccess {
    Set<NamespacedKey> registeredIds();

    @Nullable NamespacedKey id(Block block);

    // 读取指定方块的 CE 属性配置值
    @Nullable String property(Block block, String name);

    Set<NamespacedKey> tags(NamespacedKey id);

    // 在目标方块所属线程放置 CE 方块
    boolean place(Location location, NamespacedKey id, boolean playSound);

    // 在目标方块所属线程移除 CE 方块
    boolean remove(Block block);

    // 判断该位置是否存在已加载的 CE 方块实体
    boolean hasLoadedEntity(Block block);

    // 返回当前 CE 控制器
    // 旧版返回方块实体，可通过 members() 绑定其成员
    @Nullable Object loadedController(Block block);

    // 将已加载的 CE 方块实体标记为待保存
    // 未加载时返回 false
    boolean markEntityDirty(Block block);
}
