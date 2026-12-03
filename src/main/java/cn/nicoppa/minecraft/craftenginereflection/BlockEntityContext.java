package cn.nicoppa.minecraft.craftenginereflection;

import org.bukkit.block.Block;
import org.jetbrains.annotations.Nullable;

public interface BlockEntityContext {
    int x();

    int y();

    int z();

    // 返回实体所在的方块
    // CE 尚未附加世界时返回 null
    @Nullable Block block();

    // 将 CE 区块标记为待保存
    // 请在方块所属线程调用
    boolean markDirty();
}
