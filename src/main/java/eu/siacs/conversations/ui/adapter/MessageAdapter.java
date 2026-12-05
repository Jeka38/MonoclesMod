package eu.siacs.conversations.ui.adapter;

import static android.view.View.GONE;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static de.monocles.mod.Util.getReadmakerType;
import static eu.siacs.conversations.entities.Message.DELETED_MESSAGE_BODY;
import static eu.siacs.conversations.entities.Message.DELETED_MESSAGE_BODY_OLD;
import static eu.siacs.conversations.persistance.FileBackend.formatTime;
import static eu.siacs.conversations.persistance.FileBackend.safeLongToInt;
import static eu.siacs.conversations.ui.SettingsActivity.PLAY_GIF_INSIDE;
import static eu.siacs.conversations.ui.SettingsActivity.SHOW_HTTP_UPLOAD_DESCRIPTION;
import static eu.siacs.conversations.ui.SettingsActivity.SHOW_LINKS_INSIDE;
import static eu.siacs.conversations.ui.SettingsActivity.SHOW_MAPS_INSIDE;
import static eu.siacs.conversations.ui.util.MyLinkify.removeTrackingParameter;
import static eu.siacs.conversations.ui.util.MyLinkify.removeTrailingBracket;
import static eu.siacs.conversations.ui.util.MyLinkify.replaceYoutube;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.wefika.flowlayout.FlowLayout;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.drawable.DrawableCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.daimajia.swipe.SwipeLayout;
import com.google.common.base.Strings;

import okhttp3.HttpUrl;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.monocles.mod.BobTransfer;
import de.monocles.mod.Util;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Bookmark;
import eu.siacs.conversations.entities.CodeBlockSpan;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.ServiceDiscoveryResult;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.DownloadableFile;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.entities.Message.FileParams;
import eu.siacs.conversations.entities.MucOptions;
import eu.siacs.conversations.entities.Room;
import eu.siacs.conversations.entities.RtpSessionStatus;
import eu.siacs.conversations.entities.Transferable;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.parser.IqParser;
import eu.siacs.conversations.services.AudioPlayer;
import eu.siacs.conversations.services.MessageArchiveService;
import eu.siacs.conversations.services.NotificationService;
import eu.siacs.conversations.ui.ConversationFragment;
import eu.siacs.conversations.ui.ConversationsActivity;
import eu.siacs.conversations.ui.XmppActivity;
import eu.siacs.conversations.ui.WhiteboardActivity;
import eu.siacs.conversations.ui.text.DividerSpan;
import eu.siacs.conversations.ui.text.QuoteSpan;
import eu.siacs.conversations.ui.util.AvatarWorkerTask;
import eu.siacs.conversations.ui.util.MyLinkify;
import eu.siacs.conversations.ui.util.QuoteHelper;
import eu.siacs.conversations.ui.util.ShareUtil;
import eu.siacs.conversations.ui.util.StyledAttributes;
import eu.siacs.conversations.ui.util.ViewUtil;
import eu.siacs.conversations.ui.widget.ClickableMovementMethod;
import eu.siacs.conversations.ui.widget.RichLinkView;
import eu.siacs.conversations.utils.FileAccessDiagnostics;
import eu.siacs.conversations.utils.Compatibility;
import eu.siacs.conversations.utils.CryptoHelper;
import eu.siacs.conversations.utils.Emoticons;
import eu.siacs.conversations.utils.GeoHelper;
import eu.siacs.conversations.utils.MessageUtils;
import eu.siacs.conversations.utils.RichPreview;
import eu.siacs.conversations.utils.StylingHelper;
import eu.siacs.conversations.utils.ThemeHelper;
import eu.siacs.conversations.utils.TimeFrameUtils;
import eu.siacs.conversations.utils.UIHelper;
import eu.siacs.conversations.xml.Element;
import eu.siacs.conversations.xmpp.Jid;
import eu.siacs.conversations.xmpp.mam.MamReference;
import eu.siacs.conversations.xmpp.stanzas.IqPacket;
import io.ipfs.cid.Cid;
import me.drakeet.support.toast.ToastCompat;
import me.saket.bettermovementmethod.BetterLinkMovementMethod;


public class MessageAdapter extends ArrayAdapter<Message> {

    public static final String DATE_SEPARATOR_BODY = "DATE_SEPARATOR";
    private static final int SENT = 0;
    private static final int RECEIVED = 1;
    private static final int STATUS = 2;
    private static final int DATE_SEPARATOR = 3;
    private static final int RTP_SESSION = 4;
    private static final int WHITEBOARD = 5;
    boolean isResendable = false;

    private final XmppActivity activity;
    private final AudioPlayer audioPlayer;
    private List<String> highlightedTerm = null;
    private final DisplayMetrics metrics;
    private OnContactPictureClicked mOnContactPictureClickedListener;
    private OnContactPictureClicked mOnMessageBoxClickedListener;
    private OnContactPictureClicked mOnMessageBoxSwipedListener;
    private OnContactPictureLongClicked mOnContactPictureLongClickedListener;
    private OnInlineImageLongClicked mOnInlineImageLongClickedListener;
    private boolean mIndicateReceived = false;
    private boolean mPlayGifInside = false;
    private boolean mShowLinksInside = false;
    private boolean mShowMapsInside = false;
    private boolean mShowHttpUploadDescription = true;
    private boolean mLargeFontForMucStatus = false;
    private boolean mShowMucStatusMessages = true;
    private boolean mShowJoinLeave = false;
    private final boolean mForceNames;
    private final Map<String, String> mucNameCache = new HashMap<>();
    private final Set<String> mucNameFetches = new HashSet<>();
    private final Set<String> mucJidCache = new HashSet<>();
    private final Set<String> mucJidFetches = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String readmarkervalue;
    private ConversationFragment mConversationFragment = null;
    private boolean expandable;
    private boolean expand;



    public MessageAdapter(final XmppActivity activity, final List<Message> messages, final boolean forceNames) {
        super(activity, 0, messages);
        this.activity = activity;
        this.audioPlayer = new AudioPlayer(this);
        metrics = getContext().getResources().getDisplayMetrics();
        updatePreferences();
        this.mForceNames = forceNames;
    }

    public MessageAdapter(final XmppActivity activity, final List<Message> messages) {
        this(activity, messages, false);
    }

    private static void resetClickListener(View... views) {
        for (View view : views) {
            if (view != null) view.setOnClickListener(null);
        }
    }

    public void flagDisableInputs() {
        activity.getWindow().setFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    }

    public void flagEnableInputs() {
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    }

