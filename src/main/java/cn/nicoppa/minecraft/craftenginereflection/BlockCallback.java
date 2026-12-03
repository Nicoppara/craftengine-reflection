package cn.nicoppa.minecraft.craftenginereflection;

import java.util.concurrent.Callable;
import org.jetbrains.annotations.Nullable;

// 在 CE 调用方块行为的线程上执行
// 应按目标服务端核对原生参数和返回值
@FunctionalInterface
public interface BlockCallback {
    // 返回值须符合回调声明的 JVM 类型
    // void 回调可返回 null
    @Nullable Object invoke(Context context) throws Exception;

    record Context(BlockExtensions.Definition definition, String name, @Nullable Object nativeBlock,
                   Object[] arguments, @Nullable Callable<?> vanillaContinuation, Callable<?> defaultBehavior) {
        // 调用 CE 父类的同名方法
        // 只在当前回调期间使用
        public @Nullable Object callDefault() throws Exception {
            return this.defaultBehavior.call();
        }
    }
}
