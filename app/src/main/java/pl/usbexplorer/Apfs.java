package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static pl.usbexplorer.Disk.*;

// Restricted reader for a single plain APFS volume and ordinary data streams.
final class Apfs extends Tree {
    private static final long ID=0x0fffffffffffffffL, MOD=0xffffffffL;
    private final int block;
    private final long xid, map, tree;
    private final boolean hashed;
    private final LinkedHashMap<Long,byte[]> cache=new LinkedHashMap<>();

    private static boolean verified(byte[] b) {
        long a=0, c=0;
        for (int p=8;p<b.length;p+=4) {
            a=(a+u32(b,p))%MOD;
            c=(c+a)%MOD;
        }
        long lo=MOD-(a+c)%MOD;
        return u32(b,0)==lo && u32(b,4)==MOD-(c+lo)%MOD;
    }

    private byte[] object(long address) throws IOException {
        check(address>0 && address<disk.length/block);
        byte[] b=cache.get(address);
        if (b==null) {
            b=disk.read(address*block,block);
            check(verified(b) && u64(b,16)<=xid);
            if (cache.size()>=64) cache.remove(cache.keySet().iterator().next());
            cache.put(address,b);
        }
        return b;
    }

    Apfs(Disk d,byte[] boot) throws IOException {
        super(d);
        type="APFS";
        block=(int)u32(boot,36);
        check(power(block) && block>=4096 && block<=65536);
        byte[] nx=d.read(0,block);
        check(verified(nx) && u64(nx,40)>0 && u64(nx,40)<=d.length/block);
        long first=u64(nx,112), count=u32(nx,104);
        check(count>0 && count<=8192 && first>0 && first<=d.length/block-count);
        for (long i=0;i<count;i++) {
            byte[] candidate=d.read((first+i)*block,block);
            if (has(candidate,32,"NXSB") && verified(candidate) && u64(candidate,16)>u64(nx,16)
                    && u64(candidate,72)==u64(nx,72) && u64(candidate,80)==u64(nx,80))
                nx=candidate;
        }
        xid=u64(nx,16);
        check(u32(nx,36)==block && u32(nx,180)<=100 && (u64(nx,64)&0x100)==0);
        long volume=0;
        for (int i=0;i<u32(nx,180);i++) {
            long id=u64(nx,184+8*i);
            if (id==0) continue;
            if (volume!=0) throw new IOException("APFS z wieloma woluminami");
            volume=id;
        }
        check(volume!=0);
        byte[] ap=object(resolve(u64(nx,160),volume));
        check(has(ap,32,"APSB") && u64(ap,8)==volume);
        if ((u64(ap,264)&1)==0 || (u64(ap,56)&~11L)!=0)
            throw new IOException("APFS zaszyfrowany lub nieobsługiwany typ woluminu");
        hashed=(u64(ap,56)&9)!=0;
        map=u64(ap,128);
        tree=u64(ap,136);
        root=new Entry("/",true,2,0);
    }

    // Both object maps use physical, fixed-size B-tree keys (object, transaction).
    private long resolve(long omap,long oid) throws IOException {
        byte[] header=object(omap);
        check(u16(header,24)==11);
        long pos=u64(header,48);
        for (int depth=0;depth<12;depth++) {
            byte[] b=object(pos);
            int flags=u16(b,32), n=(int)u32(b,36), toc=56+u16(b,40);
            int keys=toc+u16(b,42), end=block-((flags&1)!=0?40:0);
            check((flags&28)==4 && n>=1 && n<=u16(b,42)/4 && keys<=end);
            int value=-1;
            long selected=0;
            for (int i=0;i<n;i++) {
                int p=toc+i*4,k=keys+u16(b,p);
                check(k+16<=end);
                long id=u64(b,k);
                if (id>oid || (id==oid && u64(b,k+8)>xid)) break;
                selected=id;
                value=end-u16(b,p+2);
            }
            check(value>=keys && value+8<=end);
            if ((flags&2)!=0) {
                check(selected==oid && value+16<=end && (u32(b,value)&13)==0 && u32(b,value+4)==block);
                return u64(b,value+8);
            }
            pos=u64(b,value);
        }
        throw new IOException("Zbyt głęboka mapa APFS");
    }

