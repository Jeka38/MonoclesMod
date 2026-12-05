package eu.siacs.conversations.ui.util;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import eu.siacs.conversations.R;
import eu.siacs.conversations.services.XmppConnectionService;

/**
 * Confirmation dialog for an incoming conference invitation (XEP-0045 mediated invite or a {@code
 * jabber:x:conference} direct invite).
 *
 * <p>Joining used to happen silently as soon as the stanza arrived, which also created an auto-join
 * bookmark without asking. The dialog now lets the user accept, decline, and decide whether the room
 * should be stored as a bookmark.
 */
public final class MucInvitationDialog {

    private MucInvitationDialog() {
    }

    /**
     * Queues an invitation on the activity's UI thread. Invitations can arrive in bursts (for
     * example right after a reconnect), so they are shown one after another.
     */
    public static void show(
            final Activity activity,
            final XmppConnectionService service,
            final XmppConnectionService.PendingMucInvitation invitation) {
        activity.runOnUiThread(() -> showOnUiThread(activity, service, Collections.singletonList(invitation)));
    }

    public static void showAll(
            final Activity activity,
            final XmppConnectionService service,
            final List<XmppConnectionService.PendingMucInvitation> invitations) {
        activity.runOnUiThread(() -> showOnUiThread(activity, service, invitations));
    }

    private static void showOnUiThread(
            final Activity activity,
            final XmppConnectionService service,
            final List<XmppConnectionService.PendingMucInvitation> invitations) {
        if (activity.isFinishing() || activity.isDestroyed() || invitations.isEmpty()) {
            return;
        }
        final List<XmppConnectionService.PendingMucInvitation> remaining = new ArrayList<>(invitations);
        showNext(activity, service, remaining);
    }

    private static void showNext(
            final Activity activity,
            final XmppConnectionService service,
            final List<XmppConnectionService.PendingMucInvitation> remaining) {
        if (remaining.isEmpty() || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        final XmppConnectionService.PendingMucInvitation invitation = remaining.remove(0);
        final View view = LayoutInflater.from(activity).inflate(R.layout.dialog_muc_invitation, null, false);
        final TextView message = view.findViewById(R.id.invitation_message);
        final TextView reason = view.findViewById(R.id.invitation_reason);
        final MaterialSwitch bookmark = view.findViewById(R.id.add_bookmark);
        final MaterialSwitch autoJoin = view.findViewById(R.id.auto_join);
        // The labels live next to the switches, so visibility is toggled on the whole row.
        final View autoJoinRow = view.findViewById(R.id.auto_join_row);

        final String from = invitation.inviter == null
                ? activity.getString(R.string.a_user)
                : invitation.inviter.asBareJid().toEscapedString();
        message.setText(activity.getString(
                R.string.got_invitation_from, from, invitation.room.asBareJid().toEscapedString()));
        if (invitation.reason != null && !invitation.reason.trim().isEmpty()) {
            reason.setVisibility(View.VISIBLE);
            reason.setText(invitation.reason.trim());
        } else {
            reason.setVisibility(View.GONE);
        }
        // Bookmark switch: off when the room is new, on and locked when it already is bookmarked.
        final eu.siacs.conversations.entities.Bookmark existingBookmark =
                invitation.account == null ? null : invitation.account.getBookmark(invitation.room);
        bookmark.setChecked(existingBookmark != null);
        bookmark.setEnabled(existingBookmark == null);
        // Auto-join only makes sense together with the bookmark, so it follows that switch. For an
        // existing bookmark its current value is shown and can be changed.
        autoJoin.setChecked(existingBookmark != null && existingBookmark.autojoin());
        autoJoin.setEnabled(bookmark.isChecked());
        autoJoinRow.setVisibility(bookmark.isChecked() ? View.VISIBLE : View.GONE);
        bookmark.setOnCheckedChangeListener((buttonView, isChecked) -> {
            autoJoinRow.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            autoJoin.setEnabled(isChecked);
            if (!isChecked) {
                autoJoin.setChecked(false);
            }
        });

        final boolean[] answered = {false};
        new AlertDialog.Builder(activity)
                .setTitle(R.string.muc_invitation_title)
                .setView(view)
                .setPositiveButton(R.string.join, (dialog, which) -> {
                    answered[0] = true;
                    service.acceptMucInvitation(invitation, bookmark.isChecked(), autoJoin.isChecked());
                })
                .setNegativeButton(R.string.muc_invitation_decline, (dialog, which) -> {
                    answered[0] = true;
                    service.declineMucInvitation(invitation);
                })
                .setOnDismissListener(dialog -> {
                    if (answered[0]) {
                        // Only open the next dialog once this one has fully gone away.
                        showNext(activity, service, remaining);
                    } else {
                        // Dismissing without a choice (back button) keeps the invitation queued so
                        // the dialog comes back the next time the app is opened.
                        service.requeueMucInvitation(invitation);
                    }
                })
                .show();
    }
}
