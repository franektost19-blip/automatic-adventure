package pl.replayeditor;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
/** Projekt: nagranie (pocięte na segmenty) + tor kamery + klipy tekstu. */
public class Project {
    public static class CamKey { public int tick; public double x,y,z; public float yaw,pitch; }
    /** Napis (z .lrc) w tickach osi czasu. */
    public static class Caption { public int start, end; public String text = ""; }
    public static class TextClip { public int start, end; public String text = "TEXT"; }
    public static class Seg { public int src0, src1; public Seg(int a, int b) { src0 = a; src1 = b; } public int len() { return src1 - src0; } }
    public String name = "project";
    public List<Frame> frames = new ArrayList<>();
    public List<Seg> segs = new ArrayList<>();
    public List<CamKey> camera = new ArrayList<>();
    public List<TextClip> texts = new ArrayList<>();
    /** Nazwa pliku muzyki z replayeditor/music/ */
    public String music;
    public transient List<Caption> captions = new ArrayList<>();
    public transient byte[] pcm; public transient int rate, ch;

    static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static Path dir() { return Paths.get("replayeditor"); }
    public void save() throws Exception { Files.createDirectories(dir()); Files.writeString(dir().resolve(name + ".json"), GSON.toJson(this)); }
    public static Project loadLatest() throws Exception {
        if (!Files.exists(dir())) return null;
        try (var s = Files.list(dir())) {
            Optional<Path> p = s.filter(f -> f.toString().endsWith(".json")).max(Comparator.comparingLong(f -> f.toFile().lastModified()));
            if (p.isEmpty()) return null; Project r = GSON.fromJson(Files.readString(p.get()), Project.class); if (r != null) r.loadMusic(); return r;
        }
    }
    // ---- Muzyka ----
    public static Path musicDir() { return dir().resolve("music"); }
    public static List<Path> tracks() {
        try (var s = Files.list(musicDir())) { return s.filter(f -> { String n = f.getFileName().toString().toLowerCase(); return n.endsWith(".ogg") || n.endsWith(".wav"); }).sorted().toList(); }
        catch (Exception e) { return List.of(); }
    }
    public void loadMusic() {
        pcm = null; captions = new ArrayList<>(); if (music == null) return;
        Path f = musicDir().resolve(music); if (!Files.exists(f)) return;
        try { Music.load(this, f); } catch (Throwable ignored) { pcm = null; }
    }
    /** Jeśli projekt nie ma muzyki, bierze losową z folderu. */
    public void autoMusic() {
        if (music != null && pcm != null) return;
        if (music == null) { var t = tracks(); if (t.isEmpty()) return; music = t.get(new Random().nextInt(t.size())).getFileName().toString(); }
        loadMusic();
    }
    public void nextMusic() {
        var t = tracks(); if (t.isEmpty()) return; int i = -1;
        for (int k = 0; k < t.size(); k++) if (t.get(k).getFileName().toString().equals(music)) i = k;
        music = t.get((i + 1) % t.size()).getFileName().toString(); loadMusic();
    }
    public Caption captionAt(int tick) { for (Caption c : captions) if (tick >= c.start && tick < c.end) return c; return null; }

    public void init() { if (segs.isEmpty() && !frames.isEmpty()) segs.add(new Seg(0, frames.size())); }
    public int length() { int n = 0; for (Seg s : segs) n += s.len(); return n; }
    /** tick osi czasu -> tick nagrania źródłowego */
    public int srcTick(int t) { for (Seg s : segs) { if (t < s.len()) return s.src0 + t; t -= s.len(); } return segs.isEmpty() ? 0 : segs.get(segs.size()-1).src1 - 1; }
    public int segIndexAt(int t) { int a = 0; for (int i = 0; i < segs.size(); i++) { if (t < a + segs.get(i).len()) return i; a += segs.get(i).len(); } return -1; }
    public int segStart(int idx) { int a = 0; for (int i = 0; i < idx; i++) a += segs.get(i).len(); return a; }

    // ---- Undo / Redo (migawki bez klatek) ----
    record State(List<Seg> segs, List<CamKey> cam, List<TextClip> texts) {}
    String snap() { return GSON.toJson(new State(segs, camera, texts)); }
    void restore(String j) { State s = GSON.fromJson(j, State.class); segs = new ArrayList<>(s.segs()); camera = new ArrayList<>(s.cam()); texts = new ArrayList<>(s.texts()); }
    final Deque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    public void push() { undo.push(snap()); redo.clear(); }
    public void undo() { if (undo.isEmpty()) return; redo.push(snap()); restore(undo.pop()); }
    public void redo() { if (redo.isEmpty()) return; undo.push(snap()); restore(redo.pop()); }

    // ---- Edycja ----
    /** Podział nagrania i klipów tekstu w tickach osi czasu. */
    public void split(int t, int selText) {
        int i = segIndexAt(t); if (i < 0) return; int off = t - segStart(i); if (off <= 0 || off >= segs.get(i).len()) return;
        push(); Seg s = segs.get(i); Seg b = new Seg(s.src0 + off, s.src1); s.src1 = s.src0 + off; segs.add(i + 1, b);
        if (selText >= 0 && selText < texts.size()) { TextClip c = texts.get(selText); if (t > c.start && t < c.end) { TextClip d = new TextClip(); d.text = c.text; d.start = t; d.end = c.end; c.end = t; texts.add(d); } }
    }
    /** Usunięcie segmentu z zsunięciem reszty (ripple), jak w CapCucie. */
    public void deleteSeg(int idx) {
        if (idx < 0 || idx >= segs.size()) return; push();
        int a = segStart(idx), len = segs.get(idx).len(), b = a + len; segs.remove(idx);
        camera.removeIf(k -> k.tick >= a && k.tick < b); for (CamKey k : camera) if (k.tick >= b) k.tick -= len;
        texts.removeIf(c -> c.start >= a && c.end <= b);
        for (TextClip c : texts) { c.start = shift(c.start, a, b, len); c.end = shift(c.end, a, b, len); }
    }
    static int shift(int v, int a, int b, int len) { return v <= a ? v : v >= b ? v - len : a; }
    public void deleteText(int i) { if (i >= 0 && i < texts.size()) { push(); texts.remove(i); } }
    public void deleteKey(int i) { if (i >= 0 && i < camera.size()) { push(); camera.remove(i); } }

    public CamKey cameraAt(int tick) {
        if (camera.isEmpty()) return null;
        camera.sort(Comparator.comparingInt(k -> k.tick));
        CamKey a = camera.get(0), b = camera.get(camera.size() - 1);
        if (tick <= a.tick) return a; if (tick >= b.tick) return b;
        for (int i = 0; i < camera.size() - 1; i++) if (tick >= camera.get(i).tick && tick <= camera.get(i+1).tick) { a = camera.get(i); b = camera.get(i+1); break; }
        float t = (tick - a.tick) / (float)(b.tick - a.tick); t = t*t*(3-2*t);
        CamKey r = new CamKey(); r.tick = tick;
        r.x = a.x+(b.x-a.x)*t; r.y = a.y+(b.y-a.y)*t; r.z = a.z+(b.z-a.z)*t;
        r.yaw = a.yaw + wrap(b.yaw-a.yaw)*t; r.pitch = a.pitch+(b.pitch-a.pitch)*t; return r;
    }
    static float wrap(float d) { while (d > 180) d -= 360; while (d < -180) d += 360; return d; }
}
