package eu.siacs.conversations.entities;

import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.text.Html;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import android.text.style.ImageSpan;
import android.text.style.ClickableSpan;
import android.util.Log;
import android.util.Base64;
import android.util.Pair;
import android.view.View;

import eu.siacs.conversations.ui.util.MyLinkify;

import de.monocles.mod.BobTransfer;
import de.monocles.mod.GetThumbnailForCid;
import de.monocles.mod.InlineImageSpan;

import java.io.IOException;
import java.util.stream.Collectors;
import eu.siacs.conversations.xml.Element;
import eu.siacs.conversations.xml.Tag;
import eu.siacs.conversations.xml.XmlReader;

import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import com.google.common.io.ByteSource;
import com.google.common.primitives.Longs;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.HashSet;
import java.security.NoSuchAlgorithmException;

import org.json.JSONException;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.crypto.axolotl.AxolotlService;
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus;
import eu.siacs.conversations.http.URL;
import eu.siacs.conversations.services.AvatarService;
import eu.siacs.conversations.ui.util.PresenceSelector;
import eu.siacs.conversations.utils.CryptoHelper;
import eu.siacs.conversations.utils.Emoticons;
import eu.siacs.conversations.utils.GeoHelper;
import eu.siacs.conversations.utils.MessageUtils;
import eu.siacs.conversations.utils.MimeUtils;
import eu.siacs.conversations.utils.StringUtils;
import eu.siacs.conversations.utils.Patterns;
import eu.siacs.conversations.utils.UIHelper;
import eu.siacs.conversations.utils.XmppUri;
import eu.siacs.conversations.xmpp.markup.MessageMarkup;
import eu.siacs.conversations.xmpp.styling.MessageStyling;
import eu.siacs.conversations.xml.Namespace;
import eu.siacs.conversations.services.NotificationService;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.xmpp.Jid;
import io.ipfs.cid.Cid;

public class Message extends AbstractEntity implements AvatarService.Avatarable {

    public static final String TABLENAME = "messages";

    public static final int STATUS_RECEIVED = 0;
    public static final int STATUS_UNSEND = 1;
    public static final int STATUS_SEND = 2;
    public static final int STATUS_SEND_FAILED = 3;
    public static final int STATUS_WAITING = 5;
    public static final int STATUS_OFFERED = 6;
    public static final int STATUS_SEND_RECEIVED = 7;
    public static final int STATUS_SEND_DISPLAYED = 8;

    public static final int ENCRYPTION_NONE = 0;
    public static final int ENCRYPTION_PGP = 1;
    public static final int ENCRYPTION_OTR = 2;
    public static final int ENCRYPTION_DECRYPTED = 3;
    public static final int ENCRYPTION_DECRYPTION_FAILED = 4;
    public static final int ENCRYPTION_AXOLOTL = 5;
    public static final int ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE = 6;
    public static final int ENCRYPTION_AXOLOTL_FAILED = 7;

    public static final int TYPE_TEXT = 0;
    public static final int TYPE_IMAGE = 1;
    public static final int TYPE_FILE = 2;
    public static final int TYPE_STATUS = 3;
    public static final int TYPE_PRIVATE = 4;
    public static final int TYPE_PRIVATE_FILE = 5;
    public static final int TYPE_RTP_SESSION = 6;
    // hidden XEP-0444 reaction carrier; never rendered as its own chat row
    public static final int TYPE_REACTION = 7;
    // a whiteboard share notice from a 1:1 contact; renders as a normal bubble with an "Open board" button
    public static final int TYPE_WHITEBOARD = 8;

    public static final String CONVERSATION = "conversationUuid";
    public static final String COUNTERPART = "counterpart";
    public static final String TRUE_COUNTERPART = "trueCounterpart";
    public static final String BODY = "body";
    public static final String BODY_LANGUAGE = "bodyLanguage";
    public static final String TIME_SENT = "timeSent";
    public static final String ENCRYPTION = "encryption";
    public static final String STATUS = "status";
    public static final String TYPE = "type";
    public static final String CARBON = "carbon";
    public static final String OOB = "oob";
    public static final String EDITED = "edited";
    public static final String REMOTE_MSG_ID = "remoteMsgId";
    public static final String SERVER_MSG_ID = "serverMsgId";
    public static final String RELATIVE_FILE_PATH = "relativeFilePath";
    public static final String FINGERPRINT = "axolotl_fingerprint";
    public static final String READ = "read";
    public static final String DELETED = "deleted";
    public static final String ERROR_MESSAGE = "errorMsg";
    public static final String READ_BY_MARKERS = "readByMarkers";
    public static final String MARKABLE = "markable";
    public static final String FILE_DELETED = "file_deleted";
    public static final String ME_COMMAND = "/me";
    public static final String ERROR_MESSAGE_CANCELLED = "eu.siacs.conversations.cancelled";
    public static final String DELETED_MESSAGE_BODY = "eu.siacs.conversations.message_deleted";
    public static final String DELETED_MESSAGE_BODY_OLD = "de.pixart.messenger.message_deleted";
    /** Marker body stored for a message removed by an incoming XEP-0424 retraction. Distinct from
     *  the local "delete" placeholder so the retraction time can be rendered as well. */
    public static final String RETRACTED_MESSAGE_BODY = "eu.siacs.conversations.message_retracted";
    public static final String RETRACT_ID = "retractId";
    public static final String RETRACTED_AT = "retractedAt";

    public boolean markable = false;
    protected String conversationUuid;
    protected Jid counterpart;
    protected Jid trueCounterpart;
    protected String occupantId = null;
    protected String body;
    protected String encryptedBody;
    protected String subject;

    protected long timeSent;
    protected long timeReceived;
    /** Wall-clock time of the XEP-0424 retraction that removed this message, or 0 when it was not
     *  retracted. Rendered next to the "message was retracted" placeholder. */
    protected long retractedAt = 0L;
    protected int encryption;
    protected int status;
    protected int type;
    protected boolean file_deleted = false;
    protected boolean carbon = false;
    private boolean oob = false;
    protected List<Element> payloads = new ArrayList<>();
    protected List<Edit> edits = new ArrayList<>();
    protected String relativeFilePath;
    protected boolean read = true;
    protected boolean deleted = false;
    /** XEP-0359 origin-id (or the stanza id when the sender did not add one). */
    protected String remoteMsgId = null;

    private String bodyLanguage = null;
    /** XEP-0359 stanza-id assigned by the server / MUC service. */
    protected String serverMsgId = null;
    private final Conversational conversation;
    protected Transferable transferable = null;
    private Message mNextMessage = null;
    private Message mPreviousMessage = null;
    private String axolotlFingerprint = null;
    private String errorMessage = null;
    private Set<ReadByMarker> readByMarkers = new CopyOnWriteArraySet<>();
    protected Message mInReplyTo = null;
    private String retractId = null;
    protected int resendCount = 0;

    private Boolean isGeoUri = null;
    private Boolean isXmppUri = null;
    private Boolean isWebUri = null;
    private String WebUri = null;
    private Boolean isEmojisOnly = null;
    private Boolean treatAsDownloadable = null;
    private Boolean isMention = null;
    private FileParams fileParams = null;
    private List<MucOptions.User> counterparts;
    private WeakReference<MucOptions.User> user;

    public static final Object PLAIN_TEXT_SPAN = new PlainTextSpan();

    protected Message(Conversational conversation) {
        this.conversation = conversation;
    }

    public Message(Conversational conversation, String body, int encryption) {
        this(conversation, body, encryption, STATUS_UNSEND);
    }

    public Message(Conversational conversation, String body, int encryption, int status) {
        this(conversation, java.util.UUID.randomUUID().toString(),
                conversation.getUuid(),
                conversation.getJid() == null ? null : conversation.getJid().asBareJid(),
                null,
                body,
                System.currentTimeMillis(),
                encryption,
                status,
                TYPE_TEXT,
                false,
                null,
                null,
                null,
                null,
                true,
                false,
                null,
                false,
                null,
                null,
                false,
                false,
                null,
                null,
                System.currentTimeMillis(),
                null,
                null,
                null);
    }

    public Message(Conversation conversation, int status, int type, final String remoteMsgId) {
        this(conversation, java.util.UUID.randomUUID().toString(),
                conversation.getUuid(),
                conversation.getJid() == null ? null : conversation.getJid().asBareJid(),
                null,
                null,
                System.currentTimeMillis(),
                Message.ENCRYPTION_NONE,
                status,
                type,
                false,
                remoteMsgId,
                null,
                null,
                null,
                true,
                false,
                null,
                false,
                null,
                null,
                false,
                false,
                null,
                null,
                System.currentTimeMillis(),
                null,
                null,
                null);
    }

    protected Message(final Conversational conversation, final String uuid, final String conversationUUid, final Jid counterpart,
                      final Jid trueCounterpart, final String body, final long timeSent,
                      final int encryption, final int status, final int type, final boolean carbon,
                      final String remoteMsgId, final String relativeFilePath,
                      final String serverMsgId, final String fingerprint, final boolean read, final boolean deleted,
                      final String edited, final boolean oob, final String errorMessage, final Set<ReadByMarker> readByMarkers,
                      final boolean markable, final boolean file_deleted, final String bodyLanguage, final String retractId, final long timeReceived, final String subject, final String fileParams, final List<Element> payloads) {
        this.conversation = conversation;
        this.uuid = uuid;
        this.conversationUuid = conversationUUid;
        this.counterpart = counterpart;
        this.trueCounterpart = trueCounterpart;
        this.body = body == null ? "" : body;
        this.timeSent = timeSent;
        this.encryption = encryption;
        this.status = status;
        this.type = type;
        this.carbon = carbon;
        this.remoteMsgId = remoteMsgId;
        this.relativeFilePath = relativeFilePath;
        this.serverMsgId = serverMsgId;
        this.axolotlFingerprint = fingerprint;
        this.read = read;
        this.deleted = deleted;
        this.edits = Edit.fromJson(edited);
        this.oob = oob;
        this.errorMessage = errorMessage;
        this.readByMarkers = readByMarkers == null ? new CopyOnWriteArraySet<>() : readByMarkers;
        this.markable = markable;
        this.file_deleted = file_deleted;
        this.bodyLanguage = bodyLanguage;
        this.retractId = retractId;
        this.timeReceived = timeReceived;
        this.subject = subject;
        if (payloads != null) this.payloads = payloads;
        if (fileParams != null && getSims().isEmpty()) this.fileParams = new FileParams(fileParams);
        applySimsTypeFromPayloads();
    }

