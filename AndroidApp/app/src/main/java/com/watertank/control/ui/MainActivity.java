package com.watertank.control.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.appbar.MaterialToolbar;
import com.watertank.control.R;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;

public class MainActivity extends AppCompatActivity {

    private MaterialToolbar toolbar;
    private BottomNavigationView bottomNav;
    private BLEConnectionManager bleMgr;

    private final ActivityResultLauncher<Intent> enableBtLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK) {
                attemptConnect();
            } else {
                Toast.makeText(this, R.string.ble_not_supported, Toast.LENGTH_LONG).show();
            }
        });

    private final ActivityResultLauncher<String[]> permLauncher =
        registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            Boolean granted = result.values().stream().allMatch(b -> b);
            if (granted) {
                attemptConnect();
            } else {
                Toast.makeText(this, R.string.permission_required, Toast.LENGTH_LONG).show();
            }
        });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        bottomNav = findViewById(R.id.bottom_nav);
        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_dashboard) {
                loadFragment(new DashboardFragment());
                return true;
            } else if (id == R.id.nav_settings) {
                loadFragment(new SettingsFragment());
                return true;
            } else if (id == R.id.nav_diagnostics) {
                loadFragment(new DiagnosticsFragment());
                return true;
            } else if (id == R.id.nav_alarms) {
                loadFragment(new AlarmsFragment());
                return true;
            } else if (id == R.id.nav_smart_ai) {
                loadFragment(new SmartAiFragment());
                return true;
            }
            return false;
        });

        // Default fragment
        if (savedInstanceState == null) {
            loadFragment(new DashboardFragment());
        }

        // Initialize BLE - but do NOT auto-connect.
        // The user must explicitly press the "Connect" button on the Dashboard.
        bleMgr = BLEConnectionManager.getInstance(this);

        // Request Bluetooth permissions on launch so they're ready when user presses Connect
        requestBluetoothPermissions();
    }

    private void loadFragment(Fragment f) {
        getSupportFragmentManager().beginTransaction()
            .replace(R.id.fragment_container, f)
            .commit();
    }

    @SuppressLint("InlinedApi")
    public void attemptConnect() {
        BLEManager ble = bleMgr.getBle();
        if (!ble.isBluetoothEnabled()) {
            Intent enableBt = new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE);
            enableBtLauncher.launch(enableBt);
            return;
        }
        // Check permissions
        if (!checkBluetoothPermissions()) {
            permLauncher.launch(getRequiredPermissions());
            return;
        }
        // Start scanning
        ble.startScan();
    }

    @SuppressLint("InlinedApi")
    private void requestBluetoothPermissions() {
        if (!checkBluetoothPermissions()) {
            permLauncher.launch(getRequiredPermissions());
        }
    }

    @SuppressLint("InlinedApi")
    private boolean checkBluetoothPermissions() {
        String[] perms = getRequiredPermissions();
        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @SuppressLint("InlinedApi")
    private String[] getRequiredPermissions() {
        java.util.List<String> list = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN);
            list.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION);
            list.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return list.toArray(new String[0]);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Don't disconnect on destroy — let it persist; the singleton owns it
    }
}