    public void flagScreenOn() {
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    public void flagScreenOff() {
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    public boolean autoPauseVoice() {
        return activity.xmppConnectionService.pauseVoiceOnMoveFromEar();
    }

    public void setVolumeControl(final int stream) {
        activity.setVolumeControlStream(stream);
    }

    public void setOnContactPictureClicked(OnContactPictureClicked listener) {
        this.mOnContactPictureClickedListener = listener;
    }

    public void setOnContactPictureLongClicked(
            OnContactPictureLongClicked listener) {
        this.mOnContactPictureLongClickedListener = listener;
    }

    public void setOnInlineImageLongClicked(OnInlineImageLongClicked listener) {
        this.mOnInlineImageLongClickedListener = listener;
    }

    public void setOnMessageBoxSwiped(OnContactPictureClicked listener) {
        this.mOnMessageBoxSwipedListener = listener;
    }

    public void setOnMessageBoxClicked(OnContactPictureClicked listener) {
        this.mOnMessageBoxClickedListener = listener;
    }

    public Activity getActivity() {
        return activity;
    }

    @Override
    public int getViewTypeCount() {
        return 6;
    }

    private int getItemViewType(Message message) {
        if (message.getType() == Message.TYPE_STATUS) {
            if (DATE_SEPARATOR_BODY.equals(message.getBody())) {
                return DATE_SEPARATOR;
            } else {
                return STATUS;
            }
        } else if (message.getType() == Message.TYPE_RTP_SESSION) {
            return RTP_SESSION;
        } else if (message.getType() == Message.TYPE_WHITEBOARD) {
            return WHITEBOARD;
        } else if (message.getStatus() <= Message.STATUS_RECEIVED) {
            return RECEIVED;
        } else {
            return SENT;
        }
    }

    @Override
    public int getItemViewType(int position) {
        return this.getItemViewType(getItem(position));
    }

    /**
     * Renders the aggregated XEP-0444 reactions as small chips under a message and wires the
     * quick-reaction button. Reactions are only shown for messages the server/client can address
     * (have a stable id).
     */
    private void bindReactions(final ViewHolder viewHolder, final Message message, final int type) {
        if (viewHolder.reactions == null) {
            return;
        }
        final boolean available = message.getConversation() instanceof Conversation
                && !message.isReaction()
                && message.getType() != Message.TYPE_STATUS
                && message.getType() != Message.TYPE_RTP_SESSION
                && message.reactionId() != null;
        if (viewHolder.reaction_button != null) {
            viewHolder.reaction_button.setVisibility(available ? View.VISIBLE : View.GONE);
            if (available) {
                viewHolder.reaction_button.setOnClickListener(v -> openReactionPicker(message));
            } else {
                viewHolder.reaction_button.setOnClickListener(null);
            }
        }
        if (!available) {
            viewHolder.reactions.setVisibility(View.GONE);
            return;
        }
        final Conversation conversation = (Conversation) message.getConversation();
        final Map<String, Integer> counts = conversation.getReactionCounts(message);
        final Set<String> own = conversation.getOwnReactionEmojis(message);
        viewHolder.reactions.removeAllViews();
        if (counts.isEmpty()) {
            viewHolder.reactions.setVisibility(View.GONE);
            return;
        }
        viewHolder.reactions.setVisibility(View.VISIBLE);
        final float density = metrics.density;
        for (final Map.Entry<String, Integer> entry : counts.entrySet()) {
            final boolean isOwn = own.contains(entry.getKey());
            final TextView chip = new TextView(activity);
            final String label = entry.getValue() > 1 ? entry.getKey() + " " + entry.getValue() : entry.getKey();
            chip.setText(label);
            chip.setTextSize(13);
            chip.setPadding((int) (8 * density), (int) (3 * density), (int) (8 * density), (int) (3 * density));
            final android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
            background.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            background.setCornerRadius(14 * density);
            background.setColor(StyledAttributes.getColor(activity, R.attr.color_background_secondary));
            if (isOwn) {
                background.setStroke((int) Math.max(1, density), StyledAttributes.getColor(activity, R.attr.colorAccent));
            }
            chip.setBackground(background);
            chip.setTextColor(StyledAttributes.getColor(activity, isOwn ? R.attr.colorAccent : R.attr.text_Color_Main));
            final FlowLayout.LayoutParams params = new FlowLayout.LayoutParams(
                    FlowLayout.LayoutParams.WRAP_CONTENT, FlowLayout.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, 0, (int) (4 * density), (int) (4 * density));
            chip.setLayoutParams(params);
            chip.setClickable(true);
            chip.setFocusable(true);
            final String emoji = entry.getKey();
            chip.setOnClickListener(v -> toggleReaction(message, emoji));
            viewHolder.reactions.addView(chip);
        }
    }

    /**
     * Renders XEP-0439 choices as chips under the message. Per §6, quick responses are only offered
     * for the most recently received text message; actions stay available on every message that
     * carries them. Duplicate values/ids and duplicate labels are ignored (§5).
     */
    private void bindQuickResponses(final ViewHolder viewHolder, final Message message, final int position) {
        if (viewHolder.quick_responses == null) {
            return;
        }
        final List<Element> responses = message.getQuickResponses();
        final List<Element> actions = message.getQuickActions();
        viewHolder.quick_responses.removeAllViews();
        if (message.isRetracted() || message.isMessageDeleted()) {
            viewHolder.quick_responses.setVisibility(View.GONE);
            return;
        }
        final boolean showResponses = !responses.isEmpty()
                && message.getStatus() == Message.STATUS_RECEIVED
                && isLatestReceivedTextMessage(position);
        if ((!showResponses || responses.isEmpty()) && actions.isEmpty()) {
            viewHolder.quick_responses.setVisibility(View.GONE);
            return;
        }
        final Set<String> seenLabels = new HashSet<>();
        if (showResponses) {
            final Set<String> seenValues = new HashSet<>();
            for (final Element el : responses) {
                final String value = el.getAttribute("value");
                if (value == null || value.isEmpty() || !seenValues.add(value)) continue;
                final String label = quickChoiceLabel(el, value);
                if (!seenLabels.add(label)) continue;
                addQuickResponseChip(viewHolder.quick_responses, label,
                        v -> selectQuickResponse(message, value, el.getAttribute("xml:lang")));
            }
        }
        final Set<String> seenIds = new HashSet<>();
        for (final Element el : actions) {
            final String id = el.getAttribute("id");
            if (id == null || id.isEmpty() || !seenIds.add(id)) continue;
            final String label = quickChoiceLabel(el, id);
            if (!seenLabels.add(label)) continue;
            addQuickResponseChip(viewHolder.quick_responses, label,
                    v -> selectQuickAction(message, id));
        }
        viewHolder.quick_responses.setVisibility(
                viewHolder.quick_responses.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private String quickChoiceLabel(final Element el, final String fallback) {
        final String label = el.getAttribute("label");
        return label == null || label.isEmpty() ? fallback : label;
    }

    private boolean isLatestReceivedTextMessage(final int position) {
        for (int i = position + 1; i < getCount(); i++) {
            final Message newer = getItem(i);
            if (newer == null || newer.getType() == Message.TYPE_STATUS
                    || newer.getType() == Message.TYPE_REACTION || newer.isRetracted()) {
                continue;
            }
            final String body = newer.getBody();
            if (newer.getStatus() == Message.STATUS_RECEIVED && body != null && !body.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private void addQuickResponseChip(final FlowLayout container, final String label,
                                      final View.OnClickListener listener) {
        final TextView chip = new TextView(activity);
        chip.setText(label);
        chip.setTextSize(13);
        chip.setPadding((int) (10 * metrics.density), (int) (5 * metrics.density),
                (int) (10 * metrics.density), (int) (5 * metrics.density));
        final android.graphics.drawable.GradientDrawable background =
                new android.graphics.drawable.GradientDrawable();
        background.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        background.setCornerRadius(14 * metrics.density);
        background.setColor(StyledAttributes.getColor(activity, R.attr.color_background_secondary));
        background.setStroke((int) Math.max(1, metrics.density),
                StyledAttributes.getColor(activity, R.attr.colorAccent));
        chip.setBackground(background);
        chip.setTextColor(StyledAttributes.getColor(activity, R.attr.colorAccent));
        final FlowLayout.LayoutParams params = new FlowLayout.LayoutParams(
                FlowLayout.LayoutParams.WRAP_CONTENT, FlowLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, (int) (4 * metrics.density), (int) (4 * metrics.density));
        chip.setLayoutParams(params);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(listener);
        container.addView(chip);
    }

    private void selectQuickResponse(final Message message, final String value, final String language) {
        if (mConversationFragment != null) {
            mConversationFragment.sendQuickResponse(message, value, language);
        }
    }

    private void selectQuickAction(final Message message, final String id) {
        if (mConversationFragment != null) {
            mConversationFragment.sendQuickAction(message, id);
        }
    }

    private void toggleReaction(final Message message, final String emoji) {
        if (mConversationFragment != null) {
            mConversationFragment.toggleReaction(message, emoji);
        }
    }

    private void openReactionPicker(final Message message) {
        if (mConversationFragment != null) {
            mConversationFragment.openReactionPicker(message);
        }
    }

    private void displayStatus(ViewHolder viewHolder, final Message message, int type, boolean darkBackground) {
        String filesize = null;
        String info = null;
        boolean error = false;
        viewHolder.user.setText(UIHelper.getDisplayedMucCounterpart(message.getCounterpart()));
        if (viewHolder.indicatorReceived != null) {
            viewHolder.indicatorReceived.setVisibility(GONE);
        }
        if (viewHolder.edit_indicator != null) {
            if (message.edited() && message.getModerated() == null) {
                viewHolder.edit_indicator.setVisibility(View.VISIBLE);
                viewHolder.edit_indicator.setImageResource(darkBackground ? R.drawable.ic_mode_edit_white_18dp : R.drawable.ic_mode_edit_black_18dp);
                viewHolder.edit_indicator.setAlpha(darkBackground ? 0.7f : 0.57f);
            } else {
                viewHolder.edit_indicator.setVisibility(GONE);
            }
        }
        if (viewHolder.retract_indicator != null) {
            if (message.getRetractId() != null) {
                viewHolder.retract_indicator.setVisibility(View.VISIBLE);
                viewHolder.retract_indicator.setImageResource(darkBackground ? R.drawable.ic_delete_white_18dp : R.drawable.ic_delete_black_18dp);
                viewHolder.retract_indicator.setAlpha(darkBackground ? 0.7f : 0.57f);
            } else {
                viewHolder.retract_indicator.setVisibility(GONE);
            }
        }
        final Transferable transferable = message.getTransferable();
        boolean multiReceived = message.getConversation().getMode() == Conversation.MODE_MULTI
                && message.getMergedStatus() <= Message.STATUS_RECEIVED;
        boolean singleReceived = message.getConversation().getMode() == Conversation.MODE_SINGLE
                && message.getMergedStatus() <= Message.STATUS_RECEIVED;
        if (message.isFileOrImage() || transferable != null || MessageUtils.unInitiatedButKnownSize(message)) {
            FileParams params = message.getFileParams();
            filesize = params.size != null ? UIHelper.filesizeToString(params.size) : null;
            if (transferable != null && (transferable.getStatus() == Transferable.STATUS_FAILED || transferable.getStatus() == Transferable.STATUS_CANCELLED)) {
                error = true;
            }
        }
        switch (message.getMergedStatus()) {
            case Message.STATUS_WAITING:
                info = getContext().getString(R.string.waiting);
                break;
            case Message.STATUS_UNSEND:
                if (transferable != null) {
                    info = getContext().getString(R.string.sending);
                    showProgress(viewHolder, transferable, message);
                } else {
                    info = getContext().getString(R.string.sending);
                }
                break;
            case Message.STATUS_OFFERED:
                info = getContext().getString(R.string.offering);
                break;
            case Message.STATUS_SEND_RECEIVED:
                if (mIndicateReceived) {
                    if (viewHolder.indicatorReceived != null) {
                        viewHolder.indicatorReceived.setVisibility(View.VISIBLE);
                        viewHolder.indicatorReceived.setImageResource(getReadmakerType(darkBackground, readmarkervalue, Util.ReadmarkerType.RECEIVED));
                        viewHolder.indicatorReceived.setAlpha(darkBackground ? 0.7f : 0.57f);
                    }
                } else {
                    viewHolder.indicatorReceived.setVisibility(GONE);
                }
                break;
            case Message.STATUS_SEND_DISPLAYED:
                if (mIndicateReceived) {
                    if (viewHolder.indicatorReceived != null) {
                        viewHolder.indicatorReceived.setVisibility(View.VISIBLE);
                        viewHolder.indicatorReceived.setImageResource(getReadmakerType(darkBackground, readmarkervalue, Util.ReadmarkerType.DISPLAYED));
                        viewHolder.indicatorReceived.setAlpha(darkBackground ? 0.7f : 0.57f);
                    }
                } else {
                    viewHolder.indicatorReceived.setVisibility(GONE);
                }
                break;
            case Message.STATUS_SEND_FAILED:
                DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
                if (isResendable && file.exists() || message.getResendCount() < activity.xmppConnectionService.maxResendTime()) {
                    info = getContext().getString(R.string.send_failed_resend);
                } else {
                    final String errorMessage = message.getErrorMessage();
                    if (Message.ERROR_MESSAGE_CANCELLED.equals(errorMessage)) {
                        info = getContext().getString(R.string.cancelled);
                    } else {
                        if (errorMessage != null) {
                            final String[] errorParts = errorMessage.split("\\u001f", 2);
                            if (errorParts.length == 2) {
                                switch (errorParts[0]) {
                                    case "file-too-large":
                                        info = getContext().getString(R.string.file_too_large);
                                        break;
                                    default:
                                        info = getContext().getString(R.string.send_failed);
                                        break;
                                }
                            } else {
                                info = getContext().getString(R.string.send_failed);
                            }
                        } else {
                            info = getContext().getString(R.string.send_failed);
                        }
                    }
                }
                error = true;
                break;
            default:
                if (mForceNames || multiReceived || (message.getTrueCounterpart() != null && message.getContact() != null)) {
                    final int shadowSize = 10;
                    viewHolder.username.setVisibility(View.VISIBLE);
                    viewHolder.username.setText(UIHelper.getColoredUsername(activity.xmppConnectionService, message));
                } else if (singleReceived) {
                    viewHolder.username.setVisibility(GONE);
                }
                break;
        }
        if (error && type == SENT) {
            if (darkBackground) {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption_Warning_OnDark);
            } else {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption_Warning);
            }
            DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
            if (error==false && file.exists()) {    //TODO: Improve this quick fix
                if (activity.xmppConnectionService.mHttpConnectionManager.getAutoAcceptFileSize() >= message.getFileParams().size && (transferable != null && transferable.getStatus() == Transferable.STATUS_FAILED)) {
                    isResendable = true;
                    viewHolder.resend_button.setVisibility(GONE);
                } else {
                    isResendable = false;
                    viewHolder.resend_button.setVisibility(GONE);
                    /*
                    viewHolder.resend_button.setVisibility(View.VISIBLE);
                    viewHolder.resend_button.setText(R.string.send_again);
                    viewHolder.resend_button.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_resend_grey600_48dp, 0, 0, 0);
                    viewHolder.resend_button.setOnClickListener(v -> mConversationFragment.resendMessage(message));
                    */
                }
            } else {
                isResendable = false;
                viewHolder.resend_button.setVisibility(GONE);
            }
        } else {
            if (darkBackground) {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption_OnDark);
            } else {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption);
            }
            viewHolder.time.setTextColor(ThemeHelper.getMessageTextColor(getContext(), darkBackground, false));
        }
        if (!error && type == SENT) {
            viewHolder.resend_button.setVisibility(GONE);
        }
        if (message.getEncryption() == Message.ENCRYPTION_NONE) {
            viewHolder.indicator.setVisibility(GONE);
        } else {
            boolean verified = false;
            if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL && message.getConversation().getAccount() != null) {
                final FingerprintStatus status = message.getConversation().getAccount().getAxolotlService().getFingerprintTrust(message.getFingerprint());
                if (status != null && status.isVerified()) {
                    verified = true;
                }
            }
            if (verified) {
                viewHolder.indicator.setImageResource(darkBackground ? R.drawable.ic_verified_user_white_18dp : R.drawable.ic_verified_user_black_18dp);
            } else {
                viewHolder.indicator.setImageResource(darkBackground ? R.drawable.ic_lock_white_18dp : R.drawable.ic_lock_black_18dp);
            }
            if (darkBackground) {
                viewHolder.indicator.setAlpha(0.7f);
            } else {
                viewHolder.indicator.setAlpha(0.57f);
            }
            viewHolder.indicator.setVisibility(View.VISIBLE);
        }

        final String formattedTime = UIHelper.readableTimeDifferenceFull(getContext(), message.getMergedTimeSent());
        final String bodyLanguage = message.getBodyLanguage();
        final String bodyLanguageInfo = bodyLanguage == null ? "" : String.format(" \u00B7 %s", bodyLanguage.toUpperCase(Locale.US));
        if (message.getStatus() <= Message.STATUS_RECEIVED) {
            if ((filesize != null) && (info != null)) {
                viewHolder.time.setText(formattedTime + " \u00B7 " + filesize + " \u00B7 " + info + bodyLanguageInfo);
            } else if ((filesize == null) && (info != null)) {
                viewHolder.time.setText(formattedTime + " \u00B7 " + info + bodyLanguageInfo);
            } else if ((filesize != null) && (info == null)) {
                viewHolder.time.setText(formattedTime + " \u00B7 " + filesize + bodyLanguageInfo);
            } else {
                viewHolder.time.setText(formattedTime + bodyLanguageInfo);
            }
        } else {
            if ((filesize != null) && (info != null)) {
                viewHolder.time.setText(filesize + " \u00B7 " + info + bodyLanguageInfo);
            } else if ((filesize == null) && (info != null)) {
                if (error) {
                    viewHolder.time.setText(info + " \u00B7 " + formattedTime + bodyLanguageInfo);
                } else {
                    viewHolder.time.setText(info);
                }
            } else if ((filesize != null) && (info == null)) {
                viewHolder.time.setText(filesize + " \u00B7 " + formattedTime + bodyLanguageInfo);
            } else {
                viewHolder.time.setText(formattedTime + bodyLanguageInfo);
            }
        }
    }

    private void displayInfoMessage(ViewHolder viewHolder, CharSequence text, boolean darkBackground, Message message) {
        viewHolder.download_button.setVisibility(GONE);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.messageBody.setVisibility(View.VISIBLE);
        if (activity.xmppConnectionService != null && mLargeFontForMucStatus && message.getType() == Message.TYPE_STATUS && message.getConversation().getMode() == Conversation.MODE_MULTI) {
            SpannableStringBuilder builder = new SpannableStringBuilder(text);
            builder.setSpan(new RelativeSizeSpan(1.5f), 0, builder.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            viewHolder.messageBody.setText(builder);
        } else {
            viewHolder.messageBody.setText(text);
        }
        showProgress(viewHolder, message.getTransferable(), message);
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Secondary_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Secondary);
        }
        viewHolder.messageBody.setTextIsSelectable(false);
    }

    private void showProgress(final ViewHolder viewHolder, final Transferable transferable, final Message message) {
        if (transferable != null) {
            if (message.fileIsTransferring()) {
                viewHolder.transfer.setVisibility(View.VISIBLE);
                viewHolder.progressBar.setProgress(transferable.getProgress());
                Drawable icon = activity.getResources().getDrawable(R.drawable.ic_cancel_black_24dp);
                Drawable drawable = DrawableCompat.wrap(icon);
                DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
                viewHolder.cancel_transfer.setImageDrawable(drawable);
                viewHolder.cancel_transfer.setEnabled(true);
                viewHolder.cancel_transfer.setOnClickListener(v -> {
                    try {
                        if (activity instanceof ConversationsActivity) {
                            ConversationFragment conversationFragment = ConversationFragment.get(activity);
                            if (conversationFragment != null) {
                                activity.invalidateOptionsMenu();
                                conversationFragment.cancelTransmission(message);
                            }
                        }
                    } catch (Exception e) {
                        viewHolder.cancel_transfer.setEnabled(false);
                        e.printStackTrace();
                    }
                });
            } else {
                viewHolder.transfer.setVisibility(GONE);
            }
        } else {
            viewHolder.transfer.setVisibility(GONE);
        }
    }

    private void displayEmojiMessage(final ViewHolder viewHolder, final SpannableStringBuilder body, final boolean darkBackground) {
        viewHolder.download_button.setVisibility(GONE);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.messageBody.setVisibility(View.VISIBLE);
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Emoji_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Emoji);
        }
        ImageSpan[] imageSpans = body.getSpans(0, body.length(), ImageSpan.class);
        float size = imageSpans.length == 1 || Emoticons.isEmoji(body.toString()) ? 5.0f : 3.0f;
        body.setSpan(new RelativeSizeSpan(size), 0, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        viewHolder.messageBody.setText(body);
    }

