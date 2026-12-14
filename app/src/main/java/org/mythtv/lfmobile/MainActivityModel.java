package org.mythtv.lfmobile;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ProcessLifecycleOwner;
import androidx.lifecycle.ViewModel;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.remoteconfig.FirebaseRemoteConfig;
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings;

import org.mythtv.lfmobile.data.Action;
import org.mythtv.lfmobile.data.AsyncBackendCall;
import org.mythtv.lfmobile.data.BackendCache;
import org.mythtv.lfmobile.data.Settings;
import org.mythtv.lfmobile.data.VideoContract;
import org.mythtv.lfmobile.data.VideoDbHelper;
import org.mythtv.lfmobile.data.XmlNode;
import org.mythtv.lfmobile.ui.settings.SettingsFragment;
import org.mythtv.lfmobile.ui.videolist.VideoListModel;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UnsupportedEncodingException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class MainActivityModel extends ViewModel {

    private final MythTask mythTask = new MythTask();
    private static final int TASK_INTERVAL = 240;
    private ScheduledExecutorService executor = null;
    private static final String TAG = "lfm";
    static final String CLASS = "MainActivityModel";
    final MutableLiveData<Integer> navigate = new MutableLiveData<>();
    final MutableLiveData<Integer> toast = new MutableLiveData<>();
    static MainActivityModel instance;
    long lastRestartTime;
    boolean startupDone;
    public int currentNavItem;
    public Task<Boolean> fetchTask;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FirebaseAuth fbAuth = FirebaseAuth.getInstance();
    private final DatabaseReference fbDatabase = FirebaseDatabase.getInstance().getReference();
    private final HashSet<String> recentlySynced = new HashSet<>();
    private ScheduledFuture<?> resetFuture;
    boolean notesShown;
    public static boolean prefsReady;

    public MainActivityModel() {
        instance = this;
        initialize();
    }

    public static MainActivityModel getInstance() {
        return instance;
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        // Do not set instance to null because when the app restarts itself, the new
        // instance is created before the old one is cleared.
//        instance = null;
    }

    void initialize() {
        fetchConfig();
        if ("true".equals(Settings.getString("pref_share_recents")))
            fbSignUp();
    }
    void cleanupDatabase() {
        VideoDbHelper dbh = VideoDbHelper.getInstance();
        SQLiteDatabase db = dbh.getWritableDatabase();
        if (db != null) {
            // delete stale entries from bookmark table
            String where = VideoContract.StatusEntry.COLUMN_LAST_USED + " < ? ";
            // 60 days in milliseconds
            String[] selectionArgs = {String.valueOf(System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000)};
            // https://developer.android.com/reference/android/database/sqlite/SQLiteDatabase.html
            db.delete(VideoContract.StatusEntry.TABLE_NAME, where, selectionArgs);
        }
    }

    void fetchConfig() {
        if (MyApplication.singleton.firebaseRemoteConfig == null) {
            MyApplication.singleton.firebaseRemoteConfig = FirebaseRemoteConfig.getInstance();
            int minFetch = 86400;  // 24 hours
            if (BuildConfig.DEBUG)
                minFetch = 10;
            FirebaseRemoteConfigSettings configSettings = new FirebaseRemoteConfigSettings.Builder()
                    .setMinimumFetchIntervalInSeconds(minFetch)   // 24 hours
                    .build();
            MyApplication.singleton.firebaseRemoteConfig.setConfigSettingsAsync(configSettings);
        }
        fetchTask = MyApplication.singleton.firebaseRemoteConfig.fetchAndActivate();
        fetchTask.addOnCompleteListener((task) -> {
            if (task.isSuccessful())
                fbSettings();
            else
                Log.e(TAG, CLASS + " fetchConfig failed.", task.getException());
        });
    }

    // Apply firebase updates to Settings
    void fbSettings() {
        handler.postDelayed(() -> {
            if (fetchTask.isSuccessful()) {
                String msgJson = MyApplication.singleton.firebaseRemoteConfig.getString("setting");
                if (!msgJson.isEmpty()) {
                    ArrayList<String> settingNames = new ArrayList<>();
                    ArrayList<String> values = new ArrayList<>();
                    parseSettings(msgJson, settingNames, values);
                    if (!settingNames.isEmpty()) {
                        SharedPreferences prefOverrides
                                = MyApplication.getAppContext().getSharedPreferences("pref_overrides", 0);
                        SharedPreferences.Editor editor = prefOverrides.edit();
                        for (int ix = 0; ix < settingNames.size(); ix++) {
                            String settingName = settingNames.get(ix);
                            String value = values.get(ix);
                            if (value != null && !value.isEmpty()) {
                                if (settingName.startsWith("pref_color")) {
                                    try {
                                        Color.parseColor(value);
                                    } catch (Exception e) {
                                        Log.e(TAG, CLASS + " Invalid color in override for " + settingName + " : " + value);
                                        value = null;
                                    }
                                }
                            }
                            String defaultValue = Settings.getDefaultString(settingName);
                            if (value == null || value.isEmpty())
                                editor.remove(settingName);
                            else
                                editor.putString(settingName, value);
                            String actual = Settings.getString(settingName);
                            if (!actual.isEmpty()
                                    && (actual.equals(defaultValue) || actual.equals(value))) {
                                // Remove value when it is the old default or the new default
                                SharedPreferences.Editor editor2 = Settings.getEditor();
                                editor2.remove(settingName);
                                editor2.commit();
                            }
                        }
                        editor.apply();
                    }
                }
            }
        }, 5000);

    }

    static void parseSettings(String msgJson, ArrayList<String> settingNames, ArrayList<String> values) {

//      Example
//      {
//        "settings": [
//          {
//            "name": "pref_color_card_dflt",
//            "value": "#23699e"
//          },
//          {
//            "name": "pref_color_search_bn"
//          }
//        ]
//      }

        Reader in = new StringReader(msgJson);
        try (JsonReader reader = new JsonReader(in)) {
            reader.beginObject();
            doc:
            for (; ; ) {
                switch (reader.peek()) {
                    case NAME:
                        String name = reader.nextName();
                        if (name.equals("settings")) {
                            reader.beginArray();
                            for (; ; ) {
                                if (reader.peek() == JsonToken.END_ARRAY) {
                                    reader.endArray();
                                    break;
                                }
                                reader.beginObject();
                                String settingName = "";
                                String value = "";
                                entry:
                                for (; ; ) {
                                    switch (reader.peek()) {
                                        case NAME:
                                            String name1 = reader.nextName();
                                            switch (name1) {
                                                case "name":
                                                    settingName = reader.nextString();
                                                    break;
                                                case "value":
                                                    value = reader.nextString();
                                                    break;
                                                default:
                                                    reader.skipValue();
                                            }
                                            break;
                                        case END_OBJECT:
                                            settingNames.add(settingName);
                                            values.add(value);
                                            reader.endObject();
                                            break entry;
                                    }
                                } // entry
                            } // results
                        } else {
                            reader.skipValue();
                        }
                        break;
                    case END_OBJECT:
                        reader.endObject();
                        break doc;
                    default:
                }
            } // doc
        } catch (IOException | IllegalStateException e) {
            Log.e(TAG, CLASS + " Exception parsing: " + msgJson, e);
        }
    }

    public void fbSignUp() {
        FirebaseUser currentUser = fbAuth.getCurrentUser();
        String email;
        String userId;
        if (currentUser == null)
            userId = null;
        else {
            email = currentUser.getEmail();
            if (email == null) {
                Log.e(TAG, CLASS + " fbSignUp: email address is null ");
                return;
            }
            String[] split = email.split("@");
            userId = split[0];
        }
        Log.i(TAG, CLASS + " fbSignUp: Already signed in as " + userId);
        AsyncBackendCall call = new AsyncBackendCall(
                (taskrunner) -> fbCheckSignIn(userId));
        call.execute(Action.GET_UUID);
    }

    void fbCheckSignIn(String userId) {
        String uuid = Settings.getString("pref_uuid");
        if (userId != null && userId.equals(uuid)) {
            startSharing();
            return;
        }
        Log.i(TAG, CLASS + " fbCheckSignIn: Sign off " + userId + " and sign on " + uuid);

        if (userId != null)
            fbAuth.signOut();
        fbAuth.signInWithEmailAndPassword(uuid + "@nowhere.org", uuid)
                .addOnSuccessListener(authResult -> {
                    Log.i(TAG, CLASS + " fbCheckSignIn: Sign in successful " + uuid);
                    // Sign-in succeeded
                    startSharing();
                })
                .addOnFailureListener(e -> {
                    if (e instanceof FirebaseAuthInvalidCredentialsException) {
                        fbCreateUser(uuid);
                    } else {
                        Log.e(TAG, CLASS + " fbCheckSignIn: Exception signing in ", e);
                    }
                });
    }

    void fbCreateUser(String uuid) {
        fbAuth.createUserWithEmailAndPassword(uuid + "@nowhere.org", uuid)
                .addOnCompleteListener((task)  -> {
                    if (task.isSuccessful()) {
                        Log.i(TAG, CLASS + " fbCreateUser: Successful created User id " + uuid);
                        // Create User Succeeded
                        startSharing();
                    }
                    else
                        Log.e(TAG, CLASS + " Failure creating user ", task.getException());
                });
    }

    void startSharing() {
        executor.submit(() -> {
            fbCleanup();
            fbListenForChanges();
        });
        // Wait 60 seconds for the changes to be finished before updating
        // firebase, in case we uipdate with old values
        executor.schedule(() -> fbUpdateFromDB(null), 15, TimeUnit.SECONDS);
    }

    void fbCleanup() {
        String uid = fbGetUid();
        fbDatabase.child("videostatus")
                .child(uid)
                .get().addOnCompleteListener( (task) -> {
                    if (task.isSuccessful()) {
                        Iterable<DataSnapshot> iter = task.getResult().getChildren();
                        iter.forEach((data) -> {
                            // 60 days in milliseconds
                            long expiration = System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000;
                            Long lastUsed = (Long) data.child("last_used").getValue(false);
                            if (lastUsed == null || lastUsed < expiration) {
                                String key = data.getKey();
                                if (key != null)
                                    fbDatabase.child("videostatus").child(uid).child(data.getKey()).removeValue();
                            }
                        });
                    }
                    else {
                        Log.e(TAG, CLASS + " fbCleanup: error accessing data ", task.getException());
                    }
                });

    }

    public void fbUpdateFromDB(String url) {
        String uid = fbGetUid();
        VideoDbHelper dbh = VideoDbHelper.getInstance();
        SQLiteDatabase db = dbh.getReadableDatabase();
        if (db == null)
            return;
        final String [] columns = {
                VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH,
                VideoContract.StatusEntry.COLUMN_LAST_USED,
                VideoContract.StatusEntry.COLUMN_SHOW_RECENT
        };
        String selection = null;
        String[] args = null;
        if (url != null) {
            selection = VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH + " = ? ";
            args = new String[]{url};
        }

        Cursor csr = db.query(
                VideoContract.StatusEntry.TABLE_NAME,   // The table to query
                columns,             // The array of columns to return (pass null to get all)
                selection,              // The columns for the WHERE clause
                args,          // The values for the WHERE clause
                null,                   // don't group the rows
                null,                   // don't filter by row groups
                null);               // The sort order
        boolean cursorHasData = csr.moveToFirst();

        // 60 days in milliseconds
        long expiration = System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000;
        while (cursorHasData && !csr.isAfterLast()) {
            url = csr.getString(0);
            if (!recentlySynced.contains(url)) {
                long lastUsed = csr.getLong(1);
                if (lastUsed < expiration) {
                    csr.moveToNext();
                    continue;
                }
                String urlKey;
                try {
                    urlKey = URLEncoder.encode(url, "UTF-8")
                            .replace("+", "%20")
                            .replace(".", "%2E")
                            .replace("*", "%2A");
                } catch (UnsupportedEncodingException e) {
                    throw new RuntimeException(e);
                }
                fbDatabase.child("videostatus")
                        .child(uid)
                        .child(urlKey)                     // url is a key
                        .child("last_used")       // key
                        .setValue(lastUsed);       // last used value
                fbDatabase.child("videostatus")
                        .child(uid)
                        .child(urlKey)                      // url is a key
                        .child("show_recent")      // key
                        .setValue(csr.getInt(2) != 0);    // show recent value (boolean)
                recentlySynced.add(url);
            }
            csr.moveToNext();
        }
        csr.close();

        if (resetFuture != null)
            resetFuture.cancel(false);
        resetFuture = executor.schedule(() -> {
            recentlySynced.clear();
            resetFuture = null;
        }, 60, TimeUnit.SECONDS);
    }

    void fbListenForChanges() {
        String uid = fbGetUid();
        fbDatabase.child("videostatus")
                .child(uid)
                .addChildEventListener(new ChildEventListener() {

                    public void childChange(@NonNull DataSnapshot snapshot, boolean delete) {
                        // 60 days in milliseconds
                        long expiration = System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000;
                        Long lastUsed = (Long) snapshot.child("last_used").getValue(false);
                        Boolean showRecent = (Boolean) snapshot.child("show_recent").getValue(false);
                        if (lastUsed == null || showRecent == null || lastUsed < expiration)
                            return;
                        String url;
                        try {
                            url = java.net.URLDecoder.decode(snapshot.getKey(), "UTF-8");
                        } catch (UnsupportedEncodingException e) {
                            throw new RuntimeException(e);
                        }
                        if (!recentlySynced.contains(url)) {
                            // Gets the data repository in write mode
                            VideoDbHelper dbh = VideoDbHelper.getInstance();
                            SQLiteDatabase db = dbh.getWritableDatabase();
                            if (db == null)
                                return;

                            String selection = VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH + " = ?";
                            String[] selectionArgs = {url};

                            if (delete) {
                                db.delete(
                                        VideoContract.StatusEntry.TABLE_NAME,
                                        selection,
                                        selectionArgs);
                            } else {
                                // Create a new map of values, where column names are the keys
                                ContentValues values = new ContentValues();
                                values.put(VideoContract.StatusEntry.COLUMN_LAST_USED, lastUsed);
                                values.put(VideoContract.StatusEntry.COLUMN_BOOKMARK, 0);
                                values.put(VideoContract.StatusEntry.COLUMN_SHOW_RECENT, showRecent);

                                // First try an update
                                int sqlCount = db.update(
                                        VideoContract.StatusEntry.TABLE_NAME,
                                        values,
                                        selection,
                                        selectionArgs);

                                if (sqlCount == 0) {
                                    // Try an insert instead
                                    values.put(VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH, url);
                                    // Insert the new row, returning the primary key value of the new row
                                    db.insert(VideoContract.StatusEntry.TABLE_NAME,
                                            null, values);
                                }
                                recentlySynced.add(url);
                            }
//                            VideoDbHelper.releaseDatabase();
                        }
                        if (resetFuture != null)
                            resetFuture.cancel(false);
                        resetFuture = executor.schedule(() -> {
                            recentlySynced.clear();
                            resetFuture = null;
                        }, 60, TimeUnit.SECONDS);
                    }

                    @Override
                    public void onChildAdded(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) {
                        childChange(snapshot, false);
                    }

                    @Override
                    public void onChildChanged(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) {
                        childChange(snapshot, false);
                    }

                    @Override
                    public void onChildRemoved(@NonNull DataSnapshot snapshot) {
                        childChange(snapshot, true);
                    }

                    @Override
                    public void onChildMoved(@NonNull DataSnapshot snapshot, @Nullable String previousChildName) {
                        // Do nothing
                    }
                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        Log.e(TAG, CLASS + " fbListenForChanges failed " + error.getMessage());
                    }
                });
    }

    String fbGetUid() {
        FirebaseUser currentUser = fbAuth.getCurrentUser();
        if (currentUser == null) {
            Log.e(TAG, CLASS + " fbGetUid: User is null ", new Throwable());
            return "";
        }
        return currentUser.getUid();
    }

    public void startMythTask() {
        if (executor == null)
            restartMythTask();
    }
    public synchronized void restartMythTask() {
        long now = System.currentTimeMillis();
        if (now - lastRestartTime < 2000)
            return;
        lastRestartTime = now;
        if (executor != null)
            executor.shutdown();
        executor = Executors.newScheduledThreadPool(1);
        executor.scheduleWithFixedDelay(mythTask, 0, TASK_INTERVAL, TimeUnit.SECONDS);
    }

    @SuppressWarnings({"CharsetObjectCanBeUsed", "SpellCheckingInspection"})
    private class MythTask implements Runnable {
        boolean mVersionMessageShown = false;

        @Override
        public synchronized void run() {
            try {
                BackendCache bCache =  BackendCache.getInstance();
                boolean loginTried = false;
                boolean loginNeededNow = false;
                boolean connection = false;
                String backendIP = Settings.getString("pref_backend");
                backendIP = bCache.fixIpAddress(backendIP);
                if (backendIP.isEmpty())
                    return;
                while (!connection) {
                    boolean connectionfail = false;
                    if (SettingsFragment.isActive) {
                        try {
                            Thread.sleep(2000);
                        } catch (InterruptedException ignored) {
                        }
                        continue;
                    }
                    if (ProcessLifecycleOwner.get().getLifecycle().getCurrentState()
                            == Lifecycle.State.CREATED) {
                        // process is now in the background
                        if (executor != null)
                            executor.shutdown();
                        executor = null;
                    }
                    if (executor == null)
                        return;

                    int toastMsg = 0;

                    if (loginNeededNow) {
                        bCache.loginNeeded = true;
                        String user = Settings.getString("pref_backend_userid").trim();
                        try {
                            String result;
                            String urlBuilder = XmlNode.mythApiUrl(null,
                                    "/Myth/LoginUser") +
                                    "?UserName=" +
                                    URLEncoder.encode(user, "UTF-8") +
                                    "&Password=" +
                                    URLEncoder.encode(Settings.getString("pref_backend_passwd").trim(), "UTF-8");
                            XmlNode loginXml = XmlNode.fetch(urlBuilder, "POST");
                            result = loginXml.getString();
                            connection = true;
                            if (result.isEmpty()) {
                                Log.e(TAG, CLASS + " MythTask empty response from LoginUser");
                                bCache.authorization = null;
                            } else {
                                bCache.authorization = result;
                                BackendCache.flush();
                                VideoListModel model = VideoListModel.getInstance();
                                if (model != null)
                                    model.startFetch();
                            }
                        } catch (Exception e) {
                            Log.e(TAG, CLASS + " Exception in LoginUser.", e);
                            bCache.authorization = null;
                        }
                        // If the demo user had been used but is no longer authorized, remove the demo
                        // user and password so that the settings do not display it
                        if (bCache.authorization == null && user.equals(MyApplication.getAppContext()
                                .getString(R.string.demo_user))) {
                            SharedPreferences.Editor editor = Settings.getEditor();
                            Settings.putString(editor,"pref_backend_userid", "");
                            Settings.putString(editor,"pref_backend_passwd", "");
                            editor.commit();
                        }
                        loginTried = true;
                    }

                    try {
                        String result;
                        String url = XmlNode.mythApiUrl(null,
                                "/Myth/DelayShutdown");
                        if (url == null)
                            return;
                        XmlNode bkmrkData = XmlNode.fetch(url, "POST");
                        result = bkmrkData.getString();
                        connection = true;
                        if (!"true".equals(result))
                            Log.e(TAG, CLASS + " MythTask Incorrect response from DelayShutdown: " + result);
                    } catch (IOException | XmlPullParserException e) {
                        if ("Unauthorized: 401".equals(e.getMessage())) {
                            if (Settings.getString("pref_backend_userid").isEmpty()
                                    || Settings.getString("pref_backend_passwd").isEmpty()
                                    || loginTried) {
                                bCache.loginNeeded = true;
                                toastMsg = R.string.msg_backend_login_req;
                                navigate.postValue(R.id.nav_settings);
                            } else
                                loginNeededNow = true;
                        }
                        else {
                            if ("Http error:404".equals(e.getMessage()) || e instanceof XmlPullParserException) {
                                if (!mVersionMessageShown) {
                                    toastMsg = R.string.msg_no_delayshutdown;
                                    mVersionMessageShown = true;
                                }
                                connection = true;
                                Log.e(TAG, CLASS + " MythTask DelayShutdown Exception ", e);
                            }
                            else {
                                Log.e(TAG, CLASS + " Exception ", e);
                                toastMsg = R.string.msg_no_connection;
                                connectionfail = true;
                            }
                        }
                    }
                    if (connectionfail)
                        if (wakeBackend())
                            toastMsg = R.string.msg_wake_backend;

                    if (toastMsg != 0) {
                        toast.postValue(toastMsg);
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
                // We now have a connection
                BackendCache.flush();
            } catch (Exception ex) {
                Log.e(TAG, CLASS + " MythTask Exception ", ex);
            }
        }

        public boolean wakeBackend() {
            Context context = MyApplication.getAppContext();
            if (context == null)
                return false;
            String backendMac = Settings.getString("pref_backend_mac");
            if (backendMac.isEmpty())
                return false;

            // The magic packet is a broadcast frame containing anywhere within its payload
            // 6 bytes of all 255 (FF_FF_FF_FF_FF_FF in hexadecimal), followed by sixteen
            // repetitions of the target computer's 48-bit MAC address, for a total of 102 bytes.

            byte[] msg = new byte[102];
            int ix;
            for (ix = 0; ix < 6; ix++)
                msg[ix] = (byte) 0xff;

            int msglen = 6;
            String[] tokens = backendMac.split(":");
            byte[] macaddr = new byte[6];

            if (tokens.length != 6) {
                Log.e(TAG, CLASS + " wakeBackend WakeOnLan(" + backendMac + "): Incorrect MAC length");
                return false;
            }

            for (int y = 0; y < 6; y++) {
                try {
                    macaddr[y] = (byte) Integer.parseInt(tokens[y], 16);
                } catch (NumberFormatException e) {
                    Log.e(TAG, CLASS + " wakeBackend WakeOnLan(" + backendMac + "): Invalid MAC address");
                    return false;
                }

            }

            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 6; y++)
                    msg[msglen++] = macaddr[y];

            Log.i(TAG, CLASS + " wakeBackend WakeOnLan(): Sending WOL packet to " + backendMac);

            try (DatagramSocket ds = new DatagramSocket()) {
                DatagramPacket DpSend = new DatagramPacket(msg, msg.length, InetAddress.getByName("255.255.255.255"), 9);
                ds.send(DpSend);
            } catch (IOException e) {
                Log.e(TAG, CLASS + " Exception ", e);
                return false;
            }
            return true;
        }

    }
}
