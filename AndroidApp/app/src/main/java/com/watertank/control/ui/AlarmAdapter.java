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
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.AlarmMapper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * RecyclerView adapter for alarm events.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AlarmAdapter extends ListAdapter<AlarmEvent, AlarmAdapter.VH> {

    private static final SimpleDateFormat SDF =
        new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault());

    protected AlarmAdapter() {
        super(new DiffUtil.ItemCallback<AlarmEvent>() {
            @Override
            public boolean areItemsTheSame(@NonNull AlarmEvent o, @NonNull AlarmEvent n) {
                return o.timestampMs == n.timestampMs && o.flags == n.flags;
            }
            @Override
            public boolean areContentsTheSame(@NonNull AlarmEvent o, @NonNull AlarmEvent n) {
                return o.flags == n.flags && o.code == n.code
                    && o.timestampMs == n.timestampMs;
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
        h.name.setText(AlarmMapper.getName(e.flags));
        h.time.setText(SDF.format(new Date(e.timestampMs)));
        h.code.setText("0x" + Integer.toHexString(e.flags));

        int color;
        if (e.isCritical()) {
            color = h.itemView.getContext().getColor(R.color.status_error);
        } else {
            color = h.itemView.getContext().getColor(R.color.status_warning);
        }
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
