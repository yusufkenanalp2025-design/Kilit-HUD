# Kilit HUD

![Platform](https://img.shields.io/badge/Android-APK-3DDC84?logo=android&logoColor=white) [![Release](https://img.shields.io/github/v/release/yusufkenanalp2025-design/Kilit-HUD?color=blue)](https://github.com/yusufkenanalp2025-design/Kilit-HUD/releases/latest) [![Downloads](https://img.shields.io/github/downloads/yusufkenanalp2025-design/Kilit-HUD/total?color=brightgreen)](https://github.com/yusufkenanalp2025-design/Kilit-HUD/releases/latest) [![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

> Android cihazlar için pil dostu (`1.1-eco`), koyu AMOLED temalı kilit ekranı bilgi paneli (HUD) ve mini harita kartı uygulaması.
>
> *Battery-friendly (`1.1-eco`), dark AMOLED lockscreen HUD dashboard and mini-map card app for Android.*

---

## Tek Tıkla İndir / Direct Download

| Dosya / File | Boyut / Size | İndirme / Download |
|---|---|---|
| `kilit-hud.apk` | 48.5 KB | **[İndir / Download](https://github.com/yusufkenanalp2025-design/Kilit-HUD/releases/latest/download/kilit-hud.apk)** |

Tüm sürümler ve SHA-256 doğrulama özetleri için **[Releases (v1.1.0)](https://github.com/yusufkenanalp2025-design/Kilit-HUD/releases/latest)** sayfasını ziyaret edebilirsiniz.

---

## Özellikler (TR)

- Saf siyah AMOLED uyumlu yüksek kontrastlı kilit ekranı HUD arayüzü
- Pil dostu `1.1-eco` çalışma mimarisi ve özelleştirilebilir ayarlar ekranı
- Konum tabanlı mini harita kartı (`MiniMapCardView`)
- Önyükleme sonrası otomatik başlatma ve bildirim desteği
- Ultra hafif (~49 KB) saf Java APK

## Features (EN)

- Pure-black AMOLED friendly high-contrast lockscreen HUD layout
- Battery-efficient `1.1-eco` architecture and settings activity
- Location-aware mini-map card (`MiniMapCardView`)
- Auto-start on boot and persistent notification service
- Ultra-lightweight (~49 KB) pure Java APK

---

## Kurulum (TR)

1. Yukarıdaki bağlantıdan `.apk` dosyasını telefonunuza indirin.
2. İndirilen dosyaya dokunun. Gerekirse **Bilinmeyen Uygulamaları Yükle** iznini açın.
3. Kurulumu tamamlayıp uygulamayı başlatın.

## Installation (EN)

1. Download the `.apk` file above onto your Android device.
2. Open the downloaded file and allow **Install unknown apps** if prompted.
3. Finish installation and launch the app.

## Kaynak Koddan Derleme / Build from Source

```powershell
# Python + Android SDK gerektirir / Requires Python + Android SDK
$env:KEYSTORE_PASSWORD = "your-keystore-password"
$env:KEY_PASSWORD = "your-key-password"
python build.py
```

> **Güvenlik Notu / Security Note:** Hiçbir özel imza anahtarı (`.keystore` / `.jks`) veya parola bu depoda saklanmaz. / No private signing keys or passwords are stored in this repository.

---

## Lisans / License

[MIT License](LICENSE) — © 2026 [Yusuf Kenan Alp](https://github.com/yusufkenanalp2025-design)
