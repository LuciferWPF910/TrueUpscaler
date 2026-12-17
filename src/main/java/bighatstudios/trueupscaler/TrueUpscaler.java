package bighatstudios.trueupscaler;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Entry point: keys, the button in the Options screen, and the F3 lines.
 */
@Mod(modid = TrueUpscaler.MODID, name = TrueUpscaler.NAME, version = TrueUpscaler.VERSION,
        clientSideOnly = true, acceptedMinecraftVersions = "[1.12.2]", dependencies = "after:cinderextras2")
public class TrueUpscaler {

    public static final String MODID   = "trueupscaler";
    public static final String NAME    = "True Upscaler";
    public static final String VERSION = "0.3.0";

    public static final Logger LOG = LogManager.getLogger(NAME);

    private static final String PREFIX = "\u00A76[True Upscaler]\u00A7r ";

    private static final int MOUSE_KEY_OFFSET = 100;

    private KeyBinding keyToggle;
    private KeyBinding keyScale;
    private boolean toggleWasDown;
    private boolean scaleWasDown;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        UpscalerSettings.load(event.getSuggestedConfigurationFile());
        LOG.info("Upscaling is {} in the saved settings", UpscalerSettings.isEnabled() ? "on" : "off");
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        keyToggle = new KeyBinding("key.trueupscaler.toggle", Keyboard.KEY_F7, "key.categories.trueupscaler");
        keyScale  = new KeyBinding("key.trueupscaler.scale", Keyboard.KEY_F6, "key.categories.trueupscaler");
        ClientRegistry.registerKeyBinding(keyToggle);
        ClientRegistry.registerKeyBinding(keyScale);
        MinecraftForge.EVENT_BUS.register(this);
    }

    // ---- Keys ----

    /**
     * Reads the keys directly as well as through the game, as the game gives a
     * key press to only one of the mods that use that key. One change per press.
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        boolean toggleDown = isHeld(keyToggle), scaleDown = isHeld(keyScale);
        boolean toggle = (wasTapped(keyToggle) || toggleDown) && !toggleWasDown;
        boolean scale  = (wasTapped(keyScale) || scaleDown) && !scaleWasDown;
        toggleWasDown = toggleDown;
        scaleWasDown  = scaleDown;
        if (!toggle && !scale) return;

        String before = WorldScaler.describeFps();
        if (toggle) UpscalerSettings.setEnabled(!UpscalerSettings.isEnabled());
        if (scale) UpscalerSettings.nextScale();
        report(before, toggle);
    }

    private static boolean wasTapped(KeyBinding key) {
        boolean tapped = false;
        while (key.isPressed()) tapped = true;
        return tapped;
    }

    private static boolean isHeld(KeyBinding key) {
        if (Minecraft.getMinecraft().currentScreen != null) return false;
        int code = key.getKeyCode();
        if (code == Keyboard.KEY_NONE) return false;
        return code < 0 ? Mouse.isButtonDown(code + MOUSE_KEY_OFFSET) : Keyboard.isKeyDown(code);
    }

    private static void report(String before, boolean toggled) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null) return;
        say(mc, WorldScaler.describe() + (toggled ? "" : " (" + UpscalerSettings.getScale().label + " selected)"));
        if (before != null) say(mc, "Before this change: " + before);
        if (!UpscalerSettings.isEnabled()) return;
        if (toggled) say(mc, "\u00A77Only helps if your graphics card is the limit (mostly laptops and 4K). See Options > Upscaling.");
        String warning = OptiFineCompat.qualityWarning();
        if (warning != null) say(mc, "\u00A7e" + warning);
    }

    private static void say(Minecraft mc, String text) {
        mc.player.sendStatusMessage(new TextComponentString(PREFIX + text), false);
    }

    // ---- Options screen ----

    /** Lowest priority, so buttons added by other mods are already there to avoid. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onOptionsOpened(GuiScreenEvent.InitGuiEvent.Post event) {
        if (!(event.getGui() instanceof GuiOptions)) return;
        event.getButtonList().add(UpscalerScreen.Opener.place(event.getGui(), event.getButtonList()));
    }

    @SubscribeEvent
    public void onOptionsClicked(GuiScreenEvent.ActionPerformedEvent.Post event) {
        if (!(event.getButton() instanceof UpscalerScreen.Opener)) return;
        Minecraft.getMinecraft().displayGuiScreen(new UpscalerScreen(event.getGui()));
    }

    // ---- F3 screen ----

    @SubscribeEvent
    public void onDebugText(RenderGameOverlayEvent.Text event) {
        if (!Minecraft.getMinecraft().gameSettings.showDebugInfo) return;
        event.getRight().add("");
        event.getRight().add(NAME + ": " + WorldScaler.describe());
        event.getRight().add(WorldScaler.describeWork());
        String fps = WorldScaler.describeFps();
        if (fps != null) event.getRight().add(fps);
    }
}
