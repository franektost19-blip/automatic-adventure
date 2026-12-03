package pl.replayeditor;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libc.LibCStdlib;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Ładowanie muzyki (.ogg / .wav) do PCM 16-bit + napisy z pliku .lrc o tej samej nazwie (czas w tickach osi czasu). */
public class Music {
    public static void load(Project p, Path f) throws Exception {
        String n = f.getFileName().toString().toLowerCase();
        if (n.endsWith(".ogg")) decodeOgg(p, f); else decodeWav(p, f);
        p.captions = lrc(f);
    }

    static void decodeOgg(Project p, Path f) throws IOException {
        byte[] data = Files.readAllBytes(f);
        ByteBuffer in = MemoryUtil.memAlloc(data.length);
        in.put(data).flip();
        try (MemoryStack st = MemoryStack.stackPush()) {
            IntBuffer ch = st.mallocInt(1), rate = st.mallocInt(1);
            ShortBuffer pcm = STBVorbis.stb_vorbis_decode_memory(in, ch, rate);
            if (pcm == null) throw new IOException("nie udało się zdekodować ogg");
            byte[] out = new byte[pcm.remaining() * 2];
            ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm);
            LibCStdlib.free(pcm);
            p.pcm = out; p.ch = ch.get(0); p.rate = rate.get(0);
        } finally { MemoryUtil.memFree(in); }
    }

    static void decodeWav(Project p, Path f) throws Exception {
        try (var raw = AudioSystem.getAudioInputStream(f.toFile())) {
            AudioFormat sf = raw.getFormat();
            int ch = sf.getChannels();
            AudioFormat tf = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, sf.getSampleRate(), 16, ch, ch * 2, sf.getSampleRate(), false);
            try (var ais = AudioSystem.getAudioInputStream(tf, raw)) { p.pcm = ais.readAllBytes(); }
            p.rate = (int) sf.getSampleRate(); p.ch = ch;
        }
    }

    record Line(double t, String s) {}

    /** Napisy z .lrc ([mm:ss.xx]tekst). Czasy są dokładne, więc napisy trafiają w muzykę bez opóźnienia. */
    static List<Project.Caption> lrc(Path music) {
        List<Project.Caption> out = new ArrayList<>();
        try {
            String nm = music.getFileName().toString();
            Path l = music.resolveSibling(nm.substring(0, nm.lastIndexOf('.')) + ".lrc");
            if (!Files.exists(l)) return out;
            Pattern ts = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]");
            List<Line> lines = new ArrayList<>();
            for (String raw : Files.readAllLines(l)) {
                String line = raw.replace("\uFEFF", "");
                Matcher m = ts.matcher(line); List<Double> times = new ArrayList<>(); int end = 0;
                while (m.find() && m.start() == end) { times.add(Integer.parseInt(m.group(1)) * 60 + Double.parseDouble(m.group(2))); end = m.end(); }
                String text = line.substring(end).trim();
                for (double t : times) lines.add(new Line(t, text));
            }
            lines.sort(Comparator.comparingDouble(Line::t));
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).s().isEmpty()) continue;
                Project.Caption c = new Project.Caption();
                c.text = lines.get(i).s(); c.start = (int) Math.round(lines.get(i).t() * 20);
                c.end = i + 1 < lines.size() ? (int) Math.round(lines.get(i + 1).t() * 20) : c.start + 80;
                out.add(c);
            }
        } catch (Exception ignored) {}
        return out;
    }
}
