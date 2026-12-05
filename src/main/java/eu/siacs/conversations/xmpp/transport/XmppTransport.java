package eu.siacs.conversations.xmpp.transport;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * A transport that carries an XMPP stream.
 *
 * TCP, Tor and I2P use a plain {@link java.net.Socket}; WebSocket (RFC 7395) and BOSH
 * (XEP-0124/0206) need their own framing. Everything above this interface — stream negotiation,
 * SASL, resource binding, stream management, CSI — works on a byte stream and does not care how
 * those bytes travel.
 */
public interface XmppTransport extends Closeable {

    /** Bytes received from the server, i.e. the XMPP stream as XML. */
    InputStream getInputStream() throws IOException;

    /** Bytes sent to the server. Some transports need a {@link #flush()} after every stanza. */
    OutputStream getOutputStream() throws IOException;

    /**
     * True when the transport runs XML inside frames (WebSocket, BOSH) instead of a continuous
     * stream. The stream opener and closer then differ: RFC 7395 uses {@code <open/>}/{@code
     * <close/>} in the {@code urn:ietf:params:xml:ns:xmpp-framing} namespace.
     */
    boolean isFramed();

    /**
     * Which restart element the transport needs after SASL, i.e. how the stream is re-opened.
     *
     * Raw TCP and WebSocket re-open with the normal stream opener ({@code <stream:stream>} or
     * {@code <open/>}). BOSH (XEP-0206 §5) instead sends a {@code <body xmpp:restart='true'/>}
     * request, which is not part of the XML stream at all.
     */
    default RestartStyle restartStyle() {
        return RestartStyle.STREAM;
    }

    /**
     * Re-opens the stream itself when {@link #restartStyle()} is {@link RestartStyle#BOSH}. Called
     * after SASL success instead of writing a new stream opener.
     */
    default void restartStream() throws IOException {
        throw new UnsupportedOperationException("this transport has no separate stream restart");
    }

    /**
     * True when the stream is TLS by virtue of the transport itself (wss://, https://), so no
     * STARTTLS or TLS upgrade happens inside the stream.
     */
    default boolean isImplicitlySecure() {
        return isFramed();
    }

    enum RestartStyle {
        /** Re-open the stream inside the transport (TCP, WebSocket). */
        STREAM,
        /** Send a BOSH {@code <body xmpp:restart='true'/>} request (XEP-0206). */
        BOSH
    }

    /** Sends queued frames; a no-op for a raw socket. */
    void flush() throws IOException;

    /**
     * Signals a graceful end of the stream before {@link #close()}. For frames this is the RFC 7395
     * {@code <close/>}; for raw TCP the classic {@code </stream:stream>} is written by the caller.
     */
    void closeStream() throws IOException;

    /** Human readable description for logs, e.g. "websocket wss://host/xmpp-websocket". */
    String describe();

    @Override
    void close() throws IOException;
}
