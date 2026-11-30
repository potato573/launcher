# AURA 0.33.0: Inventaris desain dan rencana migrasi token

Task 4 dari Work Plan. Dokumen ini hanya analisis. **Tidak ada kode yang diubah.**
Dasar: source `0.32.1-dev` (ditambah perubahan Backup v2). Semua angka dihitung dengan `grep` pada source; tidak ada yang diukur di perangkat.

## 1. Temuan utama

1. **Fondasinya sudah ada.** `ui/Palette.kt` sudah berisi token semantik (`surface`, `surfaceRaised`, `textPrimary`, `textSecondary`, `divider`, `pressed`, `shadow`, `accent`, `accentSoft`, `accentOnSurface`, `glassPanel`, `sheet`, `glassStroke`, `field`). 34 file memakainya. Jadi Fase 1.1 berarti **memperluas** `Palette`, bukan membuat sistem baru.
2. **Yang belum ada sebagai token:** warna teks di atas wallpaper, warna bahaya, scrim, radius, spasi, skala tipografi, dan durasi gerak.
3. **Tidak ada penanganan reduced-motion** (tidak ada pembacaan `ANIMATOR_DURATION_SCALE`) dan **tidak ada penanganan `fontScale`** di kode. Keduanya masih harus diuji dulu di Fase 1.3.
4. Tipografi sudah terpusat di satu helper (`Fonts.sans(weight)` di `util/Ui.kt`), tetapi ukuran font tersebar sebagai angka langsung.

## 2. Warna

### 2.1 Sudah terpusat (pertahankan)
`Palette.kt` memiliki dua ramp netral (terang/gelap) plus satu aksen pilihan pengguna, dan 8 aksen terkurasi di `Palette.ACCENTS`.

### 2.2 Literal yang tersebar
Jumlah literal hex terbanyak per file (di luar `Palette.kt`): `IconTheme.kt` 55, `MusicView` 31, `PopupMenuView` 20, `WeatherView` 15, `CalendarView` 15, `WallpaperSetActivity` 14, `FolderSizeSheet` 14, `SettingsActivity` 12, `FolderPickerView` 12, `ClockView` 10.

`IconTheme.kt` adalah **data preset tint ikon**, bukan token UI. Tinggalkan, jangan dimigrasi.

| Kelompok | Bukti | Usulan token |
|---|---|---|
| Teks di atas wallpaper (gelap) | `0xFF15161A` muncul 11 kali di `LauncherActivity`, `WeatherView`, `CalendarView`, `HomeView` | `onWallpaperDark` |
| Teks di atas wallpaper (terang) | `0xFFFFFFFF` muncul 66 kali (sebagian besar ini) | `onWallpaperLight` |
| Variasi alfa putih | `0xCCFFFFFF` ×9, `0xE6FFFFFF` ×6, `0x66FFFFFF` ×5, `0x33FFFFFF` ×5, `0x29FFFFFF` ×6 | `onWallpaperLight` dengan level alfa bernama (`secondary`, `tertiary`, `hairline`) |
| Scrim / bayangan | `0x66000000` ×9, `0x55000000` ×5, `0x33000000` ×5, `0xB3000000` ×3 | `scrim.light/medium/strong`; selaraskan dengan `Palette.shadow` |
| Warna bahaya | `0xFFE5484D` di `WidgetEditView` dan badge `IconView` | `danger` |
| Gradien picker biru | `0xFF2563EB → 0xFF60A5FA → 0xFF3B4FD8` diulang di 5 tempat: `FolderPickerView` ×2, `SettingsActivity`, `WidgetPickerView`, `MusicPickerView` | satu `pickerGradient` |
| Biru hampir kembar | `3B82F6` (IconTheme, ikon Settings, `WallpaperSetActivity`), `3D6BE0` (default ikon kustom, 3 tempat), `5468FF` (default `Palette`; salinan di `CalendarView` dan `ClockView`), `1F8BFF` (aksen "Ocean") | satu `accentDefault`; `ClockView` dan `CalendarView` ambil dari `Palette.ACCENTS[0]` |
| Abu gelap menu | `PopupMenuView`: `1E2025` (mode gelap) dan `2A2D33` (mode terang) | **koreksi:** ini bukan duplikat. Kartu menu selalu gelap dengan teks putih, jadi tidak boleh memakai ramp `Palette`. Dijadikan `Palette.menuFill` dengan nilai yang sama |
| Aksen preset tema | `ThemePreset`: `2F7DE1`, `4C9A4A`, `E08A2E`, `D9A800` vs `ACCENTS` | biarkan; ini data tema, pindah ke `ThemeDefinition` di Fase 2 |

