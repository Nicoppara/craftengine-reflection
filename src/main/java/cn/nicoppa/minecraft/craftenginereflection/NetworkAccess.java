package cn.nicoppa.minecraft.craftenginereflection;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

// 使用 CE 连接查询协议、发送封包和拦截原生封包
public final class NetworkAccess {
    private static final Logger LOGGER = Logger.getLogger(NetworkAccess.class.getName());

    private final Bindings bindings;
    private final Bindings.Call manager;
    private final Bindings.Call user;
    private final Bindings.Call channel;
    private final Bindings.Call protocol;
    private final Bindings.Call protocolId;
    private final Bindings.Call protocolName;
    private final Bindings.Call decoderState;
    private final Bindings.Call encoderState;
    private final Bindings.Call send;
    private final Bindings.Call sendAll;
    private volatile @Nullable PayloadAccess payload;

    NetworkAccess(Bindings bindings) {
        this.bindings = bindings;
        Class<?> owner = bindings.type("bukkit.plugin.network.BukkitNetworkManager");
        Class<?> userType = bindings.type("core.plugin.network.NetWorkUser");
        this.manager = Bindings.staticCall(owner, "instance");
        this.user = Bindings.virtualCall(owner, "getUser", Player.class);
        this.channel = Bindings.virtualCall(userType, "nettyChannel");
        this.protocol = Bindings.virtualCall(userType, "protocolVersion");
        this.protocolId = Bindings.virtualCall(this.protocol.returnType(), "getId");
        this.protocolName = Bindings.virtualCall(this.protocol.returnType(), "getName");
        this.decoderState = Bindings.virtualCall(userType, "decoderState");
        this.encoderState = Bindings.virtualCall(userType, "encoderState");
        this.send = Bindings.virtualCall(owner, "sendPacket", userType, Object.class, boolean.class, Runnable.class);
        this.sendAll = Bindings.virtualCall(owner, "sendPackets", userType, List.class, boolean.class, Runnable.class);
    }

    public record Protocol(int id, String name, String incomingState, String outgoingState) {
    }

    public enum Direction {
        INCOMING, OUTGOING
    }

    public record Packet(Direction direction, Object handle) {
    }

    @FunctionalInterface
    public interface Interceptor {
        // 返回原封包、替代封包或 null
        // null 表示取消转发
        @Nullable Object intercept(Packet packet);
    }

    public interface Subscription extends AutoCloseable {
        // 在连接的 Netty 线程移除回调
        @Override
        void close();
    }

    // 读取 CE 连接的协议和收发状态
    // CE 连接或协议对象尚未初始化时返回 null
    public @Nullable Protocol protocol(Player player) {
        Object user = this.user.call(this.manager.call(), Objects.requireNonNull(player, "player"));
        if (user == null) {
            return null;
        }
        Object version = this.protocol.call(user);
        if (version == null) {
            return null;
        }
        int id = (int) this.protocolId.call(version);
        String name = (String) this.protocolName.call(version);
        if (id < 0 && player.getProtocolVersion() > 0) {
            id = player.getProtocolVersion();
            if (id == Bukkit.getUnsafe().getProtocolVersion()) {
                name = Bukkit.getMinecraftVersion();
            }
        }
        return new Protocol(id, name,
                ((Enum<?>) this.decoderState.call(user)).name(), ((Enum<?>) this.encoderState.call(user)).name());
    }

    // 发送原生封包
    // flush 控制是否立即刷新，afterSend 的调用时机遵循当前 CE
    public void send(Player player, Object packet, boolean flush, @Nullable Runnable afterSend) {
        Object manager = this.manager.call();
        this.send.call(manager, requireUser(manager, player), Objects.requireNonNull(packet, "packet"), flush, afterSend);
    }

    // 通过同一个 CE 连接按列表顺序发送原生封包
    public void sendAll(Player player, List<?> packets, boolean flush, @Nullable Runnable afterSend) {
        Object manager = this.manager.call();
        this.sendAll.call(manager, requireUser(manager, player), List.copyOf(packets), flush, afterSend);
    }

    // 缺少发送入口时返回 false，访问失败时保留绑定异常
    public boolean supportsCustomPayload() {
        PayloadAccess access = payloadAccess();
        return access.nativeSend() != null || access.raw() != null;
    }

    // 发送并立即刷新自定义频道负载
    // 缺少 CE 入口时使用等价的原版封包
    public void sendCustomPayload(Player player, NamespacedKey id, byte[] bytes) {
        PayloadAccess access = payloadAccess();
        if (access.nativeSend() != null) {
            access.nativeSend().call(requireUser(this.manager.call(), player), this.bindings.ceKey(id), bytes.clone());
            return;
        }
        if (access.raw() == null) {
            throw new UnsupportedOperationException("当前 CE 和服务端缺少自定义负载发送入口");
        }
        send(player, access.raw().create(id, bytes.clone()), true, null);
    }

