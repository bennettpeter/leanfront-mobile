package org.mythtv.lfmobile.data;

/*
 * Copyright (c) 2019-2020 Peter Bennett
 *
 * This file is part of MythTV-leanfront.
 *
 * MythTV-leanfront is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.

 * MythTV-leanfront is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.

 * You should have received a copy of the GNU General Public License
 * along with MythTV-leanfront.  If not, see <https://www.gnu.org/licenses/>.
 */

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import org.mythtv.lfmobile.MainActivityModel;
import org.mythtv.lfmobile.MyApplication;

import java.util.Objects;

@SuppressWarnings("SpellCheckingInspection")
public class Settings {

    private static final String TAG = "lfm";
    private static final String CLASS = "Settings";

    private Settings() {
    }

    public static SharedPreferences.Editor getEditor() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences
                (MyApplication.getAppContext());
        return prefs.edit();
    }

    // Omit the "pref_" prefix when calling this.
    // This adds prefxxxx_ to string where xxxx is the group
    // null group or "Default" = empty string
    // If group value not found return default value.
    public static String getString(String key, @Nullable String group, boolean getDefault) {
        Context context = MyApplication.getAppContext();
        if (key.startsWith("pref_"))
            key = key.substring(5);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences
                (context);
        SharedPreferences prefDefaults = null;
        if (MainActivityModel.prefsReady)
            prefDefaults = context.getSharedPreferences("pref_defaults",0);
        SharedPreferences prefOverrides = context.getSharedPreferences("pref_overrides",0);
        if (prefs != null) {
            if (group == null || group.equals("Default"))
                group = "";
            String result = null;
            String actualKey = "pref" + group + "_" + key;
            if (!getDefault)
                result = prefs.getString(actualKey, null);
            actualKey =  "pref" + "_" + key;
            if (result == null || result.isEmpty())
                result = prefOverrides.getString(actualKey,null);
            if (prefDefaults != null && (result == null || result.isEmpty()))
                result = prefDefaults.getString(actualKey,null);
            if (result == null)
                result = "";
            return result;
        }
        else
            return "";
    }
    public static String getString(String key, @Nullable String group) {
        return getString(key, group, false);
    }
    public static String getDefaultString(String key) {
        return getString(key, null, true);
    }
    public static String getString(String key) {
        return getString(key,null);
    }

    public static int getInt(String key, @Nullable String group, boolean getDefault) {
        String str = getString(key, group, getDefault).trim();
        if (str.isEmpty())
            return 0;
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException e) {
            Log.e(TAG, CLASS + " Exception ", e);
            return 0;
        }
    }
    public static int getInt(String key, @Nullable String group) {
        return getInt(key, group, false);
    }
    public static int getDefaultInt(String key) {
        return getInt(key, null, true);
    }
    public static int getInt(String key) {
        return getInt(key,null);
    }

    public static float getFloat(String key, @Nullable String group, boolean getDefault) {
        String str = getString(key, group, getDefault).trim();
        if (str.isEmpty())
            return 0f;
        try {
            return Float.parseFloat(str);
        } catch (NumberFormatException e) {
            Log.e(TAG, CLASS + " Exception ", e);
            return 0f;
        }
    }
    public static float getFloat(String key, @Nullable String group) {
        return getFloat(key, group, false);
    }
    public static float getDefaultFloat(String key) {
        return getFloat(key, null, true);
    }
    public static float getFloat(String key) {
        return getFloat(key,null);
    }

    public static boolean getBoolean(String key) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences
                (MyApplication.getAppContext());
        if (prefs != null) {
            try {
                return "true".equals(getString(key));
            } catch (ClassCastException e) {
                // booleans are now stored as strings. This converts one previously
                // stored as boolean to a string.
                boolean result =  prefs.getBoolean(key, false);
                SharedPreferences.Editor editor = getEditor();
                putString(editor, key, String.valueOf(result));
                editor.commit();
                return result;
            }
        }
        return false;
    }

    public static void putString(SharedPreferences.Editor editor, String key,
                                 @Nullable String group, String value) {
        String defaultValue = getDefaultString(key);
        if (Objects.equals(value, defaultValue))
            value = null;
        if (key.startsWith("pref_"))
            key = key.substring(5);
        if (editor != null) {
            if (group == null || group.equals("Default"))
                group = "";
            String actualKey = "pref" + group + "_" + key;
            if (value == null || value.isEmpty())
                editor.remove(actualKey);
            else
                editor.putString(actualKey,value);
        }
    }

    public static void putString(SharedPreferences.Editor editor, String key, String value) {
        putString(editor, key, null, value);
    }
}
