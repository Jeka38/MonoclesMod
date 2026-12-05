package eu.siacs.conversations.xmpp.transport;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import android.util.Log;
import eu.siacs.conversations.Config;

import eu.siacs.conversations.xml.Element;
import eu.siacs.conversations.xml.TextNode;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

/**
 * XMPP over BOSH (XEP-0124, XEP-0206).
 *
 * BOSH is HTTP long polling: the client POSTs a {@code <body/>} wrapper, the connection manager
 * holds the request until it has something to deliver and answers with one {@code <body/>} that
 * contains zero or more stanzas. A session starts with a {@code rid} (sequence number), {@code
 * wait}, {@code hold} and {@code ver}; every later request repeats the {@code sid} and uses the next
 * {@code rid}.
 *
 * The rest of the client works on a byte stream: outgoing elements are collected by an {@link
 * ElementFramer} and sent as requests, incoming stanzas are serialized back into that stream.
 */
public class BoshTransport implements XmppTransport {

    public static final String NAMESPACE = "http://jabber.org/protocol/httpbind";
    public static final String XBOSH_NAMESPACE = "urn:xmpp:xbosh";
    public static final String STREAMS_NAMESPACE = "http://etherx.jabber.org/streams";

    /** Account key holding the BOSH endpoint URL, empty when BOSH is not used. */
    public static final String ACCOUNT_KEY_URL = "bosh_url";

    /** Default paths servers expose BOSH on (Prosody mod_bosh, ejabberd, Snikket). */
    public static final String DEFAULT_PATH = "/http-bind";
    public static final String DEFAULT_PATH_ALT = "/bosh";

    private static final MediaType CONTENT_TYPE = MediaType.get("text/xml; charset=utf-8");

    /** XEP-0124 §7.1: how long the client asks the connection manager to hold a request. */
    private static final int WAIT_SECONDS = 60;
    /** One held request plus the one we are about to send is enough. */
    private static final int HOLD = 1;
    /** Upper bound for stanzas batched into one request. */
    private static final int MAX_STANZAS_PER_REQUEST = 10;

    private final String url;
    private final OkHttpClient client;
    private final String domain;
    private final String fromJid;
    private final SecureRandom random = new SecureRandom();
    private final ResponseInputStream inputStream = new ResponseInputStream();
    private final RequestOutputStream outputStream = new RequestOutputStream();
    private final LinkedBlockingQueue<String> incoming = new LinkedBlockingQueue<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    /** Set while a terminate request is on its way, so the poller stops quietly. */
    private final AtomicBoolean terminating = new AtomicBoolean(false);

    /** Guards {@link #rid} so requests leave in ascending order (XEP-0124 §7.1). */
    private final Object ridLock = new Object();

    private volatile long rid;
    private volatile String sid;
    private final java.util.Set<Call> activeCalls =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    private volatile Throwable failure;
    private volatile Map<String, String> bodyAttributes = new LinkedHashMap<>();

    public BoshTransport(
            final String url, final OkHttpClient client, final String domain, final String fromJid) {
        this.url = url;
        this.client = client;
        this.domain = domain;
        this.fromJid = fromJid;
        this.rid = 1_000_000L + Math.abs(random.nextLong() % 1_000_000_000L);
    }

    /** True when the account is configured to connect over BOSH. */
    public static boolean isBoshUrl(final eu.siacs.conversations.entities.Account account) {
        final String url = account == null ? null : account.getKey(ACCOUNT_KEY_URL);
        return url != null && !url.trim().isEmpty();
    }

    /**
     * Turns whatever the user typed into an absolute URL. A scheme is optional: a bare host (or
     * host/path) gets {@code https://}, {@code wss://} becomes {@code https://} and {@code ws://}
     * becomes {@code http://}. Empty input yields {@code null}.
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
        final String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return trimmed;
        }
        if (lower.startsWith("wss://")) {
            return "https://" + trimmed.substring("wss://".length());
        }
        if (lower.startsWith("ws://")) {
            return "http://" + trimmed.substring("ws://".length());
        }
        if (lower.contains("://")) {
            return trimmed;
        }
        return "https://" + trimmed;
    }

    /** The configured endpoint, or the default one on the account's hostname. */
    public static String urlFor(final eu.siacs.conversations.entities.Account account) {
        final String configured = normalize(account.getKey(ACCOUNT_KEY_URL));
        if (configured != null) {
            return configured;
        }
        final String hostname = account.getHostname();
        final String host = hostname == null || hostname.isEmpty() ? account.getServer() : hostname;
        return "https://" + host + DEFAULT_PATH;
    }

