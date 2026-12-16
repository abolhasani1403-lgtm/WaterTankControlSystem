#include <SPI.h>
#include <RF24.h>
#include <EEPROM.h>
#include <SoftwareSerial.h>
#include "Config.h"
#include "Protocol.h"

RF24 radio(PIN_NRF_CE, PIN_NRF_CSN);
SoftwareSerial espSerial(PIN_ESP_RX, PIN_ESP_TX);

static const uint8_t PIPE_P0[5] = NRF_PIPE_ADDR_P0;
static const uint8_t PIPE_P1[5] = NRF_PIPE_ADDR_P1;

static uint8_t  g_seq = 0;
static bool     g_nrfOk = false;
static bool     g_nrfChipOk = false;
static uint32_t g_lastNrfRx = 0;
static uint32_t g_lastSensorMs = 0;
static uint32_t g_lastNrfSendMs = 0;
static uint32_t g_lastEspSendMs = 0;

static uint16_t g_usMm = 0;
static bool     g_usValid = false;
static uint16_t g_usCandidateMm = 0;
static uint8_t  g_usJumpStreak = 0;
static uint8_t  g_usInvalidStreak = 0;
static bool     g_fLow = false;
static bool     g_fHigh = false;

static uint8_t  g_sensorMode = SENSOR_MODE_HYBRID;
static uint16_t g_levelMm = 0;
static uint8_t  g_levelPct = 0;
static uint8_t  g_mismatch = 0;
static uint8_t  g_sensorFail = 0;

static StatusRspPayload g_remoteStatus;
static String g_espBuf;
uint8_t g_activeCh = NRF_CHANNEL;
uint8_t g_activePa = 3;
uint8_t g_activeDr = 0;
uint8_t g_pendingCh = NRF_CHANNEL;
uint8_t g_pendingPa = 3;
uint8_t g_pendingDr = 0;
bool g_hasPendingRadio = false;
uint32_t g_radioSwitchAtMs = 0;
uint16_t g_nrfTimeoutMs = NRF_TIMEOUT_MS;

void applyRadioConfig(uint8_t ch, uint8_t pa, uint8_t dr) {
  if (ch > 125) ch = NRF_CHANNEL;
  if (pa > 3) pa = 3;
  if (dr > 2) dr = 0;
  g_activeCh = ch;
  g_activePa = pa;
  g_activeDr = dr;
  radio.stopListening();
  radio.setChannel(ch);
  const rf24_pa_dbm_e paMap[4] = { RF24_PA_MIN, RF24_PA_LOW, RF24_PA_HIGH, RF24_PA_MAX };
  radio.setPALevel(paMap[pa]);
  const rf24_datarate_e drMap[3] = { RF24_250KBPS, RF24_1MBPS, RF24_2MBPS };
  radio.setDataRate(drMap[dr]);
  radio.flush_rx();
  radio.flush_tx();
  radio.startListening();
}

static uint8_t calcXorStr(const char* s, int len) {
  uint8_t c = 0;
  for (int i = 0; i < len; i++) c ^= (uint8_t)s[i];
  return c;
}

static bool verifyAndStripXor(String& line) {
  int star = line.lastIndexOf('*');
  if (star < 0) return true;
  if (star + 3 != (int)line.length()) return false;
  uint8_t expected = calcXorStr(line.c_str(), star);
  long got = strtol(line.substring(star + 1).c_str(), nullptr, 16);
  if ((uint8_t)got != expected) return false;
  line = line.substring(0, star);
  return true;
}

static void sendEspLine(const String& payload) {
  uint8_t c = calcXorStr(payload.c_str(), payload.length());
  char buf[6];
  snprintf(buf, sizeof(buf), "*%02X\n", c);
  espSerial.print(payload);
  espSerial.print(buf);
}

static uint8_t calcCrc(const NRFPacket& p) {
  return crc8((const uint8_t*)&p, NRF_PACKET_SIZE - 1);
}

static bool sendNrfPacket(uint8_t msgType, const void* data, uint8_t len) {
  NRFPacket pkt;
  memset(&pkt, 0, sizeof(pkt));
  pkt.startByte  = NRF_START_BYTE;
  pkt.msgType    = msgType;
  pkt.seqNum     = g_seq++;
  pkt.payloadLen = len;
  if (data && len > 0 && len <= NRF_PAYLOAD_SIZE) {
    memcpy(pkt.payload, data, len);
  }
  pkt.crc = calcCrc(pkt);

  radio.stopListening();
  bool ok = radio.write(&pkt, sizeof(pkt));
  radio.startListening();
  return ok;
}

