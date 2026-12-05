package com.proog128.sharedphotos;

import android.app.AlertDialog;
import android.app.LoaderManager;
import android.app.UiModeManager;
import android.content.Intent;
import android.content.Loader;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.http.HttpResponseCache;
import android.os.Bundle;
import android.os.Parcelable;
import android.preference.PreferenceManager;
import androidx.appcompat.app.AppCompatActivity;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.webkit.WebView;
import android.widget.AdapterView;
import android.widget.GridView;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.proog128.sharedphotos.filesystem.IFilesystem;
import com.proog128.sharedphotos.filesystem.IFilesystemService;
import com.proog128.sharedphotos.filesystem.IFilesystemServiceListener;
import com.proog128.sharedphotos.filesystem.IPath;
import com.proog128.sharedphotos.filesystem.cache.CachedFilesystemFactory;
import com.proog128.sharedphotos.filesystem.dlna.DlnaFactory;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class SharedPhotosActivity extends AppCompatActivity implements LoaderManager.LoaderCallbacks<LoaderResult>,IFilesystemServiceListener, AdapterView.OnItemClickListener {
    private GridView gridView_;
    private ImageAdapter adapter_;
    private ProgressBar progress_;
    private TextView breadcrumb_;
    private Button upButton_;
    private int slideshowPosition_ = -1;
    private boolean returningFromSlideshow_ = false;

    private CachedFilesystemFactory fsFactory_;
    private IFilesystemService fsService_;
    private IFilesystem fs_;

    private IPath currentPath_;
    private Map<String, Parcelable> state_ = new HashMap<>();

    private boolean isTV;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        supportRequestWindowFeature(Window.FEATURE_INDETERMINATE_PROGRESS);

        UiModeManager uiModeManager = (UiModeManager) getSystemService(UI_MODE_SERVICE);
        isTV = uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;

        getLoaderManager(); // Must be called in onCreate to create LoaderManager.

        setContentView(R.layout.activity_sharedphotos);

        gridView_ = (GridView) findViewById(R.id.gridview);
        adapter_ = new ImageAdapter(getApplicationContext());

        progress_ = (ProgressBar) findViewById(R.id.progress);
        breadcrumb_ = (TextView) findViewById(R.id.breadcrumb);
        upButton_ = (Button) findViewById(R.id.action_up);
        if (upButton_ != null) {
            upButton_.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    navigateUp();
                }
            });
        }

        gridView_.setAdapter(adapter_);

        gridView_.setOnItemClickListener(this);
        updateBreadcrumb();

        if(savedInstanceState != null) {
            Object path = savedInstanceState.getSerializable("path");
            if (path != null) {
                currentPath_ = (IPath) path;
            }

            Bundle savedGridStates = savedInstanceState.getBundle("grid_states");
            if (savedGridStates != null) {
                for (String key : savedGridStates.keySet()) {
                    Parcelable state = savedGridStates.getParcelable(key);
                    if (state != null) {
                        state_.put(key, state);
                    }
                }
            }
        }

        try {
            long httpCacheSize = 100 * 1024 * 1024; // 100 MiB
            File httpCacheDir = new File(getExternalCacheDir(), "http");
            HttpResponseCache.install(httpCacheDir, httpCacheSize);
        } catch (IOException e) {

        }

        DlnaFactory dlnaFactory = new DlnaFactory();
        IFilesystemService dlnaService = dlnaFactory.init(getApplicationContext(), this);
        fsFactory_ = new CachedFilesystemFactory();
        fsService_ = fsFactory_.init(dlnaService);
        fsService_.start(this);
    }

    @Override
    protected void onDestroy() {
        getLoaderManager().destroyLoader(0);
        fsService_.stop();

        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();

        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
        float size = Float.parseFloat(prefs.getString(SettingsActivity.KEY_PREF_THUMBNAIL_SIZE, "1.0"));
        gridView_.setColumnWidth((int) (getApplicationContext().getResources().getDimension(R.dimen.width) * size));

        // The slideshow is a separate Activity. Re-select the image when returning
        // so the TV remote remains anchored on the item that was just viewed.
        if (returningFromSlideshow_ && slideshowPosition_ >= 0) {
            final int position = slideshowPosition_;
            gridView_.post(new Runnable() {
                @Override
                public void run() {
                    if (position < adapter_.getCount()) {
                        gridView_.setSelection(position);
                        gridView_.requestFocus();
                    }
                    returningFromSlideshow_ = false;
                }
            });
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putSerializable("path", currentPath_);

        if (currentPath_ != null && gridView_ != null) {
            state_.put(currentPath_.toString(), gridView_.onSaveInstanceState());
        }

        Bundle savedGridStates = new Bundle();
        for (Map.Entry<String, Parcelable> entry : state_.entrySet()) {
            savedGridStates.putParcelable(entry.getKey(), entry.getValue());
        }
        outState.putBundle("grid_states", savedGridStates);

        super.onSaveInstanceState(outState);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu items for use in the action bar
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.activity_sharedphotos_menu, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // Handle presses on the action bar items
        switch (item.getItemId()) {
            case R.id.action_settings:
                openSettingsDialog();
                return true;
            case R.id.action_info:
                openInfoDialog();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void openSettingsDialog() {
        Intent intent = new Intent(this, SettingsActivity.class);
        startActivity(intent);
    }

    private void openInfoDialog() {
        WebView webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.loadUrl("file:///android_asset/info.html");

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setView(webView);
        builder.create();
        builder.show();
    }

    @Override
    public Loader<LoaderResult> onCreateLoader(int id, Bundle args) {
        IPath p = (IPath) args.getSerializable("path");

        gridView_.setEnabled(false);
        progress_.setVisibility(View.VISIBLE);

        if(p.equals(fs_.getRootPath())) {
            return new DeviceLoader(this, fs_);
        } else {
            return new PathLoader(this, fs_, p, false);
        }
    }

    @Override
    public void onLoadFinished(Loader<LoaderResult> loader, LoaderResult data) {
        // Keep the adapter attached. Detaching it resets GridView's D-pad selection
        // and focus, which makes navigation on Android TV unpredictable.
        adapter_.clear();

        gridView_.setEnabled(true);
        progress_.setVisibility(View.GONE);

        if(data.error == LoaderError.Success) {
            adapter_.addAll(data.paths, data.parent, fs_);
            currentPath_ = data.parent;

            updateBreadcrumb();

            if(currentPath_ != null && !currentPath_.getLastElementName().isEmpty()) {
                setTitle(currentPath_.getLastElementName());
            } else {
                setTitle(R.string.title_activity_sharedphotos_devices);
            }
        } else {
            Toast toast = Toast.makeText(getApplicationContext(), data.errorText, Toast.LENGTH_LONG);
            toast.show();

            currentPath_ = fs_.getRootPath();
            updateBreadcrumb();
            adapter_.clear();

            Bundle b = new Bundle();
            b.putSerializable("path", currentPath_);
            getLoaderManager().restartLoader(0, b, this);
        }

        Parcelable savedState = state_.get(currentPath_.toString());
        if (savedState != null) {
            gridView_.onRestoreInstanceState(savedState);
            state_.remove(currentPath_.toString());
        } else if (adapter_.getCount() > 0) {
            // New folders should always start at the first item.
            gridView_.setSelection(0);
        }

        gridView_.requestFocus();
    }

    @Override
    public void onLoaderReset(Loader<LoaderResult> loader) {
        setTitle(R.string.title_activity_sharedphotos_devices);
        updateBreadcrumb();

        adapter_.clear();
    }

    @Override
    public void onInitialized(IFilesystem filesystem) {
        fs_ = filesystem;

        IPath target = currentPath_ != null ? currentPath_ : fs_.getRootPath();
        Bundle b = new Bundle();
        b.putSerializable("path", target);
        getLoaderManager().initLoader(0, b, this);
    }

    @Override
    public void onDestroyed(IFilesystem filesystem) {
        fs_ = null;
    }

    @Override
    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        state_.put(currentPath_.toString(), gridView_.onSaveInstanceState());
        IPath path = adapter_.getItem(position);
        IPath target = currentPath_.concat(path);

        if(target.isFile()) {
            slideshowPosition_ = position;
            returningFromSlideshow_ = true;
            Intent intent = new Intent(this, SlideshowActivity.class);
            intent.putExtra("path", target);
            startActivity(intent);
        } else {
            fsFactory_.makeDirty(target);
            state_.remove(target.toString());
            
            Bundle b = new Bundle();
            b.putSerializable("path", target);
            getLoaderManager().restartLoader(0, b, this);
        }
    }

    private void navigateUp() {
        if (currentPath_ == null || fs_ == null || currentPath_.equals(fs_.getRootPath())) {
            return;
        }

        IPath target = currentPath_.getParent();
        Bundle b = new Bundle();
        b.putSerializable("path", target);
        getLoaderManager().restartLoader(0, b, this);
    }

    private void updateBreadcrumb() {
        if (breadcrumb_ == null) {
            return;
        }

        if (currentPath_ == null || currentPath_.getLength() == 0) {
            breadcrumb_.setText(R.string.title_activity_sharedphotos_devices);
        } else {
            java.util.LinkedList<String> names = new java.util.LinkedList<String>();
            IPath path = currentPath_;
            while (path != null && path.getLength() > 0) {
                String name = path.getLastElementName();
                if (name != null && !name.isEmpty()) {
                    names.addFirst(name);
                }
                path = path.getParent();
            }

            StringBuilder text = new StringBuilder(getString(R.string.title_activity_sharedphotos_devices));
            for (String name : names) {
                text.append("  ›  ").append(name);
            }
            breadcrumb_.setText(text.toString());
        }

        if (upButton_ != null) {
            boolean canGoUp = fs_ != null && currentPath_ != null &&
                    !currentPath_.equals(fs_.getRootPath());
            upButton_.setVisibility(canGoUp ? View.VISIBLE : View.GONE);
            upButton_.setEnabled(canGoUp);
        }
    }

    @Override
    public void onBackPressed() {
        if(currentPath_ == null ||
           (fs_ != null && currentPath_.equals(fs_.getRootPath()))) {
            super.onBackPressed();
            return;
        }

        navigateUp();
    }

    private void setTitle(String title) {
        if (isTV) {
            TextView t = (TextView) findViewById(R.id.title);
            t.setText(R.string.title_activity_sharedphotos);
        } else {
            getSupportActionBar().setTitle(title);
        }
    }
}
