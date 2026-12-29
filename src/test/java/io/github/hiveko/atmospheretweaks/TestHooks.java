package io.github.hiveko.atmospheretweaks;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Looks up every hook of the mod in the game's own classes: the class, the method, the call or field the hook names, and
 * whether the hook's parameters are the ones that place has. Hooks are named as text, so the compiler does not see a wrong
 * one; the game would stop at the start. Reads class files only.
 */
public final class TestHooks {
    private static final List<String> WRONG = new ArrayList<>();
    private static int checked;

    public static void main(String[] args) throws Exception {
        checked = 0;
        WRONG.clear();
        String config = Files.readString(Path.of(args.length == 0 ? "src/main/resources" : args[0],
            "atmosphere-tweaks.mixins.json"));
        var names = Pattern.compile("\"(\\w+(?:Mixin|Accessor))\"").matcher(config);
        while (names.find()) mixin(read("io/github/hiveko/atmospheretweaks/mixin/" + names.group(1)));
        for (String line : WRONG) System.out.println("WRONG " + line);
        if (!WRONG.isEmpty()) throw new AssertionError(WRONG.size() + " hooks do not fit");
        if (checked == 0) throw new AssertionError("No Mixin targets checked");
        System.out.println(checked + " hooks find their places in the game's classes");
    }

