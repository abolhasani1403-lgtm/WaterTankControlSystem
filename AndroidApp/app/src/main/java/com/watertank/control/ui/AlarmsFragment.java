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
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.watertank.control.R;
import com.watertank.control.ble.BLEConnectionManager;
import com.watertank.control.ble.BLEManager;
import com.watertank.control.model.AlarmEvent;
import com.watertank.control.model.Diagnostics;
import com.watertank.control.model.SystemStatus;
import com.watertank.control.model.Telemetry;
import com.watertank.control.util.AlarmHistory;
import com.watertank.control.util.AuthManager;
import com.watertank.control.util.AlarmMapper;

import java.util.List;

/**
 * Alarms history fragment with RecyclerView.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AlarmsFragment extends Fragment implements BLEConnectionManager.DataListener {

    private RecyclerView rv;
    private TextView tvEmpty;
    private MaterialButton btnClear;
    private AlarmAdapter adapter;
    private BLEConnectionManager ble;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_alarms, container, false);
        rv = v.findViewById(R.id.rvAlarms);
        tvEmpty = v.findViewById(R.id.tvEmpty);
        btnClear = v.findViewById(R.id.btnClearAlarms);
        btnClear.setVisibility(AuthManager.getInstance(requireContext()).isAdmin() ? View.VISIBLE : View.GONE);

        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new AlarmAdapter();
        rv.setAdapter(adapter);

        refreshList();

        btnClear.setOnClickListener(btn -> {
            AlarmHistory.getInstance().clear();
            if (ble != null) ble.sendResetAlarms();
            refreshList();
        });

        return v;
    }

    public void applyRoleUi() {
        if (btnClear != null && isAdded()) {
            btnClear.setVisibility(AuthManager.getInstance(requireContext()).isAdmin() ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        ble = BLEConnectionManager.getInstance(requireContext());
        ble.addListener(this);
        refreshList();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (ble != null) ble.removeListener(this);
    }

    private void refreshList() {
        handler.post(() -> {
            List<AlarmEvent> list = AlarmHistory.getInstance().getAll();
            adapter.submitList(list);
            if (list.isEmpty()) {
                tvEmpty.setVisibility(View.VISIBLE);
                rv.setVisibility(View.GONE);
            } else {
                tvEmpty.setVisibility(View.GONE);
                rv.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    public void onAlarm(AlarmEvent e) {
        refreshList();
    }

    @Override
    public void onTelemetry(Telemetry t) {
        if (t.alarms != 0) refreshList();
    }

    @Override
    public void onStatus(SystemStatus s) {}

    @Override
    public void onDiagnostics(Diagnostics d) {}

    @Override
    public void onConnectionStateChanged(BLEManager.State state) {}

    @Override
    public void onError(String message) {}
}
