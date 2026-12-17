package bighatstudios.trueupscaler;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.client.shader.ShaderGroup;

import org.lwjgl.opengl.ARBFramebufferObject;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.EXTFramebufferBlit;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Draws the world at a lower resolution, then scales it up to the screen.
 *
 * WorldRenderPatch calls begin() and end() either side of the game's world pass.
 * begin() swaps in a smaller framebuffer and display size, so the game, OptiFine
 * and other mods all draw at that size without knowing. end() puts the real ones
 * back and scales the picture over them. The HUD and menus come after that and
 * are drawn at full size as usual.
 *
 * Shader packs: OptiFine compares its buffers with the display size every world
 * frame and writes its last pass to the game's framebuffer, so the same swap
 * covers them. Never change the size between two world passes of one setting, or
 * it rebuilds its buffers every frame.
 *
 * Glowing mobs: the outline buffer has its own size, and drawing it at the wrong
 * one breaks the rest of the frame. It is rebuilt to match, then given back.
 *
 * Render thread only.
 */
public final class WorldScaler {

    // ---- Constants ----

    private static final int  MIN_SIZE         = 64;              // never draw the world smaller than this
    private static final int  OUTLINE_TRIES    = 3;               // outline rebuilds before giving up
    private static final long FPS_WARMUP_NANOS = 1_000_000_000L;  // skipped after a change, buffers are rebuilding
    private static final long FPS_MIN_NANOS    = 2_000_000_000L;  // shortest sample worth showing
    private static final int  FPS_UNLIMITED    = 260;             // the Max FPS slider's "unlimited"

    private static final int BYTES_COLOUR_DEPTH = 8;

    private static final int GL_READ_FRAMEBUFFER = 0x8CA8;
    private static final int GL_DRAW_FRAMEBUFFER = 0x8CA9;

    // ---- State ----

    private static boolean hooked;
    private static boolean failed;
    private static String  blocked;
    /** Set while the test runs, in place of the player's own on/off choice. */
    private static Boolean override;

    /** Kept for the whole session and only resized, as other code may hold on to it. */
    private static Framebuffer small;
    private static int     smallW, smallH;
    private static boolean smallInUse;

    private static boolean     active;
    private static Framebuffer realTarget;
    private static int         realW, realH;

    private static ShaderGroup ourOutlines;
    private static int         outlineTries;

    private static long scaledFrames;
    private static long fpsStart;
    private static long fpsLast;
    private static int  fpsFrames;

    private WorldScaler() {}

    // ---- Switches ----

    private static boolean wanted() {
        return override != null ? override : UpscalerSettings.isEnabled();
    }

    static void setOverride(Boolean on) {
        if (on == null && override == null) return;
        override = on;
        settingsChanged();
    }

    static void settingsChanged() {
        blocked = null;
        resetFps();
    }

    /** Why upscaling cannot run right now, or null if it can. */
    static String problem() {
        if (failed) return "Upscaling stopped after an error. See the log, then restart the game.";
        Minecraft mc = Minecraft.getMinecraft();
        if (!hooked && mc.world != null) return "The world renderer was not patched. See the log.";
        return findBlocker(mc);
    }

    /** One line for chat and the F3 screen. */
    public static String describe() {
        if (failed) return "stopped after an error, see the log";
        if (!hooked) return "not working: the world renderer was not patched, see the log";
        if (!wanted()) return "off";
        if (blocked != null) return "waiting: " + blocked;
        boolean fsr = UpscalerSettings.isFsr() && FsrPass.available();
        return "on, " + (fsr ? "FSR " : "basic ") + UpscalerSettings.getScale().label + " " + describeSize()
                + (OptiFineCompat.shaderPackLoaded() ? ", shader pack" : "");
    }

    /** For the F3 screen. */
    public static String describeWork() {
        long bytes = FsrPass.memory() + (smallInUse ? (long) smallW * smallH * BYTES_COLOUR_DEPTH : 0L);
        return "Scaled frames since launch: " + scaledFrames + ", video memory held: " + (bytes + 524_288L) / 1_048_576L + " MB";
    }

    // ---- Real screen size, for UpscalerApi ----

    public static boolean isActive() {
        return active;
    }

    public static int screenWidth() {
        return active ? realW : Minecraft.getMinecraft().displayWidth;
    }

    public static int screenHeight() {
        return active ? realH : Minecraft.getMinecraft().displayHeight;
    }

    public static ScaledResolution screenResolution() {
        Minecraft mc = Minecraft.getMinecraft();
        if (!active) return new ScaledResolution(mc);
        int w = mc.displayWidth, h = mc.displayHeight;
        mc.displayWidth = realW;
        mc.displayHeight = realH;
        try {
            return new ScaledResolution(mc);
        } finally {
            mc.displayWidth = w;
            mc.displayHeight = h;
        }
    }

