package cn.nicoppa.minecraft.craftenginereflection;

import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

public interface ItemAccess {
    /**
     * 使用无玩家上下文构建指定数量的 CE 物品。请在 CE 完成物品加载后调用。
     *
     * @return 新建的物品堆，当前 CE 注册表没有该 ID 时返回 null
     * @throws IllegalArgumentException 数量小于 1
     */
    @Nullable ItemStack create(NamespacedKey id, int amount);

    /** 读取现有物品的 CE ID。普通 Bukkit 物品返回 null。 */
    @Nullable NamespacedKey id(ItemStack stack);

    Set<NamespacedKey> registeredIds();

    Set<NamespacedKey> idsInTag(NamespacedKey tag);
}
