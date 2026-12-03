## API 仓库

```kotlin
repositories {
    mavenCentral()
    mavenLocal() // 先在本库运行 ./gradlew publishToMavenLocal
}
```

```kotlin
dependencies {
    implementation("cn.nicoppa.minecraft:craftengine-reflection:0.3.0-SNAPSHOT")
}

tasks {
    shadowJar {
        relocate("cn.nicoppa.minecraft.craftenginereflection", "your.domain.libs.craftenginereflection")
        relocate("org.objectweb.asm", "your.domain.libs.asm")
    }
}
```

使用 JDK 25 构建，产物面向 Java 17。上面的打包配置适用于使用 Shadow 的宿主插件。

## 使用示例

### 前置准备

宿主插件需要声明 CraftEngine 依赖。

```yaml
# plugin.yml
depend: [CraftEngine]
```

如果使用 `paper-plugin.yml`，请在 `dependencies.server` 下将 CraftEngine 声明为必需依赖，并设置 `load: BEFORE` 和 `join-classpath: true`。

```java
import cn.nicoppa.minecraft.craftenginereflection.CraftEngineReflection;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public static CraftEngineReflection init(JavaPlugin plugin) {
    Plugin craftEngine = Objects.requireNonNull(
            plugin.getServer().getPluginManager().getPlugin("CraftEngine"));
    return CraftEngineReflection.connect(craftEngine);
}
```

### 基础操作

```java
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

// 在 CE 完成物品加载后调用
var items = reflection.items();
ItemStack item = items.create(new NamespacedKey("my_pack", "my_item"), 3);
if (item == null) {
    return; // 当前注册表没有此物品
}
NamespacedKey id = items.id(item);
```

### 反射代理

绑定依据是服务器上实际加载的 CE JAR。能用原生方法时直接绑定。类名或入口变化时，尝试有相同语义的候选。可选能力可先通过 `supports…()` 查询。未支持的操作会明确抛出 `UnsupportedOperationException`。

同一个测试插件已在 CE 免费版 0.0.67、26.5、26.11、26.10 快照以及付费版 26.11 快照上验证。

> 目标方法示例
>
> ```java
> // 旧版 CustomItem
> buildItemStack(int amount)
>
> // 新版 BukkitItemDefinition
> buildBukkitItem(ItemBuildContext context, int amount)
> ```

> 代理接口示例
>
> ```java
> public interface ItemAccess {
>     @Nullable ItemStack create(NamespacedKey id, int amount);
>     @Nullable NamespacedKey id(ItemStack stack);
>     Set<NamespacedKey> registeredIds();
>     Set<NamespacedKey> idsInTag(NamespacedKey tag);
> }
> ```

```java
import java.lang.invoke.MethodType;

var members = reflection.members();
Class<?> keyType = members.type("core.util.Key");
var keyOf = members.staticMethod(keyType, "of", MethodType.methodType(keyType, String.class));
Object key = keyOf.invoke("my_pack:my_item");
```

```java
import cn.nicoppa.minecraft.craftenginereflection.BlockBehavior;
import cn.nicoppa.minecraft.craftenginereflection.BlockController;
import cn.nicoppa.minecraft.craftenginereflection.BlockEntityData;
import org.bukkit.NamespacedKey;

var extensions = reflection.blockExtensions();
var id = new NamespacedKey("my_pack", "counter");
if (extensions.supportsEntityControllers()) {
    extensions.registerEntity(plugin, id, definition -> new BlockBehavior() {
        @Override
        public Result interact(Interaction interaction) {
            return Result.SUCCESS;
        }
    }, definition -> new BlockController() {
        private int count;

        @Override
        public void load(BlockEntityData data) {
            count = data.getInt("count", 0);
        }

        @Override
        public void save(BlockEntityData data) {
            data.putInt("count", count);
        }
    }, false);
}
```

在 CE 解析资源包前注册行为，在方块配置中将注册 ID 写为 `behavior.type`。最后一个参数控制是否启用同步 tick。修改持久化数据后，在方块所属线程调用 `BlockEntityContext.markDirty()`。普通方块行为可直接使用 `register(...)`。