    /** Creates the session (XEP-0124 §7.1) and starts delivering. Blocking. */
    public void connect() throws IOException {
        final Element body = new Element("body", NAMESPACE);
        body.setAttribute("content", CONTENT_TYPE.toString());
        body.setAttribute("hold", Integer.toString(HOLD));
        body.setAttribute("to", domain);
        body.setAttribute("ver", "1.6");
        body.setAttribute("wait", Integer.toString(WAIT_SECONDS));
        body.setAttribute("xml:lang", "en");
        body.setAttribute("xmlns:xmpp", XBOSH_NAMESPACE);
        body.setAttribute("xmpp:version", "1.0");
        if (fromJid != null && !fromJid.isEmpty()) {
            body.setAttribute("from", fromJid);
        }
        post(body);
        if (sid == null || sid.isEmpty()) {
            throw new IOException("bosh session was not created (no sid in response)");
        }
        adoptSessionAttributes();
        // Long polling must not block the connection thread: that thread runs the XML reader.
        final Thread poller = new Thread(this::serveForever, "bosh-poll");
        poller.setDaemon(true);
        poller.start();
    }

    /** Logs the parameters the connection manager picked; they are advisory for the client. */
    private void adoptSessionAttributes() {
        Log.d(
                Config.LOGTAG,
                describe()
                        + ": session wait="
                        + attribute("wait", "-")
                        + " hold="
                        + attribute("hold", "-")
                        + " polling="
                        + attribute("polling", "-")
                        + " inactivity="
                        + attribute("inactivity", "-"));
    }

