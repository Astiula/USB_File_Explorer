# USB File Explorer 0.2.3

Autor projektu — Astiula/Kondar

## Odczyt bez montowania

Po podłączeniu pamięci USB wybierz USB File Explorer w oknie Androida. Przy uruchomieniu z podłączonym nośnikiem aplikacja sprawdza aktualny dostęp i sama występuje o zgodę, jeśli jej brakuje. Odmowa pozostawia możliwość ponowienia próby. Dotknięcie nazwy pliku otwiera podgląd lub odtwarzacz. Inne formaty otwiera zewnętrzna aplikacja z czasowym dostępem tylko do odczytu wybranego pliku. Strzałka w dół obok nazwy otwiera wybór miejsca zapisu kopii.

Podgląd tekstu pokazuje pierwsze 256 KiB. Duże zdjęcia są skalowane. Odtwarzanie zależy od kodeków Androida. Nie odłączaj dysku w trakcie odczytu. Otwarcie kolejnego pliku lub zamknięcie przeglądarki USB kończy poprzedni dostęp. Aplikacje zewnętrzne mogą tworzyć własne kopie.

Transport USB Mass Storage SCSI/Bulk-Only sprawdza jednostki zgłaszane przez urządzenie (LUN 0–15). Obsługuje sektory 512–4096 B, READ(10) i READ(16). Obsługiwane są woluminy bezpośrednie, podstawowe i logiczne partycje MBR oraz GPT z weryfikacją CRC. Tryb UAS nie jest obsługiwany. Przed przejęciem zajętego interfejsu odmontuj dysk. Nie przejmuj go w trakcie pracy innej aplikacji.

| System plików | Zakres bezpośredniego odczytu |
|---|---|
| NTFS | Indeksy katalogów $I30, dane rezydentne i nierezydentne, fragmentacja, obszary rzadkie. Bez EFS, BitLockera, kompresji i składania atrybutów z dodatkowych rekordów MFT. |
| FAT12, FAT16, FAT32 | Łańcuchy klastrów i długie nazwy VFAT. Krótkie nazwy spoza ASCII mogą wymagać innej strony kodowej. |
| exFAT | Ciągłe pliki i łańcuchy FAT. Bez naprawy systemu plików. |
| ext2, ext3, ext4 | Bloki bezpośrednie, pośrednie i ekstenty na czystych woluminach. Bez odtwarzania dziennika, szyfrowania i dowiązań symbolicznych. |
| ISO 9660 | Podstawowy katalog lub Joliet, pojedynczy zakres danych na plik. |
| HFS i HFS+ | Eksperymentalnie. Katalog i podstawowy strumień danych pliku. Bez plików skompresowanych i dodatkowych rekordów fragmentacji. Obsługa mapy partycji Apple. |
| APFS | Eksperymentalnie. Jeden nieszyfrowany wolumin, zwykłe pliki i katalogi. Bez Fusion Drive, kompresji, woluminów zapieczętowanych i odtwarzania migawek. |
| UDF | Eksperymentalnie. Jedna mapa partycji fizycznej, krótkie lub długie deskryptory i dane osadzone. Bez VAT i partycji metadanych. |

Sterowniki nie wysyłają poleceń zapisu. Kopiowanie do miejsca udostępnionego przez Androida korzysta z systemowego wyboru dokumentów. Po przerwaniu kopiowania plik docelowy może być niepełny.

## Weryfikacja

Uruchom `bash tests/check.sh` (JDK i Python 3). Opcja `--real` dodaje obrazy z mkntfs, mkfs.fat, mkfs.ext2/3/4 i genisoimage. Testy pracują na plikach tymczasowych. Testy exFAT, HFS, HFS+ i APFS wykorzystują syntetyczne metadane. Nie potwierdzają zgodności z obrazami utworzonymi przez macOS. Wariant UDF obejmuje obraz hybrydowy genisoimage. Weryfikacja na prawdziwym telefonie wymaga osobnego podłączenia przez OTG, porównania kopii, próby odmowy dostępu i odłączenia podczas odczytu.