    public static Message fromCursor(Cursor cursor, Conversation conversation) throws IOException {
        String payloadsStr = cursor.getString(cursor.getColumnIndex("payloads"));
        List<Element> payloads = new ArrayList<>();
        if (payloadsStr != null) {
            final XmlReader xmlReader = new XmlReader();
            xmlReader.setInputStream(ByteSource.wrap(payloadsStr.getBytes()).openStream());
            Tag tag;
            try {
                while ((tag = xmlReader.readTag()) != null) {
                    payloads.add(xmlReader.readElement(tag));
                }
            } catch (IOException e) {
                Log.e(Config.LOGTAG, "Failed to parse: " + payloadsStr, e);
            }
        }

        Message m = new Message(conversation,
                cursor.getString(cursor.getColumnIndex(UUID)),
                cursor.getString(cursor.getColumnIndex(CONVERSATION)),
                fromString(cursor.getString(cursor.getColumnIndex(COUNTERPART))),
                fromString(cursor.getString(cursor.getColumnIndex(TRUE_COUNTERPART))),
                cursor.getString(cursor.getColumnIndex(BODY)),
                cursor.getLong(cursor.getColumnIndex(TIME_SENT)),
                cursor.getInt(cursor.getColumnIndex(ENCRYPTION)),
                cursor.getInt(cursor.getColumnIndex(STATUS)),
                cursor.getInt(cursor.getColumnIndex(TYPE)),
                cursor.getInt(cursor.getColumnIndex(CARBON)) > 0,
                cursor.getString(cursor.getColumnIndex(REMOTE_MSG_ID)),
                cursor.getString(cursor.getColumnIndex(RELATIVE_FILE_PATH)),
                cursor.getString(cursor.getColumnIndex(SERVER_MSG_ID)),
                cursor.getString(cursor.getColumnIndex(FINGERPRINT)),
                cursor.getInt(cursor.getColumnIndex(READ)) > 0,
                cursor.getInt(cursor.getColumnIndex(DELETED)) > 0,
                cursor.getString(cursor.getColumnIndex(EDITED)),
                cursor.getInt(cursor.getColumnIndex(OOB)) > 0,
                cursor.getString(cursor.getColumnIndex(ERROR_MESSAGE)),
                ReadByMarker.fromJsonString(cursor.getString(cursor.getColumnIndex(READ_BY_MARKERS))),
                cursor.getInt(cursor.getColumnIndex(MARKABLE)) > 0,
                cursor.getInt(cursor.getColumnIndex(FILE_DELETED)) > 0,
                cursor.getString(cursor.getColumnIndex(BODY_LANGUAGE)),
                cursor.getString(cursor.getColumnIndex(RETRACT_ID)),
                cursor.getLong(cursor.getColumnIndex(cursor.isNull(cursor.getColumnIndex("timeReceived")) ? TIME_SENT : "timeReceived")),
                cursor.getString(cursor.getColumnIndex("subject")),
                cursor.getString(cursor.getColumnIndex("fileParams")),
                payloads
        );
        m.setOccupantId(cursor.getString(cursor.getColumnIndex("occupant_id")));
        final int retractedAtIndex = cursor.getColumnIndex(RETRACTED_AT);
        if (retractedAtIndex >= 0 && !cursor.isNull(retractedAtIndex)) {
            m.retractedAt = cursor.getLong(retractedAtIndex);
        }
        return m;
    }

    private static Jid fromString(String value) {
        try {
            if (value != null) {
                return Jid.of(value);
            }
        } catch (IllegalArgumentException e) {
            return null;
        }
        return null;
    }

    public static Message createStatusMessage(Conversation conversation, String body) {
        final Message message = new Message(conversation, body, ENCRYPTION_NONE, STATUS_RECEIVED);
        message.setType(Message.TYPE_STATUS);
        message.timeSent = System.currentTimeMillis();
        message.timeReceived = message.timeSent;
        return message;
    }

    public static Message createJoinedMessage(Conversation conversation, String nick) {
        return createStatusMessage(conversation, "MUC_JOINED:" + nick);
    }

    public static Message createLeftMessage(Conversation conversation, String nick) {
        return createStatusMessage(conversation, "MUC_LEFT:" + nick);
    }

    public static Message createLoadMoreMessage(Conversation conversation) {
        final Message message = new Message(conversation);
        message.setType(Message.TYPE_STATUS);
        message.body = "LOAD_MORE";
        return message;
    }

    /**
     * A local notice that a 1:1 contact started a shared whiteboard. It is a normal chat bubble
     * (not a push) with an "Open board" button; the body is the contact-facing text.
     */
    public static Message createWhiteboardNotice(
            final Conversation conversation, final Jid counterpart) {
        final Message message =
                new Message(conversation, Message.STATUS_RECEIVED, Message.TYPE_WHITEBOARD, null);
        message.setCounterpart(counterpart);
        message.setTime(System.currentTimeMillis());
        return message;
    }
    public ContentValues getmonoclesContentValues() {
        final FileParams fp = fileParams;
        ContentValues values = new ContentValues();
        values.put(UUID, uuid);
        values.put("subject", subject);
        values.put("fileParams", fp == null ? null : fp.toString());
        if (fp != null && !fp.isEmpty()) {
            List<Element> sims = getSims();
            if (sims.isEmpty()) {
                addPayload(fp.toSims());
            } else {
                sims.get(0).replaceChildren(fp.toSims().getChildren());
            }
        }
        values.put("payloads", payloads.size() < 1 ? null : payloads.stream().map(Object::toString).collect(Collectors.joining()));
        values.put("occupant_id", occupantId);
        values.put(RETRACTED_AT, retractedAt);
        return values;
    }

    @Override
    public ContentValues getContentValues() {
        ContentValues values = new ContentValues();
        values.put(UUID, uuid);
        values.put(CONVERSATION, conversationUuid);
        if (counterpart == null) {
            values.putNull(COUNTERPART);
        } else {
            values.put(COUNTERPART, counterpart.toString());
        }
        if (trueCounterpart == null) {
            values.putNull(TRUE_COUNTERPART);
        } else {
            values.put(TRUE_COUNTERPART, trueCounterpart.toString());
        }
        values.put(BODY, body.length() > Config.MAX_STORAGE_MESSAGE_CHARS ? body.substring(0, Config.MAX_STORAGE_MESSAGE_CHARS) : body);
        values.put(TIME_SENT, timeSent);
        values.put(ENCRYPTION, encryption);
        values.put(STATUS, status);
        values.put(TYPE, type);
        values.put(CARBON, carbon ? 1 : 0);
        values.put(REMOTE_MSG_ID, remoteMsgId);
        values.put(RELATIVE_FILE_PATH, relativeFilePath);
        values.put(SERVER_MSG_ID, serverMsgId);
        values.put(FINGERPRINT, axolotlFingerprint);
        values.put(READ, read ? 1 : 0);
        values.put(DELETED, deleted ? 1 : 0);
        try {
            values.put(EDITED, Edit.toJson(edits, retractId != null || deleted));
        } catch (JSONException e) {
            Log.e(Config.LOGTAG, "error persisting json for edits", e);
        }
        values.put(OOB, oob ? 1 : 0);
        values.put(ERROR_MESSAGE, errorMessage);
        values.put(READ_BY_MARKERS, ReadByMarker.toJson(readByMarkers).toString());
        values.put(MARKABLE, markable ? 1 : 0);
        values.put(FILE_DELETED, file_deleted ? 1 : 0);
        values.put(BODY_LANGUAGE, bodyLanguage);
        values.put(RETRACT_ID, retractId);
        return values;
    }
    public String replyId() {
        if (conversation.getMode() == Conversation.MODE_MULTI) return getServerMsgId();
        final String remote = getRemoteMsgId();
        if (remote == null && getStatus() > STATUS_RECEIVED) return getUuid();
        return remote;
    }

    /**
     * Stable id used to address this message in XEP-0444 reactions / XEP-0461 replies. Falls back
     * to the local UUID when no wire id is available (e.g. a MUC message without stanza-ids), so
     * reactions always have a non-null target id.
     */
    public String reactionId() {
        final String replyId = replyId();
        return replyId != null ? replyId : getUuid();
    }

    /**
     * Id of the message as peers know it, used as the target of a XEP-0308 correction. The local
     * DB UUID is deliberately only the last resort: editing a message received from another
     * device must still address the XEP-0359 origin-id / stanza-id, otherwise the correction
     * cannot be matched to the original anywhere but on the editing device.
     */
    public String getCorrectionTargetId() {
        // XEP-0308 must address the id the receiver knows the original by. For MUC traffic
        // that is the outer stanza id, which peers keep as the XEP-0359 origin-id: Psi matches
        // <replace id/> against that id, not against the room's <stanza-id/>. Our own outgoing
        // messages always carry <origin-id id=local UUID/>, so the local UUID is the right id
        // for them; received messages keep the sender's origin-id in remoteMsgId.
        // Check the wire id FIRST. A message reflected from another client of our own account
        // has status SEND_RECEIVED (> STATUS_RECEIVED) but is NOT one of our own outgoing
        // messages: its remoteMsgId is the sender's origin-id and must be used in <replace/>.
        // Only our own sent messages have no remoteMsgId; for them the local UUID is the
        // origin-id we put on the wire.
        if (remoteMsgId != null) {
            return remoteMsgId;
        }
        if (getStatus() > Message.STATUS_RECEIVED) {
            return getUuid();
        }
        // Peers without XEP-0359 leave no origin-id; then the MUC-assigned stanza-id is the
        // outer id the receiver sees.
        if (conversation.getMode() == Conversation.MODE_MULTI && !isPrivateMessage() && serverMsgId != null) {
            return serverMsgId;
        }
        return getUuid();
    }

    public Message reply(final boolean showDate) {
        // The whole quotation, including its sender/date header, is body text formatted per XEP-0393.
        final String fullMessage = MessageUtils.quote(this, showDate) + "\n\n";
        return new Message(conversation, fullMessage, ENCRYPTION_NONE);
    }

    public Message reply() {
        return reply(true);
    }


    public void clearReplyReact() {
        this.payloads.remove(getReactions());
        this.payloads.remove(getReply());
        clearFallbacks("urn:xmpp:reply:0", "urn:xmpp:reactions:0");
    }

    public void updateReplyTo(final boolean showDate, final Message replyTo, Spanned body) {
        clearReplyReact();

        if (body == null) body = new SpannableStringBuilder(getBody(true));
        setBody(MessageUtils.quote(replyTo, showDate) + "\n");

        final String replyId = replyTo.replyId();
        if (replyId == null) return;

        addPayload(
                new Element("reply", "urn:xmpp:reply:0")
                        .setAttribute("to", replyTo.getCounterpart())
                        .setAttribute("id", replyId)
        );
        final Element fallback = new Element("fallback", "urn:xmpp:fallback:0").setAttribute("for", "urn:xmpp:reply:0");
        fallback.addChild("body", "urn:xmpp:fallback:0")
                .setAttribute("start", "0")
                .setAttribute("end", "" + this.body.codePointCount(0, this.body.length()));
        addPayload(fallback);

        appendBody(body);
        setInReplyTo(replyTo);
    }

    public void updateReplyTo(final Message replyTo, Spanned body) {
        updateReplyTo(true, replyTo, body);
    }

    public Message react(String emoji) {
        final Set<String> emojis = new HashSet<>();
        if (conversation instanceof Conversation) {
            emojis.addAll(((Conversation) conversation).getOwnReactionEmojis(this));
        }
        emojis.add(emoji);
        return reactWith(emojis);
    }