    private interface Record { void visit(byte[] b,int k,int keyLen,int v,int len) throws IOException; }

    private void scan(long node,long id,int kind,Record visit,Set<Long> seen,int depth) throws IOException {
        check(depth<12 && seen.add(node) && seen.size()<=32768);
        byte[] b=object(resolve(map,node));
        int flags=u16(b,32), n=(int)u32(b,36), toc=56+u16(b,40);
        int keys=toc+u16(b,42), end=block-((flags&1)!=0?40:0);
        check(u64(b,8)==node && (flags&28)==0 && n>=0 && n<=u16(b,42)/8 && keys<=end);
        long child=0;
        for (int i=0;i<n;i++) {
            int p=toc+i*8,k=keys+u16(b,p), keyLen=u16(b,p+2);
            int v=end-u16(b,p+4), len=u16(b,p+6);
            check(keyLen>=8 && k+keyLen<=end && v>=keys && v+len<=end);
            long header=u64(b,k), keyId=header&ID;
            if ((flags&2)==0) {
                if (child!=0 && keyId>=id) scan(child,id,kind,visit,seen,depth+1);
                if (keyId>id) return;
                check(len==8);
                child=u64(b,v);
            } else if (keyId==id && header>>>60==kind) visit.visit(b,k,keyLen,v,len);
        }
        if (child!=0) scan(child,id,kind,visit,seen,depth+1);
    }

    List<Entry> list(Entry dir) throws IOException {
        List<Entry> files=new ArrayList<>();
        scan(tree,dir.id,9,(b,k,kl,v,len)->{
            int base=hashed?12:10;
            check(kl>=base && len>=18);
            int n=hashed?u16(b,k+8)&1023:u16(b,k+8);
            check(n>1 && n<=kl-base && b[k+base+n-1]==0);
            int type=u16(b,v+16)&15;
            if (type==4 || type==8) {
                String name=new String(b,k+base,n-1,UTF_8);
                files.add(new Entry(name,type==4,u64(b,v),-1));
                check(files.size()<=100000);
            }
        },new HashSet<>(),0);
        return files;
    }

    void copy(Entry file,OutputStream out) throws IOException {
        long[] stream={0,0};
        scan(tree,file.id,3,(b,k,kl,v,len)->{
            check(len>=92 && (u16(b,v+80)&0xf000)==0x8000 && (u32(b,v+68)&32)==0);
            stream[0]=u64(b,v+8);
            if (len==92) return;
            check(len>=96);
            int n=u16(b,v+92), p=v+96+4*n;
            check(p<=v+len);
            for (int i=0;i<n;i++) {
                int field=v+96+4*i, size=u16(b,field+2);
                check(p+size<=v+len);
                if (b[field]==8) {
                    check(size>=40);
                    stream[1]=u64(b,p);
                }
                p+=(size+7)&~7;
            }
        },new HashSet<>(),0);
        check(stream[0]>0 && stream[1]>=0 && stream[1]<=disk.length);
        long[] written={0};
        scan(tree,stream[0],8,(b,k,kl,v,len)->{
            check(kl==16 && len>=24 && u64(b,k+8)==written[0]);
            long bytes=u64(b,v), pos=u64(b,v+8);
            check(bytes>0 && bytes<=0x00ffffffffffffffL && pos>=0 && pos<=disk.length/block);
            long n=Math.min(bytes,stream[1]-written[0]);
            check(n>0 && n<=disk.length-pos*block);
            transfer((off,count)->pos==0?new byte[count]:disk.read(pos*block+off,count),n,out);
            written[0]+=n;
        },new HashSet<>(),0);
        check(written[0]==stream[1]);
    }
}