    private static ClassNode read(String name) throws Exception {
        try (var in = TestHooks.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (in == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T value(AnnotationNode node, String name) {
        if (node == null || node.values == null) return null;
        for (int i = 0; i < node.values.size(); i += 2) if (node.values.get(i).equals(name)) return (T) node.values.get(i + 1);
        return null;
    }

    private static List<AnnotationNode> all(List<AnnotationNode> visible, List<AnnotationNode> invisible) {
        List<AnnotationNode> all = new ArrayList<>();
        if (visible != null) all.addAll(visible);
        if (invisible != null) all.addAll(invisible);
        return all;
    }

    private static void mixin(ClassNode mixin) throws Exception {
        List<Object> targets = null;
        for (AnnotationNode a : all(mixin.visibleAnnotations, mixin.invisibleAnnotations)) {
            if (!a.desc.endsWith("/Mixin;")) continue;
            targets = new ArrayList<>();
            List<Type> classes = value(a, "value");
            if (classes != null) for (Type t : classes) targets.add(t.getInternalName());
            List<String> texts = value(a, "targets");
            if (texts != null) for (String t : texts) targets.add(t.replace('.', '/'));
        }
        for (Object target : targets) {
            ClassNode game = read((String) target);
            if (game == null && all(mixin.visibleAnnotations, mixin.invisibleAnnotations).stream().anyMatch(n -> n.desc.endsWith("/Pseudo;"))) {
                System.out.println("not looked at: " + mixin.name + ", which is for another mod (" + target + ")");
                continue;
            }
            if (game == null) {
                WRONG.add(mixin.name + ": no class " + target);
                continue;
            }
            for (MethodNode handler : mixin.methods) {
                for (AnnotationNode a : all(handler.visibleAnnotations, handler.invisibleAnnotations)) hook(mixin, game, handler, a);
            }
        }
    }

    private static void hook(ClassNode mixin, ClassNode game, MethodNode handler, AnnotationNode a) {
        String kind = a.desc.substring(a.desc.lastIndexOf('/') + 1, a.desc.length() - 1);
        String where = mixin.name.substring(mixin.name.lastIndexOf('/') + 1) + "." + handler.name;
        if (kind.equals("Accessor") || kind.equals("Invoker") || kind.equals("Shadow")) {
            String named = value(a, "value");
            Type result = Type.getReturnType(handler.desc);
            Type[] in = Type.getArgumentTypes(handler.desc);
            boolean found = switch (kind) {
                case "Accessor" -> game.fields.stream().anyMatch(f -> f.name.equals(named)
                    && f.desc.equals((result == Type.VOID_TYPE ? in[0] : result).getDescriptor()));
                case "Invoker" -> game.methods.stream().anyMatch(m -> m.name.equals(named) && m.desc.equals(handler.desc));
                default -> game.methods.stream().anyMatch(m -> m.name.equals(handler.name) && m.desc.equals(handler.desc));
            };
            checked++;
            if (!found) WRONG.add(where + ": " + kind + " " + (named == null ? handler.name : named) + " is not in " + game.name);
            return;
        }
        List<String> methods = value(a, "method");
        if (methods == null) return;
        Object at = value(a, "at");
        AnnotationNode point = at instanceof List<?> list ? (AnnotationNode) list.getFirst() : (AnnotationNode) at;
        String target = value(point, "target");
        Integer ordinal = value(point, "ordinal"), require = value(a, "require");
        for (String wanted : methods) {
            int bracket = wanted.indexOf('(');
            List<MethodNode> found = game.methods.stream().filter(m -> bracket < 0 ? m.name.equals(wanted) : (m.name + m.desc).equals(wanted)).toList();
            checked++;
            if (found.size() != 1) {
                WRONG.add(where + ": " + found.size() + " methods " + wanted + " in " + game.name);
                continue;
            }
            MethodNode method = found.getFirst();
            boolean still = (method.access & Opcodes.ACC_STATIC) != 0;
            if (still && (handler.access & Opcodes.ACC_STATIC) == 0) WRONG.add(where + ": " + wanted + " is static, the hook is not");
            String matched = null;
            int times = 0;
            if (target != null) {
                for (var instruction : method.instructions) {
                    String text = instruction instanceof MethodInsnNode m ? "L" + m.owner + ";" + m.name + m.desc
                        : instruction instanceof FieldInsnNode f ? "L" + f.owner + ";" + f.name + ":" + f.desc : null;
                    if (!target.equals(text)) continue;
                    times++;
                    matched = signature(instruction);
                }
                int least = Math.max(require == null ? 1 : require, ordinal == null ? 1 : ordinal + 1);
                if (times < least) WRONG.add(where + ": " + target + " is " + times + " times in " + wanted);
            }
            Type[] own = Type.getArgumentTypes(handler.desc);
            if (kind.equals("Inject")) {
                Type[] game1 = Type.getArgumentTypes(method.desc);
                boolean fits = own.length > 0 && !(own.length == 1 && own[0].getInternalName().endsWith("CallbackInfo")) || own.length == 1;
                // Either the method's parameters and the callback, or the callback alone; more may follow (@Local).
                if (!own[0].getClassName().contains("CallbackInfo")) {
                    fits = own.length > game1.length;
                    for (int i = 0; fits && i < game1.length; i++) fits = own[i].equals(game1[i]);
                    fits = fits && own[game1.length].getClassName().contains("CallbackInfo");
                }
                String info = Type.getReturnType(method.desc) == Type.VOID_TYPE ? "CallbackInfo" : "CallbackInfoReturnable";
                boolean right = java.util.Arrays.stream(own).anyMatch(t -> t.getClassName().endsWith("." + info));
                if (!fits || !right) WRONG.add(where + ": its parameters " + handler.desc + " do not fit " + method.desc);
            } else if (kind.equals("WrapOperation") && matched != null) {
                String given = handler.desc.substring(0, handler.desc.indexOf("Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;"));
                String result = handler.desc.substring(handler.desc.indexOf(')'));
                if (!(given + result).equals(matched)) WRONG.add(where + ": " + given + result + " in place of " + matched);
            } else if (kind.equals("ModifyExpressionValue") && matched != null) {
                String result = matched.substring(matched.indexOf(')') + 1);
                if (!handler.desc.startsWith("(" + result) || !handler.desc.endsWith(")" + result)) WRONG.add(where + ": " + handler.desc + " for a value " + result);
            }
        }
    }

    /** What a wrapper of this call gets and gives back: the object it is called on, then its parameters. */
    private static String signature(org.objectweb.asm.tree.AbstractInsnNode instruction) {
        if (instruction instanceof MethodInsnNode m) {
            boolean still = m.getOpcode() == Opcodes.INVOKESTATIC;
            return still ? m.desc : "(L" + m.owner + ";" + m.desc.substring(1);
        }
        FieldInsnNode f = (FieldInsnNode) instruction;
        return "(L" + f.owner + ";)" + f.desc;
    }
}
