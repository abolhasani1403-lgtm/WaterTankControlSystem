package com.watertank.control.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.watertank.control.R;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;
import com.watertank.control.model.AppSettings;
import com.watertank.control.util.JsonParser;
import com.watertank.control.util.SettingsStorage;

/**
 * Settings fragment — all system parameters configurable here.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SettingsFragment extends Fragment {

    private MaterialButtonToggleGroup toggleMode;
    private CheckBox cbRequireBoth, cbAutoControl, cbPumpActiveHigh, cbEnableWatchdog;
    private TextInputEditText etTankHeight, etTankDiameter, etSensorOffset, etFullDist;
    private TextInputEditText etOffset, etCalibration, etLowLevel, etHighLevel;
    private TextInputEditText etFlowCheck, etRetryMin, etFlowPulse, etNrfTimeout, etNrfChannel;
    private MaterialButton btnApply;
    private AppSettings settings;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new SettingsStorage(requireContext()).load();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_settings, container, false);

        toggleMode = v.findViewById(R.id.toggleSensorMode);
        cbRequireBoth = v.findViewById(R.id.cbRequireBoth);
        cbAutoControl = v.findViewById(R.id.cbAutoControl);
        cbPumpActiveHigh = v.findViewById(R.id.cbPumpActiveHigh);
        cbEnableWatchdog = v.findViewById(R.id.cbEnableWatchdog);

        etTankHeight = v.findViewById(R.id.etTankHeight);
        etTankDiameter = v.findViewById(R.id.etTankDiameter);
        etSensorOffset = v.findViewById(R.id.etSensorOffset);
        etFullDist = v.findViewById(R.id.etFullDistance);
        etOffset = v.findViewById(R.id.etOffset);
        etCalibration = v.findViewById(R.id.etCalibration);
        etLowLevel = v.findViewById(R.id.etLowLevel);
        etHighLevel = v.findViewById(R.id.etHighLevel);
        etFlowCheck = v.findViewById(R.id.etFlowCheck);
        etRetryMin = v.findViewById(R.id.etRetryMin);
        etFlowPulse = v.findViewById(R.id.etFlowPulse);
        etNrfTimeout = v.findViewById(R.id.etNrfTimeout);
        etNrfChannel = v.findViewById(R.id.etNrfChannel);

        btnApply = v.findViewById(R.id.btnApplySettings);

        populateFromSettings();

        btnApply.setOnClickListener(btn -> applySettings());

        return v;
    }

    private void populateFromSettings() {
        // Sensor mode toggle
        int id;
        switch (settings.sensorMode) {
            case 0: id = R.id.btnModeUs; break;
            case 1: id = R.id.btnModeFloat; break;
            default: id = R.id.btnModeHybrid; break;
        }
        toggleMode.check(id);

        cbRequireBoth.setChecked(settings.requireBothAgree);
        cbAutoControl.setChecked(settings.autoControlEnabled);
        cbPumpActiveHigh.setChecked(settings.pumpActiveHigh);
        cbEnableWatchdog.setChecked(settings.enableWatchdog);

        etTankHeight.setText(String.valueOf(settings.tankHeightMm));
        etTankDiameter.setText(String.valueOf(settings.tankDiameterMm));
        etSensorOffset.setText(String.valueOf(settings.sensorOffsetMm));
        etFullDist.setText(String.valueOf(settings.fullDistMm));
        etOffset.setText(String.valueOf(settings.offsetMm));
        etCalibration.setText(String.valueOf(settings.calibration));
        etLowLevel.setText(String.valueOf(settings.lowLevelPct));
        etHighLevel.setText(String.valueOf(settings.highLevelPct));
        etFlowCheck.setText(String.valueOf(settings.flowCheckSec));
        etRetryMin.setText(String.valueOf(settings.pumpRetryMin));
        etFlowPulse.setText(String.valueOf(settings.flowPulsePerLiter));
        etNrfTimeout.setText(String.valueOf(settings.nrfTimeoutMs));
        etNrfChannel.setText(String.valueOf(settings.nrfChannel));
    }

    private void applySettings() {
        // Read from UI
        int checkedId = toggleMode.getCheckedButtonId();
        if (checkedId == R.id.btnModeUs) settings.sensorMode = 0;
        else if (checkedId == R.id.btnModeFloat) settings.sensorMode = 1;
        else settings.sensorMode = 2;

        settings.requireBothAgree = cbRequireBoth.isChecked();
        settings.autoControlEnabled = cbAutoControl.isChecked();
        settings.pumpActiveHigh = cbPumpActiveHigh.isChecked();
        settings.enableWatchdog = cbEnableWatchdog.isChecked();

        try { settings.tankHeightMm = parseInt(etTankHeight); } catch (Exception ignored) {}
        try { settings.tankDiameterMm = parseInt(etTankDiameter); } catch (Exception ignored) {}
        try { settings.sensorOffsetMm = parseInt(etSensorOffset); } catch (Exception ignored) {}
        try { settings.fullDistMm = parseInt(etFullDist); } catch (Exception ignored) {}
        try { settings.offsetMm = parseInt(etOffset); } catch (Exception ignored) {}
        try { settings.calibration = Float.parseFloat(etCalibration.getText().toString()); } catch (Exception ignored) {}
        try { settings.lowLevelPct = parseInt(etLowLevel); } catch (Exception ignored) {}
        try { settings.highLevelPct = parseInt(etHighLevel); } catch (Exception ignored) {}
        try { settings.flowCheckSec = parseInt(etFlowCheck); } catch (Exception ignored) {}
        try { settings.pumpRetryMin = parseInt(etRetryMin); } catch (Exception ignored) {}
        try { settings.flowPulsePerLiter = parseInt(etFlowPulse); } catch (Exception ignored) {}
        try { settings.nrfTimeoutMs = parseInt(etNrfTimeout); } catch (Exception ignored) {}
        try { settings.nrfChannel = parseInt(etNrfChannel); } catch (Exception ignored) {}

        // Save locally
        new SettingsStorage(requireContext()).save(settings);

        // Send to ESP32
        BLEManager ble = BLEConnectionManager.getInstance(requireContext()).getBle();
        if (ble.getState() == BLEManager.State.READY) {
            boolean ok = ble.sendJson(JsonParser.buildSettingsJson(settings));
            String msg = ok ? "تنظیمات ارسال شد" : "خطا در ارسال تنظیمات";
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(requireContext(),
                "اتصال BLE برقرار نیست - تنظیمات ذخیره شد اما ارسال نشد",
                Toast.LENGTH_LONG).show();
        }
    }

    private int parseInt(TextInputEditText et) {
        String s = et.getText() != null ? et.getText().toString() : "0";
        return Integer.parseInt(s.trim());
    }
}
