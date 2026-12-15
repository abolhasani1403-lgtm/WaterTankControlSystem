/**
 * @file SystemManager.cpp
 * @brief Implementation of SystemManager
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "SystemManager.h"
#include "SimpleJson.h"

SystemManager::SystemManager()
  : _state(SystemState::BOOTING)
  , _bleState(ConnectionState::DISCONNECTED)
  , _nrfState(ConnectionState::DISCONNECTED)
  , _hasRemoteStatus(false)
  , _lastTelemetryMs(0)
  , _lastStatusMs(0)
  , _lastHeartbeatMs(0)
  , _lastSensorForwardMs(0)
  , _bootCount(1)
  , _wdtReset(false)
  , _autoPumpState(false)
  , _lastAutoCheckMs(0)
  , _smartEnabled(false)
  , _intakeSensorEnabled(false)
  , _waterCutMask(0)
  , _powerCutMask(0)
  , _hasTimeSync(false)
  , _syncedHour(12)
  , _syncedMin(0)
  , _syncedSec(0)
  , _timeSyncMillis(0)
{
  for (int i = 0; i < 24; i++) {
    _hourlyMin[i] = DEFAULT_LOW_LEVEL_PCT;
    _hourlyTarget[i] = DEFAULT_HIGH_LEVEL_PCT;
  }
  memset(&_remoteStatus, 0, sizeof(_remoteStatus));
  memset(&_lastSensorData, 0, sizeof(_lastSensorData));
}

void SystemManager::begin() {
  // Serial debug
#if DEBUG_ENABLED
  Serial.begin(DEBUG_SERIAL_BAUD);
  delay(100);
  DBG_PRINTLN("\n========== Water Tank Control System ==========");
  DBG_PRINTF("Firmware: v%s  Author: %s\n", FW_VERSION_STRING, FW_AUTHOR);
#endif

  // CRITICAL: Disable the Arduino Core's default loop task watchdog.
  // In ESP32 Arduino Core 3.x, the loopTask is subscribed to the Task Watchdog
  // (TG1WDT) by default with a ~5 second timeout. BLE initialization takes
  // longer than this, causing TG1WDT_SYS_RST reset loops.
  // We disable it here and configure our own watchdog after init is complete.
  disableLoopWDT();
  DBG_PRINTLN("[SYS] Disabled Arduino loop WDT");

  detectResetCause();

  // Initialize sub-systems with yield() between each to feed any remaining watchdogs
  DBG_PRINTLN("[SYS] Initializing sensors...");
  yield();
  _sensors.begin();
  yield();

  DBG_PRINTLN("[SYS] Initializing NRF24L01...");
  yield();
  bool nrfOk = _nrf.begin();
  if (!nrfOk) {
    DBG_PRINTLN("[SYS] NRF init failed! (continuing without NRF)");
    _nrfState = ConnectionState::ERROR;
  } else {
    DBG_PRINTLN("[SYS] NRF OK");
    _nrfState = ConnectionState::CONNECTING;
  }
  yield();

  DBG_PRINTLN("[SYS] Initializing BLE (this may take 3-5 seconds)...");
  yield();
  _ble.begin();
  yield();
  _bleState = ConnectionState::CONNECTING;
  DBG_PRINTLN("[SYS] BLE advertising started");
  yield();

  // Load persisted settings & 24h smart schedule from NVS
  loadSettingsNvs();
  loadSmartSchedule();
  applySettings();
  yield();

  // NOW start our own watchdog - after all initialization is complete.
  // We use a longer timeout (15 seconds) to be safe.
  DBG_PRINTLN("[SYS] Starting application watchdog...");
  configureWatchdog();

  _state = SystemState::WAITING_FOR_APP;
  DBG_PRINTLN("[SYS] Boot complete - waiting for app to connect");
}

void SystemManager::detectResetCause() {
  esp_reset_reason_t r = esp_reset_reason();
  switch (r) {
    case ESP_RST_POWERON:   _resetReason = "POWERON";   break;
    case ESP_RST_EXT:       _resetReason = "EXT_RESET"; break;
    case ESP_RST_SW:        _resetReason = "SW_RESET";  break;
    case ESP_RST_PANIC:     _resetReason = "PANIC";     break;
    case ESP_RST_INT_WDT:   _resetReason = "INT_WDT"; _wdtReset = true; break;
    case ESP_RST_TASK_WDT:  _resetReason = "TASK_WDT"; _wdtReset = true; break;
    case ESP_RST_WDT:       _resetReason = "WDT"; _wdtReset = true; break;
    case ESP_RST_DEEPSLEEP: _resetReason = "DEEPSLEEP"; break;
    case ESP_RST_BROWNOUT:  _resetReason = "BROWNOUT";  break;
    default:                _resetReason = "UNKNOWN";   break;
  }
  DBG_PRINTF("[SYS] Reset reason: %s (wdt=%u)\n", _resetReason.c_str(), _wdtReset ? 1 : 0);
}

void SystemManager::configureWatchdog() {
  // Initialize ESP task watchdog.
  // NOTE: We already called disableLoopWDT() at the start of begin(),
  // so the Arduino core's default watchdog is disabled.
  // Here we reconfigure with our own timeout and subscribe our task.
#if BLE_CORE_V3
  // Core 3.x / ESP-IDF 5.x: use config struct
  esp_task_wdt_config_t wdtConfig;
  wdtConfig.timeout_ms     = WATCHDOG_TIMEOUT_MS;
  wdtConfig.idle_core_mask = 0x00;  // Don't subscribe idle tasks (we feed manually)
  wdtConfig.trigger_panic  = true;
  // If already initialized, reconfigure; otherwise init
  esp_err_t ret = esp_task_wdt_init(&wdtConfig);
  if (ret == ESP_ERR_INVALID_STATE) {
    // Already initialized - reconfigure
    ret = esp_task_wdt_reconfigure(&wdtConfig);
  }
#else
  // Core 2.x / ESP-IDF 4.x: use simple init
  esp_task_wdt_init(WATCHDOG_TIMEOUT_MS, true);
#endif
  // Subscribe the current task (loopTask) to the watchdog
  esp_task_wdt_add(NULL);
  DBG_PRINTF("[SYS] Watchdog: %ums timeout, panic on timeout\n", WATCHDOG_TIMEOUT_MS);
}

void SystemManager::feedWatchdog() {
  esp_task_wdt_reset();
}

void SystemManager::applySettings() {
  _sensors.setSensorMode(_settings.sensorMode);
  _sensors.setTankParams(_settings.tankHeightMm, _settings.tankDiameterMm,
                         _settings.sensorOffsetMm, _settings.fullDistMm,
                         _settings.offsetMm, _settings.calibration);
  _safety.setSensorMode(_settings.sensorMode);
  _safety.setRequireBothAgree(_settings.requireBothAgree);
  _safety.setThresholds(_settings.lowLevelPct, _settings.highLevelPct);

  if (_settings.nrfChannel != NRF_CHANNEL) {
    _nrf.setChannel(_settings.nrfChannel);
  }
}

void SystemManager::update() {
  feedWatchdog();

  // Always update BLE (so we can receive commands even if NRF is down)
  _ble.update();

  // Update BLE connection state
  _bleState = _ble.isConnected() ? ConnectionState::CONNECTED
                                 : ConnectionState::DISCONNECTED;

  // Handle incoming JSON from app (works in all states)
  String json;
  if (_ble.getIncomingJson(json)) {
    handleAppJson(json);
  }

  // ========================================================================
  //  STATE MACHINE: Sequential connection logic
  //  1) WAITING_FOR_APP - ESP32 booted, waiting for app to connect
  //  2) APP_CONNECTED   - App connected, now checking NRF link
  //  3) NRF_CHECKING    - Verifying NRF communication with Arduino
  //  4) SYSTEM_READY    - All systems go, full operation
  //  5) ALARM/FAULT     - System in alarm state
  // ========================================================================

  uint32_t now = millis();

  switch (_state) {

    case SystemState::BOOTING: {
      // Transition immediately to WAITING_FOR_APP after boot
      _state = SystemState::WAITING_FOR_APP;
      DBG_PRINTLN("[SYS] State: WAITING_FOR_APP");
      break;
    }

    case SystemState::WAITING_FOR_APP: {
      // Transition immediately to link-checking so standalone auto-control works
      // even after a power outage without requiring the phone app to be open.
      _state = SystemState::APP_CONNECTED;
      DBG_PRINTLN("[SYS] State: APP_CONNECTED - checking UART/NRF link...");
      if (_ble.isConnected()) sendStatus();
      break;
    }

    case SystemState::APP_CONNECTED: {
      // App is connected. Now check NRF link to Arduino.
      // Update NRF/UART bridge and live sensors from Uno even before NRF comes up
      _nrf.update();
      if (_nrf.hasRemoteSensors()) {
        _sensors.setRemoteInputs(_nrf.getRemoteUsMm(), _nrf.getRemoteUsValid(),
                                 _nrf.getRemoteFloatLow(), _nrf.getRemoteFloatHigh());
      }
      _sensors.update();

      // Send a ping to check if Arduino is reachable
      if (now - _lastHeartbeatMs >= NRF_HEARTBEAT_MS) {
        _lastHeartbeatMs = now;
        _nrf.sendPing();
      }

      // Update NRF state
      if (_nrf.isLinkUp()) {
        _nrfState = ConnectionState::CONNECTED;
        _state = SystemState::NRF_CHECKING;
        DBG_PRINTLN("[SYS] State: NRF_CHECKING - NRF link up, verifying Arduino...");
      } else if (_nrfState == ConnectionState::ERROR) {
        // NRF hardware failed - report to app and stay here
        _nrfState = ConnectionState::ERROR;
        // Keep trying to init NRF periodically
        if (now - _lastHeartbeatMs >= 5000u) {
          _lastHeartbeatMs = now;
          DBG_PRINTLN("[SYS] Retrying NRF init...");
          _nrf.begin();
        }
      } else {
        _nrfState = ConnectionState::CONNECTING;
      }
      break;
    }

    case SystemState::NRF_CHECKING: {
      // NRF link is up. Wait for first status from Arduino to confirm it's alive.
      _nrf.update();
      if (_nrf.hasRemoteSensors()) {
        _sensors.setRemoteInputs(_nrf.getRemoteUsMm(), _nrf.getRemoteUsValid(),
                                 _nrf.getRemoteFloatLow(), _nrf.getRemoteFloatHigh());
      }
      _sensors.update();

      // Handle incoming NRF packets
      StatusRspPayload status;
      while (_nrf.getStatus(status)) {
        _remoteStatus = status;
        _hasRemoteStatus = true;
        _state = SystemState::SYSTEM_READY;
        DBG_PRINTLN("[SYS] State: SYSTEM_READY - Arduino confirmed alive");
        break;
      }

      // Heartbeat to Arduino
      if (now - _lastHeartbeatMs >= NRF_HEARTBEAT_MS) {
        _lastHeartbeatMs = now;
        _nrf.sendPing();
      }

      // If NRF link goes down, go back to APP_CONNECTED
      if (!_nrf.isLinkUp()) {
        _state = SystemState::APP_CONNECTED;
        DBG_PRINTLN("[SYS] State: APP_CONNECTED - NRF link lost");
      }
      break;
    }

    case SystemState::SYSTEM_READY:
    case SystemState::PUMP_RUNNING: {
      // Full operation mode - all systems running
      _nrf.update();
      if (_nrf.hasRemoteSensors()) {
        _sensors.setRemoteInputs(_nrf.getRemoteUsMm(), _nrf.getRemoteUsValid(),
                                 _nrf.getRemoteFloatLow(), _nrf.getRemoteFloatHigh());
      }
      _sensors.update();

      // Edge-triggered notification when Hybrid mode falls back to reed switches
      static uint16_t prevSensorFails = 0;
      uint16_t curSensorFails = _sensors.getSensorFailFlags();
      if ((curSensorFails & ALARM_ULTRASONIC_BAD) && !(prevSensorFails & ALARM_ULTRASONIC_BAD)) {
        sendAlarmJson(ALARM_ULTRASONIC_BAD, 0);
      }
      prevSensorFails = curSensorFails;

      // Update NRF state: if link is lost, force pump off and notify app
      if (_nrf.isLinkUp()) {
        _nrfState = ConnectionState::CONNECTED;
      } else {
        _nrfState = ConnectionState::DISCONNECTED;
        _desiredPumpState = false;
        _nrf.sendPumpCmd(PUMP_CMD_FORCE_OFF, REASON_NRF_TIMEOUT);
        sendAlarmJson(ALARM_NRF_TIMEOUT | ALARM_EMERGENCY, 1);
        _state = SystemState::APP_CONNECTED;
        DBG_PRINTLN("[SYS] State: APP_CONNECTED - NRF link lost, emergency pump off");
        break;
      }

      // Handle incoming NRF packets
      StatusRspPayload status;
      while (_nrf.getStatus(status)) {
        _remoteStatus = status;
        _hasRemoteStatus = true;

        // Forward new alarms to app immediately
        if (status.alarmFlags != 0) {
          static uint16_t lastAlarms = 0;
          uint16_t newAlarms = status.alarmFlags & ~lastAlarms;
          if (newAlarms) {
            sendAlarmJson(newAlarms, 0);
          }
          lastAlarms = status.alarmFlags;
        }
      }

      AlarmPayload alarmPkt;
      while (_nrf.getAlarm(alarmPkt)) {
        sendAlarmJson(alarmPkt.alarmFlags, alarmPkt.alarmCode);
      }

      // Heartbeat to Arduino
      if (now - _lastHeartbeatMs >= NRF_HEARTBEAT_MS) {
        _lastHeartbeatMs = now;
        _nrf.sendPing();
      }

      // Forward sensor data to Arduino (so it has latest state for safety)
      if (now - _lastSensorForwardMs >= 500u) {
        _lastSensorForwardMs = now;
        SensorDataPayload sd;
        buildSensorData(sd);
        _nrf.sendSensorData(sd);
        _lastSensorData = sd;
      }

      // Compute safety action
      uint16_t alarmFlags = getAlarmFlags();
      _safety.setInputs(_nrf.isLinkUp(), _sensors.isUltrasonicValid(),
                        _sensors.getFloatLow() || _sensors.getFloatHigh(),
                        _sensors.hasMismatch(), alarmFlags,
                        _hasRemoteStatus ? (_remoteStatus.pumpState != 0) : false,
                        _hasRemoteStatus ? (_remoteStatus.flowPulseDetected != 0) : false);

      // Unconditional Overflow Guard: level >= 100% -> immediate emergency shutoff + 30s repeat warning
      {
        uint8_t ovPct = _sensors.getLevelPercent();
        bool pumpActuallyOn = (_hasRemoteStatus && _remoteStatus.pumpState != 0) || _desiredPumpState;
        static bool prevOverflowActive = false;
        static uint32_t lastOverflowAlertMs = 0;
        if (ovPct >= 100 && ovPct != 255 && pumpActuallyOn) {
          _desiredPumpState = false;
          _autoPumpState = false;
          if (!prevOverflowActive || (now - lastOverflowAlertMs >= 30000UL)) {
            _nrf.sendPumpCmd(PUMP_CMD_FORCE_OFF, REASON_LEVEL_HIGH);
            _nrf.sendPumpCmd(PUMP_CMD_OFF, REASON_LEVEL_HIGH);
            sendAlarmJson(ALARM_US_OVERFLOW | ALARM_EMERGENCY, 100);
            lastOverflowAlertMs = now;
          }
          prevOverflowActive = true;
        } else {
          prevOverflowActive = false;
        }
      }

      bool desiredState;
      uint8_t reason;
      if (_safety.computePumpAction(desiredState, reason)) {
        uint8_t cmd = desiredState ? PUMP_CMD_ON : PUMP_CMD_OFF;
        _nrf.sendPumpCmd(cmd, reason);
        DBG_PRINTF("[SYS] Auto pump cmd=%u reason=%u\n", cmd, reason);
      }

      // Automatic level control (if enabled and not in manual override)
      if (_settings.autoControlEnabled && !_settings.manualPumpOverride
          && _nrf.isLinkUp() && !_safety.hasCriticalAlarm()) {
        uint8_t pct = _sensors.getLevelPercent();
        SensorMode mode = _sensors.getMode();
        bool reedLowClosed  = _sensors.getFloatLow();
        bool reedHighClosed = _sensors.getFloatHigh();

        uint8_t activeLow  = _settings.lowLevelPct;
        uint8_t activeHigh = _settings.highLevelPct;
        bool powerCutNow   = false;
        if (_smartEnabled && _hasTimeSync) {
          uint8_t h = getCurrentHour();
          activeLow  = _hourlyMin[h];
          activeHigh = _hourlyTarget[h];
          powerCutNow = ((_powerCutMask >> h) & 1u) != 0;
        }
        bool intakeDry = _intakeSensorEnabled && _hasRemoteStatus && (_remoteStatus.intakeWaterPresent == 0);

        bool wantOn  = false;
        bool wantOff = false;

        if (powerCutNow || intakeDry) {
          wantOff = true;
          wantOn  = false;
        } else if (mode == SENSOR_MODE_FLOAT) {
          // Reed-only: both LOW -> ON, both HIGH -> OFF, between -> WAIT
          wantOn  = (!reedLowClosed && !reedHighClosed);
          wantOff = (reedLowClosed && reedHighClosed) || reedHighClosed;
        } else if (mode == SENSOR_MODE_ULTRASONIC) {
          if (_sensors.isUltrasonicValid() && pct != 255) {
            wantOn  = (pct <= activeLow);
            wantOff = (pct >= activeHigh);
          }
        } else {
          // Hybrid: priority to Ultrasonic; if Ultrasonic fails -> fallback to Reed switches
          if (_sensors.isUltrasonicValid() && pct != 255) {
            wantOn  = (pct <= activeLow);
            wantOff = (pct >= activeHigh);
          } else {
            wantOn  = (!reedLowClosed && !reedHighClosed);
            wantOff = (reedLowClosed && reedHighClosed) || reedHighClosed;
          }
        }

        if (_autoPumpState && wantOff) {
          _nrf.sendPumpCmd(PUMP_CMD_OFF, REASON_LEVEL_HIGH);
          _autoPumpState = false;
          _lastCmdSentMs = now;
          DBG_PRINTF("[SYS] Auto OFF (pct=%u%%, reedH=%d)\n", pct, reedHighClosed);
        } else if (!_autoPumpState && wantOn && !wantOff) {
          _nrf.sendPumpCmd(PUMP_CMD_ON, REASON_LEVEL_LOW);
          _autoPumpState = true;
          _lastCmdSentMs = now;
          DBG_PRINTF("[SYS] Auto ON (pct=%u%%, reedL=%d)\n", pct, reedLowClosed);
        } else if (_hasRemoteStatus && (now - _lastCmdSentMs >= 3000u)) {
          // Re-sync if a radio packet was dropped (unless Arduino is in dry-run/fault)
          bool remoteOn = (_remoteStatus.pumpState != 0);
          bool remoteFault = (_remoteStatus.alarmFlags & (ALARM_DRY_RUN | ALARM_PUMP_FAULT | ALARM_FLOW_TIMEOUT)) != 0;
          if (!remoteFault && remoteOn != _autoPumpState) {
            _nrf.sendPumpCmd(_autoPumpState ? PUMP_CMD_ON : PUMP_CMD_OFF,
                             _autoPumpState ? REASON_LEVEL_LOW : REASON_LEVEL_HIGH);
            _lastCmdSentMs = now;
          }
        }

        // Smart adaptive flowmeter probe when pump is stopped/dry-run and no intake/set-control sensor is present
        static uint32_t lastProbeMs = 0;
        bool hasPreStartSensor = _intakeSensorEnabled || _settings.setControlEnabled;
        bool pumpOffNow = !_hasRemoteStatus || (_remoteStatus.pumpState == 0);
        bool inDryRun = _hasRemoteStatus && ((_remoteStatus.alarmFlags & (ALARM_DRY_RUN | ALARM_FLOW_TIMEOUT)) != 0);
        if (_smartEnabled && _hasTimeSync && !hasPreStartSensor && _settings.flowCheckSec > 0 &&
            pumpOffNow && (wantOn || inDryRun) && !wantOff && !powerCutNow) {
          uint8_t h = getCurrentHour();
          bool cutNow = ((_waterCutMask >> h) & 1u) != 0;
          uint32_t probeIntervalMs = 30UL * 60000UL;
          if (!cutNow) {
            probeIntervalMs = 5UL * 60000UL;
          } else {
            bool cutNext1 = ((_waterCutMask >> ((h + 1) % 24)) & 1u) != 0;
            bool cutNext2 = ((_waterCutMask >> ((h + 2) % 24)) & 1u) != 0;
            if (!cutNext1 || !cutNext2) probeIntervalMs = 5UL * 60000UL;
          }
          if (now - lastProbeMs >= probeIntervalMs) {
            lastProbeMs = now;
            if (inDryRun) {
              _nrf.sendPumpCmd(PUMP_CMD_OFF, 0xFEu); // clear DRY_RUN_FAULT before probing
            }
            _nrf.sendPumpCmd(PUMP_CMD_ON, REASON_AUTO_RETRY);
            _autoPumpState = true;
            _lastCmdSentMs = now;
            DBG_PRINTF("[SYS] Smart flowmeter probe ON (interval=%lu min)\n", probeIntervalMs / 60000UL);
          }
        }
      }

      // Update state based on pump status
      if (_safety.hasCriticalAlarm()) {
        _state = SystemState::ALARM;
      } else if (_hasRemoteStatus && _remoteStatus.pumpState) {
        _state = SystemState::PUMP_RUNNING;
      } else {
        _state = SystemState::SYSTEM_READY;
      }
      break;
    }

    case SystemState::ALARM:
    case SystemState::COMM_FAULT:
    case SystemState::SENSOR_FAULT:
    case SystemState::EMERGENCY: {
      // In alarm state: keep BLE running, keep NRF, remote status, & live sensors updated
      _nrf.update();
      if (_nrf.hasRemoteSensors()) {
        _sensors.setRemoteInputs(_nrf.getRemoteUsMm(), _nrf.getRemoteUsValid(),
                                 _nrf.getRemoteFloatLow(), _nrf.getRemoteFloatHigh());
      }
      _sensors.update();

      StatusRspPayload status;
      while (_nrf.getStatus(status)) {
        _remoteStatus = status;
        _hasRemoteStatus = true;
      }

      // Forward sensor data to Arduino even in alarm state so it knows current level
      if (now - _lastSensorForwardMs >= 500u) {
        _lastSensorForwardMs = now;
        SensorDataPayload sd;
        buildSensorData(sd);
        _nrf.sendSensorData(sd);
        _lastSensorData = sd;
      }

      // Update safety inputs so recovery can be detected when alarms clear
      uint16_t alarmFlags = getAlarmFlags();
      _safety.setInputs(_nrf.isLinkUp(), _sensors.isUltrasonicValid(),
                        _sensors.getFloatLow() || _sensors.getFloatHigh(),
                        _sensors.hasMismatch(), alarmFlags,
                        _hasRemoteStatus ? (_remoteStatus.pumpState != 0) : false,
                        _hasRemoteStatus ? (_remoteStatus.flowPulseDetected != 0) : false);

      // Still forward alarms to app
      AlarmPayload alarmPkt;
      while (_nrf.getAlarm(alarmPkt)) {
        sendAlarmJson(alarmPkt.alarmFlags, alarmPkt.alarmCode);
      }

      // Try to recover: only if not locked in emergency, alarms cleared, and link up
      if (!_emergencyLock && !_safety.hasCriticalAlarm() && _nrf.isLinkUp()) {
        _state = SystemState::SYSTEM_READY;
        DBG_PRINTLN("[SYS] State: SYSTEM_READY - alarms cleared");
      }
      break;
    }

    default: {
      // IDLE or unknown state
      _state = SystemState::WAITING_FOR_APP;
      break;
    }
  }

  // Periodic telemetry (only when app is connected)
  if (_ble.isConnected()) {
    if (now - _lastTelemetryMs >= BLE_TELEMETRY_INTERVAL_MS) {
      _lastTelemetryMs = now;
      sendTelemetry();
    }

    // Periodic full status (less frequent)
    if (now - _lastStatusMs >= BLE_STATUS_INTERVAL_MS) {
      _lastStatusMs = now;
      sendStatus();
    }
  }

  delay(LOOP_YIELD_MS);
}

void SystemManager::buildSensorData(SensorDataPayload& out) {
  memset(&out, 0, sizeof(out));
  out.sensorMode       = static_cast<uint8_t>(_sensors.getMode());
  out.floatLowState    = _sensors.getFloatLow() ? 1 : 0;
  out.floatHighState   = _sensors.getFloatHigh() ? 1 : 0;
  out.ultrasonicValid  = _sensors.isUltrasonicValid() ? 1 : 0;
  out.ultrasonicMm     = _sensors.getUltrasonicMm();
  out.levelMm          = _sensors.getLevelMm();
  out.levelPercent     = _sensors.getLevelPercent();
  out.mismatch         = 0;
  out.sensorFailFlag   = _sensors.getSensorFailFlags() & 0xFF;  // lower byte
}

uint16_t SystemManager::getAlarmFlags() const {
  uint16_t flags = 0;
  flags |= _sensors.getSensorFailFlags();
  if (_wdtReset) flags |= ALARM_WATCHDOG_RESET;
  if (!_nrf.isLinkUp()) flags |= ALARM_NRF_TIMEOUT;
  if (_hasRemoteStatus) {
    flags |= _remoteStatus.alarmFlags;
  }
  return flags;
}

void SystemManager::handleAppJson(const String& json) {
  String type = SimpleJsonParser::getString(json, "type");
  DBG_PRINTF("[SYS] App msg type=%s\n", type.c_str());

  if (type == "cmd") {
    String cmd = SimpleJsonParser::getString(json, "cmd");
    if (cmd == "pump_on") {
      bool blocked = _emergencyLock || !_nrf.isLinkUp() || _safety.hasCriticalAlarm()
                  || ((_sensors.getMode() != SENSOR_MODE_ULTRASONIC) && _sensors.getFloatHigh())
                  || (_intakeSensorEnabled && _hasRemoteStatus && (_remoteStatus.intakeWaterPresent == 0));
      if (blocked) {
        _ble.sendJson("{\"type\":\"nack\",\"msg\":\"pump_on_blocked_safety\"}");
      } else {
        _nrf.sendPumpCmd(PUMP_CMD_ON, REASON_USER);
        _settings.manualPumpOverride = true;
        _settings.manualPumpState = true;
        _autoPumpState = true;
        _desiredPumpState = true;
        _lastCmdSentMs = millis();
        _cmdRetryCount = 0;
        _ble.sendJson("{\"type\":\"ack\",\"msg\":\"pump_on_sent\"}");
      }
    } else if (cmd == "pump_off") {
      _nrf.sendPumpCmd(PUMP_CMD_OFF, REASON_USER);
      _settings.manualPumpOverride = true;
      _settings.manualPumpState = false;
      _autoPumpState = false;
      _desiredPumpState = false;
      _lastCmdSentMs = millis();
      _cmdRetryCount = 0;
      _ble.sendJson("{\"type\":\"ack\",\"msg\":\"pump_off_sent\"}");
    } else if (cmd == "pump_auto") {
      _settings.manualPumpOverride = false;
      if (!_safety.hasCriticalAlarm()) _emergencyLock = false;
      _ble.sendJson("{\"type\":\"ack\",\"msg\":\"auto_mode\"}");
    } else if (cmd == "emergency_off") {
      _emergencyLock = true;
      _settings.manualPumpOverride = true;
      _settings.manualPumpState = false;
      _autoPumpState = false;
      _desiredPumpState = false;
      _state = SystemState::EMERGENCY;
      _nrf.sendPumpCmd(PUMP_CMD_FORCE_OFF, REASON_EMERGENCY);
      _ble.sendJson("{\"type\":\"ack\",\"msg\":\"emergency_off\"}");
    } else if (cmd == "reset_alarms") {
      _emergencyLock = false;
      _wdtReset = false;
      _remoteStatus.alarmFlags = 0;
      _sensors.resetAlarms();
      _safety.clearAlarms();
      _nrf.sendPumpCmd(PUMP_CMD_OFF, 0xFEu);
      _ble.sendJson("{\"type\":\"ack\",\"msg\":\"alarms_reset\"}");
    } else if (cmd == "restart") {
      delay(100);
      ESP.restart();
    }
    return;
  }

  if (type == "settings") {
    String data = SimpleJsonParser::getObject(json, "data");
    if (data.length() == 0) return;

    // Check if each key exists, then read its value
    String v;
    v = SimpleJsonParser::getString(data, "sensorMode");
    if (v.length() > 0) _settings.sensorMode = static_cast<SensorMode>(v.toInt());
    v = SimpleJsonParser::getString(data, "tankHeightMm");
    if (v.length() > 0) _settings.tankHeightMm = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "tankDiameterMm");
    if (v.length() > 0) _settings.tankDiameterMm = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "sensorOffsetMm");
    if (v.length() > 0) _settings.sensorOffsetMm = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "fullDistMm");
    if (v.length() > 0) _settings.fullDistMm = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "offsetMm");
    if (v.length() > 0) _settings.offsetMm = (int16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "calibration");
    if (v.length() > 0) _settings.calibration = v.toFloat();
    v = SimpleJsonParser::getString(data, "lowLevelPct");
    if (v.length() > 0) _settings.lowLevelPct = (uint8_t)v.toInt();
    v = SimpleJsonParser::getString(data, "highLevelPct");
    if (v.length() > 0) _settings.highLevelPct = (uint8_t)v.toInt();
    v = SimpleJsonParser::getString(data, "flowCheckSec");
    if (v.length() > 0) _settings.flowCheckSec = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "pumpRetryMin");
    if (v.length() > 0) _settings.pumpRetryMin = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "nrfTimeoutMs");
    if (v.length() > 0) _settings.nrfTimeoutMs = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "pumpActiveHigh");
    if (v.length() > 0) {
      // App may send as bool (true/false) or as int (1/0)
      if (v == "true") _settings.pumpActiveHigh = 1;
      else if (v == "false") _settings.pumpActiveHigh = 0;
      else _settings.pumpActiveHigh = (uint8_t)v.toInt();
    }
    v = SimpleJsonParser::getString(data, "flowPulsePerLiter");
    if (v.length() > 0) _settings.flowPulsePerLiter = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "flowMinPulses");
    if (v.length() > 0) _settings.flowMinPulses = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "minFlowMlMin");
    if (v.length() > 0) _settings.minFlowMlMin = (uint16_t)v.toInt();
    v = SimpleJsonParser::getString(data, "setControlEnabled");
    if (v.length() > 0) _settings.setControlEnabled = (v == "true" || v == "1");
    v = SimpleJsonParser::getString(data, "enableWatchdog");
    if (v.length() > 0) {
      if (v == "true") _settings.enableWatchdog = 1;
      else if (v == "false") _settings.enableWatchdog = 0;
      else _settings.enableWatchdog = (uint8_t)v.toInt();
    }
    uint8_t prevCh = _settings.nrfChannel;
    uint8_t prevPa = _settings.nrfPaLevel;
    uint8_t prevDr = _settings.nrfDataRate;
    v = SimpleJsonParser::getString(data, "nrfChannel");
    if (v.length() > 0) _settings.nrfChannel = (uint8_t)constrain(v.toInt(), 0, 125);
    v = SimpleJsonParser::getString(data, "nrfPaLevel");
    if (v.length() > 0) _settings.nrfPaLevel = (uint8_t)constrain(v.toInt(), 0, 3);
    v = SimpleJsonParser::getString(data, "nrfDataRate");
    if (v.length() > 0) _settings.nrfDataRate = (uint8_t)constrain(v.toInt(), 0, 2);
    bool radioChanged = (prevCh != _settings.nrfChannel || prevPa != _settings.nrfPaLevel || prevDr != _settings.nrfDataRate);
    v = SimpleJsonParser::getString(data, "requireBothAgree");
    if (v.length() > 0) _settings.requireBothAgree = (v == "true" || v == "1");
    v = SimpleJsonParser::getString(data, "autoControlEnabled");
    if (v.length() > 0) _settings.autoControlEnabled = (v == "true" || v == "1");

    applySettings();
    saveSettingsNvs();

    // Push config update to Arduino
    ConfigUpdatePayload cfg;
    memset(&cfg, 0, sizeof(cfg));
    cfg.flowCheckSec      = _settings.flowCheckSec;
    cfg.pumpRetryMin      = _settings.pumpRetryMin;
    cfg.nrfTimeoutMs      = _settings.nrfTimeoutMs;
    cfg.pumpActiveHigh    = _settings.pumpActiveHigh;
    cfg.flowPulsePerLiter = _settings.flowPulsePerLiter;
    cfg.enableWatchdog    = _settings.enableWatchdog;
    cfg.intakeSensorEnabled = _intakeSensorEnabled ? 1 : 0;
    cfg.flowMinPulses       = _settings.flowMinPulses;
    cfg.setControlEnabled   = _settings.setControlEnabled ? 1 : 0;
    cfg.minFlowMlMin        = _settings.minFlowMlMin;
    cfg.nrfChannel          = _settings.nrfChannel;
    cfg.nrfPaLevel          = _settings.nrfPaLevel;
    cfg.nrfDataRate         = _settings.nrfDataRate;
    cfg.radioPendingFlag    = radioChanged ? 1 : 0;
    _nrf.sendConfigUpdate(cfg);

    _ble.sendJson("{\"type\":\"ack\",\"msg\":\"settings_applied\"}");
    return;
  }

  if (type == "set_schedule") {
    _smartEnabled = SimpleJsonParser::getBool(json, "enabled", _smartEnabled);
    _intakeSensorEnabled = SimpleJsonParser::getBool(json, "intakeSensorEnabled", _intakeSensorEnabled);
    int hr = SimpleJsonParser::getInt(json, "hour", -1);
    int mn = SimpleJsonParser::getInt(json, "minute", 0);
    int sc = SimpleJsonParser::getInt(json, "second", 0);
    if (hr >= 0 && hr < 24) {
      _syncedHour = (uint8_t)hr;
      _syncedMin  = (uint8_t)constrain(mn, 0, 59);
      _syncedSec  = (uint8_t)constrain(sc, 0, 59);
      _timeSyncMillis = millis();
      _hasTimeSync = true;
    }
    String wMask = SimpleJsonParser::getString(json, "waterCutMask");
    if (wMask.length() > 0) _waterCutMask = (uint32_t)strtoul(wMask.c_str(), nullptr, 10);
    String pMask = SimpleJsonParser::getString(json, "powerCutMask");
    if (pMask.length() > 0) _powerCutMask = (uint32_t)strtoul(pMask.c_str(), nullptr, 10);

    String minStr = SimpleJsonParser::getString(json, "min");
    if (minStr.length() > 0) {
      int idx = 0;
      int start = 0;
      while (idx < 24 && start <= (int)minStr.length()) {
        int comma = minStr.indexOf(',', start);
        String tok = (comma < 0) ? minStr.substring(start) : minStr.substring(start, comma);
        int val = tok.toInt();
        if (val >= 10 && val <= 95) _hourlyMin[idx] = (uint8_t)val;
        idx++;
        if (comma < 0) break;
        start = comma + 1;
      }
    }
    String tgtStr = SimpleJsonParser::getString(json, "target");
    if (tgtStr.length() > 0) {
      int idx = 0;
      int start = 0;
      while (idx < 24 && start <= (int)tgtStr.length()) {
        int comma = tgtStr.indexOf(',', start);
        String tok = (comma < 0) ? tgtStr.substring(start) : tgtStr.substring(start, comma);
        int val = tok.toInt();
        if (val >= 20 && val <= 100) _hourlyTarget[idx] = (uint8_t)val;
        idx++;
        if (comma < 0) break;
        start = comma + 1;
      }
    }

    saveSmartSchedule();

    ConfigUpdatePayload cfg;
    memset(&cfg, 0, sizeof(cfg));
    cfg.flowCheckSec        = _settings.flowCheckSec;
    cfg.pumpRetryMin        = _settings.pumpRetryMin;
    cfg.nrfTimeoutMs        = _settings.nrfTimeoutMs;
    cfg.pumpActiveHigh      = _settings.pumpActiveHigh;
    cfg.flowPulsePerLiter   = _settings.flowPulsePerLiter;
    cfg.enableWatchdog      = _settings.enableWatchdog;
    cfg.intakeSensorEnabled = _intakeSensorEnabled ? 1 : 0;
    cfg.flowMinPulses       = _settings.flowMinPulses;
    cfg.setControlEnabled   = _settings.setControlEnabled ? 1 : 0;
    cfg.minFlowMlMin        = _settings.minFlowMlMin;
    cfg.nrfChannel          = _settings.nrfChannel;
    cfg.nrfPaLevel          = _settings.nrfPaLevel;
    cfg.nrfDataRate         = _settings.nrfDataRate;
    cfg.radioPendingFlag    = 0;
    _nrf.sendConfigUpdate(cfg);

    _ble.sendJson("{\"type\":\"ack\",\"msg\":\"schedule_saved\"}");
    return;
  }

  if (type == "req") {
    String req = SimpleJsonParser::getString(json, "req");
    if (req == "status") {
      sendStatus();
    } else if (req == "diagnostics") {
      sendDiagnostics();
    }
    return;
  }
}

void SystemManager::sendTelemetry() {
  if (!_ble.isConnected()) return;

  SimpleJsonBuilder b;
  b.add("type", BLE_MSG_TELEMETRY);
  b.beginObject("data");
  b.add("uptimeMs",      (uint32_t)millis());
  b.add("levelMm",       (uint32_t)_sensors.getLevelMm());
  b.add("levelPct",      (uint32_t)_sensors.getLevelPercent());
  b.add("usMm",          (uint32_t)_sensors.getUltrasonicMm());
  b.add("usValid",       _sensors.isUltrasonicValid());
  b.add("floatLow",      _sensors.getFloatLow());
  b.add("floatHigh",     _sensors.getFloatHigh());
  b.add("mismatch",      _sensors.hasMismatch());
  b.add("sensorMode",    (uint32_t)static_cast<uint8_t>(_sensors.getMode()));

  if (_hasRemoteStatus) {
    b.add("pumpState",      _remoteStatus.pumpState != 0);
    b.add("flowDetected",   _remoteStatus.flowPulseDetected != 0);
    b.add("flowRateMlMin",  (uint32_t)_remoteStatus.flowRateMlMin);
    b.add("pumpMinutes",    (uint32_t)_remoteStatus.pumpOnMinutes);
    b.add("remoteAlarms",   (uint32_t)_remoteStatus.alarmFlags);
    b.add("remoteWdResets", (uint32_t)_remoteStatus.watchdogResets);
    b.add("remoteNrfQ",     (uint32_t)_remoteStatus.nrfQuality);
    b.add("supplyMv",       (uint32_t)_remoteStatus.supplyMv);
  }

  b.add("alarms",       (uint32_t)getAlarmFlags());
  b.add("state",        (uint32_t)static_cast<uint8_t>(_state));
  b.add("bleConnected", _ble.isConnected());
  b.add("nrfLinkUp",    _nrf.isLinkUp());
  b.add("nrfQuality",   (uint32_t)_nrf.getQuality());
  b.add("rssi",         (uint32_t)_nrf.getRssi());
  b.add("intakeWaterOk",_hasRemoteStatus ? (_remoteStatus.intakeWaterPresent != 0) : true);
  b.add("espHour",      (int)getCurrentHour());
  b.add("smartActive",  _smartEnabled);
  b.endObject();
  _ble.sendJson(b.toString());
}

void SystemManager::sendStatus() {
  if (!_ble.isConnected()) return;

  SimpleJsonBuilder b;
  b.add("type", BLE_MSG_STATUS);
  b.beginObject("data");
  b.add("fwVersion",   FW_VERSION_STRING);
  b.add("author",      FW_AUTHOR);
  b.add("buildDate",   FW_BUILD_DATE);
  b.add("uptimeMs",    (uint32_t)millis());
  b.add("state",       (uint32_t)static_cast<uint8_t>(_state));
  b.add("bleState",    (uint32_t)static_cast<uint8_t>(_bleState));
  b.add("nrfState",    (uint32_t)static_cast<uint8_t>(_nrfState));
  b.add("resetReason", _resetReason);
  b.add("wdtReset",    _wdtReset);
  b.add("alarms",      (uint32_t)getAlarmFlags());

  // sensors nested object
  b.beginObject("sensors");
  b.add("mode",        (uint32_t)static_cast<uint8_t>(_sensors.getMode()));
  b.add("usMm",        (uint32_t)_sensors.getUltrasonicMm());
  b.add("usValid",     _sensors.isUltrasonicValid());
  b.add("floatLow",    _sensors.getFloatLow());
  b.add("floatHigh",   _sensors.getFloatHigh());
  b.add("floatLowOk",  _sensors.isFloatLowValid());
  b.add("floatHighOk", _sensors.isFloatHighValid());
  b.add("levelMm",     (uint32_t)_sensors.getLevelMm());
  b.add("levelPct",    (uint32_t)_sensors.getLevelPercent());
  b.add("mismatch",    _sensors.hasMismatch());
  b.add("failFlags",   (uint32_t)_sensors.getSensorFailFlags());
  b.endObject();

  // nrf nested object
  b.beginObject("nrf");
  b.add("linkUp",      _nrf.isLinkUp());
  b.add("quality",     (uint32_t)_nrf.getQuality());
  b.add("rssi",        (uint32_t)_nrf.getRssi());
  b.add("lastRxMs",    (uint32_t)_nrf.getLastRxMs());
  b.add("txAttempts",  (uint32_t)_nrf.getTxAttempts());
  b.add("txFailures",  (uint32_t)_nrf.getTxFailures());
  b.add("rxCount",     (uint32_t)_nrf.getRxCount());
  b.endObject();

  // remote nested object (Arduino status)
  if (_hasRemoteStatus) {
    b.beginObject("remote");
    b.add("pumpState",     _remoteStatus.pumpState != 0);
    b.add("flowDetected",  _remoteStatus.flowPulseDetected != 0);
    b.add("flowRateMlMin", (uint32_t)_remoteStatus.flowRateMlMin);
    b.add("flowPulses",    (uint32_t)_remoteStatus.flowPulseCount);
    b.add("pumpMinutes",   (uint32_t)_remoteStatus.pumpOnMinutes);
    b.add("alarms",        (uint32_t)_remoteStatus.alarmFlags);
    b.add("wdResets",      (uint32_t)_remoteStatus.watchdogResets);
    b.add("nrfQuality",    (uint32_t)_remoteStatus.nrfQuality);
    b.add("supplyMv",      (uint32_t)_remoteStatus.supplyMv);
    String fwVer = String(_remoteStatus.firmwareMajor) + "." +
                   String(_remoteStatus.firmwareMinor) + "." +
                   String(_remoteStatus.firmwarePatch);
    b.add("fwVersion", fwVer);
    b.endObject();
  }

  // settings nested object
  b.beginObject("settings");
  b.add("sensorMode",        (uint32_t)static_cast<uint8_t>(_settings.sensorMode));
  b.add("tankHeightMm",      (uint32_t)_settings.tankHeightMm);
  b.add("tankDiameterMm",    (uint32_t)_settings.tankDiameterMm);
  b.add("sensorOffsetMm",    (uint32_t)_settings.sensorOffsetMm);
  b.add("fullDistMm",        (uint32_t)_settings.fullDistMm);
  b.add("offsetMm",          (long)_settings.offsetMm);
  b.addFloat("calibration",  _settings.calibration);
  b.add("lowLevelPct",       (uint32_t)_settings.lowLevelPct);
  b.add("highLevelPct",      (uint32_t)_settings.highLevelPct);
  b.add("flowCheckSec",      (uint32_t)_settings.flowCheckSec);
  b.add("pumpRetryMin",      (uint32_t)_settings.pumpRetryMin);
  b.add("nrfTimeoutMs",      (uint32_t)_settings.nrfTimeoutMs);
  b.add("pumpActiveHigh",    _settings.pumpActiveHigh != 0);
  b.add("flowPulsePerLiter", (uint32_t)_settings.flowPulsePerLiter);
  b.add("flowMinPulses",     (uint32_t)_settings.flowMinPulses);
  b.add("minFlowMlMin",      (uint32_t)_settings.minFlowMlMin);
  b.add("setControlEnabled", _settings.setControlEnabled);
  b.add("enableWatchdog",    _settings.enableWatchdog != 0);
  b.add("nrfChannel",        (uint32_t)_settings.nrfChannel);
  b.add("nrfPaLevel",        (uint32_t)_settings.nrfPaLevel);
  b.add("nrfDataRate",       (uint32_t)_settings.nrfDataRate);
  b.add("activeChannel",     (uint32_t)_nrf.getActiveChannel());
  b.add("activePaLevel",     (uint32_t)_nrf.getActivePaLevel());
  b.add("activeDataRate",    (uint32_t)_nrf.getActiveDataRate());
  b.add("nrfPending",        _nrf.isRadioPending());
  b.add("requireBothAgree",  _settings.requireBothAgree);
  b.add("autoControl",       _settings.autoControlEnabled);
  b.endObject();
  b.endObject();
  _ble.sendJson(b.toString());
}

void SystemManager::sendDiagnostics() {
  if (!_ble.isConnected()) return;

  SimpleJsonBuilder b;
  b.add("type", BLE_MSG_DIAGNOSTICS);
  b.beginObject("data");
  b.add("fwVersion",   FW_VERSION_STRING);
  b.add("fwAuthor",    FW_AUTHOR);
  b.add("buildDate",   FW_BUILD_DATE);
  b.add("uptimeMs",    (uint32_t)millis());
  b.add("resetReason", _resetReason);
  b.add("wdtReset",    _wdtReset);
  b.add("bootCount",   (uint32_t)_bootCount);
  b.add("freeHeap",    (uint32_t)ESP.getFreeHeap());
  b.add("chipModel",   ESP.getChipModel());
  b.add("chipRev",     (uint32_t)ESP.getChipRevision());
  b.add("cpuFreqMHz",  (uint32_t)ESP.getCpuFreqMHz());
  b.add("flashSize",   (uint32_t)ESP.getFlashChipSize());
  b.add("nrfTxTotal",  (uint32_t)_nrf.getTxAttempts());
  b.add("nrfTxFailed", (uint32_t)_nrf.getTxFailures());
  b.add("nrfRxCount",  (uint32_t)_nrf.getRxCount());
  b.add("nrfQuality",  (uint32_t)_nrf.getQuality());
  b.add("nrfRssi",     (uint32_t)_nrf.getRssi());
  b.add("nrfLastRxMs",   (uint32_t)_nrf.getLastRxMs());
  b.add("nrfChannel",    (uint32_t)_nrf.getActiveChannel());
  b.add("nrfPaLevel",    (uint32_t)_nrf.getActivePaLevel());
  b.add("nrfDataRate",   (uint32_t)_nrf.getActiveDataRate());
  b.add("nrfPending",    _nrf.isRadioPending());
  b.add("alarms",        (uint32_t)getAlarmFlags());
  b.endObject();
  _ble.sendJson(b.toString());
}

void SystemManager::sendAlarmJson(uint16_t flags, uint8_t code) {
  if (!_ble.isConnected()) return;

  SimpleJsonBuilder b;
  b.add("type", BLE_MSG_ALARM);
  b.beginObject("data");
  b.add("flags",     (uint32_t)flags);
  b.add("code",      (uint32_t)code);
  b.add("timestamp", (uint32_t)millis());
  b.endObject();
  _ble.sendJson(b.toString());
}

uint8_t SystemManager::getCurrentHour() const {
  if (!_hasTimeSync) return 12;
  uint32_t elapsedSec = (millis() - _timeSyncMillis) / 1000u;
  uint32_t totalSec = (uint32_t)_syncedHour * 3600u + (uint32_t)_syncedMin * 60u + (uint32_t)_syncedSec + elapsedSec;
  return (uint8_t)((totalSec / 3600u) % 24u);
}

void SystemManager::loadSmartSchedule() {
  if (_prefs.begin("wt_smart", true)) {
    _smartEnabled        = _prefs.getBool("en", false);
    _intakeSensorEnabled = _prefs.getBool("intake", false);
    _waterCutMask        = _prefs.getUInt("wmask", 0);
    _powerCutMask        = _prefs.getUInt("pmask", 0);
    _syncedHour          = _prefs.getUChar("hr", 12);
    _hasTimeSync         = _prefs.getBool("tsync", false);
    _timeSyncMillis      = millis();
    if (_prefs.getBytesLength("min24") == 24) {
      _prefs.getBytes("min24", _hourlyMin, 24);
    }
    if (_prefs.getBytesLength("tgt24") == 24) {
      _prefs.getBytes("tgt24", _hourlyTarget, 24);
    }
    _prefs.end();
  }
}

void SystemManager::saveSmartSchedule() {
  if (_prefs.begin("wt_smart", false)) {
    _prefs.putBool("en", _smartEnabled);
    _prefs.putBool("intake", _intakeSensorEnabled);
    _prefs.putUInt("wmask", _waterCutMask);
    _prefs.putUInt("pmask", _powerCutMask);
    _prefs.putUChar("hr", _syncedHour);
    _prefs.putBool("tsync", _hasTimeSync);
    _prefs.putBytes("min24", _hourlyMin, 24);
    _prefs.putBytes("tgt24", _hourlyTarget, 24);
    _prefs.end();
  }
}

void SystemManager::saveSettingsNvs() {
  if (_prefs.begin("wt_cfg", false)) {
    _prefs.putUShort("h", _settings.tankHeightMm);
    _prefs.putUShort("d", _settings.tankDiameterMm);
    _prefs.putUShort("so", _settings.sensorOffsetMm);
    _prefs.putUShort("fd", _settings.fullDistMm);
    _prefs.putShort("of", _settings.offsetMm);
    _prefs.putFloat("cal", _settings.calibration);
    _prefs.putUChar("lo", _settings.lowLevelPct);
    _prefs.putUChar("hi", _settings.highLevelPct);
    _prefs.putUChar("sm", static_cast<uint8_t>(_settings.sensorMode));
    _prefs.putBool("rb", _settings.requireBothAgree);
    _prefs.putBool("ac", _settings.autoControlEnabled);
    _prefs.putUShort("fc", _settings.flowCheckSec);
    _prefs.putUShort("pr", _settings.pumpRetryMin);
    _prefs.putUShort("fp", _settings.flowPulsePerLiter);
    _prefs.putUShort("fmp", _settings.flowMinPulses);
    _prefs.putUShort("mfl", _settings.minFlowMlMin);
    _prefs.putBool("setc", _settings.setControlEnabled);
    _prefs.putUShort("nt", _settings.nrfTimeoutMs);
    _prefs.putUChar("pa", _settings.pumpActiveHigh);
    _prefs.putUChar("wd", _settings.enableWatchdog);
    _prefs.putUChar("ch", _settings.nrfChannel);
    _prefs.putUChar("paL", _settings.nrfPaLevel);
    _prefs.putUChar("dr", _settings.nrfDataRate);
    _prefs.end();
  }
}

void SystemManager::loadSettingsNvs() {
  if (_prefs.begin("wt_cfg", false)) {
    _bootCount = _prefs.getUInt("boot", 0) + 1;
    _prefs.putUInt("boot", _bootCount);
    _settings.tankHeightMm      = _prefs.getUShort("h", _settings.tankHeightMm);
    _settings.tankDiameterMm    = _prefs.getUShort("d", _settings.tankDiameterMm);
    _settings.sensorOffsetMm    = _prefs.getUShort("so", _settings.sensorOffsetMm);
    _settings.fullDistMm        = _prefs.getUShort("fd", _settings.fullDistMm);
    _settings.offsetMm          = _prefs.getShort("of", _settings.offsetMm);
    _settings.calibration       = _prefs.getFloat("cal", _settings.calibration);
    _settings.lowLevelPct       = _prefs.getUChar("lo", _settings.lowLevelPct);
    _settings.highLevelPct      = _prefs.getUChar("hi", _settings.highLevelPct);
    _settings.sensorMode        = static_cast<SensorMode>(_prefs.getUChar("sm", static_cast<uint8_t>(_settings.sensorMode)));
    _settings.requireBothAgree  = _prefs.getBool("rb", _settings.requireBothAgree);
    _settings.autoControlEnabled= _prefs.getBool("ac", _settings.autoControlEnabled);
    _settings.flowCheckSec      = _prefs.getUShort("fc", _settings.flowCheckSec);
    _settings.pumpRetryMin      = _prefs.getUShort("pr", _settings.pumpRetryMin);
    _settings.flowPulsePerLiter = _prefs.getUShort("fp", _settings.flowPulsePerLiter);
    _settings.flowMinPulses     = _prefs.getUShort("fmp", _settings.flowMinPulses);
    _settings.minFlowMlMin      = _prefs.getUShort("mfl", _settings.minFlowMlMin);
    _settings.setControlEnabled = _prefs.getBool("setc", _settings.setControlEnabled);
    _settings.nrfTimeoutMs      = _prefs.getUShort("nt", _settings.nrfTimeoutMs);
    _settings.pumpActiveHigh    = _prefs.getUChar("pa", _settings.pumpActiveHigh);
    _settings.enableWatchdog    = _prefs.getUChar("wd", _settings.enableWatchdog);
    _settings.nrfChannel        = _prefs.getUChar("ch", _settings.nrfChannel);
    _settings.nrfPaLevel        = _prefs.getUChar("paL", _settings.nrfPaLevel);
    _settings.nrfDataRate       = _prefs.getUChar("dr", _settings.nrfDataRate);
    _prefs.end();
  }
}