    private PayloadAccess payloadAccess() {
        PayloadAccess access = this.payload;
        if (access != null) {
            return access;
        }
        synchronized (this) {
            if (this.payload == null) {
                Class<?> userType = this.bindings.type("core.plugin.network.NetWorkUser");
                Bindings.Call nativeSend = Bindings.optionalCall(userType, "sendCustomPayload", false,
                        this.bindings.keyType(), byte[].class);
                RawPayload raw = nativeSend == null ? RawPayload.bind(this.bindings.members()) : null;
                this.payload = new PayloadAccess(nativeSend, raw);
            }
            return this.payload;
        }
    }

    // 回调运行在 Netty 线程
    // 需要操作 Bukkit 世界时请转交给所属线程
    public CompletableFuture<Subscription> observe(Player player, Consumer<Packet> observer) {
        Objects.requireNonNull(observer, "observer");
        return intercept(player, packet -> {
            observer.accept(packet);
            return packet.handle();
        });
    }

    // 在原生封包与游戏连接之间安装拦截器，替换封包要符合当前协议状态
    // 连接关闭时自动解除订阅，宿主停用前应关闭仍在使用的订阅
    public CompletableFuture<Subscription> intercept(Player player, Interceptor interceptor) {
        Objects.requireNonNull(interceptor, "interceptor");
        Channel channel = (Channel) this.channel.call(requireUser(this.manager.call(), player));
        CompletableFuture<Subscription> result = new CompletableFuture<>();
        try {
            channel.eventLoop().execute(() -> install(channel, interceptor, result));
        } catch (RuntimeException e) {
            result.completeExceptionally(e);
        }
        return result;
    }

    private Object requireUser(Object manager, Player player) {
        Object user = this.user.call(manager, Objects.requireNonNull(player, "player"));
        if (user == null) {
            throw new IllegalStateException("CE 尚未建立玩家连接 " + player.getName());
        }
        return user;
    }

    private static void install(Channel channel, Interceptor interceptor, CompletableFuture<Subscription> result) {
        try {
            if (!channel.isActive()) {
                throw new IllegalStateException("玩家连接已关闭");
            }
            ChannelPipeline pipeline = channel.pipeline();
            if (pipeline.context("packet_handler") == null) {
                throw new UnsupportedOperationException("当前连接缺少原生封包入口 packet_handler");
            }
            PacketHandler handler = new PacketHandler(interceptor);
            pipeline.addBefore("packet_handler", null, handler);
            Subscription subscription = () -> {
                handler.interceptor = null;
                if (channel.isOpen()) {
                    channel.eventLoop().execute(() -> remove(pipeline, handler));
                }
            };
            if (!result.complete(subscription)) {
                remove(pipeline, handler);
            }
        } catch (RuntimeException e) {
            result.completeExceptionally(e);
        }
    }

    private static void remove(ChannelPipeline pipeline, PacketHandler handler) {
        if (pipeline.context(handler) != null) {
            pipeline.remove(handler);
        }
    }

    private record PayloadAccess(@Nullable Bindings.Call nativeSend, @Nullable RawPayload raw) {
    }

    private record RawPayload(Bindings.Call identifier, Bindings.Call data, Bindings.Call packet) {
        static @Nullable RawPayload bind(CraftEngineMembers members) {
            try {
                Class<?> contents = members.type("net.minecraft.network.protocol.common.custom.CustomPacketPayload");
                Class<?> raw = members.type("net.minecraft.network.protocol.common.custom.DiscardedPayload");
                Class<?> wrapper = members.type("net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket");
                Class<?> id = raw.getMethod("id").getReturnType();
                return new RawPayload(new Bindings.Call(members.staticMethod(id, "parse", MethodType.methodType(id,
                        String.class))), new Bindings.Call(members.constructor(raw, id, byte[].class)),
                        new Bindings.Call(members.constructor(wrapper, contents)));
            } catch (ClassNotFoundException | NoSuchMethodException e) {
                return null;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("无法访问服务端自定义负载入口", e);
            }
        }

        Object create(NamespacedKey id, byte[] bytes) {
            return this.packet.call(this.data.call(this.identifier.call(id.toString()), bytes));
        }
    }

    private static final class PacketHandler extends ChannelDuplexHandler {
        private volatile @Nullable Interceptor interceptor;

        PacketHandler(Interceptor interceptor) {
            this.interceptor = interceptor;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object message) {
            Object output = apply(Direction.INCOMING, message);
            if (output != null) {
                ctx.fireChannelRead(output);
            }
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
            Object output = apply(Direction.OUTGOING, message);
            if (output == null) {
                promise.trySuccess();
            } else {
                ctx.write(output, promise);
            }
        }

        private @Nullable Object apply(Direction direction, Object message) {
            Interceptor current = this.interceptor;
            if (current == null) {
                return message;
            }
            Object output;
            try {
                output = current.intercept(new Packet(direction, message));
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "CE 封包拦截回调失败", e);
                return message;
            }
            if (output != message) {
                ReferenceCountUtil.release(message);
            }
            return output;
        }
    }
}
