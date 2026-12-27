import Foundation

enum ReadError: String, LocalizedError {
    case invalid = "Niepełny lub uszkodzony obraz dysku."
    case unsupported = "Brak obsługiwanej partycji NTFS. Wybierz surowy obraz dysku lub partycji."
    case attribute = "Nie można odczytać tego atrybutu NTFS. Kompresja, szyfrowanie i dodatkowe rekordy MFT nie są obsługiwane."
    case name = "Nieprawidłowa nazwa pliku."
    case limit = "Przekroczono limit rozmiaru katalogu lub liczby fragmentów."
    var errorDescription: String? { rawValue }
}

private func require(_ condition: Bool) throws {
    if !condition { throw ReadError.invalid }
}

private func product(_ a: Int, _ b: Int) throws -> Int {
    let (value, overflow) = a.multipliedReportingOverflow(by: b)
    try require(!overflow && value >= 0)
    return value
}

private extension Data {
    // All buffers below have zero-based indices.
    func number(_ p: Int, _ width: Int, signed: Bool = false) throws -> Int {
        try require((1...8).contains(width) && p >= 0 && p <= count - width)
        var v = signed && self[p + width - 1] >= 128 ? -1 : 0
        for i in (p..<(p + width)).reversed() { v = (v << 8) | Int(self[i]) }
        return v
    }

    func text(_ p: Int, _ n: Int, _ encoding: String.Encoding = .utf16LittleEndian) throws -> String {
        try require(p >= 0 && n >= 0 && p <= count - n)
        guard let value = String(data: subdata(in: p..<(p+n)), encoding: encoding) else { throw ReadError.invalid }
        return value
    }

    func crc() -> Int {
        var c = 0xffffffff
        for byte in self {
            c ^= Int(byte)
            for _ in 0..<8 { c = (c >> 1) ^ ((c & 1) == 1 ? 0xedb88320 : 0) }
        }
        return c ^ 0xffffffff
    }
}

struct Volume: Hashable {
    let number: Int
    let start: Int
    let length: Int
}

struct NTItem: Hashable {
    let name: String
    let ref: Int
    let directory: Bool
    let size: Int
    static let root = NTItem(name: "/", ref: 5, directory: true, size: 0)
}

// Handles are confined to one coordinated read. No block writes or mounting.
final class DiskImage {
    let file: FileHandle
    let length: Int

    init(_ url: URL) throws {
        file = try FileHandle(forReadingFrom: url)
        guard let size = Int(exactly: try file.seekToEnd()) else { throw ReadError.invalid }
        length = size
    }

    deinit { try? file.close() }

    func read(_ pos: Int, _ n: Int) throws -> Data {
        try Task.checkCancellation()
        try require(n >= 0 && n <= 4194304 && pos >= 0 && pos <= length - n)
        if n == 0 { return Data() }
        try file.seek(toOffset: UInt64(pos))
        guard let b = try file.read(upToCount: n), b.count == n else { throw ReadError.invalid }
        return b
    }

    func volumes() throws -> [Volume] {
        let first = try read(0, 512)
        if first.subdata(in: 3..<11) == Data("NTFS    ".utf8) {
            return [Volume(number: 1, start: 0, length: length)]
        }
        guard try first.number(510, 2) == 0xaa55 else { throw ReadError.unsupported }
        var result: [Volume] = []
        func add(_ i: Int, _ start: Int, _ count: Int, _ unit: Int) throws {
            try require(start > 0 && count > 0 && start <= length / unit - count)
            let pos = start * unit
            if try read(pos + 3, 8) == Data("NTFS    ".utf8) {
                result.append(Volume(number: i+1, start: pos, length: count*unit))
            }
        }
        if (0..<4).contains(where: { first[450 + 16*$0] == 0xee }) {
            var found = false
            for unit in [512,4096] where length >= unit*2 {
                var h = try read(unit, unit)
                guard h.starts(with: "EFI PART".utf8) else { continue }
                let n = try h.number(12,4), crc = try h.number(16,4)
                h.replaceSubrange(16..<20, with: [0,0,0,0])
                try require(n >= 92 && n <= unit && h.subdata(in: 0..<n).crc() == crc)
                let sector = try h.number(72,8), count = try h.number(80,4), size = try h.number(84,4)
                try require(sector >= 2 && count <= 4096 && (128...1024).contains(size))
                let table = try read(product(sector,unit),count*size)
                try require(table.crc() == h.number(88,4))
                let low = try h.number(40,8), high = try h.number(48,8)
                for i in 0..<count {
                    let p = i*size
                    if table[p..<(p+16)].allSatisfy({ $0 == 0 }) { continue }
                    let a = try table.number(p+32,8), z = try table.number(p+40,8)
                    try require(a > 0 && a >= low && z >= a && z <= high && z < length / unit)
                    try add(i,a,z-a+1,unit)
                }
                found = true
                break
            }
            try require(found)
        } else {
            for i in 0..<4 {
                let p = 446+i*16
                if [0,5,15,133].contains(first[p+4]) { continue }
                try add(i,first.number(p+8,4),first.number(p+12,4),512)
            }
        }
        guard !result.isEmpty else { throw ReadError.unsupported }
        return result
    }
}

