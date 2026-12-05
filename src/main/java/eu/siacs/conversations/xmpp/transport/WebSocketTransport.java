package eu.siacs.conversations.xmpp.transport;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import eu.siacs.conversations.xml.Namespace;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * XMPP over WebSocket (RFC 7395).
 *
 * The XMPP stream travels inside WebSocket frames: each frame holds one complete XML element, and
 * the stream is opened/closed with {@code <open/>}/{@code <close/>} from the {@code
 * urn:ietf:params:xml:ns:xmpp-framing} namespace instead of an unclosed {@code <stream:stream>}.
 *
 * Everything above this class (SASL, resource binding, stream management, CSI) keeps working on a
 * byte stream: incoming frames are concatenated into an {@link InputStream}, and outgoing bytes are
 * grouped into frames at element boundaries.
 */
public class WebSocketTransport implements XmppTransport {

    public static final String SUB_PROTOCOL = "xmpp";
    public static final String FRAMING_NAMESPACE = "urn:ietf:params:xml:ns:xmpp-framing";

    private static final long HANDSHAKE_TIMEOUT_SECONDS = 30;
    private static final Pattern ATTRIBUTE =
            Pattern.compile("([A-Za-z_:][-A-Za-z0-9_:.]*)\\s*=\\s*(['\"])(.*?)\\2", Pattern.DOTALL);

    /** A default (unprefixed) {@code xmlns} attribute on an element's start tag. */
    private static final Pattern DEFAULT_NAMESPACE =
            Pattern.compile("\\sxmlns\\s*=\\s*(['\"])");

    /** Default path a server exposes RFC 7395 on (Prosody mod_websocket, ejabberd, Snikket). */
    public static final String DEFAULT_PATH = "/xmpp-websocket";

    /** Account key holding the full ws:// or wss:// URL, empty when WebSocket is not used. */
    public static final String ACCOUNT_KEY_URL = "websocket_url";

    private final String url;
    private final OkHttpClient client;
    private final FrameInputStream inputStream = new FrameInputStream();
    private final FrameOutputStream outputStream = new FrameOutputStream();
    private final LinkedBlockingQueue<String> incoming = new LinkedBlockingQueue<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile WebSocket webSocket;
    private volatile Throwable failure;
    private volatile Certificate[] peerCertificates;

    public WebSocketTransport(final String url, final OkHttpClient client) {
        this.url = url;
        this.client = client;
    }

    /**
     * Performs the HTTP upgrade and waits for the server to accept the {@code xmpp} subprotocol.
     * Blocking; run it on the connection thread.
     */
    public void connect() throws IOException {
        final Request request = new Request.Builder()
                .url(url)
                .header("Sec-WebSocket-Protocol", SUB_PROTOCOL)
                .build();
        final Handshake handshake = new Handshake();
        this.webSocket = client.newWebSocket(request, new Listener(handshake));
        if (!handshake.await()) {
            this.webSocket.cancel();
            final Throwable cause = handshake.failure;
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException("webSocket handshake timed out", cause);
        }
        if (handshake.protocol == null || !SUB_PROTOCOL.equalsIgnoreCase(handshake.protocol)) {
            this.webSocket.close(1002, "xmpp subprotocol required");
            throw new IOException("server did not negotiate the '" + SUB_PROTOCOL + "' subprotocol");
        }
        this.peerCertificates = handshake.certificates;
        this.inputStream.attach(incoming);
    }

    /** TLS certificates presented by the endpoint (for DANE / trust display). */
    @Nullable
    public Certificate[] getPeerCertificates() {
        return peerCertificates;
    }

    @Override
    public InputStream getInputStream() {
        return inputStream;
    }

    @Override
    public OutputStream getOutputStream() {
        return outputStream;
    }
    @Override
    public boolean isFramed() {
        return true;
    }

    /**
     * Only {@code wss://} is TLS; a plain {@code ws://} endpoint is not secure and must not be
     * treated as if STARTTLS had already happened.
     */
    @Override
    public boolean isImplicitlySecure() {
        return url != null && url.toLowerCase(java.util.Locale.ROOT).startsWith("wss://");
    }

    @Override
    public void flush() {
        outputStream.flushFrame();
    }

    @Override
    public void closeStream() {
        final WebSocket socket = webSocket;
        if (socket != null) {
            // RFC 7395 §3.6: the closing frame ends the stream, the server then closes the socket.
            socket.send("<close xmlns='" + FRAMING_NAMESPACE + "'/>");
        }
    }

