package com.watertank.control.ui;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.GridLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.watertank.control.R;
import com.watertank.control.ai.TelegramNotificationManager;
import com.watertank.control.ai.DepletionAlertEngine;
import com.watertank.control.ai.SmartScheduleManager;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;
import com.watertank.control.util.AuthManager;
import com.watertank.control.util.PersianCalendarHelper;

import java.util.List;
import java.util.Locale;

/**
 * Smart AI, 7x24 EMA Learning & Shamsi (Jalali) Operator Calendar Fragment (Tehran Time).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class SmartAiFragment extends Fragment {

    private TextView tvSmartPhase, tvSmartThresholds, tvProbeAndFallbackStatus, tvSeasonalStats, tvDepletionStatus;
    private TextView tvSimHourLabel, tvDemoSpeedLabel, tvDemoConsMultLabel, tvAiSummary, tvSelectedDateInfo, tvSpecialDatesList, tvJalaliMonthYear;
    private CheckBox cbAiEnabled, cbIntakeSensorEnabled, cbUseSimHour, cbIsHoliday, cbNotifyPhone, cbTelegramEnabled;
    private SeekBar seekSimHour, seekDemoSpeed, seekDemoConsMult;
    private GridLayout gridShamsiCalendar;
    private MaterialButton btnPrevMonth, btnNextMonth, btnToggleSpecialDay, btnSyncToEsp32, btnTestTelegram, btnRunAiAnalyze, btnSaveOutageOnly;
    private View cardGapGpt, cardTelegramAlerts;
    private TextInputEditText etWaterCutHours, etPowerCutHours, etApiKey, etApiModel, etApiUrl, etTelegramToken, etTelegramChatId, etTelegramProxy;

    private SmartScheduleManager smartMgr;

    // Displayed Shamsi month & selected Shamsi date
    private int viewJYear, viewJMonth;
    private int selJYear, selJMonth, selJDay;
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
        tvSeasonalStats = v.findViewById(R.id.tvSeasonalStats);
        tvDepletionStatus = v.findViewById(R.id.tvDepletionStatus);
        tvSimHourLabel = v.findViewById(R.id.tvSimHourLabel);
        tvDemoSpeedLabel = v.findViewById(R.id.tvDemoSpeedLabel);
        tvDemoConsMultLabel = v.findViewById(R.id.tvDemoConsMultLabel);
        tvAiSummary = v.findViewById(R.id.tvAiSummary);
        tvSelectedDateInfo = v.findViewById(R.id.tvSelectedDateInfo);
        tvSpecialDatesList = v.findViewById(R.id.tvSpecialDatesList);
        tvJalaliMonthYear = v.findViewById(R.id.tvJalaliMonthYear);

        cbAiEnabled = v.findViewById(R.id.cbAiEnabled);
        cbNotifyPhone = v.findViewById(R.id.cbNotifyPhone);
        cbTelegramEnabled = v.findViewById(R.id.cbTelegramEnabled);
        cbIntakeSensorEnabled = v.findViewById(R.id.cbIntakeSensorEnabled);
        cbUseSimHour = v.findViewById(R.id.cbUseSimHour);
        cbIsHoliday = v.findViewById(R.id.cbIsHoliday);
        seekSimHour = v.findViewById(R.id.seekSimHour);
        seekDemoSpeed = v.findViewById(R.id.seekDemoSpeed);
        seekDemoConsMult = v.findViewById(R.id.seekDemoConsMult);

        gridShamsiCalendar = v.findViewById(R.id.gridShamsiCalendar);
        btnPrevMonth = v.findViewById(R.id.btnPrevMonth);
        btnNextMonth = v.findViewById(R.id.btnNextMonth);
        btnToggleSpecialDay = v.findViewById(R.id.btnToggleSpecialDay);
        btnSyncToEsp32 = v.findViewById(R.id.btnSyncToEsp32);
        btnTestTelegram = v.findViewById(R.id.btnTestTelegram);

        etWaterCutHours = v.findViewById(R.id.etWaterCutHours);
        etPowerCutHours = v.findViewById(R.id.etPowerCutHours);
        etApiKey = v.findViewById(R.id.etApiKey);
        etApiModel = v.findViewById(R.id.etApiModel);
        etApiUrl = v.findViewById(R.id.etApiUrl);
        etTelegramToken = v.findViewById(R.id.etTelegramToken);
        etTelegramChatId = v.findViewById(R.id.etTelegramChatId);
        etTelegramProxy = v.findViewById(R.id.etTelegramProxy);
        btnRunAiAnalyze = v.findViewById(R.id.btnRunAiAnalyze);
        btnSaveOutageOnly = v.findViewById(R.id.btnSaveOutageOnly);
        cardGapGpt = v.findViewById(R.id.cardGapGpt);
        cardTelegramAlerts = v.findViewById(R.id.cardTelegramAlerts);

        int[] todayJ = PersianCalendarHelper.getTodayJalaliTehran();
        viewJYear = selJYear = todayJ[0];
        viewJMonth = selJMonth = todayJ[1];
        selJDay = todayJ[2];
        selectedDateKey = PersianCalendarHelper.formatJalaliKey(selJYear, selJMonth, selJDay);
        selectedDow = PersianCalendarHelper.getJalaliDow(selJYear, selJMonth, selJDay);

        populateUi();

        btnPrevMonth.setOnClickListener(btn -> {
            viewJMonth--;
            if (viewJMonth < 1) {
                viewJMonth = 12;
                viewJYear--;
            }
            renderShamsiCalendar();
        });

        btnNextMonth.setOnClickListener(btn -> {
            viewJMonth++;
            if (viewJMonth > 12) {
                viewJMonth = 1;
                viewJYear++;
            }
            renderShamsiCalendar();
        });

        btnToggleSpecialDay.setOnClickListener(btn -> {
            boolean marked = smartMgr.toggleSpecialDate(selectedDateKey);
            renderShamsiCalendar();
            updateCalendarInfo();
            updateStatusCard();
            BLEConnectionManager.getInstance(requireContext()).refreshDemoFromSettings();
            String disp = PersianCalendarHelper.formatJalaliDisplay(selectedDateKey);
            String msg = marked
                    ? "تاریخ " + disp + " به‌عنوان روز خاص (مصرف بالا) ثبت شد"
                    : "علامت روز خاص از تاریخ " + disp + " برداشته شد";
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
        });

        btnSyncToEsp32.setOnClickListener(btn -> {
            smartMgr.setAiEnabled(cbAiEnabled.isChecked());
            smartMgr.setIntakeSensorEnabled(cbIntakeSensorEnabled.isChecked());
            TelegramNotificationManager tm = TelegramNotificationManager.getInstance(requireContext());
            tm.setPhoneNotifyEnabled(cbNotifyPhone.isChecked());
            tm.setTelegramEnabled(cbTelegramEnabled.isChecked());
            tm.setBotToken(getTxt(etTelegramToken));
            tm.setChatId(getTxt(etTelegramChatId));
            tm.setProxyBaseUrl(getTxt(etTelegramProxy));
            tm.save();
        smartMgr.recomputeLocalSchedule();
            BLEConnectionManager.getInstance(requireContext()).syncScheduleToEsp32Async(ok -> {
                if (!isAdded()) return;
                Toast.makeText(requireContext(),
                        ok ? "برنامه ۲۴ ساعته و ساعت تهران روی ESP32 ذخیره شد"
                           : "بلوتوث متصل نیست؛ برنامه در اتصال بعدی خودکار ارسال می‌شود",
                        Toast.LENGTH_SHORT).show();
            });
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

        seekDemoSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int speed = Math.max(1, progress + 1);
                smartMgr.setDemoTimeSpeedMinPerSec(speed);
                if (fromUser) smartMgr.save();
                tvDemoSpeedLabel.setText(String.format(Locale.US,
                        "سرعت حرکت زمان دمو: %d دقیقه در هر ثانیه", speed));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekDemoConsMult.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float mult = 0.3f + (progress * 0.1f);
                smartMgr.setDemoConsumptionMult(mult);
                if (fromUser) smartMgr.save();
                tvDemoConsMultLabel.setText(String.format(Locale.US,
                        "ضریب مصرف ساختمان در دمو: %.1fx", mult));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        cbUseSimHour.setOnCheckedChangeListener((btn, checked) -> {
            smartMgr.setDemoUseSimHour(checked);
            smartMgr.save();
            updateStatusCard();
        });

        btnTestTelegram.setOnClickListener(btn -> {
            TelegramNotificationManager tm = TelegramNotificationManager.getInstance(requireContext());
            tm.setPhoneNotifyEnabled(cbNotifyPhone.isChecked());
            tm.setTelegramEnabled(cbTelegramEnabled.isChecked());
            tm.setBotToken(getTxt(etTelegramToken));
            tm.setChatId(getTxt(etTelegramChatId));
            tm.setProxyBaseUrl(getTxt(etTelegramProxy));
            tm.save();
            tm.sendAlert("تست سیستم هشدار مخزن",
                    "ارتباط سیستم کنترل مخزن (۱۰ واحد) با ربات تلگرام و نوتیفیکیشن گوشی برقرار است.",
                    (ok, detail) -> {
                        if (!isAdded()) return;
                        Toast.makeText(requireContext(), detail, Toast.LENGTH_LONG).show();
                    });
        });

        btnRunAiAnalyze.setOnClickListener(btn -> saveAndRunAi());
        btnSaveOutageOnly.setOnClickListener(btn -> saveAndRunAi());
        boolean isMaster = AuthManager.getInstance(requireContext()).isMasterAdmin();
        if (cardGapGpt != null) cardGapGpt.setVisibility(isMaster ? View.VISIBLE : View.GONE);
        if (cardTelegramAlerts != null) cardTelegramAlerts.setVisibility(isMaster ? View.VISIBLE : View.GONE);
        if (btnSaveOutageOnly != null) btnSaveOutageOnly.setVisibility(isMaster ? View.GONE : View.VISIBLE);

        return v;
    }

    private void populateUi() {
        cbAiEnabled.setChecked(smartMgr.isAiEnabled());
        cbIntakeSensorEnabled.setChecked(smartMgr.isIntakeSensorEnabled());
        cbUseSimHour.setChecked(smartMgr.isDemoUseSimHour());
        cbIsHoliday.setChecked(smartMgr.isHoliday());
        seekSimHour.setProgress(smartMgr.getDemoSimHour());
        seekDemoSpeed.setProgress(Math.max(0, smartMgr.getDemoTimeSpeedMinPerSec() - 1));
        seekDemoConsMult.setProgress(Math.max(0, Math.min(27, Math.round((smartMgr.getDemoConsumptionMult() - 0.3f) / 0.1f))));
        etWaterCutHours.setText(smartMgr.getWaterCutText());
        etPowerCutHours.setText(smartMgr.getPowerCutText());
        etApiKey.setText(smartMgr.getApiKey());
        etApiModel.setText(smartMgr.getApiModel());
        etApiUrl.setText(smartMgr.getApiUrl());
        tvAiSummary.setText(smartMgr.getAiSummary());
        TelegramNotificationManager tm = TelegramNotificationManager.getInstance(requireContext());
        cbNotifyPhone.setChecked(tm.isPhoneNotifyEnabled());
        cbTelegramEnabled.setChecked(tm.isTelegramEnabled());
        etTelegramToken.setText(tm.getBotToken());
        etTelegramChatId.setText(tm.getChatId());
        etTelegramProxy.setText(tm.getProxyBaseUrl());
        renderShamsiCalendar();
        updateCalendarInfo();
        updateStatusCard();
    }

    private void renderShamsiCalendar() {
        tvJalaliMonthYear.setText(String.format(Locale.US, "%s %d",
                PersianCalendarHelper.getJalaliMonthName(viewJMonth), viewJYear));

        gridShamsiCalendar.removeAllViews();
        int firstDow = PersianCalendarHelper.getJalaliDow(viewJYear, viewJMonth, 1);
        int daysInMonth = PersianCalendarHelper.getJalaliMonthDays(viewJYear, viewJMonth);
        int[] todayJ = PersianCalendarHelper.getTodayJalaliTehran();
        float density = getResources().getDisplayMetrics().density;
        int cellHeight = Math.round(38 * density);
        int marginPx = Math.round(2 * density);

        for (int i = 0; i < 42; i++) {
            int dayNum = i - firstDow + 1;
            TextView tv = new TextView(requireContext());
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = cellHeight;
            lp.columnSpec = GridLayout.spec(i % 7, 1f);
            lp.rowSpec = GridLayout.spec(i / 7);
            lp.setMargins(marginPx, marginPx, marginPx, marginPx);
            tv.setLayoutParams(lp);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(13f);

            if (dayNum < 1 || dayNum > daysInMonth) {
                tv.setText("");
                gridShamsiCalendar.addView(tv);
                continue;
            }

            final int clickedDay = dayNum;
            String key = PersianCalendarHelper.formatJalaliKey(viewJYear, viewJMonth, dayNum);
            boolean isSelected = key.equals(selectedDateKey);
            boolean isToday = (viewJYear == todayJ[0] && viewJMonth == todayJ[1] && dayNum == todayJ[2]);
            boolean isSpecial = smartMgr.isSpecialDate(key);
            int dow = i % 7;

            tv.setText(String.valueOf(dayNum));

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(8 * density);

            if (isSelected) {
                bg.setColor(Color.parseColor("#0B4F8A"));
                tv.setTextColor(Color.WHITE);
                tv.setTypeface(null, Typeface.BOLD);
            } else if (isSpecial) {
                bg.setColor(Color.parseColor("#FEF3C7"));
                bg.setStroke(Math.round(1.5f * density), Color.parseColor("#D97706"));
                tv.setTextColor(Color.parseColor("#92400E"));
                tv.setTypeface(null, Typeface.BOLD);
            } else if (isToday) {
                bg.setColor(Color.parseColor("#E0F2FE"));
                bg.setStroke(Math.round(1.5f * density), Color.parseColor("#0284C7"));
                tv.setTextColor(Color.parseColor("#0369A1"));
                tv.setTypeface(null, Typeface.BOLD);
            } else {
                bg.setColor(Color.TRANSPARENT);
                if (dow == 6) {
                    tv.setTextColor(Color.parseColor("#DC2626")); // جمعه
                } else if (dow == 5) {
                    tv.setTextColor(Color.parseColor("#D97706")); // پنج‌شنبه
                } else {
                    tv.setTextColor(Color.parseColor("#1E293B"));
                }
            }
            tv.setBackground(bg);

            tv.setOnClickListener(cell -> {
                selJYear = viewJYear;
                selJMonth = viewJMonth;
                selJDay = clickedDay;
                selectedDateKey = PersianCalendarHelper.formatJalaliKey(selJYear, selJMonth, selJDay);
                selectedDow = PersianCalendarHelper.getJalaliDow(selJYear, selJMonth, selJDay);
                renderShamsiCalendar();
                updateCalendarInfo();
            });

            gridShamsiCalendar.addView(tv);
        }
    }

    private void updateCalendarInfo() {
        String dayName = SmartScheduleManager.getPersianDayName(selectedDow);
        String dispDate = PersianCalendarHelper.formatJalaliDisplay(selectedDateKey);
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
                "تاریخ شمسی: %s (%s) — %s", dispDate, dayName, statusTag));

        if (isSpecial) {
            btnToggleSpecialDay.setText("حذف علامت روز خاص برای " + dispDate);
        } else if (isWeekend) {
            btnToggleSpecialDay.setText("افزودن تاکید روز خاص برای " + dispDate);
        } else {
            btnToggleSpecialDay.setText("علامت‌گذاری " + dispDate + " به‌عنوان روز خاص");
        }

        List<String> specials = smartMgr.getSpecialDatesList();
        if (specials.isEmpty()) {
            tvSpecialDatesList.setText("روزهای خاص ثبت‌شده: موردی ثبت نشده");
        } else {
            StringBuilder sb = new StringBuilder("روزهای خاص ثبت‌شده: ");
            for (int i = 0; i < specials.size(); i++) {
                if (i > 0) sb.append(" ، ");
                sb.append(PersianCalendarHelper.formatJalaliDisplay(specials.get(i)));
            }
            tvSpecialDatesList.setText(sb.toString());
        }
    }

    private void updateStatusCard() {
        int h = smartMgr.getActiveHour();
        String todayName = SmartScheduleManager.getPersianDayName(smartMgr.getTodayPersianDow());
        String tehranClock = PersianCalendarHelper.getTehranTimeString();
        String todayShamsi = PersianCalendarHelper.formatJalaliDisplay(SmartScheduleManager.getTodayDateKey());

        tvSimHourLabel.setText(String.format(Locale.US, "ساعت شبیه‌سازی: %02d:%02d",
                smartMgr.getDemoSimHour(), smartMgr.getDemoSimMinute()));
        tvDemoSpeedLabel.setText(String.format(Locale.US,
                "سرعت حرکت زمان دمو: %d دقیقه در هر ثانیه", smartMgr.getDemoTimeSpeedMinPerSec()));
        tvDemoConsMultLabel.setText(String.format(Locale.US,
                "ضریب مصرف ساختمان در دمو: %.1fx", smartMgr.getDemoConsumptionMult()));
        tvSmartPhase.setText(String.format(Locale.US,
                "تهران %s (%s — ساعت %s) | فاز %02d:00: %s",
                todayShamsi, todayName, tehranClock, h, smartMgr.getPhaseNameForHour(h)));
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
        tvDepletionStatus.setText(DepletionAlertEngine.getInstance(requireContext()).getStatusSummaryFa());
    }

    private void saveAndRunAi() {
        smartMgr.setAiEnabled(cbAiEnabled.isChecked());
        smartMgr.setIntakeSensorEnabled(cbIntakeSensorEnabled.isChecked());
        smartMgr.setDemoUseSimHour(cbUseSimHour.isChecked());
        smartMgr.setHoliday(cbIsHoliday.isChecked());
        smartMgr.setWaterCutText(getTxt(etWaterCutHours));
        smartMgr.setPowerCutText(getTxt(etPowerCutHours));
        smartMgr.setApiKey(getTxt(etApiKey));
        smartMgr.setApiModel(getTxt(etApiModel));
        smartMgr.setApiUrl(getTxt(etApiUrl));
        TelegramNotificationManager tm = TelegramNotificationManager.getInstance(requireContext());
        tm.setPhoneNotifyEnabled(cbNotifyPhone.isChecked());
        tm.setTelegramEnabled(cbTelegramEnabled.isChecked());
        tm.setBotToken(getTxt(etTelegramToken));
        tm.setChatId(getTxt(etTelegramChatId));
        tm.setProxyBaseUrl(getTxt(etTelegramProxy));
        tm.save();
        smartMgr.recomputeLocalSchedule();
        updateStatusCard();
        BLEConnectionManager.getInstance(requireContext()).refreshDemoFromSettings();
        BLEConnectionManager.getInstance(requireContext()).syncScheduleToEsp32Async(null);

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
                BLEConnectionManager.getInstance(requireContext()).syncScheduleToEsp32Async(null);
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
