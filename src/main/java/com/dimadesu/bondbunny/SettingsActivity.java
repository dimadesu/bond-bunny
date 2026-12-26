package com.dimadesu.bondbunny;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.Toast;
import androidx.core.app.ActivityCompat;

public class SettingsActivity extends Activity {
    private static final int REQUEST_CODE_MOBLINK_LOCAL_NETWORK = 2001;
    private static final String PREFS_NAME = "SrtlaAppPrefs";
    private static final String PREF_LISTEN_PORT = "listen_port";
    private static final String PREF_SRTLA_HOST = "srtla_host";
    private static final String PREF_SRTLA_PORT = "srtla_port";
    private static final String PREF_MOBLINK_ENABLED = "moblink_enabled";
    private static final String PREF_MOBLINK_PASSWORD = "moblink_password";
    private static final String PREF_MOBLINK_PORT = "moblink_port";

    private EditText editListenPort;
    private EditText editServerHost;
    private EditText editServerPort;
    private Switch switchMoblinkEnabled;
    private EditText editMoblinkPassword;
    private EditText editMoblinkPort;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        editListenPort = findViewById(R.id.edit_listen_port);
        editServerHost = findViewById(R.id.edit_server_host);
        editServerPort = findViewById(R.id.edit_server_port);

        // Load saved settings
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String savedListenPort = prefs.getString(PREF_LISTEN_PORT, "6000");
        editListenPort.setText(savedListenPort);
        String savedHost = prefs.getString(PREF_SRTLA_HOST, "au.srt.belabox.net");
        String savedPort = prefs.getString(PREF_SRTLA_PORT, "5000");
        editServerHost.setText(savedHost);
        editServerPort.setText(savedPort);

        // Persist changes as user types
        editListenPort.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                SharedPreferences.Editor editor = prefs.edit();
                editor.putString(PREF_LISTEN_PORT, s.toString().trim());
                editor.apply();
            }
        });

        // Persist server host changes
        editServerHost.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                SharedPreferences.Editor editor = prefs.edit();
                editor.putString(PREF_SRTLA_HOST, s.toString().trim());
                editor.apply();
            }
        });

        // Persist server port changes
        editServerPort.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                SharedPreferences.Editor editor = prefs.edit();
                editor.putString(PREF_SRTLA_PORT, s.toString().trim());
                editor.apply();
            }
        });

        // Moblink settings
        switchMoblinkEnabled = findViewById(R.id.switch_moblink_enabled);
        editMoblinkPassword = findViewById(R.id.edit_moblink_password);
        editMoblinkPort = findViewById(R.id.edit_moblink_port);

        switchMoblinkEnabled.setChecked(prefs.getBoolean(PREF_MOBLINK_ENABLED, false));
        editMoblinkPassword.setText(prefs.getString(PREF_MOBLINK_PASSWORD, "1234"));
        editMoblinkPort.setText(prefs.getString(PREF_MOBLINK_PORT, "7788"));

        switchMoblinkEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean(PREF_MOBLINK_ENABLED, isChecked).apply();
            applyMoblink();
        });

        editMoblinkPassword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                prefs.edit().putString(PREF_MOBLINK_PASSWORD, s.toString()).apply();
            }
        });

        editMoblinkPort.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                prefs.edit().putString(PREF_MOBLINK_PORT, s.toString().trim()).apply();
            }
        });

        // Re-apply Moblink when leaving the password/port fields so config edits take
        // effect without restarting the server on every keystroke.
        editMoblinkPassword.setOnFocusChangeListener((v, hasFocus) -> { if (!hasFocus) applyMoblink(); });
        editMoblinkPort.setOnFocusChangeListener((v, hasFocus) -> { if (!hasFocus) applyMoblink(); });
    }

    /**
     * Start, restart, or stop the shared Moblink server to match the current Moblink
     * settings. {@link SrtlaEngine#startMoblink} is idempotent, so a no-op config change
     * won't disturb connected relays.
     */
    private void applyMoblink() {
        boolean enabled = switchMoblinkEnabled.isChecked();
        String password = editMoblinkPassword.getText().toString();
        SrtlaEngine engine = NativeSrtlaService.getSharedEngine(this);
        if (enabled && !password.isEmpty()) {
            if (!LocalNetworkPermissionHelper.hasLocalNetworkPermission(this)) {
                engine.stopMoblink();
                ActivityCompat.requestPermissions(
                    this,
                    new String[]{LocalNetworkPermissionHelper.PERMISSION_ACCESS_LOCAL_NETWORK},
                    REQUEST_CODE_MOBLINK_LOCAL_NETWORK
                );
                return;
            }
            int port;
            try {
                port = Integer.parseInt(editMoblinkPort.getText().toString().trim());
            } catch (NumberFormatException e) {
                return; // wait for a valid port before starting
            }
            engine.startMoblink(password, port);
        } else {
            engine.stopMoblink();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE_MOBLINK_LOCAL_NETWORK) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                applyMoblink();
            } else {
                Toast.makeText(
                    this,
                    "Local network permission is required for Moblink relays on Android 17+",
                    Toast.LENGTH_LONG
                ).show();
            }
        }
    }

}
