package cn.nicoppa.minecraft.craftenginereflection;

import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

final class AdapterSubclass {
    private static final AtomicInteger IDS = new AtomicInteger();
    private static final String BRIDGE_FIELD = "bridge";

    private final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
    private final String name;
    private final String parent;
    private final Class<?> bridgeType;

    AdapterSubclass(Class<?> parent, Class<?> bridgeType, Class<?>... interfaces) {
        this.parent = Type.getInternalName(parent);
        this.bridgeType = bridgeType;
        this.name = Type.getInternalName(AdapterSubclass.class) + "$Generated" + IDS.incrementAndGet();
        String[] interfaceNames = Arrays.stream(interfaces).map(Type::getInternalName).toArray(String[]::new);
        this.writer.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, this.name, null, this.parent, interfaceNames);
        this.writer.visitField(ACC_PRIVATE | ACC_FINAL, BRIDGE_FIELD, Type.getDescriptor(bridgeType), null, null)
                .visitEnd();
    }

    void constructor(Class<?>... superParameters) {
        Type[] parentArgs = Arrays.stream(superParameters).map(Type::getType).toArray(Type[]::new);
        Type[] args = Arrays.copyOf(parentArgs, parentArgs.length + 1);
        args[parentArgs.length] = Type.getType(this.bridgeType);
        MethodVisitor code = method("<init>", Type.getMethodDescriptor(Type.VOID_TYPE, args));
        code.visitVarInsn(ALOAD, 0);
        loadArgs(code, parentArgs);
        code.visitMethodInsn(INVOKESPECIAL, this.parent, "<init>",
                Type.getMethodDescriptor(Type.VOID_TYPE, parentArgs), false);
        code.visitVarInsn(ALOAD, 0);
        code.visitVarInsn(ALOAD, parentArgs.length + 1);
        code.visitFieldInsn(PUTFIELD, this.name, BRIDGE_FIELD, Type.getDescriptor(this.bridgeType));
        code.visitInsn(RETURN);
        end(code);
    }

    void bridgeAccessor(String methodName) {
        MethodVisitor code = method(methodName, Type.getMethodDescriptor(Type.getType(this.bridgeType)));
        loadBridge(code);
        code.visitInsn(ARETURN);
        end(code);
    }

    void delegate(Method target, String bridgeMethod, boolean callSuper)
            throws NoSuchMethodException {
        Class<?>[] targetArgs = target.getParameterTypes();
        Class<?>[] bridgeArgs = new Class<?>[targetArgs.length];
        for (int i = 0; i < targetArgs.length; i++) {
            bridgeArgs[i] = targetArgs[i].isPrimitive() ? targetArgs[i] : Object.class;
        }
        Method callback = this.bridgeType.getMethod(bridgeMethod, bridgeArgs);
        Type[] args = Arrays.stream(targetArgs).map(Type::getType).toArray(Type[]::new);
        Type result = Type.getType(target.getReturnType());
        String targetDescriptor = Type.getMethodDescriptor(target);
        MethodVisitor code = method(target.getName(), targetDescriptor);
        if (callSuper) {
            code.visitVarInsn(ALOAD, 0);
            loadArgs(code, args);
            code.visitMethodInsn(INVOKESPECIAL, this.parent, target.getName(), targetDescriptor, false);
        }
        loadBridge(code);
        loadArgs(code, args);
        code.visitMethodInsn(INVOKEVIRTUAL, Type.getInternalName(this.bridgeType), callback.getName(),
                Type.getMethodDescriptor(callback), false);
        if (result.getSort() == Type.OBJECT || result.getSort() == Type.ARRAY) {
            code.visitTypeInsn(CHECKCAST, result.getInternalName());
        }
        code.visitInsn(result.getOpcode(IRETURN));
        end(code);
    }

    Class<?> define() throws IllegalAccessException {
        this.writer.visitEnd();
        return MethodHandles.lookup().defineClass(this.writer.toByteArray());
    }

    private MethodVisitor method(String name, String descriptor) {
        MethodVisitor code = this.writer.visitMethod(ACC_PUBLIC, name, descriptor, null, null);
        code.visitCode();
        return code;
    }

    private void loadBridge(MethodVisitor code) {
        code.visitVarInsn(ALOAD, 0);
        code.visitFieldInsn(GETFIELD, this.name, BRIDGE_FIELD, Type.getDescriptor(this.bridgeType));
    }

    private static void loadArgs(MethodVisitor code, Type[] args) {
        int slot = 1;
        for (Type arg : args) {
            code.visitVarInsn(arg.getOpcode(ILOAD), slot);
            slot += arg.getSize();
        }
    }

    private static void end(MethodVisitor code) {
        code.visitMaxs(0, 0);
        code.visitEnd();
    }
}
