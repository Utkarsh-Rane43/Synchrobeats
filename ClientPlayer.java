// package Synchrobeats;

import javax.sound.sampled.*;
import java.io.*;
import java.net.Socket;
import java.util.function.Consumer;
import java.util.concurrent.*;

public class ClientPlayer {
    private final String hostIp;
    private final int hostPort;
    private final Consumer<String> logger;
    private volatile boolean running = false;
    private Socket socket;
    private ExecutorService pool = Executors.newFixedThreadPool(2);

    // PCM format must match host ffmpeg output
    private static final float SAMPLE_RATE = 44100f;
    private static final int SAMPLE_SIZE_BITS = 16;
    private static final int CHANNELS = 2;
    private static final boolean BIG_ENDIAN = false;
    private static final boolean SIGNED = true;

    // prebuffer millis
    private final int prebufferMs = 400;

    public ClientPlayer(String hostIp, int hostPort, Consumer<String> logger) {
        this.hostIp = hostIp;
        this.hostPort = hostPort;
        this.logger = logger;
    }

    public void start() throws IOException {
        socket = new Socket(hostIp, hostPort);
        running = true;
        logger.accept("Connected to host audio port.");

        // Playback thread
        pool.submit(this::playLoop);
    }

    private void playLoop() {
        // Set up audio line
        AudioFormat format = new AudioFormat(SAMPLE_RATE, SAMPLE_SIZE_BITS, CHANNELS, SIGNED, BIG_ENDIAN);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        try (InputStream in = socket.getInputStream()) {
            SourceDataLine speakers = (SourceDataLine) AudioSystem.getLine(info);
            speakers.open(format);
            speakers.start();

            // Pre-buffering
            int bytesPerMs = (int)(SAMPLE_RATE * CHANNELS * (SAMPLE_SIZE_BITS / 8) / 1000.0);
            int prebufferBytes = Math.max(4096, bytesPerMs * prebufferMs);
            ByteArrayOutputStream pb = new ByteArrayOutputStream();
            DataInputStream din = new DataInputStream(new BufferedInputStream(in));

            logger.accept("Starting prebuffer of ~" + prebufferMs + "ms...");
            // Read length-prefixed frames until prebuffer filled
            while (running && pb.size() < prebufferBytes) {
                int len = readInt(din);
                if (len <= 0) break;
                byte[] buf = new byte[len];
                din.readFully(buf);
                pb.write(buf);
            }
            byte[] initial = pb.toByteArray();
            if (initial.length > 0) {
                speakers.write(initial, 0, initial.length);
            }
            logger.accept("Playback started.");

            // Continuous play
            while (running) {
                int len;
                try {
                    len = readInt(din);
                } catch (EOFException eof) { break; }
                if (len <= 0) continue;
                byte[] buf = new byte[len];
                din.readFully(buf);
                speakers.write(buf, 0, len);
            }
            speakers.drain();
            speakers.close();
        } catch (Exception ex) {
            if (running) logger.accept("Playback error: " + ex.getMessage());
            ex.printStackTrace();
        } finally {
            stop();
        }
    }

    private int readInt(DataInputStream din) throws IOException {
        int b1 = din.read();
        if (b1 < 0) throw new EOFException();
        int b2 = din.read();
        int b3 = din.read();
        int b4 = din.read();
        return ((b1 << 24) | (b2 << 16) | (b3 << 8) | (b4));
    }

    public void stop() {
        running = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {}
        pool.shutdownNow();
        logger.accept("Client stopped.");
    }
}