    private String attribute(final String name, final String fallback) {
        final String value = bodyAttributes.get(name);
        return value == null || value.isEmpty() ? fallback : value;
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

    /** Only an {@code https://} BOSH URL is TLS; plain {@code http://} is not secure. */
    @Override
    public boolean isImplicitlySecure() {
        return url != null && url.toLowerCase(java.util.Locale.ROOT).startsWith("https://");
    }

    /**
     * XEP-0206 §5: after SASL the client re-opens the stream with {@code <body xmpp:restart='true'/>}
     * instead of writing a stream opener. The answer of the connection manager carries the new
     * {@code <stream:features/>}, which simply lands in the incoming queue.
     */
    @Override
    public RestartStyle restartStyle() {
        return RestartStyle.BOSH;
    }

    @Override
    public void restartStream() throws IOException {
        final Element body = new Element("body", NAMESPACE);
        body.setAttribute("sid", sid);
        body.setAttribute("to", domain);
        body.setAttribute("xml:lang", "en");
        body.setAttribute("xmpp:restart", "true");
        body.setAttribute("xmlns:xmpp", XBOSH_NAMESPACE);
        post(body);
    }

    @Override
    public void flush() throws IOException {
        outputStream.sendPending();
    }

    @Override
    public void closeStream() throws IOException {
        if (closed.get()) {
            // close() already cancelled the requests; the session expires by inactivity.
            return;
        }
        terminating.set(true);
        final Element body = new Element("body", NAMESPACE);
        body.setAttribute("sid", sid);
        body.setAttribute("type", "terminate");
        try {
            post(body);
        } catch (final IOException e) {
            // the session is gone anyway; there is nothing useful left to do
        } finally {
            inputStream.finish();
        }
    }

    @Override
    public String describe() {
        return "bosh " + url;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (final Call call : activeCalls) {
            call.cancel();
        }
        inputStream.finish();
    }

    /** Must be called while holding {@link #ridLock}. */
    private long nextRidLocked() {
        rid = rid + 1;
        return rid;
    }

    /**
     * Keeps one request in flight at all times so server stanzas arrive promptly (XEP-0124 §7.2).
     * Runs until the stream is closed or the connection fails.
     */
    private void serveForever() {
        while (!closed.get()) {
            final Element body = new Element("body", NAMESPACE);
            body.setAttribute("sid", sid);
            try {
                post(body);
            } catch (final IOException e) {
                if (closed.get() || terminating.get()) {
                    return;
                }
                failure = e;
                inputStream.finish();
                return;
            }
        }
    }

    /**
     * Sends one request, queues the answer's stanzas and records the session attributes.
     *
     * The {@code rid} is assigned under {@link #ridLock} so requests leave in ascending order
     * (XEP-0124 §7.1). The HTTP call itself runs outside the lock: a held poll and a stanza request
     * may be in flight at the same time.
     */
    private Element post(final Element body) throws IOException {
        final Call call;
        synchronized (ridLock) {
            body.setAttribute("rid", Long.toString(nextRidLocked()));
            final Request request = new Request.Builder()
                    .url(url)
                    .header("Content-Type", CONTENT_TYPE.toString())
                    .post(new XmlBody(body.toString()))
                    .build();
            call = client.newCall(request);
            activeCalls.add(call);
        }
        final String text;
        try (final Response response = call.execute()) {
            final ResponseBody responseBody = response.body();
            if (!response.isSuccessful() || responseBody == null) {
                throw new IOException("bosh request failed with HTTP " + response.code());
            }
            text = responseBody.string();
        } finally {
            activeCalls.remove(call);
        }
        final Element parsed = parse(text);
        if (parsed == null) {
            throw new IOException("bosh response was not a <body/> element");
        }
        bodyAttributes = xmlAttributes(parsed);
        sid = attribute("sid", sid);
        final String type = parsed.getAttribute("type");
        if ("terminate".equals(type)) {
            final Element condition = parsed.findChild("condition", null);
            throw new IOException("bosh session terminated"
                    + (condition == null ? "" : ": " + condition.getContent()));
        }
        for (final Element child : parsed.getChildren()) {
            incoming.add(child.toString());
        }
        return parsed;
    }

    /**
     * Parses one HTTP body into an {@link Element}. BOSH responses are one root {@code <body/>};
     * empty responses are legal and simply yield no stanzas.
     */
    private static Element parse(final String xml) {
        final org.xmlpull.v1.XmlPullParser parser = android.util.Xml.newPullParser();
        try {
            parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setInput(new StringReader(xml));
            while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (parser.getEventType() == org.xmlpull.v1.XmlPullParser.START_TAG) {
                    return pullElement(parser);
                }
            }
        } catch (final Exception e) {
            return null;
        }
        return null;
    }

