import Foundation

func check(_ value: Bool, _ why: String) throws {
    if !value { throw NSError(domain: why,code: 1) }
}
func url(_ file: String) -> URL {
    URL(fileURLWithPath: FileManager.default.currentDirectoryPath).appendingPathComponent(file)
}
func compare(_ source: Source, _ list: [Entry], _ name: String, _ match: String) throws {
    guard let entry = list.first(where: { $0.name == name }) else { throw ReadError.invalid }
    let copy = try source.stage(entry)
    defer { Source.discard(copy) }
    try check(Data(contentsOf: copy) == Data(contentsOf: url(match)),name)
    print("PASS",source.url.lastPathComponent,name)
}

for name in ["raw","mbr","gpt"] {
    let source = Source(url: url(name), isImage: true)
    let partitions = try source.list(source.root)
    try check(partitions.count == 1, "Volume count")
    let list = try source.list(partitions[0])
    try compare(source,list,"Żółć.txt","small")
    try compare(source,list,"large.bin","large")
}
for name in ["bad-usa","bad-gpt","fat12"] {
    let source = Source(url: url(name), isImage: true)
    do {
        let partitions = try source.list(source.root)
        for partition in partitions { _ = try source.list(partition) }
        throw NSError(domain: "Invalid image accepted",code: 2)
    } catch is ReadError { print("PASS rejected",name) }
}

let fm = FileManager.default
let folder = url("files")
try fm.createDirectory(at: folder,withIntermediateDirectories: false)
try fm.copyItem(at: url("small"),to: folder.appendingPathComponent("abc.txt"))
try fm.createSymbolicLink(at: folder.appendingPathComponent("link"),withDestinationURL: url("large"))
let source = Source(url: folder,isImage: false)
let entries = try source.list(source.root)
try check(entries.count == 1,"Symbolic link")
try compare(source,entries,"abc.txt","small")
let unsafe = Entry(name: "../test",location: .file(url("large")),directory: false)
do {
    _ = try source.stage(unsafe)
    throw NSError(domain: "Unsafe filename accepted",code: 3)
} catch ReadError.name { print("PASS rejected unsafe filename") }
