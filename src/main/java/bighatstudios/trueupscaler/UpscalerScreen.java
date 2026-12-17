package bighatstudios.trueupscaler;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiConfirmOpenLink;
import net.minecraft.client.gui.GuiScreen;

import java.awt.Desktop;
import java.net.URI;
import java.util.List;

/**
 * Options > Upscaling (FSR).
 *
 * MAIN has the settings, drawn over the world so a change can be seen straight
 * away. ASK comes up when upscaling is switched on and says who it helps. TEST
 * measures FPS with it off, then on, without touching the player's own setting.
 *
 * Pages change at the start of the next frame, not inside a click, because the
 * game carries on checking the same click against the rest of the buttons.
 */
public class UpscalerScreen extends GuiScreen {

    private enum Page { MAIN, ASK, TEST }

    private static final long   TEST_NANOS  = 4_000_000_000L;  // measured for each half of the test
    private static final double CLEAR_GAIN  = 0.10D;           // worth recommending
    private static final double SMALL_GAIN  = 0.03D;           // anything less counts as no gain
    private static final int    SOFT_HEIGHT = 1080;            // screens this tall or less get a softness warning

    private static final String DISCORD = "https://discord.gg/TPnkWRd";

    private static final int PANEL_W = 260;
    private static final int PANEL_H = 216;
    private static final int PAD     = 14;
    private static final int ROW     = 23;
    private static final int LINE    = 10;

    private static final int PANEL_COLOUR  = 0xD0101014;
    private static final int BORDER_COLOUR = 0xFF4A4A55;
    private static final int TITLE_COLOUR  = 0xFFD27F;
    private static final int TEXT_COLOUR   = 0xE0E0E0;
    private static final int DIM_COLOUR    = 0xA0A0A0;
    private static final int GOOD_COLOUR   = 0x7FE08A;
    private static final int BAD_COLOUR    = 0xF0B060;

    private static final int ID_TOGGLE = 1, ID_SCALE = 2, ID_FSR = 3, ID_SHARP = 4, ID_TEST = 5;
    private static final int ID_DONE = 6, ID_ON = 7, ID_BACK = 8, ID_DISCORD = 9;

    private final GuiScreen parent;

    private Page    page = Page.MAIN;
    private Page    nextPage;
    private int     left, top;

    private int     testStep;
    private double  fpsOff, fpsOn;
    private String  testProblem;

    public UpscalerScreen(GuiScreen parent) {
        this.parent = parent;
    }

    // ---- Layout ----

    @Override
    public void initGui() {
        buttonList.clear();
        left = (width - PANEL_W) / 2;
        top = Math.max(2, (height - PANEL_H) / 2);
        int x = left + PAD, w = PANEL_W - PAD * 2, bottom = top + PANEL_H - PAD - 20;
        int half = (w - 4) / 2;

        switch (page) {
            case MAIN:
                int y = top + 36;
                boolean on = UpscalerSettings.isEnabled();
                boolean fsr = UpscalerSettings.isFsr();
                add(ID_TOGGLE, x, y, w, "Upscaling: " + (on ? "\u00A7aOn" : "\u00A7cOff"), true,
                        "Draws the world smaller and scales it up. Menus and HUD stay sharp.");
                add(ID_SCALE, x, y + ROW, w, "Scale: " + UpscalerSettings.getScale().label
                                + " (" + Math.round(UpscalerSettings.getScale().factor * 100.0F) + "%)", true,
                        "Lower is faster and softer. Quality looks best.");
                add(ID_FSR, x, y + ROW * 2, w, "Method: " + (fsr ? "FSR 1" : "Basic stretch"), true,
                        "FSR keeps edges clean. Basic is there to compare with.");
                add(ID_SHARP, x, y + ROW * 3, w, "FSR sharpness: " + UpscalerSettings.getSharpness().label, fsr,
                        "Lower this if a shader pack already sharpens the picture.");
                add(ID_TEST, x, y + ROW * 4, w, mc.world == null ? "Test (join a world first)" : "Test it for me", mc.world != null,
                        "Measures your FPS with it off, then on. Takes about 10 seconds.");
                add(ID_DISCORD, x, bottom, half, "Discord", true, "Questions, bugs and other BigHat Studios projects.");
                add(ID_DONE, x + half + 4, bottom, half, "Done", true, null);
                break;
            case ASK:
                add(ID_TEST, x, bottom - ROW, w, mc.world == null ? "Test (join a world first)" : "Test it for me", mc.world != null, null);
                add(ID_ON, x, bottom, half, "Turn on", true, null);
                add(ID_BACK, x + half + 4, bottom, half, "Cancel", true, null);
                break;
            default:
                boolean done = testStep == 3;
                add(ID_ON, x, bottom, half, "Use it", done && testProblem == null, null);
                add(ID_BACK, x + half + 4, bottom, half, !done ? "Cancel" : testProblem == null ? "Leave it off" : "Back", true, null);
                break;
        }
    }