    public void updateReaction(final Message reactTo, String emoji) {
        Set<String> emojis = new HashSet<>();
        if (conversation instanceof Conversation) emojis = ((Conversation) conversation).findReactionsTo(reactTo.replyId(), null);
        emojis.remove(getBody(true));
        emojis.add(emoji);
        updateReaction(reactTo, emojis);
    }

    public void updateReaction(final Message reactTo, final Set<String> emojis) {
        final String targetId = reactTo.reactionId();
        setBodyPreserveXHTML(String.join("", emojis));
        final Element fallback = new Element("fallback", "urn:xmpp:fallback:0").setAttribute("for", Namespace.REACTIONS);
        fallback.addChild("body", "urn:xmpp:fallback:0");
        addPayload(fallback);
        final Element reactions = new Element("reactions", Namespace.REACTIONS).setAttribute("id", targetId);
        for (String oneEmoji : emojis) {
            reactions.addChild("reaction", Namespace.REACTIONS).setContent(oneEmoji);
        }
        addPayload(reactions);
        // keep XEP-0454 (reactions:1) style plain-text fallback out of the way; the carrier is hidden
        addPayload(new Element("store", "urn:xmpp:hints"));
    }

    /**
     * Build a brand new reaction carrier message targeting this message. The carrier is what is
     * actually sent over the wire; the UI hides it and renders {@link #getReactionEmojis()} as
     * tiles under the target instead.
     */
    public Message reactWith(final Set<String> emojis) {
        final Message m = new Message(conversation, "", ENCRYPTION_NONE);
        m.setType(TYPE_REACTION);
        m.updateReaction(this, emojis);
        return m;
    }

    /**
     * A reaction carrier is a message that only exists to transport a XEP-0444
     * {@code <reactions id="…"/>} element. It must not be rendered as a chat row. The parser
     * tags all such messages with {@link #TYPE_REACTION}; the payload check keeps legacy rows
     * (stored before that type existed) hidden as well.
     */
    public boolean isReaction() {
        if (type == TYPE_REACTION) return true;
        final Element reactions = getReactions();
        return reactions != null && reactions.getAttribute("id") != null;
    }

    public Set<String> getReactionEmojis() {
        final Set<String> emojis = new HashSet<>();
        final Element reactions = getReactions();
        if (reactions == null) {
            return emojis;
        }
        for (final Element el : reactions.getChildren()) {
            if (el.getName().equals("reaction") && Namespace.REACTIONS.equals(el.getNamespace())) {
                emojis.add(el.getContent());
            }
        }
        return emojis;
    }

    /** Id of the message this carrier reacts to, or null if this is not a carrier. */
    public String getReactionTargetId() {
        final Element reactions = getReactions();
        return reactions == null ? null : reactions.getAttribute("id");
    }

    public void setReactions(Element reactions) {
        if (this.payloads != null) {
            this.payloads.remove(getReactions());
        }
        addPayload(reactions);
    }

    public Element getReactions() {
        if (this.payloads == null) return null;

        for (Element el : this.payloads) {
            if (el.getName().equals("reactions") && el.getNamespace().equals("urn:xmpp:reactions:0")) {
                return el;
            }
        }

        return null;
    }


    public Element getThread() {
        if (this.payloads == null) return null;

        for (Element el : this.payloads) {
            if (el.getName().equals("thread") && el.getNamespace().equals("jabber:client")) {
                return el;
            }
        }

        return null;
    }

    public synchronized void clearFallbacks(String... includeFor) {
        this.payloads.removeAll(getFallbacks(includeFor));
    }

    /**
     * XHTML-IM is not used any more — messages are plain text — so this only reports the payload that
     * may have arrived from another client and never builds a new one.
     */
    @Nullable
    public synchronized Element getOrMakeHtml() {
        return getHtml();
    }

    public static String toPlainText(Spanned span) {
        SpannableStringBuilder builder = new SpannableStringBuilder(span);
        ImageSpan[] spans = builder.getSpans(0, builder.length(), ImageSpan.class);
        for (ImageSpan s : spans) {
            int start = builder.getSpanStart(s);
            int end = builder.getSpanEnd(s);
            if (s.getSource() != null) {
                builder.replace(start, end, s.getSource());
            } else {
                builder.delete(start, end);
            }
        }
        return builder.toString().replace("\uFFFC", "");
    }

    public synchronized void setBody(Spanned span) {
        final String source = span == null ? null : toPlainText(span);
        applySource(source);
    }

    /**
     * Stores the outgoing body and the XEP-0394 {@code <markup/>} describing its styling.
     *
     * <p>The styling directives ({@code _}, {@code *}, {@code ~}, {@code `} and the {@code ```} fences)
     * are <em>stripped from the body</em> — the recipient should read clean text — and the ranges they
     * covered are written into the markup, so a client that renders markup still shows the emphasis.
     * Quotation markers ({@code >}) are kept: they are meaningful context, not decoration.
     */
    private synchronized void applySource(@Nullable final String source) {
        if (source == null) {
            setBodyPreserveXHTML(null);
            setMarkup(null);
            return;
        }
        final List<Object> parsed = MessageStyling.parse(source);

        // every character a styling directive occupies is dropped from the body
        final boolean[] dropped = new boolean[source.length()];
        for (final Object item : parsed) {
            if (item instanceof MessageStyling.Span) {
                final MessageStyling.Span span = (MessageStyling.Span) item;
                // drop the whole marker run on both sides (a run may be several characters)
                for (int i = span.start; i < span.contentStart; i++) {
                    drop(dropped, i);
                }
                for (int i = span.contentEnd; i < span.end; i++) {
                    drop(dropped, i);
                }
            } else if (item instanceof MessageStyling.Block) {
                final MessageStyling.Block block = (MessageStyling.Block) item;
                if (block.preformatted) {
                    // both ``` fence lines go, newlines included, so no blank lines are left behind
                    for (int i = block.start; i < block.contentStart; i++) {
                        drop(dropped, i);
                    }
                    for (int i = block.contentEnd; i < block.end; i++) {
                        drop(dropped, i);
                    }
                }
            }
        }

        // build the clean body and a source -> clean index map for the markup offsets
        final int[] map = new int[source.length() + 1];
        final StringBuilder clean = new StringBuilder(source.length());
        for (int i = 0; i < source.length(); i++) {
            map[i] = clean.length();
            if (!dropped[i]) {
                clean.append(source.charAt(i));
            }
        }
        map[source.length()] = clean.length();
        setBodyPreserveXHTML(clean.toString());

        final List<MessageMarkup.Mark> marks = new ArrayList<>();
        for (final Object item : parsed) {
            if (item instanceof MessageStyling.Span) {
                final MessageStyling.Span span = (MessageStyling.Span) item;
                final MessageMarkup.Type type = markupType(span.style);
                if (type != null) {
                    addMark(marks, type, map, span.contentStart, span.contentEnd, null);
                }
            } else if (item instanceof MessageStyling.Block) {
                final MessageStyling.Block block = (MessageStyling.Block) item;
                if (block.preformatted) {
                    addMark(marks, MessageMarkup.Type.CODE_BLOCK, map,
                            block.contentStart, block.contentEnd, block.language);
                } else {
                    addMark(marks, MessageMarkup.Type.QUOTE, map, block.start, block.end, null);
                }
            }
        }
        setMarkup(marks);
    }

    private static void drop(@NonNull final boolean[] dropped, final int index) {
        if (index >= 0 && index < dropped.length) {
            dropped[index] = true;
        }
    }

    private static void addMark(
            @NonNull final List<MessageMarkup.Mark> marks,
            @NonNull final MessageMarkup.Type type,
            @NonNull final int[] map,
            final int start,
            final int end,
            @Nullable final String argument) {
        final int from = map[Math.max(0, Math.min(start, map.length - 1))];
        final int to = map[Math.max(0, Math.min(end, map.length - 1))];
        if (to > from) {
            marks.add(new MessageMarkup.Mark(type, from, to, argument));
        }
    }

    @Nullable
    private static MessageMarkup.Type markupType(@NonNull final MessageStyling.Style style) {
        switch (style) {
            case EMPHASIS:
                return MessageMarkup.Type.EMPHASIS;
            case STRIKE:
                return MessageMarkup.Type.DELETED;
            case MONO:
                return MessageMarkup.Type.CODE;
            default:
                return null;
        }
    }

    /** Replaces the {@code <markup/>} payload; a null or empty list clears it. */
    private synchronized void setMarkup(@Nullable final List<MessageMarkup.Mark> marks) {
        final Element old = getMarkup();
        if (old != null) {
            this.payloads.remove(old);
        }
        if (marks == null || marks.isEmpty()) {
            return;
        }
        addPayload(MessageMarkup.build(marks));
    }


    public List<Element> getFallbacks(String... includeFor) {
        List<Element> fallbacks = new ArrayList<>();

        if (this.payloads == null) return fallbacks;

        for (Element el : this.payloads) {
            if (el.getName().equals("fallback") && el.getNamespace().equals("urn:xmpp:fallback:0")) {
                final String fallbackFor = el.getAttribute("for");
                if (fallbackFor == null) continue;
                for (String includeOne : includeFor) {
                    if (fallbackFor.equals(includeOne)) {
                        fallbacks.add(el);
                        break;
                    }
                }
            }
        }

        return fallbacks;
    }

    public synchronized void setBody(String body) {
        setBodyPreserveXHTML(body);
        this.payloads.remove(getHtml(true));
    }

    public synchronized void appendBody(Spanned append) {
        final String existing = this.body;
        final String combined = (existing == null ? "" : existing) + append.toString();
        applySource(combined);
    }

    public String getQuoteableBody() {
        if (this.body == null) return null;

        StringBuilder body = bodyMinusFallbacks("http://jabber.org/protocol/address").first;
        return body.toString();
    }

    public String getRawBody() {
        return this.body;
    }

    public Element getReply() {
        if (this.payloads == null) return null;

        for (Element el : this.payloads) {
            if (el.getName().equals("reply") && el.getNamespace().equals("urn:xmpp:reply:0")) {
                return el;
            }
        }

        return null;
    }

    public boolean isAttention() {
        if (this.payloads == null) return false;

        for (Element el : this.payloads) {
            if (el.getName().equals("attention") && el.getNamespace().equals("urn:xmpp:attention:0")) {
                return true;
            }
        }

        return false;
    }

    public boolean isMention(XmppConnectionService service) {
        if (isRead() || getStatus() != STATUS_RECEIVED || getType() == TYPE_STATUS) {
            return false;
        }
        if (isMention != null) {
            return isMention;
        }
        if (conversation.getMode() == Conversational.MODE_SINGLE) {
            this.isMention = true;
            return true;
        }
        if (conversation instanceof Conversation) {
            final Conversation conversation = (Conversation) this.conversation;
            final boolean muted = service != null && service.isMucUserMuted(new MucOptions.User(null, conversation.getJid(), getOccupantId(), null, null));
            if (muted) {
                this.isMention = false;
                return false;
            }
            if (isAttention()) {
                this.isMention = true;
                return true;
            }
            if (isPrivateMessage()) {
                this.isMention = true;
                return true;
            }
            final String nick = conversation.getMucOptions().getActualNick();
            final String name = conversation.getMucOptions().getActualName();
            if (getBody() == null) {
                this.isMention = false;
                return false;
            }
            if (nick != null && NotificationService.generateNickHighlightPattern(nick).matcher(getBody()).find()) {
                this.isMention = true;
                return true;
            }
            if (name != null && NotificationService.generateNickHighlightPattern(name).matcher(getBody()).find()) {
                this.isMention = true;
                return true;
            }
        }
        this.isMention = false;
        return false;
    }

