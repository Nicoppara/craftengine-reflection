package cn.nicoppa.minecraft.craftenginereflection;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.jetbrains.annotations.Nullable;

public interface BlockBehavior {
    default Result interact(Interaction interaction) {
        return Result.PASS;
    }

    enum Result {
        PASS, FAIL, SUCCESS, SUCCESS_AND_CANCEL, TRY_EMPTY_HAND
    }

    record Interaction(Block block, @Nullable Player player, EquipmentSlot hand, BlockFace face,
                       boolean emptyHand, boolean secondaryUse, @Nullable BlockController controller) { }
}