Catatan: 116 literal ber-pola `0xFF……` di `ui/` (hitungan awal) sebagian besar masuk kelompok di atas.

## 3. Tipografi

- **Font:** hanya sans-serif sistem lewat `Fonts.sans(weight)`. Di bawah API 28 bobot dipetakan ke tiga varian (light/normal/medium). Tidak ada font resource.
- **Ukuran (sp) yang dipakai di kode:** 12, 12.5, 13, 13.5, 14, 15, 16, 17, 18, 20, 24, 30, 32, 34, serta 58, 86, 88 (khusus jam).
- **Terbanyak:** 14 sp (±19), 15 sp (±18), 16 sp (±10), 13 sp (±9).
- **Mencurigakan:** 12.5 dan 13.5 sp; kemungkinan sisa penyesuaian manual.

Usulan skala (nama semantik, bukan angka):

| Token | sp | Catatan |
|---|---|---|
| `caption` | 12 | menggabung 12 dan 12.5 |
| `label` | 13 | menggabung 13 dan 13.5 |
| `body` | 14 | |
| `bodyStrong` / `titleSmall` | 15 | |
| `title` | 16 | menggabung 16 dan 17 |
| `headline` | 20 | 18 dibahas terpisah |
| `display` | 24 / 30–34 | |

Ukuran jam (58/86/88) tetap milik `ClockView`, bukan skala umum.

## 4. Spasi dan bentuk

- **`dp` terbanyak:** 8 (78), 16 (70), 12 (59), 6 (53), 4 (52), 10 (49), 20 (45), 14 (29), 24 (28), 18 (22).
- **Di luar kelipatan 4:** 5, 6, 10, 11, 14, 18, 22, 54. Nilai 6 dan 10 dipakai sangat sering, jadi skala 4-pt murni akan mengubah tampilan di banyak tempat.
- **Radius sudut:** 16, 18, 20, 22, 24, 26, 28 dp (7 nilai berbeda, banyak yang selisih 2 dp). Usulan awal: `control` 16, `card` 24, `sheet` 28, ditambah `pill`.
- **Elevasi:** hanya 6 pemakaian `elevation`; bayangan umumnya digambar lewat warna (`Palette.shadow`).

## 5. Gerak

- `anim/Spring.kt` adalah pegas analitik dengan parameter `stiffness` dan `dampingRatio`. **Belum ada preset bernama.**
- Durasi tersebar: 260 ms, 380 ms (×2), 2400 ms, long-press 480 ms.
- Usulan: `Motion` dengan preset pegas (misalnya `standard`, `snappy`, `gentle`) dan durasi bernama. Angka dipilih setelah membaca pemakaian `Spring` satu per satu.

## 6. Aksesibilitas (data awal)

- `contentDescription`: 31 pemakaian untuk sekitar 50 file UI.
- Tidak ada pembacaan skala animasi sistem atau `fontScale`.
- Kontras terang/gelap belum diukur.

## 7. Rencana migrasi (bertahap, tiap langkah bisa dirilis sendiri)