static uint16_t readOneUltrasonicMm() {
  digitalWrite(PIN_US_TRIG, LOW);
  delayMicroseconds(4);
  digitalWrite(PIN_US_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_US_TRIG, LOW);

  unsigned long dur = pulseIn(PIN_US_ECHO, HIGH, US_TIMEOUT_US);
  if (dur == 0) return 0;
  uint16_t mm = (uint16_t)((dur * 343UL) / 2000UL);
  if (mm >= US_MIN_DIST_MM && mm <= US_MAX_DIST_MM) return mm;
  return 0;
}

static void readSensors() {
  // Reed switches: INPUT_PULLUP -> connected to GND (LOW) = active/wet
  g_fLow  = (digitalRead(PIN_FLOAT_LOW)  == (FLOAT_ACTIVE_LOW ? LOW : HIGH));
  g_fHigh = (digitalRead(PIN_FLOAT_HIGH) == (FLOAT_ACTIVE_LOW ? LOW : HIGH));

  // Take 3 quick samples and pick median
  uint16_t s[3];
  uint8_t validCnt = 0;
  for (uint8_t i = 0; i < 3; i++) {
    uint16_t v = readOneUltrasonicMm();
    if (v > 0) s[validCnt++] = v;
    delay(15);
  }
  uint16_t newMm = 0;
  if (validCnt == 1) {
    newMm = s[0];
  } else if (validCnt == 2) {
    newMm = (uint16_t)((s[0] + s[1]) / 2u);
  } else if (validCnt == 3) {
    if (s[0] > s[1]) { uint16_t t = s[0]; s[0] = s[1]; s[1] = t; }
    if (s[1] > s[2]) { uint16_t t = s[1]; s[1] = s[2]; s[2] = t; }
    if (s[0] > s[1]) { uint16_t t = s[0]; s[0] = s[1]; s[1] = t; }
    newMm = s[1];
  }

  // Spike & fault debouncing
  if (newMm == 0) {
    g_usJumpStreak = 0;
    if (g_usInvalidStreak < 255) g_usInvalidStreak++;
    if (g_usInvalidStreak >= US_DEBOUNCE_CONFIRM_CNT) {
      g_usMm = 0;
      g_usValid = false;
    }
  } else {
    g_usInvalidStreak = 0;
    if (!g_usValid) {
      g_usMm = newMm;
      g_usValid = true;
      g_usJumpStreak = 0;
    } else {
      uint16_t diff = (newMm > g_usMm) ? (newMm - g_usMm) : (g_usMm - newMm);
      if (diff <= US_SPIKE_THRESHOLD_MM) {
        g_usMm = newMm;
        g_usJumpStreak = 0;
      } else {
        uint16_t candDiff = (newMm > g_usCandidateMm) ? (newMm - g_usCandidateMm) : (g_usCandidateMm - newMm);
        if (g_usJumpStreak == 0 || candDiff > US_SPIKE_THRESHOLD_MM) {
          g_usCandidateMm = newMm;
          g_usJumpStreak = 1;
        } else {
          g_usJumpStreak++;
          g_usCandidateMm = (uint16_t)((g_usCandidateMm + newMm) / 2u);
          if (g_usJumpStreak >= US_DEBOUNCE_CONFIRM_CNT) {
            g_usMm = newMm;
            g_usJumpStreak = 0;
          }
        }
      }
    }
  }
}

static void pollNrf() {
  while (radio.available()) {
    NRFPacket pkt;
    radio.read(&pkt, sizeof(pkt));
    if (pkt.startByte != NRF_START_BYTE) continue;
    if (pkt.crc != calcCrc(pkt)) continue;

    g_lastNrfRx = millis();
    g_nrfOk = true;

    if (pkt.msgType == MSG_STATUS_RSP && pkt.payloadLen >= sizeof(StatusRspPayload) - 9) {
      memcpy(&g_remoteStatus, pkt.payload, sizeof(StatusRspPayload));
    } else if (pkt.msgType == MSG_ALARM) {
      AlarmPayload ap;
      memcpy(&ap, pkt.payload, sizeof(AlarmPayload));
      sendEspLine("$A," + String(ap.alarmFlags) + "," + String(ap.alarmCode));
    }
  }
  static bool prevNrfOk = false;
  if (millis() - g_lastNrfRx > g_nrfTimeoutMs) {
    g_nrfOk = false;
  }
  if (!g_nrfOk && prevNrfOk && !g_hasPendingRadio) {
    sendEspLine("$A," + String(ALARM_NRF_TIMEOUT | ALARM_EMERGENCY) + ",1");
  }
  prevNrfOk = g_nrfOk;
}

