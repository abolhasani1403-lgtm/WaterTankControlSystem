#include "NRFManager.h"

static uint8_t calcXor(const char* s, int len) {
  uint8_t c = 0;
  for (int i = 0; i < len; i++) c ^= (uint8_t)s[i];
  return c;
}

static bool verifyAndStripChecksum(String& line) {
  int star = line.lastIndexOf('*');
  if (star < 0) return true; // Backward-compatible if no checksum
  if (star + 3 != (int)line.length()) return false;
  uint8_t expected = calcXor(line.c_str(), star);
  long got = strtol(line.substring(star + 1).c_str(), nullptr, 16);
  if ((uint8_t)got != expected) return false;
  line = line.substring(0, star);
  return true;
}

static void printWithChecksum(HardwareSerial& ser, const String& payload) {
  uint8_t c = calcXor(payload.c_str(), payload.length());
  char buf[6];
  snprintf(buf, sizeof(buf), "*%02X\n", c);
  ser.print(payload);
  ser.print(buf);
}

NRFManager::NRFManager()
  : _linkUp(false)
  , _quality(0)
  , _rssi(-70)
  , _lastRxMs(0)
  , _txAttempts(0)
  , _txFailures(0)
  , _rxCount(0)
  , _activeChannel(108)
  , _activePaLevel(3)
  , _activeDataRate(0)
  , _radioPending(false)
  , _hasNewStatus(false)
  , _hasNewAlarm(false)
  , _hasRemoteSensors(false)
  , _hasNewSensorFrame(false)
  , _uartLinkUp(false)
  , _lastUartRxMs(0)
  , _remoteUsMm(0)
  , _remoteUsValid(false)
  , _remoteFloatLow(false)
  , _remoteFloatHigh(false)
{
  memset(&_lastStatus, 0, sizeof(_lastStatus));
  memset(&_lastAlarm, 0, sizeof(_lastAlarm));
}

bool NRFManager::begin() {
  Serial1.begin(UART_BRIDGE_BAUD, SERIAL_8N1, PIN_UART_RX, PIN_UART_TX);
  _rxBuf.reserve(160);
  DBG_PRINTF("[BRIDGE] Serial1 started on RX=GPIO%d, TX=GPIO%d @ %u baud\n",
             PIN_UART_RX, PIN_UART_TX, UART_BRIDGE_BAUD);
  return true;
}

void NRFManager::update() {
  while (Serial1.available() > 0) {
    char ch = (char)Serial1.read();
    if (ch == '\n') {
      _rxBuf.trim();
      if (_rxBuf.length() > 0) {
        if (verifyAndStripChecksum(_rxBuf)) {
          parseLine(_rxBuf);
        }
      }
      _rxBuf = "";
    } else if (ch != '\r' && _rxBuf.length() < 150) {
      _rxBuf += ch;
    }
  }

  uint32_t now = millis();
  if (_lastUartRxMs == 0 || (now - _lastUartRxMs > 4000u)) {
    _uartLinkUp = false;
    _linkUp = false;
    _quality = 0;
  } else if (_lastRxMs == 0 || (now - _lastRxMs > NRF_TIMEOUT_MS + 1500u)) {
    _linkUp = false;
    _quality = 0;
  }
}

