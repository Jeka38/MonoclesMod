package eu.siacs.conversations.ui.adapter;

import android.app.PendingIntent;
import android.content.Context;
import android.content.IntentSender;
import android.graphics.drawable.Drawable;
import android.content.SharedPreferences;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.databinding.DataBindingUtil;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import org.openintents.openpgp.util.OpenPgpUtils;
import java.util.ArrayList;
import java.util.List;

import eu.siacs.conversations.R;
import eu.siacs.conversations.crypto.PgpEngine;
import eu.siacs.conversations.databinding.ContactUserBinding;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.MucOptions;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.ui.SettingsActivity;
import eu.siacs.conversations.ui.XmppActivity;
import eu.siacs.conversations.ui.util.AvatarWorkerTask;
import eu.siacs.conversations.ui.util.ClientIconUtils;
import eu.siacs.conversations.ui.util.MucDetailsContextMenuHelper;
import eu.siacs.conversations.utils.Compatibility;
import eu.siacs.conversations.xmpp.Jid;
import android.preference.PreferenceManager;

public class UserAdapter extends ListAdapter<Object, RecyclerView.ViewHolder> implements View.OnCreateContextMenuListener {

    private static final int TYPE_USER = 0;
    private static final int TYPE_HEADER = 1;

    public static class SectionHeader {
        public final String key;
        public final int labelResId;
        public final int count;
        public boolean collapsed;

        public SectionHeader(String key, int labelResId, int count, boolean collapsed) {
            this.key = key;
            this.labelResId = labelResId;
            this.count = count;
            this.collapsed = collapsed;
        }
    }

    public static final DiffUtil.ItemCallback<MucOptions.User> USER_DIFF = new DiffUtil.ItemCallback<MucOptions.User>() {
        @Override
        public boolean areItemsTheSame(@NonNull MucOptions.User a, @NonNull MucOptions.User b) {
            final Jid fullA = a.getFullJid();
            final Jid fullB = b.getFullJid();
            final Jid realA = a.getRealJid();
            final Jid realB = b.getRealJid();
            if (fullA != null && fullB != null) {
                return fullA.equals(fullB);
            } else if (realA != null && realB != null) {
                return realA.equals(realB);
            } else {
                return false;
            }
        }

        @Override
        public boolean areContentsTheSame(@NonNull MucOptions.User a, @NonNull MucOptions.User b) {
            return a.equals(b);
        }
    };

    static final DiffUtil.ItemCallback<Object> DIFF = new DiffUtil.ItemCallback<Object>() {
        @Override
        public boolean areItemsTheSame(@NonNull Object a, @NonNull Object b) {
            if (a instanceof SectionHeader && b instanceof SectionHeader) {
                return ((SectionHeader) a).key.equals(((SectionHeader) b).key);
            }
            if (a instanceof MucOptions.User && b instanceof MucOptions.User) {
                final MucOptions.User ua = (MucOptions.User) a;
                final MucOptions.User ub = (MucOptions.User) b;
                final Jid fullA = ua.getFullJid();
                final Jid fullB = ub.getFullJid();
                final Jid realA = ua.getRealJid();
                final Jid realB = ub.getRealJid();
                if (fullA != null && fullB != null) {
                    return fullA.equals(fullB);
                } else if (realA != null && realB != null) {
                    return realA.equals(realB);
                } else {
                    return false;
                }
            }
            return false;
        }

        @Override
        public boolean areContentsTheSame(@NonNull Object a, @NonNull Object b) {
            if (a instanceof SectionHeader && b instanceof SectionHeader) {
                final SectionHeader ha = (SectionHeader) a;
                final SectionHeader hb = (SectionHeader) b;
                return ha.key.equals(hb.key) && ha.labelResId == hb.labelResId && ha.count == hb.count && ha.collapsed == hb.collapsed;
            }
            if (a instanceof MucOptions.User && b instanceof MucOptions.User) {
                return a.equals(b);
            }
            return false;
        }
    };
    private final boolean advancedMode;
    private MucOptions.User selectedUser = null;
    private OnSectionHeaderClickListener onSectionHeaderClickListener = null;

