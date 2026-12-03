package com.noncamnnt.sogou;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Minimal streaming ASR client for Sogou's nsrss endpoint.
 *
 * <p>Wire format (reverse engineered from com.sogou.ai.nsrss, Sogou IME 10.32.21,
 * verified against the live endpoint -- see poc/ in the same repo):
 *
 * <pre>
 *   WS  wss://srss.speech.sogou.com/srss/v1/speech/streaming_recognize
 *   ->  text   frame: JSON config (snake_case)
 *   ->  binary frames: raw 16 kHz / 16 bit / mono PCM (encoding LINEAR16)
 *   ->  text   frame: "{}"            (end of audio)
 *   &lt;-  text   frames: JSON {results:[{alternatives:[{transcript}],is_final}],events:[...]}
 * </pre>
 *
 * <p>The official client encrypts the config with RSA-OAEP + AES-CBC, but the
 * server also accepts a plaintext config, which is what this client uses.
 */
public final class SogouAsrClient {

    public static final String DEFAULT_HOST = "srss.speech.sogou.com";
    public static final int DEFAULT_PORT = 443;
    public static final String DEFAULT_PATH = "/srss/v1/speech/streaming_recognize";

    public interface Listener {
        /** Partial (interim) transcript, may be called many times. */
        void onPartial(String text);

        /** Final transcript; the session is finished when this returns. */
        void onFinal(String text);

        void onError(Throwable t);

        /** Server detected end of speech (single_utterance mode). */
        void onEndOfSpeech();
    }

    private final String host;
    private final int port;
    private final String path;
    private final String language;

    private volatile Socket socket;
    private InputStream in;
    private OutputStream out;
    private Thread reader;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile Listener listener;
    private volatile boolean gotFinal;

    public SogouAsrClient() {
        this(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_PATH, "zh-cmn-Hans-CN");
    }

    public SogouAsrClient(String host, int port, String path, String language) {
        this.host = host;
        this.port = port;
        this.path = path;
        this.language = language;
    }

    // ------------------------------------------------------------------ API