final class NTFS {
    private struct Run {
        let start: Int
        let end: Int
        let offset: Int?
    }
    private struct Stream {
        let size: Int
        let valid: Int
        let data: Data?
        let runs: [Run]
    }

    private let image: DiskImage
    private let volume: Volume
    private let cluster: Int
    private let recordSize: Int
    private var mft: Stream?

    init(_ image: DiskImage, _ volume: Volume) throws {
        self.image = image
        self.volume = volume
        try require(volume.start >= 0 && volume.length >= 512 && volume.start <= image.length - volume.length)
        let boot = try image.read(volume.start,512)
        try require(boot.text(3,8,.ascii) == "NTFS    ")
        let sector = try boot.number(11,2), blocks = Int(boot[13])
        try require([512,1024,2048,4096].contains(sector) && blocks.nonzeroBitCount == 1)
        cluster = sector*blocks
        let shift = Int(Int8(bitPattern: boot[64]))
        try require((-16...64).contains(shift))
        recordSize = shift < 0 ? (1 << (-shift)) : shift*cluster
        try require((512...65536).contains(recordSize) && recordSize.nonzeroBitCount == 1)
        let offset = try product(boot.number(48,8),cluster)
        let first = try fixed(read(offset,recordSize),"FILE")
        mft = try attribute(first,0x80)
    }

    private func read(_ p: Int, _ n: Int) throws -> Data {
        try require(p >= 0 && n >= 0 && p <= volume.length-n)
        return try image.read(volume.start+p,n)
    }

    // Restore sector tails only if every update-sequence word matches.
    private func fixed(_ bytes: Data, _ magic: String) throws -> Data {
        var b = bytes
        let p = try b.number(4,2), n = try b.number(6,2)-1
        try require(b.starts(with: magic.utf8) && n > 0 && p >= 8 && p+2*n+2 <= b.count)
        let stride = b.count/n, marker = try b.number(p,2)
        try require(stride*n == b.count && [512,1024,2048,4096].contains(stride))
        for i in 1...n {
            let at = i*stride-2
            try require(b.number(at,2) == marker)
            b[at] = b[p+2*i]
            b[at+1] = b[p+2*i+1]
        }
        return b
    }

    private func attribute(_ record: Data, _ type: Int, _ name: String = "") throws -> Stream {
        let end = try record.number(24,4)
        var p = try record.number(20,2)
        try require(end <= record.count && p >= 40)
        while p+8 <= end {
            let id = try record.number(p,4)
            if id == 0xffffffff { break }
            let len = try record.number(p+4,4)
            try require(len >= 24 && len <= end-p)
            if id == type {
                let a = record.subdata(in: p..<(p+len))
                let label = try a.text(a.number(10,2),Int(a[9])*2)
                if label == name {
                    guard try a.number(12,2) & 0x40ff == 0 else { throw ReadError.attribute }
                    if a[8] == 0 {
                        let size = try a.number(16,4), off = try a.number(20,2)
                        try require(off >= 24 && size <= len-off)
                        return Stream(size: size,valid: size,data: a.subdata(in: off..<(off+size)),runs: [])
                    }
                    return try nonresident(a)
                }
            }
            p += len
        }
        throw ReadError.attribute
    }

