package bighatstudios.trueupscaler;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * AMD FidelityFX Super Resolution 1 as two full-screen draws: easu.fsh scales the
 * picture up along its edges, rcas.fsh sharpens it. With sharpness off only the
 * first one runs.
 *
 * If the driver refuses the shaders, draw() returns false from then on and
 * WorldScaler uses a plain stretch. Render thread only.
 */
final class FsrPass {

    private static final String FOLDER = "/assets/trueupscaler/shaders/";
    private static final int BYTES_COLOUR = 4;

    private static boolean failed;

    private static Program upscale;
    private static Program sharpen;

    private static Framebuffer spare;
    private static int     spareW, spareH;
    private static boolean spareInUse;

    private FsrPass() {}

    static boolean available() {
        return !failed;
    }

    /** Draws the small picture over the whole target. False if it could not. */
    static boolean draw(Framebuffer small, int sw, int sh, Framebuffer target, int tw, int th, float sharpness) {
        if (failed) return false;
        boolean pushed = false;
        try {
            int source = WorldScaler.textureOf(small);
            if (source <= 0 || !GLContext.getCapabilities().OpenGL20) {
                throw new IllegalStateException(source <= 0 ? "the world texture was not found" : "OpenGL 2.0 is missing");
            }
            if (upscale == null) upscale = new Program("easu.fsh");
            if (sharpen == null) sharpen = new Program("rcas.fsh");

            boolean twoSteps = sharpness > 0.0F;
            if (twoSteps) prepareSpare(tw, th);
            else release();

            GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
            pushed = true;
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);

            (twoSteps ? spare : target).bindFramebuffer(true);
            GlStateManager.bindTexture(source);
            upscale.use();
            GL20.glUniform2f(upscale.sourceSize, sw, sh);
            GL20.glUniform2f(upscale.targetSize, tw, th);
            fillScreen();

            if (twoSteps) {
                target.bindFramebuffer(true);
                GlStateManager.bindTexture(WorldScaler.textureOf(spare));
                sharpen.use();
                GL20.glUniform2f(sharpen.sourceSize, tw, th);
                GL20.glUniform1f(sharpen.strength, sharpness);
                fillScreen();
            }
            return true;
        } catch (Throwable t) {
            failed = true;
            TrueUpscaler.LOG.error("FSR failed, using the basic stretch until the game restarts", t);
            return false;
        } finally {
            if (pushed) {
                GL20.glUseProgram(0);
                GL11.glPopAttrib();
            }
            if (failed) release();
        }
    }

    /** Frees the spare framebuffer. The two small shader programs are kept. */
    static void release() {
        if (!spareInUse) return;
        spareInUse = false;
        try {
            WorldScaler.free(spare);
        } catch (IllegalAccessException | RuntimeException e) {
            TrueUpscaler.LOG.error("Could not free the FSR buffer", e);
        }
    }

    /** Video memory held by the spare framebuffer, in bytes. */
    static long memory() {
        return spareInUse ? (long) spareW * spareH * BYTES_COLOUR : 0L;
    }

    private static void prepareSpare(int w, int h) {
        if (spareInUse && w == spareW && h == spareH) return;
        if (spare == null) spare = new Framebuffer(w, h, false);
        else spare.createBindFramebuffer(w, h);
        spareW = w;
        spareH = h;
        spareInUse = true;
    }

    private static void fillScreen() {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(-1.0F, -1.0F);
        GL11.glVertex2f(1.0F, -1.0F);
        GL11.glVertex2f(1.0F, 1.0F);
        GL11.glVertex2f(-1.0F, 1.0F);
        GL11.glEnd();
    }

    // ---- Shader program ----

    private static final class Program {

        private static final int LOG_LENGTH = 2048;

        final int id;
        final int sourceSize, targetSize, strength;

        Program(String fragmentFile) throws IOException {
            int vertex = compile(GL20.GL_VERTEX_SHADER, "screen.vsh");
            int fragment;
            try {
                fragment = compile(GL20.GL_FRAGMENT_SHADER, fragmentFile);
            } catch (IOException | RuntimeException e) {
                GL20.glDeleteShader(vertex);
                throw e;
            }
            id = GL20.glCreateProgram();
            GL20.glAttachShader(id, vertex);
            GL20.glAttachShader(id, fragment);
            GL20.glLinkProgram(id);
            GL20.glDeleteShader(vertex);
            GL20.glDeleteShader(fragment);
            if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                String log = GL20.glGetProgramInfoLog(id, LOG_LENGTH);
                GL20.glDeleteProgram(id);
                throw new IllegalStateException(fragmentFile + " did not link: " + log);
            }
            sourceSize = GL20.glGetUniformLocation(id, "SourceSize");
            targetSize = GL20.glGetUniformLocation(id, "TargetSize");
            strength   = GL20.glGetUniformLocation(id, "Strength");
            GL20.glUseProgram(id);
            GL20.glUniform1i(GL20.glGetUniformLocation(id, "Source"), 0);
            GL20.glUseProgram(0);
        }

        void use() {
            GL20.glUseProgram(id);
        }

        private static int compile(int type, String file) throws IOException {
            int shader = GL20.glCreateShader(type);
            GL20.glShaderSource(shader, read(file));
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
                String log = GL20.glGetShaderInfoLog(shader, LOG_LENGTH);
                GL20.glDeleteShader(shader);
                throw new IllegalStateException(file + " did not compile: " + log);
            }
            return shader;
        }

        private static String read(String file) throws IOException {
            try (InputStream in = FsrPass.class.getResourceAsStream(FOLDER + file)) {
                if (in == null) throw new IOException(FOLDER + file + " is missing from the jar");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] part = new byte[4096];
                for (int n = in.read(part); n > 0; n = in.read(part)) out.write(part, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }
}
