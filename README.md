# USB File Explorer

Menedżer plików na Androida, iPhone’a i iPada. Autor projektu — **Astiula/Kondar**.

| Platforma | Kod i instrukcja | Kompilacje |
|---|---|---|
| Android 8 lub nowszy | [Projekt Gradle](app/) · [Obsługa nośników](FILESYSTEM_DRIVERS.md) | [Android APK](https://github.com/Astiula/USB_File_Explorer/actions/workflows/build.yml) |
| iOS i iPadOS 17 lub nowszy | [Projekt Xcode i instrukcja](apple/) | [iPhone and iPad](https://github.com/Astiula/USB_File_Explorer/actions/workflows/apple.yml) |

## Dostęp do plików

**Android** oferuje bezpośredni odczyt zgodnych pamięci USB Mass Storage, także z NTFS, oraz dostęp przez systemowe okno wyboru plików.

**iPhone i iPad** otwierają lokalizacje udostępniane przez aplikację Pliki. Podłącz pamięć, wybierz „Otwórz folder” i wskaż katalog. „Obraz NTFS” pozwala przeglądać zawartość pliku z surowym obrazem dysku lub partycji. Ta opcja nie montuje fizycznego nośnika NTFS.

Obie wersje umożliwiają zapisanie kopii w miejscu udostępnionym przez system. Własne czytniki otwierają źródła tylko do odczytu.

## Pliki kompilacji

Wybierz udane uruchomienie GitHub Actions i przejdź do sekcji **Artifacts**. Wersja Android zawiera APK debug. Wersja Apple zawiera oddzielne kompilacje dla symulatora oraz dla urządzeń arm64. Do zainstalowania aplikacji Apple na fizycznym urządzeniu wymagany jest podpis deweloperski.

[Autorzy](AUTHORS.md) · [Komponenty zewnętrzne](THIRD_PARTY.md) · [Zasady doboru bibliotek](DEPENDENCY_POLICY.md)
