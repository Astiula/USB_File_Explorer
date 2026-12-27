# Filesystem drivers
Project author: Astiula/Kondar

Only libaums FAT32 browsing/export is currently integrated. Candidates below are not shipped drivers.

| Filesystem | Candidate | Constraints |
|---|---|---|
| FAT12/16/32/exFAT | https://elm-chan.org/fsw/ff/ | Permissive source terms; review exFAT patent terms |
| NTFS | https://docs.rs/ntfs/0.4.0/ntfs/ | MIT OR Apache-2.0; read-only integration first |
| ext2/3/4 | https://github.com/gkostka/lwext4 | Mixed GPLv2/BSD; not approved as-is |
| HFS | hfsutils | GPL; not approved |
| HFS+ | https://github.com/0x09/hfsfuse | Read-only; audit exact license and dependencies |
| APFS | libfsapfs | Candidate; license review required |
| ISO9660 | https://github.com/libarchive/libarchive | BSD; image read/create, not in-place filesystem writes |
| UDF | https://github.com/clalancette/pycdlib | LGPL-2.1; not approved |

Integration requires USB block I/O, partition bounds validation, JNI where needed, license notices and disk-image tests. Never enable writes before corruption and disconnect testing. USB permission is granted by Android per device, not by a broad storage permission.
