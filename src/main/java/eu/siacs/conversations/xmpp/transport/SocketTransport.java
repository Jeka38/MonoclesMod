package eu.siacs.conversations.xmpp.transport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * Plain TCP transport (with or without TLS). The XML stream is byte-for-byte the socket stream.
 */
public class SocketTransport implements XmppTransport {

    private final Socket socket;

    public SocketTransport(final Socket socket) {
        this.socket = socket;
    }

    public Socket getSocket() {
        return socket;
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return socket.getInputStream();
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        return socket.getOutputStream();
    }

    @Override
    public boolean isFramed() {
        return false;
    }

    @Override
    public void flush() {
        // TagWriter flushes after each write; raw sockets need nothing extra.
    }

    @Override
    public void closeStream() {
        // The caller writes </stream:stream> and lets the server answer.
    }

    @Override
    public String describe() {
        return "tcp " + socket.getInetAddress() + ":" + socket.getPort();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
