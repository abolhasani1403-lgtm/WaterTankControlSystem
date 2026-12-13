/**
 * @file NRFManager.cpp
 * @brief Implementation of NRFManager for ESP32-C3 Mini
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "NRFManager.h"

NRFManager::NRFManager()
  : _radio(PIN_NRF_CE, PIN_NRF_CSN)
  , _seqCounter(0)
  , _linkUp(false)
  , _quality(0)
  , _rssi(-100)
  , _lastRxMs(0)
  , _lastTxMs(0)
  , _hasNewStatus(false)
  , _hasNewAlarm(false)
  , _pingSentMs(0)
  , _pingPending(false)
  , _txAttempts(0)
  , _txFailures(0)
  , _rxCount(0)
  , _successIdx(0)
{
  memset(&_lastStatus, 0, sizeof(_lastStatus));
  memset(&_lastAlarm, 0, sizeof(_lastAlarm));
  memset(&_lastPingRsp, 0, sizeof(_lastPingRsp));
  memset(_successWindow, 0, sizeof(_successWindow));
}

bool NRFManager::begin() {
  // SPI init (ESP32: custom SCK/MISO/MOSI, CS handled by RF24 library via CSN pin)
  SPI.begin(PIN_NRF_SCK, PIN_NRF_MISO, PIN_NRF_MOSI, -1);

  if (!_radio.begin()) {
    DBG_PRINTLN("[NRF] radio.begin() failed");
    return false;
  }

  _radio.setChannel(NRF_CHANNEL);
  _radio.setPALevel(NRF_PA_LEVEL);
  _radio.setDataRate(NRF_DATA_RATE);
  _radio.setCRCLength(NRF_CRC_LENGTH);
  _radio.setRetries(NRF_RETRY_DELAY, NRF_RETRY_COUNT);
  _radio.setAutoAck(true);
  _radio.enableDynamicPayloads();
  _radio.setPayloadSize(NRF_PAYLOAD_SIZE_CFG);
  _radio.powerUp();

  // Open reading pipe 0 with our address for replies
  const uint8_t addrP0[NRF_PIPE_ADDR_LEN] = NRF_PIPE_ADDR_P0;
  _radio.openReadingPipe(NRF_READ_PIPE_NUM, addrP0);
  // Open writing pipe with Arduino's address
  const uint8_t addrP1[NRF_PIPE_ADDR_LEN] = NRF_PIPE_ADDR_P1;
  _radio.openWritingPipe(addrP1);

  _radio.startListening();

  DBG_PRINTF("[NRF] OK channel=%u payload=%u\n", NRF_CHANNEL, NRF_PAYLOAD_SIZE_CFG);
  return true;
}

void NRFManager::update() {
  updateLinkState();

  while (_radio.available()) {
    NRFPacket pkt;
    memset(&pkt, 0, sizeof(pkt));
    _radio.read(&pkt, sizeof(pkt));

    if (verifyPacket(pkt)) {
      _rxCount++;
      _lastRxMs = millis();
      _linkUp = true;
      // Approximate quality boost
      _successWindow[_successIdx++ % 20] = 1;
      handlePacket(pkt);
    } else {
      DBG_PRINTLN("[NRF] Bad packet CRC");
    }
  }

  // Compute quality from success window
  uint16_t sum = 0;
  for (uint8_t i = 0; i < 20; i++) sum += _successWindow[i];
  _quality = static_cast<uint8_t>((sum * 100u) / 20u);

  // Approximate RSSI from quality (-30 .. -100 dBm)
  _rssi = static_cast<int8_t>(-100 + (_quality * 70 / 100));
}

void NRFManager::updateLinkState() {
  uint32_t now = millis();
  if (_linkUp && (now - _lastRxMs > NRF_TIMEOUT_MS)) {
    _linkUp = false;
    DBG_PRINTLN("[NRF] Link down (timeout)");
  }
}

void NRFManager::handlePacket(const NRFPacket& pkt) {
  switch (pkt.msgType) {
    case MSG_PING_RSP: {
      if (pkt.payloadLen >= sizeof(PingPayload)) {
        memcpy(&_lastPingRsp, pkt.payload, sizeof(PingPayload));
        _pingPending = false;
      }
      break;
    }
    case MSG_STATUS_RSP: {
      if (pkt.payloadLen >= sizeof(StatusRspPayload)) {
        memcpy(&_lastStatus, pkt.payload, sizeof(StatusRspPayload));
        _hasNewStatus = true;
      }
      break;
    }
    case MSG_ALARM: {
      if (pkt.payloadLen >= sizeof(AlarmPayload)) {
        memcpy(&_lastAlarm, pkt.payload, sizeof(AlarmPayload));
        _hasNewAlarm = true;
      }
      break;
    }
    case MSG_ACK: {
      // Just count as success
      break;
    }
    default:
      DBG_PRINTF("[NRF] Unknown msg type: 0x%02X\n", pkt.msgType);
      break;
  }
}

bool NRFManager::sendPacket(uint8_t msgType, const uint8_t* payload, uint8_t payloadLen) {
  NRFPacket pkt;
  if (!buildPacket(pkt, msgType, _seqCounter++, payload, payloadLen)) {
    return false;
  }

  _radio.stopListening();
  _radio.flush_tx();

  bool ok = false;
  for (uint8_t attempt = 0; attempt < NRF_MAX_RETRIES; attempt++) {
    _txAttempts++;
    if (_radio.write(&pkt, sizeof(pkt))) {
      ok = true;
      break;
    }
    delay(2);
  }

  _radio.startListening();

  if (!ok) {
    _txFailures++;
    _successWindow[_successIdx++ % 20] = 0;
    DBG_PRINTF("[NRF] TX fail type=0x%02X\n", msgType);
  }

  _lastTxMs = millis();
  return ok;
}

bool NRFManager::sendPumpCmd(uint8_t cmd, uint8_t reason) {
  PumpCmdPayload p;
  memset(&p, 0, sizeof(p));
  p.cmd = cmd;
  p.reason = reason;
  p.safetyToken = 0x55AA;
  return sendPacket(MSG_PUMP_CMD, reinterpret_cast<const uint8_t*>(&p), sizeof(p));
}

bool NRFManager::sendSensorData(const SensorDataPayload& data) {
  return sendPacket(MSG_SENSOR_DATA, reinterpret_cast<const uint8_t*>(&data), sizeof(data));
}

bool NRFManager::sendConfigUpdate(const ConfigUpdatePayload& cfg) {
  return sendPacket(MSG_CONFIG_UPDATE, reinterpret_cast<const uint8_t*>(&cfg), sizeof(cfg));
}

bool NRFManager::sendPing() {
  if (_pingPending) return false;
  PingPayload p;
  memset(&p, 0, sizeof(p));
  p.senderUptimeMs = millis();
  p.senderRandom = static_cast<uint16_t>(random(0, 0xFFFF));
  _pingSentMs = millis();
  _pingPending = true;
  return sendPacket(MSG_PING_REQ, reinterpret_cast<const uint8_t*>(&p), sizeof(p));
}

bool NRFManager::getStatus(StatusRspPayload& out) {
  if (_hasNewStatus) {
    out = _lastStatus;
    _hasNewStatus = false;
    return true;
  }
  return false;
}

bool NRFManager::getAlarm(AlarmPayload& out) {
  if (_hasNewAlarm) {
    out = _lastAlarm;
    _hasNewAlarm = false;
    return true;
  }
  return false;
}

void NRFManager::setChannel(uint8_t ch) {
  if (ch > 125) return;
  _radio.stopListening();
  _radio.setChannel(ch);
  _radio.startListening();
  DBG_PRINTF("[NRF] Channel set to %u\n", ch);
}

void NRFManager::setPipeAddresses(const uint8_t* p0, const uint8_t* p1) {
  if (!p0 || !p1) return;
  _radio.stopListening();
  _radio.openReadingPipe(NRF_READ_PIPE_NUM, p0);
  _radio.openWritingPipe(p1);
  _radio.startListening();
}
