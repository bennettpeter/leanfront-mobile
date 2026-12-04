package org.mythtv.lfmobile.ui.settings;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuProvider;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceDataStore;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import org.mythtv.lfmobile.MainActivity;
import org.mythtv.lfmobile.MainActivityModel;
import org.mythtv.lfmobile.MyApplication;
import org.mythtv.lfmobile.R;
import org.mythtv.lfmobile.data.BackendCache;
import org.mythtv.lfmobile.data.Settings;

public class SettingsFragment extends PreferenceFragmentCompat implements MainActivity.MyFragment
{

    public static boolean isActive = false;
    private boolean reloadDB;
    private MenuProvider menuProvider;

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        PreferenceManager manager = getPreferenceManager();
        manager.setPreferenceDataStore(new PreferenceDataStore() {
            @Override
            public void putString(String key, @Nullable String value) {
                SharedPreferences.Editor editor = Settings.getEditor();
                Settings.putString(editor, key, value);
                editor.commit();
            }

            @Override
            public void putInt(String key, int value) {
                SharedPreferences.Editor editor = Settings.getEditor();
                Settings.putString(editor, key, String.valueOf(value));
                editor.commit();
            }

            @Override
            public void putFloat(String key, float value) {
                SharedPreferences.Editor editor = Settings.getEditor();
                Settings.putString(editor, key, String.valueOf(value));
                editor.commit();
            }

            @Override
            public boolean getBoolean(String key, boolean defValue) {
                return Settings.getBoolean(key);
            }

            @Override
            public void putBoolean(String key, boolean value) {
                SharedPreferences.Editor editor = Settings.getEditor();
                Settings.putString(editor, key, String.valueOf(value));
                editor.commit();
            }

            @Override
            public String getString(String key, @Nullable String defValue) {
                return Settings.getString(key);
            }

            @Override
            public int getInt(String key, int defValue) {
                return Settings.getInt(key);
            }

            @Override
            public float getFloat(String key, float defValue) {
                return Settings.getFloat(key);
            }
        });
        setPreferencesFromResource(R.xml.preferences,null);
        BackendCache bCache = BackendCache.getInstance();
        myFindPreference ("pref_backend")
                .setOnPreferenceChangeListener((pref,action) -> {
                String newVal = action.toString();
                // strip any '[' or ']' characters, which are invalid and will
                // be used for identifying an IPV6
                newVal = newVal.replace("[","");
                newVal = newVal.replace("]","");
                ((EditTextPreference)pref).setText(newVal);
                bCache.authorization = null;
                bCache.loginNeeded = false;
                reloadDB = true;
                return false;
            });
        myFindPreference ("pref_http_port")
            .setOnPreferenceChangeListener((pref,action) -> {
                ((EditTextPreference)pref).setText(validateNumber(action, 1, 65535, pref));
                reloadDB = true;
                return false;
            });

        myFindPreference ("pref_backend_userid")
                .setOnPreferenceChangeListener((pref, action) -> {
                    ((EditTextPreference) pref).setText(action.toString().trim());
                    bCache.authorization = null;
                    bCache.loginNeeded = false;
                    reloadDB = true;
                    return false;
                });

        myFindPreference ("pref_backend_passwd")
                .setOnPreferenceChangeListener((pref, action) -> {
                    ((EditTextPreference) pref).setText(action.toString().trim());
                    bCache.authorization = null;
                    bCache.loginNeeded = false;
                    reloadDB = true;
                    return false;
                });