1. **Tambah token, tanpa mengubah tampilan.** Perluas `Palette` (`onWallpaperLight/Dark`, `danger`, `scrim*`, `accentDefault`, `pickerGradient`). Buat `Shape`, `Spacing`, `TypeScale`, `Motion` sebagai object kecil di `ui/`. Belum ada layar yang diubah.
2. **Migrasi nilai identik dulu.** Ganti literal yang sama persis (`0xFF15161A`, `0xFFE5484D`, gradien picker ×5, default aksen) dengan token. Tampilan harus piksel-identik.
3. **Satukan hampir-kembar satu per satu.** `PopupMenuView` ke ramp `Palette`, biru ke `accentDefault`, 12.5/13.5 sp, radius 18/22/26. Setiap perubahan visual dicek di perangkat (terang dan gelap).
4. **Layar demi layar.** Urutan usulan: Home, Drawer, Folder, Popup, Settings, picker. Jangan satu commit untuk semua layar.
5. **Aksesibilitas.** Uji dengan font scale 1.3 dan 2.0, TalkBack, dan skala animasi 0. Baru setelah itu tambah dukungan reduced-motion.
6. **Baru kemudian** hubungkan ke `ThemeDefinition` (Fase 2). `ThemePreset` sekarang hanya `id`, `name`, `asset`, `accent`.

### Risiko
- Penyatuan nilai hampir-kembar mengubah tampilan; perlu keputusan visual, bukan penggantian otomatis.
- (Selesai di 0.33.0) `applyThemeSettings` kini hanya mengubah tampilan; grid, ikon, dan jam pindah ke `applyCompactSetup`.
- `LauncherActivity.kt` (2198 baris) memuat banyak warna dan ukuran; migrasi di sana sebaiknya setelah file itu dipecah atau dengan diff kecil.

## 8. Yang belum dikerjakan / belum diverifikasi

- Tidak ada build, lint, atau test yang dijalankan untuk dokumen ini.
- Kontras warna belum dihitung (WCAG).
- Preset `Spring` yang dipakai tiap layar belum diinventaris.
- Angka usulan (skala sp, radius, spasi) adalah **usulan awal**, belum diuji secara visual.


## 9. Hasil Fase 1 langkah 3 (0.33.1-dev)

Dikerjakan dari pembacaan kode, bukan dari tebakan. Hasilnya berbeda dari usulan awal di bagian 7:

| Item | Keputusan | Alasan |
|---|---|---|
| Teks 13.5 sp | menjadi 14 sp (`TypeScale.BODY`) | pembulatan ke atas menjaga keterbacaan |
| Teks 12.5 sp | menjadi 13 sp (`TypeScale.LABEL`) | sama |
| Radius 18 dp | menjadi 16 dp (`Radius.CONTROL`) | kontrol, chip, baris, snackbar |
| Radius 22 dp | menjadi 24 dp (`Radius.CARD`) | panel, prompt, pratinjau, bingkai widget |
| Radius 26 dp | menjadi 28 dp (`Radius.SHEET`) | sheet, dialog besar, tombol pil |
| Biru `3D6BE0` (4 tempat) | satu konstanta `Settings.DEFAULT_ICON_CUSTOM` | nilai sama, tampilan tidak berubah |
| Biru awal `WallpaperSetActivity` | `DesignTokens.ACCENT_DEFAULT` | ditimpa di `onCreate`, tidak pernah terlihat |
| Abu menu | `Palette.menuFill` | nilai sama; bukan duplikat dari ramp `Palette` |
| Spasi | tidak digabung | terlalu luas; mengubah kepadatan di mana-mana |
| `MusicView` | tidak diubah | digambar di canvas dengan ukuran dp sendiri |
| Biru `3B82F6`, `1F8BFF` | tidak diubah | data preset ikon, warna kategori, aksen terkurasi |

Cek visual yang diperlukan: Pengaturan, Drawer, Widget picker dan editor, sheet ukuran folder, prompt di beranda, snackbar, layar wallpaper, dan pratinjau tema, di mode terang dan gelap.
