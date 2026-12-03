package pl.replayeditor;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/** Edytor jak w CapCucie: zaznacz klip, tnij (S), usuń (Del), cofnij/ponów (Ctrl+Z / Ctrl+Y). */
public class EditorScreen extends Screen {
    static final int NONE = 0, TEXT = 1, KEY = 2, SEG = 3;
    final Project p; int tick = 0; boolean playing = false; int selKind = NONE, selIdx = -1;
    int tlX, tlW, tlY;
    SourceDataLine out; boolean wasPlaying;
    public EditorScreen(Project p) { super(Text.literal("Replay Editor")); this.p = p; p.init(); p.autoMusic(); }
    int total() { return Math.max(40, p.length()); }

    @Override protected void init() {
        audioOpen();
        tlX = 80; tlW = width - 100; tlY = height - 110; int y = height - 28, x = 10;
        btn("▶/❚❚", 50, x, y, () -> playing = !playing); x += 55;
        btn("↶", 24, x, y, () -> { p.undo(); clearSel(); }); x += 28;
        btn("↷", 24, x, y, () -> { p.redo(); clearSel(); }); x += 28;
        btn("Tnij (S)", 55, x, y, this::doSplit); x += 60;
        btn("Usuń (Del)", 65, x, y, this::doDelete); x += 70;
        btn("+ Keyframe", 70, x, y, this::addKey); x += 75;
        btn("+ Text", 55, x, y, () -> { p.push(); var t = new Project.TextClip(); t.start = tick; t.end = tick + 40; p.texts.add(t); selKind = TEXT; selIdx = p.texts.size() - 1; }); x += 60;
        btn("Zapisz", 50, x, y, () -> { try { p.save(); } catch (Exception ignored) {} }); x += 55;
        btn("Muzyka (zmień)", 85, x, y, () -> { p.nextMusic(); audioReopen(); });
        btn("Zamknij", 50, width - 60, y, this::close);
    }
    void btn(String s, int w, int x, int y, Runnable r) { addDrawableChild(ButtonWidget.builder(Text.literal(s), b -> r.run()).dimensions(x, y, w, 20).build()); }
    void clearSel() { selKind = NONE; selIdx = -1; tick = Math.min(tick, total() - 1); }
    void doSplit() { p.split(tick, selKind == TEXT ? selIdx : -1); }
    void doDelete() {
        if (selKind == SEG) p.deleteSeg(selIdx); else if (selKind == TEXT) p.deleteText(selIdx); else if (selKind == KEY) p.deleteKey(selIdx);
        clearSel();
    }
    void addKey() {
        if (p.frames.isEmpty()) return; Frame f = p.frames.get(Math.min(p.srcTick(tick), p.frames.size() - 1));
        p.push(); var k = new Project.CamKey(); k.tick = tick; k.x = f.x(); k.y = f.y(); k.z = f.z(); k.yaw = f.yaw(); k.pitch = f.pitch(); p.camera.add(k);
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        boolean ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
        if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) { doDelete(); return true; }
        if (key == GLFW.GLFW_KEY_S && !ctrl) { doSplit(); return true; }
        if (ctrl && key == GLFW.GLFW_KEY_Z) { p.undo(); clearSel(); return true; }
        if (ctrl && key == GLFW.GLFW_KEY_Y) { p.redo(); clearSel(); return true; }
        if (key == GLFW.GLFW_KEY_SPACE) { playing = !playing; return true; }
        return super.keyPressed(key, scan, mods);
    }
    void audioOpen() {
        if (p.pcm == null || out != null) return;
        try { AudioFormat f = new AudioFormat(p.rate, 16, p.ch, true, false); out = AudioSystem.getSourceDataLine(f); out.open(f, (p.rate / 20 + 1) * p.ch * 2 * 4); out.start(); } catch (Exception e) { out = null; }
    }
    void audioReopen() { if (out != null) { out.stop(); out.close(); out = null; } audioOpen(); }
    /** Muzyka leci po osi czasu (nie po źródle), więc cięcia nagrania jej nie ruszają. Co tick gra jego kawałek. */
    void audioTick() {
        if (out == null || p.pcm == null) return;
        int fs = p.ch * 2; long f0 = (long) tick * p.rate / 20, f1 = (long) (tick + 1) * p.rate / 20;
        int off = (int) (f0 * fs), n = (int) ((f1 - f0) * fs);
        if (off >= p.pcm.length) return; n = Math.min(n, p.pcm.length - off); n -= n % fs;
        if (n > 0 && out.available() >= n) out.write(p.pcm, off, n);
    }
    @Override public void removed() { if (out != null) { out.stop(); out.close(); out = null; } super.removed(); }
    @Override public void tick() { if (playing) { tick++; if (tick >= total()) { tick = 0; playing = false; } else audioTick(); } if (!playing && wasPlaying && out != null) out.flush(); wasPlaying = playing; apply(); }
    void apply() {
        var mc = client; if (mc == null || mc.player == null || mc.world == null) return;
        var c = p.cameraAt(tick);
        if (c != null) mc.player.refreshPositionAndAngles(c.x, c.y - mc.player.getStandingEyeHeight(), c.z, c.yaw, c.pitch);
        else if (!p.frames.isEmpty()) { Frame f = p.frames.get(Math.min(p.srcTick(tick), p.frames.size() - 1)); mc.player.refreshPositionAndAngles(f.x(), f.y() - mc.player.getStandingEyeHeight(), f.z(), f.yaw(), f.pitch()); }
    }
    @Override public boolean mouseClicked(double mx, double my, int btn) {
        if (mx >= tlX && mx <= tlX + tlW && my >= tlY - 20 && my <= tlY + 66) {
            int t = (int) ((mx - tlX) / tlW * total());
            if (my >= tlY - 6 && my <= tlY + 8) for (int i = 0; i < p.texts.size(); i++) { var c = p.texts.get(i); if (t >= c.start && t <= c.end) { selKind = TEXT; selIdx = i; return true; } }
            if (my >= tlY + 10 && my <= tlY + 28) { int i = p.segIndexAt(t); if (i >= 0) { selKind = SEG; selIdx = i; return true; } }
            if (my >= tlY + 34 && my <= tlY + 46) for (int i = 0; i < p.camera.size(); i++) if (Math.abs(px(p.camera.get(i).tick) - mx) <= 5) { selKind = KEY; selIdx = i; return true; }
            tick = Math.max(0, Math.min(total() - 1, t)); playing = false; if (out != null) out.flush(); selKind = NONE; apply(); return true;
        }
        return super.mouseClicked(mx, my, btn);
    }
    @Override public boolean shouldPause() { return false; }
    int px(int t) { return tlX + (int) ((long) t * tlW / total()); }
    void outline(DrawContext g, int x1, int y1, int x2, int y2) { g.fill(x1-1,y1-1,x2+1,y1,0xFFFFFFFF); g.fill(x1-1,y2,x2+1,y2+1,0xFFFFFFFF); g.fill(x1-1,y1,x1,y2,0xFFFFFFFF); g.fill(x2,y1,x2+1,y2,0xFFFFFFFF); }

    @Override public void render(DrawContext g, int mx, int my, float d) {
        g.fill(0, tlY - 30, width, height, 0xE0101018);
        g.drawText(textRenderer, "Text", 10, tlY - 4, 0xFF8899, true);
        g.drawText(textRenderer, "Recording", 10, tlY + 14, 0xAAAAAA, true);
        g.drawText(textRenderer, "Camera", 10, tlY + 34, 0x66BBFF, true);
        g.drawText(textRenderer, "Music", 10, tlY + 52, 0xFFCC66, true);
        int a = 0;
        for (int i = 0; i < p.segs.size(); i++) { int l = p.segs.get(i).len(); int x1 = px(a), x2 = px(a + l);
            g.fill(x1, tlY + 10, x2 - 1, tlY + 28, 0xFF2F5A3A); g.drawText(textRenderer, "clip " + (i + 1), x1 + 3, tlY + 15, 0xFFFFFF, false);
            if (selKind == SEG && selIdx == i) outline(g, x1, tlY + 10, x2 - 1, tlY + 28); a += l; }
        for (int i = 0; i < p.texts.size(); i++) { var t = p.texts.get(i); int x1 = px(t.start), x2 = px(t.end);
            g.fill(x1, tlY - 6, x2, tlY + 8, 0xFFCC2244); g.drawText(textRenderer, t.text, x1 + 2, tlY - 4, 0xFFFFFF, false);
            if (selKind == TEXT && selIdx == i) outline(g, x1, tlY - 6, x2, tlY + 8); }
        for (int i = 0; i < p.camera.size(); i++) { int x = px(p.camera.get(i).tick); g.fill(x - 3, tlY + 36, x + 3, tlY + 44, 0xFF66BBFF); if (selKind == KEY && selIdx == i) outline(g, x - 3, tlY + 36, x + 3, tlY + 44); }
        if (p.pcm != null) {
            int mt = (int) ((long) (p.pcm.length / (p.ch * 2)) * 20 / p.rate);
            g.fill(px(0), tlY + 50, px(Math.min(mt, total())), tlY + 62, 0xFF3A2F5A);
            for (var c : p.captions) if (c.start < total()) g.fill(px(c.start), tlY + 50, px(Math.min(c.end, total())), tlY + 62, 0xFF8A6A1E);
        } else g.drawText(textRenderer, "wrzuć .ogg / .wav do replayeditor/music", tlX, tlY + 52, 0xFF888888, false);
        g.fill(px(tick), tlY - 20, px(tick) + 1, tlY + 64, 0xFFFFFFFF);
        g.drawText(textRenderer, String.format("%d:%02d / %d:%02d", tick / 1200, tick / 20 % 60, total() / 1200, total() / 20 % 60), width / 2 - 30, tlY - 25, 0xFFFFFF, true);
        super.render(g, mx, my, d);
        var cap = p.captionAt(tick);
        if (cap != null) { int w = textRenderer.getWidth(cap.text) * 2; g.fill(width / 2 - w / 2 - 4, tlY - 72, width / 2 + w / 2 + 4, tlY - 50, 0x99000000); g.getMatrices().push(); g.getMatrices().scale(2, 2, 1); g.drawText(textRenderer, cap.text, (width / 2 - w / 2) / 2, (tlY - 70) / 2, 0xFFFFFFFF, true); g.getMatrices().pop(); }
        for (var t : p.texts) if (tick >= t.start && tick <= t.end) { int w = textRenderer.getWidth(t.text) * 3; g.getMatrices().push(); g.getMatrices().scale(3, 3, 1); g.drawText(textRenderer, t.text, (width / 2 - w / 2) / 3, 40, 0xFF55AA, true); g.getMatrices().pop(); }
    }
}
