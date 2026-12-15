#ifndef UNO_SENDER_CONFIG_H
#define UNO_SENDER_CONFIG_H

#include <Arduino.h>
#include <RF24.h>

#define FW_VERSION_STRING "3.0.2"

// Tank sensors on Arduino Uno
#define PIN_US_TRIG       A0
#define PIN_US_ECHO       A5
#define PIN_FLOAT_LOW     A2
#define PIN_FLOAT_HIGH    A3
#define FLOAT_ACTIVE_LOW  true

#define US_TIMEOUT_US     25000u
#define US_MIN_DIST_MM    20u
#define US_MAX_DIST_MM    4000u

// UART link to ESP32-C3 (GPIO4=RX, GPIO5=TX)
#define PIN_ESP_RX        2   // Connect to ESP32 GPIO5 (TX)
#define PIN_ESP_TX        3   // Connect via 1k/2k divider to ESP32 GPIO4 (RX)
#define ESP_UART_BAUD     9600u

// NRF24L01+ SPI pins on Arduino Uno (11=MOSI, 12=MISO, 13=SCK)
#define PIN_NRF_CE        7
#define PIN_NRF_CSN       6

#define NRF_CHANNEL       108u
#define NRF_PA_LEVEL      RF24_PA_MAX
#define NRF_DATA_RATE     RF24_250KBPS
#define NRF_CRC_LENGTH    RF24_CRC_16
#define NRF_PIPE_ADDR_LEN 5u
#define NRF_PIPE_ADDR_P0  {0xCC,0xCC,0xCC,0xCC,0xCC}
#define NRF_PIPE_ADDR_P1  {0xDD,0xDD,0xDD,0xDD,0xDD}
#define NRF_TIMEOUT_MS    3000u

#define PIN_STATUS_LED    4

#endif
