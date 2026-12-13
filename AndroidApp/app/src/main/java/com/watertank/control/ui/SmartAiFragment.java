package com.watertank.control.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CalendarView;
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
import com.watertank.control.ble.BLEManager;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Smart AI, 7x24 EMA Learning & Operator Calendar Management Fragment.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SmartAiFragment extends Fragment {

    private TextView tvSmartPhase, tvSmartThresholds, tvProbeAndFallbackStatus, tvSeasonalStats;
    private TextView tvSimHourLabel, tvAiSummary, tvSelectedDateInfo, tvSpecialDatesList;
    private CheckBox cbAiEnabled, cbIntakeSensorEnabled, cbUseSimHour, cbIsHoliday;
    private SeekBar seekSimHour;
    private CalendarView calendarSpecialDays;
    private MaterialButton btnToggleSpecialDay, btnSyncToEsp32, btnRunAiAnalyze;
    private TextInputEditText etWaterCutHours, etPowerCutHours, etApiKey, etApiModel, etApiUrl;

    private SmartScheduleManager smartMgr;
    private String selectedDateKey;
    private int selectedDow;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_smart_ai, container, false);
        smartMgr = SmartScheduleManager.getInstance(requireContext());

        tvSmartPhase = v.findViewById(R.id.tvSmartPhase);
        tvSmartThresholds = v.findViewById(R.id.tvSmartThresholds);
        tvProbeAndFallbackStatus = v.findViewById(R.id.tvProbeAndFallbackStatus);
        tvSimHourLabel = v.findViewById(R.id.tvSimHourLabel);
        tvAiSummary = v.findViewById(R.id.tvAiSummary);
        tvSelectedDateInfo = v.findViewById(R.id.tvSelectedDateInfo);
        tvSpecialDatesList = v.findViewById(R.id.tvSpecialDatesList);

        tvSeasonalStats = v.findViewById(R.id.tvSeasonalStats);
        cbAiEnabled = v.findViewById(R.id.cbAiEnabled);
        cbIntakeSensorEnabled = v.findViewById(R.id.cbIntakeSensorEnabled);
        btnSyncToEsp32 = v.findViewById(R.id.btnSyncToEsp32);
        cbUseSimHour = v.findViewById(R.id.cbUseSimHour);
        cbIsHoliday = v.findViewById(R.id.cbIsHoliday);
        seekSimHour = v.findViewById(R.id.seekSimHour);
        calendarSpecialDays = v.findViewById(R.id.calendarSpecialDays);
        btnToggleSpecialDay = v.findViewById(R.id.btnToggleSpecialDay);

        etWaterCutHours = v.findViewById(R.id.etWaterCutHours);
        etPowerCutHours = v.findViewById(R.id.etPowerCutHours);
        etApiKey = v.findViewById(R.id.etApiKey);
        etApiModel = v.findViewById(R.id.etApiModel);
        etApiUrl = v.findViewById(R.id.etApiUrl);
        btnRunAiAnalyze = v.findViewById(R.id.btnRunAiAnalyze);

        Calendar today = Calendar.getInstance();
        selectedDateKey = SmartScheduleManager.getTodayDateKey();
        selectedDow = SmartScheduleManager.getPersianDow(today);

        populateUi();

        calendarSpecialDays.setOnDateChangeListener((view, year, month, dayOfMonth) -> {
            Calendar cal = Calendar.getInstance();
            cal.set(year, month, dayOfMonth);
            selectedDateKey = SmartScheduleManager.formatDateKey(year, month, dayOfMonth);
            selectedDow = SmartScheduleManager.getPersianDow(cal);
            updateCalendarInfo();
        });

        btnToggleSpecialDay.setOnClickListener(btn -> {
            boolean marked = smartMgr.toggleSpecialDate(selectedDateKey);
            updateCalendarInfo();
            updateStatusCard();
            BLEConnectionManager.getInstance(requireContext()).refreshDemoFromSettings();
        BLEConnectionManager.getInstance(requireContext()).syncScheduleToEsp32Async(null);
            String msg = marked
                    ? "تاریخ " + selectedDateKey + " به‌عنوان روز خاص (مصرف بالا) ثبت شد"
                    : "علامت روز خاص از تاریخ " + selectedDateKey + " برداشته شد";
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
        });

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

        btnSyncToEsp32.setOnClickListener(btn -> {
            smartMgr.setAiEnabled(cbAiEnabled.isChecked());
        smartMgr.setIntakeSensorEnabled(cbIntakeSensorEnabled.isChecked());
            smartMgr.setIntakeSensorEnabled(cbIntakeSensorEnabled.isChecked());
            smartMgr.recomputeLocalSchedule();
            BLEConnectionManager.getInstance(requireContext()).syncScheduleToEsp32Async(ok -> {
                if (!isAdded()) return;
                Toast.makeText(requireContext(),
                        ok ? "برنامه ۲۴ ساعته و ساعت روی ESP32 ذخیره شد"
                           : "بلوتوث متصل نیست؛ برنامه در اتصال بعدی خودکار ارسال می‌شود",
                        Toast.LENGTH_SHORT).show();
            });
        });

        btnRunAiAnalyze.setOnClickListener(btn -> saveAndRunAi());

        return v;
    }

    private void populateUi() {
        cbAiEnabled.setChecked(smartMgr.isAiEnabled());
        cbIntakeSensorEnabled.setChecked(smartMgr.isIntakeSensorEnabled());
        cbUseSimHour.setChecked(smartMgr.isDemoUseSimHour());
        cbIsHoliday.setChecked(smartMgr.isHoliday());
        seekSimHour.setProgress(smartMgr.getDemoSimHour());
        etWaterCutHours.setText(smartMgr.getWaterCutText());
        etPowerCutHours.setText(smartMgr.getPowerCutText());
        etApiKey.setText(smartMgr.getApiKey());
        etApiModel.setText(smartMgr.getApiModel());
        etApiUrl.setText(smartMgr.getApiUrl());
        tvAiSummary.setText(smartMgr.getAiSummary());
        updateCalendarInfo();
        updateStatusCard();
    }

    private void updateCalendarInfo() {
        String dayName = SmartScheduleManager.getPersianDayName(selectedDow);
        boolean isWeekend = (selectedDow == 5 || selectedDow == 6);
        boolean isSpecial = smartMgr.isSpecialDate(selectedDateKey);

        String statusTag;
        if (isSpecial) {
            statusTag = "روز خاص علامت‌گذاری‌شده (ضریب مصرف بالا)";
        } else if (selectedDow == 6) {
            statusTag = "جمعه (تعطیل خودکار — ضریب ۱.۳x)";
        } else if (selectedDow == 5) {
            statusTag = "پنج‌شنبه (مصرف بالاتر خودکار — ضریب ۱.۱۵x)";
        } else {
            statusTag = "روز عادی هفته";
        }

        tvSelectedDateInfo.setText(String.format(Locale.US,
                "تاریخ: %s (%s) — %s", selectedDateKey, dayName, statusTag));

        btnToggleSpecialDay.setText(isSpecial
                ? "حذف علامت روز خاص برای " + selectedDateKey
                : "علامت‌گذاری " + selectedDateKey + " به‌عنوان روز خاص");

        List<String> specials = smartMgr.getSpecialDatesList();
        if (specials.isEmpty()) {
            tvSpecialDatesList.setText("روزهای خاص ثبت‌شده: موردی ثبت نشده");
        } else {
            StringBuilder sb = new StringBuilder("روزهای خاص ثبت‌شده: ");
            for (int i = 0; i < specials.size(); i++) {
                if (i > 0) sb.append(" ، ");
                sb.append(specials.get(i));
            }
            tvSpecialDatesList.setText(sb.toString());
        }
        if (isWeekend && !isSpecial) {
            btnToggleSpecialDay.setText("افزودن تاکید روز خاص برای " + selectedDateKey);
        }
    }

    private void updateStatusCard() {
        int h = smartMgr.getActiveHour();
        String todayName = SmartScheduleManager.getPersianDayName(smartMgr.getTodayPersianDow());
        tvSimHourLabel.setText(String.format(Locale.US, "ساعت شبیه‌سازی: %02d:00", smartMgr.getDemoSimHour()));
        tvSmartPhase.setText(String.format(Locale.US, "امروز %s | ساعت %02d:00 — %s",
                todayName, h, smartMgr.getPhaseNameForHour(h)));
        tvSmartThresholds.setText(String.format(Locale.US,
                "حد پایین پویا: %d%%  |  هدف: %d%%  |  مصرف EMA: %.1f%%/h",
                smartMgr.getMinPctForHour(h),
                smartMgr.getTargetPctForHour(h),
                smartMgr.getConsumptionPctForHour(h)
        ));

        BLEConnectionManager bleMgr = BLEConnectionManager.getInstance(requireContext());
        boolean connected = bleMgr.isDemoMode() || bleMgr.getBle().getState() == BLEManager.State.READY;
        String extra = smartMgr.isSpikeBoostActive() ? " | " + smartMgr.getLastSpikeInfo() : "";
        tvProbeAndFallbackStatus.setText(
                smartMgr.getProbeStatusText(h) + "\n" + smartMgr.getControlModeStatus(connected) + extra);
        tvSeasonalStats.setText(smartMgr.getHistorySummaryFa());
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
            Toast.makeText(requireContext(), "تنظیمات ذخیره شد (الگوریتم محلی EMA ۷×۲۴ فعال)", Toast.LENGTH_SHORT).show();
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