    /**
     * Reads the element the pull parser is positioned at, including its children. The namespace is
     * turned back into a plain {@code xmlns} attribute so that serialized children keep their
     * prefixes (notably {@code stream:features}).
     */
    private static Element pullElement(final org.xmlpull.v1.XmlPullParser parser)
            throws org.xmlpull.v1.XmlPullParserException, IOException {
        final Element element = new Element(parser.getName());
        final String namespace = parser.getNamespace();
        if (namespace != null && !namespace.isEmpty()) {
            element.setAttribute("xmlns", namespace);
        }
        for (int i = 0; i < parser.getAttributeCount(); i++) {
            final String name = parser.getAttributeName(i);
            final String prefix = parser.getAttributePrefix(i);
            element.setAttribute(prefix == null || prefix.isEmpty() ? name : prefix + ":" + name,
                    parser.getAttributeValue(i));
        }
        final int depth = parser.getDepth();
        while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            final int event = parser.getEventType();
            if (event == org.xmlpull.v1.XmlPullParser.END_TAG && parser.getDepth() == depth) {
                break;
            }
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG) {
                element.addChild(pullElement(parser));
            } else if (event == org.xmlpull.v1.XmlPullParser.TEXT) {
                element.addChild(new TextNode(parser.getText()));
            }
        }
        return element;
    }

    /** Session attributes as the parser delivers them, e.g. {@code {urn:xmpp:xbosh}restart}. */
    private static Map<String, String> xmlAttributes(final Element element) {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final String name : element.getAttributes().keySet()) {
            String plain = name;
            final int brace = name.indexOf('}');
            if (name.startsWith("{") && brace > 0) {
                final String namespace = name.substring(1, brace);
                final String local = name.substring(brace + 1);
                plain = XBOSH_NAMESPACE.equals(namespace) ? "xmpp:" + local : local;
            }
            result.put(plain, element.getAttribute(name));
        }
        return result;
    }

    /** Concatenates the stanzas of BOSH responses into the byte stream the XML reader consumes. */
    private final class ResponseInputStream extends InputStream {

        private byte[] current;
        private int position;
        private volatile boolean finished;
        private volatile boolean closed;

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
                if (finished && incoming.isEmpty()) {
                    return -1;
                }
                final String stanza;
                try {
                    stanza = incoming.poll(100, TimeUnit.MILLISECONDS);
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted while waiting for a bosh response", e);
                }
                if (stanza == null) {
                    if (closed) {
                        return -1;
                    }
                    if (failure != null) {
                        throw new IOException("bosh session failed", failure);
                    }
                    continue;
                }
                current = stanza.getBytes(StandardCharsets.UTF_8);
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
     * Collects outgoing XML into complete stanzas and posts them.
     *
     * A BOSH request holds one or more stanzas; the stream opener is not sent at all because the
     * {@code <body/>} request already opens the stream, so it is dropped here.
     */
    private final class RequestOutputStream extends OutputStream {

        private final ElementFramer framer = new ElementFramer(this::collect);
        private final List<String> pending = new ArrayList<>();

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
            try {
                sendPending();
            } catch (final IOException e) {
                failure = e;
            }
        }

        private void collect(final String element) {
            if (element.startsWith("<?xml")) {
                return;
            }
            if (element.startsWith("<stream:stream")) {
                // The <body/> request is the stream opener; nothing to send for it.
                return;
            }
            if (element.equals("</stream:stream>")) {
                return;
            }
            final boolean full;
            synchronized (pending) {
                pending.add(element);
                full = pending.size() >= MAX_STANZAS_PER_REQUEST;
            }
            if (full) {
                try {
                    sendPending();
                } catch (final IOException e) {
                    failure = e;
                }
            }
        }

        void sendPending() throws IOException {
            final Element body = new Element("body", NAMESPACE);
            body.setAttribute("sid", BoshTransport.this.sid);
            synchronized (pending) {
                if (pending.isEmpty()) {
                    return;
                }
                for (final String stanza : pending) {
                    body.addChild(parseFragment(stanza));
                }
                pending.clear();
            }
            post(body);
        }

        /**
         * Re-parses a serialized stanza so it becomes a proper child of the request body.
         *
         * On a TCP stream stanzas inherit {@code xmlns='jabber:client'} from {@code <stream:stream>};
         * inside a BOSH {@code <body/>} that default is different, so client stanzas need an explicit
         * namespace.
         */
        private Element parseFragment(final String stanza) throws IOException {
            final Element element = parse(stanza);
            if (element == null) {
                throw new IOException("could not re-parse outgoing stanza");
            }
            ensureClientNamespace(element);
            return element;
        }

        private void ensureClientNamespace(final Element element) {
            if (element.getAttribute("xmlns") != null) {
                return;
            }
            final String name = element.getName();
            if ("message".equals(name) || "iq".equals(name) || "presence".equals(name)) {
                element.setAttribute("xmlns", "jabber:client");
            }
        }
    }

    /** Request body writer; OkHttp streams this to the socket. */
    private static final class XmlBody extends RequestBody {

        private final byte[] bytes;

        private XmlBody(final String body) {
            this.bytes = body.getBytes(StandardCharsets.UTF_8);
        }

        @Nullable
        @Override
        public MediaType contentType() {
            return CONTENT_TYPE;
        }

        @Override
        public long contentLength() {
            return bytes.length;
        }

        @Override
        public void writeTo(@NonNull final BufferedSink sink) throws IOException {
            sink.write(bytes);
        }
    }
}