    public String getConversationUuid() {
        return conversationUuid;
    }

    public Conversational getConversation() {
        return this.conversation;
    }

    public Jid getCounterpart() {
        return counterpart;
    }

    public void setCounterpart(final Jid counterpart) {
        this.counterpart = counterpart;
    }

    public Contact getContact() {
        final Account account = this.conversation.getAccount();
        if (account == null) {
            return null;
        }
        if (this.conversation.getMode() == Conversation.MODE_SINGLE) {
            if (this.trueCounterpart != null) {
                return account.getRoster()
                        .getContact(this.trueCounterpart);
            }

            return this.conversation.getContact();
        } else {
            if (this.trueCounterpart == null) {
                return null;
            } else {
                return account.getRoster()
                        .getContactFromContactList(this.trueCounterpart);
            }
        }
    }

    private Pair<StringBuilder, Boolean> bodyMinusFallbacks(String... fallbackNames) {
        StringBuilder body = new StringBuilder(this.body == null ? "" : this.body);

        List<Element> fallbacks = getFallbacks(fallbackNames);
        List<Pair<Integer, Integer>> spans = new ArrayList<>();
        for (Element fallback : fallbacks) {
            for (Element span : fallback.getChildren()) {
                if (!span.getName().equals("body") && !span.getNamespace().equals("urn:xmpp:fallback:0")) continue;
                if (span.getAttribute("start") == null || span.getAttribute("end") == null) return new Pair<>(new StringBuilder(""), true);
                spans.add(new Pair(parseInt(span.getAttribute("start")), parseInt(span.getAttribute("end"))));
            }
        }
        // Do them in reverse order so that span deletions don't affect the indexes of other spans
        spans.sort((x, y) -> y.first.compareTo(x.first));
        try {
            for (Pair<Integer, Integer> span : spans) {
                body.delete(body.offsetByCodePoints(0, span.first.intValue()), body.offsetByCodePoints(0, span.second.intValue()));
            }
        } catch (final IndexOutOfBoundsException e) { spans.clear(); }

        return new Pair<>(body, !spans.isEmpty());
    }

    public String getBody() {
        return getBody(false);
    }

    public String getBody(final boolean removeQuoteFallbacks) {
        if (body == null) return "";

        List<String> fallbacksToRemove = new ArrayList<>();
        fallbacksToRemove.add("http://jabber.org/protocol/address");
        if (getOob() != null || isGeoUri()) fallbacksToRemove.add(Namespace.OOB);
        if (isFileOrImage()) fallbacksToRemove.add("urn:xmpp:sims:1");
        if (removeQuoteFallbacks) fallbacksToRemove.add("urn:xmpp:reply:0");
        Pair<StringBuilder, Boolean> result = bodyMinusFallbacks(fallbacksToRemove.toArray(new String[0]));
        StringBuilder body = result.first;

        final String aesgcm = MessageUtils.aesgcmDownloadable(body.toString());
        if (!result.second && aesgcm != null) {
            return body.toString().replace(aesgcm, "");
        } else if (!result.second && getOob() != null) {
            return body.toString().replace(getOob().toString(), "");
        } else if (!result.second && isGeoUri()) {
            return "";
        } else {
            return body.toString();
        }
    }

    public synchronized void setHtml(Element html) {
        final Element oldHtml = getHtml(true);
        if (oldHtml != null) this.payloads.remove(oldHtml);
        if (html != null) addPayload(html);
    }

    private synchronized void setBodyPreserveXHTML(String body) {
        this.body = body == null ? null : body.replace("\uFFFC", "");
        this.isGeoUri = null;
        this.isXmppUri = null;
        this.isWebUri = null;
        this.isEmojisOnly = null;
        this.treatAsDownloadable = null;
    }

    public synchronized void appendBody(String append) {
        this.body += append.replace("\uFFFC", "");
        this.isGeoUri = null;
        this.isEmojisOnly = null;
        this.treatAsDownloadable = null;
    }

    public String getSubject() {
        return subject;
    }

    public synchronized void setSubject(String subject) {
        this.subject = subject;
    }

    public void setThread(Element thread) {
        payloads.removeIf(el -> el.getName().equals("thread") && el.getNamespace().equals("jabber:client"));
        addPayload(thread);
    }

    public void setOccupantId(final String id) {
        occupantId = id;
    }

    public String getOccupantId() {
        return occupantId;
    }

    public void setMucUser(MucOptions.User user) {
        this.user = new WeakReference<>(user);
        if (user != null && user.getOccupantId() != null) setOccupantId(user.getOccupantId());
    }

    public boolean sameMucUser(Message otherMessage) {
        final MucOptions.User thisUser = this.user == null ? null : this.user.get();
        final MucOptions.User otherUser = otherMessage.user == null ? null : otherMessage.user.get();
        return thisUser != null && thisUser == otherUser;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public boolean setErrorMessage(String message) {
        boolean changed = (message != null && !message.equals(errorMessage))
                || (message == null && errorMessage != null);
        this.errorMessage = message;
        return changed;
    }

    public long getTimeReceived() {
        return timeReceived;
    }

    public long getTimeSent() {
        return timeSent;
    }

    public int getEncryption() {
        return encryption;
    }

    public void setEncryption(int encryption) {
        this.encryption = encryption;
    }

    public int getStatus() {
        return status;
    }

    public void setStatus(int status) {
        this.status = status;
    }

    public String getRelativeFilePath() {
        return this.relativeFilePath;
    }

    public void setRelativeFilePath(String path) {
        this.relativeFilePath = path;
    }

    public String getRemoteMsgId() {
        return this.remoteMsgId;
    }

    public void setRemoteMsgId(String id) {
        this.remoteMsgId = id;
    }

    public String getServerMsgId() {
        return this.serverMsgId;
    }

    public void setServerMsgId(String id) {
        this.serverMsgId = id;
    }

    public boolean isRead() {
        return this.read;
    }

    public boolean isMessageDeleted() {
        return this.deleted;
    }

    public void setMessageDeleted(boolean deleted) {
        this.deleted = deleted;
    }

    public boolean isFileDeleted() {
        return this.file_deleted;
    }

    public void setFileDeleted(boolean file_deleted) {
        this.file_deleted = file_deleted;
    }
    public Element getModerated() {
        if (this.payloads == null) return null;

        for (Element el : this.payloads) {
            if (el.getName().equals("moderated") && el.getNamespace().equals("urn:xmpp:message-moderate:0")) {
                return el;
            }
        }

        return null;
    }

    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
    }
    public void markRead() {
        this.read = true;
    }

    public void markUnread() {
        this.read = false;
    }

    public void setTime(long time) {
        this.timeSent = time;
    }

    public void setTimeReceived(long time) {
        this.timeReceived = time;
    }

    public String getEncryptedBody() {
        return this.encryptedBody;
    }

    public void setEncryptedBody(String body) {
        this.encryptedBody = body;
    }

    public int getType() {
        return this.type;
    }

    public void setType(int type) {
        this.type = type;
    }

    public boolean isCarbon() {
        return carbon;
    }

    public void setCarbon(boolean carbon) {
        this.carbon = carbon;
    }

    public void putEdited(String edited, String serverMsgId, String body, long timeSent) {
        putEdited(edited, edited, serverMsgId, body, timeSent);
    }

    /**
     * @param edited       local UUID of the row being corrected (used as the DB lookup key)
     * @param correctionId id peers know the message by (XEP-0359 origin-id / stanza-id), sent
     *                     in the XEP-0308 {@code <replace/>} element
     */
    public void putEdited(String edited, String correctionId, String serverMsgId, String body, long timeSent) {
        final Edit edit = new Edit(edited, correctionId, serverMsgId, body, timeSent);
        if (this.edits.size() < 128 && !this.edits.contains(edit)) {
            this.edits.add(edit);
        }
    }

    boolean remoteMsgIdMatchInEdit(String id) {
        for (Edit edit : this.edits) {
            if (id.equals(edit.getEditedId()) || id.equals(edit.getCorrectionId())) {
                return true;
            }
        }
        return false;
    }

    public String getBodyLanguage() {
        return this.bodyLanguage;
    }

    public void setBodyLanguage(String language) {
        this.bodyLanguage = language;
    }

    public boolean edited() {
        return this.edits.size() > 0;
    }

    public void setTrueCounterpart(Jid trueCounterpart) {
        this.trueCounterpart = trueCounterpart;
    }

    public Jid getTrueCounterpart() {
        return this.trueCounterpart;
    }

    public Transferable getTransferable() {
        return this.transferable;
    }

    public String getRetractId() {
        return this.retractId;
    }

    public void setRetractId(String id) {
        this.retractId = id;
    }

    /** Wall-clock time of the XEP-0424 retraction that removed this message (0 = not retracted). */
    public long getRetractedAt() {
        return this.retractedAt;
    }

    public void setRetractedAt(final long time) {
        this.retractedAt = time;
    }

    /**
     * True when this message was withdrawn by a peer (XEP-0424) rather than deleted locally. Such a
     * row is deliberately **not** flagged {@link #isMessageDeleted()} — that flag means "delete this
     * row from the DB" and the query in {@code DatabaseBackend.getMessages} filters those rows out,
     * so the retraction placeholder would disappear after a reload. The placeholder body (and the
     * {@link #getRetractedAt()} time) is what marks the retraction instead.
     */
    public boolean isRetracted() {
        return this.retractId != null || hasRetractedBody();
    }

    /** True when the stored body is the retraction placeholder. */
    public boolean hasRetractedBody() {
        return this.body != null && this.body.trim().equals(RETRACTED_MESSAGE_BODY);
    }

    public synchronized void setTransferable(Transferable transferable) {
        this.transferable = transferable;
    }

    public boolean addReadByMarker(ReadByMarker readByMarker) {
        if (readByMarker.getRealJid() != null) {
            if (readByMarker.getRealJid().asBareJid().equals(trueCounterpart)) {
                Log.d(Config.LOGTAG, "trying to add read marker by " + readByMarker.getRealJid() + " to " + body);
                return false;
            }
        } else if (readByMarker.getFullJid() != null) {
            if (readByMarker.getFullJid().equals(counterpart)) {
                Log.d(Config.LOGTAG, "trying to add read marker by " + readByMarker.getFullJid() + " to " + body);
                return false;
            }
        }
        if (this.readByMarkers.add(readByMarker)) {
            if (readByMarker.getRealJid() != null && readByMarker.getFullJid() != null) {
                Iterator<ReadByMarker> iterator = this.readByMarkers.iterator();
                while (iterator.hasNext()) {
                    ReadByMarker marker = iterator.next();
                    if (marker.getRealJid() == null && readByMarker.getFullJid().equals(marker.getFullJid())) {
                        iterator.remove();
                    }
                }
            }
            return true;
        } else {
            return false;
        }
    }

