package eu.siacs.conversations.xmpp.transport;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Splits a continuous XML byte stream into complete top-level elements.
 *
 * Framed transports (WebSocket, BOSH) must send one element per frame/request, while the layers
 * above only ever write bytes: a document prologue, a stream opener, stanzas, a stream closer. This
 * scanner tracks element depth — honouring attribute quotes and skipping {@code <? ?>} and {@code
 * <!-- -->} — and hands every finished top-level element to a callback.
 *
 * XML text cannot contain a raw {@code <}, so a minimal scanner is sufficient here.
 */
final class ElementFramer {

    interface Callback {
        /**
         * A complete element, or (after {@link #flushElement()}) whatever has been buffered.
         *
         * @param element the serialized XML, trimmed, never empty
         */
        void onElement(@NonNull String element);
    }

    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final Callback callback;

    /** Number of currently open elements in {@link #buffer}. */
    private int depth;
    private boolean inTag;
    private boolean tagClosing;
    private boolean tagNameSeen;
    private boolean inSkip;
    private char quote;
    private char previous;

    ElementFramer(final Callback callback) {
        this.callback = callback;
    }

    synchronized void write(final int b) {
        final char c = (char) (b & 0xFF);
        if (outsideElement() && c != '<') {
            // whitespace and stray text between elements is not part of any frame
            return;
        }
        buffer.write(b);
        scan(c);
        if (outsideElement()) {
            emit();
        }
    }

    synchronized void write(@NonNull final byte[] bytes, final int offset, final int length) {
        for (int i = 0; i < length; i++) {
            write(bytes[offset + i]);
        }
    }

    /** Emits whatever is buffered, even an incomplete element (used on shutdown). */
    synchronized void flushElement() {
        if (buffer.size() == 0) {
            return;
        }
        final String element = take();
        if (!element.isEmpty()) {
            callback.onElement(element);
        }
    }

    private boolean outsideElement() {
        return depth == 0 && !inTag && !inSkip && quote == 0;
    }

    private String take() {
        final String element = buffer.toString(StandardCharsets.UTF_8).trim();
        buffer.reset();
        depth = 0;
        inTag = false;
        tagClosing = false;
        tagNameSeen = false;
        inSkip = false;
        quote = 0;
        previous = 0;
        return element;
    }

    private void emit() {
        final String element = take();
        if (!element.isEmpty()) {
            callback.onElement(element);
        }
    }

    private void scan(final char c) {
        if (inSkip) {
            if (c == '>') {
                inSkip = false;
                inTag = false;
            }
            previous = c;
            return;
        }
        if (quote != 0) {
            if (c == quote) {
                quote = 0;
            }
            previous = c;
            return;
        }
        if (inTag) {
            if (!tagNameSeen) {
                if (c == '/') {
                    tagClosing = true;
                    tagNameSeen = true;
                } else if (c == '!' || c == '?') {
                    inSkip = true;
                    tagNameSeen = true;
                } else if (!Character.isWhitespace(c)) {
                    tagNameSeen = true;
                }
                previous = c;
                return;
            }
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                inTag = false;
                if (tagClosing) {
                    depth = Math.max(0, depth - 1);
                } else if (previous != '/') {
                    // A stream opener is not a container in a framed transport: it is a frame of
                    // its own and must not swallow the stanzas that follow.
                    if (!startsWithStreamOpener()) {
                        depth++;
                    }
                }
            }
            previous = c;
            return;
        }
        if (c == '<') {
            inTag = true;
            tagClosing = false;
            tagNameSeen = false;
        }
        previous = c;
    }

    private boolean startsWithStreamOpener() {
        return buffer.toString(StandardCharsets.UTF_8).startsWith("<stream:stream");
    }
}
