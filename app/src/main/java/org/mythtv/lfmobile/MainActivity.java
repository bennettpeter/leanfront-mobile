package org.mythtv.lfmobile;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MenuItem;
import android.view.Menu;
import android.view.View;
import android.widget.Toast;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavGraph;
import androidx.navigation.Navigation;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.appcompat.app.AppCompatActivity;

import org.mythtv.lfmobile.data.BackendCache;
import org.mythtv.lfmobile.data.Settings;
import org.mythtv.lfmobile.databinding.ActivityMainBinding;
import org.mythtv.lfmobile.ui.settings.SettingsFragment;
import org.mythtv.lfmobile.ui.videolist.VideoListModel;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;

@SuppressWarnings("SpellCheckingInspection")
public class MainActivity extends AppCompatActivity {
    public MainActivityModel model;
    private AppBarConfiguration mAppBarConfiguration;
    private NavController navController;
    public MyFragment myFragment;
    public View mainView;
    public boolean bottomNavEnabled;
    // Important - these must correspond to items in
    // StringArray(R.array.startview_pref_values)
    static int[] navItems = {
            R.id.nav_videolist,
//            R.id.nav_settings,
            R.id.nav_guide,
            R.id.nav_recrules,
            R.id.nav_upcoming
    };
    public static int startupView;
    static String[] views;
    public boolean reloadDB;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public static final String LIST_PAGETYPE = "LIST_PAGETYPE";
    public static final String LIST_RECGROUP = "LIST_RECGROUP";
    public static final String LIST_TITLE = "LIST_TITLE";
    public static final String LIST_VIDEOPATH = "LIST_VIDEOPATH";
    public static final String LIST_LISTGROUP = "LIST_LISTGROUP";
    public static final String RESUME_NAVITEM = "RESUME_NAVITEM";
    private static final String TAG = "lfm";
    private static final String CLASS = "MainActivity";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Resources res = getResources();
        views = res.getStringArray(R.array.startview_pref_values);
        model = new ViewModelProvider(this).get(MainActivityModel.class);
        MainActivityModel.instance = model;
        deployAssetFile();
        ActivityMainBinding binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(mainView = binding.getRoot());
        setSupportActionBar(binding.appBarMain.toolbar);
        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment_content_main);
        assert navHostFragment != null;
        navController = navHostFragment.getNavController();
        getStartView();
        if (!model.startupDone) {
            NavGraph navGraph = navController.getNavInflater().inflate(R.navigation.mobile_navigation);
            navGraph.setStartDestination(startupView);
            navController.setGraph(navGraph);
            model.cleanupDatabase();
            Intent intent = getIntent();
            int resumeNav = intent.getIntExtra(MainActivity.RESUME_NAVITEM,0);
            if (resumeNav > 0)
                handler.postDelayed(
                        () -> navController.navigate(resumeNav), 100);
            model.startupDone = true;
        }
        NavigationView navigationView = binding.navView;
        if (navigationView != null) {
            mAppBarConfiguration = new AppBarConfiguration.Builder(
                    R.id.nav_videolist, R.id.nav_settings, R.id.nav_guide, R.id.nav_recrules,
                    R.id.nav_upcoming)
                    .setOpenableLayout(binding.drawerLayout)
                    .build();
            NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
            NavigationUI.setupWithNavController(navigationView, navController);
        }

        int orientation = getResources().getConfiguration().orientation;
        if (orientation == Configuration.ORIENTATION_LANDSCAPE)
            bottomNavEnabled = Settings.getBoolean("pref_land_bottomnav");
        else
            bottomNavEnabled = true;

        BottomNavigationView bottomNavigationView = binding.appBarMain.contentMain.bottomNavView;

        if (!bottomNavEnabled) {
            bottomNavigationView.setVisibility(View.GONE);
            bottomNavigationView = null;
        }

        if (bottomNavigationView != null) {
            mAppBarConfiguration = new AppBarConfiguration.Builder(startupView)
                    .build();
            NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
            NavigationUI.setupWithNavController(bottomNavigationView, navController);
        }
        model.toast.observe(this, (Integer msg) -> {
            if (msg == 0)
                return;
            Toast.makeText(this,
                msg, Toast.LENGTH_LONG)
                .show();
            model.toast.setValue(0);
        });
        model.navigate.observe(this, (Integer dest) -> {
            if (dest == 0)
                return;
            navController.navigate(dest.intValue());
            model.navigate.setValue(0);
        });
        binding.appBarMain.toolbar.setTitleTextAppearance(this,R.style.ToolbarTitleText);
        binding.appBarMain.toolbar.setSubtitleTextAppearance(this,R.style.ToolbarSubtitleText);
    }

    static void deployAssetFile() {
        Context context = MyApplication.getAppContext();
        String assetFileName = "pref_defaults.xml";
        String outputFileName = "shared_prefs/pref_defaults.xml";
        // Target location: /data/user/0/<your.package>/<outputFileName>
        File outFile = new File(context.getDataDir(), outputFileName);
        // Check if the defaults file is already up to date and if so,
        // return to avoid copying it unnecessarily again
        if (outFile.exists()) {
            try (BufferedReader rdr = new BufferedReader(new InputStreamReader(new FileInputStream(outFile)))) {
                for (; ; ) {
                    String line = rdr.readLine();
                    if (line == null)
                        break;
                    if (line.contains("name=\"VersionName\">")) {
                        String[] split = line.split("[<>]");
                        if (BuildConfig.VERSION_NAME.equals(split[2]))
                            return;
                        else
                            break;
                    }
                }
            } catch (IOException ignored) {
            }
        }

        try (
                BufferedReader rdr = new BufferedReader(new InputStreamReader(context.getAssets().open(assetFileName)));
                FileWriter wrt = new FileWriter(outFile)) {
            for (; ; ) {
                String line = rdr.readLine();
                if (line == null)
                    break;
                wrt.write(line + "\n");
                if ("<map>".equals(line))
                    wrt.write("    <string name=\"VersionName\">" + BuildConfig.VERSION_NAME + "</string>\n");
            }
            wrt.flush();
        } catch (IOException e) {
            Log.e(TAG, CLASS + " Exception deploying " + outputFileName, e);
        }
    }

    private void getStartView() {
        String start = Settings.getString("startview");
        int ix = find(views, start, 0);
        startupView = navItems[ix];
    }

    public static int find(String[] arr, String target, int idefault) {
        for (int ix = 0 ; ix < arr.length; ix++) {
            if (target.equals(arr[ix])) return ix;
        }
        return idefault;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        boolean result = super.onCreateOptionsMenu(menu);
        getMenuInflater().inflate(R.menu.overflow, menu);
        return result;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.menu_refresh && myFragment != null) {
            myFragment.startFetch();
            return true;
        }
        if (item.getItemId() == R.id.nav_settings) {
            NavHostFragment navHostFragment =
                    (NavHostFragment) getSupportFragmentManager()
                            .findFragmentById(R.id.nav_host_fragment_content_main);
            NavController navController = null;
            if (navHostFragment != null)
                navController = navHostFragment.getNavController();
            if (navController != null)
                navController.navigate(R.id.nav_settings);
            return true;
        }
        if (item.getItemId() == android.R.id.home && myFragment instanceof SettingsFragment) {
            ActionBar bar = getSupportActionBar();
            if (bar != null)
                bar.setDisplayOptions(0);
            resetApp();
        }
        return super.onOptionsItemSelected(item);
    }

    public void resetApp() {
        Intent intent = new Intent(this, MainActivity.class);
        VideoListModel vlm = VideoListModel.getInstance();
        if (vlm != null) {
            intent.putExtra(LIST_PAGETYPE,vlm.getPageType());
            intent.putExtra(LIST_RECGROUP, vlm.getRecGroup());
            intent.putExtra(LIST_TITLE,vlm.getTitle());
            intent.putExtra(LIST_VIDEOPATH,vlm.getVideoPath());
            intent.putExtra(LIST_LISTGROUP,vlm.getListingGroup());
        }
        intent.putExtra(RESUME_NAVITEM,model.currentNavItem);
        startActivity(intent);
        finish();
    }

    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        if (myFragment != null)
            if (myFragment.navigateUp())
                return true;
        return NavigationUI.navigateUp(navController, mAppBarConfiguration)
                || super.onSupportNavigateUp();
    }

    @Override
    protected void onResume() {
        super.onResume();
        String backendIP = Settings.getString("pref_backend");
        backendIP = BackendCache.getInstance().fixIpAddress(backendIP);
        if (backendIP.isEmpty()) {
            navController.navigate(R.id.nav_settings);
        }
        model.startMythTask();
    }

    public interface MyFragment  {
        default void startFetch() {}
        default boolean navigateUp(){
            return false;
        }
    }
}
