package com.watertank.control.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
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
import com.watertank.control.util.AuthManager;
import com.watertank.control.util.Constants;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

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
        toolbar.setSubtitle(getString(R.string.developer_name) + "  •  v" + Constants.APP_VERSION);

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

        // Request Bluetooth + Notification permissions on launch
        requestBluetoothPermissions();

        applyRoleUi();
        if (savedInstanceState == null) {
            showRoleLoginDialog();
        }
    }


    private void showRoleLoginDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        final Spinner spRole = new Spinner(this);
        String[] roles = new String[]{"کاربر عادی (فقط نمایش)", "ادمین (دسترسی کامل)"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, roles);
        spRole.setAdapter(adapter);
        box.addView(spRole);

        final EditText etPin = new EditText(this);
        etPin.setHint("رمز عبور ادمین");
        etPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        etPin.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(12 * getResources().getDisplayMetrics().density);
        etPin.setLayoutParams(lp);
        box.addView(etPin);

        spRole.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, android.view.View view, int position, long id) {
                etPin.setVisibility(position == 1 ? android.view.View.VISIBLE : android.view.View.GONE);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        new AlertDialog.Builder(this)
                .setTitle("ورود به سیستم")
                .setMessage("نوع کاربری را انتخاب کنید:")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("ورود", (d, w) -> {
                    if (spRole.getSelectedItemPosition() == 1) {
                        String pw = etPin.getText() != null ? etPin.getText().toString().trim() : "";
                        if (AuthManager.getInstance(this).loginWithPassword(pw)) {
                            boolean isM = AuthManager.getInstance(this).isMasterAdmin();
                            Toast.makeText(this,
                                    isM ? "ورود موفق — حالت مادر فعال شد" : "ورود موفق — حالت ادمین فعال شد",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            AuthManager.getInstance(this).setAdmin(false);
                            Toast.makeText(this, "رمز اشتباه است — ورود در حالت کاربر عادی", Toast.LENGTH_LONG).show();
                        }
                    } else {
                        AuthManager.getInstance(this).setAdmin(false);
                    }
                    applyRoleUi();
                })
                .show();
    }

    private void applyRoleUi() {
        boolean isAdmin = AuthManager.getInstance(this).isAdmin();
        if (bottomNav != null) {
            bottomNav.setVisibility(android.view.View.VISIBLE);
            Menu m = bottomNav.getMenu();
            MenuItem dashItem = m.findItem(R.id.nav_dashboard);
            MenuItem alarmsItem = m.findItem(R.id.nav_alarms);
            MenuItem settingsItem = m.findItem(R.id.nav_settings);
            MenuItem diagItem = m.findItem(R.id.nav_diagnostics);
            MenuItem smartItem = m.findItem(R.id.nav_smart_ai);
            if (dashItem != null) dashItem.setVisible(true);
            if (alarmsItem != null) alarmsItem.setVisible(true);
            if (settingsItem != null) settingsItem.setVisible(isAdmin);
            if (diagItem != null) diagItem.setVisible(isAdmin);
            if (smartItem != null) smartItem.setVisible(isAdmin);

            int sel = bottomNav.getSelectedItemId();
            if (!isAdmin && sel != R.id.nav_dashboard && sel != R.id.nav_alarms) {
                bottomNav.setSelectedItemId(R.id.nav_dashboard);
            }
        }
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (current instanceof DashboardFragment) {
            ((DashboardFragment) current).applyRoleUi();
        } else if (current instanceof AlarmsFragment) {
            ((AlarmsFragment) current).applyRoleUi();
        }
        invalidateOptionsMenu();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        AuthManager am = AuthManager.getInstance(this);
        boolean isAdmin = am.isAdmin();
        boolean isMaster = am.isMasterAdmin();
        String label = isMaster ? "ورود مادر (خروج)" : (isAdmin ? "حالت: ادمین (خروج)" : "ورود ادمین");
        MenuItem item = menu.add(0, 1001, 0, label);
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1001) {
            if (AuthManager.getInstance(this).isAdmin()) {
                AuthManager.getInstance(this).setAdmin(false);
                Toast.makeText(this, "حالت کاربر عادی (فقط نمایش) فعال شد", Toast.LENGTH_SHORT).show();
                applyRoleUi();
            } else {
                showRoleLoginDialog();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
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
