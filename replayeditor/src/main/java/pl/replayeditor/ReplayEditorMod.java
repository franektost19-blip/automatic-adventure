package pl.replayeditor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class ReplayEditorMod implements ClientModInitializer {
    public static Project current = new Project();
    static boolean recording = false;
    static KeyBinding recordKey, editorKey;

    @Override public void onInitializeClient() {
        try { java.nio.file.Files.createDirectories(Project.musicDir()); } catch (Exception ignored) {}
        recordKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.replayeditor.record", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, "category.replayeditor"));
        editorKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.replayeditor.editor", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_BACKSLASH, "category.replayeditor"));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (recordKey.wasPressed()) toggleRecording(mc);
            while (editorKey.wasPressed()) {
                if (recording) toggleRecording(mc);
                try { Project p = Project.loadLatest(); if (p != null && current.frames.isEmpty()) current = p; } catch (Exception ignored) {}
                mc.setScreen(new EditorScreen(current));
            }
            if (recording && mc.player != null && mc.world != null) {
                var p = mc.player;
                current.frames.add(new Frame(p.getX(), p.getEyeY(), p.getZ(), p.getYaw(), p.getPitch()));
            }
        });
    }
    static void toggleRecording(net.minecraft.client.MinecraftClient mc) {
        if (!recording) { current = new Project(); current.name = "rec-" + System.currentTimeMillis(); recording = true; msg(mc, "● Nagrywanie..."); }
        else { recording = false; try { current.save(); msg(mc, "Zapisano: " + current.name + " (" + current.frames.size() / 20 + " s). \\ = edytor"); } catch (Exception e) { msg(mc, "Błąd zapisu: " + e.getMessage()); } }
    }
    static void msg(net.minecraft.client.MinecraftClient mc, String s) { if (mc.player != null) mc.player.sendMessage(Text.literal(s), true); }
}
