package com.watertank.control.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.watertank.control.R;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;
import com.watertank.control.model.AlarmEvent;
import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Diagnostics;
import com.watertank.control.model.SystemStatus;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmMapper;
import com.watertank.control.util.AuthManager;
import com.watertank.control.util.Constants;
import com.watertank.control.util.SettingsStorage;
import com.watertank.control.view.TankView;

/**
 * Main dashboard fragment showing tank visualization and live status.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class DashboardFragment extends Fragment implements BLEConnectionManager.DataListener {

    private TankView tankView;
    private TextView tvLevelPct, tvLevelHeight, tvVolume, tvUsDistance, tvFloorRange;
    private TextView tvPump, tvFlow, tvFloatLow, tvFloatHigh, tvUs, tvSensorMode, tvNrf, tvBle;
    private TextView tvConnState, tvActiveAlarms, tvDemoClock, tvDemoForecast;
    private TextView tvSystemState, tvBleState, tvNrfState, tvPumpState, tvErrorState;
    private View indicatorPump, indicatorFlow, indicatorFloatLow, indicatorFloatHigh;
    private View indicatorUS, indicatorNRF, indicatorBLE;
    private View indicatorSystemState, indicatorBleState, indicatorNrfState, indicatorPumpState;
    private View layoutErrorState, cardEquipmentStatus, cardPumpControl, cardAlarms;
    private MaterialButton btnPumpOn, btnPumpOff, btnPumpAuto, btnEmergencyOff, btnResetAlarms;
    private MaterialButton btnConnect, btnDisconnect, btnDemoMode;

    private BLEConnectionManager ble;
    private AppSettings settings;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new SettingsStorage(requireContext()).load();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_dashboard, container, false);

        tankView = v.findViewById(R.id.tankView);
        tvLevelPct = v.findViewById(R.id.tvLevelPercent);
        tvLevelHeight = v.findViewById(R.id.tvLevelHeight);
        tvVolume = v.findViewById(R.id.tvVolumeLiters);
        tvUsDistance = v.findViewById(R.id.tvUsDistance);
        tvFloorRange = v.findViewById(R.id.tvFloorRange);
        tvPump = v.findViewById(R.id.tvPumpStatus);
        tvFlow = v.findViewById(R.id.tvFlowStatus);
        tvFloatLow = v.findViewById(R.id.tvFloatLow);
        tvFloatHigh = v.findViewById(R.id.tvFloatHigh);
        tvUs = v.findViewById(R.id.tvUsSensor);
        tvSensorMode = v.findViewById(R.id.tvSensorMode);
        tvNrf = v.findViewById(R.id.tvNrfStatus);
        tvBle = v.findViewById(R.id.tvBleStatus);
        tvConnState = v.findViewById(R.id.tvConnectionState);
        tvActiveAlarms = v.findViewById(R.id.tvActiveAlarms);

        // New connection control views
        tvSystemState = v.findViewById(R.id.tvSystemState);
        tvBleState = v.findViewById(R.id.tvBleState);
        tvNrfState = v.findViewById(R.id.tvNrfState);
        tvPumpState = v.findViewById(R.id.tvPumpState);
        tvErrorState = v.findViewById(R.id.tvErrorState);
        indicatorSystemState = v.findViewById(R.id.indicatorSystemState);
        indicatorBleState = v.findViewById(R.id.indicatorBleState);
        indicatorNrfState = v.findViewById(R.id.indicatorNrfState);
        indicatorPumpState = v.findViewById(R.id.indicatorPumpState);
        layoutErrorState = v.findViewById(R.id.layoutErrorState);
        cardEquipmentStatus = v.findViewById(R.id.cardEquipmentStatus);
        cardPumpControl = v.findViewById(R.id.cardPumpControl);
        cardAlarms = v.findViewById(R.id.cardAlarms);

        btnConnect = v.findViewById(R.id.btnConnect);
        btnDisconnect = v.findViewById(R.id.btnDisconnect);
        btnDemoMode = v.findViewById(R.id.btnDemoMode);
        tvDemoClock = v.findViewById(R.id.tvDemoClock);
        tvDemoForecast = v.findViewById(R.id.tvDemoForecast);

        indicatorPump = v.findViewById(R.id.indicatorPump);
        indicatorFlow = v.findViewById(R.id.indicatorFlow);
        indicatorFloatLow = v.findViewById(R.id.indicatorFloatLow);
        indicatorFloatHigh = v.findViewById(R.id.indicatorFloatHigh);
        indicatorUS = v.findViewById(R.id.indicatorUS);
        indicatorNRF = v.findViewById(R.id.indicatorNRF);
        indicatorBLE = v.findViewById(R.id.indicatorBLE);

        btnPumpOn = v.findViewById(R.id.btnPumpOn);
        btnPumpOff = v.findViewById(R.id.btnPumpOff);
        btnPumpAuto = v.findViewById(R.id.btnPumpAuto);
        btnEmergencyOff = v.findViewById(R.id.btnEmergencyOff);
        btnResetAlarms = v.findViewById(R.id.btnResetAlarms);

        btnPumpOn.setOnClickListener(btn -> ble.sendPumpOn());
        btnPumpOff.setOnClickListener(btn -> ble.sendPumpOff());
        btnPumpAuto.setOnClickListener(btn -> ble.sendPumpAuto());
        btnEmergencyOff.setOnClickListener(btn -> ble.sendEmergencyOff());
        btnResetAlarms.setOnClickListener(btn -> ble.sendResetAlarms());

        // Connect/Disconnect button handlers
        btnConnect.setOnClickListener(btn -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).attemptConnect();
            }
        });
        btnDisconnect.setOnClickListener(btn -> {
            ble.disconnect();
        });
        btnDemoMode.setOnClickListener(btn -> {
            if (ble.isDemoMode()) {
                ble.stopDemoMode();
            } else {
                ble.startDemoMode();
            }
            applyRoleUi();
        });

        // Apply initial empty state
        applyEmptyState();
        applyRoleUi();
        return v;
    }

    @Override
    public void onResume() {
        super.onResume();
        settings = new SettingsStorage(requireContext()).load();
        updateFloorRangeText(settings.sensorMode);
        ble = BLEConnectionManager.getInstance(requireContext());
        ble.addListener(this);
        // Render last known
        if (ble.getLastTelemetry() != null) {
            onTelemetry(ble.getLastTelemetry());
        }
        BLEManager.State s = ble.getConnectionState();
        onConnectionStateChanged(s);
        updateDemoButtonUi();
    }

    @Override
    public void onPause() {
        super.onPause();
        handler.removeCallbacksAndMessages(null);
        if (ble != null) ble.removeListener(this);
    }

    public void applyRoleUi() {
        if (!isAdded()) return;
        boolean isAdmin = AuthManager.getInstance(requireContext()).isAdmin();
        if (cardEquipmentStatus != null) {
            cardEquipmentStatus.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        }
        if (cardPumpControl != null) {
            cardPumpControl.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        }
        if (cardAlarms != null) {
            cardAlarms.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        }
        if (btnDemoMode != null) {
            btnDemoMode.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        }
        if (!isAdmin && ble != null && ble.isDemoMode()) {
            ble.stopDemoMode();
        }
        updateDemoButtonUi();
    }

    private void updateDemoButtonUi() {
        boolean isAdmin = AuthManager.getInstance(requireContext()).isAdmin();
        if (!isAdmin) {
            if (btnDemoMode != null) btnDemoMode.setVisibility(View.GONE);
            if (tvDemoClock != null) tvDemoClock.setVisibility(View.GONE);
            if (tvDemoForecast != null) tvDemoForecast.setVisibility(View.GONE);
            return;
        }
        if (btnDemoMode == null || ble == null || !isAdded()) return;
        btnDemoMode.setVisibility(View.VISIBLE);
        if (ble.isDemoMode()) {
            btnDemoMode.setText("توقف حالت دمو");
            btnDemoMode.setTextColor(color(R.color.status_warning));
            if (tvDemoClock != null) {
                tvDemoClock.setVisibility(View.VISIBLE);
                tvDemoClock.setText("🕒 " + ble.getDemoClockText());
            }
            if (tvDemoForecast != null) {
                tvDemoForecast.setVisibility(View.VISIBLE);
                tvDemoForecast.setText(ble.getDemoForecastSummaryFa());
            }
        } else {
            btnDemoMode.setText("اجرای حالت دمو (شبیه‌ساز سنسورها)");
            btnDemoMode.setTextColor(color(R.color.brand_accent));
            if (tvDemoClock != null) tvDemoClock.setVisibility(View.GONE);
            if (tvDemoForecast != null) tvDemoForecast.setVisibility(View.GONE);
        }
    }

    private void updateFloorRangeText(int sensorMode) {
        if (tvFloorRange == null || settings == null) return;
        int tankH = settings.tankHeightMm > 0 ? settings.tankHeightMm : Constants.DEFAULT_TANK_HEIGHT;
        int fullDist = Math.max(0, settings.fullDistMm);
        int emptyDist = (settings.sensorOffsetMm > fullDist) ? settings.sensorOffsetMm : tankH;
        int reedHighDist = settings.hallHighDistMm > 0 ? settings.hallHighDistMm : Constants.DEFAULT_HALL_HIGH_DIST;
        int reedLowDist = reedHighDist + Constants.HALL_SPACING_MM;

        double zeroFromFloorCm;
        double hundredFromFloorCm;
        if (sensorMode == Constants.SENSOR_MODE_FLOAT) {
            zeroFromFloorCm = Math.max(0, emptyDist - reedLowDist) / 10.0;
            hundredFromFloorCm = Math.max(0, emptyDist - reedHighDist) / 10.0;
        } else {
            zeroFromFloorCm = 0.0;
            hundredFromFloorCm = Math.max(0, emptyDist - fullDist) / 10.0;
        }
        tvFloorRange.setText(String.format("از کف مخزن: ۰٪ = %.0f cm  |  ۱۰۰٪ = %.0f cm", zeroFromFloorCm, hundredFromFloorCm));
    }

    private void applyEmptyState() {
        tvLevelPct.setText("--%");
        tvLevelHeight.setText("-- cm");
        tvVolume.setText("-- L");
        tvUsDistance.setText("-- cm");
        updateFloorRangeText(settings.sensorMode);
        tvPump.setText(R.string.dash_pump_off);
        tvPump.setTextColor(color(R.color.status_error));
        tvFlow.setText(R.string.dash_flow_no);
        tvFlow.setTextColor(color(R.color.status_error));
    }

    private int color(int c) {
        return ContextCompat.getColor(requireContext(), c);
    }

    private void setIndicator(View v, int colorRes) {
        v.setBackgroundResource(colorRes);
    }

    @Override
    public void onTelemetry(Telemetry t) {
        handler.post(this::updateDemoButtonUi);
        handler.post(() -> {
            // Update tank level
            if (t.levelPct >= 0 && t.levelPct <= 100) {
                tankView.setLevel(t.levelPct);
                tvLevelPct.setText(t.levelPct + "%");
            } else {
                tvLevelPct.setText("--%");
                tankView.setLevel(0);
            }
            tvLevelHeight.setText(String.format("%.1f cm", t.levelMm / 10.0));
            double vol = settings.computeVolumeLiters(t.levelMm);
            tvVolume.setText(String.format("%.1f L", vol));
            tvUsDistance.setText(t.usValid ? String.format("%.1f cm", t.usMm / 10.0) : "-- cm");
            updateFloorRangeText(t.sensorMode);

            // Pump
            if (t.pumpState) {
                tvPump.setText(R.string.dash_pump_on);
                tvPump.setTextColor(color(R.color.status_ok));
                setIndicator(indicatorPump, R.drawable.indicator_dot_green);
            } else {
                tvPump.setText(R.string.dash_pump_off);
                tvPump.setTextColor(color(R.color.status_error));
                setIndicator(indicatorPump, R.drawable.indicator_dot_red);
            }

            // Flow
            if (t.flowDetected) {
                tvFlow.setText(R.string.dash_flow_detected);
                tvFlow.setTextColor(color(R.color.status_ok));
                setIndicator(indicatorFlow, R.drawable.indicator_dot_green);
            } else {
                tvFlow.setText(R.string.dash_flow_no);
                tvFlow.setTextColor(color(R.color.status_neutral));
                setIndicator(indicatorFlow, R.drawable.indicator_dot_grey);
            }

            // Floats
            updateFloatRow(tvFloatLow, indicatorFloatLow, t.floatLow);
            updateFloatRow(tvFloatHigh, indicatorFloatHigh, t.floatHigh);

            // Ultrasonic
            if (t.usValid) {
                tvUs.setText(R.string.dash_us_valid);
                tvUs.setTextColor(color(R.color.status_ok));
                setIndicator(indicatorUS, R.drawable.indicator_dot_green);
            } else {
                tvUs.setText(R.string.dash_us_invalid);
                tvUs.setTextColor(color(R.color.status_error));
                setIndicator(indicatorUS, R.drawable.indicator_dot_red);
            }

            // Sensor mode
            switch (t.sensorMode) {
                case 0: tvSensorMode.setText(R.string.dash_mode_us); break;
                case 1: tvSensorMode.setText(R.string.dash_mode_float); break;
                case 2: tvSensorMode.setText(R.string.dash_mode_hybrid); break;
            }

            // NRF link
            if (t.nrfLinkUp) {
                tvNrf.setText(R.string.dash_connected);
                tvNrf.setTextColor(color(R.color.status_ok));
                setIndicator(indicatorNRF, R.drawable.indicator_dot_green);
            } else {
                tvNrf.setText(R.string.dash_disconnected);
                tvNrf.setTextColor(color(R.color.status_error));
                setIndicator(indicatorNRF, R.drawable.indicator_dot_red);
            }

            // BLE link (always connected since we got telemetry)
            tvBle.setText(R.string.dash_connected);
            tvBle.setTextColor(color(R.color.status_ok));
            setIndicator(indicatorBLE, R.drawable.indicator_dot_green);

            // Alarms
            if (t.alarms == 0) {
                tvActiveAlarms.setText(R.string.dash_no_alarm);
                tvActiveAlarms.setTextColor(color(R.color.status_ok));
            } else {
                tvActiveAlarms.setText(AlarmMapper.getAllNames(t.alarms));
                tvActiveAlarms.setTextColor(color(R.color.status_error));
            }

            // ===== Update Connection Card states =====

            // System state from ESP32
            String sysStateText;
            int sysStateColor;
            int sysIndicator;
            switch (t.systemState) {
                case Constants.STATE_WAITING_FOR_APP:
                    sysStateText = "منتظر اتصال اپراتور";
                    sysStateColor = color(R.color.status_error);
                    sysIndicator = R.drawable.indicator_dot_red;
                    break;
                case Constants.STATE_APP_CONNECTED:
                    sysStateText = "اپراتور متصل - بررسی NRF...";
                    sysStateColor = color(R.color.status_warning);
                    sysIndicator = R.drawable.indicator_dot_yellow;
                    break;
                case Constants.STATE_NRF_CHECKING:
                    sysStateText = "در حال بررسی گیرنده NRF...";
                    sysStateColor = color(R.color.status_warning);
                    sysIndicator = R.drawable.indicator_dot_yellow;
                    break;
                case Constants.STATE_SYSTEM_READY:
                    sysStateText = "سیستم آماده";
                    sysStateColor = color(R.color.status_ok);
                    sysIndicator = R.drawable.indicator_dot_green;
                    break;
                case Constants.STATE_PUMP_RUNNING:
                    sysStateText = "پمپ در حال کار";
                    sysStateColor = color(R.color.brand_primary);
                    sysIndicator = R.drawable.indicator_dot_blue;
                    break;
                case Constants.STATE_ALARM:
                    sysStateText = "آلارم فعال";
                    sysStateColor = color(R.color.status_error);
                    sysIndicator = R.drawable.indicator_dot_red;
                    break;
                case Constants.STATE_COMM_FAULT:
                    sysStateText = "خطای ارتباط NRF";
                    sysStateColor = color(R.color.status_error);
                    sysIndicator = R.drawable.indicator_dot_red;
                    break;
                case Constants.STATE_SENSOR_FAULT:
                    sysStateText = "خطای سنسور";
                    sysStateColor = color(R.color.status_error);
                    sysIndicator = R.drawable.indicator_dot_red;
                    break;
                case Constants.STATE_EMERGENCY:
                    sysStateText = "خاموش اضطراری";
                    sysStateColor = color(R.color.status_error);
                    sysIndicator = R.drawable.indicator_dot_red;
                    break;
                default:
                    sysStateText = "در حال بوت...";
                    sysStateColor = color(R.color.status_neutral);
                    sysIndicator = R.drawable.indicator_dot_grey;
                    break;
            }
            tvSystemState.setText(sysStateText);
            tvSystemState.setTextColor(sysStateColor);
            setIndicator(indicatorSystemState, sysIndicator);

            // NRF state
            if (t.nrfLinkUp) {
                tvNrfState.setText("متصل");
                tvNrfState.setTextColor(color(R.color.status_ok));
                setIndicator(indicatorNrfState, R.drawable.indicator_dot_green);
            } else {
                tvNrfState.setText("قطع");
                tvNrfState.setTextColor(color(R.color.status_error));
                setIndicator(indicatorNrfState, R.drawable.indicator_dot_red);
            }

            // Pump state
            if (t.pumpState) {
                tvPumpState.setText("روشن");
                tvPumpState.setTextColor(color(R.color.status_ok));
                setIndicator(indicatorPumpState, R.drawable.indicator_dot_green);
            } else {
                tvPumpState.setText("خاموش");
                tvPumpState.setTextColor(color(R.color.status_neutral));
                setIndicator(indicatorPumpState, R.drawable.indicator_dot_grey);
            }

            // Error state
            if (t.alarms != 0) {
                layoutErrorState.setVisibility(View.VISIBLE);
                tvErrorState.setText(AlarmMapper.getAllNames(t.alarms));
                tvErrorState.setTextColor(color(R.color.status_error));
            } else {
                layoutErrorState.setVisibility(View.GONE);
            }
        });
    }

    private void updateFloatRow(TextView tv, View indicator, boolean active) {
        if (active) {
            tv.setText(R.string.dash_float_active);
            tv.setTextColor(color(R.color.brand_primary));
            setIndicator(indicator, R.drawable.indicator_dot_blue);
        } else {
            tv.setText(R.string.dash_float_inactive);
            tv.setTextColor(color(R.color.status_neutral));
            setIndicator(indicator, R.drawable.indicator_dot_grey);
        }
    }

    @Override
    public void onStatus(SystemStatus s) {
        // Update sensor mode from status if needed
    }

    @Override
    public void onDiagnostics(Diagnostics d) {
        // Diagnostics handled by DiagnosticsFragment
    }

    @Override
    public void onAlarm(AlarmEvent e) {
        // Alarms handled by AlarmsFragment
    }

    @Override
    public void onConnectionStateChanged(BLEManager.State state) {
        handler.post(() -> {
            String stateText;
            int stateColor;
            boolean connected;
            boolean canConnect;

            switch (state) {
                case READY:
                    stateText = (ble != null && ble.isDemoMode()) ? "حالت دمو فعال" : "متصل";
                    stateColor = color(R.color.status_ok);
                    connected = true;
                    canConnect = false;
                    break;
                case SCANNING:
                    stateText = "در حال جستجو...";
                    stateColor = color(R.color.status_warning);
                    connected = false;
                    canConnect = false;
                    break;
                case CONNECTING:
                case DISCOVERING:
                    stateText = "در حال اتصال...";
                    stateColor = color(R.color.status_warning);
                    connected = false;
                    canConnect = false;
                    break;
                case DISCONNECTED:
                    stateText = "قطع شده";
                    stateColor = color(R.color.status_error);
                    connected = false;
                    canConnect = true;
                    break;
                case ERROR:
                    stateText = "خطا";
                    stateColor = color(R.color.status_error);
                    connected = false;
                    canConnect = true;
                    break;
                default:
                    stateText = "نامشخص";
                    stateColor = color(R.color.status_neutral);
                    connected = false;
                    canConnect = true;
                    break;
            }

            // Update top-right connection state
            tvConnState.setText(stateText);
            tvConnState.setTextColor(stateColor);

            // Update BLE state row in connection card
            tvBleState.setText(stateText);
            tvBleState.setTextColor(stateColor);
            setIndicator(indicatorBleState,
                connected ? R.drawable.indicator_dot_green :
                (canConnect ? R.drawable.indicator_dot_red : R.drawable.indicator_dot_yellow));

            // Update button states
            btnConnect.setEnabled(canConnect);
            btnDisconnect.setEnabled(connected);
            updateDemoButtonUi();

            // Update system state display
            if (!connected) {
                tvSystemState.setText("منتظر اتصال اپراتور...");
                tvSystemState.setTextColor(color(R.color.status_error));
                setIndicator(indicatorSystemState, R.drawable.indicator_dot_red);

                // Reset other states
                tvNrfState.setText("بررسی نشده");
                tvNrfState.setTextColor(color(R.color.status_neutral));
                setIndicator(indicatorNrfState, R.drawable.indicator_dot_grey);

                tvPumpState.setText("نامشخص");
                tvPumpState.setTextColor(color(R.color.status_neutral));
                setIndicator(indicatorPumpState, R.drawable.indicator_dot_grey);

                layoutErrorState.setVisibility(View.GONE);
            } else {
                tvSystemState.setText("اپراتور متصل شد - بررسی سیستم...");
                tvSystemState.setTextColor(color(R.color.status_warning));
                setIndicator(indicatorSystemState, R.drawable.indicator_dot_yellow);
            }
        });
    }

    @Override
    public void onError(String message) {
        handler.post(() -> {
            if (isAdded()) {
                android.widget.Toast.makeText(requireContext(), message,
                    android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }
}
