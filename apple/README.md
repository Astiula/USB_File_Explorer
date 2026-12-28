# USB File Explorer dla iPhone’a i iPada

Autor projektu — Astiula/Kondar

Natywna wersja SwiftUI 0.2.1 dla iOS i iPadOS 17 lub nowszych. Ciemny interfejs korzysta z systemowej wielkości pisma. Jeden projekt Xcode obsługuje obie rodziny urządzeń. Nie wymaga bibliotek zewnętrznych ani klucza aktywacji.

## Korzystanie z aplikacji

1. Podłącz pamięć USB i wybierz **Otwórz folder**. W aplikacji Pliki wybierz nośnik i zatwierdź dostęp do wybranego folderu.
2. Przeglądaj foldery, szukaj w bieżącym katalogu i wybieraj kolejność w menu. Dotknięcie pliku wyświetla podgląd Quick Look.
3. Przycisk ze strzałką w dół otwiera okno zapisu kopii. Miejsce docelowe może znajdować się na USB, jeśli dostawca Plików zezwala na zapis. Na urządzeniu musi być miejsce na tymczasową kopię pliku.

## Granice obsługi

- Dostęp do fizycznych nośników zapewniają systemowe Pliki. Aplikacja nie instaluje sterowników USB i nie montuje bezpośrednio dysków NTFS. Zobacz instrukcje Apple dla [iPhone’a](https://support.apple.com/guide/iphone/iph95baac91f/ios) i [iPada](https://support.apple.com/guide/ipad/ipad75b7b23f/ipados).
- **Obraz NTFS** umożliwia odczyt surowego pliku obrazu partycji lub dysku (np. IMG, RAW, BIN). Czytnik obsługuje podstawowe partycje MBR o sektorze 512 B, GPT 512/4096 B, katalogi, pliki rezydentne i pofragmentowane. Nie zapisuje w obrazie. Brak obsługi BitLockera, EFS, kompresji NTFS, rozszerzeń MFT, VHD i skompresowanych DMG.
- Wersja Apple nie zawiera kodu transportu Androida. Nie wysyła plików do serwisów zewnętrznych. Pliki w usługach chmurowych podlegają zasadom wybranego dostawcy.

## Budowanie

Otwórz `apple/USBExplorer.xcodeproj` w Xcode 16 lub nowszym. Wybierz schemat USBExplorer i docelowy symulator lub urządzenie. Do uruchomienia na własnym urządzeniu wybierz swój zespół w Signing & Capabilities i dostępny identyfikator pakietu. Projekt nie zawiera certyfikatów ani profili podpisu.

[GitHub Actions](https://github.com/Astiula/USB_File_Explorer/actions/workflows/apple.yml) kompiluje wersję dla urządzeń arm64 i symulatorów, sprawdza obie rodziny sprzętu i uruchamia aplikację na obu symulatorach. Archiwum device-unsigned służy do weryfikacji kompilacji. Instalacja na urządzeniu wymaga podpisania przez Xcode. Archiwum simulator zawiera aplikację dla symulatora Xcode.

Testy `bash apple/check.sh` na Macu sprawdzają zawartość plików na wspólnych obrazach z `tests/fixtures.py`, poprawność odrzucania uszkodzonych danych oraz kopiowanie zwykłych plików. Fizyczny nośnik, uprawnienia dostawcy i podgląd poszczególnych formatów należy sprawdzić na urządzeniu.
