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
