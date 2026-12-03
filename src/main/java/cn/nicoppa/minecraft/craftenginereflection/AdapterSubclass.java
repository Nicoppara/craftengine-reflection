package cn.nicoppa.minecraft.craftenginereflection;

import static org.objectweb.asm.Opcodes.AASTORE;
import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ANEWARRAY;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.POP;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.SIPUSH;
import static org.objectweb.asm.Opcodes.V17;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
        int bridgeSlot = 1 + Arrays.stream(parentArgs).mapToInt(Type::getSize).sum();
        code.visitVarInsn(ALOAD, bridgeSlot);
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

    void nativeCallback(Method target, String superMethod) {
        Type[] args = Type.getArgumentTypes(target);
        Type result = Type.getReturnType(target);
        String descriptor = Type.getMethodDescriptor(target);
        MethodVisitor parentCall = method(superMethod, descriptor);
        parentCall.visitVarInsn(ALOAD, 0);
        loadArgs(parentCall, args);
        parentCall.visitMethodInsn(INVOKESPECIAL, this.parent, target.getName(), descriptor, false);
        parentCall.visitInsn(result.getOpcode(IRETURN));
        end(parentCall);

        MethodVisitor code = method(target.getName(), descriptor);
        loadBridge(code);
        code.visitLdcInsn(target.getName());
        code.visitVarInsn(ALOAD, 0);
        code.visitIntInsn(SIPUSH, args.length);
        code.visitTypeInsn(ANEWARRAY, "java/lang/Object");
        int slot = 1;
        for (int i = 0; i < args.length; i++) {
            Type arg = args[i];
            code.visitInsn(DUP);
            code.visitIntInsn(SIPUSH, i);
            code.visitVarInsn(arg.getOpcode(ILOAD), slot);
            if (primitive(arg)) {
                String wrapper = wrapper(target.getParameterTypes()[i]);
                code.visitMethodInsn(INVOKESTATIC, wrapper, "valueOf",
                        "(" + arg.getDescriptor() + ")L" + wrapper + ";", false);
            }
            code.visitInsn(AASTORE);
            slot += arg.getSize();
        }
        code.visitMethodInsn(INVOKEVIRTUAL, Type.getInternalName(this.bridgeType), "nativeCallback",
                "(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;", false);
        if (result.equals(Type.VOID_TYPE)) {
            code.visitInsn(POP);
        } else if (primitive(result)) {
            Class<?> returnType = target.getReturnType();
            String wrapper = wrapper(returnType);
            code.visitTypeInsn(CHECKCAST, wrapper);
            code.visitMethodInsn(INVOKEVIRTUAL, wrapper, returnType.getName() + "Value",
                    "()" + result.getDescriptor(), false);
        } else {
            code.visitTypeInsn(CHECKCAST, result.getInternalName());
        }
        code.visitInsn(result.getOpcode(IRETURN));
        end(code);
    }

    private static boolean primitive(Type type) {
        return type.getSort() >= Type.BOOLEAN && type.getSort() <= Type.DOUBLE;
    }

    private static String wrapper(Class<?> primitive) {
        return Type.getInternalName(MethodType.methodType(primitive).wrap().returnType());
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
