/**
 * @file NRFManager.h
 * @brief NRF24L01+ manager for Arduino Pro Mini
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef ARDUINO_NRF_MANAGER_H
#define ARDUINO_NRF_MANAGER_H

#include <Arduino.h>
#include <SPI.h>
#include <RF24.h>
#include <EEPROM.h>
#include "Config.h"
#include "Protocol.h"

/**
 * @brief NRF24L01 manager for Arduino receiver node
 */
class NRFManager {
public:
  NRFManager();

  bool begin();
  void update();

  /// True if we got a packet from ESP32 in last NRF_TIMEOUT_MS
  bool isLinkUp() const { return _linkUp; }

  /// Get quality 0-100
  uint8_t getQuality() const { return _quality; }

  /// Get last RX time
  uint32_t getLastRxMs() const { return _lastRxMs; }

  /// Send status response to ESP32
  bool sendStatus(const StatusRspPayload& status);

  /// Send alarm to ESP32
  bool sendAlarm(uint16_t flags, uint8_t code);

  /// Send ping response
  bool sendPingRsp(uint32_t senderUptime, uint16_t senderRand);

  /// Get next received message (returns false if none)
  bool getNextPumpCmd(PumpCmdPayload& out);
  bool getNextSensorData(SensorDataPayload& out);
  bool getNextConfigUpdate(ConfigUpdatePayload& out);
  bool getNextPing(PingPayload& out);

  /// Total packets received
  uint32_t getRxCount() const { return _rxCount; }

  /// Total packets sent
  uint32_t getTxCount() const { return _txCount; }

  /// Stage new radio params (saved to EEPROM immediately, applied on NRF disconnect)
  void stageRadioConfig(uint8_t ch, uint8_t pa, uint8_t dr);
  void applyRadioConfig(uint8_t ch, uint8_t pa, uint8_t dr);
  void setTimeoutMs(uint16_t ms) { _timeoutMs = (ms >= 3000u && ms <= 15000u) ? ms : NRF_TIMEOUT_MS; }
  bool hasPendingRadio() const { return _hasPendingRadio; }

private:
  bool sendPacket(uint8_t msgType, const uint8_t* payload, uint8_t payloadLen);
  void handlePacket(const NRFPacket& pkt);

  RF24    _radio;
  uint8_t _seqCounter;

  bool     _linkUp;
  uint8_t  _quality;
  uint32_t _lastRxMs;
  uint16_t _timeoutMs;

  uint8_t  _activeCh;
  uint8_t  _activePa;
  uint8_t  _activeDr;
  uint8_t  _pendingCh;
  uint8_t  _pendingPa;
  uint8_t  _pendingDr;
  bool     _hasPendingRadio;

  // Pending incoming messages (FIFO of size 4)
  static const uint8_t QUEUE_SIZE = 4;
  PumpCmdPayload     _pumpCmdQueue[QUEUE_SIZE];
  uint8_t            _pumpCmdHead;
  uint8_t            _pumpCmdTail;

  SensorDataPayload  _sensorQueue[QUEUE_SIZE];
  uint8_t            _sensorHead;
  uint8_t            _sensorTail;

  ConfigUpdatePayload _cfgQueue[QUEUE_SIZE];
  uint8_t            _cfgHead;
  uint8_t            _cfgTail;

  PingPayload        _pingQueue[QUEUE_SIZE];
  uint8_t            _pingHead;
  uint8_t            _pingTail;

  uint32_t _txCount;
  uint32_t _rxCount;

  uint8_t  _successWindow[20];
  uint8_t  _successIdx;
};

#endif /* ARDUINO_NRF_MANAGER_H */
