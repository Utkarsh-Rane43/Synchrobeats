// package Synchrobeats;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * HostServer:
 * - starts ffmpeg process to capture system audio to stdout as raw s16le PCM
 * - accepts TCP clients on audioPort and controlPort
 * - broadcasts audio frames (length-prefixed) to connected audio sockets
 */
public class HostServer {
    private final int audioPort;
    private final int controlPort;
    private final Consumer<String> logger;
    private ServerSocket audioServer;
    private ServerSocket controlServer;
    private final List<Socket> audioClients = Collections.synchronizedList(new ArrayList<>());
    private final List<PrintWriter> controlClients = Collections.synchronizedList(new ArrayList<>());
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile boolean running = false;
    private Process ffmpegProc;
    private Thread readThread;
    private static String ffmpegPath = null; // can be set via UI

    public static void setFfmpegPath(String p) {
        ffmpegPath = p;
    }

    public HostServer(int audioPort, int controlPort, Consumer<String> logger) {
        this.audioPort = audioPort;
        this.controlPort = controlPort;
        this.logger = logger;
    }

    public void startHosting() throws IOException {
        running = true;
        audioServer = new ServerSocket(audioPort);
        controlServer = new ServerSocket(controlPort);

        // Accept audio clients
        pool.submit(() -> {
            logger.accept("Audio server listening on port " + audioPort);
            while (running) {
                try {
                    Socket s = audioServer.accept();
                    audioClients.add(s);
                    logger.accept("Audio client connected: " + s.getRemoteSocketAddress());
                } catch (IOException e) {
                    if (running) logger.accept("Audio accept error: " + e.getMessage());
                }
            }
        });

        // Accept control clients
        pool.submit(() -> {
            logger.accept("Control server listening on port " + controlPort);
            while (running) {
                try {
                    Socket s = controlServer.accept();
                    PrintWriter pw = new PrintWriter(s.getOutputStream(), true);
                    controlClients.add(pw);
                    logger.accept("Control client connected: " + s.getRemoteSocketAddress());
                } catch (IOException e) {
                    if (running) logger.accept("Control accept error: " + e.getMessage());
                }
            }
        });

        // Start ffmpeg and streaming loop
        startFfmpegAndStream();
    }

    private void startFfmpegAndStream() {
        pool.submit(() -> {
            try {
                List<String> cmd = ffmpegCommand();
                logger.accept("Starting ffmpeg: " + String.join(" ", cmd));
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(true); // merge stdout+stderr for debugging
                ffmpegProc = pb.start();

                InputStream audioIn = ffmpegProc.getInputStream();
                DataInputStream din = new DataInputStream(new BufferedInputStream(audioIn));

                byte[] buffer = new byte[4096];
                running = true;
                logger.accept("Begin streaming audio to clients...");
                while (running) {
                    int read = din.read(buffer);
                    if (read <= 0) break;
                    // broadcast frame: first write 4-byte length then bytes
                    broadcastFrame(buffer, read);
                }
                logger.accept("ffmpeg stream ended.");
            } catch (Exception e) {
                logger.accept("Error in ffmpeg stream: " + e.getMessage());
                e.printStackTrace();
            } finally {
                stopHosting();
            }
        });
    }

    private void broadcastFrame(byte[] buf, int len) {
        synchronized (audioClients) {
            Iterator<Socket> it = audioClients.iterator();
            while (it.hasNext()) {
                Socket s = it.next();
                try {
                    OutputStream out = s.getOutputStream();
                    // write length prefix (big-endian)
                    out.write((len >> 24) & 0xFF);
                    out.write((len >> 16) & 0xFF);
                    out.write((len >> 8) & 0xFF);
                    out.write((len) & 0xFF);
                    out.write(buf, 0, len);
                    out.flush();
                } catch (IOException ex) {
                    logger.accept("Client disconnected: " + s.getRemoteSocketAddress());
                    try { s.close(); } catch (IOException ignored) {}
                    it.remove();
                }
            }
        }
    }

    private List<String> ffmpegCommand() {
        // default ffmpeg path resolution
        String ff = ffmpegPath != null ? ffmpegPath : "ffmpeg";
        // Use WASAPI loopback on Windows (captures system output). If not available, user can set ffmpegPath.
        // Output raw PCM s16le, 44100 Hz stereo to stdout.
        List<String> cmd = new ArrayList<>();
        cmd.add(ff);
        // WASAPI default loopback:
        cmd.add("-f");
        cmd.add("wasapi");
        cmd.add("-i");
        cmd.add("default");
        cmd.add("-acodec");
        cmd.add("pcm_s16le");
        cmd.add("-ar");
        cmd.add("44100");
        cmd.add("-ac");
        cmd.add("2");
        cmd.add("-f");
        cmd.add("s16le");
        cmd.add("-"); // stdout
        return cmd;
    }

    public void stopHosting() {
        running = false;
        try {
            if (audioServer != null) audioServer.close();
            if (controlServer != null) controlServer.close();
        } catch (IOException ignored) {}
        synchronized (audioClients) {
            for (Socket s : audioClients) {
                try { s.close(); } catch (IOException ignored) {}
            }
            audioClients.clear();
        }
        synchronized (controlClients) {
            controlClients.clear();
        }
        if (ffmpegProc != null) ffmpegProc.destroy();
        pool.shutdownNow();
        logger.accept("Host stopped.");
    }
}
