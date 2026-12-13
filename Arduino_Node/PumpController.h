/**
 * @file PumpController.h
 * @brief Pump relay controller with safety
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef PUMP_CONTROLLER_H
#define PUMP_CONTROLLER_H

#include <Arduino.h>
#include "Config.h"
#include "Protocol.h"

/**
 * @brief Controls the pump relay with all safety interlocks
 *
 * State machine:
 *  OFF -> STARTING -> RUNNING -> STOPPING -> OFF
 *  (if no flow during STARTING -> DRY_RUN_ALARM -> OFF -> WAITING_RETRY -> ...)
 */
class PumpController {
public:
  enum class State : uint8_t {
    OFF             = 0,
    STARTING        = 1,  // pump just turned on, waiting for flow
    RUNNING         = 2,  // pump on, flow detected
    DRY_RUN_FAULT   = 3,  // pump stopped due to dry run
    WAITING_RETRY   = 4,  // waiting for retry interval
    FAULT           = 5   // any other fault (manual reset required)
  };

  PumpController();

  void begin();

  /// Request pump ON. Returns true if accepted.
  bool requestOn(uint8_t reason);

  /// Request pump OFF (graceful)
  void requestOff(uint8_t reason);

  /// Force OFF immediately (emergency)
  void emergencyOff(uint8_t reason);

  /// Main update (call from loop)
  void update(bool flowDetected, uint16_t flowRateMlMin);

  /// Current state
  State getState() const { return _state; }
  bool isPumpOn() const { return _relayState; }
  bool isFlowDetected() const { return _lastFlowDetected; }

  /// Total pump-on time in minutes
  uint8_t getPumpOnMinutes() const;

  /// Reason for last state change
  uint8_t getLastReason() const { return _lastReason; }

  /// Set safety timeout (seconds to wait for flow)
  void setFlowCheckSec(uint16_t sec) { _flowCheckSec = sec; }

  /// Set retry interval (minutes)
  void setRetryMin(uint16_t min) { _retryMin = min; }

  /// Set relay polarity
  void setActiveHigh(bool v) { _activeHigh = v; }

  /// Check if currently in retry wait
  bool isWaitingRetry() const { return _state == State::WAITING_RETRY; }

  /// Time until next retry in seconds (0 if not waiting)
  uint16_t secondsToRetry() const;

private:
  /// Actually drive the relay pin
  void driveRelay(bool on);

  /// Change state and record reason
  void changeState(State newState, uint8_t reason);

  State     _state;
  bool      _relayState;
  bool      _lastFlowDetected;
  uint8_t   _lastReason;

  uint32_t  _stateEnterMs;       // when we entered current state
  uint32_t  _pumpStartMs;        // when pump was turned on (0 if off)
  uint32_t  _lastFlowMs;         // last time we saw flow
  uint32_t  _totalPumpOnMs;      // accumulator

  uint16_t  _flowCheckSec;
  uint16_t  _retryMin;
  bool      _activeHigh;
};

#endif /* PUMP_CONTROLLER_H */
