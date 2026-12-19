# Changelog

## v16.7.9 (2026-12-19)
- Choose Wallpaper, Song, or Manual as the theme color source. Existing dynamic themes use Song, and fixed themes keep their manual palette.
- FOSS builds can download updates in the app. The updater skips Cleaner APKs and incompatible distributions, devices, and architectures.
- Fixed the Updates screen's top bar spacing and added download progress and error details.

## v16.6.8 (2026-12-07)
- **Settings UX Simplification**:
  - Added 3 one-tap Profile Presets (**Minimal / Минимал**, **Balanced / Баланс**, **Max Features / Максимум фич**) at the top of Settings, mapped to real player visual style, animations, Smart DJ / DSP, and Home screen preferences, with automatic **Custom / Свой** detection and zero overwriting of existing user preferences on update.
  - Streamlined the main Settings surface to everyday essentials (Search, Profile Presets, Account & Connect, Appearance, Playback, Sources, Updates).
  - Moved secondary and fine-grained technical options into a collapsed-by-default **Advanced / Расширенные** section with an item count badge (all existing features and routes preserved).
  - Enhanced instant global Settings search with bilingual Russian/English synonyms (`dsp`, `eq`, `smart dj`, `кэш`, `cache`, `анимац`, `connect`, `обновл`, `home`, `тема`, `плеер`) and 1-tap Smart DJ Automix toggle.