void NRFManager::parseLine(const String& line) {
  if (line.startsWith("$S,")) {
    long vals[19] = {0};
    int idx = 0;
    int start = 3;
    while (idx < 19 && start <= (int)line.length()) {
      int comma = line.indexOf(',', start);
      String tok = (comma >= 0) ? line.substring(start, comma) : line.substring(start);
      vals[idx++] = tok.toInt();
      if (comma < 0) break;
      start = comma + 1;
    }
    if (idx >= 15) {
      _lastUartRxMs = millis();
      _uartLinkUp = true;

      _remoteUsMm      = (uint16_t)vals[0];
      _remoteUsValid   = (vals[1] != 0);
      _remoteFloatLow  = (vals[2] != 0);
      _remoteFloatHigh = (vals[3] != 0);
      _hasRemoteSensors = true;
      _hasNewSensorFrame = true;

      bool unoNrfOk    = (vals[4] != 0);
      _lastStatus.pumpState          = (uint8_t)vals[5];
      _lastStatus.flowPulseDetected  = (uint8_t)vals[6];
      _lastStatus.flowPulseCount     = (uint16_t)vals[7];
      _lastStatus.flowRateMlMin      = (uint16_t)vals[8];
      _lastStatus.pumpOnMinutes      = (uint8_t)vals[9];
      _lastStatus.alarmFlags         = (uint16_t)vals[10];
      _lastStatus.watchdogResets     = (uint8_t)vals[11];
      _lastStatus.nrfQuality         = (uint8_t)vals[12];
      _lastStatus.supplyMv           = (uint16_t)vals[13];
      _lastStatus.intakeWaterPresent = (uint8_t)vals[14];
      if (idx >= 19) {
        _activeChannel  = (uint8_t)vals[15];
        _activePaLevel  = (uint8_t)vals[16];
        _activeDataRate = (uint8_t)vals[17];
        _radioPending   = (vals[18] != 0);
      }
      _hasNewStatus = true;

      if (unoNrfOk) {
        _lastRxMs = millis();
      }
      _rxCount++;
      _linkUp  = unoNrfOk;
      _quality = unoNrfOk ? (uint8_t)vals[12] : 0;
      _rssi    = unoNrfOk ? -55 : -90;
    }
  } else if (line.startsWith("$A,")) {
    int c1 = line.indexOf(',', 3);
    if (c1 > 3) {
      _lastUartRxMs = millis();
      _uartLinkUp = true;
      _lastAlarm.alarmFlags = (uint16_t)line.substring(3, c1).toInt();
      _lastAlarm.alarmCode  = (uint8_t)line.substring(c1 + 1).toInt();
      _hasNewAlarm = true;
      _rxCount++;
    }
  }
}

bool NRFManager::sendPumpCmd(uint8_t cmd, uint8_t reason) {
  _txAttempts++;
  String p = "$P," + String(cmd) + "," + String(reason);
  printWithChecksum(Serial1, p);
  return true;
}

bool NRFManager::sendSensorData(const SensorDataPayload& data) {
  _txAttempts++;
  String p = "$D," + String(data.sensorMode) + "," + String(data.levelMm) + "," +
             String(data.levelPercent) + "," + String(data.mismatch) + "," +
             String(data.sensorFailFlag);
  printWithChecksum(Serial1, p);
  return true;
}

bool NRFManager::sendConfigUpdate(const ConfigUpdatePayload& cfg) {
  _txAttempts++;
  String p = "$C," + String(cfg.flowCheckSec) + "," + String(cfg.pumpRetryMin) + "," +
             String(cfg.nrfTimeoutMs) + "," + String(cfg.flowPulsePerLiter) + "," +
             String(cfg.pumpActiveHigh) + "," + String(cfg.enableWatchdog) + "," +
             String(cfg.intakeSensorEnabled) + "," + String(cfg.flowMinPulses) + "," +
             String(cfg.setControlEnabled) + "," + String(cfg.minFlowMlMin) + "," +
             String(cfg.nrfChannel) + "," + String(cfg.nrfPaLevel) + "," +
             String(cfg.nrfDataRate) + "," + String(cfg.radioPendingFlag);
  printWithChecksum(Serial1, p);
  return true;
}

bool NRFManager::sendPing() {
  return true;
}

bool NRFManager::getStatus(StatusRspPayload& out) {
  if (!_hasNewStatus) return false;
  out = _lastStatus;
  _hasNewStatus = false;
  return true;
}

bool NRFManager::getAlarm(AlarmPayload& out) {
  if (!_hasNewAlarm) return false;
  out = _lastAlarm;
  _hasNewAlarm = false;
  return true;
}
