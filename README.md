# ⚡ BentoRig

> **Turn any Android phone into a wired USB PC monitor, Stream Deck, volume mixer & GPU tuner.**  
> **Zero MSI Afterburner / RTSS required.**

[Build](https://www.google.com/search?q=https://github.com/Spikpro15/BentoRig/actions)
[Platform](https://www.google.com/search?q=https://github.com/Spikpro15/BentoRig/releases)
[Android](https://www.google.com/search?q=https://github.com/Spikpro15/BentoRig/releases)
[Release](https://www.google.com/search?q=https://github.com/Spikpro15/BentoRig/releases/latest)

**BentoRig** превращает любой Android-смартфон или планшет в проводной мини-экран и пульт управления для ПК на Windows. Подключение идёт напрямую по USB через `adb reverse` — без задержек, без зависимости от Wi-Fi и без сторонних оверлеев вроде MSI Afterburner или RivaTuner.

---

## ✨ Возможности v1.5 (Swipe Carousel Edition)

### 📱 6 свайп-экранов на смартфоне (`● ○ ○ ○ ○ ○`)
1. **Главная Bento-сетка** — полностью настраиваемая сетка из веб-студии (`4×3`, `5×3`, `3×2`, `4×4`): часы, погода, плеер, круговые индикаторы, спарклайны и любые датчики.
2. **Крупные графики 2×2** — детальные живые графики нагрузки и температур для CPU, GPU, RAM и Сети / FPS.
3. **Диспетчер процессов Windows** — топ-12 процессов по потреблению памяти в 2 колонки с возможностью снять зависший процесс по тапу (с подтверждением).
4. **Быстрые ярлыки Windows 4×3 + OBS** — 12 цветных плиток (`Терминал`, `Файлы`, `Браузер`, `Калькулятор`, `Настройки`, `Диспетчер задач`, `Ножницы`, `Звук`, `Погасить экран`, `Блокировка`, очистка RAM и др.) + живая панель управления **OBS Studio** (WebSocket v5).
5. **Полноэкранный плеер + Погода на 5 дней** — управление музыкой Windows (SMTC) с обложкой трека, часы и прогноз Open-Meteo на 5 дней.
6. **Разгон GPU + Микшер громкости** — прямое управление разгоном NVIDIA через **NVAPI** (профили `Stock`, `Mild +5%`, `Standard +10%`, `Extreme +20%` + термозащита на `84 °C`) и раздельный поприложенческий микшер громкости Windows (**WASAPI**).

### 🛠 Умные фишки
- **Круговое меню (`◎`)** — быстрый доступ к управлению, пресетам и действиям с любого экрана.
- **Веб-студия раскладок (`http://127.0.0.1:8765`)** — перетаскивание блоков мышкой, изменение размеров (`W± / H±`), цвета, пресеты, экспорт/импорт JSON, свой фон (включая анимированные GIF).
- **Гибкое автопереключение режимов игр** — либо автоматическое определение игр, либо ручной **белый список `.exe`** с быстрым выбором из запущенных процессов.
- **FPS и 1% Low через Intel PresentMon** — точный замер кадров без оверлеев + автоматические HTML-отчёты игровых сессий в папке `reports\`.
- **Полный набор датчиков** — CPU/GPU загрузка, температуры, частоты, потребление (Вт), VRAM, GPU Fan %, GPU Hotspot, SSD/NVMe °C, сеть (Мбит/с и КБ/с), Ping + Jitter, заряд смартфона.
- **Поддержка AMD Ryzen через PawnIO** — корректное чтение температур и частот на Windows 11 без уязвимого WinRing0.
- **OLED-защита** — плавный сдвиг пикселей (Pixel Shift), ночной режим яркости и пульсирующие алерты при перегреве.
- **Обновление APK в 1 клик** — кнопка **📲 Обновить APK по USB** прямо в веб-студии.

---

## 📸 Скриншоты

> *Добавь сюда фото экрана телефона с каруселью и скриншот веб-студии.*

---

## 🚀 Быстрый старт

### 1. Скачай готовый комплект
Перейди в раздел **[Releases](https://www.google.com/search?q=https://github.com/Spikpro15/BentoRig/releases/latest)** и скачай `PCMonitorUSB-ReadyToUse.zip` — внутри уже собрано всё нужное:
- `PCMonitorAgent.exe` (агент для Windows)
- `BentoRig` Android APK
- `adb` (Android Platform-Tools)
- `PresentMon` (замер FPS)
- установщик драйвера `PawnIO`

### 2. Запусти на ПК
1. Распакуй архив в удобную папку (например, `C:\BentoRig`).
2. Если у тебя процессор AMD Ryzen (или не показывается температура CPU), один раз установи `PawnIO` из комплекта.
3. Запусти `PCMonitorAgent.exe` — иконка появится в трее, а в браузере откроется веб-студия `http://127.0.0.1:8765`.

### 3. Подключи Android по USB
1. Включи **Отладку по USB** на телефоне (*Настройки → Для разработчиков*).
2. Подключи телефон кабелем к ПК и подтверди запрос отладки на экране.
3. В веб-студии нажми **📲 Обновить APK по USB** — приложение установится и подключится само.

---

## 🏗 Архитектура

- **`pc_agent/`** — трей-агент на **.NET 8 (C#)**: `LibreHardwareMonitorLib 0.9.6` + PawnIO, `PresentMon` CLI, `nvapi64.dll` PStates20, Windows Core Audio (WASAPI), SMTC Media, OBS WebSocket v5, Open-Meteo API, локальный HTTP/WebSocket сервер (`127.0.0.1:8765`) + `adb reverse`.
- **`android_app/`** — нативное приложение на **Kotlin**: `ViewPager2` карусель, OkHttp WebSocket, кастомные Canvas-виджеты (`GaugeView`, `SparklineView`, `AudioVisualizerView`, `RadialMenuView`), аппаратная отрисовка GIF через `ImageDecoder`.
- **`.github/workflows/build.yml`** — автоматическая сборка Windows EXE, Android APK и готового ZIP-бандла в GitHub Actions.

---

## 📄 Лицензия

Проект распространяется свободно для личного использования и доработки.