    public Set<ReadByMarker> getReadByMarkers() {
        return ImmutableSet.copyOf(this.readByMarkers);
    }

    public void setInReplyTo(final Message m) {
        mInReplyTo = m;
    }

    public Message getInReplyTo() {
        return mInReplyTo;
    }

    boolean similar(Message message) {
        // Stable IDs are authoritative, including for PM rows whose body is empty (file/reaction
        // carriers) or whose MUC copy arrived with a rewritten stanza id.
        if (isPrivateMessage() && message.isPrivateMessage()) {
            final String otherServerMsgId = message.getServerMsgId();
            if (otherServerMsgId != null && otherServerMsgId.equals(this.serverMsgId)) {
                return true;
            }
            final String otherRemoteMsgId = message.getRemoteMsgId();
            if (otherRemoteMsgId != null
                    && (otherRemoteMsgId.equals(this.remoteMsgId) || otherRemoteMsgId.equals(this.uuid))) {
                return true;
            }
        }
        if (!isPrivateMessage() && this.serverMsgId != null && message.getServerMsgId() != null) {
            return this.serverMsgId.equals(message.getServerMsgId()) || Edit.wasPreviouslyEditedServerMsgId(edits, message.getServerMsgId());
        } else if (Edit.wasPreviouslyEditedServerMsgId(edits, message.getServerMsgId())) {
            return true;
        } else if (this.body == null || this.counterpart == null) {
            return false;
        } else {
            String body, otherBody;
            if (this.hasFileOnRemoteHost() && (this.body == null || "".equals(this.body))) {
                body = getFileParams().url;
                otherBody = message.body == null ? null : message.body.trim();
            } else {
                body = this.body;
                otherBody = message.body;
            }
            // PM rows are already scoped to their own conversation UUID. A nick/resource change
            // must not stop an echoed copy from matching the locally stored outgoing message.
            final boolean matchingCounterpart = this.counterpart.equals(message.getCounterpart())
                    || (isPrivateMessage() && message.isPrivateMessage());
            if (message.getRemoteMsgId() != null) {
                final boolean hasUuid = CryptoHelper.UUID_PATTERN.matcher(message.getRemoteMsgId()).matches();
                if (hasUuid && matchingCounterpart && Edit.wasPreviouslyEditedRemoteMsgId(edits, message.getRemoteMsgId())) {
                    return true;
                }
                return (message.getRemoteMsgId().equals(this.remoteMsgId) || message.getRemoteMsgId().equals(this.uuid))
                        && matchingCounterpart
                        && (body.equals(otherBody) || (message.getEncryption() == Message.ENCRYPTION_PGP && hasUuid));
            } else {
                return this.remoteMsgId == null
                        && matchingCounterpart
                        && body.equals(otherBody)
                        && Math.abs(this.getTimeSent() - message.getTimeSent()) < Config.MESSAGE_MERGE_WINDOW * 1000;
            }
        }
    }

    public Message next() {
        if (this.conversation instanceof Conversation) {
            final Conversation conversation = (Conversation) this.conversation;
            synchronized (conversation.messages) {
                if (this.mNextMessage == null) {
                    int index = conversation.messages.indexOf(this);
                    if (index < 0 || index >= conversation.messages.size() - 1) {
                        this.mNextMessage = null;
                    } else {
                        this.mNextMessage = conversation.messages.get(index + 1);
                    }
                }
                return this.mNextMessage;
            }
        } else {
            throw new AssertionError("Calling next should be disabled for stubs");
        }
    }

    public Message prev() {
        if (this.conversation instanceof Conversation) {
            final Conversation conversation = (Conversation) this.conversation;
            synchronized (conversation.messages) {
                if (this.mPreviousMessage == null) {
                    int index = conversation.messages.indexOf(this);
                    if (index <= 0 || index > conversation.messages.size()) {
                        this.mPreviousMessage = null;
                    } else {
                        this.mPreviousMessage = conversation.messages.get(index - 1);
                    }
                }
            }
            return this.mPreviousMessage;
        } else {
            throw new AssertionError("Calling prev should be disabled for stubs");
        }
    }

    public boolean isLastCorrectableMessage() {
        Message next = next();
        while (next != null) {
            if (next.isEditable()) {
                return false;
            }
            next = next.next();
        }
        return isEditable();
    }

    public boolean isEditable() {
        return status != STATUS_RECEIVED && type != Message.TYPE_RTP_SESSION;
    }

    public boolean mergeable(final Message message) {
        return false; // Merrgine messages messes up reply, so disable for now
    }

    private static boolean isStatusMergeable(int a, int b) {
        return a == b || (
                (a == Message.STATUS_SEND_RECEIVED && b == Message.STATUS_UNSEND)
                        || (a == Message.STATUS_SEND_RECEIVED && b == Message.STATUS_SEND)
                        || (a == Message.STATUS_SEND_RECEIVED && b == Message.STATUS_WAITING)
                        || (a == Message.STATUS_SEND && b == Message.STATUS_UNSEND)
                        || (a == Message.STATUS_SEND && b == Message.STATUS_WAITING)
        );
    }

    public void setCounterparts(List<MucOptions.User> counterparts) {
        this.counterparts = counterparts;
    }

    public List<MucOptions.User> getCounterparts() {
        return this.counterparts;
    }

    @Override
    public int getAvatarBackgroundColor() {
        if (type == Message.TYPE_STATUS && getCounterparts() != null && getCounterparts().size() > 1) {
            return Color.TRANSPARENT;
        } else {
            return UIHelper.getColorForName(UIHelper.getMessageDisplayName(this));
        }
    }

    @Override
    public String getAvatarName() {
        return UIHelper.getMessageDisplayName(this);
    }

    public boolean isOOb() {
        return oob || getFileParams().url != null;
    }

    public static class MergeSeparator {
    }

