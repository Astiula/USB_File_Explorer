#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -d "$work" \
    app/src/main/java/pl/usbexplorer/{Disk,Scsi,Ntfs,Fat,Ext,Iso,Udf,Hfs,Apfs}.java tests/ReadTest.java
run() { java -cp "$work" pl.usbexplorer.ReadTest "$@"; }
script="$PWD/tests/fixtures.py"
cd "$work"
python3 "$script"
python3 "$(dirname "$script")/android-fixtures.py"
run
for image in raw mbr gpt extended; do run "$image" NTFS Żółć.txt small large.bin large; done
for image in bad-usa bad-gpt bad-range bad-loop; do
    if run "$image" NTFS 2>error; then exit 1; fi
    grep -q 'java.io.IOException' error
    echo "PASS rejected $image"
done
run fat12 FAT12 small.txt small
run exfat exFAT large.bin large
run exfat-chain exFAT large.bin large
run hfs HFS hello.txt small
run plus HFS+ hello.txt small
run apple APFS hello.txt small
if run broken-apple APFS hello.txt small 2>error; then exit 1; fi
grep -q "java.io.IOException" error
echo "PASS invalid APFS object"
if [[ ${1:-} != --real ]]; then exit; fi

mkdir -p files/folder
cp small files/hello.txt
cp large files/folder/large.bin
truncate -s 64M volume.ntfs
mkntfs -F -Q volume.ntfs >/dev/null
ntfscp -f volume.ntfs small /hello.txt
ntfscp -f volume.ntfs large /large.bin
run volume.ntfs NTFS hello.txt small large.bin large
for format in 12 16 32; do
    case "$format" in
        12) size=1440K ;;
        16) size=32M ;;
        32) size=128M ;;
    esac
    truncate -s "$size" "volume$format"
    mkfs.fat -F "$format" "volume$format"
    mcopy -i "volume$format" -s files/* ::
    run "volume$format" "FAT$format" hello.txt small folder/large.bin large
done
for format in ext2 ext3 ext4; do
    truncate -s 64M "$format"
    "mkfs.$format" -q -F -d files "$format"
    dumpe2fs -h "$format" | grep "Filesystem features"
    run "$format" "$format" hello.txt small folder/large.bin large
done
genisoimage -quiet -J -o test.iso files
run test.iso "ISO 9660" hello.txt small folder/large.bin large
genisoimage -quiet -udf -o test.udf files
run test.udf UDF hello.txt small folder/large.bin large
