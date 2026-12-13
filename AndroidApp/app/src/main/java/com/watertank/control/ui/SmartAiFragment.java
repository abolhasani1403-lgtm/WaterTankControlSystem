package com.watertank.control.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.watertank.control.R;
import com.watertank.control.ai.SmartScheduleManager;
import com.watertank.control.ble.BLEConnectionManager;

/**
 * Smart AI & 24h Outage/Consumption Management Fragment (with GapGPT API support).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SmartAiFragment extends Fragment {

    private TextView tvSmartPhase, tvSmartThresholds, tvSimHourLabel, tvAiSummary;
    private CheckBox cbAiEnabled, cbUseSimHour, cbIsHoliday;
    private SeekBar seekSimHour;
    private TextInputEditText etWaterCutHours, etPowerCutHours, etApiKey, etApiModel, etApiUrl;
    private MaterialButton btnRunAiAnalyze;

    private SmartScheduleManager smartMgr;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_smart_ai, container, false);
        smartMgr = SmartScheduleManager.getInstance(requireContext());

        tvSmartPhase = v.findViewById(R.id.tvSmartPhase);
        tvSmartThresholds = v.findViewById(R.id.tvSmartThresholds);
        tvSimHourLabel = v.findViewById(R.id.tvSimHourLabel);
        tvAiSummary = v.findViewById(R.id.tvAiSummary);

        cbAiEnabled = v.findViewById(R.id.cbAiEnabled);
        cbUseSimHour = v.findViewById(R.id.cbUseSimHour);
        cbIsHoliday = v.findViewById(R.id.cbIsHoliday);
        seekSimHour = v.findViewById(R.id.seekSimHour);

        etWaterCutHours = v.findViewById(R.id.etWaterCutHours);
        etPowerCutHours = v.findViewById(R.id.etPowerCutHours);
        etApiKey = v.findViewById(R.id.etApiKey);
        etApiModel = v.findViewById(R.id.etApiModel);
        etApiUrl = v.findViewById(R.id.etApiUrl);
        btnRunAiAnalyze = v.findViewById(R.id.btnRunAiAnalyze);

        populateUi();

        seekSimHour.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                smartMgr.setDemoSimHour(progress);
                if (fromUser) {
                    smartMgr.save();
                    BLEConnectionManager.getInstance(requireContext()).refreshDemoFromSettings();
                }
                updateStatusCard();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        cbUseSimHour.setOnCheckedChangeListener((btn, checked) -> {
            smartMgr.setDemoUseSimHour(checked);
            smartMgr.save();
            updateStatusCard();
        });

        btnRunAiAnalyze.setOnClickListener(btn -> saveAndRunAi());

        return v;
    }

    private void populateUi() {
        cbAiEnabled.setChecked(smartMgr.isAiEnabled());
        cbUseSimHour.setChecked(smartMgr.isDemoUseSimHour());
        cbIsHoliday.setChecked(smartMgr.isHoliday());
        seekSimHour.setProgress(smartMgr.getDemoSimHour());
        etWaterCutHours.setText(smartMgr.getWaterCutText());
        etPowerCutHours.setText(smartMgr.getPowerCutText());
        etApiKey.setText(smartMgr.getApiKey());
        etApiModel.setText(smartMgr.getApiModel());
        etApiUrl.setText(smartMgr.getApiUrl());
        tvAiSummary.setText(smartMgr.getAiSummary());
        updateStatusCard();
    }

    private void updateStatusCard() {
        int h = smartMgr.getActiveHour();
        tvSimHourLabel.setText(String.format("ساعت شبیه‌سازی: %02d:00", smartMgr.getDemoSimHour()));
        tvSmartPhase.setText(String.format("ساعت %02d:00 — %s", h, smartMgr.getPhaseNameForHour(h)));
        tvSmartThresholds.setText(String.format(
                "حد پایین پویا: %d%%  |  هدف پر شدن: %d%%  |  مصرف: %.1f%%/ساعت",
                smartMgr.getMinPctForHour(h),
                smartMgr.getTargetPctForHour(h),
                smartMgr.getConsumptionPctForHour(h)
        ));
    }

    private void saveAndRunAi() {
        smartMgr.setAiEnabled(cbAiEnabled.isChecked());
        smartMgr.setDemoUseSimHour(cbUseSimHour.isChecked());
        smartMgr.setHoliday(cbIsHoliday.isChecked());
        smartMgr.setWaterCutText(getTxt(etWaterCutHours));
        smartMgr.setPowerCutText(getTxt(etPowerCutHours));
        smartMgr.setApiKey(getTxt(etApiKey));
        smartMgr.setApiModel(getTxt(etApiModel));
        smartMgr.setApiUrl(getTxt(etApiUrl));
        smartMgr.recomputeLocalSchedule();
        updateStatusCard();
        BLEConnectionManager.getInstance(requireContext()).refreshDemoFromSettings();

        if (smartMgr.getApiKey().isEmpty()) {
            tvAiSummary.setText(smartMgr.getAiSummary());
            Toast.makeText(requireContext(), "تنظیمات ذخیره شد (الگوریتم محلی فعال)", Toast.LENGTH_SHORT).show();
            return;
        }

        btnRunAiAnalyze.setEnabled(false);
        btnRunAiAnalyze.setText("در حال تحلیل با گپ‌جی‌پی‌تی...");
        smartMgr.analyzeWithGapGptAsync(new SmartScheduleManager.AiCallback() {
            @Override
            public void onSuccess(String summaryFa) {
                if (!isAdded()) return;
                btnRunAiAnalyze.setEnabled(true);
                btnRunAiAnalyze.setText("ذخیره و بهینه‌سازی برنامه با هوش مصنوعی");
                tvAiSummary.setText(summaryFa);
                updateStatusCard();
                BLEConnectionManager.getInstance(requireContext()).refreshDemoFromSettings();
                Toast.makeText(requireContext(), "برنامه ۲۴ ساعته با هوش مصنوعی بهینه شد", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String errorMsg) {
                if (!isAdded()) return;
                btnRunAiAnalyze.setEnabled(true);
                btnRunAiAnalyze.setText("ذخیره و بهینه‌سازی برنامه با هوش مصنوعی");
                tvAiSummary.setText(errorMsg);
                updateStatusCard();
                Toast.makeText(requireContext(), errorMsg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private String getTxt(TextInputEditText et) {
        return et.getText() != null ? et.getText().toString().trim() : "";
    }
}
