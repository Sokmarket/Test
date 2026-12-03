# Android Manager Agent

Termux gerektirmeyen yerel Android uygulama projesi.

## Derleme
Android Studio (JDK 17, Android SDK 35) ile projeyi açıp `assembleDebug` çalıştırın.
GitHub Actions workflow dosyası da `gradle assembleDebug` ile debug APK üretir.

APK yolu: `app/build/outputs/apk/debug/app-debug.apk`

## Kullanım
Uygulamayı açın, ana telefondaki V7 panel adresini girin (ör. `http://192.168.1.20:8005`) ve bağlanın.
Ana telefon ve agent telefonu aynı Wi-Fi ağında olmalıdır. Ana sunucu 0.0.0.0:8005 üzerinde dinlemeli ve güvenlik duvarı portu engellememelidir.

## API beklentisi
POST /api/devices/register
POST /api/devices/{device_id}/metrics
POST /api/devices/{device_id}/system
GET /api/devices/{device_id}/commands/next
POST /api/commands/{command_id}/result

Not: V5/V6 sunucusunun register ve metrics payload alanları farklıysa sunucu tarafı adaptasyonu gerekir. İlk testte HTTP yanıtları ve sunucu logları doğrulanmalıdır.

## Android sınırlamaları
Android normal uygulaması olarak bazı işlemler kullanıcı izni veya sistem API'si gerektirir. Uygulama başka uygulamaları zorla kapatamaz; tüm sistem ayarlarına ayrıcalıklı erişimi yoktur. Flaş için kamera izni/cihaz desteği gerekir; parlaklık için WRITE_SETTINGS onayı gerekir.
