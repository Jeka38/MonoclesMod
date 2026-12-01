package eu.siacs.conversations.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;

import androidx.appcompat.widget.Toolbar;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.databinding.DataBindingUtil;

import com.google.android.material.tabs.TabLayout;
import com.google.common.collect.Collections2;
import com.google.common.collect.Ordering;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import eu.siacs.conversations.R;
import eu.siacs.conversations.databinding.ActivityMucUsersBinding;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.MucOptions;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.ui.adapter.UserAdapter;
import eu.siacs.conversations.ui.util.MucDetailsContextMenuHelper;
import eu.siacs.conversations.xmpp.Jid;
import me.drakeet.support.toast.ToastCompat;

public class MucUsersActivity extends XmppActivity implements XmppConnectionService.OnMucRosterUpdate, XmppConnectionService.OnAffiliationChanged, MenuItem.OnActionExpandListener, TextWatcher {

    public static final String EXTRA_UUID = "uuid";
    public static final String EXTRA_MANAGE_MODE = "manage_mode";
    public static final String EXTRA_INITIAL_TAB = "initial_tab";

    private ActivityMucUsersBinding binding;
    private UserAdapter userAdapter;

    private Conversation mConversation = null;

    private EditText mSearchEditText;

    private ArrayList<MucOptions.User> allUsers = new ArrayList<>();
    private final Set<String> collapsedSections = new HashSet<>();

    private enum Tab {
        OCCUPANTS(R.string.participants),
        OWNERS(R.string.owner),
        ADMINS(R.string.admin),
        MODERATORS(R.string.moderator),
        MEMBERS(R.string.member),
        OUTCASTS(R.string.outcast);

        final int resId;

        Tab(int resId) {
            this.resId = resId;
        }
    }

    private Tab mSelectedTab = Tab.OCCUPANTS;
    private boolean mManageMode = false;
    private String mInitialTabName = null;
    private boolean mSingleListMode = false;

    @Override
    protected void refreshUiReal() {
    }

    @Override
    protected void onBackendConnected() {
        final Intent intent = getIntent();
        final String uuid = intent == null ? null : intent.getStringExtra(EXTRA_UUID);
        if (uuid != null) {
            mConversation = xmppConnectionService.findConversationByUuid(uuid);
            if (mConversation != null) {
                xmppConnectionService.fetchConferenceMembers(mConversation);
                updateTabsVisibility();
                updateFabVisibility();
            }
        }
        loadAndSubmitUsers();
    }


    private void loadAndSubmitUsers() {
        if (mConversation != null) {
            allUsers = mConversation.getMucOptions().getUsers(true, true);
            submitFilteredList(mSearchEditText != null ? mSearchEditText.getText().toString() : null);
        }
    }

