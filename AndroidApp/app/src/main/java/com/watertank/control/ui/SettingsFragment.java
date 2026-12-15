package com.watertank.control.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.watertank.control.R;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;
import com.watertank.control.model.AppSettings;
import com.watertank.control.util.JsonParser;
import com.watertank.control.util.AuthManager;
import com.watertank.control.ai.SmartScheduleManager;
import com.watertank.control.util.SettingsStorage;

/**
 * Settings fragment — all system parameters configurable here.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SettingsFragment extends Fragment {

    private MaterialButtonToggleGroup toggleMode;
    private CheckBox cbAutoControl, cbPumpActiveHigh, cbEnableWatchdog, cbUsEnabled, cbUsAlarmEnabled, cbIntakeSensorEnabled, cbSetControlEnabled;
    private SwitchMaterial cbFlowSensorEnabled;
    private TextInputEditText etTankHeight, etTankDiameter, etSensorOffset, etFullDist;
    private TextInputEditText etOffset, etCalibration, etLowLevel, etHighLevel;
    private TextInputEditText etFlowCheck, etMinFlowLpm, etRetryMin, etFlowPulse, etNrfTimeout, etNrfChannel;
    private Spinner spNrfPaLevel, spNrfDataRate;
    private TextInputEditText etUsMinDist, etUsMaxDist, etUsAlarmLowPct, etUsAlarmHighPct, etHallHighDist, etNewAdminPin;
    private TextView tvHallLowDistInfo;
    private MaterialButton btnApply, btnChangeAdminPin;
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
        cbAutoControl = v.findViewById(R.id.cbAutoControl);
        cbPumpActiveHigh = v.findViewById(R.id.cbPumpActiveHigh);
        cbEnableWatchdog = v.findViewById(R.id.cbEnableWatchdog);
        cbUsEnabled = v.findViewById(R.id.cbUsEnabled);
        cbUsAlarmEnabled = v.findViewById(R.id.cbUsAlarmEnabled);
        cbIntakeSensorEnabled = v.findViewById(R.id.cbIntakeSensorEnabled);
        cbSetControlEnabled = v.findViewById(R.id.cbSetControlEnabled);
        cbFlowSensorEnabled = v.findViewById(R.id.cbFlowSensorEnabled);

        etTankHeight = v.findViewById(R.id.etTankHeight);
        etTankDiameter = v.findViewById(R.id.etTankDiameter);
        etSensorOffset = v.findViewById(R.id.etSensorOffset);
        etFullDist = v.findViewById(R.id.etFullDistance);
        etOffset = v.findViewById(R.id.etOffset);
        etCalibration = v.findViewById(R.id.etCalibration);
        etLowLevel = v.findViewById(R.id.etLowLevel);
        etHighLevel = v.findViewById(R.id.etHighLevel);
        etFlowCheck = v.findViewById(R.id.etFlowCheck);
        etMinFlowLpm = v.findViewById(R.id.etMinFlowLpm);
        etNewAdminPin = v.findViewById(R.id.etNewAdminPin);
        etRetryMin = v.findViewById(R.id.etRetryMin);
        etFlowPulse = v.findViewById(R.id.etFlowPulse);
        etNrfTimeout = v.findViewById(R.id.etNrfTimeout);
        etNrfChannel = v.findViewById(R.id.etNrfChannel);
        spNrfPaLevel = v.findViewById(R.id.spNrfPaLevel);
        spNrfDataRate = v.findViewById(R.id.spNrfDataRate);
        ArrayAdapter<String> paAdapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item,
                new String[]{"MIN (حداقل)", "LOW (کم)", "HIGH (زیاد)", "MAX (حداکثر)"});
        paAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spNrfPaLevel.setAdapter(paAdapter);
        ArrayAdapter<String> drAdapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item,
                new String[]{"250 kbps (برد بلند)", "1 Mbps", "2 Mbps"});
        drAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spNrfDataRate.setAdapter(drAdapter);
        etUsMinDist = v.findViewById(R.id.etUsMinDist);
        etUsMaxDist = v.findViewById(R.id.etUsMaxDist);
        etUsAlarmLowPct = v.findViewById(R.id.etUsAlarmLowPct);
        etUsAlarmHighPct = v.findViewById(R.id.etUsAlarmHighPct);
        etHallHighDist = v.findViewById(R.id.etHallHighDist);
        tvHallLowDistInfo = v.findViewById(R.id.tvHallLowDistInfo);

        etHallHighDist.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                try {
                    int high = Integer.parseInt(s.toString().trim());
                    tvHallLowDistInfo.setText("فاصله رید سوئیچ پایین تا اولتراسونیک: " + (high + 50) + " cm (فاصله ثابت دو سنسور روی پایه: 50 cm)");
                } catch (Exception ignored) {}
            }
        });

        btnApply = v.findViewById(R.id.btnApplySettings);
        btnChangeAdminPin = v.findViewById(R.id.btnChangeAdminPin);

        populateFromSettings();

        cbFlowSensorEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            etFlowCheck.setEnabled(isChecked);
        });

        btnChangeAdminPin.setOnClickListener(btn -> {
            String pin = etNewAdminPin.getText() != null ? etNewAdminPin.getText().toString().trim() : "";
            if (AuthManager.getInstance(requireContext()).changeAdminPin(pin)) {
                etNewAdminPin.setText("");
                Toast.makeText(requireContext(), "رمز ۴ رقمی ادمین با موفقیت تغییر یافت", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(requireContext(), "لطفاً یک رمز ۴ رقمی عددی وارد کنید", Toast.LENGTH_SHORT).show();
            }
        });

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

        cbIntakeSensorEnabled.setChecked(SmartScheduleManager.getInstance(requireContext()).isIntakeSensorEnabled());
        cbSetControlEnabled.setChecked(settings.setControlEnabled);
        cbAutoControl.setChecked(settings.autoControlEnabled);
        cbPumpActiveHigh.setChecked(settings.pumpActiveHigh);
        cbEnableWatchdog.setChecked(settings.enableWatchdog);
        cbUsEnabled.setChecked(settings.usEnabled);
        cbUsAlarmEnabled.setChecked(settings.usAlarmEnabled);

        etTankHeight.setText(String.valueOf(settings.tankHeightMm / 10));
        etTankDiameter.setText(String.valueOf(settings.tankDiameterMm / 10));
        etSensorOffset.setText(String.valueOf(settings.sensorOffsetMm / 10));
        etFullDist.setText(String.valueOf(settings.fullDistMm / 10));
        etOffset.setText(String.valueOf(settings.offsetMm / 10));
        etCalibration.setText(String.valueOf(settings.calibration));
        etLowLevel.setText(String.valueOf(settings.lowLevelPct));
        etHighLevel.setText(String.valueOf(settings.highLevelPct));
        cbFlowSensorEnabled.setChecked(settings.flowSensorEnabled);
        etFlowCheck.setEnabled(settings.flowSensorEnabled);
        etFlowCheck.setText(String.valueOf(settings.flowCheckSec));
        etMinFlowLpm.setText(String.format(java.util.Locale.US, "%.2f", settings.minFlowMlMin / 1000.0));
        etRetryMin.setText(String.valueOf(settings.pumpRetryMin));
        etFlowPulse.setText(String.valueOf(settings.flowPulsePerLiter));
        etNrfTimeout.setText(String.valueOf(settings.nrfTimeoutMs));
        etNrfChannel.setText(String.valueOf(settings.nrfChannel));
        spNrfPaLevel.setSelection(Math.max(0, Math.min(3, settings.nrfPaLevel)));
        spNrfDataRate.setSelection(Math.max(0, Math.min(2, settings.nrfDataRate)));
        etUsMinDist.setText(String.valueOf(settings.usMinDistMm / 10));
        etUsMaxDist.setText(String.valueOf(settings.usMaxDistMm / 10));
        etUsAlarmLowPct.setText(String.valueOf(settings.usAlarmLowPct));
        etUsAlarmHighPct.setText(String.valueOf(settings.usAlarmHighPct));
        etHallHighDist.setText(String.valueOf(settings.hallHighDistMm / 10));
        tvHallLowDistInfo.setText("فاصله رید سوئیچ پایین تا اولتراسونیک: " + ((settings.hallHighDistMm / 10) + 50) + " cm (فاصله ثابت دو سنسور روی پایه: 50 cm)");
    }

    private void applySettings() {
        if (!isAdded() || getContext() == null) return;
        // Read from UI
        int checkedId = toggleMode.getCheckedButtonId();
        if (checkedId == R.id.btnModeUs) settings.sensorMode = 0;
        else if (checkedId == R.id.btnModeFloat) settings.sensorMode = 1;
        else settings.sensorMode = 2;

        settings.requireBothAgree = false;
        SmartScheduleManager smartMgr = SmartScheduleManager.getInstance(requireContext());
        smartMgr.setIntakeSensorEnabled(cbIntakeSensorEnabled.isChecked());
        smartMgr.save();
        settings.autoControlEnabled = cbAutoControl.isChecked();
        settings.pumpActiveHigh = cbPumpActiveHigh.isChecked();
        settings.enableWatchdog = cbEnableWatchdog.isChecked();
        settings.usEnabled = cbUsEnabled.isChecked();
        settings.usAlarmEnabled = cbUsAlarmEnabled.isChecked();

        try { settings.tankHeightMm = parseInt(etTankHeight) * 10; } catch (Exception ignored) {}
        try { settings.tankDiameterMm = parseInt(etTankDiameter) * 10; } catch (Exception ignored) {}
        try { settings.sensorOffsetMm = parseInt(etSensorOffset) * 10; } catch (Exception ignored) {}
        try { settings.fullDistMm = parseInt(etFullDist) * 10; } catch (Exception ignored) {}
        try { settings.offsetMm = parseInt(etOffset) * 10; } catch (Exception ignored) {}
        try { settings.calibration = Float.parseFloat(etCalibration.getText().toString()); } catch (Exception ignored) {}
        try { settings.lowLevelPct = parseInt(etLowLevel); } catch (Exception ignored) {}
        try { settings.highLevelPct = parseInt(etHighLevel); } catch (Exception ignored) {}
        settings.flowSensorEnabled = cbFlowSensorEnabled.isChecked();
        settings.setControlEnabled = cbSetControlEnabled.isChecked();
        try { settings.flowCheckSec = parseInt(etFlowCheck); } catch (Exception ignored) {}
        try {
            double lpm = Double.parseDouble(etMinFlowLpm.getText().toString().trim().replace(',', '.'));
            settings.minFlowMlMin = (int) Math.max(0, Math.min(65535, Math.round(lpm * 1000.0)));
        } catch (Exception ignored) {}
        try { settings.pumpRetryMin = parseInt(etRetryMin); } catch (Exception ignored) {}
        try { settings.flowPulsePerLiter = parseInt(etFlowPulse); } catch (Exception ignored) {}
        try { settings.nrfTimeoutMs = parseInt(etNrfTimeout); } catch (Exception ignored) {}
        try { settings.nrfChannel = Math.max(0, Math.min(125, parseInt(etNrfChannel))); } catch (Exception ignored) {}
        settings.nrfPaLevel = spNrfPaLevel.getSelectedItemPosition();
        settings.nrfDataRate = spNrfDataRate.getSelectedItemPosition();
        try { settings.usMinDistMm = parseInt(etUsMinDist) * 10; } catch (Exception ignored) {}
        try { settings.usMaxDistMm = parseInt(etUsMaxDist) * 10; } catch (Exception ignored) {}
        try { settings.usAlarmLowPct = parseInt(etUsAlarmLowPct); } catch (Exception ignored) {}
        try { settings.usAlarmHighPct = parseInt(etUsAlarmHighPct); } catch (Exception ignored) {}
        try { settings.hallHighDistMm = parseInt(etHallHighDist) * 10; } catch (Exception ignored) {}

        // Save locally
        new SettingsStorage(requireContext()).save(settings);

        // Send to ESP32
        BLEConnectionManager mgr = BLEConnectionManager.getInstance(requireContext());
        BLEManager ble = mgr.getBle();
        if (ble.getState() == BLEManager.State.READY) {
            boolean ok = ble.sendJson(JsonParser.buildSettingsJson(settings));
            mgr.syncScheduleToEsp32Async(null);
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
