import SwiftUI
import UniformTypeIdentifiers
import QuickLook
import UIKit

private enum Ink {
    static let canvas = Color(red: 0.035, green: 0.078, blue: 0.145)
    static let panel = Color(red: 0.094, green: 0.169, blue: 0.259)
    static let detail = Color(red: 0.79, green: 0.855, blue: 0.93)
    static let mint = Color(red: 0.396, green: 0.925, blue: 0.827)
    static let blue = Color(red: 0.584, green: 0.776, blue: 1)
}

private extension View {
    func explorerSurface() -> some View {
        scrollContentBackground(.hidden)
            .background(Ink.canvas.ignoresSafeArea())
            .toolbarColorScheme(.dark, for: .navigationBar)
            .toolbarBackground(Ink.canvas, for: .navigationBar)
            .tint(Ink.mint)
    }
}

@main
struct ExplorerApp: App {
    var body: some Scene {
        WindowGroup { Explorer().preferredColorScheme(.dark) }
    }
}

private enum Panel: Identifiable {
    case folders, images, save(URL), about
    var id: String {
        switch self {
        case .folders: return "folder"
        case .images: return "image"
        case .save: return "save"
        case .about: return "about"
        }
    }
}

private struct PickerSheet: UIViewControllerRepresentable {
    let panel: Panel
    let finish: (URL?) -> Void

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let finish: (URL?) -> Void
        init(_ finish: @escaping (URL?) -> Void) { self.finish = finish }
        func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { finish(nil) }
        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            finish(urls.first)
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(finish) }
    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker: UIDocumentPickerViewController
        if case .save(let url) = panel {
            picker = UIDocumentPickerViewController(forExporting: [url], asCopy: true)
        } else {
            let folder = panel.id == "folder"
            picker = UIDocumentPickerViewController(forOpeningContentTypes: [folder ? .folder : .data], asCopy: false)
        }
        picker.overrideUserInterfaceStyle = .dark
        picker.delegate = context.coordinator
        picker.allowsMultipleSelection = false
        return picker
    }
    func updateUIViewController(_ controller: UIDocumentPickerViewController, context: Context) {}
}

private struct Explorer: View {
    @Environment(\.horizontalSizeClass) private var width
    @State private var source: Source?
    @State private var stack: [Entry] = []
    @State private var entries: [Entry] = []
    @State private var panel: Panel?
    @State private var query = ""
    @State private var order = Order.name
    @State private var busy: String?
    @State private var cancel: (() -> Void)?
    @State private var error: String?
    @State private var preview: URL?
    @State private var staged: URL?
    @State private var notice: String?

    enum Order: String, CaseIterable {
        case name = "Nazwa", size = "Rozmiar", date = "Data zmiany"
    }

    private var visible: [Entry] {
        entries.filter { query.isEmpty || $0.name.localizedCaseInsensitiveContains(query) }
            .sorted {
                if $0.directory != $1.directory { return $0.directory }
                if order == .size && $0.size != $1.size { return ($0.size ?? -1) > ($1.size ?? -1) }
                if order == .date && $0.modified != $1.modified {
                    return ($0.modified ?? .distantPast) > ($1.modified ?? .distantPast)
                }
                return $0.name.localizedStandardCompare($1.name) == .orderedAscending
            }
    }

    var body: some View {
        Group {
            if width == .regular {
                NavigationSplitView {
                    locations.navigationTitle("Lokalizacje")
                } detail: {
                    NavigationStack {
                        if source != nil { browser } else { welcome }
                    }
                }
            } else {
                NavigationStack {
                    if source != nil { browser } else { locations.navigationTitle("USB Explorer") }
                }
            }
        }
        .tint(Ink.mint)
        .background(Ink.canvas.ignoresSafeArea())
        .disabled(busy != nil)
        .overlay {
            if let busy {
                VStack(spacing: 16) {
                    ProgressView(busy)
                    Button("Anuluj") { cancel?() }
                }
                .padding(28)
                .background(Ink.panel, in: RoundedRectangle(cornerRadius: 22))
            }
        }
        .sheet(item: $panel, onDismiss: clearCopy) { selection in
            if case .about = selection {
                about.preferredColorScheme(.dark)
            } else {
                PickerSheet(panel: selection) { url in
                    panel = nil
                    guard let url else { return }
                    switch selection {
                    case .save: notice = "Zapisano kopię"
                    case .folders, .images:
                        let new = Source(url: url, isImage: selection.id == "image")
                        load(new,[new.root])
                    case .about: break
                    }
                }
            }
        }
        .quickLookPreview($preview)
        .onChange(of: preview) { old, new in
            if old != nil && new == nil { clearCopy() }
        }
        .alert("Nie udało się wykonać operacji", isPresented: Binding(
            get: { error != nil }, set: { if !$0 { error = nil } }
        )) {
            Button("OK", role: .cancel) {}
        } message: { Text(error ?? "") }
    }

