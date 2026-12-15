/**
 * @file PumpController.cpp
 * @brief Implementation of PumpController
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "PumpController.h"

PumpController::PumpController()
  : _state(State::OFF)
  , _relayState(false)
  , _lastFlowDetected(false)
  , _lastReason(REASON_USER)
  , _stateEnterMs(0)
  , _pumpStartMs(0)
  , _lastFlowMs(0)
  , _totalPumpOnMs(0)
  , _flowCheckSec(FLOW_CHECK_TIMEOUT_SEC)
  , _retryMin(PUMP_RETRY_MINUTES)
  , _activeHigh(PUMP_ACTIVE_HIGH)
{
}

void PumpController::begin() {
  _state = State::OFF;
  pinMode(PIN_PUMP_RELAY, OUTPUT);
  driveRelay(false);
  _stateEnterMs = millis();
  DBG_PRINTLN("[Pump] Initialized (OFF)");
}

void PumpController::driveRelay(bool on) {
  bool level = _activeHigh ? on : !on;
  digitalWrite(PIN_PUMP_RELAY, level ? HIGH : LOW);
  _relayState = on;
}

void PumpController::changeState(State newState, uint8_t reason) {
  if (newState == _state) return;
  DBG_PRINTF("[Pump] %u->%u reason=%u\n",
             static_cast<uint8_t>(_state),
             static_cast<uint8_t>(newState), reason);
  _state = newState;
  _lastReason = reason;
  _stateEnterMs = millis();
}

bool PumpController::requestOn(uint8_t reason) {
  // Only allow ON from OFF or WAITING_RETRY
  if (_state == State::OFF || _state == State::WAITING_RETRY) {
    driveRelay(true);
    _pumpStartMs = millis();
    _lastFlowMs = millis();
    changeState(State::STARTING, reason);
    return true;
  }
  // Already running, ignore
  return false;
}

void PumpController::requestOff(uint8_t reason) {
  if (_relayState) {
    if (_pumpStartMs > 0) {
      _totalPumpOnMs += (millis() - _pumpStartMs);
      _pumpStartMs = 0;
    }
    driveRelay(false);
  }
  changeState(State::OFF, reason);
}

void PumpController::emergencyOff(uint8_t reason) {
  if (_relayState) {
    if (_pumpStartMs > 0) {
      _totalPumpOnMs += (millis() - _pumpStartMs);
      _pumpStartMs = 0;
    }
    driveRelay(false);
  }
  changeState(State::FAULT, reason);
}

void PumpController::update(bool flowDetected, uint16_t flowRateMlMin) {
  _lastFlowDetected = flowDetected;
  uint32_t now = millis();

  // Track flow timing
  if (flowDetected) {
    _lastFlowMs = now;
  }

  switch (_state) {
    case State::OFF:
      // Nothing to do
      break;

    case State::STARTING: {
      // Pump just turned on. Wait up to _flowCheckSec seconds for flow.
      uint32_t elapsed = (now - _stateEnterMs) / 1000u;
      if (_flowCheckSec == 0 || flowDetected) {
        // Flow detected -> transition to RUNNING
        changeState(State::RUNNING, REASON_USER);
      } else if (elapsed >= _flowCheckSec) {
        // Timeout: dry run!
        DBG_PRINTLN("[Pump] DRY RUN detected!");
        if (_pumpStartMs > 0) {
          _totalPumpOnMs += (millis() - _pumpStartMs);
          _pumpStartMs = 0;
        }
        driveRelay(false);
        changeState(State::DRY_RUN_FAULT, REASON_DRY_RUN);
      }
      break;
    }

    case State::RUNNING: {
      // Pump running with flow. If flow stops for too long, declare dry run.
      uint32_t flowSilentMs = now - _lastFlowMs;
      if (_flowCheckSec > 0 && !flowDetected && flowSilentMs > ((uint32_t)_flowCheckSec * 1000UL)) {
        // Lost flow while running -> dry run
        if (_pumpStartMs > 0) {
          _totalPumpOnMs += (millis() - _pumpStartMs);
          _pumpStartMs = 0;
        }
        driveRelay(false);
        changeState(State::DRY_RUN_FAULT, REASON_FLOW_TIMEOUT);
      }
      break;
    }

    case State::DRY_RUN_FAULT: {
      // Wait for retry interval, then try again briefly
      uint32_t elapsedMin = (now - _stateEnterMs) / 60000u;
      if (elapsedMin >= _retryMin) {
        // Attempt retry: turn on briefly to check flow
        driveRelay(true);
        _pumpStartMs = millis();
        _lastFlowMs = millis();
        changeState(State::STARTING, REASON_AUTO_RETRY);
      }
      break;
    }

    case State::WAITING_RETRY: {
      // Alternative retry state (unused for now, kept for future)
      uint32_t elapsedMin = (now - _stateEnterMs) / 60000u;
      if (elapsedMin >= _retryMin) {
        changeState(State::OFF, REASON_USER);
      }
      break;
    }

    case State::FAULT: {
      // Stuck until manual reset (force_off command or restart)
      break;
    }
  }
}

uint8_t PumpController::getPumpOnMinutes() const {
  uint32_t total = _totalPumpOnMs;
  if (_pumpStartMs > 0 && (_state == State::RUNNING || _state == State::STARTING)) {
    total += (millis() - _pumpStartMs);
  }
  return static_cast<uint8_t>(total / 60000UL);
}

uint16_t PumpController::secondsToRetry() const {
  if (_state != State::DRY_RUN_FAULT && _state != State::WAITING_RETRY) {
    return 0;
  }
  uint32_t elapsedSec = (millis() - _stateEnterMs) / 1000u;
  uint32_t totalSec = (uint32_t)_retryMin * 60u;
  if (elapsedSec >= totalSec) return 0;
  return static_cast<uint16_t>(totalSec - elapsedSec);
}