    private void displayXmppMessage(final ViewHolder viewHolder, final String rawBody, final Account account) {
        // Keep the original case: the JID is only case-insensitive in its local/domain part, and
        // the button must not visibly change a password or nick that happens to follow it.
        final String body = rawBody.trim();
        final String lower = body.toLowerCase(Locale.ROOT);
        boolean group;
        String contact;
        if (lower.startsWith("xmpp:")) {
            final String fragment = body.split(":", 2)[1];
            try {
                group = ((fragment.split("\\?")[1]) != null && (fragment.split("\\?")[1]).length() > 0 && (fragment.split("\\?")[1]).equalsIgnoreCase("join"));
            } catch (Exception e) {
                group = false;
            }
            contact = fragment.split("\\?")[0];
        } else {
            group = false;
            contact = body;
            try {
                if (mucJidCache.contains(contact) || account.getBookmark(Jid.of(contact)) != null) {
                    group = true;
                }
            } catch (IllegalArgumentException e) {
                // jid could not be parsed
            }
        }
        final boolean[] longPressUsed = {false};
        final String buttonText;
        if (group) {
            Bookmark bookmark = null;
            try {
                bookmark = account.getBookmark(Jid.of(contact));
            } catch (IllegalArgumentException e) {
                // jid could not be parsed
            }
            final String cached = mucNameCache.get(contact);
            final String name;
            if (cached != null) {
                name = cached;
            } else if (bookmark != null) {
                name = bookmark.getDisplayName();
            } else {
                name = null;
            }
            String displayName = name;
            if (displayName == null || displayName.trim().isEmpty() || displayName.contains("@")) {
                displayName = contact.contains("@") ? contact.split("@")[0] : contact;
            }
            if (displayName.length() > 10) {
                displayName = displayName.substring(0, 10) + "…";
            }
            buttonText = activity.getString(R.string.join_conference) + " " + displayName;
            fetchMucName(account, contact);
        } else {
            buttonText = activity.getString(R.string.add_to_contact_list) + " (" + contact + ")";
        }
        viewHolder.audioPlayer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(View.VISIBLE);
        viewHolder.download_button.setText(buttonText);
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
        final String uri;
        if (body.startsWith("xmpp:")) {
            uri = body;
        } else if (group) {
            uri = "xmpp:" + contact + "?join";
        } else {
            uri = "xmpp:" + contact;
        }
        viewHolder.download_button.setOnClickListener(v -> {
            if (longPressUsed[0]) {
                longPressUsed[0] = false;
                return;
            }
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setData(Uri.parse(uri));
                activity.startActivity(intent);
                activity.overridePendingTransition(R.animator.fade_in, R.animator.fade_out);
            } catch (Exception e) {
                ToastCompat.makeText(activity, R.string.no_application_found_to_view_contact, ToastCompat.LENGTH_LONG).show();
            }
        });
        final View anchor = viewHolder.download_button;
        final Runnable existingRunnable = (Runnable) anchor.getTag();
        if (existingRunnable != null) {
            handler.removeCallbacks(existingRunnable);
        }
        final Runnable longPressRunnable = () -> {
            if (!anchor.isAttachedToWindow()) {
                return;
            }
            longPressUsed[0] = true;
            showLongPressMenu(account, contact, anchor);
        };
        anchor.setTag(longPressRunnable);
        final float[] downXY = new float[2];
        final int touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        anchor.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downXY[0] = event.getRawX();
                    downXY[1] = event.getRawY();
                    handler.postDelayed(longPressRunnable, 200);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(event.getRawX() - downXY[0]) > touchSlop
                            || Math.abs(event.getRawY() - downXY[1]) > touchSlop) {
                        handler.removeCallbacks(longPressRunnable);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPressRunnable);
                    break;
            }
            return false;
        });
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.messageBody.setVisibility(GONE);
    }

    private void showLongPressMenu(final Account account, final String contact, final View anchor) {
        try {
            final Jid longPressJid = Jid.of(contact);
            final PopupMenu popupMenu = new PopupMenu(activity, anchor);
            popupMenu.getMenu().add(0, 1, 0, R.string.copy_jid);
            popupMenu.getMenu().add(0, 2, 0, R.string.vcard_view);
            popupMenu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    final ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("JID", longPressJid.toEscapedString()));
                    ToastCompat.makeText(activity, R.string.jabber_id_copied_to_clipboard, ToastCompat.LENGTH_SHORT).show();
                    return true;
                } else if (item.getItemId() == 2) {
                    final Contact longPressContact = account.getRoster().getContact(longPressJid.asBareJid());
                    activity.switchToContactDetails(longPressContact);
                    return true;
                }
                return false;
            });
            popupMenu.show();
        } catch (Exception e) {
            // ignore
        }
    }

    private boolean isMucLink(final Message message, final Account account) {
        if (message.isGeoUri()) {
            return false;
        }
        if (message.isXmppUri()) {
            return true;
        }
        final String body = message.getBody().trim();
        // A bare JID only gets a button when it is the whole message. `name@server.com pass`
        // (e.g. credentials) must stay plain text: the button would otherwise show the password.
        if (body.isEmpty() || body.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        if (body.contains("://")) {
            return false;
        }
        final Jid jid;
        try {
            jid = Jid.of(body);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (jid == null || jid.getLocal() == null) {
            return false;
        }
        fetchMucJidInfo(account, body);
        return true;
    }

    private void fetchMucJidInfo(final Account account, final String body) {
        if (mucJidCache.contains(body) || mucJidFetches.contains(body)) {
            return;
        }
        final Jid jid;
        try {
            jid = Jid.of(body);
        } catch (IllegalArgumentException e) {
            return;
        }
        mucJidFetches.add(body);
        final IqPacket request = activity.xmppConnectionService.getIqGenerator().queryDiscoInfo(jid);
        activity.xmppConnectionService.sendIqPacket(account, request, (a, response) -> {
            mucJidFetches.remove(body);
            if (response.getType() == IqPacket.TYPE.RESULT) {
                final ServiceDiscoveryResult result = new ServiceDiscoveryResult(response);
                if (result.hasIdentity("conference", "text")) {
                    mucJidCache.add(body);
                    activity.runOnUiThread(MessageAdapter.this::notifyDataSetChanged);
                }
            }
        });
    }

    private void fetchMucName(final Account account, final String room) {
        if (mucNameCache.containsKey(room) || mucNameFetches.contains(room)) {
            return;
        }
        final Jid roomJid;
        try {
            roomJid = Jid.of(room);
        } catch (IllegalArgumentException e) {
            return;
        }
        mucNameFetches.add(room);
        final IqPacket request = activity.xmppConnectionService.getIqGenerator().queryDiscoInfo(roomJid);
        activity.xmppConnectionService.sendIqPacket(account, request, (a, response) -> {
            mucNameFetches.remove(room);
            if (response.getType() == IqPacket.TYPE.RESULT) {
                final Room roomInfo = IqParser.parseRoom(response);
                final String name = roomInfo == null ? null : roomInfo.getName();
                if (name != null && !name.trim().isEmpty() && !mucNameCache.containsKey(room)) {
                    mucNameCache.put(room, name.trim());
                    activity.runOnUiThread(MessageAdapter.this::notifyDataSetChanged);
                }
            }
        });
    }

    private void applyQuoteSpan(
            final TextView textView,
            Editable body,
            int start,
            int end,
            boolean darkBackground,
            final boolean makeEdits,
            final int depth) {
        if (end <= start) {
            return;
        }
        if (makeEdits && start > 1 && !"\n\n".equals(body.subSequence(start - 2, start).toString())) {
            body.insert(start++, "\n");
            body.setSpan(
                    new DividerSpan(false), start - 2, start, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            end++;
        }
        if (makeEdits && end < body.length() - 1 && !"\n\n".equals(body.subSequence(end, end + 2).toString())) {
            body.insert(end, "\n");
            body.setSpan(
                    new DividerSpan(false),
                    end,
                    end + ("\n".equals(body.subSequence(end + 1, end + 2).toString()) ? 2 : 1),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }
        final DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
        body.setSpan(new QuoteSpan(StyledAttributes.getColor(activity, R.attr.colorAccent), metrics, depth),
                start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    public boolean handleTextQuotes(final TextView textView, final Editable body) {
        return handleTextQuotes(textView, body, true);
    }

    public boolean handleTextQuotes(final TextView textView, final Editable body, final boolean deleteMarkers) {
        boolean darkBackground = activity.isDarkTheme();
        return handleTextQuotes(textView, body, darkBackground, deleteMarkers);
    }
    /**
     * Applies one depth-aware QuoteSpan to each group of lines starting with {@code >} or {@code »}.
     * Nested markers (e.g. {@code >>}) increase the span's depth, so the preview shows the same
     * card-in-card rendering as the message body.
     */
    public boolean handleTextQuotes(
            final TextView textView,
            final Editable body,
            final boolean darkBackground,
            final boolean deleteMarkers) {
        if (!QuoteHelper.bodyContainsQuoteStart(body)) {
            QuoteSpan.attach(body, activity);
            return false;
        }
        boolean startsWithQuote = false;
        char previous = '\n';
        int lineStart = -1;
        int lineTextStart = -1;
        int quoteStart = -1;
        int blockDepth = 0;
        int skipped = 0;
        for (int i = 0; i <= body.length(); i++) {
            if (!deleteMarkers && QuoteHelper.isRelativeSizeSpanned(body, i)) {
                skipped++;
                continue;
            }
            char current = body.length() > i ? body.charAt(i) : '\n';
            if (lineStart == -1) {
                if (previous == '\n') {
                    if (i < body.length() && QuoteHelper.isPositionQuoteStart(body, i)) {
                        lineStart = i;
                        if (quoteStart < 0) quoteStart = i - skipped;
                        if (i == 0) startsWithQuote = true;
                    } else if (quoteStart >= 0) {
                        applyQuoteSpan(textView, body, quoteStart, i - 1, darkBackground,
                                deleteMarkers, blockDepth);
                        quoteStart = -1;
                        blockDepth = 0;
                    }
                }
            } else {
                if (lineTextStart == -1
                        && current != ' '
                        && current != '\t'
                        && current != QuoteHelper.QUOTE_CHAR
                        && current != QuoteHelper.QUOTE_ALT_CHAR) {
                    lineTextStart = i;
                }
                if (current == '\n') {
                    final int markerEnd = lineTextStart < 0 ? i : lineTextStart;
                    blockDepth = Math.max(blockDepth, quoteMarkerCount(body, lineStart, markerEnd));
                    if (deleteMarkers && markerEnd > lineStart) {
                        final int removed = markerEnd - lineStart;
                        body.delete(lineStart, markerEnd);
                        i -= removed;
                        if (i == lineStart) {
                            // Avoid empty lines because a span over an empty line can be hidden.
                            body.insert(i++, " ");
                        }
                    }
                    lineStart = -1;
                    lineTextStart = -1;
                }
            }
            previous = current;
            skipped = 0;
        }
        if (quoteStart >= 0) {
            applyQuoteSpan(textView, body, quoteStart, body.length(), darkBackground,
                    deleteMarkers, blockDepth);
        }
        QuoteSpan.attach(body, activity);
        return startsWithQuote;
    }

    private static int quoteMarkerCount(final CharSequence body, final int start, final int end) {
        int count = 0;
        for (int i = start; i < end; i++) {
            final char c = body.charAt(i);
            if (c == QuoteHelper.QUOTE_CHAR) {
                count++;
            } else if (c == QuoteHelper.QUOTE_ALT_CHAR) {
                count = Math.max(count, 1);
            }
        }
        return count == 0 ? 0 : Math.min(count, Config.QUOTE_MAX_DEPTH);
    }

    private SpannableStringBuilder getSpannableBody(final Message message) {
        if (message.hasRetractedBody() || message.hasDeletedBody()) {
            // Show the localized placeholder instead of the internal marker body (and include the
            // exact retraction time for a XEP-0424 retraction).
            final String text = message.hasRetractedBody()
                    ? activity.getString(R.string.message_retracted, UIHelper.retractionTime(activity, message))
                    : activity.getString(R.string.message_deleted);
            return new SpannableStringBuilder(text);
        }
        Drawable fallbackImg = ResourcesCompat.getDrawable(activity.getResources(), activity.getThemeResource(R.attr.ic_attach_photo, R.drawable.ic_attach_photo), null);
        SpannableStringBuilder spannable = replaceYoutube(activity.getApplicationContext(), message.getMergedBody((cid) -> {
            try {
                DownloadableFile f = activity.xmppConnectionService.getFileForCid(cid);
                if (f == null || !f.canRead()) {
                    if (!message.trusted() && !message.getConversation().canInferPresence()) return null;

                    try {
                        new BobTransfer(BobTransfer.uri(cid), message.getConversation().getAccount(), message.getCounterpart(), activity.xmppConnectionService).start();
                    } catch (final NoSuchAlgorithmException | URISyntaxException e) { }
                    return null;
                }

                Drawable d = activity.xmppConnectionService.getFileBackend().getThumbnail(f, activity.getResources(), (int) (metrics.density * 288), true);
                if (d == null) {
                    new ThumbnailTask().execute(f);
                }
                return d;
            } catch (final IOException e) {
                return null;
            }
        }, fallbackImg));
        if (activity.xmppConnectionService != null && activity.xmppConnectionService.getBooleanPreference("enable_smiles", R.bool.enable_smiles)) {
            spannable = UIHelper.replaceEmojisWithSmiles(activity, spannable, activity.xmppConnectionService.emojiSearch());
        }
        // A code block draws a header with a copy glyph; the tap handler needs a Context, which the
        // entity layer does not have (see CodeBlockSpan.attach).
        CodeBlockSpan.attach(spannable, activity);
        QuoteSpan.attach(spannable, activity);
        return spannable;
    }

    private void displayTextMessage(final ViewHolder viewHolder,
                                    final Message message, boolean darkBackground, int type) {
        viewHolder.download_button.setVisibility(View.GONE);
        viewHolder.richlinkview.setVisibility(View.GONE);
        viewHolder.transfer.setVisibility(View.GONE);
        viewHolder.audioPlayer.setVisibility(View.GONE);
        viewHolder.messageBody.setVisibility(View.GONE);
        viewHolder.images.setVisibility(View.GONE);

        viewHolder.messageBody.setMinWidth(0);
        viewHolder.messageBody.setMaxWidth(Integer.MAX_VALUE);
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1);
        }
        viewHolder.messageBody.setHighlightColor(darkBackground ? type == SENT ?
                StyledAttributes.getColor(activity, R.attr.colorAccent) :
                StyledAttributes.getColor(activity, R.attr.colorAccent) :
                StyledAttributes.getColor(activity, R.attr.colorAccent));
        viewHolder.messageBody.setTypeface(null, Typeface.NORMAL);

        if (message.getBody() != null && !message.getBody().equals("")) {
            viewHolder.messageBody.setTextIsSelectable(false);
            viewHolder.messageBody.setVisibility(View.VISIBLE);

            String trimmedBody = message.getBody().trim();
            String resolvedImageUrl = extractFirstImageUrl(trimmedBody);
            if (resolvedImageUrl == null) {
                final String firstUrl = extractFirstUrl(trimmedBody);
                if (firstUrl != null && firstUrl.length() * 100 >= trimmedBody.length() * 60) {
                    resolvedImageUrl = firstUrl;
                }
            }
            final String imageUrl = resolvedImageUrl;

            if (imageUrl != null) {
                viewHolder.images.setVisibility(View.GONE);
                viewHolder.image.setImageDrawable(null);
                final float target_size = activity.getResources().getDimension(R.dimen.image_preview_width);

                Glide.with(activity)
                        .load(imageUrl)
                        .override((int) target_size)
                        .centerInside()
                        .listener(new RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                                viewHolder.images.setVisibility(View.GONE);
                                return false;
                            }

                            @Override
                            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                                viewHolder.images.setVisibility(View.VISIBLE);
                                viewHolder.image.setVisibility(View.VISIBLE);

                                int intrinsicWidth = resource.getIntrinsicWidth();
                                int intrinsicHeight = resource.getIntrinsicHeight();

                                imagePreviewLayout(intrinsicWidth, intrinsicHeight, viewHolder.image);

                                ViewGroup.LayoutParams params = viewHolder.image.getLayoutParams();
                                LinearLayout.LayoutParams containerLayoutParams = new LinearLayout.LayoutParams(params.width, params.height);
                                containerLayoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
                                viewHolder.images.setLayoutParams(containerLayoutParams);

                                return false;
                            }
                        })
                        .into(viewHolder.image);

                viewHolder.image.setOnClickListener(v -> ViewUtil.view(activity, Uri.parse(imageUrl)));
            }

            // Обработка текста сообщения
            SpannableStringBuilder body = getSpannableBody(message);
            final int meCommandIndex = message.getMeCommandIndex();
            final boolean hasMeCommand = meCommandIndex >= 0;
            final SpannableString nick = UIHelper.getColoredUsername(activity.xmppConnectionService, message);

            // Форматирование /me (в т.ч. когда команда идёт после цитаты). Заменяем команду и
            // вешаем стиль ДО обработки цитат, чтобы исходная позиция оставалась валидной;
            // span стиля отследит последующие правки цитатного блока, стиль не заденет цитату.
            // Индекс считается по сырому телу, а body получен из getSpannableBody(), где могли
            // быть вырезаны fallback-элементы, поэтому команда может выйти за пределы строки.
            if (hasMeCommand && meCommandIndex + Message.ME_COMMAND.length() <= body.length()) {
                body = body.replace(meCommandIndex, meCommandIndex + Message.ME_COMMAND.length(), "* " + nick);
                if (!message.isPrivateMessage()) {
                    body.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), meCommandIndex, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }

            // messages are plain text: quotes are shown as the raw "> " lines, without a quote bar

            if (message.getConversation().getMode() == Conversation.MODE_MULTI && message.getStatus() == Message.STATUS_RECEIVED) {
                if (message.getConversation() instanceof Conversation) {
                    final Conversation conversation = (Conversation) message.getConversation();
                    Pattern pattern = NotificationService.generateNickHighlightPattern(conversation.getMucOptions().getActualNick());
                    Matcher matcher = pattern.matcher(body);
                    if (matcher.find()) { // Если ник найден
                        body.setSpan(new RelativeSizeSpan(1.1f), 0, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                        body.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), 0, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            }

            MyLinkify.addLinks(body, message.getConversation().getAccount(), message.getConversation().getJid());
            viewHolder.messageBody.setText(body);
            viewHolder.messageBody.setAutoLinkMask(0);
            viewHolder.messageBody.setMovementMethod(BetterLinkMovementMethod.getInstance());
        } else {
            Log.d("ChatDebug", "Message is empty");
            viewHolder.messageBody.setText("");
            viewHolder.messageBody.setTextIsSelectable(false);
            toggleWhisperInfo(viewHolder, message, false, darkBackground);
            viewHolder.images.setVisibility(View.GONE);
        }
    }

    private String extractFirstImageUrl(String text) {
        if (text == null) return null;
        Pattern pattern = Pattern.compile("(?i)(http|https)://[^\\s]+?\\.(jpg|jpeg|png|gif|webp|bmp|tiff|ico|webm|heif|heic|apng)(?:\\?.*?)?(?=\\s|$)");
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return matcher.group();
        }
        return null;
    }

    private String extractFirstUrl(String text) {
        if (text == null) return null;
        Matcher matcher = Pattern.compile("(?i)(https?://[^\\s]+)").matcher(text);
        if (matcher.find()) {
            return matcher.group(1).replaceAll("[.,;:!?)}\\]>]+$", "");
        }
        return null;
    }

    /** best-effort display name for a file message; never returns a machine-generated hash if a real name exists */
    public String getMessageFileName(final Message message) {
        final String name = getFileName(message);
        if (name != null && !name.isEmpty()) {
            return name;
        }
        return null;
    }

    private static boolean looksLikeHashedFilename(final String name) {        if (name == null || name.isEmpty()) {
            return false;
        }
        final String base = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        return base.startsWith("zb2") || base.startsWith("bciq") || base.matches("[A-Za-z0-9_-]{40,}\\.[A-Za-z0-9]{1,8}");
    }

    private static String extractFileNameFromPath(final String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        final int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 && slash < path.length() - 1 ? path.substring(slash + 1) : path;
    }

    private String getFileName(final Message message) {
        String simsName = null;
        if (message.getFileParams() != null) {
            simsName = message.getFileParams().getName();
        }
        if (simsName != null && !simsName.isEmpty() && !looksLikeHashedFilename(simsName)) {
            return simsName;
        }
        String urlName = null;
        if (message.getFileParams() != null && message.getFileParams().url != null) {
            try {
                final HttpUrl httpUrl = HttpUrl.parse(message.getFileParams().url);
                if (httpUrl != null) {
                    final List<String> pathSegments = httpUrl.pathSegments();
                    if (!pathSegments.isEmpty()) {
                        urlName = pathSegments.get(pathSegments.size() - 1);
                    }
                }
            } catch (final Exception e) {
                Log.d(Config.LOGTAG, "could not parse url for filename: " + e);
            }
        }
        if (urlName != null && !urlName.isEmpty() && !looksLikeHashedFilename(urlName)) {
            return urlName;
        }
        final String pathBaseName = extractFileNameFromPath(message.getRelativeFilePath());
        if (pathBaseName != null && !pathBaseName.isEmpty() && !looksLikeHashedFilename(pathBaseName)) {
            return pathBaseName;
        }
        if (simsName != null && !simsName.isEmpty()) {
            return simsName;
        }
        final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
        if (file != null && file.getName() != null && !file.getName().isEmpty()) {
            return file.getName();
        }
        return urlName != null && !urlName.isEmpty() ? urlName : null;
    }

    private void setFileNameInBody(final ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        final String fileName = getFileName(message);
        if (fileName == null || fileName.isEmpty()) {
            return;
        }
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1);
        }
        viewHolder.messageBody.setVisibility(View.VISIBLE);
        viewHolder.messageBody.setText(fileName);
        viewHolder.messageBody.setTextIsSelectable(false);
    }

    /**
     * Some clients put a technical label (the namespace, a protocol name or the media type) into the
     * XEP-0385 {@code <desc>} instead of a human-readable caption. Such a value is not a caption and
     * must never be rendered as one under the attachment.
     */
    private static boolean isTechnicalFileDescription(final String description, final Message message) {
        if (description == null) {
            return false;
        }
        final String value = description.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return true;
        }
        if (value.startsWith("urn:xmpp:") || value.startsWith("http://") && value.contains("xmpp")) {
            return true;
        }
        switch (value) {
            case "sims":
            case "xep-0385":
            case "xep-0385: sims":
            case "sims (xep-0385)":
            case "stateless inline media sharing":
            case "media":
            case "media sharing":
            case "file":
            case "image":
            case "video":
            case "audio":
            case "attachment":
                return true;
            default:
                break;
        }
        // A bare MIME type ("image/jpeg") describes the format, not the picture.
        final String mime = message.getMimeType();
        if (mime != null && value.equals(mime.trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        // The URL or the file name is already visible as the attachment itself.
        final Message.FileParams params = message.getFileParams();
        if (params != null) {
            final String url = params.url == null ? null : params.url.trim().toLowerCase(Locale.ROOT);
            if (url != null && !url.isEmpty() && value.equals(url)) {
                return true;
            }
            final String name = params.getName() == null ? null : params.getName().trim().toLowerCase(Locale.ROOT);
            return name != null && !name.isEmpty() && value.equals(name);
        }
        return false;
    }

    /**
     * The attachment is gone from local storage but the message still knows a remote URL. Offer a
     * fresh download instead of a dead end; this also covers files removed by the system, a clean
     * install without the media, or a cleared app storage.
     */
    private void displayFilesystemMissingAttachment(ViewHolder viewHolder, final Message message,
                                                   final boolean darkBackground, final int type,
                                                   final boolean hasRemote) {
        if (hasRemote) {
            new Thread(new markFileDeletedFinisher(message, activity)).start();
            displayDownloadableMessage(viewHolder, message,
                    activity.getString(R.string.download_again_x_file,
                            UIHelper.getFileDescriptionString(activity, message)),
                    darkBackground, type);
        } else {
            final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
            displayInfoMessage(viewHolder, FileAccessDiagnostics.getMessage(activity, file), darkBackground, message);
        }
    }

    private void displayDownloadableMessage(ViewHolder viewHolder, final Message message, String text, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        setFileNameInBody(viewHolder, message, darkBackground, type);
        viewHolder.image.setVisibility(GONE);
        List<Element> thumbs = message.getFileParams() != null ? message.getFileParams().getThumbnails() : null;
        if (thumbs != null && !thumbs.isEmpty()) {
            for (Element thumb : thumbs) {
                final String thumbnailUri = thumb.getAttribute("uri");
                if (thumbnailUri == null) continue;
                Uri uri = Uri.parse(thumbnailUri);
                if ("data".equals(uri.getScheme())) {
                    String[] parts = uri.getSchemeSpecificPart().split(",", 2);
                    parts = parts[0].split(";");
                    if (!parts[0].equals("image/blurhash") && !parts[0].equals("image/thumbhash") && !parts[0].equals("image/jpeg") && !parts[0].equals("image/png") && !parts[0].equals("image/webp") && !parts[0].equals("image/gif")) continue;
                } else if ("cid".equals(uri.getScheme())) {
                    Cid cid = BobTransfer.cid(uri);
                    if (cid == null) continue;
                    DownloadableFile f = activity.xmppConnectionService.getFileForCid(cid);
                    if (f == null || !f.canRead()) {
                        // XEP-0385 thumbnails are small, content-addressed Bob payloads. Fetching one
                        // is safe even from an unknown MUC occupant and makes the preview appear.
                        try {
                            new BobTransfer(BobTransfer.uri(cid), message.getConversation().getAccount(), message.getCounterpart(), activity.xmppConnectionService).start();
                        } catch (final NoSuchAlgorithmException | URISyntaxException e) { }
                        continue;
                    }
                } else {
                    continue;
                }

                int width = message.getFileParams().width;
                if (width < 1 && thumb.getAttribute("width") != null) width = Integer.parseInt(thumb.getAttribute("width"));
                if (width < 1) width = 1920;

                int height = message.getFileParams().height;
                if (height < 1 && thumb.getAttribute("height") != null) height = Integer.parseInt(thumb.getAttribute("height"));
                if (height < 1) height = 1080;

                viewHolder.image.setVisibility(View.VISIBLE);
                imagePreviewLayout(width, height, viewHolder.image);

                ViewGroup.LayoutParams params_image = viewHolder.image.getLayoutParams();
                LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(params_image.width, params_image.height);
                layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
                viewHolder.images.setLayoutParams(layoutParams);
                viewHolder.images.setVisibility(View.VISIBLE);

                activity.loadBitmap(message, viewHolder.image);
                viewHolder.image.setOnClickListener(v -> ConversationFragment.downloadFile(activity, message));

                break;
            }
        }
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(View.VISIBLE);
        viewHolder.download_button.setText(text);
        final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_download_grey600_48dp);
        final Drawable drawable = DrawableCompat.wrap(icon);
        DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
        viewHolder.download_button.setOnClickListener(v -> ConversationFragment.downloadFile(activity, message));
    }


    private void displayOpenableMessage(ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        setFileNameInBody(viewHolder, message, darkBackground, type);
        final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
        if (file != null && !file.exists() && !message.isFileDeleted()) {
            displayFilesystemMissingAttachment(viewHolder, message, darkBackground, type,
                    message.hasFileOnRemoteHost());
            return;
        }
        viewHolder.download_button.setVisibility(View.VISIBLE);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        final String mimeType = message.getMimeType();
        if (mimeType != null && message.getMimeType().contains("vcard")) {
            try {
                showVCard(message, viewHolder);
            } catch (Exception e) {
                e.printStackTrace();
            }
        } else if (mimeType != null && message.getMimeType().contains("calendar")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_calendar_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else if (mimeType != null && message.getMimeType().equals("application/vnd.android.package-archive")) {
            try {
                showAPK(message, viewHolder);
            } catch (Exception e) {
                e.printStackTrace();
            }
        } else if (mimeType != null && message.getMimeType().contains("video")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_video_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else if (mimeType != null && message.getMimeType().contains("image")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_image_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else if (mimeType != null && message.getMimeType().contains("audio")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_audio_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_file_grey600_48dp);
            final  Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        }
        viewHolder.download_button.setOnClickListener(v -> openDownloadable(message));
    }

    private void showAPK(final Message message, final ViewHolder viewHolder) {
        final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_android_grey600_48dp);
        final Drawable drawable = DrawableCompat.wrap(icon);
        DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
        viewHolder.download_button.setText(activity.getString(R.string.open_file));
        viewHolder.download_button.setVisibility(View.VISIBLE);
    }

    private void showVCard(final Message message, ViewHolder viewHolder) {
        final  Drawable icon = activity.getResources().getDrawable(R.drawable.ic_account_card_details_grey600_48dp);
        final  Drawable drawable = DrawableCompat.wrap(icon);
        DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
        viewHolder.download_button.setText(activity.getString(R.string.open_file));
        viewHolder.download_button.setVisibility(View.VISIBLE);
    }

    private void displayRichLinkMessage(final ViewHolder viewHolder, final Message message, boolean darkBackground) {
        toggleWhisperInfo(viewHolder, message, true, darkBackground);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.download_button.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        String url;
        if (message.isWebUri()) {
            url = removeTrackingParameter(Uri.parse(message.getBody().trim())).toString();
        } else {
            url = removeTrackingParameter(Uri.parse(message.getWebUri())).toString();
        }
        final String link = replaceYoutube(activity.getApplicationContext(), url);
        Log.d(Config.LOGTAG, "Weburi body for preview: " + link);
        final boolean dataSaverDisabled = activity.xmppConnectionService.isDataSaverDisabled();
        viewHolder.richlinkview.setVisibility(mShowLinksInside ? View.VISIBLE : GONE);
        if (mShowLinksInside) {
            final int color = ThemeHelper.messageTextColor(activity);
            final float target = activity.getResources().getDimension(R.dimen.image_preview_width);
            final int scaledH;
            if (Math.max(100, 100) * metrics.density <= target) {
                scaledH = (int) (100 * metrics.density);
            } else if (Math.max(100, 100) <= target) {
                scaledH = 100;
            } else {
                scaledH = (int) (100 / ((double) 100 / target));
            }
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
            viewHolder.richlinkview.setLayoutParams(layoutParams);
            viewHolder.richlinkview.setMinimumHeight(scaledH);
            final String weburl;
            if (link.startsWith("http://") || link.startsWith("https://")) {
                weburl = removeTrailingBracket(link);
            } else {
                weburl = "http://" + removeTrailingBracket(link);
            }
            Log.d(Config.LOGTAG, "Weburi for preview: " + weburl);
            viewHolder.richlinkview.setLink(weburl, message.getUuid(), dataSaverDisabled, activity.xmppConnectionService, color, new RichPreview.ViewListener() {

                @Override
                public void onSuccess(boolean status) {
                }

                @Override
                public void onError(Exception e) {
                    e.printStackTrace();
                    viewHolder.richlinkview.setVisibility(GONE);
                }
            });
        }
    }

    private void displayLocationMessage(ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        viewHolder.audioPlayer.setVisibility(GONE);
        final String url = GeoHelper.MapPreviewUri(message, activity);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        if (mShowMapsInside) {
            showImages(mShowMapsInside, 0, false, false, viewHolder);

            imagePreviewLayout(500, 500, viewHolder.image);

            ViewGroup.LayoutParams params = viewHolder.image.getLayoutParams();
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(params.width, params.height);
            layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
            viewHolder.images.setLayoutParams(layoutParams);

            viewHolder.image.setOnClickListener(v -> showLocation(message));
            Glide.with(activity)
                    .load(Uri.parse(url))
                    .placeholder(R.drawable.ic_map_marker_grey600_48dp)
                    .error(R.drawable.ic_map_marker_grey600_48dp)
                    .into(viewHolder.image);
            viewHolder.download_button.setVisibility(GONE);
        } else {
            showImages(false, viewHolder);
            viewHolder.download_button.setVisibility(View.VISIBLE);
            viewHolder.download_button.setText(R.string.show_location);
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_map_marker_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setOnClickListener(v -> showLocation(message));
        }
    }

    private void displayAudioMessage(ViewHolder viewHolder, Message message, boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        final Resources res = activity.getResources();
        viewHolder.messageBody.setWidth((int) res.getDimension(R.dimen.audio_player_width));
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(GONE);
        final RelativeLayout audioPlayer = viewHolder.audioPlayer;
        audioPlayer.setVisibility(View.VISIBLE);
        AudioPlayer.ViewHolder.get(audioPlayer).setTheme(darkBackground);
        this.audioPlayer.init(audioPlayer, message);
    }

    private boolean showTitle(Message message) {
        boolean show = false;
        if (message.getFileParams().subject.length() != 0) {
            try {
                byte[] data = Base64.decode(message.getFileParams().subject, Base64.DEFAULT);
                show = (new String(data, "UTF-8").length() != 0);
            } catch (UnsupportedEncodingException e) {
                e.printStackTrace();
            }
        }
        return show;
    }

    private String getTitle(Message message) {
        if (message.getFileParams().subject.length() != 0) {
            try {
                byte[] data = Base64.decode(message.getFileParams().subject, Base64.DEFAULT);
                return new String(data, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                e.printStackTrace();
            }
        }
        return "";
    }

    private void displayMediaPreviewMessage(ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        viewHolder.download_button.setVisibility(View.GONE);
        viewHolder.audioPlayer.setVisibility(View.GONE);
        viewHolder.richlinkview.setVisibility(View.GONE);
        viewHolder.transfer.setVisibility(View.GONE);

        final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
        if (file != null && !file.exists() && !message.isFileDeleted()) {
            displayFilesystemMissingAttachment(viewHolder, message, darkBackground, type,
                    message.hasFileOnRemoteHost());
            return;
        }

        final String mime = file.getMimeType();
        final boolean isGif = mime != null && mime.equals("image/gif");
        final boolean isVideo = mime != null && mime.contains("video");
        final int mediaRuntime = message.getFileParams().runtime;

        FileParams params = message.getFileParams();
        int width = params.width > 0 ? params.width : 1920;
        int height = params.height > 0 ? params.height : 1080;

        imagePreviewLayout(width, height, viewHolder.image);

        ViewGroup.LayoutParams params_image = viewHolder.image.getLayoutParams();
        int scaledW = params_image.width;
        int scaledH = params_image.height;

        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(scaledW, scaledH);
        layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
        viewHolder.images.setLayoutParams(layoutParams);

        if (isGif && mPlayGifInside) {
            showImages(true, 0, true, isVideo, viewHolder);
            Log.d(Config.LOGTAG, "Gif Image file");
            final float gifScaleFactor = type == SENT ? 1.5f : 1.0f;
            final int maxGifWidth = Math.max(1, metrics.widthPixels - Math.round(96f * metrics.density));
            final int maxGifHeight = Math.max(1, Math.round(metrics.heightPixels * 0.70f));
            final int gifScaledW = Math.min(maxGifWidth, Math.round(scaledW * gifScaleFactor));
            final int gifScaledH = Math.min(maxGifHeight, Math.round(scaledH * gifScaleFactor));

            LinearLayout.LayoutParams gifLayoutParams = new LinearLayout.LayoutParams(gifScaledW, gifScaledH);
            gifLayoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
            viewHolder.images.setLayoutParams(gifLayoutParams);
            viewHolder.image.setLayoutParams(new RelativeLayout.LayoutParams(gifScaledW, gifScaledH));

            Glide.with(activity)
                    .load(file)
                    .override(gifScaledW, gifScaledH)
                    .centerInside() // Сохраняем пропорции без кадрирования
                    .into(viewHolder.image);
        } else {
            showImages(true, mediaRuntime, false, isVideo, viewHolder);

            Glide.with(activity)
                    .load(file)
                    .override(scaledW, scaledH)
                    .centerInside() // Сохраняем пропорции без кадрирования
                    .into(viewHolder.image);
        }

        viewHolder.image.setOnClickListener(v -> openDownloadable(message));
    }
    private void imagePreviewLayout(int w, int h, ImageView image) {
        final float target = activity.getResources().getDimension(R.dimen.image_preview_width);
        final int sourceWidth = w > 0 ? w : (int) target;
        final int sourceHeight = h > 0 ? h : (int) target;
        final int maxSourceSide = Math.max(sourceWidth, sourceHeight);
        final int scaledW;
        final int scaledH;

        if (maxSourceSide * metrics.density <= target) {
            scaledW = Math.round(sourceWidth * metrics.density);
            scaledH = Math.round(sourceHeight * metrics.density);
        } else if (maxSourceSide <= target) {
            scaledW = sourceWidth;
            scaledH = sourceHeight;
        } else {
            final float downscale = maxSourceSide / target;
            scaledW = Math.round(sourceWidth / downscale);
            scaledH = Math.round(sourceHeight / downscale);
        }

        final int maxWidth = Math.max(1, metrics.widthPixels - Math.round(96f * metrics.density));
        final int maxHeight = Math.max(1, Math.round(metrics.heightPixels * 0.70f));
        final float viewportScale = Math.min(1.0f, Math.min(maxWidth / (float) Math.max(1, scaledW), maxHeight / (float) Math.max(1, scaledH)));
        final int finalScaledW = Math.max(1, Math.round(scaledW * viewportScale));
        final int finalScaledH = Math.max(1, Math.round(scaledH * viewportScale));

        final RelativeLayout.LayoutParams layoutParams = new RelativeLayout.LayoutParams(finalScaledW, finalScaledH);
        image.setLayoutParams(layoutParams);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    }

    private void showImages(final boolean show, final ViewHolder viewHolder) {
        showImages(show, 0, false, false, viewHolder);
    }

    private void showImages(final boolean show, final int duration, final boolean isGif, final boolean isVideo, final ViewHolder viewHolder) {
        boolean hasDuration = duration > 0 && isVideo;
        if (show) {
            viewHolder.images.setVisibility(View.VISIBLE);
            viewHolder.image.setVisibility(View.VISIBLE);
            if (hasDuration) {
                viewHolder.mediaduration.setVisibility(View.VISIBLE);
                viewHolder.mediaduration.setText(formatTime(safeLongToInt(duration)));
            } else {
                viewHolder.mediaduration.setVisibility(GONE);
            }
            if (viewHolder.play_button != null) {
                viewHolder.play_button.setVisibility(isVideo ? View.VISIBLE : GONE);
            }
        } else {
            viewHolder.images.setVisibility(GONE);
            viewHolder.image.setVisibility(GONE);
            viewHolder.mediaduration.setVisibility(GONE);
            if (viewHolder.play_button != null) {
                viewHolder.play_button.setVisibility(GONE);
            }
        }
    }

    private void toggleWhisperInfo(ViewHolder viewHolder, final Message message,
                                   final boolean includeBody, final boolean darkBackground) {
        SpannableStringBuilder messageBody = new SpannableStringBuilder(replaceYoutube(activity.getApplicationContext(), message.getBody()));

        final String mimeType = message.getMimeType();
        if (mimeType != null && message.getMimeType().contains("audio")) {
            messageBody.clear();
            messageBody.append(getTitle(message));
        }
        Editable body;
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1);
        }
        final Conversational conversation = message.getConversation();
        final boolean isPersistentPm = conversation instanceof Conversation && ((Conversation) conversation).hasPermanentCounterpart();
        if (message.isPrivateMessage() && !isPersistentPm) {
            final String privateMarker;
            if (message.getStatus() <= Message.STATUS_RECEIVED) {
                privateMarker = activity.getString(R.string.private_message);
            } else {
                Jid cp = message.getCounterpart();
                privateMarker = activity.getString(R.string.private_message_to, Strings.nullToEmpty(cp == null ? null : cp.getResource()));
            }
            body = new SpannableStringBuilder(privateMarker);
            viewHolder.messageBody.setVisibility(View.VISIBLE);
            if (includeBody) {
                body.append("\n");
                body.append(messageBody);
            }
            body.setSpan(new ForegroundColorSpan(ThemeHelper.getMessageTextColorPrivate(activity)), 0, privateMarker.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            body.setSpan(new StyleSpan(Typeface.BOLD), 0, privateMarker.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            MyLinkify.addLinks(body, false);
            viewHolder.messageBody.setText(body);
            viewHolder.messageBody.setAutoLinkMask(0);
            viewHolder.messageBody.setTextIsSelectable(false);
            viewHolder.messageBody.setMovementMethod(ClickableMovementMethod.getInstance());
        } else {
            if (includeBody) {
                viewHolder.messageBody.setVisibility(View.VISIBLE);
                body = new SpannableStringBuilder(messageBody);
                MyLinkify.addLinks(body, false);
                viewHolder.messageBody.setText(body);
                viewHolder.messageBody.setAutoLinkMask(0);
                viewHolder.messageBody.setTextIsSelectable(false);
                viewHolder.messageBody.setMovementMethod(ClickableMovementMethod.getInstance());
            } else {
                viewHolder.messageBody.setVisibility(GONE);
            }
        }
    }

    private void loadMoreMessages(Conversation conversation) {
        conversation.setLastClearHistory(0, null);
        activity.xmppConnectionService.updateConversation(conversation);
        conversation.setHasMessagesLeftOnServer(true);
        conversation.setFirstMamReference(null);
        long timestamp = conversation.getLastMessageTransmitted().getTimestamp();
        if (timestamp == 0) {
            timestamp = System.currentTimeMillis();
        }
        conversation.messagesLoaded.set(true);
        final Conversation archive = activity.xmppConnectionService.findArchiveConversation(conversation);
        MessageArchiveService.Query query = activity.xmppConnectionService.getMessageArchiveService().query(conversation, archive, new MamReference(0), timestamp, false);
        if (query != null) {
            ToastCompat.makeText(activity, R.string.fetching_history_from_server, ToastCompat.LENGTH_LONG).show();
        } else {
            ToastCompat.makeText(activity, R.string.not_fetching_history_retention_period, ToastCompat.LENGTH_SHORT).show();
        }
    }

    @SuppressLint({"StringFormatInvalid", "ClickableViewAccessibility"})
    @Override
    public View getView(int position, View view, ViewGroup parent) {
        final Message message = getItem(position);
        final boolean omemoEncryption = message.getEncryption() == Message.ENCRYPTION_AXOLOTL;
        final boolean isInValidSession = message.isValidInSession() && (!omemoEncryption || message.isTrusted());
        final Conversational conversation = message.getConversation();
        final Account account = conversation.getAccount();
        final List<Element> commands = message.getCommands();
        final int type = getItemViewType(position);
        ViewHolder viewHolder;
        if (view == null) {
            viewHolder = new ViewHolder();
            switch (type) {
                case DATE_SEPARATOR:
                    view = activity.getLayoutInflater().inflate(R.layout.message_date_bubble, parent, false);
                    viewHolder.status_message = view.findViewById(R.id.status_message);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    break;
                case RTP_SESSION:
                    view = activity.getLayoutInflater().inflate(R.layout.message_rtp_session, parent, false);
                    viewHolder.status_message = view.findViewById(R.id.message_body);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    break;
                case WHITEBOARD:
                    view = activity.getLayoutInflater().inflate(R.layout.message_whiteboard, parent, false);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.status_message = view.findViewById(R.id.whiteboard_message);
                    viewHolder.username = view.findViewById(R.id.username);
                    viewHolder.time = view.findViewById(R.id.message_time);
                    viewHolder.whiteboard_open = view.findViewById(R.id.whiteboard_open);
                    break;
                case SENT:
                    view = activity.getLayoutInflater().inflate(R.layout.message_sent, parent, false);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    if (activity.xmppConnectionService != null && activity.xmppConnectionService.getBooleanPreference("show_less_avatars", R.bool.show_less_avatars)) {
                        view.findViewById(R.id.message_photo).setVisibility(GONE);
                    }
                    viewHolder.username = view.findViewById(R.id.username);
                    viewHolder.audioPlayer = view.findViewById(R.id.audio_player);
                    viewHolder.download_button = view.findViewById(R.id.download_button);
                    viewHolder.resend_button = view.findViewById(R.id.resend_button);
                    viewHolder.indicator = view.findViewById(R.id.security_indicator);
                    viewHolder.edit_indicator = view.findViewById(R.id.edit_indicator);
                    viewHolder.retract_indicator = view.findViewById(R.id.retract_indicator);
                    viewHolder.images = view.findViewById(R.id.images);
                    viewHolder.mediaduration = view.findViewById(R.id.media_duration);
                    viewHolder.play_button = view.findViewById(R.id.play_button);
                    viewHolder.image = view.findViewById(R.id.message_image);
                    viewHolder.richlinkview = view.findViewById(R.id.richLinkView);
                    if (activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body_collapsable);
                    } else if (!activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body);
                    }
                    viewHolder.fileDescription = view.findViewById(R.id.message_description);
                    viewHolder.user = view.findViewById(R.id.message_user);
                    viewHolder.time = view.findViewById(R.id.message_time);
                    viewHolder.subject = view.findViewById(R.id.message_subject);
//                    viewHolder.inReplyToBox = view.findViewById(R.id.in_reply_to_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    viewHolder.transfer = view.findViewById(R.id.transfer);
                    viewHolder.progressBar = view.findViewById(R.id.progressBar);
                    viewHolder.cancel_transfer = view.findViewById(R.id.cancel_transfer);
                    viewHolder.reactions = view.findViewById(R.id.reactions);
                    viewHolder.reaction_button = view.findViewById(R.id.reaction_button);
                    viewHolder.quick_responses = view.findViewById(R.id.quick_responses);
                    break;
                case RECEIVED:
                    view = activity.getLayoutInflater().inflate(R.layout.message_received, parent, false);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    if (message.getConversation().getMode() == Conversation.MODE_SINGLE && activity.xmppConnectionService.getBooleanPreference("show_less_avatars", R.bool.show_less_avatars)) {
                        view.findViewById(R.id.message_photo).setVisibility(GONE);
                    }
                    viewHolder.username = view.findViewById(R.id.username);
                    viewHolder.audioPlayer = view.findViewById(R.id.audio_player);
                    viewHolder.download_button = view.findViewById(R.id.download_button);
                    viewHolder.answer_button = view.findViewById(R.id.answer);
                    viewHolder.indicator = view.findViewById(R.id.security_indicator);
                    viewHolder.edit_indicator = view.findViewById(R.id.edit_indicator);
                    viewHolder.retract_indicator = view.findViewById(R.id.retract_indicator);
                    viewHolder.images = view.findViewById(R.id.images);
                    viewHolder.mediaduration = view.findViewById(R.id.media_duration);
                    viewHolder.play_button = view.findViewById(R.id.play_button);
                    viewHolder.image = view.findViewById(R.id.message_image);
                    viewHolder.richlinkview = view.findViewById(R.id.richLinkView);
                    if (activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body_collapsable);
                    } else if (!activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body);
                    }
                    viewHolder.fileDescription = view.findViewById(R.id.message_description);
                    viewHolder.user = view.findViewById(R.id.message_user);
                    viewHolder.time = view.findViewById(R.id.message_time);
                    viewHolder.subject = view.findViewById(R.id.message_subject);
//                    viewHolder.inReplyToBox = view.findViewById(R.id.in_reply_to_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    viewHolder.encryption = view.findViewById(R.id.message_encryption);
                    viewHolder.transfer = view.findViewById(R.id.transfer);
                    viewHolder.progressBar = view.findViewById(R.id.progressBar);
                    viewHolder.cancel_transfer = view.findViewById(R.id.cancel_transfer);
                    viewHolder.commands_list = view.findViewById(R.id.commands_list);
                    viewHolder.reactions = view.findViewById(R.id.reactions);
                    viewHolder.reaction_button = view.findViewById(R.id.reaction_button);
                    viewHolder.quick_responses = view.findViewById(R.id.quick_responses);
                    break;
                case STATUS:
                    view = activity.getLayoutInflater().inflate(R.layout.message_status, parent, false);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    viewHolder.status_message = view.findViewById(R.id.status_message);
                    viewHolder.load_more_messages = view.findViewById(R.id.load_more_messages);
                    break;
                default:
                    throw new AssertionError("Unknown view type");
            }
            view.setTag(viewHolder);
            if (viewHolder.contact_picture != null) {
                final ViewHolder currentHolder = viewHolder;
                final float[] downXY = new float[2];
                final int touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
                viewHolder.contact_picture.setOnTouchListener((v, event) -> {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            currentHolder.longPressHandled = false;
                            downXY[0] = event.getRawX();
                            downXY[1] = event.getRawY();
                            if (currentHolder.avatarLongPressRunnable != null
                                    && MessageAdapter.this.mOnContactPictureLongClickedListener != null) {
                                handler.postDelayed(currentHolder.avatarLongPressRunnable, 200);
                            }
                            return false;
                        case MotionEvent.ACTION_MOVE:
                            if (currentHolder.avatarLongPressRunnable != null
                                    && (Math.abs(event.getRawX() - downXY[0]) > touchSlop
                                    || Math.abs(event.getRawY() - downXY[1]) > touchSlop)) {
                                handler.removeCallbacks(currentHolder.avatarLongPressRunnable);
                            }
                            return false;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (currentHolder.avatarLongPressRunnable != null) {
                                handler.removeCallbacks(currentHolder.avatarLongPressRunnable);
                            }
                            return false;
                    }
                    return false;
                });
            }
        } else {
            viewHolder = (ViewHolder) view.getTag();
            if (viewHolder == null) {
                return view;
            }
        }

        if (viewHolder.avatarLongPressRunnable != null) {
            handler.removeCallbacks(viewHolder.avatarLongPressRunnable);
        }
        if (viewHolder.fileDescription != null) {
            // XEP-0385 <desc> carried by HTTP Upload / SIMS messages. Reset on every bind
            // because list views are recycled for unrelated messages.
            final String description = mShowHttpUploadDescription && message.isFileOrImage()
                    ? message.getFileParams().getDescription()
                    : null;
            final String body = message.getBody() == null ? "" : message.getBody().trim();
            final boolean showDescription = description != null
                    && !description.trim().isEmpty()
                    && !description.trim().equals(body)
                    && !isTechnicalFileDescription(description, message);
            if (showDescription) {
                viewHolder.fileDescription.setVisibility(View.VISIBLE);
                viewHolder.fileDescription.setText(description.trim());
            } else {
                viewHolder.fileDescription.setVisibility(GONE);
            }
        }
        final Message boundMessage = message;
        viewHolder.avatarLongPressRunnable = () -> {
            if (!viewHolder.contact_picture.isAttachedToWindow()) {
                return;
            }
            viewHolder.longPressHandled = true;
            if (MessageAdapter.this.mOnContactPictureLongClickedListener != null) {
                MessageAdapter.this.mOnContactPictureLongClickedListener.onContactPictureLongClicked(viewHolder.contact_picture, boundMessage);
            }
        };

        boolean darkBackground = activity.isDarkTheme();
        if (viewHolder.fileDescription != null && viewHolder.fileDescription.getVisibility() == View.VISIBLE) {
            viewHolder.fileDescription.setTextColor(ThemeHelper.getMessageTextColor(activity, darkBackground, false));
        }

        if (type == DATE_SEPARATOR) {
            if (UIHelper.today(message.getTimeSent())) {
                viewHolder.status_message.setText(R.string.today);
            } else if (UIHelper.yesterday(message.getTimeSent())) {
                viewHolder.status_message.setText(R.string.yesterday);
            } else {
                viewHolder.status_message.setText(DateUtils.formatDateTime(activity, message.getTimeSent(), DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR));
            }
            viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
            viewHolder.message_box.setBackgroundResource(darkBackground ? R.drawable.date_bubble_dark : R.drawable.date_bubble);
            int date_bubble_color = ColorUtils.setAlphaComponent(StyledAttributes.getColor(activity, R.attr.text_Color_Main), 50); //set alpha to date_bubble
            activity.setBubbleColor(viewHolder.message_box, (date_bubble_color), -1); // themed color
            return view;
        } else if (type == RTP_SESSION) {
            final boolean isDarkTheme = activity.isDarkTheme();
            final boolean received = message.getStatus() <= Message.STATUS_RECEIVED;
            final String formattedTime = UIHelper.readableTimeDifferenceFull(activity, message.getMergedTimeSent());
            final RtpSessionStatus rtpSessionStatus = RtpSessionStatus.of(message.getBody());
            final long duration = rtpSessionStatus.duration;
            if (received) {
                if (duration > 0) {
                    viewHolder.status_message.setText(activity.getString(R.string.incoming_call_duration_timestamp, TimeFrameUtils.resolve(activity, duration), UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                } else if (rtpSessionStatus.successful) {
                    viewHolder.status_message.setText(R.string.incoming_call);
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                } else {
                    viewHolder.status_message.setText(activity.getString(R.string.missed_call_timestamp, UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getMissedCallTextColor(activity, darkBackground));
                }
            } else {
                if (duration > 0) {
                    viewHolder.status_message.setText(activity.getString(R.string.outgoing_call_duration_timestamp, TimeFrameUtils.resolve(activity, duration), UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                } else {
                    viewHolder.status_message.setText(activity.getString(R.string.outgoing_call_timestamp, UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                }
            }
            viewHolder.indicatorReceived.setImageResource(RtpSessionStatus.getDrawable(received, rtpSessionStatus.successful, isDarkTheme));
            viewHolder.message_box.setBackgroundResource(darkBackground ? R.drawable.date_bubble_dark : R.drawable.date_bubble);
            int date_bubble_color = ColorUtils.setAlphaComponent(StyledAttributes.getColor(activity, R.attr.text_Color_Main), 50); //set alpha to date bubble
            activity.setBubbleColor(viewHolder.message_box, (date_bubble_color), -1); //themed color
            return view;
        } else if (type == WHITEBOARD) {
            final boolean received = message.getStatus() <= Message.STATUS_RECEIVED;
            // Theme the bubble exactly like a normal received/sent message so it matches the app theme.
            viewHolder.message_box.setBackgroundResource(received
                    ? R.drawable.message_bubble_received_light
                    : R.drawable.message_bubble_sent);
            activity.setBubbleColor(viewHolder.message_box,
                    StyledAttributes.getColor(activity,
                            received ? R.attr.color_bubble_light : R.attr.color_bubble_dark),
                    getBubbleOutlineColor());
            viewHolder.status_message.setText(activity.getString(
                    received ? R.string.whiteboard_chat_notice : R.string.whiteboard_chat_notice_self));
            viewHolder.time.setText(UIHelper.readableTimeDifferenceFull(activity, message.getMergedTimeSent()));
            // In a MUC show who started the board (like any group message); 1:1 shows the avatar.
            final boolean muc = conversation.getMode() == Conversation.MODE_MULTI
                    && !((Conversation) conversation).hasPermanentCounterpart();
            if (received && muc) {
                viewHolder.contact_picture.setVisibility(View.GONE);
                viewHolder.username.setVisibility(View.VISIBLE);
                viewHolder.username.setText(UIHelper.getColoredUsername(activity.xmppConnectionService, message));
            } else {
                viewHolder.username.setVisibility(View.GONE);
                viewHolder.contact_picture.setVisibility(received ? View.VISIBLE : View.GONE);
                if (received) {
                    AvatarWorkerTask.loadAvatar(message, viewHolder.contact_picture, R.dimen.avatar);
                }
            }
            final Jid peer = message.getCounterpart() != null
                    ? message.getCounterpart()
                    : conversation.getJid();
            viewHolder.whiteboard_open.setOnClickListener(v -> {
                if (account == null || peer == null) {
                    return;
                }
                activity.startActivity(WhiteboardActivity.create(
                        activity,
                        account.getJid().asBareJid().toEscapedString(),
                        peer.asBareJid().toEscapedString()));
            });
            return view;
        } else if (type == STATUS) {
            final String bodyText = message.getBody();
            if ("LOAD_MORE".equals(bodyText)) {
                viewHolder.status_message.setVisibility(GONE);
                viewHolder.contact_picture.setVisibility(GONE);
                viewHolder.load_more_messages.setVisibility(View.VISIBLE);
                viewHolder.load_more_messages.setOnClickListener(v -> loadMoreMessages((Conversation) message.getConversation()));
            } else {
                final boolean isJoined = bodyText != null && bodyText.startsWith("MUC_JOINED:");
                final boolean isLeft = bodyText != null && bodyText.startsWith("MUC_LEFT:");
                final boolean isRole = bodyText != null && bodyText.startsWith("MUC_ROLE:");
                final boolean isAffiliation = bodyText != null && bodyText.startsWith("MUC_AFFILIATION:");
                final boolean isRoleAffiliation = bodyText != null && bodyText.startsWith("MUC_ROLE_AFFILIATION:");
                final boolean isJoinLeave = isJoined || isLeft;
                final boolean isMucStatus = isRole || isAffiliation || isRoleAffiliation;
                if (conversation.getMode() == Conversation.MODE_MULTI && !((Conversation) conversation).hasPermanentCounterpart()) {
                    final boolean hide;
                    if (isJoinLeave) {
                        hide = !mShowJoinLeave;
                    } else if (isMucStatus) {
                        hide = !mShowMucStatusMessages;
                    } else {
                        hide = false;
                    }
                    if (hide) {
                        view.setVisibility(GONE);
                        view.setLayoutParams(new ListView.LayoutParams(0, 1));
                        return view;
                    }
                }
                view.setVisibility(View.VISIBLE);
                view.setLayoutParams(new ListView.LayoutParams(ListView.LayoutParams.MATCH_PARENT, ListView.LayoutParams.WRAP_CONTENT));
                viewHolder.status_message.setVisibility(View.VISIBLE);
                viewHolder.load_more_messages.setVisibility(GONE);
                final String displayBody;
                if (isJoined) {
                    displayBody = bodyText.substring(11);
                } else if (isLeft) {
                    displayBody = bodyText.substring(9);
                } else if (bodyText.startsWith("MUC_ROLE:")) {
                    displayBody = bodyText.substring(9);
                } else if (bodyText.startsWith("MUC_AFFILIATION:")) {
                    displayBody = bodyText.substring(16);
                } else if (bodyText.startsWith("MUC_ROLE_AFFILIATION:")) {
                    displayBody = bodyText.substring(21);
                } else if (bodyText.startsWith("MUC_NICK:")) {
                    displayBody = bodyText.substring(9);
                } else if (bodyText.startsWith("MUC_KICKED:")) {
                    displayBody = bodyText.substring(11);
                } else if (bodyText.startsWith("MUC_BANNED:")) {
                    displayBody = bodyText.substring(11);
                } else {
                    displayBody = bodyText;
                }
                if (mLargeFontForMucStatus && conversation.getMode() == Conversation.MODE_MULTI) {
                    SpannableStringBuilder builder = new SpannableStringBuilder(displayBody);
                    builder.setSpan(new RelativeSizeSpan(1.5f), 0, builder.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    viewHolder.status_message.setText(builder);
                } else {
                    viewHolder.status_message.setText(displayBody);
                }
                viewHolder.contact_picture.setVisibility(GONE);
            }
            return view;
        } else {
            AvatarWorkerTask.loadAvatar(message, viewHolder.contact_picture, R.dimen.avatar);
        }

        resetClickListener(viewHolder.message_box, viewHolder.messageBody);

        final boolean[] swipeInProgress = {false};
        final float[] maxSwipeProgress = {0f};
        final boolean[] thresholdReached = {false};
        final View.OnClickListener messageContextClickListener = v -> {
            if (swipeInProgress[0] || maxSwipeProgress[0] > 0f) {
                swipeInProgress[0] = false;
                maxSwipeProgress[0] = 0f;
                return;
            }
            if (mConversationFragment != null) {
                mConversationFragment.showMessageContextMenu(v, message);
            } else if (MessageAdapter.this.mOnMessageBoxClickedListener != null) {
                MessageAdapter.this.mOnMessageBoxClickedListener.onContactPictureClicked(message);
            }
        };
        view.setOnClickListener(messageContextClickListener);
        viewHolder.message_box.setOnClickListener(messageContextClickListener);
        viewHolder.messageBody.setOnClickListener(messageContextClickListener);

        final View.OnLongClickListener messageContextLongClickListener = v -> {
            if (mConversationFragment != null) {
                return mConversationFragment.showMessageContextMenu(v, message);
            }
            return false;
        };
        view.setOnLongClickListener(messageContextLongClickListener);
        viewHolder.message_box.setOnLongClickListener(messageContextLongClickListener);
        viewHolder.messageBody.setOnLongClickListener(messageContextLongClickListener);

        viewHolder.contact_picture.setOnClickListener(v -> {
            if (viewHolder.longPressHandled) {
                viewHolder.longPressHandled = false;
                return;
            }
            if (MessageAdapter.this.mOnContactPictureClickedListener != null) {
                MessageAdapter.this.mOnContactPictureClickedListener.onContactPictureClicked(message);
            }
        });




        SwipeLayout swipeLayout = view.findViewById(R.id.layout_swipe);
        swipeLayout.setOnClickListener(messageContextClickListener);
        swipeLayout.setOnLongClickListener(messageContextLongClickListener);

        ViewGroup bottomWrapper = view.findViewById(R.id.bottom_wrapper);
        ImageView swipeArrow = view.findViewById(R.id.swipe_arrow);

        swipeLayout.setShowMode(SwipeLayout.ShowMode.PullOut);

        swipeLayout.addDrag(SwipeLayout.DragEdge.Right, bottomWrapper);

        swipeLayout.addSwipeListener(new SwipeLayout.SwipeListener() {
            @Override
            public void onClose(SwipeLayout layout) {
                swipeLayout.refreshDrawableState();
                swipeLayout.clearAnimation();
                swipeArrow.setVisibility(View.GONE);
                swipeInProgress[0] = false;
                maxSwipeProgress[0] = 0f;
                thresholdReached[0] = false;
            }

            @Override
            public void onUpdate(SwipeLayout layout, int leftOffset, int topOffset) {
                float absOffset = Math.abs((float) leftOffset);
                float progress = absOffset / Math.max(1, layout.getWidth());
                swipeInProgress[0] = progress > 0.03f;
                maxSwipeProgress[0] = Math.max(maxSwipeProgress[0], progress);

                if (swipeInProgress[0] && swipeArrow.getVisibility() != View.VISIBLE) {
                    swipeArrow.setVisibility(View.VISIBLE);
                }

                float threshold = 64 * layout.getContext().getResources().getDisplayMetrics().density;
                if (absOffset >= threshold) {
                    if (!thresholdReached[0]) {
                        swipeLayout.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        thresholdReached[0] = true;
                    }
                    swipeArrow.setAlpha(1.0f);
                    swipeArrow.setScaleX(1.2f);
                    swipeArrow.setScaleY(1.2f);
                } else {
                    thresholdReached[0] = false;
                    swipeArrow.setAlpha(Math.min(1.0f, absOffset / threshold));
                    swipeArrow.setScaleX(1.0f);
                    swipeArrow.setScaleY(1.0f);
                }
            }

            @Override
            public void onStartOpen(SwipeLayout layout) {
                swipeLayout.setClickToClose(true);
                swipeArrow.setVisibility(View.VISIBLE);
                swipeArrow.setAlpha(0.5f);
                swipeInProgress[0] = true;
            }

            @Override
            public void onOpen(SwipeLayout layout) {
                swipeLayout.refreshDrawableState();
                swipeArrow.setAlpha(1f);
            }

            @Override
            public void onStartClose(SwipeLayout layout) {
            }

            @Override
            public void onHandRelease(SwipeLayout layout, float xvel, float yvel) {
                swipeLayout.refreshDrawableState();
                if (thresholdReached[0] && mOnMessageBoxSwipedListener != null) {
                    mOnMessageBoxSwipedListener.onContactPictureClicked(message);
                }
                swipeLayout.close(true);
                swipeArrow.setVisibility(View.GONE);
                swipeInProgress[0] = false;
                maxSwipeProgress[0] = 0f;
                thresholdReached[0] = false;
            }
        });

        final Transferable transferable = message.getTransferable();
        final boolean unInitiatedButKnownSize = MessageUtils.unInitiatedButKnownSize(message);

        final boolean muted = message.getStatus() == Message.STATUS_RECEIVED && conversation.getMode() == Conversation.MODE_MULTI && !((Conversation) conversation).hasPermanentCounterpart() && activity.xmppConnectionService.isMucUserMuted(new MucOptions.User(null, conversation.getJid(), message.getOccupantId(), null, null));
        if (muted) {
            // Muted MUC participant
            displayInfoMessage(viewHolder, "Muted", darkBackground, message);
        } else if (unInitiatedButKnownSize || message.isFileDeleted() || (transferable != null && transferable.getStatus() != Transferable.STATUS_UPLOADING)) {
            if (unInitiatedButKnownSize || (message.isMessageDeleted() && message.getModerated() == null)  || transferable != null && transferable.getStatus() == Transferable.STATUS_OFFER) {
                displayDownloadableMessage(viewHolder, message, activity.getString(R.string.download_x_file, UIHelper.getFileDescriptionString(activity, message)), darkBackground, type);
            } else if (transferable != null && transferable.getStatus() == Transferable.STATUS_OFFER_CHECK_FILESIZE) {
                displayDownloadableMessage(viewHolder, message, activity.getString(R.string.check_x_filesize, UIHelper.getFileDescriptionString(activity, message)), darkBackground, type);
            } else {
                /* todo why should we mark a file as deleted? --> causing strange side effects
                if (!activity.xmppConnectionService.getFileBackend().getFile(message).exists() && !message.isFileDeleted()) {
                    new Thread(new markFileDeletedFinisher(message, activity)).start();
                    displayInfoMessage(viewHolder, FileAccessDiagnostics.getMessage(activity, file), darkBackground, message);
                }*/
                if (message.isFileDeleted() && message.hasFileOnRemoteHost()) {
                    displayDownloadableMessage(viewHolder, message, activity.getString(R.string.download_again_x_file, UIHelper.getFileDescriptionString(activity, message)), darkBackground, type);
                } else {
                    if (checkFileExistence(message, view, viewHolder)) {
                        new Thread(new markFileExistingFinisher(message, activity)).start();
                    }
                    displayInfoMessage(viewHolder, UIHelper.getMessagePreview(activity.xmppConnectionService, message).first, darkBackground, message);
                }
            }
        } else if (message.isFileOrImage() && message.getEncryption() != Message.ENCRYPTION_PGP && message.getEncryption() != Message.ENCRYPTION_DECRYPTION_FAILED) {
            final String fileMimeType = message.getMimeType();
            final boolean imageOrVideoPreview = fileMimeType != null && (fileMimeType.startsWith("image/") || fileMimeType.startsWith("video/"));
            if (message.getFileParams().width > 0 && message.getFileParams().height > 0 && imageOrVideoPreview) {
                displayMediaPreviewMessage(viewHolder, message, darkBackground, type);
            } else if (message.getFileParams().runtime > 0 && (message.getFileParams().width == 0 && message.getFileParams().height == 0)) {
                displayAudioMessage(viewHolder, message, darkBackground, type);
            } else {
                displayOpenableMessage(viewHolder, message, darkBackground, type);
            }
        } else if (message.getEncryption() == Message.ENCRYPTION_PGP) {
            if (account.isPgpDecryptionServiceConnected()) {
                if (conversation instanceof Conversation && !account.hasPendingPgpIntent((Conversation) conversation)) {
                    displayInfoMessage(viewHolder, activity.getString(R.string.message_decrypting), darkBackground, message);
                } else {
                    displayInfoMessage(viewHolder, activity.getString(R.string.pgp_message), darkBackground, message);
                }
            } else {
                displayInfoMessage(viewHolder, activity.getString(R.string.install_openkeychain), darkBackground, message);
                viewHolder.message_box.setOnClickListener(this::promptOpenKeychainInstall);
                viewHolder.messageBody.setOnClickListener(this::promptOpenKeychainInstall);
            }
        } else if (message.getEncryption() == Message.ENCRYPTION_DECRYPTION_FAILED) {
            displayInfoMessage(viewHolder, activity.getString(R.string.decryption_failed), darkBackground, message);
        } else if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE) {
            displayInfoMessage(viewHolder, activity.getString(R.string.not_encrypted_for_this_device), darkBackground, message);
        } else if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL_FAILED) {
            displayInfoMessage(viewHolder, activity.getString(R.string.omemo_decryption_failed), darkBackground, message);
        } else {
            if (message.isGeoUri()) {
                displayLocationMessage(viewHolder, message, darkBackground, type);
            } else if (isMucLink(message, account)) {
                displayXmppMessage(viewHolder, message.getBody().trim(), account);
            } else if (message.treatAsDownloadable()) {
                try {
                    final URI uri = message.getOob();
                    displayDownloadableMessage(viewHolder,
                            message,
                            activity.getString(R.string.check_x_filesize_on_host,
                                    UIHelper.getFileDescriptionString(activity, message),
                                    uri.getHost()),
                            darkBackground, type);
                } catch (Exception e) {
                    displayDownloadableMessage(viewHolder,
                            message,
                            activity.getString(R.string.check_x_filesize,
                                    UIHelper.getFileDescriptionString(activity, message)),
                            darkBackground, type);
                }
            } else if (message.bodyIsOnlyEmojis() && (message.getType() != Message.TYPE_PRIVATE || (conversation instanceof Conversation && ((Conversation) conversation).hasPermanentCounterpart()))) {
                displayEmojiMessage(viewHolder, getSpannableBody(message), darkBackground);
            } else {
                displayTextMessage(viewHolder, message, darkBackground, type);
            }
        }

        if (type == RECEIVED) {
            if (!muted && commands != null && conversation instanceof Conversation) {
                CommandButtonAdapter adapter = new CommandButtonAdapter(activity);
                adapter.addAll(commands);
                viewHolder.commands_list.setAdapter(adapter);
                viewHolder.commands_list.setVisibility(View.VISIBLE);
                viewHolder.commands_list.setOnItemClickListener((p, v, pos, id) -> {
                    final Element command = adapter.getItem(pos);
                    activity.startCommand(conversation.getAccount(), command.getAttributeAsJid("jid"), command.getAttribute("node"));
                });
            } else {
                // It's unclear if we can set this to null...
                ListAdapter adapter = viewHolder.commands_list.getAdapter();
                if (adapter instanceof ArrayAdapter) {
                    ((ArrayAdapter<?>) adapter).clear();
                }
                viewHolder.commands_list.setVisibility(GONE);
                viewHolder.commands_list.setOnItemClickListener(null);
            }
            viewHolder.answer_button.setVisibility(GONE);
            if (isInValidSession) {
                setBubbleBackgroundColor(viewHolder.message_box, type, message.isPrivateMessage(), isInValidSession, message);
                viewHolder.encryption.setVisibility(GONE);
                viewHolder.encryption.setTextColor(ThemeHelper.getMessageTextColor(activity, darkBackground, false));
            } else {
                setBubbleBackgroundColor(viewHolder.message_box, type, message.isPrivateMessage(), isInValidSession, message);
                viewHolder.encryption.setVisibility(View.VISIBLE);
                viewHolder.encryption.setTextColor(ThemeHelper.getWarningTextColor(activity, darkBackground));
                if (omemoEncryption && !message.isTrusted()) {
                    viewHolder.encryption.setText(R.string.not_trusted);
                } else {
                    viewHolder.encryption.setText(CryptoHelper.encryptionTypeToText(message.getEncryption()));
                }
            }
        }
        if (type == RECEIVED || type == SENT) {
            String subject = message.getSubject();
            if (subject == null && message.getThread() != null) {
                final var thread = ((Conversation) message.getConversation()).getThread(message.getThread().getContent());
                if (thread != null) subject = thread.getSubject();
            }
            if (muted || subject == null) {
                viewHolder.subject.setVisibility(View.GONE);
            } else {
                viewHolder.subject.setVisibility(View.VISIBLE);
                viewHolder.subject.setText(subject);
            }

//            else {
//                viewHolder.inReplyToBox.setVisibility(View.VISIBLE);
//                viewHolder.inReplyTo.setText(UIHelper.getMessageDisplayName(message.getInReplyTo()));
//                viewHolder.inReplyTo.setOnClickListener((v) -> mConversationFragment.jumpTo(message.getInReplyTo()));
//                setBubbleBackgroundColor(viewHolder.inReplyTo, type, message.isPrivateMessage(), isInValidSession);
//            }
        }

        if (type == SENT) {
            setBubbleBackgroundColor(viewHolder.message_box, type, message.isPrivateMessage(), isInValidSession, message);
        }
        displayStatus(viewHolder, message, type, darkBackground);
        bindReactions(viewHolder, message, type);
        bindQuickResponses(viewHolder, message, position);
        return view;
    }

    private static class markFileExistingFinisher implements Runnable {
        private final Message message;
        private final WeakReference<XmppActivity> activityReference;

        private markFileExistingFinisher(Message message, XmppActivity activity) {
            this.message = message;
            this.activityReference = new WeakReference<>(activity);
        }

        @Override
        public void run() {
            final XmppActivity activity = activityReference.get();
            if (activity == null) {
                return;
            }
            activity.runOnUiThread(
                    () -> {
                        Log.d(Config.LOGTAG, "Found and restored orphaned file " + message.getRelativeFilePath());
                        message.setFileDeleted(false);
                        activity.xmppConnectionService.updateMessage(message, false);
                        activity.xmppConnectionService.updateConversation((Conversation) message.getConversation());
                    });
        }
    }

    private static class markFileDeletedFinisher implements Runnable {
        private final Message message;
        private final WeakReference<XmppActivity> activityReference;

        private markFileDeletedFinisher(Message message, XmppActivity activity) {
            this.message = message;
            this.activityReference = new WeakReference<>(activity);
        }

        @Override
        public void run() {
            final XmppActivity activity = activityReference.get();
            if (activity == null) {
                return;
            }
            activity.runOnUiThread(
                    () -> {
                        Log.d(Config.LOGTAG, "Mark file deleted " + message.getRelativeFilePath());
                        message.setFileDeleted(true);
                        activity.xmppConnectionService.updateMessage(message, false);
                        activity.xmppConnectionService.updateConversation((Conversation) message.getConversation());
                    });
        }
    }

    private boolean checkFileExistence(Message message, View view, ViewHolder viewHolder) {
        final Rect scrollBounds = new Rect();
        view.getHitRect(scrollBounds);
        if (message.isFileDeleted() && viewHolder.messageBody.getLocalVisibleRect(scrollBounds)) {
            return activity.xmppConnectionService.getFileBackend().getFile(message).exists();
        } else {
            return false;
        }
    }

    private void promptOpenKeychainInstall(View view) {
        activity.showInstallPgpDialog();
    }

    public FileBackend getFileBackend() {
        return activity.xmppConnectionService.getFileBackend();
    }

    public void stopAudioPlayer() {
        audioPlayer.stop();
    }

    public void unregisterListenerInAudioPlayer() {
        audioPlayer.unregisterListener();
    }

    public void startStopPending() {
        audioPlayer.startStopPending();
    }

    public void openDownloadable(Message message) {
        if (Compatibility.runsThirtyThree() && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
            ConversationFragment.registerPendingMessage(activity, message);
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO}, ConversationsActivity.REQUEST_OPEN_MESSAGE);
            return;
        } else if (!Compatibility.runsThirtyThree() && ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ConversationFragment.registerPendingMessage(activity, message);
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, ConversationsActivity.REQUEST_OPEN_MESSAGE);
            return;
        }
        final FileBackend fileBackend = activity.xmppConnectionService.getFileBackend();
        DownloadableFile file = fileBackend.getFile(message);
        if (!file.exists()) {
            final String originalName = message.getFileParams() != null && message.getFileParams().getName() != null ? message.getFileParams().getName() : null;
            final DownloadableFile downloadFile = fileBackend.getFileForAutoDownload(message, originalName);
            if (downloadFile.exists()) {
                file = downloadFile;
            }
        }
        ViewUtil.view(activity, file);
    }

    private void showLocation(Message message) {
        for (Intent intent : GeoHelper.createGeoIntentsFromMessage(this.getContext(), message)) {
            if (intent.resolveActivity(getContext().getPackageManager()) != null) {
                getContext().startActivity(intent);
                activity.overridePendingTransition(R.animator.fade_in, R.animator.fade_out);
                return;
            }
        }
    }

    public void updatePreferences() {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(activity);
        this.mIndicateReceived = p.getBoolean("indicate_received", activity.getResources().getBoolean(R.bool.indicate_received));
        this.mPlayGifInside = p.getBoolean(PLAY_GIF_INSIDE, activity.getResources().getBoolean(R.bool.play_gif_inside));
        this.mShowLinksInside = p.getBoolean(SHOW_LINKS_INSIDE, activity.getResources().getBoolean(R.bool.show_links_inside));
        this.mShowMapsInside = p.getBoolean(SHOW_MAPS_INSIDE, activity.getResources().getBoolean(R.bool.show_maps_inside));
        this.mShowHttpUploadDescription = p.getBoolean(SHOW_HTTP_UPLOAD_DESCRIPTION, activity.getResources().getBoolean(R.bool.show_http_upload_description));
        this.mLargeFontForMucStatus = p.getBoolean("large_font_for_muc_status", activity.getResources().getBoolean(R.bool.large_font_for_muc_status));
        this.mShowMucStatusMessages = p.getBoolean("show_muc_status_messages", activity.getResources().getBoolean(R.bool.show_muc_status_messages));
        this.mShowJoinLeave = p.getBoolean("show_join_leave", activity.getResources().getBoolean(R.bool.show_join_leave));
        SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(activity);
        this.readmarkervalue = sharedPref.getString("readmarker_style", "blue_readmarkers");
    }

    public void setHighlightedTerm(List<String> terms) {
        this.highlightedTerm = terms == null ? null : StylingHelper.filterHighlightedWords(terms);
    }

    public void setConversationFragment(ConversationFragment frag) {
        mConversationFragment = frag;
    }



    public void quoteText(String text, String user) {
        if (mConversationFragment != null) mConversationFragment.quoteText(text, null);
    }

    public interface OnContactPictureClicked {
        void onContactPictureClicked(Message message);
    }

    public interface OnContactPictureLongClicked {
        void onContactPictureLongClicked(View v, Message message);
    }

    public interface OnInlineImageLongClicked {
        boolean onInlineImageLongClicked(Cid cid);
    }


    private static class ViewHolder {

        public Button load_more_messages;
        public ImageView edit_indicator;
        public ImageView retract_indicator;
        public RelativeLayout audioPlayer;
        public RelativeLayout images;
        protected LinearLayout message_box;
        protected Button download_button;
        protected Button resend_button;
        protected Button whiteboard_open;
        protected ImageButton answer_button;
        protected ImageView image;
        protected ImageView play_button;
        protected TextView mediaduration;
        protected RichLinkView richlinkview;
        protected ImageView indicator;
        protected ImageView indicatorReceived;
        protected TextView time;
        protected TextView subject;
        //        protected TextView inReplyTo;
//        protected LinearLayout inReplyToBox;
        protected TextView messageBody;
        protected TextView fileDescription;
        protected TextView user;
        protected TextView username;
        protected ImageView contact_picture;
        protected Runnable avatarLongPressRunnable;
        protected boolean longPressHandled;
        protected TextView status_message;
        protected TextView encryption;
        protected ListView commands_list;
        protected RelativeLayout transfer;
        protected ProgressBar progressBar;
        protected ImageButton cancel_transfer;
        protected FlowLayout reactions;
        protected ImageButton reaction_button;
        protected FlowLayout quick_responses;
    }

    private boolean mentionsMe(final Message message) {
        if (message == null || message.getStatus() != Message.STATUS_RECEIVED) {
            return false;
        }
        if (message.isPrivateMessage() || message.isAttention()) {
            return true;
        }
        final String body = message.getBody();
        if (body == null || body.isEmpty()) {
            return false;
        }
        final Conversational conversation = message.getConversation();
        if (conversation instanceof Conversation) {
            final Conversation muc = (Conversation) conversation;
            final String nick = muc.getMucOptions().getActualNick();
            if (nick != null && !nick.isEmpty() && NotificationService.generateNickHighlightPattern(nick).matcher(body).find()) {
                return true;
            }
            final String name = muc.getMucOptions().getActualName();
            if (name != null && !name.isEmpty() && NotificationService.generateNickHighlightPattern(name).matcher(body).find()) {
                return true;
            }
        }
        // Guard against the account-less window described in AGENTS.md.
        final Account account = conversation == null ? null : conversation.getAccount();
        if (account != null) {
            final String jid = account.getJid().asBareJid().toString();
            if (!jid.isEmpty() && NotificationService.generateNickHighlightPattern(jid).matcher(body).find()) {
                return true;
            }
            final String local = account.getJid().getLocal();
            if (local != null && !local.isEmpty() && NotificationService.generateNickHighlightPattern(local).matcher(body).find()) {
                return true;
            }
        }
        return false;
    }

    private int getBubbleOutlineColor() {
        final int outline = StyledAttributes.getColor(activity, R.attr.color_bubble_outline);
        return outline == Color.TRANSPARENT ? -1 : outline;
    }

    public void setBubbleBackgroundColor(final View viewHolder, final int type,
                                         final boolean isPrivateMessage, final boolean isInValidSession,
                                         final Message message) {
        final int outline = getBubbleOutlineColor();
        if (type == RECEIVED) {
            // Psi-im highlights only incoming messages that address me. Other palettes
            // leave color_bubble_mention transparent, so their bubbles are untouched.
            final int mentionColor = StyledAttributes.getColor(activity, R.attr.color_bubble_mention);
            final boolean highlightMention = mentionColor != Color.TRANSPARENT && mentionsMe(message);
            final int borderColor = StyledAttributes.getColor(activity, R.attr.color_bubble_border);
            final int border = highlightMention && borderColor != Color.TRANSPARENT ? borderColor : outline;
            if (isInValidSession) {
                viewHolder.setBackgroundResource(R.drawable.message_bubble_received_light);
                activity.setBubbleColor(viewHolder,
                        highlightMention ? mentionColor : StyledAttributes.getColor(activity, R.attr.color_bubble_light),
                        border);
            } else {
                viewHolder.setBackgroundResource(R.drawable.message_bubble_received_warning);
                activity.setBubbleColor(viewHolder, StyledAttributes.getColor(activity, R.attr.color_bubble_warning), border);
            }
        }

        if (type == SENT) {
            viewHolder.setBackgroundResource(R.drawable.message_bubble_sent);
            activity.setBubbleColor(viewHolder, StyledAttributes.getColor(activity, R.attr.color_bubble_dark), outline);
        }
    }

    public void setInputBubbleBackgroundColor(final View viewHolder,
                                              final boolean isPrivateMessage) {
        viewHolder.setBackgroundResource(R.drawable.input_bubble_light);
        activity.setBubbleColor(viewHolder, StyledAttributes.getColor(activity, R.attr.color_bubble_dark), -1);
    }

    class ThumbnailTask extends AsyncTask<DownloadableFile, Void, Drawable[]> {
        @Override
        protected Drawable[] doInBackground(DownloadableFile... params) {
            if (isCancelled()) return null;

            Drawable[] d = new Drawable[params.length];
            for (int i = 0; i < params.length; i++) {
                try {
                    d[i] = activity.xmppConnectionService.getFileBackend().getThumbnail(params[i], activity.getResources(), (int) (metrics.density * 288), false);
                } catch (final IOException e) {
                    d[i] = null;
                }
            }

            return d;
        }

        @Override
        protected void onPostExecute(final Drawable[] d) {
            if (isCancelled()) return;
            activity.xmppConnectionService.updateConversationUi();
        }
    }
}