    private var locations: some View {
        List {
            if let source {
                Section("Otwarte") {
                    Button { load(source,[source.root]) } label: {
                        Label(source.root.name, systemImage: source.isImage ? "opticaldisc" : "folder")
                    }
                    Button("Zamknij", systemImage: "xmark.circle") { closeSource() }
                }
                .listRowBackground(Ink.panel)
            }
            Section {
                location("Otwórz folder", "Dysk USB, pamięć urządzenia lub iCloud", "externaldrive.fill", Ink.mint, .folders)
                location("Obraz NTFS", "Plik IMG, RAW lub BIN", "opticaldisc", Ink.blue, .images)
            } header: {
                Text("Wybierz źródło").font(.headline).foregroundStyle(Ink.detail)
            } footer: {
                Text("Podłącz dysk, wybierz „Otwórz folder” i odszukaj nośnik w sekcji Lokalizacje.").font(.body).foregroundStyle(Ink.detail).padding(.top, 8).fixedSize(horizontal: false, vertical: true)
            }
            .listRowBackground(Ink.panel)
            Section {
                Button("O programie", systemImage: "info.circle") { panel = .about }
            } footer: {
                Text("USB File Explorer 0.2.1  ·  Astiula/Kondar").font(.subheadline).foregroundStyle(Ink.detail)
            }
            .listRowBackground(Ink.panel)
        }
        .listStyle(.insetGrouped)
        .explorerSurface()
    }

