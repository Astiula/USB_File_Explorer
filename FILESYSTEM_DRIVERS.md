# USB File Explorer 0.2.0

Autor projektu — Astiula/Kondar

## Odczyt bez montowania

Po podłączeniu pamięci USB wybierz USB File Explorer w oknie Androida. Przy uruchomieniu z podłączonym nośnikiem aplikacja sprawdza aktualny dostęp i sama występuje o zgodę, jeśli jej brakuje. Odmowa pozostawia możliwość ponowienia próby. Dotknięcie pliku otwiera systemowy wybór miejsca zapisu kopii.

Transport USB Mass Storage SCSI/Bulk-Only obsługuje LUN 0, sektory 512–4096 B, READ(10) i READ(16). Obsługiwane są woluminy bezpośrednie, podstawowe partycje MBR i GPT z weryfikacją CRC. Dyski UAS i logiczne partycje rozszerzone nie są obsługiwane. Przed przejęciem zajętego interfejsu odmontuj dysk. Nie przejmuj go w trakcie pracy innej aplikacji.

| System plików | Zakres bezpośredniego odczytu |
|---|---|
| NTFS | Indeksy katalogów $I30, dane rezydentne i nierezydentne, fragmentacja, obszary rzadkie. Bez EFS, BitLockera, kompresji i składania atrybutów z dodatkowych rekordów MFT. |
| FAT12, FAT16, FAT32 | Łańcuchy klastrów i długie nazwy VFAT. Krótkie nazwy spoza ASCII mogą wymagać innej strony kodowej. |
| exFAT | Ciągłe pliki i łańcuchy FAT. Bez naprawy systemu plików. |
| ext2, ext3, ext4 | Bloki bezpośrednie, pośrednie i ekstenty na czystych woluminach. Bez odtwarzania dziennika, szyfrowania i dowiązań symbolicznych. |
| ISO 9660 | Podstawowy katalog lub Joliet, pojedynczy zakres danych na plik. |
| HFS, HFS+, APFS, UDF | Brak bezpośredniego czytnika. |

Sterowniki nie wysyłają poleceń zapisu. Kopiowanie do miejsca udostępnionego przez Androida korzysta z systemowego wyboru dokumentów. Po przerwaniu kopiowania plik docelowy może być niepełny.

## Weryfikacja

Uruchom `bash tests/check.sh` (JDK i Python 3). Opcja `--real` dodaje obrazy z mkntfs, mkfs.fat, mkfs.ext2/3/4 i genisoimage. Testy pracują na plikach tymczasowych. exFAT jest testowany na syntetycznym obrazie. Weryfikacja na prawdziwym telefonie wymaga osobnego podłączenia przez OTG, porównania kopii, próby odmowy dostępu i odłączenia podczas odczytu.
