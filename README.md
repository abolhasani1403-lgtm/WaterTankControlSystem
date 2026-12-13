# سیستم صنعتی کنترل مخزن آب - Water Tank Control System

مستندات کامل پروژه صنعتی کنترل مخزن آب با ESP32-C3 Mini، Arduino Pro Mini، NRF24L01، BLE و اپلیکیشن اندروید.

**توسعه‌دهنده: احسان ابوالحسنی (Ehsan Abolhasani)**  
**نسخه: 1.0.0**  
**تاریخ: 2026-07-07**

---

## ساختار پوشه‌ها

```
WaterTankControlSystem/
├── ESP32_Node/                  # سورس کامل ESP32-C3 Mini (نود فرستنده)
│   ├── ESP32_Node.ino           # نقطه ورود اصلی
│   ├── Config.h                 # پارامترهای سیستم
│   ├── Protocol.h               # پروتکل ارتباطی (مشترک با Arduino)
│   ├── SensorManager.h/.cpp     # مدیریت سنسورهای سطح
│   ├── NRFManager.h/.cpp        # مدیریت NRF24L01
│   ├── BLEManager.h/.cpp        # مدیریت BLE GATT
│   ├── SafetyManager.h/.cpp     # ماشین ایمنی
│   └── SystemManager.h/.cpp     # هماهنگ‌کننده مرکزی
│
├── Arduino_Node/                # سورس کامل Arduino Pro Mini (نود گیرنده)
│   ├── Arduino_Node.ino         # نقطه ورود اصلی
│   ├── Config.h                 # پارامترهای برد
│   ├── Protocol.h               # پروتکل ارتباطی (مشترک)
│   ├── FlowMeter.h/.cpp         # درایور فلومتر YF-S201
│   ├── PumpController.h/.cpp    # ماشین حالت پمپ
│   └── NRFManager.h/.cpp        # مدیریت NRF24L01
│
├── AndroidApp/                  # اپلیکیشن اندروید کامل
│   ├── WaterTankControl-debug.apk    # APK قابل نصب (Amadeh با Debug Keystore)
│   ├── WaterTankControl-release-unsigned.apk
│   ├── build.gradle             # پروژه Gradle
│   ├── settings.gradle
│   ├── gradle.properties
│   ├── gradle/wrapper/
│   └── app/                     # ماژول اپلیکیشن
│       ├── build.gradle
│       ├── proguard-rules.pro
│       └── src/main/
│           ├── AndroidManifest.xml
│           ├── java/com/watertank/control/
│           │   ├── ui/          # Activity و Fragment‌ها
│           │   ├── ble/         # مدیریت BLE
│           │   ├── model/       # مدل‌های داده
│           │   ├── util/        # ابزارهای کمکی
│           │   └── view/        # Custom Views (TankView)
│           └── res/             # منابع (layout, strings, colors, ...)
│
├── Documentation/
│   └── WaterTankControl_Documentation.pdf  # مستند جامع فارسی ۴۲ صفحه‌ای
│
└── README.md                    # این فایل
```

---

## شروع سریع

### ۱. نصب اپلیکیشن اندروید
1. فایل `AndroidApp/WaterTankControl-debug.apk` را روی گوشی اندرویدی کپی کنید.
2. در تنظیمات اندروید، «نصب از منابع ناشناخته» را فعال کنید.
3. فایل APK را نصب کنید.
4. اپ را باز کرده و مجوزهای بلوتوث را تأیید کنید.

### ۲. آپلود کد ESP32
1. تمام فایل‌های پوشه `ESP32_Node/` را در Arduino IDE یا ArduinoDroid باز کنید.
2. کتابخانه‌های زیر را نصب کنید:
   - **RF24** (by TMRh20)
   - **ArduinoJson** (by Benoit Blanchon)
3. بورد را روی «ESP32C3 Dev Module» تنظیم کنید.
4. کد را کامپایل و آپلود کنید.

### ۳. آپلود کد Arduino
1. تمام فایل‌های پوشه `Arduino_Node/` را باز کنید.
2. کتابخانه **RF24** را نصب کنید.
3. بورد را روی «Arduino Pro Mini» (ATmega328P, 5V, 16MHz) تنظیم کنید.
4. با مبدل FTDI کد را آپلود کنید.

### ۴. سیم‌بندی
- به مستند PDF (فصل ۱۳ و ۱۴) مراجعه کنید.
- جدول کامل اتصالات در فصل ۱۴ آمده است.

### ۵. تست
- راهنمای تست مرحله‌به‌مرحله در فصل ۱۶ مستند PDF.

---

## مشخصات فنی

| بخش | مقدار |
|------|-------|
| ESP32 | ESP32-C3 Mini (BLE + Wi-Fi) |
| Arduino | Pro Mini 5V/16MHz |
| رادیو | NRF24L01+ (2.4GHz, 1Mbps, MAX PA) |
| سنسور سطح | HC-SR04 + ۲ فلوتر (Low/High) |
| فلومتر | YF-S201 (هرزول ۴۵۰ پالس/لیتر) |
| رله پمپ | Active High (قابل تغییر) |
| Watchdog | 8s (ESP32) / 4s (Arduino) |
| EEPROM | بدون استفاده |
| اندروید Min SDK | 24 (Android 7.0) |
| Android Target SDK | 34 |

---

## اولویت‌های طراحی

1. **ایمنی پمپ** - در هر شرایط خطا، پمپ فوراً خاموش شود
2. **جلوگیری از خشک‌کار** - ۶s بررسی فلومتر، ۳۰min تلاش مجدد
3. **صحت اندازه‌گیری** - حالت Hybrid با تشخیص Mismatch
4. **پایداری NRF** - timeout 3s، آلارم قطع ارتباط
5. **نمایش اطلاعات** - داشبورد زنده با تأخیر <1s
6. **رابط کاربری** - طراحی حرفه‌ای صنعتی روشن

---

## حالت‌های کاری سنسور

1. **Ultrasonic Only** - فقط HC-SR04
2. **Float Only** - فقط فلوترهای Low/High
3. **Hybrid** - ترکیبی (صنعتی) با قابلیت Require Both Agree

---

## مجوز

این پروژه برای استفاده صنعتی و آموزشی آزاد است.

© 2026 - احسان ابوالحسنی (Ehsan Abolhasani)