        myFindPreference ("pref_max_vids")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, 1000, 90000, pref));
                    reloadDB = true;
                    bCache.loginNeeded = false;
                    return false;
                });

        myFindPreference ("pref_skip_fwd")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, 1, 3600, pref));
                    return false;
                });

        myFindPreference ("pref_skip_back")
            .setOnPreferenceChangeListener((pref,action) -> {
                ((EditTextPreference)pref).setText(validateNumber(action, 1, 3600, pref));
                return false;
            });

        myFindPreference ("pref_jump")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, -1, 60, pref));
                    return false;
                });

        myFindPreference ("pref_commskip_start")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, -10, 10, pref));
                    return false;
                });

        myFindPreference ("pref_commskip_end")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, -10, 10, pref));
                    return false;
                });

        myFindPreference ("pref_num_cc_chans")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, -0, 4, pref));
                    return false;
                });

        myFindPreference ("pref_tweak_ts_search_pkts")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, 600, 100000, pref));
                    return false;
                });
        myFindPreference ("pref_drag_range")
                .setOnPreferenceChangeListener((pref,action) -> {
            ((EditTextPreference)pref).setText(validateNumber(action, 5, 60, pref));
            return false;
        });
        myFindPreference ("pref_drag_accel")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateFloat(action, 1f, 10f, pref));
                    return false;
                });

        myFindPreference ("pref_duration_textsize")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, 14, 50, pref));
                    return false;
                });

        myFindPreference ("pref_guide_timeslots")
                .setOnPreferenceChangeListener((pref,action) -> {
                    ((EditTextPreference)pref).setText(validateNumber(action, 1, 16, pref));
                    return false;
                });

        if (!bCache.loginNeeded) {
            myFindPreference ("pref_backend_userid").setVisible(false);
            myFindPreference ("pref_backend_passwd").setVisible(false);
        }
    }


    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        OnBackPressedCallback bpCallback = new OnBackPressedCallback(true /* enabled by default */) {
            @Override
            public void handleOnBackPressed() {
                onBack();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(this, bpCallback);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        menuProvider = new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                MenuItem refreshItem = menu.findItem(R.id.menu_refresh);
                if (refreshItem != null)
                    refreshItem.setVisible(false);
                MenuItem settingsItem = menu.findItem(R.id.nav_settings);
                if (settingsItem != null)
                    settingsItem.setVisible(false);
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                return false;
            }
        };
    }

    @SuppressLint("RtlHardcoded")
    @Override
    public void onResume() {
        ((MainActivity)requireActivity()).myFragment = this;
        isActive = true;
        reloadDB = false;
        super.onResume();
        BackendCache bCache = BackendCache.getInstance();
        if (menuProvider != null) {
            requireActivity().addMenuProvider(menuProvider, getViewLifecycleOwner());
        }
        ActionBar bar = ((AppCompatActivity) requireActivity()).getSupportActionBar();
        if (bar != null) {
            bar.setSubtitle(null);
            bar.setDisplayOptions(ActionBar.DISPLAY_SHOW_TITLE|ActionBar.DISPLAY_SHOW_HOME|ActionBar.DISPLAY_HOME_AS_UP);
            bar.setHomeAsUpIndicator(R.drawable.west_24px);
            bar.setHomeButtonEnabled(true);
        }
        String user = Settings.getString("pref_backend_userid").trim();
        if (bCache.loginNeeded && !user.equals(MyApplication.getAppContext()
                .getString(R.string.demo_user))) {
            myFindPreference ("pref_backend_userid").setVisible(true);
            myFindPreference ("pref_backend_passwd").setVisible(true);
        } else {
            myFindPreference ("pref_backend_userid").setVisible(false);
            myFindPreference ("pref_backend_passwd").setVisible(false);
        }
        View v = ((MainActivity) requireActivity()).mainView;
        View nav = v.findViewById(R.id.bottom_nav_view);
        if (nav != null)
            nav.setVisibility(View.GONE);

        DrawerLayout drawer = v.findViewById(R.id.drawer_layout);
        if (drawer != null) {
            if (drawer.getDrawerLockMode(Gravity.LEFT) == DrawerLayout.LOCK_MODE_UNLOCKED) {
                drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            }
        }

    }

    @Override
    public void onPause() {
        ((MainActivity)requireActivity()).myFragment = null;
        if (menuProvider != null) {
            requireActivity().removeMenuProvider(menuProvider);
            requireActivity().invalidateMenu();
        }
        ((MainActivity)requireActivity()).reloadDB = reloadDB;

        reloadDB = false;
        super.onPause();
        BackendCache.flush();
        isActive = false;
        MainActivityModel viewModel = new ViewModelProvider(requireActivity()).get(MainActivityModel.class);
        viewModel.restartMythTask();
    }

        public void onBack() {
        ((MainActivity)requireActivity()).resetApp();
    }

    public String validateNumber(Object action, int min, int max, Preference pref) {
        int defValue = Settings.getDefaultInt(pref.getKey());
        int i;
        String s = action.toString();
        String org = s;
        try {
            i = Integer.parseInt(s);
        } catch (Exception e) {
            i = defValue;
        }
        if (i < min)
            i = min;
        else if (i > max)
            i = max;
        s = String.valueOf(i);
        Context context = getContext();
        if (!s.equals(org) && !org.isEmpty() && context != null) {
            String msg = context.getString(R.string.msg_invalid_num, org, s, pref.getTitle());
            new AlertDialog.Builder(context)
                    .setMessage(msg)
                    .show();
        }
        return s;
    }

    @SuppressWarnings("SameParameterValue")
    private String validateFloat(Object action, float min, float max, Preference pref) {
        float defValue = Settings.getDefaultFloat(pref.getKey());
        float f;
        String s = action.toString();
        String org = s;
        try {
            f = Float.parseFloat(s);
        } catch (Exception e) {
            f = defValue;
        }
        if (f < min)
            f = min;
        else if (f > max)
            f = max;
        s = String.valueOf(f);
        Context context = getContext();
        if (!s.equals(org) && !org.isEmpty() && context != null) {
            String msg = context.getString(R.string.msg_invalid_num, org, s, pref.getTitle());
            new AlertDialog.Builder(context)
                    .setMessage(msg)
                    .show();
        }
        return s;
    }

        @NonNull Preference myFindPreference(CharSequence key) {
        Preference ret = findPreference (key);
        if (ret == null)
            ret = new Preference(requireContext());
        return ret;
    }
}