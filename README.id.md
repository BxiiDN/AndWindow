<p align="center"><img src="docs/images/hero-id.webp" alt="Peluncur WinAdroid: kosong, mengunduh, berjalan" width="820"></p>

# AndWindow

[English](README.md) · **Bahasa Indonesia**

WinAdroid menjalankan Windows 11 ARM di dalam jendela pada ponsel Android. Tidak ada yang di-flash, ponsel tidak perlu dinyalakan ulang, dan tidak butuh root maupun komputer. Pilih Windows di katalog, tunggu unduhan selesai, lalu tekan Pasang.

[**Unduh WinAdroid.apk**](https://github.com/BxiiDN/AndWindow/releases/latest)

> [!IMPORTANT]
> **Jalannya lambat.** Ponsel tidak mengizinkan aplikasi memakai fitur virtualisasi prosesor, jadi setiap instruksi Windows diterjemahkan lewat perangkat lunak. Pemasangan makan waktu berjam-jam. Desktopnya cocok untuk mencoba-coba dan alat ringan, bukan untuk game atau kerja harian. Versi 0.2.2 **belum dicoba di ponsel fisik**. Di PC, mesin virtual aplikasi ini sudah menjalankan Windows 11 dengan sentuhan dan jaringan yang berfungsi; [docs/AUDIT.md](docs/AUDIT.md) mencatat persis apa saja yang sudah diuji.

## Fitur

- **Katalog.** Windows 11 25H2 ARM64 dalam 22 bahasa, langsung dari server Microsoft. Unduhan bisa dijeda, dilanjutkan, dan tahan koneksi putus. Rilis terbaru diambil lewat halaman Microsoft yang dibuka di dalam aplikasi. ISO milik sendiri juga bisa dipakai dan dibaca di tempatnya, tanpa disalin.
- **Cek ponsel.** Memeriksa chip, core cepat, memori, penyimpanan, GPU, dan virtualisasi, lalu memberi tahu apa adanya seberapa baik Windows akan berjalan. Setelan terbaiknya bisa dipakai dengan sekali ketuk.
- **Lanjut tanpa boot.** Tombol *Simpan* menulis sesi yang sedang berjalan ke penyimpanan. Saat dinyalakan lagi, Windows kembali dengan semua jendela di tempatnya, tanpa proses boot. Di PC, ini makan 1 detik, sedangkan boot biasa hampir 4 menit; di ponsel keduanya akan lebih lama. Butuh ruang kosong sebesar RAM mesin.
- **Pemasangan otomatis, langsung di launcher.** Launcher menampilkan kemajuan selama Windows dipasang; sementara itu Anda boleh membuka aplikasi lain atau mematikan layar ponsel. Kalau Android memutusnya, pemasangan lanjut sendiri. Saat desktop Windows sudah muncul, layarnya terbuka sendiri, atau ada notifikasi yang memanggil Anda. File jawaban membagi disk virtual, melewati pemeriksaan TPM dan Secure Boot yang tak mungkin lolos di mesin virtual serta halaman pengaturan awal, membuat akun lokal, memasang driver jaringan dan sentuhan, serta mematikan proses latar yang memperlambat penyalaan.
- **Memori, core, penyimpanan, layar.** RAM 2 GB sampai tiga perempat RAM ponsel, 1 sampai 16 core, disk 32 GB sampai 1 TB di memori internal atau kartu SD, resolusi bebas dari 640×480 sampai 3840×2400.
- **Tiga mode sentuh.** Langsung (ketuk di tempat yang ingin diklik), trackpad (menggerakkan penunjuk), dan multi-sentuh (Windows melihat layar sentuh sungguhan).
- **Papan ketik.** Papan ketik ponsel, papan ketik dan tetikus fisik, plus tombol Start, Alt+Tab, Ctrl+Alt+Del, dan lainnya.
- **Suara, internet, jeda, dan mesin yang tetap berjalan** saat Anda membuka aplikasi lain.

<p align="center"><img src="docs/images/windows.webp" alt="Desktop Windows 11 dengan menu Start terbuka" width="780"><br><sub>Windows 11 ARM di mesin virtual aplikasi ini, di PC. Menu Start-nya dibuka dengan sentuhan.</sub></p>

## Arti "akselerasi GPU" di sini

GPU ponsel menggambar dan menskalakan layar Windows lewat OpenGL ES. 3D di dalam Windows tetap memakai prosesor, karena belum ada driver 3D bertanda tangan resmi untuk GPU virtual di Windows ARM64.

## Kebutuhan

| | |
|---|---|
| Ponsel | ARM 64-bit, Android 10 atau lebih baru |
| RAM | Minimal 8 GB, disarankan 12 GB ke atas |
| Ruang kosong | 35 GB: ISO 7,3 GB dan Windows membesar melewati 20 GB |
| Lisensi | Lisensi Windows milik Anda. Tanpa aktivasi, muncul tanda air. |

Android bisa menghentikan aplikasi yang memakai memori atau proses sebanyak ini. Jika Windows hilang saat Anda membuka aplikasi lain, kurangi RAM-nya. Di Android versi baru, menyalakan *Nonaktifkan batasan proses turunan* di Opsi pengembang juga membantu.

## Membangun sendiri

Lihat [docs/BUILDING.md](docs/BUILDING.md) dan [docs/TESTING.md](docs/TESTING.md) (bahasa Inggris). Semua sumber pihak ketiga dikunci dengan SHA-256.

## Lisensi

Aplikasi ini berlisensi [GPL-2.0-or-later](LICENSE). QEMU, EDK II, driver virtio, huruf, dan komponen lain memakai lisensinya masing-masing; lihat [THIRD_PARTY.md](THIRD_PARTY.md).

Proyek ini tidak berafiliasi dengan Microsoft dan tidak didukung olehnya. Windows adalah merek dagang grup perusahaan Microsoft. Tidak ada perangkat lunak Microsoft di dalam aplikasi; aplikasi hanya mengunduhnya dari Microsoft atas permintaan Anda.