    static String describeSize() {
        Minecraft mc = Minecraft.getMinecraft();
        return scaled(mc.displayWidth) + "x" + scaled(mc.displayHeight) + " to " + mc.displayWidth + "x" + mc.displayHeight;
    }

    // ---- Hooks (called by the patched EntityRenderer) ----

    public static void begin() {
        hooked = true;
        countFrame();
        if (active) restore();
        if (override != null && !(Minecraft.getMinecraft().currentScreen instanceof UpscalerScreen)) setOverride(null);
        if (failed || !wanted()) {
            if (holdsAnything()) release();
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        try {
            blocked = findBlocker(mc);
            if (blocked != null) {
                if (holdsAnything()) release();
                return;
            }
            realTarget = mc.getFramebuffer();
            realW = mc.displayWidth;
            realH = mc.displayHeight;
            int w = scaled(realW), h = scaled(realH);
            prepareTarget(w, h);

            Handles.TARGET.set(mc, small);
            active = true;
            mc.displayWidth = w;
            mc.displayHeight = h;

            matchOutlines(mc, w, h);
            small.bindFramebuffer(true);
        } catch (Throwable t) {
            if (active) restore();
            fail("Could not start the scaled world pass", t);
            mc.getFramebuffer().bindFramebuffer(true);
        }
    }

    public static void end() {
        if (!active) return;
        Framebuffer target = realTarget;
        int w = realW, h = realH;
        restore();
        if (failed) return;
        scaledFrames++;
        try {
            boolean drawn = UpscalerSettings.isFsr()
                    && FsrPass.draw(small, smallW, smallH, target, w, h, UpscalerSettings.getSharpness().strength);
            if (!drawn) {
                FsrPass.release();
                Blit.copy(small.framebufferObject, smallW, smallH, target.framebufferObject, w, h);
            }
        } catch (Throwable t) {
            fail("Could not copy the scaled world to the screen", t);
        }
        target.bindFramebuffer(true);
        GlStateManager.depthMask(true);
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
    }

    /** Drawing the world threw. The error carries on to the game after this. */
    public static void abort() {
        if (!active) return;
        Framebuffer target = realTarget;
        restore();
        target.bindFramebuffer(true);
    }

    // ---- Swap ----

    private static void restore() {
        Minecraft mc = Minecraft.getMinecraft();
        active = false;
        mc.displayWidth = realW;
        mc.displayHeight = realH;
        try {
            Handles.TARGET.set(mc, realTarget);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("The game's framebuffer could not be put back", e);
        } finally {
            realTarget = null;
        }
    }

    private static void prepareTarget(int w, int h) {
        boolean stencil = Minecraft.getMinecraft().getFramebuffer().isStencilEnabled();
        if (w != smallW || h != smallH) outlineTries = 0;
        if (small == null) {
            small = new Framebuffer(w, h, true);
        } else if (!smallInUse || w != smallW || h != smallH) {
            small.createBindFramebuffer(w, h);
        }
        smallW = w;
        smallH = h;
        if (!smallInUse) TrueUpscaler.LOG.info("Upscaling started, world drawn at {}", describeSize());
        smallInUse = true;
        if (stencil && !small.isStencilEnabled()) small.enableStencil();
    }

    /**
     * Gives everything back: the outline buffer to the game, our framebuffers to
     * the driver. Each part is tried even if another fails. The outlines wait
     * while framebuffers are off, as the game would not free the old ones.
     */
    private static void release() {
        Minecraft mc = Minecraft.getMinecraft();
        try {
            if (ourOutlines != null && OpenGlHelper.isFramebufferEnabled()) {
                ShaderGroup ours = ourOutlines;
                ourOutlines = null;
                outlineTries = 0;
                if (mc.renderGlobal != null && Handles.OUTLINE_GROUP.get(mc.renderGlobal) == ours) rebuildOutlines(mc.renderGlobal);
            }
        } catch (Throwable t) {
            fail("Could not give the glowing outline buffer back", t);
        }
        if (smallInUse) {
            smallInUse = false;
            try {
                free(small);
            } catch (Throwable t) {
                fail("Could not free the scaled world buffer", t);
            }
            FsrPass.release();
            TrueUpscaler.LOG.info("Upscaling stopped, buffers freed");
        }
        mc.getFramebuffer().bindFramebuffer(true);
    }

    private static boolean holdsAnything() {
        return smallInUse || ourOutlines != null && OpenGlHelper.isFramebufferEnabled();
    }

    /**
     * Frees a framebuffer's video memory. The game's own clean-up does nothing
     * while framebuffers are switched off (Fast Render), so it is done directly.
     */
    static void free(Framebuffer buffer) throws IllegalAccessException {
        if (OpenGlHelper.isFramebufferEnabled()) {
            buffer.deleteFramebuffer();
            return;
        }
        if (buffer.framebufferObject < 0) return;
        int texture = textureOf(buffer);
        int depth = Handles.DEPTH == null ? -1 : Handles.DEPTH.getInt(buffer);
        Blit.delete(buffer.framebufferObject, depth);
        buffer.framebufferObject = -1;
        if (depth >= 0) Handles.DEPTH.setInt(buffer, -1);
        if (texture >= 0) {
            GlStateManager.deleteTexture(texture);
            Handles.TEXTURE.setInt(buffer, -1);
        }
    }

    private static String findBlocker(Minecraft mc) {
        if (!OpenGlHelper.isFramebufferEnabled()) {
            String reason = OptiFineCompat.framebufferBlocker();
            return reason != null ? reason : "Framebuffers are off (fboEnable in options.txt).";
        }
        if (!Blit.supported()) return "This graphics driver cannot copy between framebuffers.";
        if (mc.displayWidth < MIN_SIZE || mc.displayHeight < MIN_SIZE) return "The window is too small.";
        return null;
    }

    private static int scaled(int full) {
        return Math.max(MIN_SIZE, Math.round(full * UpscalerSettings.getScale().factor));
    }

    // ---- Glowing outlines ----

    /** Runs with the small target already swapped in, so a rebuild picks up its size. */
    private static void matchOutlines(Minecraft mc, int w, int h) throws ReflectiveOperationException {
        RenderGlobal world = mc.renderGlobal;
        if (world == null || !Handles.outlinesReadable()) return;
        ShaderGroup group = (ShaderGroup) Handles.OUTLINE_GROUP.get(world);
        Framebuffer buffer = (Framebuffer) Handles.OUTLINE_TARGET.get(world);
        if (group == null || buffer == null) return;
        if (group == ourOutlines && Handles.WIDTH.getInt(buffer) == w && Handles.HEIGHT.getInt(buffer) == h) {
            outlineTries = 0;
            return;
        }
        if (outlineTries >= OUTLINE_TRIES) return;
        if (++outlineTries == OUTLINE_TRIES) {
            TrueUpscaler.LOG.warn("The glowing outline buffer does not keep the scaled size, glowing mobs may look wrong");
        }
        rebuildOutlines(world);
        ourOutlines = (ShaderGroup) Handles.OUTLINE_GROUP.get(world);
    }

    private static void rebuildOutlines(RenderGlobal world) throws ReflectiveOperationException {
        ShaderGroup old = (ShaderGroup) Handles.OUTLINE_GROUP.get(world);
        Handles.MAKE_OUTLINES.invoke(world);
        if (old != null && Handles.OUTLINE_GROUP.get(world) != old) old.deleteShaderGroup();
    }

    // ---- FPS sample (average since the last change) ----

    private static void resetFps() {
        fpsStart = System.nanoTime() + FPS_WARMUP_NANOS;
        fpsLast = fpsStart;
        fpsFrames = 0;
    }

    private static void countFrame() {
        long now = System.nanoTime();
        if (fpsStart == 0L) resetFps();
        if (now - fpsStart < 0L) return;
        fpsLast = now;
        fpsFrames++;
    }

    /** Average FPS since the last change, or 0 until it covers at least this long. */
    static double averageFps(long nanos) {
        long span = fpsLast - fpsStart;
        return fpsFrames < 2 || span < nanos ? 0.0D : (fpsFrames - 1) * 1.0E9D / span;
    }

    /** What is holding the FPS at this level apart from the hardware, or null. */
    static String fpsLimit(double fps) {
        Minecraft mc = Minecraft.getMinecraft();
        int limit = mc.gameSettings.limitFramerate;
        if (limit < FPS_UNLIMITED && fps > limit * 0.95D) return "the Max FPS setting (" + limit + ")";
        return mc.gameSettings.enableVsync ? "VSync" : null;
    }

    /** "61 FPS average over 12 s", or null until there is enough to go on. */
    public static String describeFps() {
        double fps = averageFps(FPS_MIN_NANOS);
        if (fps <= 0.0D) return null;
        String limit = fpsLimit(fps);
        return Math.round(fps) + " FPS average over " + (fpsLast - fpsStart) / 1_000_000_000L + " s"
                + (limit == null ? "" : " (held by " + limit + ", which hides any gain)");
    }

    // ---- Errors ----

    private static void fail(String what, Throwable t) {
        failed = true;
        TrueUpscaler.LOG.error(what + ". True Upscaler is off until the game restarts.", t);
    }

    /** The framebuffer's colour texture, or -1 if it cannot be read. */
    static int textureOf(Framebuffer buffer) throws IllegalAccessException {
        return Handles.TEXTURE == null ? -1 : Handles.TEXTURE.getInt(buffer);
    }

    // ---- Private game fields ----

    /**
     * Found by type where the class has only one of that type, otherwise by
     * name (runtime name first, then the development one).
     */
    private static final class Handles {

        static final Field  TARGET         = only(Minecraft.class, Framebuffer.class);
        static final Field  OUTLINE_GROUP  = only(RenderGlobal.class, ShaderGroup.class);
        static final Field  OUTLINE_TARGET = only(RenderGlobal.class, Framebuffer.class);
        static final Field  WIDTH          = named("field_147621_c", "framebufferWidth");
        static final Field  HEIGHT         = named("field_147618_d", "framebufferHeight");
        static final Field  TEXTURE        = named("field_147617_g", "framebufferTexture");
        static final Field  DEPTH          = named("field_147624_h", "depthBuffer");
        static final Method MAKE_OUTLINES  = method("func_174966_b", "makeEntityOutlineShader");

        static {
            if (!outlinesReadable()) {
                TrueUpscaler.LOG.warn("The glowing outline buffer was not found, glowing mobs may look wrong while scaling");
            }
        }

        static boolean outlinesReadable() {
            return OUTLINE_GROUP != null && OUTLINE_TARGET != null && WIDTH != null && HEIGHT != null && MAKE_OUTLINES != null;
        }

        private static Field only(Class<?> owner, Class<?> type) {
            Field found = null;
            for (Field f : owner.getDeclaredFields()) {
                if (f.getType() != type) continue;
                if (found != null) return null;
                found = f;
            }
            if (found != null) found.setAccessible(true);
            return found;
        }

        private static Field named(String... names) {
            for (String name : names) {
                try {
                    Field f = Framebuffer.class.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {
                }
            }
            return null;
        }

        private static Method method(String... names) {
            for (String name : names) {
                try {
                    Method m = RenderGlobal.class.getDeclaredMethod(name);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException ignored) {
                }
            }
            return null;
        }
    }

    // ---- Framebuffer copy ----

    /** Stretched colour copy, through whichever framebuffer API the driver has. */
    private static final class Blit {

        private static final int NONE = 0, CORE = 1, ARB = 2, EXT = 3;
        private static final int API  = pick();

        static boolean supported() {
            return API != NONE;
        }

        private static int pick() {
            ContextCapabilities caps = GLContext.getCapabilities();
            if (caps.OpenGL30) return CORE;
            if (caps.GL_ARB_framebuffer_object) return ARB;
            if (caps.GL_EXT_framebuffer_object && caps.GL_EXT_framebuffer_blit) return EXT;
            return NONE;
        }

        static void copy(int from, int fw, int fh, int to, int tw, int th) {
            boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            if (scissor) GL11.glDisable(GL11.GL_SCISSOR_TEST);
            bind(GL_READ_FRAMEBUFFER, from);
            bind(GL_DRAW_FRAMEBUFFER, to);
            switch (API) {
                case CORE:
                    GL30.glBlitFramebuffer(0, 0, fw, fh, 0, 0, tw, th, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
                    break;
                case ARB:
                    ARBFramebufferObject.glBlitFramebuffer(0, 0, fw, fh, 0, 0, tw, th, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
                    break;
                default:
                    EXTFramebufferBlit.glBlitFramebufferEXT(0, 0, fw, fh, 0, 0, tw, th, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
                    break;
            }
            if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
        }

        /** depth may be -1 for none. */
        static void delete(int framebuffer, int depth) {
            switch (API) {
                case CORE:
                    GL30.glDeleteFramebuffers(framebuffer);
                    if (depth >= 0) GL30.glDeleteRenderbuffers(depth);
                    break;
                case ARB:
                    ARBFramebufferObject.glDeleteFramebuffers(framebuffer);
                    if (depth >= 0) ARBFramebufferObject.glDeleteRenderbuffers(depth);
                    break;
                default:
                    EXTFramebufferObject.glDeleteFramebuffersEXT(framebuffer);
                    if (depth >= 0) EXTFramebufferObject.glDeleteRenderbuffersEXT(depth);
                    break;
            }
        }

        private static void bind(int target, int id) {
            switch (API) {
                case CORE:
                    GL30.glBindFramebuffer(target, id);
                    break;
                case ARB:
                    ARBFramebufferObject.glBindFramebuffer(target, id);
                    break;
                default:
                    EXTFramebufferObject.glBindFramebufferEXT(target, id);
                    break;
            }
        }
    }
}
