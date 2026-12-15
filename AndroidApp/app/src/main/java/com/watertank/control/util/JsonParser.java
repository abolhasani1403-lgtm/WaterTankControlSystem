package com.watertank.control.util;

import com.watertank.control.model.AppSettings;
import com.watertank.control.model.AlarmEvent;
import com.watertank.control.model.Diagnostics;
import com.watertank.control.model.SystemStatus;
import com.watertank.control.model.Telemetry;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Parses JSON messages received from ESP32 over BLE.
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public final class JsonParser {

    private JsonParser() {}

    // Re-export message type constants for convenience
    public static final String MSG_TELEMETRY    = Constants.MSG_TELEMETRY;
    public static final String MSG_STATUS       = Constants.MSG_STATUS;
    public static final String MSG_ALARM        = Constants.MSG_ALARM;
    public static final String MSG_DIAGNOSTICS  = Constants.MSG_DIAGNOSTICS;
    public static final String MSG_ACK          = Constants.MSG_ACK;
    public static final String MSG_NACK         = Constants.MSG_NACK;
    public static final String MSG_INFO         = Constants.MSG_INFO;

    public static String getType(String json) {
        try {
            JSONObject o = new JSONObject(json);
            return o.optString("type", "");
        } catch (JSONException e) {
            return "";
        }
    }

    public static Telemetry parseTelemetry(String json) {
        Telemetry t = Telemetry.empty();
        try {
            JSONObject o = new JSONObject(json);
            JSONObject d = o.optJSONObject("data");
            if (d == null) return t;

            t.uptimeMs      = d.optLong("uptimeMs");
            t.levelMm       = d.optInt("levelMm");
            t.levelPct      = d.optInt("levelPct", 255);
            t.usMm          = d.optInt("usMm");
            t.usValid       = d.optBoolean("usValid");
            t.floatLow      = d.optBoolean("floatLow");
            t.floatHigh     = d.optBoolean("floatHigh");
            t.mismatch      = d.optBoolean("mismatch");
            t.sensorMode    = d.optInt("sensorMode");
            t.pumpState     = d.optBoolean("pumpState");
            t.flowDetected  = d.optBoolean("flowDetected");
            t.flowRateMlMin = d.optInt("flowRateMlMin");
            t.pumpMinutes   = d.optInt("pumpMinutes");
            t.remoteAlarms  = d.optInt("remoteAlarms");
            t.remoteWdResets= d.optInt("remoteWdResets");
            t.remoteNrfQ    = d.optInt("remoteNrfQ");
            t.supplyMv      = d.optInt("supplyMv");
            t.alarms        = d.optInt("alarms");
            t.systemState   = d.optInt("state");
            t.bleConnected  = d.optBoolean("bleConnected");
            t.nrfLinkUp     = d.optBoolean("nrfLinkUp");
            t.nrfQuality    = d.optInt("nrfQuality");
            t.rssi          = d.optInt("rssi");
            t.intakeWaterOk = d.optBoolean("intakeWaterOk", true);
            t.espHour       = d.optInt("espHour", -1);
            t.smartActive   = d.optBoolean("smartActive", false);
        } catch (JSONException ignored) {}
        return t;
    }

    public static SystemStatus parseStatus(String json) {
        SystemStatus s = SystemStatus.empty();
        try {
            JSONObject o = new JSONObject(json);
            JSONObject d = o.optJSONObject("data");
            if (d == null) return s;

            s.fwVersion   = d.optString("fwVersion");
            s.author      = d.optString("author");
            s.buildDate   = d.optString("buildDate");
            s.uptimeMs    = d.optLong("uptimeMs");
            s.state       = d.optInt("state");
            s.bleState    = d.optInt("bleState");
            s.nrfState    = d.optInt("nrfState");
            s.resetReason = d.optString("resetReason");
            s.wdtReset    = d.optBoolean("wdtReset");
            s.alarms      = d.optInt("alarms");

            JSONObject sens = d.optJSONObject("sensors");
            if (sens != null) {
                s.sensorMode   = sens.optInt("mode");
                s.usMm         = sens.optInt("usMm");
                s.usValid      = sens.optBoolean("usValid");
                s.floatLow     = sens.optBoolean("floatLow");
                s.floatHigh    = sens.optBoolean("floatHigh");
                s.floatLowOk   = sens.optBoolean("floatLowOk");
                s.floatHighOk  = sens.optBoolean("floatHighOk");
                s.levelMm      = sens.optInt("levelMm");
                s.levelPct     = sens.optInt("levelPct", 255);
                s.mismatch     = sens.optBoolean("mismatch");
                s.failFlags    = sens.optInt("failFlags");
            }

            JSONObject nrf = d.optJSONObject("nrf");
            if (nrf != null) {
                s.nrfLinkUp     = nrf.optBoolean("linkUp");
                s.nrfQuality    = nrf.optInt("quality");
                s.rssi          = nrf.optInt("rssi");
                s.nrfLastRxMs   = nrf.optLong("lastRxMs");
                s.nrfTxAttempts = nrf.optLong("txAttempts");
                s.nrfTxFailures = nrf.optLong("txFailures");
                s.nrfRxCount    = nrf.optLong("rxCount");
            }

            JSONObject r = d.optJSONObject("remote");
            if (r != null) {
                s.pumpState      = r.optBoolean("pumpState");
                s.flowDetected   = r.optBoolean("flowDetected");
                s.flowRateMlMin  = r.optInt("flowRateMlMin");
                s.flowPulses     = r.optInt("flowPulses");
                s.pumpMinutes    = r.optInt("pumpMinutes");
                s.remoteAlarms   = r.optInt("alarms");
                s.remoteWdResets = r.optInt("wdResets");
                s.remoteNrfQ     = r.optInt("nrfQuality");
                s.supplyMv       = r.optInt("supplyMv");
                s.remoteFwVersion= r.optString("fwVersion");
            }

            JSONObject cfg = d.optJSONObject("settings");
            if (cfg != null) {
                s.settings.sensorMode        = cfg.optInt("sensorMode");
                s.settings.tankHeightMm      = cfg.optInt("tankHeightMm");
                s.settings.tankDiameterMm    = cfg.optInt("tankDiameterMm");
                s.settings.sensorOffsetMm    = cfg.optInt("sensorOffsetMm");
                s.settings.fullDistMm        = cfg.optInt("fullDistMm");
                s.settings.offsetMm          = cfg.optInt("offsetMm");
                s.settings.calibration       = (float) cfg.optDouble("calibration", 1.0);
                s.settings.lowLevelPct       = cfg.optInt("lowLevelPct");
                s.settings.highLevelPct      = cfg.optInt("highLevelPct");
                s.settings.flowCheckSec      = cfg.optInt("flowCheckSec");
                s.settings.pumpRetryMin      = cfg.optInt("pumpRetryMin");
                s.settings.nrfTimeoutMs      = cfg.optInt("nrfTimeoutMs");
                s.settings.pumpActiveHigh    = cfg.optBoolean("pumpActiveHigh");
                s.settings.flowPulsePerLiter = cfg.optInt("flowPulsePerLiter");
                if (cfg.has("minFlowMlMin")) s.settings.minFlowMlMin = cfg.optInt("minFlowMlMin", Constants.DEFAULT_MIN_FLOW_ML_MIN);
                if (cfg.has("setControlEnabled")) s.settings.setControlEnabled = cfg.optBoolean("setControlEnabled", false);
                s.settings.nrfChannel        = cfg.optInt("nrfChannel", Constants.DEFAULT_NRF_CHANNEL);
                s.settings.nrfPaLevel        = cfg.optInt("nrfPaLevel", Constants.DEFAULT_NRF_PA_LEVEL);
                s.settings.nrfDataRate       = cfg.optInt("nrfDataRate", Constants.DEFAULT_NRF_DATA_RATE);
                s.activeChannel              = cfg.optInt("activeChannel", s.settings.nrfChannel);
                s.activePaLevel              = cfg.optInt("activePaLevel", s.settings.nrfPaLevel);
                s.activeDataRate             = cfg.optInt("activeDataRate", s.settings.nrfDataRate);
                s.nrfPending                 = cfg.optBoolean("nrfPending", false);
                s.settings.requireBothAgree  = cfg.optBoolean("requireBothAgree");
                s.settings.autoControlEnabled= cfg.optBoolean("autoControl");
            }
        } catch (JSONException ignored) {}
        return s;
    }

    public static Diagnostics parseDiagnostics(String json) {
        Diagnostics d = new Diagnostics();
        try {
            JSONObject o = new JSONObject(json);
            JSONObject data = o.optJSONObject("data");
            if (data == null) return d;
            d.fwVersion   = data.optString("fwVersion");
            d.fwAuthor    = data.optString("fwAuthor");
            d.buildDate   = data.optString("buildDate");
            d.uptimeMs    = data.optLong("uptimeMs");
            d.resetReason = data.optString("resetReason");
            d.wdtReset    = data.optBoolean("wdtReset");
            d.bootCount   = data.optInt("bootCount");
            d.freeHeap    = data.optLong("freeHeap");
            d.chipModel   = data.optString("chipModel");
            d.chipRev     = data.optInt("chipRev");
            d.cpuFreqMHz  = data.optInt("cpuFreqMHz");
            d.flashSize   = data.optLong("flashSize");
            d.nrfTxTotal  = data.optLong("nrfTxTotal");
            d.nrfTxFailed = data.optLong("nrfTxFailed");
            d.nrfRxCount  = data.optLong("nrfRxCount");
            d.nrfQuality  = data.optInt("nrfQuality");
            d.nrfRssi     = data.optInt("nrfRssi");
            d.nrfLastRxMs = data.optLong("nrfLastRxMs");
            d.nrfChannel  = data.optInt("nrfChannel", Constants.DEFAULT_NRF_CHANNEL);
            d.nrfPaLevel  = data.optInt("nrfPaLevel", Constants.DEFAULT_NRF_PA_LEVEL);
            d.nrfDataRate = data.optInt("nrfDataRate", Constants.DEFAULT_NRF_DATA_RATE);
            d.nrfPending  = data.optBoolean("nrfPending", false);
            d.alarms      = data.optInt("alarms");
        } catch (JSONException ignored) {}
        return d;
    }

    public static AlarmEvent parseAlarm(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONObject d = o.optJSONObject("data");
            if (d == null) return null;
            int flags = d.optInt("flags");
            int code = d.optInt("code");
            long ts = d.optLong("timestamp");
            AlarmEvent e = new AlarmEvent(flags, code, System.currentTimeMillis());
            e.deviceUptime = String.valueOf(ts);
            e.name = AlarmMapper.getName(flags);
            return e;
        } catch (JSONException e) {
            return null;
        }
    }

    // ---- Builders for outgoing messages ----

    public static String buildSettingsJson(AppSettings s) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", "settings");
            JSONObject d = new JSONObject();
            d.put("sensorMode", s.sensorMode);
            d.put("tankHeightMm", s.tankHeightMm);
            d.put("tankDiameterMm", s.tankDiameterMm);
            d.put("sensorOffsetMm", s.sensorOffsetMm);
            d.put("fullDistMm", s.fullDistMm);
            d.put("offsetMm", s.offsetMm);
            d.put("calibration", s.calibration);
            d.put("lowLevelPct", s.lowLevelPct);
            d.put("highLevelPct", s.highLevelPct);
            d.put("flowCheckSec", s.flowSensorEnabled ? Math.max(1, s.flowCheckSec) : 0);
            d.put("pumpRetryMin", s.pumpRetryMin);
            d.put("nrfTimeoutMs", s.nrfTimeoutMs);
            d.put("pumpActiveHigh", s.pumpActiveHigh ? 1 : 0);
            d.put("flowPulsePerLiter", s.flowPulsePerLiter);
            d.put("minFlowMlMin", Math.max(0, Math.min(65535, s.minFlowMlMin)));
            d.put("setControlEnabled", s.setControlEnabled);
            d.put("enableWatchdog", s.enableWatchdog ? 1 : 0);
            d.put("nrfChannel", s.nrfChannel);
            d.put("nrfPaLevel", s.nrfPaLevel);
            d.put("nrfDataRate", s.nrfDataRate);
            d.put("requireBothAgree", s.requireBothAgree);
            d.put("autoControlEnabled", s.autoControlEnabled);
            o.put("data", d);
        } catch (JSONException ignored) {}
        return o.toString();
    }

    public static String buildCmdJson(String cmd) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", "cmd");
            o.put("cmd", cmd);
        } catch (JSONException ignored) {}
        return o.toString();
    }

    public static String buildReqJson(String req) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", "req");
            o.put("req", req);
        } catch (JSONException ignored) {}
        return o.toString();
    }
}
