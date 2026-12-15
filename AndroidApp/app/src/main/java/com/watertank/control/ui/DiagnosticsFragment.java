package com.watertank.control.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.watertank.control.R;
import com.watertank.control.ai.SmartScheduleManager;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;
import com.watertank.control.model.AlarmEvent;
import com.watertank.control.model.AppSettings;
import com.watertank.control.model.Diagnostics;
import com.watertank.control.model.SystemStatus;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmMapper;
import com.watertank.control.util.Constants;
import com.watertank.control.util.SettingsStorage;

import java.util.Locale;

/**
 * Diagnostics fragment - shows link quality, RSSI, firmware info, radio config, and sensors.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class DiagnosticsFragment extends Fragment implements BLEConnectionManager.DataListener {

    private TextView tvDeveloper, tvFwVersion, tvNrfQuality, tvRssi, tvLastRx, tvNrfRadioInfo;
    private TextView tvUptime, tvResetReason, tvWatchdog, tvFreeHeap, tvChipModel;
    private TextView tvSensorStatus, tvErrors;
    private ProgressBar progressNrf;
    private MaterialButton btnRefresh;

    private BLEConnectionManager ble;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_diagnostics, container, false);

        tvDeveloper = v.findViewById(R.id.tvDeveloperName);
        tvFwVersion = v.findViewById(R.id.tvFwVersion);
        tvNrfQuality = v.findViewById(R.id.tvNrfQuality);
        tvRssi = v.findViewById(R.id.tvRssi);
        tvLastRx = v.findViewById(R.id.tvLastRx);
        tvNrfRadioInfo = v.findViewById(R.id.tvNrfRadioInfo);
        tvUptime = v.findViewById(R.id.tvUptime);
        tvResetReason = v.findViewById(R.id.tvResetReason);
        tvWatchdog = v.findViewById(R.id.tvWatchdog);
        tvFreeHeap = v.findViewById(R.id.tvFreeHeap);
        tvChipModel = v.findViewById(R.id.tvChipModel);
        tvSensorStatus = v.findViewById(R.id.tvSensorStatus);
        tvErrors = v.findViewById(R.id.tvErrors);
        progressNrf = v.findViewById(R.id.progressNrfQuality);
        btnRefresh = v.findViewById(R.id.btnRefreshDiag);

        btnRefresh.setOnClickListener(btn -> {
            if (ble != null) ble.requestDiagnostics();
        });

        return v;
    }

    @Override
    public void onResume() {
        super.onResume();
        ble = BLEConnectionManager.getInstance(requireContext());
        ble.addListener(this);

        tvFwVersion.setText("نسخه Firmware: " + Constants.APP_VERSION + " (آفلاین)");

        Diagnostics d = ble.getLastDiagnostics();
        if (d != null) onDiagnostics(d);

        Telemetry t = ble.getLastTelemetry();
        if (t != null) onTelemetry(t);

        SystemStatus s = ble.getLastStatus();
        if (s != null) onStatus(s);

        if (ble.getBle().getState() == BLEManager.State.READY) {
            ble.requestDiagnostics();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (ble != null) ble.removeListener(this);
    }

    @Override
    public void onTelemetry(Telemetry t) {
        handler.post(() -> {
            if (!isAdded() || getContext() == null) return;
            tvNrfQuality.setText(t.nrfQuality + "%");
            progressNrf.setProgress(t.nrfQuality);
            tvRssi.setText(t.rssi + " dBm");
            long sec = t.uptimeMs / 1000;
            tvUptime.setText(String.format(Locale.US, "%02d:%02d:%02d",
                    sec / 3600, (sec % 3600) / 60, sec % 60));
            if (t.nrfLinkUp) {
                tvLastRx.setText("هم‌اکنون");
            } else if ("-".equals(tvLastRx.getText().toString()) || "هم‌اکنون".equals(tvLastRx.getText().toString())) {
                tvLastRx.setText("قطع ارتباط");
            }

            AppSettings appSettings = new SettingsStorage(requireContext()).load();
            boolean intakeEnabled = SmartScheduleManager.getInstance(requireContext()).isIntakeSensorEnabled();

            StringBuilder sb = new StringBuilder();
            // Flowmeter & dry-run / set-control sensors first
            if (appSettings.flowSensorEnabled) {
                String flowStr = String.format(Locale.US, "%.2f L/min", t.flowRateMlMin / 1000.0);
                sb.append("فلومتر: ").append(t.flowDetected ? "جریان دارد" : "بدون جریان")
                  .append(" (").append(flowStr).append(")\n");
            } else {
                sb.append("فلومتر: غیرفعال\n");
            }

            if (intakeEnabled) {
                sb.append("سنسور تشخیص خشکی قبل از پمپ: ")
                  .append(t.intakeWaterOk ? "آب دارد" : "قطع آب").append("\n");
            } else {
                sb.append("سنسور تشخیص خشکی قبل از پمپ: متصل نیست\n");
            }

            if (appSettings.setControlEnabled) {
                sb.append("سنسور ۱ ست کنترل: متصل (")
                  .append(t.intakeWaterOk ? "آب دارد" : "قطع").append(")\n");
                sb.append("سنسور ۲ ست کنترل: متصل\n");
            } else {
                sb.append("سنسور ۱ ست کنترل: متصل نیست\n");
                sb.append("سنسور ۲ ست کنترل: متصل نیست\n");
            }

            // Tank level sensors
            sb.append("حالت سنسور: ").append(modeName(t.sensorMode)).append("\n");
            sb.append("اولتراسونیک: ").append(t.usValid ? "معتبر" : "نامعتبر")
              .append(" (").append(t.usMm).append(" mm)\n");
            sb.append("رید سوئیچ پایین: ").append(t.floatLow ? "فعال" : "غیرفعال").append("\n");
            sb.append("رید سوئیچ بالا: ").append(t.floatHigh ? "فعال" : "غیرفعال").append("\n");
            sb.append("سطح: ").append(t.levelMm).append(" mm (").append(t.levelPct).append("%)");
            tvSensorStatus.setText(sb.toString());

            tvErrors.setText(AlarmMapper.getAllNames(t.alarms));
        });
    }

    private String modeName(int m) {
        switch (m) {
            case 0: return "Ultrasonic";
            case 1: return "رید سوئیچ";
            case 2: return "Hybrid";
            default: return "Unknown";
        }
    }

    private String formatLastRx(long ms) {
        if (ms <= 0) return "بدون دریافت";
        if (ms < 1000) return ms + " ms پیش";
        if (ms < 60000) return String.format(Locale.US, "%.1f ثانیه پیش", ms / 1000.0);
        long totalSec = ms / 1000;
        return (totalSec / 60) + " دقیقه و " + (totalSec % 60) + " ثانیه پیش";
    }

    private String formatRadioInfo(int ch, int pa, int dr, boolean pending) {
        String[] paNames = {"MIN", "LOW", "HIGH", "MAX"};
        String[] drNames = {"250kbps", "1Mbps", "2Mbps"};
        String paStr = (pa >= 0 && pa < paNames.length) ? paNames[pa] : String.valueOf(pa);
        String drStr = (dr >= 0 && dr < drNames.length) ? drNames[dr] : String.valueOf(dr);
        String info = "کانال " + ch + " | توان " + paStr + " | نرخ " + drStr;
        if (pending) info += " (در انتظار اعمال)";
        return info;
    }

    @Override
    public void onStatus(SystemStatus s) {
        handler.post(() -> {
            if (!isAdded()) return;
            if (s.fwVersion != null && !s.fwVersion.isEmpty()) {
                tvFwVersion.setText("نسخه Firmware: " + s.fwVersion);
            }
            tvLastRx.setText(formatLastRx(s.nrfLastRxMs));
            tvNrfRadioInfo.setText(formatRadioInfo(s.activeChannel, s.activePaLevel, s.activeDataRate, s.nrfPending));
        });
    }

    @Override
    public void onDiagnostics(Diagnostics d) {
        handler.post(() -> {
            if (!isAdded()) return;
            tvDeveloper.setText("توسعه‌دهنده: " + (d.fwAuthor != null && !d.fwAuthor.isEmpty()
                ? d.fwAuthor : "احسان ابوالحسنی"));
            tvFwVersion.setText("نسخه Firmware: " + (d.fwVersion != null && !d.fwVersion.isEmpty()
                ? d.fwVersion : Constants.APP_VERSION + " (آفلاین)"));

            long sec = d.uptimeMs / 1000;
            long hours = sec / 3600;
            long mins = (sec % 3600) / 60;
            long secs = sec % 60;
            tvUptime.setText(String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs));

            tvResetReason.setText(d.resetReason != null && !d.resetReason.isEmpty() ? d.resetReason : "-");
            tvWatchdog.setText(d.wdtReset ? "ریست شده (" + d.bootCount + " بار)" : "OK");
            tvFreeHeap.setText(d.freeHeap + " bytes");
            tvChipModel.setText(d.chipModel != null && !d.chipModel.isEmpty() ? d.chipModel : "-");

            tvNrfQuality.setText(d.nrfQuality + "%");
            progressNrf.setProgress(d.nrfQuality);
            tvRssi.setText(d.nrfRssi + " dBm");
            tvLastRx.setText(formatLastRx(d.nrfLastRxMs));
            tvNrfRadioInfo.setText(formatRadioInfo(d.nrfChannel, d.nrfPaLevel, d.nrfDataRate, d.nrfPending));

            StringBuilder err = new StringBuilder();
            err.append("TX Total: ").append(d.nrfTxTotal).append("\n");
            err.append("TX Failed: ").append(d.nrfTxFailed).append("\n");
            err.append("RX Count: ").append(d.nrfRxCount).append("\n");
            err.append("Alarms: 0x").append(Integer.toHexString(d.alarms)).append("\n");
            err.append(AlarmMapper.getAllNames(d.alarms));
            tvErrors.setText(err.toString());
        });
    }

    @Override
    public void onAlarm(AlarmEvent e) {}

    @Override
    public void onConnectionStateChanged(BLEManager.State state) {}

    @Override
    public void onError(String message) {}
}
