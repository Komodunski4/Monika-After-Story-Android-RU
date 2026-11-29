# Monika After Story — Android Port (RU)

Неофициальный порт **Monika After Story (v0.12.20)** на Android с полным переводом на русский язык.

## Что внутри

- **База:** Monika After Story v0.12.20 поверх Doki Doki Literature Club!
- **Android:** поддержка современных версий Android (включая устройства и эмуляторы с размером страницы 16 КБ / API 36), `arm64-v8a` / `armeabi-v7a`, нативная библиотека Stockfish для шахмат, автоматическая распаковка игрового бандла при первом запуске.
- **Русификация:** переведён весь основной контент — сюжет, все темы, меню, настройки, уведомления, стихи и мини-игры (шахматы, виселица с русской раскладкой, понг, карты). В настройках можно в любой момент переключиться между `Русский` и `English`.
- **Шрифты:** подключены кириллические шрифты для интерфейса, диалогов и стихов без артефактов и «квадратов».

## Структура

- `staged_mas/` — подготовленные файлы игры, переводы (`game/tl/russian/`) и локализационные правки (`game/a_early/00_localization_ru.rpy`).
- `android-project/` — Gradle-проект для сборки APK (`mas_bundle.zip` и `ddlc_rpas.zip` лежат в `app/src/main/assets/`).

## Сборка APK

1. Соберите `mas_bundle.zip` из `staged_mas/` (и положи оригинальный `ddlc_rpas.zip` в `android-project/app/src/main/assets/`):
```bash
(cd staged_mas && zip -r ../android-project/app/src/main/assets/mas_bundle.zip game renpy)
```

2. Соберите APK:
```bash
cd android-project
./gradlew assembleDebug
```

Готовый APK появится по пути:
`android-project/app/build/outputs/apk/debug/app-debug.apk`

## Кредиты

- **Портирование и русификация:** [@Q_Qmod](https://t.me/Q_Qmod)
- **Telegram-канал с портами:** [@frostbyteport](https://t.me/frostbyteport)
- **Оригинальный мод:** [Monika After Story](https://www.monikaafterstory.com/)
- **Оригинальная игра:** Doki Doki Literature Club! (Team Salvato)

> Фанатский некоммерческий порт. Все права на оригинальную игру и модификацию принадлежат их авторам.