static void handleEspLine(const String& line) {
  if (line.startsWith("$P,")) {
    int c1 = line.indexOf(',', 3);
    if (c1 > 3) {
      PumpCmdPayload p;
      memset(&p, 0, sizeof(p));
      p.cmd = (uint8_t)line.substring(3, c1).toInt();
      p.reason = (uint8_t)line.substring(c1 + 1).toInt();
      p.safetyToken = 0x55AAu;
      sendNrfPacket(MSG_PUMP_CMD, &p, sizeof(p));
    }
  } else if (line.startsWith("$C,")) {
    long v[14] = {0};
    int idx = 0, s = 3;
    while (idx < 14) {
      int cm = line.indexOf(',', s);
      v[idx++] = (cm >= 0 ? line.substring(s, cm) : line.substring(s)).toInt();
      if (cm < 0) break;
      s = cm + 1;
    }
    if (idx >= 7) {
      ConfigUpdatePayload cfg;
      memset(&cfg, 0, sizeof(cfg));
      cfg.flowCheckSec        = (uint16_t)v[0];
      cfg.pumpRetryMin        = (uint16_t)v[1];
      cfg.nrfTimeoutMs        = (uint16_t)v[2];
      cfg.flowPulsePerLiter   = (uint16_t)v[3];
      cfg.pumpActiveHigh      = (uint8_t)v[4];
      cfg.enableWatchdog      = (uint8_t)v[5];
      cfg.intakeSensorEnabled = (uint8_t)v[6];
      cfg.flowMinPulses       = (idx >= 8) ? (uint16_t)v[7] : 1u;
      cfg.setControlEnabled   = (idx >= 9) ? (uint8_t)v[8] : 0u;
      cfg.minFlowMlMin        = (idx >= 10) ? (uint16_t)v[9] : 200u;
      cfg.nrfChannel          = (idx >= 11) ? (uint8_t)v[10] : g_activeCh;
      cfg.nrfPaLevel          = (idx >= 12) ? (uint8_t)v[11] : g_activePa;
      cfg.nrfDataRate         = (idx >= 13) ? (uint8_t)v[12] : g_activeDr;
      cfg.radioPendingFlag    = (idx >= 14) ? (uint8_t)v[13] : 0u;
      if (cfg.nrfTimeoutMs >= 3000u && cfg.nrfTimeoutMs <= 15000u) g_nrfTimeoutMs = cfg.nrfTimeoutMs;
      sendNrfPacket(MSG_CONFIG_UPDATE, &cfg, sizeof(cfg));
      if (cfg.radioPendingFlag == 1 && cfg.nrfChannel <= 125 && cfg.nrfPaLevel <= 3 && cfg.nrfDataRate <= 2) {
        EEPROM.update(0, 0xA7);
        EEPROM.update(1, cfg.nrfChannel);
        EEPROM.update(2, cfg.nrfPaLevel);
        EEPROM.update(3, cfg.nrfDataRate);
        if (cfg.nrfChannel != g_activeCh || cfg.nrfPaLevel != g_activePa || cfg.nrfDataRate != g_activeDr) {
          g_pendingCh = cfg.nrfChannel;
          g_pendingPa = cfg.nrfPaLevel;
          g_pendingDr = cfg.nrfDataRate;
          g_hasPendingRadio = true;
          g_radioSwitchAtMs = millis() + 1200u;
        }
      }
    }
  } else if (line.startsWith("$D,")) {
    long v[5] = {0};
    int idx = 0, s = 3;
    while (idx < 5) {
      int cm = line.indexOf(',', s);
      v[idx++] = (cm >= 0 ? line.substring(s, cm) : line.substring(s)).toInt();
      if (cm < 0) break;
      s = cm + 1;
    }
    if (idx >= 5) {
      g_sensorMode = (uint8_t)v[0];
      g_levelMm    = (uint16_t)v[1];
      g_levelPct   = (uint8_t)v[2];
      g_mismatch   = (uint8_t)v[3];
      g_sensorFail = (uint8_t)v[4];
    }
  }
}

void setup() {
  pinMode(PIN_US_TRIG, OUTPUT);
  digitalWrite(PIN_US_TRIG, LOW);
  pinMode(PIN_US_ECHO, INPUT);
  pinMode(PIN_FLOAT_LOW, INPUT_PULLUP);
  pinMode(PIN_FLOAT_HIGH, INPUT_PULLUP);
  pinMode(PIN_STATUS_LED, OUTPUT);
  pinMode(10, OUTPUT); // Keep AVR SPI in Master mode when CSN != 10
  digitalWrite(10, HIGH);

  memset(&g_remoteStatus, 0, sizeof(g_remoteStatus));
  g_remoteStatus.intakeWaterPresent = 1;

  Serial.begin(115200);
  espSerial.begin(ESP_UART_BAUD);
  g_espBuf.reserve(128);
  if (EEPROM.read(0) == 0xA7) {
    uint8_t ch = EEPROM.read(1);
    uint8_t pa = EEPROM.read(2);
    uint8_t dr = EEPROM.read(3);
    if (ch <= 125 && pa <= 3 && dr <= 2) {
      g_activeCh = ch;
      g_activePa = pa;
      g_activeDr = dr;
    }
  }

  if (radio.begin()) {
    applyRadioConfig(g_activeCh, g_activePa, g_activeDr);
    radio.setCRCLength(NRF_CRC_LENGTH);
    radio.setRetries(15, 15);
    radio.setAutoAck(true);
    // Fixed 32-byte payload
    radio.setPayloadSize(NRF_PACKET_SIZE);
    radio.powerUp();
    // Match ESP32_Node pipe direction: read on P0 (0xCC), write to P1 (0xDD)
    radio.openReadingPipe(1, PIPE_P0);
    radio.openWritingPipe(PIPE_P1);
    radio.startListening();
    g_nrfChipOk = radio.isChipConnected();
    Serial.print(F("[NRF] Init OK, chip="));
    Serial.println(g_nrfChipOk ? F("CONNECTED") : F("NOT FOUND"));
  } else {
    Serial.println(F("[NRF] radio.begin() FAILED"));
  }
}

