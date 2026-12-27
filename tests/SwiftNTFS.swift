import Foundation

// Exercise the exact Foundation reader shipped on iPhone/iPad against an independent formatter.
@main
struct NTFSChecks {
    struct Failed: Error { let message: String }
    static func check(_ actual: Bool, _ why: String) throws {
        if !actual { throw Failed(message: why) }
    }

    static func validate(_ name: String, _ files: [(String,String)]) throws {
        let image = try DiskImage(URL(fileURLWithPath: name))
        let volumes = try image.volumes()
        try check(volumes.count == 1, "Missing NTFS volume")
        let fs = try NTFS(image,volumes[0])
        let children = try fs.list(.root)
        for (path,expected) in files {
            guard let item = children.first(where: { $0.name == path && !$0.directory }) else {
                throw Failed(message: "Missing " + path)
            }
            let copy = URL(fileURLWithPath: UUID().uuidString)
            defer { try? FileManager.default.removeItem(at: copy) }
            try check(FileManager.default.createFile(atPath: copy.path,contents: nil), "Temporary file")
            let output = try FileHandle(forWritingTo: copy)
            try fs.copy(item,into: output)
            try output.close()
            let reference = try Data(contentsOf: URL(fileURLWithPath: expected))
            try check(Data(contentsOf: copy) == reference, "Wrong bytes for " + path)
            print("PASS",name,path,reference.count)
        }
    }

    static func main() throws {
        for name in ["raw","mbr","gpt"] {
            try validate(name,[("Żółć.txt","small"),("large.bin","large")])
        }
        try validate("formatted.ntfs",[("hello.txt","small"),("large.bin","large"),("empty","empty")])
        for name in ["bad-usa","bad-gpt","fat12"] {
            do {
                try validate(name,[])
                throw Failed(message: "Accepted corrupt or unsupported image " + name)
            } catch is ReadError { print("PASS rejected",name) }
        }
    }
}