    /**
     * The body as a plain, unformatted string. Messages are shown as bare text: neither XHTML-IM
     * formatting nor inline images from other clients are rendered any more.
     */
    /**
     * True when the sender asked for message styling (XEP-0393) not to be applied, by attaching an
     * empty {@code <unstyled xmlns='urn:xmpp:styling:0'/>} to the message.
     */
    public boolean isUnstyled() {
        if (this.payloads == null) {
            return false;
        }
        for (final Element el : this.payloads) {
            if ("unstyled".equals(el.getName()) && MessageStyling.NAMESPACE.equals(el.getNamespace())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders XEP-0393 message styling over the plain body: the inline directives ({@code _x_},
     * {@code *x*}, {@code ~x~}, {@code `x`}) stay in the text and are styled like the text they apply
     * to, preformatted blocks get a monospace panel and quotations a bar. The {@code /me} and
     * {@code /my} commands are expanded first, so their styling is part of the same pass. Honours the
     * sender's {@code <unstyled/>} opt-out.
     */
    private void renderStyling(@NonNull final SpannableStringBuilder body) {
        for (final Object span : body.getSpans(0, body.length(), Object.class)) {
            if ((body.getSpanFlags(span) & StylingSpan.STYLING_FLAG) != 0) {
                body.removeSpan(span);
            }
        }
        if (isUnstyled()) {
            return;
        }
        // The fence lines themselves (` ``` ` and ` ```lang `) are directives, not content: they are
        // dropped from the rendered body after the spans are placed, so a received message that still
        // carries them does not show stray backticks and a language name next to the code card.
        final java.util.List<int[]> fences = new java.util.ArrayList<>();
        for (final Object item : MessageStyling.parse(body)) {
            if (item instanceof MessageStyling.Span) {
                final MessageStyling.Span span = (MessageStyling.Span) item;
                body.setSpan(
                        StylingSpan.forDirective(span.style),
                        span.start,
                        span.end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | StylingSpan.STYLING_FLAG);
            } else if (item instanceof MessageStyling.Block) {
                final MessageStyling.Block block = (MessageStyling.Block) item;
                final int end = Math.max(block.start, block.end);
                if (block.preformatted) {
                    body.setSpan(
                            new CodeBlockSpan(block.language),
                            block.contentStart,
                            Math.max(block.contentStart, block.contentEnd),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | StylingSpan.STYLING_FLAG);
                    addFence(fences, block.start, block.contentStart);
                    addFence(fences, block.contentEnd, block.end);
                } else {
                    body.setSpan(
                            new StylingSpan.Quote(block.depth),
                            block.start,
                            end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | StylingSpan.STYLING_FLAG);
                }
            }
        }
        // Delete from the end so the earlier ranges keep their offsets.
        for (int i = fences.size() - 1; i >= 0; i--) {
            final int[] range = fences.get(i);
            body.delete(range[0], range[1]);
        }
    }

    /** Records a fence-line range; empty ranges (a missing fence) are ignored. */
    private static void addFence(
            @NonNull final java.util.List<int[]> fences, final int start, final int end) {
        if (end > start) {
            fences.add(new int[]{start, end});
        }
    }

    /** The {@code <markup/>} payload (XEP-0394), if the sender provided one. */
    @Nullable
    public Element getMarkup() {
        if (this.payloads == null) {
            return null;
        }
        for (final Element el : this.payloads) {
            if ("markup".equals(el.getName()) && Namespace.MARKUP.equals(el.getNamespace())) {
                return el;
            }
        }
        return null;
    }

    /**
     * Draws the XEP-0394 markup of this message over its plain body. Ranges arrive in Unicode code
     * points and are converted to the spannable's UTF-16 indices; anything that no longer fits the
     * body is skipped instead of being applied to the wrong characters.
     */
    private void renderMarkup(@NonNull final SpannableStringBuilder body) {
        final java.util.List<eu.siacs.conversations.xmpp.markup.MessageMarkup.Mark> marks =
                eu.siacs.conversations.xmpp.markup.MessageMarkup.parse(getMarkup());
        if (marks.isEmpty()) {
            return;
        }
        // drop a previous render (message edits redraw the same view)
        for (final Object span : body.getSpans(0, body.length(), Object.class)) {
            if ((body.getSpanFlags(span) & MarkupSpan.MARKUP_FLAG) != 0) {
                body.removeSpan(span);
            }
        }
        for (final eu.siacs.conversations.xmpp.markup.MessageMarkup.Mark mark : marks) {
            final Object span = MarkupSpan.forMark(mark);
            if (span == null) {
                continue;
            }
            final int start = codePointToCharIndex(body, mark.start);
            final int end = codePointToCharIndex(body, mark.end);
            if (start < 0 || end <= start || end > body.length()) {
                continue;
            }
            body.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | MarkupSpan.MARKUP_FLAG);
        }
    }

    /** Offset of a code point index inside a UTF-16 string, or -1 when it is past the end. */
    private static int codePointToCharIndex(@NonNull final CharSequence text, final int codePointIndex) {
        if (codePointIndex < 0) {
            return -1;
        }
        int codePoints = 0;
        for (int i = 0; i < text.length(); i++) {
            if (codePoints == codePointIndex) {
                return i;
            }
            codePoints++;
            if (Character.isHighSurrogate(text.charAt(i))
                    && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                i++;
            }
        }
        return codePoints == codePointIndex ? text.length() : -1;
    }

    public SpannableStringBuilder getSpannableBody(GetThumbnailForCid thumbnailer, Drawable fallbackImg) {
        if (hasRetractedBody() || hasDeletedBody()) {
            // A retracted/deleted row only carries an internal marker body; never render it as text.
            // The adapters substitute the localized placeholder (with the retraction time) instead.
            return new SpannableStringBuilder("");
        }
        final String plain = MessageUtils.filterLtrRtl(getBody(getInReplyTo() != null)).trim();
        final SpannableStringBuilder spannableBody = new SpannableStringBuilder(plain);
        spannableBody.setSpan(PLAIN_TEXT_SPAN, 0, spannableBody.length(), 0);
        renderMarkup(spannableBody);
        renderStyling(spannableBody);

        if (getInReplyTo() != null && getModerated() == null) {
            final Message inReplyTo = getInReplyTo();
            final SpannableStringBuilder quote =
                    new SpannableStringBuilder(inReplyTo.getSpannableBody(null, null));
            String name = UIHelper.getMessageDisplayName(inReplyTo);
            if (name == null || name.isEmpty()) {
                final Contact c = inReplyTo.getContact();
                if (c != null) {
                    name = c.getDisplayName();
                } else if (inReplyTo.getCounterpart() != null) {
                    name = inReplyTo.getCounterpart().getResource();
                }
            }
            boolean showDate = true;
            if (conversation != null && conversation.getAccount() != null
                    && conversation.getAccount().getXmppConnection() != null
                    && conversation.getAccount().getXmppConnection().getXmppConnectionService() != null) {
                showDate = conversation.getAccount().getXmppConnection().getXmppConnectionService()
                        .getBooleanPreference("show_date_in_quotes", eu.siacs.conversations.R.bool.show_date_in_quotes);
            }
            final String timestamp = showDate ? MessageUtils.quoteTimestamp(inReplyTo) : "";
            String header = name == null ? "" : name.trim();
            if (header.isEmpty()) {
                header = timestamp;
            } else if (!timestamp.isEmpty()) {
                header = header + " \u00B7 " + timestamp;
            }
            if (!header.isEmpty()) {
                quote.insert(0, "\n");
                quote.insert(0, header);
            }
            quote.setSpan(new eu.siacs.conversations.ui.text.QuoteSpan(0xFF888888,
                    android.content.res.Resources.getSystem().getDisplayMetrics(), 1), 0, quote.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            spannableBody.insert(0, "\n");
            spannableBody.insert(0, quote);
        }
        return spannableBody;
    }

    public Element getHtml() {
        return getHtml(false);
    }

    public Element getHtml(boolean root) {
        if (this.payloads == null) return null;

        for (Element el : this.payloads) {
            if (el.getName().equals("html") && el.getNamespace().equals("http://jabber.org/protocol/xhtml-im")) {
                return null;
            }
        }

        return null;
    }

    public SpannableStringBuilder getMergedBody() {
        return getMergedBody(null, null);
    }

    public SpannableStringBuilder getMergedBody(GetThumbnailForCid thumbnailer, Drawable fallbackImg) {
        SpannableStringBuilder body = getSpannableBody(thumbnailer, fallbackImg);
        Message current = this;
        while (current.mergeable(current.next())) {
            current = current.next();
            if (current == null) {
                break;
            }
            body.append("\n\n");
            body.setSpan(new MergeSeparator(), body.length() - 2, body.length(),
                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
            body.append(current.getSpannableBody(thumbnailer, fallbackImg));
        }
        return body;
    }

    /**
     * The index of the {@code /me} action command, or -1 when the message is not an action.
     *
     * <p>The command must be the first non-whitespace token of its line: {@code "/me waves"} and
     * {@code "  /me waves"} are actions, but so is a {@code /me} that follows a quoted block
     * ({@code "> hi\n/me waves"}). Only whitespace may precede it, and it must be followed by
     * whitespace or the end of the message — otherwise a substring like the {@code /me} inside
     * {@code "https://mega.nz/…"} would be mistaken for the command (which turned the link into
     * "https://* nickga.nz/…").
     */
    public int getMeCommandIndex() {
        if (this.body == null) {
            return -1;
        }
        final String body = this.body;
        int from = 0;
        while (true) {
            final int index = body.indexOf(ME_COMMAND, from);
            if (index < 0) {
                return -1;
            }
            // The command must start the line (only whitespace before it) …
            final int lineStart = body.lastIndexOf('\n', index - 1) + 1;
            boolean commandLine = true;
            for (int i = lineStart; i < index; i++) {
                if (!Character.isWhitespace(body.charAt(i))) {
                    commandLine = false;
                    break;
                }
            }
            // … and must be a standalone token: "/me " or "/me" at the end of the line, never a
            // substring such as the "/me" in "https://mega.nz".
            final int after = index + ME_COMMAND.length();
            final boolean endOfLineOrWhitespace = after >= body.length()
                    || Character.isWhitespace(body.charAt(after));
            if (commandLine && endOfLineOrWhitespace) {
                return index;
            }
            from = index + ME_COMMAND.length();
        }
    }

    public boolean hasMeCommand() {
        return this.body != null && getMeCommandIndex() >= 0;
    }

    public boolean hasDeletedBody() {
        return this.body.trim().equals(DELETED_MESSAGE_BODY) || this.body.trim().equals(DELETED_MESSAGE_BODY_OLD);
    }

    public int getMergedStatus() {
        int status = this.status;
        Message current = this;
        while (current.mergeable(current.next())) {
            current = current.next();
            if (current == null) {
                break;
            }
            status = current.status;
        }
        return status;
    }

    public long getMergedTimeSent() {
        long time = this.timeSent;
        Message current = this;
        while (current.mergeable(current.next())) {
            current = current.next();
            if (current == null) {
                break;
            }
            time = current.timeSent;
        }
        return time;
    }

    public boolean wasMergedIntoPrevious(XmppConnectionService xmppConnectionService) {
        Message prev = this.prev();
        if (prev != null && getModerated() != null && prev.getModerated() != null) return true;
        if (getOccupantId() != null && xmppConnectionService != null) {
            final boolean muted = getStatus() == Message.STATUS_RECEIVED && conversation.getMode() == Conversation.MODE_MULTI && xmppConnectionService.isMucUserMuted(new MucOptions.User(null, conversation.getJid(), getOccupantId(), null, null));
            if (prev != null && muted && getOccupantId().equals(prev.getOccupantId())) return true;
        }
        return prev != null && prev.mergeable(this);
    }

    public boolean trusted() {
        Contact contact = this.getContact();
        return status > STATUS_RECEIVED || (contact != null && (contact.showInContactList() || contact.isSelf()));
    }

    public boolean fixCounterpart() {
        final Contact contact = this.getContact();
        if (contact == null) {
            // conversation not yet attached to its account (DB restore window)
            return false;
        }
        final Presences presences = contact.getPresences();
        if (counterpart != null && presences.has(Strings.nullToEmpty(counterpart.getResource()))) {
            return true;
        } else if (presences.size() >= 1) {
            counterpart = PresenceSelector.getNextCounterpart(contact,presences.toResourceArray()[0]);
            return true;
        } else {
            counterpart = null;
            return false;
        }
    }

    public void setUuid(String uuid) {
        this.uuid = uuid;
    }

    public String getEditedId() {
        if (edits.size() > 0) {
            return edits.get(edits.size() - 1).getEditedId();
        } else {
            throw new IllegalStateException("Attempting to store unedited message");
        }
    }

    public List<Edit> getEditedList() {
        return edits;
    }

    public String getEditedIdWireFormat() {
        if (edits.size() > 0) {
            // XEP-0308: always address the original message. The correction id is the id peers
            // know (origin-id / stanza-id); older local records fall back to the old UUID.
            final Edit edit = edits.get(Config.USE_LMC_VERSION_1_1 ? 0 : edits.size() - 1);
            final String correctionId = edit.getCorrectionId();
            // Repair records where an edit of a message reflected from another client of our own
            // account was addressed by the local DB UUID instead of the sender's origin-id. Psi
            // matches <replace id/> against the outer (origin) id and would show such an edit as
            // a new message. trueCounterpart marks those received own-account messages; our own
            // outgoing messages have no remoteMsgId and keep their local UUID as origin-id.
            if (correctionId.equals(edit.getEditedId()) && getTrueCounterpart() != null
                    && remoteMsgId != null && !remoteMsgId.equals(correctionId)) {
                return remoteMsgId;
            }
            return correctionId;
        } else {
            throw new IllegalStateException("Attempting to store unedited message");
        }
    }

    public List<URI> getLinks() {
        SpannableStringBuilder text = new SpannableStringBuilder(
                getBody().replaceAll("^>.*", "") // Remove quotes
        );
        return MyLinkify.extractLinks(text).stream().map((url) -> {
            try {
                return new URI(url);
            } catch (final URISyntaxException e) {
                return null;
            }
        }).filter(x -> x != null).collect(Collectors.toList());
    }

    public URI getOob() {
        final String url = getFileParams().url;
        try {
            return url == null ? null : new URI(url);
        } catch (final URISyntaxException e) {
            return null;
        }
    }

    public void clearPayloads() {
        this.payloads.clear();
    }

    public void addPayload(Element el) {
        if (el == null) return;

        this.payloads.add(el);
    }

    public List<Element> getCommands() {
        if (this.payloads == null) return null;

        for (Element el : this.payloads) {
            if (el.getName().equals("query") && el.getNamespace().equals("http://jabber.org/protocol/disco#items") && el.getAttribute("node").equals("http://jabber.org/protocol/commands")) {
                return el.getChildren();
            }
        }

        return null;
    }



    public List<Element> getPayloads() {
        return new ArrayList<>(this.payloads);
    }

    /**
     * XEP-0439 quick responses shipped with this message. They live in the regular payload list so
     * they survive the database round-trip like every other stanza child.
     */
    public List<Element> getQuickResponses() {
        return getQuickResponseElements("response");
    }

    /** XEP-0439 actions shipped with this message (available on older messages too, per §6). */
    public List<Element> getQuickActions() {
        return getQuickResponseElements("action");
    }

    private List<Element> getQuickResponseElements(final String name) {
        final List<Element> result = new ArrayList<>();
        if (this.payloads == null) return result;
        for (final Element el : this.payloads) {
            if (name.equals(el.getName()) && Namespace.QUICK_RESPONSE.equals(el.getNamespace())) {
                result.add(el);
            }
        }
        return result;
    }

    public String getMimeType() {
        String extension;
        if (relativeFilePath != null) {
            extension = MimeUtils.extractRelevantExtension(relativeFilePath);
        } else {
            final String url = URL.tryParse(getOob() == null ? body.split("\n")[0] : getOob().toString());
            if (url == null) {
                // No relative path and no usable URL: fall back to the SIMS media-type so a received
                // <media-sharing> message is still recognised as the right kind of media.
                return getFileParams().getMediaType();
            }
            extension = MimeUtils.extractRelevantExtension(url);
        }
        final String mime = MimeUtils.guessMimeTypeFromExtension(extension);
        if (mime == null) {
            return getFileParams().getMediaType();
        }
        return mime;
    }

    public synchronized boolean treatAsDownloadable() {
        if (treatAsDownloadable == null) {
            treatAsDownloadable = MessageUtils.treatAsDownloadable(this.body, isOOb());
        }
        return treatAsDownloadable;
    }

    public synchronized boolean hasCustomEmoji() {
        if (getHtml() != null) {
            SpannableStringBuilder spannable = getSpannableBody(null, null);
            ImageSpan[] imageSpans = spannable.getSpans(0, spannable.length(), ImageSpan.class);
            return imageSpans.length > 0;
        }

        return false;
    }

    public synchronized boolean bodyIsOnlyEmojis() {
        if (isEmojisOnly == null) {
            isEmojisOnly = Emoticons.isOnlyEmoji(getBody().replaceAll("\\s", ""));
            if (isEmojisOnly) return true;

            if (getHtml() != null) {
                SpannableStringBuilder spannable = getSpannableBody(null, null);
                ImageSpan[] imageSpans = spannable.getSpans(0, spannable.length(), ImageSpan.class);
                for (ImageSpan span : imageSpans) {
                    final int start = spannable.getSpanStart(span);
                    final int end = spannable.getSpanEnd(span);
                    spannable.delete(start, end);
                }
                final String after = spannable.toString().replaceAll("\\s", "");
                isEmojisOnly = after.length() == 0 || Emoticons.isOnlyEmoji(after);
            }
        }
        return isEmojisOnly;
    }

    public synchronized boolean isXmppUri() {
        if (isXmppUri == null) {
            isXmppUri = XmppUri.XMPP_URI.matcher(body).matches();
        }
        return isXmppUri;
    }

    public synchronized boolean isGeoUri() {
        if (isGeoUri == null) {
            isGeoUri = GeoHelper.GEO_URI.matcher(body).matches();
        }
        return isGeoUri;
    }

    public synchronized boolean isWebUri() {
        if (isWebUri == null) {
            isWebUri = Patterns.WEB_URL.matcher(body).matches();
        }
        return isWebUri;
    }

    public synchronized String getWebUri() {
        final Pattern urlPattern = Pattern.compile(
                "(?:(?:https?):\\/\\/|www\\.)(?:\\([-A-Z0-9+&@#\\/%=~_|$?!:,.]*\\)|[-A-Z0-9+&@#\\/%=~_|$?!:,.])*(?:\\([-A-Z0-9+&@#\\/%=~_|$?!:,.]*\\)|[A-Z0-9+&@#\\/%=~_|$])",
                Pattern.CASE_INSENSITIVE | Pattern.MULTILINE | Pattern.DOTALL);
        Matcher m = urlPattern.matcher(body);
        while (m.find()) {
            if (WebUri == null) {
                WebUri = m.group(0);
                Log.d(Config.LOGTAG, "Weburi Message: " + WebUri);
                return WebUri;
            }
        }
        return WebUri;
    }

    protected List<Element> getSims() {
        return payloads.stream().filter(el ->
                el.getName().equals("reference") && el.getNamespace().equals("urn:xmpp:reference:0") &&
                        el.findChild("media-sharing", "urn:xmpp:sims:1") != null
        ).collect(Collectors.toList());
    }

    /**
     * Messages saved before SIMS media-type handling was added are still plain text in the
     * database. Promote them to file/image rows when loaded so the attachment UI is available
     * without a database migration or version bump.
     */
    private void applySimsTypeFromPayloads() {
        if (type != TYPE_TEXT && type != TYPE_PRIVATE) return;
        if (getSims().isEmpty()) return;
        final FileParams params = getFileParams();
        final String mediaType = params == null ? null : params.getMediaType();
        if (Strings.isNullOrEmpty(mediaType)) return;
        final boolean image = mediaType.startsWith("image/");
        final boolean file = mediaType.startsWith("audio/")
                || mediaType.startsWith("video/")
                || mediaType.startsWith("application/");
        if (image) {
            type = isPrivateMessage() ? TYPE_PRIVATE_FILE : TYPE_IMAGE;
        } else if (file) {
            type = isPrivateMessage() ? TYPE_PRIVATE_FILE : TYPE_FILE;
        }
    }

    public synchronized void resetFileParams() {
        this.oob = false;
        this.fileParams = null;
        this.transferable = null;
        this.payloads.removeAll(getSims());
        clearFallbacks(Namespace.OOB);
        setType(isPrivateMessage() ? TYPE_PRIVATE : TYPE_TEXT);
    }

    public synchronized void setFileParams(FileParams fileParams) {
        if (fileParams != null && this.fileParams != null && this.fileParams.sims != null && fileParams.sims == null) {
            fileParams.sims = this.fileParams.sims;
        }
        this.fileParams = fileParams;
        if (fileParams != null && getSims().isEmpty()) {
            addPayload(fileParams.toSims());
        }
    }

    public synchronized FileParams getFileParams() {
        if (fileParams == null) {
            List<Element> sims = getSims();
            fileParams = sims.isEmpty() ? new FileParams(oob ? this.body : "") : new FileParams(sims.get(0));
            if (this.transferable != null) {
                fileParams.size = this.transferable.getFileSize();
            }
        }

        return fileParams;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String parseString(String value) {
        try {
            return value;
        } catch (Exception e) {
            return "";
        }
    }

    public void untie() {
        this.mNextMessage = null;
        this.mPreviousMessage = null;
    }

    public boolean isPrivateMessage() {
        return type == TYPE_PRIVATE || type == TYPE_PRIVATE_FILE;
    }

    public boolean isFileOrImage() {
        return type == TYPE_FILE || type == TYPE_IMAGE || type == TYPE_PRIVATE_FILE;
    }


    public boolean isTypeText() {
        return type == TYPE_TEXT || type == TYPE_PRIVATE;
    }

    public boolean hasFileOnRemoteHost() {
        return isFileOrImage() && getFileParams().url != null;
    }

    public boolean needsUploading() {
        return isFileOrImage() && getFileParams().url == null;
    }

    public boolean fileIsTransferring() {
        return transferable.getStatus() == Transferable.STATUS_DOWNLOADING || transferable.getStatus() == Transferable.STATUS_UPLOADING || transferable.getStatus() == Transferable.STATUS_WAITING;
    }

    public static class FileParams {
        public String url;
        public Long size = null;
        public int width = 0;
        public int height = 0;
        public int runtime = 0;
        public String subject = "";
        public Element sims = null;

        public FileParams() { }

        public FileParams(Element el) {
            if (el.getName().equals("x") && el.getNamespace().equals(Namespace.OOB)) {
                this.url = el.findChildContent("url", Namespace.OOB);
            }
            if (el.getName().equals("reference") && el.getNamespace().equals("urn:xmpp:reference:0")) {
                sims = el;
                final String refUri = el.getAttribute("uri");
                if (isUsableSource(refUri)) url = refUri;
                final Element mediaSharing = el.findChild("media-sharing", "urn:xmpp:sims:1");
                if (mediaSharing != null) {
                    Element file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:5");
                    if (file == null) file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:4");
                    if (file == null) file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:3");
                    if (file != null) {
                        try {
                            String sizeS = file.findChildContent("size", file.getNamespace());
                            if (sizeS != null) size = new Long(sizeS);
                            String widthS = file.findChildContent("width", "https://schema.org/");
                            if (widthS != null) width = parseInt(widthS);
                            String heightS = file.findChildContent("height", "https://schema.org/");
                            if (heightS != null) height = parseInt(heightS);
                            String durationS = file.findChildContent("duration", "https://schema.org/");
                            if (durationS != null) runtime = (int)(Duration.parse(durationS).toMillis() / 1000L);
                        } catch (final NumberFormatException e) {
                            Log.w(Config.LOGTAG, "Trouble parsing as number: " + e);
                        }
                    }

                    // XEP-0385 allows several sources (HTTP upload, a Jingle session URI, a
                    // Bits-of-Binary cid, …). Pick the most useful one for an in-app download:
                    // prefer an HTTP(S) URL, then a cid: (BobTransfer), then anything else.
                    final Element sources = mediaSharing.findChild("sources", "urn:xmpp:sims:1");
                    if (sources != null) {
                        String best = null;
                        int bestRank = -1;
                        for (final Element ref : sources.getChildren()) {
                            if (!"reference".equals(ref.getName())
                                    || !"urn:xmpp:reference:0".equals(ref.getNamespace())) {
                                continue;
                            }
                            final String candidate = ref.getAttribute("uri");
                            if (!isUsableSource(candidate)) {
                                continue;
                            }
                            final int rank = sourceRank(candidate);
                            if (rank > bestRank) {
                                bestRank = rank;
                                best = candidate;
                            }
                        }
                        if (best != null) {
                            url = best;
                        }
                    }
                }
            }
        }

        /** True when a SIMS source URI is something this client could actually fetch. */
        private static boolean isUsableSource(final String uri) {
            if (uri == null || uri.isEmpty()) {
                return false;
            }
            final String u = uri.toLowerCase(Locale.US);
            return u.startsWith("http://") || u.startsWith("https://")
                    || u.startsWith("cid:") || u.startsWith("aesgcm://")
                    || u.startsWith("xmpp:");
        }

        /** Higher rank = preferred download source (HTTP > AES-GCM > BobTransfer > Jingle). */
        private static int sourceRank(final String uri) {
            final String u = uri.toLowerCase(Locale.US);
            if (u.startsWith("https://") || u.startsWith("http://")) {
                return 3;
            }
            if (u.startsWith("aesgcm://")) {
                return 2;
            }
            if (u.startsWith("cid:")) {
                return 1;
            }
            return 0;
        }

        /** Extract the full JID from a SIMS {@code xmpp:...?jingle-ft} source. */
        public static Jid jingleJid(final String uri) {
            if (uri == null || !uri.toLowerCase(Locale.US).startsWith("xmpp:")) {
                return null;
            }
            final String part = Uri.parse(uri).getSchemeSpecificPart();
            if (part == null) return null;
            final String jid = part.split("\\?", 2)[0];
            if (jid.isEmpty()) return null;
            try {
                return Jid.of(jid);
            } catch (final IllegalArgumentException e) {
                try {
                    return Jid.ofEscaped(jid);
                } catch (final IllegalArgumentException e2) {
                    return null;
                }
            }
        }

        public FileParams(String ser) {
            final String[] parts = ser == null ? new String[0] : ser.split("\\|");
            switch (parts.length) {
                case 1:
                    try {
                        this.size = Long.parseLong(parts[0]);
                    } catch (final NumberFormatException e) {
                        this.url = URL.tryParse(parts[0]);
                    }
                    break;
                case 5:
                    this.runtime = parseInt(parts[4]);
                case 4:
                    this.width = parseInt(parts[2]);
                    this.height = parseInt(parts[3]);
                case 2:
                    this.url = URL.tryParse(parts[0]);
                    this.size = Longs.tryParse(parts[1]);
                    break;
                case 3:
                    this.size = Longs.tryParse(parts[0]);
                    this.width = parseInt(parts[1]);
                    this.height = parseInt(parts[2]);
                    break;
            }
        }

        public boolean isEmpty() {
            return StringUtils.nullOnEmpty(toString()) == null && StringUtils.nullOnEmpty(toSims().getContent()) == null;
        }

        public long getSize() {
            return size == null ? 0 : size;
        }

        public String getName() {
            Element file = getFileElement();
            if (file == null) return null;

            return file.findChildContent("name", file.getNamespace());
        }

        /** XEP-0385 {@code <desc>}: a human-readable description of the shared media. */
        public String getDescription() {
            Element file = getFileElement();
            if (file == null) return null;
            return file.findChildContent("desc", file.getNamespace());
        }

        public void setDescription(final String description) {
            if (sims == null) toSims();
            Element file = getFileElement();
            for (Element child : file.getChildren()) {
                if (child.getName().equals("desc") && child.getNamespace().equals(file.getNamespace())) {
                    file.removeChild(child);
                }
            }
            if (description != null && !description.trim().isEmpty()) {
                file.addChild("desc", file.getNamespace()).setContent(description);
            }
        }

        public void setName(final String name) {
            if (sims == null) toSims();
            Element file = getFileElement();

            for (Element child : file.getChildren()) {
                if (child.getName().equals("name") && child.getNamespace().equals(file.getNamespace())) {
                    file.removeChild(child);
                }
            }

            if (name != null) {
                file.addChild("name", file.getNamespace()).setContent(name);
            }
        }

        public String getMediaType() {
            Element file = getFileElement();
            if (file == null) return null;

            return file.findChildContent("media-type", file.getNamespace());
        }

        public void setMediaType(final String mime) {
            if (sims == null) toSims();
            Element file = getFileElement();

            for (Element child : file.getChildren()) {
                if (child.getName().equals("media-type") && child.getNamespace().equals(file.getNamespace())) {
                    file.removeChild(child);
                }
            }

            if (mime != null) {
                file.addChild("media-type", file.getNamespace()).setContent(mime);
            }
        }

        public Element toSims() {
            if (sims == null) sims = new Element("reference", "urn:xmpp:reference:0");
            sims.setAttribute("type", "data");
            Element mediaSharing = sims.findChild("media-sharing", "urn:xmpp:sims:1");
            if (mediaSharing == null) mediaSharing = sims.addChild("media-sharing", "urn:xmpp:sims:1");

            Element file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:5");
            if (file == null) file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:4");
            if (file == null) file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:3");
            if (file == null) file = mediaSharing.addChild("file", "urn:xmpp:jingle:apps:file-transfer:5");

            file.removeChild(file.findChild("size", file.getNamespace()));
            if (size != null) file.addChild("size", file.getNamespace()).setContent(size.toString());

            file.removeChild(file.findChild("width", "https://schema.org/"));
            if (width > 0) file.addChild("width", "https://schema.org/").setContent(String.valueOf(width));

            file.removeChild(file.findChild("height", "https://schema.org/"));
            if (height > 0) file.addChild("height", "https://schema.org/").setContent(String.valueOf(height));

            file.removeChild(file.findChild("duration", "https://schema.org/"));
            if (runtime > 0) file.addChild("duration", "https://schema.org/").setContent("PT" + runtime + "S");

            final String desc = getDescription();
            for (Element child : file.getChildren()) {
                if (child.getName().equals("desc") && child.getNamespace().equals(file.getNamespace())) {
                    file.removeChild(child);
                }
            }
            if (desc != null && !desc.trim().isEmpty()) {
                file.addChild("desc", file.getNamespace()).setContent(desc);
            }

            if (url != null) {
                Element sources = mediaSharing.findChild("sources", mediaSharing.getNamespace());
                if (sources == null) sources = mediaSharing.addChild("sources", mediaSharing.getNamespace());

                Element source = sources.findChild("reference", "urn:xmpp:reference:0");
                if (source == null) source = sources.addChild("reference", "urn:xmpp:reference:0");
                source.setAttribute("type", "data");
                source.setAttribute("uri", url);
            }

            return sims;
        }

        protected Element getFileElement() {
            Element file = null;
            if (sims == null) return file;

            Element mediaSharing = sims.findChild("media-sharing", "urn:xmpp:sims:1");
            if (mediaSharing == null) return file;
            file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:5");
            if (file == null) file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:4");
            if (file == null) file = mediaSharing.findChild("file", "urn:xmpp:jingle:apps:file-transfer:3");
            return file;
        }

        public void setCids(Iterable<Cid> cids) throws NoSuchAlgorithmException {
            if (sims == null) toSims();
            Element file = getFileElement();

            for (Element child : file.getChildren()) {
                if (child.getName().equals("hash") && child.getNamespace().equals("urn:xmpp:hashes:2")) {
                    file.removeChild(child);
                }
            }

            for (Cid cid : cids) {
                file.addChild("hash", "urn:xmpp:hashes:2")
                        .setAttribute("algo", CryptoHelper.multihashAlgo(cid.getType()))
                        .setContent(Base64.encodeToString(cid.getHash(), Base64.NO_WRAP));
            }
        }

        public List<Cid> getCids() {
            List<Cid> cids = new ArrayList<>();
            Element file = getFileElement();
            if (file == null) return cids;

            for (Element child : file.getChildren()) {
                if (child.getName().equals("hash") && child.getNamespace().equals("urn:xmpp:hashes:2")) {
                    try {
                        cids.add(CryptoHelper.cid(Base64.decode(child.getContent(), Base64.DEFAULT), child.getAttribute("algo")));
                    } catch (final NoSuchAlgorithmException | IllegalStateException e) { }
                }
            }

            cids.sort((x, y) -> y.getType().compareTo(x.getType()));

            return cids;
        }

        public void addThumbnail(int width, int height, String mimeType, String uri) {
            for (Element thumb : getThumbnails()) {
                if (uri.equals(thumb.getAttribute("uri"))) return;
            }

            if (sims == null) toSims();
            Element file = getFileElement();
            file.addChild(
                    new Element("thumbnail", "urn:xmpp:thumbs:1")
                            .setAttribute("width", Integer.toString(width))
                            .setAttribute("height", Integer.toString(height))
                            .setAttribute("media-type", mimeType)
                            .setAttribute("uri", uri)
            );
        }

        public List<Element> getThumbnails() {
            List<Element> thumbs = new ArrayList<>();
            Element file = getFileElement();
            if (file == null) return thumbs;

            for (Element child : file.getChildren()) {
                if (child.getName().equals("thumbnail") && child.getNamespace().equals("urn:xmpp:thumbs:1")) {
                    thumbs.add(child);
                }
            }

            return thumbs;
        }

        public String toString() {
            final StringBuilder builder = new StringBuilder();
            if (url != null) builder.append(url);
            if (size != null) builder.append('|').append(size.toString());
            if (width > 0 || height > 0 || runtime > 0) builder.append('|').append(width);
            if (height > 0 || runtime > 0) builder.append('|').append(height);
            if (runtime > 0) builder.append('|').append(runtime);
            return builder.toString();
        }

        public boolean equals(Object o) {
            if (!(o instanceof FileParams)) return false;
            if (url == null) return false;

            return url.equals(((FileParams) o).url);
        }

        public int hashCode() {
            return url == null ? super.hashCode() : url.hashCode();
        }
    }

    public void setFingerprint(String fingerprint) {
        this.axolotlFingerprint = fingerprint;
    }

    public String getFingerprint() {
        return axolotlFingerprint;
    }

    public boolean isTrusted() {
        final Account account = conversation.getAccount();
        if (account == null) {
            // conversation not yet attached to its account (DB restore window)
            return false;
        }
        final AxolotlService axolotlService = account.getAxolotlService();
        final FingerprintStatus s = axolotlService != null ? axolotlService.getFingerprintTrust(axolotlFingerprint) : null;
        return s != null && s.isTrusted();
    }

    private int getPreviousEncryption() {
        for (Message iterator = this.prev(); iterator != null; iterator = iterator.prev()) {
            if (iterator.isCarbon() || iterator.getStatus() == STATUS_RECEIVED) {
                continue;
            }
            return iterator.getEncryption();
        }
        return ENCRYPTION_NONE;
    }

    private int getNextEncryption() {
        if (this.conversation instanceof Conversation) {
            Conversation conversation = (Conversation) this.conversation;
            for (Message iterator = this.next(); iterator != null; iterator = iterator.next()) {
                if (iterator.isCarbon() || iterator.getStatus() == STATUS_RECEIVED) {
                    continue;
                }
                return iterator.getEncryption();
            }
            return conversation.getNextEncryption();
        } else {
            throw new AssertionError("This should never be called since isInValidSession should be disabled for stubs");
        }
    }

    public boolean isValidInSession() {
        int pastEncryption = getCleanedEncryption(this.getPreviousEncryption());
        int futureEncryption = getCleanedEncryption(this.getNextEncryption());

        boolean inUnencryptedSession = pastEncryption == ENCRYPTION_NONE
                || futureEncryption == ENCRYPTION_NONE
                || pastEncryption != futureEncryption;

        return inUnencryptedSession || getCleanedEncryption(this.getEncryption()) == pastEncryption;
    }

    private static int getCleanedEncryption(int encryption) {
        if (encryption == ENCRYPTION_DECRYPTED || encryption == ENCRYPTION_DECRYPTION_FAILED) {
            return ENCRYPTION_PGP;
        }
        if (encryption == ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE || encryption == ENCRYPTION_AXOLOTL_FAILED) {
            return ENCRYPTION_AXOLOTL;
        }
        return encryption;
    }

    public static boolean configurePrivateMessage(final Message message) {
        return configurePrivateMessage(message, false);
    }

    public static boolean configurePrivateFileMessage(final Message message) {
        return configurePrivateMessage(message, true);
    }

    private static boolean configurePrivateMessage(final Message message, final boolean isFile) {
        final Conversation conversation;
        if (message.conversation instanceof Conversation) {
            conversation = (Conversation) message.conversation;
        } else {
            return false;
        }
        if (conversation.getMode() == Conversation.MODE_MULTI) {
            final Jid nextCounterpart = conversation.getNextCounterpart();
            return configurePrivateMessage(conversation, message, nextCounterpart, isFile);
        }
        return false;
    }

    public static boolean configurePrivateMessage(final Message message, final Jid counterpart) {
        final Conversation conversation;
        if (message.conversation instanceof Conversation) {
            conversation = (Conversation) message.conversation;
        } else {
            return false;
        }
        return configurePrivateMessage(conversation, message, counterpart, false);
    }

    private static boolean configurePrivateMessage(final Conversation conversation, final Message message, final Jid counterpart, final boolean isFile) {
        if (counterpart == null) {
            return false;
        }
        message.setCounterpart(counterpart);
        message.setTrueCounterpart(conversation.getMucOptions().getTrueCounterpart(counterpart));
        message.setType(isFile ? Message.TYPE_PRIVATE_FILE : Message.TYPE_PRIVATE);
        return true;
    }

    public int getResendCount(){
        return resendCount;
    }
    public int increaseResendCount(){
        return ++resendCount;
    }

    public static class PlainTextSpan {}
}
