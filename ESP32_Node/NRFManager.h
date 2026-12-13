/**
 * @file NRFManager.h
 * @brief NRF24L01+ manager for ESP32-C3 Mini
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef NRF_MANAGER_H
#define NRF_MANAGER_H

#include <Arduino.h>
#include <SPI.h>
#include <RF24.h>
#include "Config.h"
#include "Protocol.h"

/**
 * @brief Wraps RF24 library with packet framing, CRC, ACK, retries
 */
class NRFManager {
public:
  NRFManager();

  /// Initialize radio. Returns false on hardware error.
  bool begin();

  /// Process incoming packets (non-blocking)
  void update();

  /// Send a pump command to Arduino
  bool sendPumpCmd(uint8_t cmd, uint8_t reason);

  /// Send sensor data to Arduino
  bool sendSensorData(const SensorDataPayload& data);

  /// Send config update to Arduino
  bool sendConfigUpdate(const ConfigUpdatePayload& cfg);

  /// Send a ping
  bool sendPing();

  /// Get latest status payload received from Arduino
  bool getStatus(StatusRspPayload& out);

  /// Get latest alarm payload received from Arduino
  bool getAlarm(AlarmPayload& out);

  /// True if we got a packet from Arduino in last NRF_TIMEOUT_MS
  bool isLinkUp() const { return _linkUp; }

  /// Quality 0-100 (based on packet success rate and ping rssi)
  uint8_t getQuality() const { return _quality; }

  /// Last received packet's signal strength (RF24 doesn't expose RSSI directly,
  /// we approximate using ack payload success rate)
  int8_t getRssi() const { return _rssi; }

  /// Last time we received a packet
  uint32_t getLastRxMs() const { return _lastRxMs; }

  /// Total TX attempts
  uint32_t getTxAttempts() const { return _txAttempts; }

  /// Total TX failures
  uint32_t getTxFailures() const { return _txFailures; }

  /// Total RX packets received
  uint32_t getRxCount() const { return _rxCount; }

  /// Set channel (from app)
  void setChannel(uint8_t ch);

  /// Set pipe addresses (from app)
  void setPipeAddresses(const uint8_t* p0, const uint8_t* p1);

private:
  /// Send a raw packet
  bool sendPacket(uint8_t msgType, const uint8_t* payload, uint8_t payloadLen);

  /// Handle a verified incoming packet
  void handlePacket(const NRFPacket& pkt);

  /// Update link-up state
  void updateLinkState();

  RF24    _radio;
  uint8_t _seqCounter;

  bool     _linkUp;
  uint8_t  _quality;
  int8_t   _rssi;
  uint32_t _lastRxMs;
  uint32_t _lastTxMs;

  // Cached last received payloads
  bool              _hasNewStatus;
  StatusRspPayload  _lastStatus;
  bool              _hasNewAlarm;
  AlarmPayload      _lastAlarm;
  PingPayload       _lastPingRsp;
  uint32_t          _pingSentMs;
  bool              _pingPending;

  // Statistics
  uint32_t _txAttempts;
  uint32_t _txFailures;
  uint32_t _rxCount;

  // Rolling success rate
  uint8_t  _successWindow[20];
  uint8_t  _successIdx;
};

#endif /* NRF_MANAGER_H */
