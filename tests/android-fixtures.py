from pathlib import Path
from struct import pack_into

# EBR links refer to the extended partition base. Data starts relative to its EBR.
data = Path('raw').read_bytes()
sectors = len(data) // 512
image = bytearray((sectors + 160) * 512)
def entry(lba, slot, kind, start, count):
    pos = lba * 512
    image[pos+510:pos+512] = b'\x55\xaa'
    pack_into('<B3xII', image, pos + 450 + 16 * slot, kind, start, count)
entry(0, 0, 15, 32, sectors+96)
entry(32, 0, 7, 1, 16)
entry(32, 1, 5, 64, sectors+32)
entry(96, 0, 7, 32, sectors)
image[128*512:(128+sectors)*512] = data
Path('extended').write_bytes(image)
entry(96, 0, 7, 32, sectors+1)
Path('bad-range').write_bytes(image)
entry(96, 0, 7, 32, sectors)
entry(96, 1, 15, 64, sectors+32)
Path('bad-loop').write_bytes(image)

# Same payload, but traverse the exFAT allocation table rather than NoFatChain.
image = bytearray(Path('exfat').read_bytes())
image[32*512+33] = 1
for i in range(3,260):
    pack_into('<I', image, 24*512+i*4, i+1 if i<259 else 0xffffffff)
Path('exfat-chain').write_bytes(image)