    public interface OnSectionHeaderClickListener {
        void onSectionHeaderClicked(String key);
    }

    public void setOnSectionHeaderClickListener(OnSectionHeaderClickListener listener) {
        this.onSectionHeaderClickListener = listener;
    }

    public UserAdapter(final boolean advancedMode) {
        super(DIFF);
        this.advancedMode = advancedMode;
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position) instanceof SectionHeader ? TYPE_HEADER : TYPE_USER;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup viewGroup, int viewType) {
        final LayoutInflater inflater = LayoutInflater.from(viewGroup.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderViewHolder(inflater.inflate(R.layout.muc_user_header, viewGroup, false));
        }
        return new ViewHolder(DataBindingUtil.inflate(inflater, R.layout.contact_user, viewGroup, false));
    }

    private boolean isAffiliationList = false;

    public void setAffiliationList(boolean affiliationList) {
        if (isAffiliationList != affiliationList) {
            isAffiliationList = affiliationList;
            notifyDataSetChanged();
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        final Object item = getItem(position);
        if (holder instanceof HeaderViewHolder && item instanceof SectionHeader) {
            bindHeader((HeaderViewHolder) holder, (SectionHeader) item);
            return;
        }
        if (holder instanceof ViewHolder && item instanceof MucOptions.User) {
            bindUser((ViewHolder) holder, (MucOptions.User) item);
        }
    }

    private void bindHeader(HeaderViewHolder holder, SectionHeader header) {
        final Context context = holder.itemView.getContext();
        final String label = context.getString(header.labelResId);
        holder.title.setText(label + " (" + header.count + ")");
        holder.indicator.setImageResource(header.collapsed ? R.drawable.ic_expand_more_black_24dp : R.drawable.ic_expand_less_black_24dp);
        holder.itemView.setOnClickListener(v -> {
            if (onSectionHeaderClickListener != null) {
                onSectionHeaderClickListener.onSectionHeaderClicked(header.key);
            }
        });
    }

    private void bindUser(ViewHolder viewHolder, MucOptions.User user) {
        AvatarWorkerTask.loadAvatar(user, viewHolder.binding.contactPhoto, R.dimen.avatar_on_details_screen_size);
        viewHolder.binding.getRoot().setOnClickListener(v -> {
            final XmppActivity activity = XmppActivity.find(v);
            if (activity != null) {
                if (isAffiliationList) {
                    selectedUser = user;
                    v.showContextMenu();
                } else {
                    final String nick = user.getNick();
                    activity.highlightInMuc(user.getConversation(), nick != null ? nick : user.getComparableName());
                }
            }
        });
        viewHolder.binding.getRoot().setTag(user);
        viewHolder.binding.getRoot().setOnCreateContextMenuListener((menu, v, menuInfo) -> onCreateContextMenu(menu, v, menuInfo, isAffiliationList));
        viewHolder.binding.getRoot().setOnLongClickListener(v -> {
            selectedUser = user;
            return false;
        });
        // A MUC nick is the resourcepart of the occupant JID and may legally contain '@'.
        // Show it verbatim — stripping everything before '@' truncated real nicks.
        String name = user.getNick();
        if (name == null || name.isEmpty()) {
            final Contact contact = user.getContact();
            if (contact != null) {
                name = contact.getDisplayName();
            } else if (user.getRealJid() != null) {
                name = user.getRealJid().asBareJid().toEscapedString();
            }
        }
        viewHolder.binding.contactDisplayName.setText(name == null ? "" : name);
        if (isAffiliationList && user.getRealJid() != null) {
            viewHolder.binding.contactJid.setText(user.getRealJid().asBareJid().toEscapedString());
            viewHolder.binding.contactJid.setVisibility(View.VISIBLE);
        } else {
            viewHolder.binding.contactJid.setVisibility(View.GONE);
            viewHolder.binding.contactJid.setText("");
        }
        if (advancedMode && user.getPgpKeyId() != 0) {
            viewHolder.binding.key.setVisibility(View.VISIBLE);
            viewHolder.binding.key.setOnClickListener(v -> {
                final XmppActivity activity = XmppActivity.find(v);
                final XmppConnectionService service = activity == null ? null : activity.xmppConnectionService;
                final PgpEngine pgpEngine = service == null ? null : service.getPgpEngine();
                if (pgpEngine != null) {
                    PendingIntent intent = pgpEngine.getIntentForKey(user.getPgpKeyId());
                    if (intent != null) {
                        try {
                            activity.startIntentSenderForResult(intent.getIntentSender(), 0, null, 0, 0, 0, Compatibility.pgpStartIntentSenderOptions());
                        } catch (IntentSender.SendIntentException ignored) {

                        }
                    }
                }
            });
            viewHolder.binding.key.setText(OpenPgpUtils.convertKeyIdToHex(user.getPgpKeyId()));
        } else {
            viewHolder.binding.key.setVisibility(View.GONE);
        }

        viewHolder.binding.tags.setVisibility(View.VISIBLE);
        viewHolder.binding.tags.removeAllViewsInLayout();
        for (MucOptions.Hat hat : user.getHats()) {
            TextView tv = (TextView) LayoutInflater.from(viewHolder.binding.getRoot().getContext()).inflate(R.layout.list_item_tag, viewHolder.binding.tags, false);
            tv.setText(hat.toString());
            Drawable unwrappedDrawable = AppCompatResources.getDrawable(tv.getContext(), R.drawable.rounded_tag);
            Drawable wrappedDrawable = DrawableCompat.wrap(unwrappedDrawable);
            DrawableCompat.setTint(wrappedDrawable, hat.getColor());
            tv.setBackgroundResource(R.drawable.rounded_tag);
            viewHolder.binding.tags.addView(tv);
        }
        // Domain-only entries (e.g. a banned server in the "Blocked" list) get a tag of their
        // own so they are not mistaken for regular users.
        if (user.isDomain()) {
            TextView tv = (TextView) LayoutInflater.from(viewHolder.binding.getRoot().getContext()).inflate(R.layout.list_item_tag, viewHolder.binding.tags, false);
            tv.setText(viewHolder.binding.getRoot().getContext().getString(R.string.muc_server));
            tv.setBackgroundResource(R.drawable.rounded_tag);
            viewHolder.binding.tags.addView(tv);
        }

        if (viewHolder.binding.tags.getChildCount() < 1) {
            viewHolder.binding.contactJid.setVisibility(View.VISIBLE);
            viewHolder.binding.tags.setVisibility(View.GONE);
        }
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(viewHolder.binding.getRoot().getContext());
        final boolean showClientIcons = preferences.getBoolean(SettingsActivity.SHOW_CLIENT_ICONS, viewHolder.binding.getRoot().getResources().getBoolean(R.bool.show_client_icons));
        final XmppActivity activity = XmppActivity.find(viewHolder.binding.getRoot());
        final XmppConnectionService service = activity == null ? null : activity.xmppConnectionService;
        if (showClientIcons && user.isOnline() && user.getSoftwareVersion() == null && service != null && user.getFullJid() != null) {
            service.fetchVersion(user.getAccount(), user.getFullJid());
        }
        // Client icon is rendered below the user's tags; the client version is not shown in the
        // participants list.
        final boolean applied = showClientIcons && ClientIconUtils.applyMucUserClientIcon(viewHolder.binding.clientIcon, user);
        viewHolder.binding.clientInfo.setVisibility(applied ? View.VISIBLE : View.GONE);
    }

    public MucOptions.User getSelectedUser() {
        return selectedUser;
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
        onCreateContextMenu(menu, v, menuInfo, false);
    }

    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo, boolean isAffiliationList) {
        MucDetailsContextMenuHelper.onCreateContextMenu(menu, v, isAffiliationList);
    }

    protected static class HeaderViewHolder extends RecyclerView.ViewHolder {
        public final TextView title;
        public final android.widget.ImageView indicator;

        private HeaderViewHolder(View itemView) {
            super(itemView);
            this.title = itemView.findViewById(R.id.header_text);
            this.indicator = itemView.findViewById(R.id.header_indicator);
        }
    }

    protected static class ViewHolder extends RecyclerView.ViewHolder {

        public final ContactUserBinding binding;

        private ViewHolder(ContactUserBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
