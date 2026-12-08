package com.limelight;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.PreferenceManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.widget.ImageButton;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.limelight.profiles.PrefRules;
import com.limelight.profiles.ProfileJson;
import com.limelight.profiles.ProfilesAdapter;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;
import com.limelight.utils.FileUriUtils;
import com.limelight.utils.UiHelper;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ProfilesActivity extends AppCompatActivity implements ProfilesManager.ProfileChangeListener {
    private ProfilesAdapter adapter;
    private RecyclerView recyclerView;
    private View emptyState;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profiles);

        setSupportActionBar(findViewById(R.id.toolbar));
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(R.string.profile_manager_title);

        // Setup RecyclerView
        recyclerView = findViewById(R.id.profilesRecyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        adapter = new ProfilesAdapter(this);
        recyclerView.setAdapter(adapter);

        // Setup empty state
        emptyState = findViewById(R.id.emptyState);

        // Setup FloatingActionButton
        FloatingActionButton fab = findViewById(R.id.addProfileFab);
        fab.setOnClickListener(v -> {
            Intent intent = new Intent(this, EditProfileActivity.class);
            startActivity(intent);
        });

        // Register for profile changes
        ProfilesManager.getInstance().addListener(this);

        updateUI();

        UiHelper.notifyNewRootView(this);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.profiles_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_import_profile) {
            importLauncher.launch(new String[]{"*/*"}); // many file managers don't tag .json as application/json
            return true;
        } else if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private SettingsProfile pendingExport;

    private final ActivityResultLauncher<String> exportLauncher = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"), this::writeProfileJson);
    private final ActivityResultLauncher<String[]> importLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::readProfileJson);

    public void exportProfile(SettingsProfile profile) {
        pendingExport = profile;
        exportLauncher.launch(profile.getName() + ".json");
    }

    private void writeProfileJson(Uri uri) {
        SettingsProfile profile = pendingExport;
        pendingExport = null;
        if (uri == null || profile == null) return;
        Map<String, Object> options = profile.getOptions() != null ? profile.getOptions() : new HashMap<>();
        try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
            os.write(ProfileJson.export(profile.getName(), options).getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, R.string.profile_export_done, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, getString(R.string.pref_error_occurred) + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void readProfileJson(Uri uri) {
        if (uri == null) return;
        ProfileJson.Parsed parsed;
        try {
            // Parse the whole file first; nothing is added if any value is invalid.
            parsed = ProfileJson.parse(FileUriUtils.openUriForRead(this, uri),
                    PreferenceManager.getDefaultSharedPreferences(this).getAll(), PrefRules.load(this));
        } catch (ProfileJson.WrongFileException e) {
            Toast.makeText(this, R.string.profile_import_wrong_file, Toast.LENGTH_LONG).show();
            return;
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, R.string.import_invalid_values, Toast.LENGTH_LONG).show();
            return;
        }
        ProfilesManager pm = ProfilesManager.getInstance();
        String name = parsed.name != null && !parsed.name.trim().isEmpty() ? parsed.name.trim()
                : getString(R.string.profile_manager_profile) + (pm.getProfiles().size() + 1);
        long now = System.currentTimeMillis();
        pm.add(new SettingsProfile(UUID.randomUUID(), name, now, now, parsed.options));
        if (pm.save(this)) {
            Toast.makeText(this, R.string.profile_imported, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.profile_manager_failed_to_save, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ProfilesManager.getInstance().removeListener(this);
    }

    @Override
    public void onProfilesChanged() {
        runOnUiThread(this::updateUI);
    }

    private void updateUI() {
        int profileCount = ProfilesManager.getInstance().getProfiles().size();
        if (profileCount == 0) {
            recyclerView.setVisibility(View.GONE);
            emptyState.setVisibility(View.VISIBLE);
        } else {
            recyclerView.setVisibility(View.VISIBLE);
            emptyState.setVisibility(View.GONE);
        }
        adapter.notifyDataSetChanged();
    }
}