    private void submitFilteredList(final String search) {
        List<MucOptions.User> filteredUsers = new ArrayList<>(allUsers);

        switch (mSelectedTab) {
            case OCCUPANTS:
                filteredUsers.removeIf(user -> !user.isOnline());
                break;
            case OWNERS:
                filteredUsers.removeIf(user -> user.getAffiliation() != MucOptions.Affiliation.OWNER);
                break;
            case ADMINS:
                filteredUsers.removeIf(user -> user.getAffiliation() != MucOptions.Affiliation.ADMIN);
                break;
            case MODERATORS:
                filteredUsers.removeIf(user -> user.getRole() != MucOptions.Role.MODERATOR);
                break;
            case MEMBERS:
                filteredUsers.removeIf(user -> user.getAffiliation() != MucOptions.Affiliation.MEMBER);
                break;
            case OUTCASTS:
                filteredUsers.removeIf(user -> user.getAffiliation() != MucOptions.Affiliation.OUTCAST);
                break;
        }

        final boolean searching = !TextUtils.isEmpty(search);
        if (searching) {
            final String needle = search.toLowerCase(Locale.getDefault());
            filteredUsers = new ArrayList<>(Collections2.filter(filteredUsers, user -> {
                final String name = user.getName();
                final Contact contact = user.getContact();
                final String nick = user.getNick();
                return (name != null && name.toLowerCase(Locale.getDefault()).contains(needle))
                        || (nick != null && nick.toLowerCase(Locale.getDefault()).contains(needle))
                        || (contact != null && contact.getDisplayName().toLowerCase(Locale.getDefault()).contains(needle));
            }));
        }

        final List<MucOptions.User> sorted = Ordering.natural().immutableSortedCopy(filteredUsers);
        final List<Object> items = new ArrayList<>();
        if (mSelectedTab == Tab.OCCUPANTS) {
            final List<MucOptions.User> owners = new ArrayList<>();
            final List<MucOptions.User> admins = new ArrayList<>();
            final List<MucOptions.User> members = new ArrayList<>();
            final List<MucOptions.User> unregistered = new ArrayList<>();
            for (MucOptions.User user : sorted) {
                final MucOptions.Affiliation affiliation = user.getAffiliation();
                if (affiliation == MucOptions.Affiliation.OWNER) {
                    owners.add(user);
                } else if (affiliation == MucOptions.Affiliation.ADMIN) {
                    admins.add(user);
                } else if (affiliation == MucOptions.Affiliation.MEMBER) {
                    members.add(user);
                } else {
                    // Affiliation NONE (and OUTCAST in the rare case it is online) means the
                    // occupant has no persistent membership in the room.
                    unregistered.add(user);
                }
            }
            addSection(items, "owners", R.string.owner, owners, searching);
            addSection(items, "admins", R.string.admin, admins, searching);
            addSection(items, "members", R.string.member, members, searching);
            addSection(items, "unregistered", R.string.unregistered, unregistered, searching);
        } else {
            items.addAll(sorted);
        }
        userAdapter.submitList(items);
    }

    private void addSection(List<Object> items, String key, int labelResId, List<MucOptions.User> users, boolean searching) {
        if (users.isEmpty()) {
            return;
        }
        final boolean collapsed = !searching && collapsedSections.contains(key);
        items.add(new UserAdapter.SectionHeader(key, labelResId, users.size(), collapsed));
        if (!collapsed) {
            items.addAll(users);
        }
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        return super.onOptionsItemSelected(item);
    }



    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        if (!MucDetailsContextMenuHelper.onContextItemSelected(item, userAdapter.getSelectedUser(), this, null, mManageMode || mSelectedTab != Tab.OCCUPANTS)) {
            return super.onContextItemSelected(item);
        }
        return true;
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Intent intent = getIntent();
        mManageMode = intent != null && intent.getBooleanExtra(EXTRA_MANAGE_MODE, false);
        mInitialTabName = intent == null ? null : intent.getStringExtra(EXTRA_INITIAL_TAB);
        mSingleListMode = mManageMode && mInitialTabName != null;
        binding = DataBindingUtil.setContentView(this, R.layout.activity_muc_users);
        setSupportActionBar((Toolbar) binding.toolbar.getRoot());
        configureActionBar(getSupportActionBar(), true);
        setTitle(R.string.group_chat_members);
        this.userAdapter = new UserAdapter(getPreferences().getBoolean("advanced_muc_mode", false));
        this.userAdapter.setOnSectionHeaderClickListener(key -> {
            if (collapsedSections.contains(key)) {
                collapsedSections.remove(key);
            } else {
                collapsedSections.add(key);
            }
            loadAndSubmitUsers();
        });
        binding.list.setAdapter(this.userAdapter);

        if (mManageMode) {
            if (mSingleListMode) {
                mSelectedTab = parseInitialTabOrDefault();
                setTitleForCurrentList();
                binding.tabLayout.setVisibility(View.GONE);
            } else {
                for (Tab tab : Tab.values()) {
                    if (tab == Tab.OCCUPANTS || tab == Tab.MODERATORS) {
                        continue;
                    }
                    binding.tabLayout.addTab(binding.tabLayout.newTab().setTag(tab).setText(tab.resId));
                }
            }
        } else {
            mSelectedTab = Tab.OCCUPANTS;
            setTitleForCurrentList();
            binding.tabLayout.setVisibility(View.GONE);
        }