    private func nonresident(_ b: Data) throws -> Stream {
        try require(b.number(16,8) == 0)
        let size = try b.number(48,8), valid = try b.number(56,8)
        var p = try b.number(32,2), lcn = 0, mapped = 0
        try require(p >= 64 && valid >= 0 && valid <= size)
        var runs: [Run] = []
        while p < b.count && b[p] != 0 {
            let n = Int(b[p] & 15), d = Int(b[p] >> 4)
            p += 1
            let count = try b.number(p,n)
            p += n
            try require(count > 0)
            let bytes = try product(count,cluster)
            var offset: Int?
            if d > 0 {
                let delta = try b.number(p,d,signed: true)
                let (next, overflow) = lcn.addingReportingOverflow(delta)
                try require(!overflow && next >= 0 && next <= volume.length/cluster-count)
                lcn = next
                offset = lcn*cluster
            }
            try require(mapped <= Int.max-bytes)
            runs.append(Run(start: mapped,end: mapped+bytes,offset: offset))
            mapped += bytes
            p += d
        }
        try require(p < b.count)
        return Stream(size: size,valid: valid,data: nil,runs: runs)
    }

    private func bytes(_ stream: Stream, _ pos: Int, _ n: Int) throws -> Data {
        try require(n >= 0 && n <= 1048576 && pos >= 0 && pos <= stream.size-n)
        if let data = stream.data { return data.subdata(in: pos..<(pos+n)) }
        var output = Data(count: n), cursor = pos
        let end = min(stream.valid,pos+n)
        var index = 0
        while cursor < end {
            while index < stream.runs.count && stream.runs[index].end <= cursor { index += 1 }
            guard index < stream.runs.count else { throw ReadError.attribute }
            let run = stream.runs[index]
            let count = min(end,run.end)-cursor
            if let offset = run.offset {
                let chunk = try read(offset+(cursor-run.start),count)
                output.replaceSubrange((cursor-pos)..<(cursor-pos+count),with: chunk)
            }
            cursor += count
        }
        return output
    }

    private func record(_ item: NTItem) throws -> Data {
        guard let mft else { throw ReadError.invalid }
        let offset = try product(item.ref & 0xffffffffffff,recordSize)
        let b = try fixed(bytes(mft,offset,recordSize),"FILE")
        let seq = (item.ref >> 48) & 0xffff
        let actual = try b.number(16,2)
        try require(seq == 0 || seq == actual)
        try require(b.number(22,2) & 3 == (item.directory ? 3 : 1))
        return b
    }

    private func index(_ b: Data, _ base: Int, _ files: inout [NTItem]) throws {
        var p = try base + b.number(base,4)
        let end = try base + b.number(base+4,4)
        try require(p >= base+16 && end <= b.count)
        while p+16 <= end {
            if b[p+12] & 2 != 0 { return }
            let len = try b.number(p+8,2), key = try b.number(p+10,2)
            try require(len <= end-p && key >= 66 && key <= len-16)
            let ref = try b.number(p,8), k = p+16, chars = Int(b[k+64])
            try require(66+2*chars <= key)
            if ref & 0xffffffffffff >= 16 && b[k+65] != 2 {
                let name = try b.text(k+66,2*chars)
                let folder = try b.number(k+56,4) & 0x10000000 != 0
                let size = try b.number(k+48,8)
                files.append(NTItem(name: name,ref: ref,directory: folder,size: size))
                if files.count > 100000 { throw ReadError.limit }
            }
            p += len
        }
        throw ReadError.invalid
    }

    func list(_ folder: NTItem) throws -> [NTItem] {
        let directory = try record(folder)
        let root = try attribute(directory,0x90,"$I30")
        let top = try bytes(root,0,root.size)
        var items: [NTItem] = []
        try index(top,16,&items)
        if top[28] & 1 != 0 {
            let block = try top.number(8,4)
            try require((512...65536).contains(block) && block.nonzeroBitCount == 1)
            let nodes = try attribute(directory,0xa0,"$I30")
            let bitmap = try attribute(directory,0xb0,"$I30")
            let count = nodes.size/block
            try require(count <= 65536 && nodes.size % block == 0)
            let used = try bytes(bitmap,0,(count+7)/8)
            for i in 0..<count where used[i/8] & (1 << (i%8)) != 0 {
                let node = try fixed(bytes(nodes,i*block,block),"INDX")
                try index(node,24,&items)
            }
        }
        return items
    }

    func copy(_ file: NTItem, into output: FileHandle) throws {
        let stream = try attribute(record(file),0x80)
        var pos = 0
        while pos < stream.size {
            try Task.checkCancellation()
            let n = min(1048576,stream.size-pos)
            try output.write(contentsOf: bytes(stream,pos,n))
            pos += n
        }
    }
}