    private func location(_ title: String, _ detail: String, _ icon: String, _ tint: Color, _ destination: Panel) -> some View {
        Button { panel = destination } label: {
            HStack(spacing: 14) {
                Image(systemName: icon).font(.title2).foregroundStyle(Ink.canvas)
                    .frame(width: 46,height: 46).background(tint,in: RoundedRectangle(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.title3.bold()).foregroundStyle(.white)
                    Text(detail).font(.body).foregroundStyle(Ink.detail).fixedSize(horizontal: false, vertical: true)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(Ink.detail)
            }
            .padding(.vertical,14).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var welcome: some View {
        ContentUnavailableView {
            Label("USB File Explorer", systemImage: "externaldrive.fill").foregroundStyle(Ink.mint)
        } description: {
            Text("Wybierz folder lub obraz dysku, aby przeglądać i kopiować pliki.").font(.title3).foregroundStyle(Ink.detail)
        } actions: {
            Button("Otwórz folder") { panel = .folders }.buttonStyle(.borderedProminent).tint(Ink.mint).foregroundStyle(Ink.canvas).controlSize(.large)
            Button("Otwórz obraz NTFS") { panel = .images }.controlSize(.large)
        }
        .background(Ink.canvas.ignoresSafeArea())
    }

    private var browser: some View {
        let items = visible
        return List {
            if let notice { Text(notice).foregroundStyle(Ink.mint).font(.headline).listRowBackground(Ink.panel) }
            Section {
                ForEach(items) { file in
                    HStack(spacing: 12) {
                        Button {
                            if file.directory, let source { load(source,stack + [file]) }
                            else { prepare(file,save: false) }
                        } label: {
                            HStack(spacing: 14) {
                                Image(systemName: file.directory ? "folder.fill" : "doc.fill")
                                    .foregroundStyle(file.directory ? Ink.mint : Ink.blue)
                                    .font(.title2).frame(width: 32)
                                VStack(alignment: .leading,spacing: 3) {
                                    Text(file.name).font(.body.weight(.medium)).foregroundStyle(.white).fixedSize(horizontal: false, vertical: true)
                                    if !file.directory { Text(file.description).font(.subheadline).foregroundStyle(Ink.detail) }
                                }
                                Spacer()
                                if file.directory { Image(systemName: "chevron.right").foregroundStyle(Ink.detail) }
                            }.contentShape(Rectangle())
                        }.buttonStyle(.plain)
                        if !file.directory {
                            Button { prepare(file,save: true) } label: {
                                Image(systemName: "square.and.arrow.down").frame(width: 44,height: 44)
                            }.buttonStyle(.borderless).accessibilityLabel("Zapisz kopię pliku " + file.name)
                        }
                    }.frame(minHeight: 56)
                }
                if items.isEmpty {
                    Text(query.isEmpty ? "Pusty folder" : "Brak wyników").foregroundStyle(Ink.detail)
                }
            } header: {
                Text((source?.isImage == true ? "Obraz NTFS" : "Pliki") + " · " + String(items.count)).font(.headline).foregroundStyle(Ink.detail)
            }
            .listRowBackground(Ink.panel)
        }
        .explorerSurface()
        .navigationTitle(stack.last?.name ?? "Pliki")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query,prompt: "Szukaj w folderze")
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button {
                    if stack.count > 1, let source { load(source,Array(stack.dropLast())) }
                    else { closeSource() }
                } label: {
                    Image(systemName: stack.count > 1 ? "chevron.left" : "xmark")
                }.accessibilityLabel(stack.count > 1 ? "Wstecz" : "Zamknij")
            }
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button("Odśwież",systemImage: "arrow.clockwise") {
                        if let source { load(source,stack) }
                    }
                    Picker("Sortowanie",selection: $order) {
                        ForEach(Order.allCases,id: \.self) { Text($0.rawValue).tag($0) }
                    }
                    Button("Zmień folder", systemImage: "folder") { panel = .folders }
                    Button("Otwórz obraz NTFS", systemImage: "opticaldisc") { panel = .images }
                    Button("Zamknij źródło",systemImage: "xmark") { closeSource() }
                } label: { Image(systemName: "ellipsis.circle") }
            }
        }
    }

    private var about: some View {
        NavigationStack {
            List {
                Section("USB File Explorer 0.2.1") {
                    Text("Autor: Astiula/Kondar")
                    Text("Wersja na iPhone’a i iPada korzysta z bibliotek systemowych Apple.")
                }
                .listRowBackground(Ink.panel)
                Section("Dyski USB") {
                    Text("Możesz otwierać foldery widoczne w aplikacji Pliki. Jeśli dysk się nie pojawia, sprawdź zasilanie, adapter i format partycji.")
                    Text("Czytnik NTFS działa na surowych obrazach dysku lub partycji, tylko do odczytu. Nie montuje fizycznych dysków NTFS.")
                }
                .listRowBackground(Ink.panel)
                Section("Kopiowanie") {
                    Text("Dotknij pliku, aby zobaczyć podgląd. Przycisk ze strzałką w dół pozwala zapisać kopię w wybranym folderze. Potrzebne jest miejsce na kopię tymczasową.")
                }
                .listRowBackground(Ink.panel)
            }
            .explorerSurface()
            .navigationTitle("O programie")
            .toolbar { Button("Gotowe") { panel = nil } }
        }
    }

    private func closeSource() {
        source = nil
        stack = []
        entries = []
        query = ""
        notice = nil
    }

    private func clearCopy() {
        if let staged { Source.discard(staged) }
        staged = nil
    }

    private func load(_ new: Source, _ path: [Entry]) {
        guard busy == nil, let directory = path.last else { return }
        busy = "Wczytywanie…"
        notice = nil
        let job = Task.detached(priority: .userInitiated) { try new.list(directory) }
        cancel = { job.cancel() }
        Task { @MainActor in
            defer { busy = nil; cancel = nil }
            do {
                let result = try await job.value
                guard !job.isCancelled else { return }
                source = new
                stack = path
                entries = result
                query = ""
            } catch {
                if !job.isCancelled { self.error = error.localizedDescription }
            }
        }
    }

    private func prepare(_ item: Entry, save: Bool) {
        guard busy == nil, let source else { return }
        busy = "Przygotowywanie kopii…"
        notice = nil
        let job = Task.detached(priority: .userInitiated) { try source.stage(item) }
        cancel = { job.cancel() }
        Task { @MainActor in
            defer { busy = nil; cancel = nil }
            do {
                let file = try await job.value
                if job.isCancelled { Source.discard(file); return }
                staged = file
                if save { panel = .save(file) }
                else { preview = file }
            } catch {
                if !job.isCancelled { self.error = error.localizedDescription }
            }
        }
    }
}