    @Override
    public String describe() {
        return "websocket " + url;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final WebSocket socket = webSocket;
        if (socket != null) {
            socket.close(1000, null);
        }
        inputStream.finish();
    }

    /** True when the account is configured to connect over WebSocket. */
    public static boolean isWebSocketUrl(final eu.siacs.conversations.entities.Account account) {
        final String url = account == null ? null : account.getKey(ACCOUNT_KEY_URL);
        return url != null && !url.trim().isEmpty();
    }

    /**
     * Turns whatever the user typed into an absolute URL. A scheme is optional: a bare host (or
     * host/path) gets {@code wss://}, {@code https://} becomes {@code wss://} and {@code http://}
     * becomes {@code ws://}. Empty input means "do not use WebSocket" and yields {@code null}.
     */
    @Nullable
    public static String normalize(@Nullable final String input) {
        if (input == null) {
            return null;
        }
        final String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        final String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("wss://") || lower.startsWith("ws://")) {
            return trimmed;
        }
        if (lower.startsWith("https://")) {
            return "wss://" + trimmed.substring("https://".length());
        }
        if (lower.startsWith("http://")) {
            return "ws://" + trimmed.substring("http://".length());
        }
        if (lower.contains("://")) {
            // an unknown scheme; leave it alone so validation can reject it
            return trimmed;
        }
        return "wss://" + trimmed;
    }

    /**
     * The configured endpoint (normalized, see {@link #normalize(String)}), or {@code
     * wss://<host><path>} built from the account's hostname (or service domain) when only a bare
     * hostname was given.
     */
    public static String urlFor(final eu.siacs.conversations.entities.Account account) {
        final String configured = normalize(account.getKey(ACCOUNT_KEY_URL));
        if (configured != null) {
            return configured;
        }
        final String hostname = account.getHostname();
        final String host = hostname == null || hostname.isEmpty() ? account.getServer() : hostname;
        return "wss://" + host + DEFAULT_PATH;
    }

    private final class Listener extends WebSocketListener {

        private final Handshake handshake;

        private Listener(final Handshake handshake) {
            this.handshake = handshake;
        }

        @Override
        public void onOpen(@NonNull final WebSocket webSocket, @NonNull final Response response) {
            Certificate[] certificates = null;
            try {
                if (response.handshake() != null) {
                    certificates = response.handshake().peerCertificates().toArray(new Certificate[0]);
                }
            } catch (final Exception e) {
                // best effort: the trust manager has already validated the chain
            }
            handshake.success(response.header("Sec-WebSocket-Protocol"), certificates);
        }

        @Override
        public void onMessage(@NonNull final WebSocket webSocket, @NonNull final String text) {
            incoming.add(text);
        }

        @Override
        public void onMessage(@NonNull final WebSocket webSocket, @NonNull final ByteString bytes) {
            // RFC 7395 requires text frames; decode binary frames anyway for tolerant servers.
            incoming.add(bytes.utf8());
        }

        @Override
        public void onFailure(
                @NonNull final WebSocket webSocket,
                @NonNull final Throwable t,
                @Nullable final Response response) {
            failure = t;
            handshake.fail(t);
            inputStream.finish();
        }

        @Override
        public void onClosing(
                @NonNull final WebSocket webSocket, final int code, @NonNull final String reason) {
            webSocket.close(1000, null);
        }

        @Override
        public void onClosed(
                @NonNull final WebSocket webSocket, final int code, @NonNull final String reason) {
            inputStream.finish();
        }
    }

    private static final class Handshake {
        private final CountDownLatch latch = new CountDownLatch(1);
        private volatile String protocol;
        private volatile Certificate[] certificates;
        private volatile Throwable failure;

        void success(final String protocol, final Certificate[] certificates) {
            this.protocol = protocol;
            this.certificates = certificates;
            latch.countDown();
        }

        void fail(final Throwable throwable) {
            this.failure = throwable;
            latch.countDown();
        }

        boolean await() throws IOException {
            try {
                return latch.await(HANDSHAKE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while opening the webSocket", e);
            }
        }
    }

    /** Concatenates incoming frames into the byte stream the XML parser reads. */
    private final class FrameInputStream extends InputStream {

        private LinkedBlockingQueue<String> source;
        private byte[] current;
        private int position;
        private volatile boolean finished;
        private volatile boolean closed;

        void attach(final LinkedBlockingQueue<String> source) {
            this.source = source;
        }

        @Override
        public int read() throws IOException {
            final byte[] one = new byte[1];
            final int count = read(one, 0, 1);
            return count == -1 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(@NonNull final byte[] buffer, final int offset, final int length)
                throws IOException {
            if (length == 0) {
                return 0;
            }
            while (true) {
                if (current != null && position < current.length) {
                    final int count = Math.min(length, current.length - position);
                    System.arraycopy(current, position, buffer, offset, count);
                    position += count;
                    if (position >= current.length) {
                        current = null;
                        position = 0;
                    }
                    return count;
                }
                if (finished && (source == null || source.isEmpty())) {
                    return -1;
                }
                final String frame;
                try {
                    frame = source == null ? null : source.poll(100, TimeUnit.MILLISECONDS);
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted while reading a webSocket frame", e);
                }
                if (frame == null) {
                    if (closed) {
                        return -1;
                    }
                    if (failure != null) {
                        throw new IOException("webSocket failed", failure);
                    }
                    continue;
                }
                current = frame.getBytes(StandardCharsets.UTF_8);
                position = 0;
            }
        }

        @Override
        public int available() {
            return current == null ? 0 : current.length - position;
        }

        @Override
        public void close() {
            closed = true;
            finished = true;
        }

        void finish() {
            finished = true;
        }
    }

    /**
     * Groups outgoing XML into one frame per top-level element.
     *
     * The ordinary writer emits a document prologue and {@code <stream:stream>}. RFC 7395 has no
     * prologue and replaces the stream opener with {@code <open/>}, so those bytes are mapped here.
     */
    private final class FrameOutputStream extends OutputStream {

        private final ElementFramer framer = new ElementFramer(this::sendElement);

        @Override
        public void write(final int b) {
            framer.write(b);
        }

        @Override
        public void write(@NonNull final byte[] bytes, final int offset, final int length) {
            framer.write(bytes, offset, length);
        }

        @Override
        public void flush() {
            flushFrame();
        }

        /** Emits whatever is buffered, even an incomplete element (used on shutdown). */
        void flushFrame() {
            framer.flushElement();
        }

        private void sendElement(final String element) {
            if (element.startsWith("<?xml")) {
                return;
            }
            if (element.startsWith("<stream:stream")) {
                send(openFrame(element));
                return;
            }
            if (element.equals("</stream:stream>")) {
                return;
            }
            send(declareClientNamespace(element));
        }

        /**
         * Every RFC 7395 frame is a standalone document, so a stanza cannot inherit the stream's
         * {@code jabber:client} default namespace. The layers above only set namespaces on
         * non-stanza elements (SASL, stream management, ...), so a missing default namespace on
         * the root element always means "this is a stanza".
         */
        private String declareClientNamespace(final String element) {
            final int end = rootTagEnd(element);
            if (end < 0) {
                return element;
            }
            final String rootTag = element.substring(0, end + 1);
            if (DEFAULT_NAMESPACE.matcher(rootTag).find()) {
                return element;
            }
            return element.substring(0, end)
                    + " xmlns='" + Namespace.JABBER_CLIENT + "'"
                    + element.substring(end);
        }

        /** Index of the {@code >} that closes the element's own start tag, or -1. */
        private int rootTagEnd(final String element) {
            char quote = 0;
            for (int i = 0; i < element.length(); i++) {
                final char c = element.charAt(i);
                if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                } else if (c == '\'' || c == '"') {
                    quote = c;
                } else if (c == '>') {
                    return i;
                }
            }
            return -1;
        }

        /** Rewrites {@code <stream:stream ...>} into an RFC 7395 {@code <open/>} frame. */
        private String openFrame(final String streamOpener) {
            final Map<String, String> attributes = new LinkedHashMap<>();
            final Matcher matcher = ATTRIBUTE.matcher(streamOpener);
            while (matcher.find()) {
                attributes.put(matcher.group(1), matcher.group(3));
            }
            final StringBuilder open = new StringBuilder("<open xmlns='")
                    .append(FRAMING_NAMESPACE)
                    .append('\'');
            for (final String name : new String[] {"from", "to", "id", "version", "xml:lang"}) {
                final String value = attributes.get(name);
                if (value != null && !value.isEmpty()) {
                    open.append(' ').append(name).append("='").append(value).append('\'');
                }
            }
            return open.append("/>").toString();
        }

        private void send(final String frame) {
            final WebSocket socket = webSocket;
            if (socket == null || closed.get()) {
                return;
            }
            socket.send(frame);
        }
    }
}