    private void add(int id, int x, int y, int w, String text, boolean usable, String help) {
        Option b = new Option(id, x, y, w, text, help);
        b.enabled = usable;
        buttonList.add(b);
    }

    private void go(Page to) {
        nextPage = to;
    }

    // ---- Clicks ----

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case ID_TOGGLE:
                if (UpscalerSettings.isEnabled()) {
                    UpscalerSettings.setEnabled(false);
                    go(Page.MAIN);
                } else {
                    go(Page.ASK);
                }
                break;
            case ID_SCALE:
                UpscalerSettings.nextScale();
                go(Page.MAIN);
                break;
            case ID_FSR:
                UpscalerSettings.toggleFsr();
                go(Page.MAIN);
                break;
            case ID_SHARP:
                UpscalerSettings.nextSharpness();
                go(Page.MAIN);
                break;
            case ID_TEST:
                startTest();
                go(Page.TEST);
                break;
            case ID_ON:
                UpscalerSettings.setEnabled(true);
                go(Page.MAIN);
                break;
            case ID_BACK:
                if (page == Page.TEST && testStep == 3 && testProblem == null) UpscalerSettings.setEnabled(false);
                go(Page.MAIN);
                break;
            case ID_DISCORD:
                mc.displayGuiScreen(new GuiConfirmOpenLink(this, DISCORD, ID_DISCORD, true));
                break;
            case ID_DONE:
                mc.displayGuiScreen(parent);
                break;
            default:
                break;
        }
    }

    /** The answer from the "open this link?" screen. */
    @Override
    public void confirmClicked(boolean open, int id) {
        if (id != ID_DISCORD) return;
        if (open) {
            try {
                Desktop.getDesktop().browse(URI.create(DISCORD));
            } catch (Exception e) {
                TrueUpscaler.LOG.warn("Could not open {}", DISCORD, e);
            }
        }
        mc.displayGuiScreen(this);
    }

    @Override
    public void onGuiClosed() {
        WorldScaler.setOverride(null);
    }

    // ---- Test ----

    /** testStep: 1 = measuring off, 2 = measuring on, 3 = finished. */
    private void startTest() {
        fpsOff = fpsOn = 0.0D;
        testProblem = WorldScaler.problem();
        testStep = testProblem == null ? 1 : 3;
        if (testStep == 1) WorldScaler.setOverride(Boolean.FALSE);
    }

    private void runTest() {
        if (testStep != 1 && testStep != 2) return;
        if (mc.world == null) {
            finishTest("The world was closed.");
            return;
        }
        double fps = WorldScaler.averageFps(TEST_NANOS);
        if (fps <= 0.0D) return;
        if (testStep == 1) {
            fpsOff = fps;
            testStep = 2;
            WorldScaler.setOverride(Boolean.TRUE);
        } else {
            fpsOn = fps;
            finishTest(WorldScaler.problem());
        }
    }

    private void finishTest(String problem) {
        testProblem = problem;
        testStep = 3;
        WorldScaler.setOverride(null);
        go(Page.TEST);
    }

    // ---- Drawing ----

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (page == Page.TEST) runTest();
        if (nextPage != null) {
            if (nextPage != Page.TEST) WorldScaler.setOverride(null);
            page = nextPage;
            nextPage = null;
            initGui();
        }

        if (mc.world == null) drawDefaultBackground();
        drawRect(left - 1, top - 1, left + PANEL_W + 1, top + PANEL_H + 1, BORDER_COLOUR);
        drawRect(left, top, left + PANEL_W, top + PANEL_H, PANEL_COLOUR);

        int middle = left + PANEL_W / 2;
        drawCenteredString(fontRenderer, TrueUpscaler.NAME, middle, top + 8, TITLE_COLOUR);
        switch (page) {
            case MAIN:
                drawMain(middle);
                break;
            case ASK:
                drawAsk();
                break;
            default:
                drawTest(middle);
                break;
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawMain(int middle) {
        String problem = WorldScaler.problem();
        if (!UpscalerSettings.isEnabled()) {
            drawCenteredString(fontRenderer, "World drawn at " + mc.displayWidth + "x" + mc.displayHeight, middle, top + 21, DIM_COLOUR);
        } else if (problem == null) {
            drawCenteredString(fontRenderer, "World drawn at " + WorldScaler.describeSize(), middle, top + 21, GOOD_COLOUR);
        } else {
            drawCenteredString(fontRenderer, "\u00A7lNot running, see below", middle, top + 21, BAD_COLOUR);
        }

        String text = null;
        int colour = DIM_COLOUR;
        for (GuiButton b : buttonList) {
            if (b instanceof Option && b.isMouseOver()) text = ((Option) b).help;
        }
        if (text == null) {
            text = problem != null && UpscalerSettings.isEnabled() ? problem : OptiFineCompat.qualityWarning();
            colour = BAD_COLOUR;
        }
        if (text == null) {
            text = "Only helps when your graphics card is the limit: mostly laptops and 4K monitors.";
            colour = DIM_COLOUR;
        }
        paragraph(text, top + 36 + ROW * 5 + 4, colour);
    }

    private void drawAsk() {
        int y = top + 24;
        y = paragraph("This only helps if your graphics card is what is holding your FPS back.", y, TEXT_COLOUR) + 5;
        y = paragraph("That is mostly laptops, and 4K monitors (especially with shaders).", y, GOOD_COLOUR) + 5;
        y = paragraph("If your processor is the limit, which is common in modpacks, the picture gets softer and you gain nothing.", y, BAD_COLOUR) + 5;
        if (mc.displayHeight <= SOFT_HEIGHT) {
            y = paragraph("At your screen size (" + mc.displayWidth + "x" + mc.displayHeight + ") it will look noticeably softer.", y, BAD_COLOUR) + 5;
        }
        paragraph(OptiFineCompat.isFastRenderOn() ? "Turning it on also switches OptiFine Fast Render off."
                : "Not sure? Use the test.", y, DIM_COLOUR);
    }

    private void drawTest(int middle) {
        int y = top + 28;
        if (testStep != 3) {
            paragraph(testStep == 1 ? "Measuring with upscaling off..." : "Measuring with upscaling on...", y, TEXT_COLOUR);
            paragraph("Leave the game alone for a few seconds.", y + 16, DIM_COLOUR);
            if (testStep == 2) drawCenteredString(fontRenderer, "Off: " + Math.round(fpsOff) + " FPS", middle, y + 44, TEXT_COLOUR);
            return;
        }
        if (testProblem != null) {
            paragraph("The test could not run.", y, BAD_COLOUR);
            paragraph(testProblem, y + 16, TEXT_COLOUR);
            return;
        }
        double gain = fpsOn / fpsOff - 1.0D;
        long percent = Math.round(gain * 100.0D);
        drawCenteredString(fontRenderer, "Off: " + Math.round(fpsOff) + " FPS", middle, y, TEXT_COLOUR);
        drawCenteredString(fontRenderer, "On: " + Math.round(fpsOn) + " FPS  (" + (percent > 0 ? "+" : "") + percent + "%)", middle, y + 12, TEXT_COLOUR);

        String limit = WorldScaler.fpsLimit(fpsOff);
        String verdict;
        int colour = BAD_COLOUR;
        if (limit != null) {
            verdict = "Your FPS is already held by " + limit + ", so this would not make the game any smoother. Leave it off.";
        } else if (gain >= CLEAR_GAIN) {
            verdict = "Your graphics card is the limit here. Upscaling is worth using.";
            colour = GOOD_COLOUR;
        } else if (gain >= SMALL_GAIN) {
            verdict = "Only a small gain. Use it if you need every frame, otherwise leave it off for a sharper picture.";
        } else {
            verdict = "No real gain. Your processor is probably the limit, so leave this off and keep the sharper picture.";
        }
        y = paragraph(verdict, y + 34, colour) + 8;
        paragraph("This is for the view you are looking at now. A busy town and an empty field can differ.", y, DIM_COLOUR);
    }

    /** Wrapped text inside the panel. Returns the y below the last line. */
    private int paragraph(String text, int y, int colour) {
        List<String> lines = fontRenderer.listFormattedStringToWidth(text, PANEL_W - PAD * 2);
        for (String line : lines) {
            drawCenteredString(fontRenderer, line, left + PANEL_W / 2, y, colour);
            y += LINE;
        }
        return y;
    }

    // ---- Buttons ----

    private static final class Option extends GuiButton {

        final String help;

        Option(int id, int x, int y, int w, String text, String help) {
            super(id, x, y, w, 20, text);
            this.help = help;
        }
    }

    /** The entry in the game's Options screen. */
    static final class Opener extends GuiButton {

        private static final int ID = 75200;

        Opener(int x, int y, int w) {
            super(ID, x, y, w, 20, "Upscaling (FSR): " + (UpscalerSettings.isEnabled() ? "On" : "Off"));
        }

        /** The free row above Done, or the first spot no other button is using. */
        static Opener place(GuiScreen screen, List<GuiButton> buttons) {
            int row = screen.height / 6 + 138, mid = screen.width / 2;
            int[][] spots = {{mid - 100, row, 200}, {mid - 155, row, 150}, {mid + 5, row, 150},
                    {screen.width - 125, 4, 120}, {4, 4, 120}, {screen.width - 125, screen.height - 24, 120}};
            for (int[] s : spots) {
                if (isFree(buttons, s[0], s[1], s[2])) return new Opener(s[0], s[1], s[2]);
            }
            return new Opener(spots[3][0], spots[3][1], spots[3][2]);
        }

        private static boolean isFree(List<GuiButton> buttons, int x, int y, int w) {
            for (GuiButton b : buttons) {
                if (b.visible && x < b.x + b.width && b.x < x + w && y < b.y + b.height && b.y < y + 20) return false;
            }
            return true;
        }
    }
}
