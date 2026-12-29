package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;
import static pl.usbexplorer.Disk.*;

final class Fat extends Tree {
    private final boolean ex;
    private final int bits, cluster;
    private final long fat, fatSize, data, count, fixedRoot;

    Fat(Disk d, byte[] b) throws IOException {
        super(d);
        ex=has(b,3,"EXFAT   ");
        if (ex) check(u8(b,108)>=9 && u8(b,108)<=12 && u8(b,109)<=25-u8(b,108));
        int sector=ex?1<<b[108]:u16(b,11);
        cluster=sector*(ex?1<<b[109]:u8(b,13));
        check(power(sector) && sector>=512 && sector<=4096 && power(cluster));
        if (ex) {
            type="exFAT";
            bits=32;
            fatSize=u32(b,84)*sector;
            fat=u32(b,80)*sector+(u16(b,106)&1)*fatSize;
            data=u32(b,88)*sector;
            count=u32(b,92);
            fixedRoot=0;
            root=new Entry("/",true,u32(b,96),0);
        } else {
            fat=(long)u16(b,14)*sector;
            fatSize=(u16(b,22)==0?u32(b,36):u16(b,22))*sector;
            fixedRoot=fat+fatSize*u8(b,16);
            long bytes=u16(b,17)*32L;
            data=fixedRoot+((bytes+sector-1)/sector)*sector;
            long total=(u16(b,19)==0?u32(b,32):u16(b,19))*sector;
            count=(total-data)/cluster;
            bits=count<4085?12:count<65525?16:32;
            type="FAT"+bits;
            root=new Entry("/",true,bits==32?u32(b,44):0,bytes);
        }
        check(fat>0 && fatSize>0 && fat+fatSize<=data && data<=d.length &&
              count>0 && count<=(d.length-data)/cluster && (count+2)*bits<=fatSize*8);
    }

    private final class Cursor {
        private long pageStart;
        private byte[] page=new byte[0];

        private long next(long id) throws IOException {
            long offset=id*bits/8;
            int width=bits==32?4:2;
            check(offset<=fatSize-width);
            if (offset<pageStart || offset+width>pageStart+page.length) {
                // FAT12 entries can cross a page boundary. Keep both bytes together.
                long start=offset-offset%4096;
                if (offset+width>start+4096) start=offset;
                page=disk.read(fat+start,(int)Math.min(4096,fatSize-start));
                pageStart=start;
            }
            int index=(int)(offset-pageStart);
            long value=bits==32?u32(page,index):u16(page,index);
            if (bits==12) value=(value>>((id&1)*4))&4095;
            if (bits==32 && !ex) value&=0xfffffff;
            long end=ex?0xfffffff8L:bits==32?0xffffff8:bits==16?0xfff8:0xff8;
            return value>=end?-1:value;
        }


        long id, position, anchor, span=1, steps;
        final Entry entry;
        Cursor(Entry e) {
            entry=e;
            anchor=id=e.id;
        }
        // Walk only allocation entries when seeking. Do not fetch skipped file data.
        private boolean advance() throws IOException {
            if (position>0 && position%cluster==0) {
                id=entry.contiguous?id+1:next(id);
                if (id==-1) return false;
                check(id!=anchor);
                if (++steps==span) {
                    anchor=id;
                    steps=0;
                    span*=2;
                }
            }
            check(id>=2 && id<count+2 && position/cluster<count);
            return true;
        }

        void seek(long offset) throws IOException {
            if (position==offset) return;
            if (position>offset) {
                anchor=id=entry.id;
                steps=position=0;
                span=1;
            }
            while (position<offset) {
                check(advance());
                position+=Math.min(offset-position,cluster-position%cluster);
            }
        }

        byte[] read(int limit) throws IOException {
            if (!advance()) return null;
            long within=position%cluster;
            int n=(int)Math.min(limit,cluster-within);
            int valid=(int)Math.max(0,Math.min(n,entry.initialized-position));
            if (entry.directory && entry.size==0) valid=n;
            long offset=data+(id-2)*cluster+within;
            byte[] b=valid==0?new byte[n]:disk.read(offset,valid);
            position+=n;
            return valid==n?b:Arrays.copyOf(b,n);
        }
    }

    private static final int[] LFN={1,3,5,7,9,14,16,18,20,22,24,28,30};