        if (mManageMode && !mSingleListMode) {
            binding.tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
                @Override
                public void onTabSelected(TabLayout.Tab tab) {
                    final Object tag = tab.getTag();
                    mSelectedTab = tag instanceof Tab ? (Tab) tag : Tab.MEMBERS;
                    setTitleForCurrentList();
                    userAdapter.setAffiliationList(true);
                    updateFabVisibility();
                    loadAndSubmitUsers();
                }

                @Override
                public void onTabUnselected(TabLayout.Tab tab) {
                }

                @Override
                public void onTabReselected(TabLayout.Tab tab) {
                }
            });

            selectInitialManageTab();
            binding.fab.setOnClickListener(v -> showAddJidDialog());
            binding.list.setOnTouchListener(new OnSwipeTouchListener(this) {
                @Override
                public void onSwipeLeft() {
                    selectAdjacentTab(1);
                }

                @Override
                public void onSwipeRight() {
                    selectAdjacentTab(-1);
                }
            });
        } else if (mManageMode) {
            binding.fab.setOnClickListener(v -> showAddJidDialog());
            userAdapter.setAffiliationList(true);
            updateFabVisibility();
        } else {
            binding.fab.hide();
        }

    }

    private void setTitleForCurrentList() {
        switch (mSelectedTab) {
            case OWNERS:
                setTitle(R.string.owner);
                break;
            case ADMINS:
                setTitle(R.string.admin);
                break;
            case MEMBERS:
                setTitle(R.string.member);
                break;
            case OUTCASTS:
                setTitle(R.string.outcast);
                break;
            default:
                setTitle(R.string.group_chat_members);
                break;
        }
    }

    private Tab parseInitialTabOrDefault() {
        if (mInitialTabName != null) {
            try {
                final Tab initialTab = Tab.valueOf(mInitialTabName);
                if (initialTab != Tab.OCCUPANTS && initialTab != Tab.MODERATORS) {
                    return initialTab;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return Tab.MEMBERS;
    }

    private void selectInitialManageTab() {
        final Tab requested = parseInitialTabOrDefault();
        for (int i = 0; i < binding.tabLayout.getTabCount(); ++i) {
            final TabLayout.Tab tab = binding.tabLayout.getTabAt(i);
            if (tab == null) {
                continue;
            }
            final Object tag = tab.getTag();
            if (requested != null && tag == requested) {
                tab.select();
                return;
            }
        }
        final TabLayout.Tab firstTab = binding.tabLayout.getTabAt(0);
        if (firstTab != null) {
            firstTab.select();
        }
    }

    private void updateTabsVisibility() {
        if (mConversation == null) {
            binding.tabLayout.setVisibility(View.GONE);
            return;
        }
        final MucOptions.Affiliation affiliation = mConversation.getMucOptions().getSelf().getAffiliation();
        if (mManageMode) {
            if (affiliation.ranks(MucOptions.Affiliation.ADMIN)) {
                binding.tabLayout.setVisibility(mSingleListMode ? View.GONE : View.VISIBLE);
            } else {
                finish();
            }
            return;
        }
        binding.tabLayout.setVisibility(View.GONE);
        mSelectedTab = Tab.OCCUPANTS;
        userAdapter.setAffiliationList(false);
    }

    private void updateFabVisibility() {
        if (mConversation == null) {
            binding.fab.hide();
            return;
        }
        final MucOptions.Affiliation affiliation = mConversation.getMucOptions().getSelf().getAffiliation();
        boolean canManage = false;
        switch (mSelectedTab) {
            case OWNERS:
            case ADMINS:
                canManage = affiliation == MucOptions.Affiliation.OWNER;
                break;
            case MODERATORS:
                canManage = false;
                break;
            case MEMBERS:
            case OUTCASTS:
                canManage = affiliation.ranks(MucOptions.Affiliation.ADMIN);
                break;
            default:
                canManage = false;
                break;
        }
        if (canManage) {
            binding.fab.show();
        } else {
            binding.fab.hide();
        }
    }

    private void showAddJidDialog() {
        final EditText input = new EditText(this);
        input.setHint(R.string.account_settings_jabber_id);
        new AlertDialog.Builder(this)
                .setTitle(R.string.add)
                .setView(input)
                .setPositiveButton(R.string.add, (dialog, which) -> {
                    final String jidString = input.getText().toString().trim();
                    try {
                        final Jid jid = Jid.of(jidString);
                        MucOptions.Affiliation affiliation = MucOptions.Affiliation.NONE;
                        switch (mSelectedTab) {
                            case OWNERS: affiliation = MucOptions.Affiliation.OWNER; break;
                            case ADMINS: affiliation = MucOptions.Affiliation.ADMIN; break;
                            case MEMBERS: affiliation = MucOptions.Affiliation.MEMBER; break;
                            case OUTCASTS: affiliation = MucOptions.Affiliation.OUTCAST; break;
                        }
                        if (affiliation != MucOptions.Affiliation.NONE) {
                            xmppConnectionService.changeAffiliationInConference(mConversation, jid, affiliation, this);
                        } else if (mSelectedTab == Tab.MODERATORS) {
                            xmppConnectionService.changeRoleInConference(mConversation, jid.toString(), MucOptions.Role.MODERATOR);
                        }
                    } catch (IllegalArgumentException e) {
                        displayToast(getString(R.string.invalid_jid));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void selectAdjacentTab(final int direction) {
        final int nextPosition = binding.tabLayout.getSelectedTabPosition() + direction;
        if (nextPosition < 0 || nextPosition >= binding.tabLayout.getTabCount()) {
            return;
        }
        final TabLayout.Tab nextTab = binding.tabLayout.getTabAt(nextPosition);
        if (nextTab != null) {
            nextTab.select();
        }
    }

    private static abstract class OnSwipeTouchListener implements View.OnTouchListener {

        private static final int SWIPE_THRESHOLD = 100;
        private static final int SWIPE_VELOCITY_THRESHOLD = 100;
        private final GestureDetector gestureDetector;

        OnSwipeTouchListener(Context context) {
            gestureDetector = new GestureDetector(context, new GestureListener());
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            return gestureDetector.onTouchEvent(event);
        }

        public void onSwipeRight() {}

        public void onSwipeLeft() {}

        private final class GestureListener extends GestureDetector.SimpleOnGestureListener {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) {
                    return false;
                }
                final float diffX = e2.getX() - e1.getX();
                final float diffY = e2.getY() - e1.getY();
                if (Math.abs(diffX) > Math.abs(diffY)
                        && Math.abs(diffX) > SWIPE_THRESHOLD
                        && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                    if (diffX > 0) {
                        onSwipeRight();
                    } else {
                        onSwipeLeft();
                    }
                    return true;
                }
                return false;
            }
        }
    }

    @Override
    public void onMucRosterUpdate() {
        updateTabsVisibility();
        updateFabVisibility();
        loadAndSubmitUsers();
    }

    private void displayToast(final String msg) {
        runOnUiThread(() -> ToastCompat.makeText(this, msg, ToastCompat.LENGTH_SHORT).show());
    }

    @Override
    public void onAffiliationChangedSuccessful(Jid jid) {
        loadAndSubmitUsers();
    }

    @Override
    public void onAffiliationChangeFailed(Jid jid, int resId) {
        displayToast(getString(resId, jid.asBareJid().toString()));
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.muc_users_activity, menu);

        final MenuItem menuSearchView = menu.findItem(R.id.action_search);
        final View mSearchView = menuSearchView.getActionView();
        mSearchEditText = mSearchView.findViewById(R.id.search_field);
        mSearchEditText.addTextChangedListener(this);
        mSearchEditText.setHint(R.string.search_participants);
        menuSearchView.setOnActionExpandListener(this);

        return true;
    }



    @Override
    public boolean onMenuItemActionExpand(MenuItem item) {
        mSearchEditText.post(() -> {
            mSearchEditText.requestFocus();
            final InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(mSearchEditText, InputMethodManager.SHOW_IMPLICIT);
        });
        return true;
    }

    @Override
    public boolean onMenuItemActionCollapse(MenuItem item) {
        final InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(mSearchEditText.getWindowToken(), InputMethodManager.HIDE_IMPLICIT_ONLY);
        mSearchEditText.setText("");
        submitFilteredList("");
        return true;
    }

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {

    }

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {

    }

    @Override
    public void afterTextChanged(Editable s) {
        submitFilteredList(s.toString());
    }
}