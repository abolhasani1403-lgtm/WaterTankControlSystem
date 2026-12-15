/**
 * @file FlowMeter.h
 * @brief YF-S201 flow meter driver using interrupt
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef FLOW_METER_H
#define FLOW_METER_H

#include <Arduino.h>
#include "Config.h"

/**
 * @brief ISR-based flow pulse counter for YF-S201
 */
class FlowMeter {
public:
  FlowMeter();

  /// Initialize pin and attach interrupt
  void begin();

  /// Must be called from ISR — DO NOT call directly
  void isr();

  /// Get total pulses accumulated (and reset accumulator)
  uint32_t getAndResetPulses();

  /// Get current flow rate in mL/min (computed from last interval)
  uint16_t getFlowRateMlMin() const { return _flowRateMlMin; }

  /// True if pulses meet threshold (0 = dry-run pulse cutoff disabled)
  bool isFlowing() const { return (_minPulses == 0) ? true : (_lastIntervalPulses >= _minPulses); }

  /// Set minimum pulses/sec to consider flowing (0 = never stop on dry)
  void setMinPulses(uint16_t minP) { _minPulses = minP; }
  uint16_t getMinPulses() const { return _minPulses; }

  /// Update flow rate (call once per second)
  void update();

  /// Set calibration factor (pulses per liter) - from app config
  void setPulsePerLiter(uint16_t ppl) { _pulsePerLiter = ppl; }

  /// Total pulses since boot
  uint32_t getTotalPulses() const { return _totalPulses; }

  /// Total mL passed since boot
  uint32_t getTotalMl() const { return _totalMl; }

private:
  volatile uint32_t _pulseCounter;  // accumulator, reset on read
  volatile uint32_t _totalPulses;   // since boot
  uint32_t _lastIntervalPulses;     // pulses in last 1s window
  uint16_t _flowRateMlMin;          // current rate
  uint32_t _totalMl;                // total volume since boot
  uint16_t _pulsePerLiter;          // calibration factor (default FLOW_PULSE_PER_LITER)
  uint16_t _minPulses;              // min pulses/sec for dry-run detection (0 = off)
  uint32_t _lastUpdateMs;
};

// Global ISR shim — required because attachInterrupt needs a free function
extern FlowMeter g_flowMeter;
inline void flowMeterIsr() { g_flowMeter.isr(); }

#endif /* FLOW_METER_H */