    /** Connects, performs the handshake and sends the JSON config. Blocking. */
    public void start(Listener l) throws IOException {
        this.listener = l;
        Socket raw = new Socket();
        try {
            useSocket(raw);
            raw.connect(new InetSocketAddress(host, port), 10000);
            raw.setTcpNoDelay(true);
            SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(raw, host, port, true);
            useSocket(ssl);
            ssl.startHandshake();
            in = ssl.getInputStream();
            out = ssl.getOutputStream();

            handshake();
            sendText(buildConfig(UUID.randomUUID().toString()));

            reader = new Thread(this::readLoop, "sogou-asr-reader");
            reader.setDaemon(true);
            reader.start();
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    private void useSocket(Socket next) throws IOException {
        socket = next;
        if (closed.get()) {
            next.close();
            throw new IOException("ASR connection closed");
        }
    }

    /** Pushes one chunk of PCM (16 kHz, 16 bit, little endian, mono). */
    public void feed(byte[] pcm) throws IOException {
        if (closed.get()) {
            return;
        }
        sendBinary(pcm);
    }

    /** Signals end of audio (text frame "{}"), the server replies with the final result. */
    public void finish() throws IOException {
        if (closed.get()) {
            return;
        }
        sendText("{}");
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    public boolean isFinished() {
        return gotFinal;
    }

    // ------------------------------------------------------------ handshake

    private void handshake() throws IOException {
        byte[] rnd = new byte[16];
        new SecureRandom().nextBytes(rnd);
        String key = Base64.getEncoder().encodeToString(rnd);
        StringBuilder sb = new StringBuilder();
        sb.append("GET ").append(path).append(" HTTP/1.1\r\n");
        sb.append("Host: ").append(host).append("\r\n");
        sb.append("Upgrade: websocket\r\n");
        sb.append("Connection: Upgrade\r\n");
        sb.append("Sec-WebSocket-Key: ").append(key).append("\r\n");
        sb.append("Sec-WebSocket-Version: 13\r\n");
        sb.append("User-Agent: okhttp/4.12.0\r\n");
        sb.append("\r\n");
        out.write(sb.toString().getBytes("UTF-8"));
        out.flush();

        String status = readLine();
        if (status == null || !status.contains("101")) {
            throw new IOException("ws handshake failed: " + status);
        }
        String line;
        while ((line = readLine()) != null && !line.isEmpty()) {
            // drain headers
        }
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                buf.write(c);
            }
        }
        if (c == -1 && buf.size() == 0) {
            return null;
        }
        return new String(buf.toByteArray(), "UTF-8");
    }

    // ---------------------------------------------------------------- frames

    private synchronized void sendText(String s) throws IOException {
        sendFrame(0x1, s.getBytes("UTF-8"));
    }

    private synchronized void sendBinary(byte[] b) throws IOException {
        sendFrame(0x2, b);
    }

    private void sendFrame(int opcode, byte[] payload) throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream(payload.length + 14);
        f.write(0x80 | opcode);
        int len = payload.length;
        if (len < 126) {
            f.write(0x80 | len);
        } else if (len < 65536) {
            f.write(0x80 | 126);
            f.write((len >>> 8) & 0xFF);
            f.write(len & 0xFF);
        } else {
            f.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) {
                f.write((int) ((((long) len) >>> (8 * i)) & 0xFF));
            }
        }
        byte[] mask = new byte[4];
        new SecureRandom().nextBytes(mask);
        f.write(mask, 0, 4);
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) {
            masked[i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        f.write(masked, 0, len);
        out.write(f.toByteArray());
        out.flush();
    }

    private void readLoop() {
        try {
            while (!closed.get()) {
                int b0 = in.read();
                if (b0 == -1) {
                    break;
                }
                int b1 = in.read();
                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0F;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = (in.read() << 8) | in.read();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | in.read();
                    }
                }
                byte[] mask = null;
                if (masked) {
                    mask = new byte[4];
                    readFully(mask);
                }
                byte[] payload = new byte[(int) len];
                readFully(payload);
                if (mask != null) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] ^= mask[i & 3];
                    }
                }
                if (opcode == 0x9) {              // ping -> pong
                    sendFrame(0xA, payload);
                    continue;
                }
                if (opcode == 0x8 || opcode == 0xA) {
                    continue;
                }
                if (opcode == 0x1) {
                    handleText(new String(payload, "UTF-8"));
                }
                if (fin) {
                    // no fragmentation expected from this endpoint
                }
            }
        } catch (Throwable t) {
            if (!closed.get() && !gotFinal) {
                Listener l = listener;
                if (l != null) {
                    l.onError(t);
                }
            }
        } finally {
            close();
        }
    }

    private void readFully(byte[] dst) throws IOException {
        int off = 0;
        while (off < dst.length) {
            int n = in.read(dst, off, dst.length - off);
            if (n < 0) {
                throw new IOException("eof");
            }
            off += n;
        }
    }

    // ---------------------------------------------------------------- JSON

    private void handleText(String json) {
        Listener l = listener;
        if (l == null) {
            return;
        }
        if (json.contains("\"error\"")) {
            l.onError(new IOException("server: " + json));
            gotFinal = true;
            return;
        }
        if (json.contains("END_OF_SINGLE_UTTERANCE")) {
            l.onEndOfSpeech();
        }
        boolean isFinal = json.contains("\"is_final\":true");
        String transcript = extractTranscript(json);
        if (transcript == null) {
            return;
        }
        if (isFinal) {
            gotFinal = true;
            l.onFinal(transcript);
            close();
        } else {
            l.onPartial(transcript);
        }
    }

    /** Pulls the first alternatives[0].transcript value out of the response. */
    private static String extractTranscript(String json) {
        int t = json.indexOf("\"transcript\"");
        if (t < 0) {
            return null;
        }
        int q = json.indexOf('"', json.indexOf(':', t) + 1);
        if (q < 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = q + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') {
                break;
            }
            if (c == '\\' && i + 1 < json.length()) {
                char n = json.charAt(++i);
                switch (n) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'u':
                        if (i + 4 < json.length()) {
                            sb.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                        break;
                    default: sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private String buildConfig(String sid) {
        return "{\"config\":{"
                + "\"encoding\":\"LINEAR16\","
                + "\"language_code\":\"" + language + "\","
                + "\"result_form\":\"WBEST\","
                + "\"punctuation_mode\":\"NORMAL_PUNCTUATION\","
                + "\"metadata\":{"
                + "\"client_info\":{\"product_category\":\"sogou_ime\",\"product_id\":\"android_trunk\",\"product_version\":\"10.32.21\"},"
                + "\"sdk_info\":{\"sdk_category\":\"sogou_ime\",\"sdk_id\":\"android_ime\",\"sdk_version\":\"13.0.0\"},"
                + "\"host_os_info\":{\"os_category\":\"android\",\"os_id\":\"android\",\"os_version\":\"14\"},"
                + "\"host_device_info\":{\"device_category\":\"phone\",\"device_uuid\":\"" + UUID.randomUUID().toString().replace("-", "") + "\"},"
                + "\"user_info\":{\"user_category\":\"anonymous\",\"user_id\":\"anonymous\"},"
                + "\"network_info\":{\"network_type\":\"wifi\"},"
                + "\"audio_info\":{\"audio_id\":\"" + sid + "\",\"audio_slice_id\":\"" + sid + "-0\"}"
                + "}},"
                + "\"interim_results\":true,"
                + "\"single_utterance\":true}";
    }
}
