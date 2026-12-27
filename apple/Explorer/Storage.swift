import Foundation

enum Location: Hashable {
    case file(URL)
    case partitions
    case image(Volume, NTItem)
}

struct Entry: Identifiable, Hashable {
    let id = UUID()
    let name: String
    let location: Location
    let directory: Bool
    var size: Int? = nil
    var modified: Date? = nil

    var description: String {
        if directory { return "Folder" }
        guard let size, size >= 0 else { return "Plik" }
        return ByteCountFormatter.string(fromByteCount: Int64(size), countStyle: .file)
    }
}

struct Source: Hashable {
    let url: URL
    let isImage: Bool

    var root: Entry {
        Entry(name: url.lastPathComponent, location: isImage ? .partitions : .file(url), directory: true)
    }

    // Keep permission open for a single operation, including all image reads.
    private func access<T>(_ item: Entry, _ body: (URL) throws -> T) throws -> T {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let target: URL
        if case .file(let child) = item.location { target = child } else { target = url }
        let coordinator = NSFileCoordinator()
        var coordinationError: NSError?
        var result: Result<T, Error>?
        coordinator.coordinate(readingItemAt: target, options: [], error: &coordinationError) { local in
            result = Result {
                try Task.checkCancellation()
                return try body(local)
            }
        }
        if let coordinationError { throw coordinationError }
        guard let result else { throw CocoaError(.fileReadUnknown) }
        return try result.get()
    }

    func list(_ entry: Entry) throws -> [Entry] {
        try access(entry) { local in
            switch entry.location {
            case .file:
                let keys: Set<URLResourceKey> = [.isDirectoryKey, .isRegularFileKey,
                    .isSymbolicLinkKey, .fileSizeKey, .contentModificationDateKey]
                let contents = try FileManager.default.contentsOfDirectory(at: local,
                    includingPropertiesForKeys: Array(keys), options: [.skipsHiddenFiles])
                return try contents.compactMap { child in
                    try Task.checkCancellation()
                    let values = try child.resourceValues(forKeys: keys)
                    guard values.isSymbolicLink != true,
                          values.isDirectory == true || values.isRegularFile == true else { return nil }
                    return Entry(name: child.lastPathComponent, location: .file(child),
                        directory: values.isDirectory == true, size: values.fileSize,
                        modified: values.contentModificationDate)
                }
            case .partitions:
                return try DiskImage(local).volumes().map { volume in
                    Entry(name: "Partycja \(volume.number) · NTFS", location: .image(volume, .root),
                          directory: true, size: volume.length)
                }
            case .image(let volume, let folder):
                return try NTFS(DiskImage(local), volume).list(folder).map { file in
                    Entry(name: file.name, location: .image(volume, file),
                          directory: file.directory, size: file.size)
                }
            }
        }
    }

    // Only export a complete copy. Never use a disk-supplied path as a destination.
    func stage(_ entry: Entry) throws -> URL {
        let name = entry.name
        guard !entry.directory, !["", ".", ".."].contains(name),
              !name.contains("/"), !name.contains("\0") else { throw ReadError.name }
        let fm = FileManager.default
        let folder = fm.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let file = folder.appendingPathComponent(name, isDirectory: false)
        try fm.createDirectory(at: folder, withIntermediateDirectories: false)
        do {
            try access(entry) { local in
                guard fm.createFile(atPath: file.path, contents: nil) else { throw CocoaError(.fileWriteUnknown) }
                let output = try FileHandle(forWritingTo: file)
                do {
                    switch entry.location {
                    case .file:
                        let values = try local.resourceValues(forKeys: [.isRegularFileKey,.isSymbolicLinkKey])
                        guard values.isRegularFile == true, values.isSymbolicLink != true else { throw ReadError.invalid }
                        let input = try FileHandle(forReadingFrom: local)
                        defer { try? input.close() }
                        var copied = 0
                        while let data = try input.read(upToCount: 1048576), !data.isEmpty {
                            try Task.checkCancellation()
                            try output.write(contentsOf: data)
                            copied += data.count
                        }
                        if let size = entry.size, size != copied { throw ReadError.invalid }
                    case .image(let volume, let item):
                        try NTFS(DiskImage(local),volume).copy(item,into: output)
                    case .partitions:
                        throw ReadError.invalid
                    }
                    try Task.checkCancellation()
                    try output.close()
                } catch {
                    try? output.close()
                    throw error
                }
            }
            return file
        } catch {
            try? fm.removeItem(at: folder)
            throw error
        }
    }

    static func discard(_ staged: URL) {
        let parent = staged.deletingLastPathComponent()
        guard UUID(uuidString: parent.lastPathComponent) != nil,
              parent.deletingLastPathComponent().standardizedFileURL.path ==
              FileManager.default.temporaryDirectory.standardizedFileURL.path else { return }
        try? FileManager.default.removeItem(at: parent)
    }
}
