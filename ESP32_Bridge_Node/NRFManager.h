#ifndef NRF_MANAGER_H
#define NRF_MANAGER_H

#include <Arduino.h>
#include "Config.h"
#include "Protocol.h"

class NRFManager {
public:
  NRFManager();

  bool begin();
  void update();

  bool sendPumpCmd(uint8_t cmd, uint8_t reason);
  bool sendSensorData(const SensorDataPayload& data);
  bool sendConfigUpdate(const ConfigUpdatePayload& cfg);
  bool sendPing();

  bool getStatus(StatusRspPayload& out);
  bool getAlarm(AlarmPayload& out);

  bool isLinkUp() const { return _linkUp; }
  uint8_t getQuality() const { return _quality; }
  int8_t getRssi() const { return _rssi; }
  uint32_t getLastRxMs() const { return (_lastRxMs == 0) ? 0 : (millis() - _lastRxMs); }
  uint8_t  getActiveChannel() const { return _activeChannel; }
  uint8_t  getActivePaLevel() const { return _activePaLevel; }
  uint8_t  getActiveDataRate() const { return _activeDataRate; }
  bool     isRadioPending() const { return _radioPending; }
  uint32_t getTxAttempts() const { return _txAttempts; }
  uint32_t getTxFailures() const { return _txFailures; }
  uint32_t getRxCount() const { return _rxCount; }

  void setChannel(uint8_t ch) { (void)ch; }
  void setPipeAddresses(const uint8_t* p0, const uint8_t* p1) { (void)p0; (void)p1; }

  // Remote sensor readings received from Sender Arduino Uno over Serial1
  bool hasRemoteSensors() const { return _hasRemoteSensors; }
  bool consumeNewRemoteSensors() { bool r = _hasNewSensorFrame; _hasNewSensorFrame = false; return r; }
  bool isUartLinkUp() const { return _uartLinkUp; }
  uint16_t getRemoteUsMm() const { return _remoteUsMm; }
  bool getRemoteUsValid() const { return _remoteUsValid; }
  bool getRemoteFloatLow() const { return _remoteFloatLow; }
  bool getRemoteFloatHigh() const { return _remoteFloatHigh; }

private:
  void parseLine(const String& line);

  bool     _linkUp;
  uint8_t  _quality;
  int8_t   _rssi;
  uint32_t _lastRxMs;
  uint32_t _txAttempts;
  uint32_t _txFailures;
  uint32_t _rxCount;
  uint8_t  _activeChannel;
  uint8_t  _activePaLevel;
  uint8_t  _activeDataRate;
  bool     _radioPending;

  bool             _hasNewStatus;
  StatusRspPayload _lastStatus;
  bool             _hasNewAlarm;
  AlarmPayload     _lastAlarm;

  bool     _hasRemoteSensors;
  bool     _hasNewSensorFrame;
  bool     _uartLinkUp;
  uint32_t _lastUartRxMs;
  uint16_t _remoteUsMm;
  bool     _remoteUsValid;
  bool     _remoteFloatLow;
  bool     _remoteFloatHigh;

  String   _rxBuf;
};

#endif