void loop() {
  uint32_t now = millis();

  while (espSerial.available() > 0) {
    char c = (char)espSerial.read();
    if (c == '\n') {
      g_espBuf.trim();
      if (g_espBuf.length() > 0 && verifyAndStripXor(g_espBuf)) handleEspLine(g_espBuf);
      g_espBuf = "";
    } else if (c != '\r' && g_espBuf.length() < 120) {
      g_espBuf += c;
    }
  }

  pollNrf();

  if (g_hasPendingRadio && (!g_nrfOk || (g_radioSwitchAtMs != 0 && (int32_t)(now - g_radioSwitchAtMs) >= 0))) {
    g_hasPendingRadio = false;
    g_radioSwitchAtMs = 0;
    applyRadioConfig(g_pendingCh, g_pendingPa, g_pendingDr);
  }

  // Read reed switches fast, and ultrasonic every US_READ_INTERVAL_MS (2.5s)
  g_fLow  = (digitalRead(PIN_FLOAT_LOW)  == (FLOAT_ACTIVE_LOW ? LOW : HIGH));
  g_fHigh = (digitalRead(PIN_FLOAT_HIGH) == (FLOAT_ACTIVE_LOW ? LOW : HIGH));
  if (now - g_lastSensorMs >= US_READ_INTERVAL_MS) {
    g_lastSensorMs = now;
    readSensors();
  }

  if (now - g_lastNrfSendMs >= 650u) {
    g_lastNrfSendMs = now;
    SensorDataPayload sd;
    memset(&sd, 0, sizeof(sd));
    sd.sensorMode      = g_sensorMode;
    sd.floatLowState   = g_fLow ? 1 : 0;
    sd.floatHighState  = g_fHigh ? 1 : 0;
    sd.ultrasonicValid = g_usValid ? 1 : 0;
    sd.ultrasonicMm    = g_usMm;
    sd.levelMm         = g_levelMm;
    sd.levelPercent    = g_levelPct;
    sd.mismatch        = g_mismatch;
    sd.sensorFailFlag  = g_sensorFail;
    sendNrfPacket(MSG_SENSOR_DATA, &sd, sizeof(sd));
    if (!g_nrfOk) {
      PingPayload pp;
      pp.senderUptimeMs = now;
      pp.senderRandom = (uint16_t)(now & 0xFFFF);
      sendNrfPacket(MSG_PING_REQ, &pp, sizeof(pp));
    }
    digitalWrite(PIN_STATUS_LED, g_nrfOk ? HIGH : !digitalRead(PIN_STATUS_LED));
  }

  if (now - g_lastEspSendMs >= 500u) {
    g_lastEspSendMs = now;
    char buf[96];
    snprintf(buf, sizeof(buf),
             "$S,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u,%u",
             (unsigned)g_usMm, g_usValid ? 1u : 0u, g_fLow ? 1u : 0u, g_fHigh ? 1u : 0u,
             g_nrfOk ? 1u : 0u, (unsigned)g_remoteStatus.pumpState,
             (unsigned)g_remoteStatus.flowPulseDetected, (unsigned)g_remoteStatus.flowPulseCount,
             (unsigned)g_remoteStatus.flowRateMlMin, (unsigned)g_remoteStatus.pumpOnMinutes,
             (unsigned)g_remoteStatus.alarmFlags, (unsigned)g_remoteStatus.watchdogResets,
             (unsigned)g_remoteStatus.nrfQuality, (unsigned)g_remoteStatus.supplyMv,
             (unsigned)g_remoteStatus.intakeWaterPresent,
             (unsigned)g_activeCh, (unsigned)g_activePa, (unsigned)g_activeDr,
             g_hasPendingRadio ? 1u : 0u);
    sendEspLine(String(buf));
  }
}
