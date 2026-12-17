package bighatstudios.trueupscaler.core;

import net.minecraft.launchwrapper.IClassTransformer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

/**
 * Wraps the world draw in EntityRenderer.updateCameraAndRender:
 *
 *     WorldScaler.begin();
 *     try { this.renderWorld(partialTicks, time); }
 *     catch (Throwable t) { WorldScaler.abort(); throw t; }
 *     WorldScaler.end();
 *
 * Those two are the only methods here taking (float, long), so the call is found
 * by descriptor. If there is not exactly one, the class is left alone and the mod
 * does nothing. Mods that call renderWorld themselves (portals, mirrors) are not
 * scaled.
 */
public class WorldRenderPatch implements IClassTransformer {

    private static final Logger LOG = LogManager.getLogger("True Upscaler");

    private static final String TARGET = "net.minecraft.client.renderer.EntityRenderer";
    private static final String OWNER  = "net/minecraft/client/renderer/EntityRenderer";
    private static final String DESC   = "(FJ)V";
    private static final String HOOKS  = "bighatstudios/trueupscaler/WorldScaler";

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || !TARGET.equals(transformedName)) return bytes;
        try {
            return patch(bytes);
        } catch (Throwable t) {
            LOG.error("Patching the world renderer failed, True Upscaler will do nothing", t);
            return bytes;
        }
    }

    private static byte[] patch(byte[] bytes) {
        ClassNode cls = new ClassNode();
        new ClassReader(bytes).accept(cls, 0);

        MethodNode     foundIn = null;
        MethodInsnNode call    = null;
        int count = 0;
        for (MethodNode m : cls.methods) {
            if (!DESC.equals(m.desc)) continue;
            for (AbstractInsnNode i = m.instructions.getFirst(); i != null; i = i.getNext()) {
                if (!(i instanceof MethodInsnNode)) continue;
                MethodInsnNode c = (MethodInsnNode) i;
                if (OWNER.equals(c.owner) && DESC.equals(c.desc) && !c.name.equals(m.name)) {
                    foundIn = m;
                    call = c;
                    count++;
                }
            }
        }
        if (count != 1) {
            LOG.error("Expected one world render call, found {}. True Upscaler will do nothing.", count);
            return bytes;
        }

        wrap(foundIn, call);
        ClassWriter out = new ClassWriter(0);
        cls.accept(out);
        LOG.info("World renderer patched");
        return out.toByteArray();
    }

    private static void wrap(MethodNode m, MethodInsnNode call) {
        LabelNode start = new LabelNode(), end = new LabelNode(), handler = new LabelNode();

        m.instructions.insertBefore(call, hook("begin"));
        m.instructions.insertBefore(call, start);
        m.instructions.insert(call, end);
        m.instructions.insert(end, hook("end"));

        // The handler sits after the method's last instruction, so no existing frame depends on it
        m.instructions.add(handler);
        m.instructions.add(new FrameNode(Opcodes.F_FULL,
                3, new Object[]{OWNER, Opcodes.FLOAT, Opcodes.LONG},
                1, new Object[]{"java/lang/Throwable"}));
        m.instructions.add(hook("abort"));
        m.instructions.add(new InsnNode(Opcodes.ATHROW));

        // Innermost block goes first
        m.tryCatchBlocks.add(0, new TryCatchBlockNode(start, end, handler, null));
    }

    private static MethodInsnNode hook(String name) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, name, "()V", false);
    }
}
