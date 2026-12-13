package com.watertank.control.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.watertank.control.R;
import com.watertank.control.model.AlarmEvent;
import com.watertank.control.util.AlarmMapper;
import com.watertank.control.util.PersianCalendarHelper;

import java.util.Calendar;
import java.util.Objects;

/**
 * RecyclerView adapter for hardware alarms & 3-stage water-outage alerts.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AlarmAdapter extends ListAdapter<AlarmEvent, AlarmAdapter.VH> {

    protected AlarmAdapter() {
        super(new DiffUtil.ItemCallback<AlarmEvent>() {
            @Override
            public boolean areItemsTheSame(@NonNull AlarmEvent o, @NonNull AlarmEvent n) {
                return o.timestampMs == n.timestampMs && o.flags == n.flags
                        && Objects.equals(o.name, n.name);
            }
            @Override
            public boolean areContentsTheSame(@NonNull AlarmEvent o, @NonNull AlarmEvent n) {
                return o.flags == n.flags && o.code == n.code
                        && o.timestampMs == n.timestampMs
                        && Objects.equals(o.name, n.name)
                        && Objects.equals(o.description, n.description);
            }
        });
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
            .inflate(R.layout.item_alarm, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        AlarmEvent e = getItem(position);
        if (e.isCustomAlert) {
            String fullText = e.name != null ? e.name : "اعلان سیستم";
            if (e.description != null && !e.description.isEmpty()) {
                fullText = fullText + "\n" + e.description;
            }
            h.name.setText(fullText);
            h.code.setText(e.customCritical ? "هشدار بحرانی" : "اطلاع‌رسانی");
        } else {
            h.name.setText(AlarmMapper.getName(e.flags));
            h.code.setText("0x" + Integer.toHexString(e.flags));
        }

        Calendar cal = Calendar.getInstance(PersianCalendarHelper.TEHRAN_TZ);
        cal.setTimeInMillis(e.timestampMs);
        int[] j = PersianCalendarHelper.gregorianToJalali(
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
        String shamsiTime = String.format("%04d/%02d/%02d %02d:%02d:%02d",
                j[0], j[1], j[2],
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND));
        h.time.setText(shamsiTime);

        int color = e.isCritical()
                ? h.itemView.getContext().getColor(R.color.status_error)
                : h.itemView.getContext().getColor(R.color.status_warning);
        h.indicator.setBackgroundColor(color);
    }

    static class VH extends RecyclerView.ViewHolder {
        final View indicator;
        final TextView name;
        final TextView time;
        final TextView code;

        VH(@NonNull View v) {
            super(v);
            indicator = v.findViewById(R.id.indicatorAlarm);
            name = v.findViewById(R.id.tvAlarmName);
            time = v.findViewById(R.id.tvAlarmTime);
            code = v.findViewById(R.id.tvAlarmCode);
        }
    }
}
