"""Create small deterministic volume fixtures. No loop devices or mount privileges."""
from pathlib import Path
from struct import pack_into
import zlib

def put(buf, offset, fmt, *values):
    pack_into("<"+fmt, buf, offset, *values)

def wrap(data):
    for gpt in [False, True]:
        image = bytearray(len(data)+512*128)
        image[64*512:64*512+len(data)] = data
        image[510:512] = b"\x55\xaa"
        image[450] = 238 if gpt else 7
        put(image,454,"II",64,len(data)//512)
        if gpt:
            end = 63+len(data)//512
            put(image,1024,"QQQQQQ",1,0,2,0,64,end)
            put(image,512,"8sIIIIQQQQ", b"EFI PART",65536,92,0,0,1,end+64,34,end)
            put(image,584,"QIII",2,128,128,zlib.crc32(image[1024:1024+16384]))
            put(image,528,"I",zlib.crc32(image[512:604]))
            Path("gpt").write_bytes(image)
            image[1024] ^= 1
            Path("bad-gpt").write_bytes(image)
        else:
            Path("mbr").write_bytes(image)

small=b"Astiula/Kondar\n"
large=bytes((i+i//509)%256 for i in range(131328))
Path("small").write_bytes(small)
Path("large").write_bytes(large)

# NTFS with a nonresident MFT, resident INDEX_ROOT and DATA, and a fragmented file.
nt=bytearray(1024*512)
nt[3:11]=b"NTFS    "
put(nt,11,"HB",512,1)
put(nt,48,"Q",4)
put(nt,64,"b",-10)
def attr(kind,data,name="",size=None):
    raw=name.encode("utf-16le")
    base=24 if size is None else 64
    off=base+len(raw)
    a=bytearray((off+len(data)+7)//8*8)
    put(a,0,"IIBBH",kind,len(a),int(size is not None),len(name),base)
    if size is None:
        put(a,16,"IH",len(data),off)
    else:
        put(a,24,"QH",(size-1)//512,off)
        put(a,40,"QQQ",(size+511)//512*512,size,size)
    a[base:off]=raw
    a[off:off+len(data)]=data
    return a

def record(number,attrs):
    b=bytearray(1024)
    put(b,0,"4sHH",b"FILE",48,3)
    put(b,16,"HHHHI",1,1,56,3 if number==5 else 1,64+len(attrs))
    b[56:56+len(attrs)]=attrs
    put(b,56+len(attrs),"I",0xffffffff)
    put(b,48,"HHH",11,*[int.from_bytes(b[i:i+2],"little") for i in [510,1022]])
    for p in (510,1022):
        put(b,p,"H",11)
    start=2048+number*1024
    nt[start:start+1024]=b

record(0,attr(128,bytes([17,64,4,0]),size=32768))
idx=bytearray(32)
for number,name in [(16,"Żółć.txt"),(17,"large.bin")]:
    raw=name.encode("utf-16le")
    item=bytearray((82+len(raw)+7)//8*8)
    put(item,0,"QHH",number+(1<<48),len(item),66+len(raw))
    put(item,80,"BB",len(name),1)
    item[82:82+len(raw)]=raw
    idx+=item
idx+=bytearray(16)
put(idx,len(idx)-8,"HHH",16,0,2)
put(idx,16,"III",16,len(idx)-16,len(idx)-16)
record(5,attr(144,idx,"$I30"))
record(16,attr(128,small))
# 128 sectors at LCN 400, then 129 at LCN 100 (signed relative delta).
record(17,attr(128,bytes([33,128,144,1,33,129,212,254,0]),size=len(large)))
nt[400*512:528*512]=large[:65536]
nt[100*512:100*512+len(large)-65536]=large[65536:]
Path("raw").write_bytes(nt)
wrap(nt)
nt[2048+510]^=1
Path("bad-usa").write_bytes(nt)

ex=bytearray(512*1024)
ex[3:11]=b"EXFAT   "
put(ex,80,"IIIIII",24,8,32,992,2,1)
put(ex,108,"BBB",9,0,1)
p=32*512
put(ex,p,"BB",0x85,2)
put(ex,p+32,"BBxB",0xc0,3,9)
put(ex,p+40,"Q",len(large))
put(ex,p+52,"IQ",3,len(large))
put(ex,p+64,"Bx18s",0xc1,"large.bin".encode("utf-16le"))
ex[p+512:p+512+len(large)]=large
Path("exfat").write_bytes(ex)

fat=bytearray(512*128)
fat[0]=235
put(fat,11,"HBHBHHxH",512,1,1,1,16,128,1)
put(fat,1024,"11sB",b"SMALL   TXT",32)
put(fat,1050,"HI",2,len(small))
fat[1536:1536+len(small)]=small
Path("fat12").write_bytes(fat)