    private final class Parser {
        final List<Entry> files=new ArrayList<>();
        final StringBuilder name=new StringBuilder();
        int remaining, checksum, flags, chars;
        Entry stream;
        boolean parse(byte[] b, int p) throws IOException {
            int marker=u8(b,p);
            if (marker==0) return false;
            if (ex) {
                if (marker==0x85) {
                    flags=u16(b,p+4);
                    remaining=u8(b,p+1);
                    stream=null;
                    name.setLength(0);
                } else if (remaining>0 && marker==0xc0) {
                    remaining--;
                    chars=u8(b,p+3);
                    stream=new Entry("",(flags&16)!=0,u32(b,p+20),u64(b,p+24));
                    stream.contiguous=(b[p+1]&2)!=0;
                    stream.initialized=u64(b,p+8);
                    check(stream.initialized>=0 && stream.initialized<=stream.size && stream.size<=disk.length);
                } else if (remaining>0 && marker==0xc1 && stream!=null) {
                    name.append(new String(b,p+2,30,UTF_16LE));
                    if (--remaining==0) {
                        check(chars>0 && chars<=name.length());
                        Entry e=new Entry(name.substring(0,chars),stream.directory,stream.id,stream.size);
                        e.contiguous=stream.contiguous;
                        e.initialized=stream.initialized;
                        files.add(e);
                    }
                } else remaining=0;
            } else if (marker==229) {
                name.setLength(0);
            } else if (b[p+11]==15) {
                if ((marker&64)!=0) {
                    remaining=marker&31;
                    checksum=u8(b,p+13);
                    name.setLength(0);
                }
                if (remaining>0 && remaining<=20 && (marker&31)==remaining && checksum==u8(b,p+13)) {
                    remaining--;
                    StringBuilder part=new StringBuilder();
                    for (int i:LFN) {
                        int c=u16(b,p+i);
                        if (c==0 || c==65535) break;
                        part.append((char)c);
                    }
                    name.insert(0,part);
                } else name.setLength(0);
            } else {
                if ((b[p+11]&8)==0 && marker!='.') {
                    int sum=0;
                    for (int i=0;i<11;i++) sum=(((sum&1)<<7)+(sum>>1)+u8(b,p+i))&255;
                    String base=new String(b,p,8,ISO_8859_1).trim();
                    String ext=new String(b,p+8,3,ISO_8859_1).trim();
                    String label=remaining==0 && checksum==sum && name.length()>0 ?
                            name.toString():base+(ext.isEmpty()?"":"."+ext);
                    long id=u16(b,p+26)+(bits==32?(long)u16(b,p+20)<<16:0);
                    files.add(new Entry(label,(b[p+11]&16)!=0,id,u32(b,p+28)));
                }
                name.setLength(0);
            }
            check(files.size()<=100000);
            return true;
        }
    }

    List<Entry> list(Entry dir) throws IOException {
        Cursor c=new Cursor(dir);
        Parser parser=new Parser();
        boolean fixed=dir==root && bits!=32;
        for (long pos=0; dir.size==0 || pos<dir.size;) {
            check(pos<67108864);
            int n=dir.size==0?65536:(int)Math.min(dir.size-pos,65536);
            byte[] b=fixed?disk.read(fixedRoot+pos,n):c.read(n);
            if (b==null) break;
            for (int p=0; p+32<=b.length; p+=32)
                if (!parser.parse(b,p)) return parser.files;
            pos+=b.length;
        }
        return parser.files;
    }

    OpenFile open(Entry file) throws IOException {
        Cursor c=new Cursor(file);
        check(file.size>=0 && file.size<=disk.length);
        if (file.contiguous && file.size>0) {
            check(file.id>=2 && file.id<count+2 && file.size<=(count+2-file.id)*cluster);
            long start=data+(file.id-2)*cluster;
            return new OpenFile(file.size,(pos,n)->{
                int valid=(int)Math.max(0,Math.min(n,file.initialized-pos));
                if (valid==0) return new byte[n];
                byte[] bytes=disk.read(start+pos,valid);
                return valid==n?bytes:Arrays.copyOf(bytes,n);
            });
        }
        return new OpenFile(file.size,(pos,n)->{
            c.seek(pos);
            byte[] data=new byte[n];
            for (int done=0;done<n;) {
                byte[] chunk=c.read(n-done);
                check(chunk!=null && chunk.length>0);
                System.arraycopy(chunk,0,data,done,chunk.length);
                done+=chunk.length;
            }
            return data;
        });
    }
}
