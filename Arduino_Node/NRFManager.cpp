/**
 * @file NRFManager.cpp
 * @brief Implementation of NRFManager for Arduino
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "NRFManager.h"

NRFManager::NRFManager()
  : _radio(PIN_NRF_CE, PIN_NRF_CSN)
  , _seqCounter(0)
  , _linkUp(false)
  , _quality(0)
  , _lastRxMs(0)
  , _timeoutMs(NRF_TIMEOUT_MS)
  , _activeCh(NRF_CHANNEL)
  , _activePa(3)
  , _activeDr(0)
  , _pendingCh(NRF_CHANNEL)
  , _pendingPa(3)
  , _pendingDr(0)
  , _hasPendingRadio(false)
  , _pumpCmdHead(0), _pumpCmdTail(0)
  , _sensorHead(0), _sensorTail(0)
  , _cfgHead(0), _cfgTail(0)
  , _pingHead(0), _pingTail(0)
  , _txCount(0), _rxCount(0)
  , _successIdx(0)
{
  memset(_successWindow, 0, sizeof(_successWindow));
}

void NRFManager::applyRadioConfig(uint8_t ch, uint8_t pa, uint8_t dr) {
  if (ch > 125) ch = NRF_CHANNEL;
  if (pa > 3) pa = 3;
  if (dr > 2) dr = 0;
  _activeCh = ch;
  _activePa = pa;
  _activeDr = dr;
  _radio.stopListening();
  _radio.setChannel(ch);
  const rf24_pa_dbm_e paMap[4] = { RF24_PA_MIN, RF24_PA_LOW, RF24_PA_HIGH, RF24_PA_MAX };
  _radio.setPALevel(paMap[pa]);
  const rf24_datarate_e drMap[3] = { RF24_250KBPS, RF24_1MBPS, RF24_2MBPS };
  _radio.setDataRate(drMap[dr]);
  _radio.flush_rx();
  _radio.flush_tx();
  _radio.startListening();
}

void NRFManager::stageRadioConfig(uint8_t ch, uint8_t pa, uint8_t dr) {
  if (ch > 125 || pa > 3 || dr > 2) return;
  EEPROM.update(0, 0xA7);
  EEPROM.update(1, ch);
  EEPROM.update(2, pa);
  EEPROM.update(3, dr);
  if (ch != _activeCh || pa != _activePa || dr != _activeDr) {
    _pendingCh = ch;
    _pendingPa = pa;
    _pendingDr = dr;
    _hasPendingRadio = true;
  }
}

bool NRFManager::begin() {
  if (EEPROM.read(0) == 0xA7) {
    uint8_t ch = EEPROM.read(1);
    uint8_t pa = EEPROM.read(2);
    uint8_t dr = EEPROM.read(3);
    if (ch <= 125 && pa <= 3 && dr <= 2) {
      _activeCh = ch;
      _activePa = pa;
      _activeDr = dr;
    }
  }
  _radio.begin();
  applyRadioConfig(_activeCh, _activePa, _activeDr);
  _radio.setCRCLength(NRF_CRC_LENGTH);
  _radio.setRetries(NRF_RETRY_DELAY, NRF_RETRY_COUNT);
  _radio.setAutoAck(true);
  // Fixed 32-byte payload (matches Sender_Arduino_Uno)
  _radio.setPayloadSize(NRF_PAYLOAD_SIZE_CFG);
  _radio.powerUp();

  // Arduino reads on P1 (which ESP32 writes to)
  // Arduino writes to P0 (which ESP32 reads from)
  const uint8_t addrP1[NRF_PIPE_ADDR_LEN] = NRF_PIPE_ADDR_P1;
  _radio.openReadingPipe(NRF_READ_PIPE_NUM, addrP1);
  const uint8_t addrP0[NRF_PIPE_ADDR_LEN] = NRF_PIPE_ADDR_P0;
  _radio.openWritingPipe(addrP0);

  _radio.startListening();
  return _radio.isChipConnected();
}

void NRFManager::update() {
  // Link timeout check
  if (_linkUp && (millis() - _lastRxMs > _timeoutMs)) {
    _linkUp = false;
  }
  if (!_linkUp && _hasPendingRadio) {
    _hasPendingRadio = false;
    applyRadioConfig(_pendingCh, _pendingPa, _pendingDr);
  }

  while (_radio.available()) {
    NRFPacket pkt;
    memset(&pkt, 0, sizeof(pkt));
    _radio.read(&pkt, sizeof(pkt));

    if (verifyPacket(pkt)) {
      _rxCount++;
      _lastRxMs = millis();
      _linkUp = true;
      _successWindow[_successIdx++ % 20] = 1;
      handlePacket(pkt);
    }
  }

  uint16_t sum = 0;
  for (uint8_t i = 0; i < 20; i++) sum += _successWindow[i];
  _quality = static_cast<uint8_t>((sum * 100u) / 20u);
}

void NRFManager::handlePacket(const NRFPacket& pkt) {
  switch (pkt.msgType) {
    case MSG_PUMP_CMD: {
      if (pkt.payloadLen >= sizeof(PumpCmdPayload)) {
        uint8_t next = (_pumpCmdHead + 1) % QUEUE_SIZE;
        if (next != _pumpCmdTail) {
          memcpy(&_pumpCmdQueue[_pumpCmdHead], pkt.payload, sizeof(PumpCmdPayload));
          _pumpCmdHead = next;
        }
      }
      break;
    }
    case MSG_SENSOR_DATA: {
      if (pkt.payloadLen >= sizeof(SensorDataPayload)) {
        // Only keep latest; overwrite
        memcpy(&_sensorQueue[0], pkt.payload, sizeof(SensorDataPayload));
        _sensorHead = 1; _sensorTail = 0;  // always one available
      }
      break;
    }
    case MSG_CONFIG_UPDATE: {
      if (pkt.payloadLen >= sizeof(ConfigUpdatePayload)) {
        memcpy(&_cfgQueue[0], pkt.payload, sizeof(ConfigUpdatePayload));
        _cfgHead = 1; _cfgTail = 0;
      }
      break;
    }
    case MSG_PING_REQ: {
      if (pkt.payloadLen >= sizeof(PingPayload)) {
        PingPayload p;
        memcpy(&p, pkt.payload, sizeof(PingPayload));
        memcpy(&_pingQueue[0], &p, sizeof(PingPayload));
        _pingHead = 1; _pingTail = 0;
        // Respond immediately
        sendPingRsp(p.senderUptimeMs, p.senderRandom);
      }
      break;
    }
    default:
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
  for (uint8_t i = 0; i < NRF_MAX_RETRIES; i++) {
    if (_radio.write(&pkt, sizeof(pkt))) {
      ok = true;
      break;
    }
    delay(2);
  }
  _radio.startListening();

  if (ok) {
    _txCount++;
    _successWindow[_successIdx++ % 20] = 1;
  } else {
    _successWindow[_successIdx++ % 20] = 0;
  }
  return ok;
}

bool NRFManager::sendStatus(const StatusRspPayload& status) {
  return sendPacket(MSG_STATUS_RSP, reinterpret_cast<const uint8_t*>(&status), sizeof(status));
}

bool NRFManager::sendAlarm(uint16_t flags, uint8_t code) {
  AlarmPayload p;
  memset(&p, 0, sizeof(p));
  p.alarmFlags = flags;
  p.alarmCode = code;
  return sendPacket(MSG_ALARM, reinterpret_cast<uint8_t*>(&p), sizeof(p));
}

bool NRFManager::sendPingRsp(uint32_t senderUptime, uint16_t senderRand) {
  PingPayload p;
  memset(&p, 0, sizeof(p));
  p.senderUptimeMs = millis();  // our uptime
  p.senderRandom = senderRand;
  return sendPacket(MSG_PING_RSP, reinterpret_cast<uint8_t*>(&p), sizeof(p));
}

bool NRFManager::getNextPumpCmd(PumpCmdPayload& out) {
  if (_pumpCmdHead == _pumpCmdTail) return false;
  out = _pumpCmdQueue[_pumpCmdTail];
  _pumpCmdTail = (_pumpCmdTail + 1) % QUEUE_SIZE;
  return true;
}

bool NRFManager::getNextSensorData(SensorDataPayload& out) {
  if (_sensorHead == _sensorTail) return false;
  out = _sensorQueue[0];
  _sensorHead = 0;
  return true;
}

bool NRFManager::getNextConfigUpdate(ConfigUpdatePayload& out) {
  if (_cfgHead == _cfgTail) return false;
  out = _cfgQueue[0];
  _cfgHead = 0;
  return true;
}

bool NRFManager::getNextPing(PingPayload& out) {
  if (_pingHead == _pingTail) return false;
  out = _pingQueue[0];
  _pingHead = 0;
  return true;
}
