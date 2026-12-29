package pl.usbexplorer;

import java.io.*;
import java.util.*;
import java.nio.*;
import java.nio.file.*;
import static pl.usbexplorer.Disk.*;

public final class ReadTest {
    private static void testFile(Tree fs, String name, byte[] expected) throws IOException {
        Entry current=fs.root;
        for (String part:name.split("/")) {
            Entry match=null;
            for (Entry file:fs.list(current)) if (file.name.equalsIgnoreCase(part)) match=file;
            if (match==null) throw new AssertionError("Missing "+name+" on "+fs.type);
            current=match;
        }
        OpenFile view=fs.open(current);
        check(view.size==expected.length);
        for (int p:new int[]{Math.max(0,expected.length-17),0,511,65531,128,expected.length}) {
            if (p>expected.length) continue;
            byte[] slice=view.read(p,1103);
            check(Arrays.equals(slice,Arrays.copyOfRange(expected,p,Math.min(p+1103,expected.length))));
        }
        check(view.read(view.size,8).length==0);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        fs.copy(current,out);
        if (!Arrays.equals(expected,out.toByteArray())) throw new AssertionError("Contents of "+name);
        System.out.println("PASS "+fs.type+" /"+name+" ("+out.size()+" bytes)");
    }

    private static final class FakeLink implements Scsi.Link {
        byte[] wrapper;
        int command, length;
        boolean badTag, emptyFirst;
        int expectedLun;
        public void send(byte[] b) throws IOException {
            check(b.length==31 && u32(b,0)==0x43425355 && u8(b,12)==128);
            check(u8(b,13)==expectedLun);
            wrapper=b;
            command=u8(b,15);
            length=(int)u32(b,8);
            check(command==0 || command==3 || command==0x25 || command==0x9e || command==0x28 || command==0x88);
        }
        public void receive(byte[] b) throws IOException {
            ByteBuffer data=ByteBuffer.wrap(b);
            if (b.length==13) {
                data.order(ByteOrder.LITTLE_ENDIAN).putInt(0x53425355)
                    .putInt((int)u32(wrapper,4)+(badTag?1:0));
                if (emptyFirst && command==0) b[12]=1;
                return;
            }
            check(length==b.length);
            if (command==3) {
                b[0]=0x70;
                b[2]=2;
                b[12]=0x3a;
            } else if (command==0x25) data.putInt(-1).putInt(4096);
            else if (command==0x9e) data.putLong(0x100000010L).putInt(4096);
            else {
                ByteBuffer cdb=ByteBuffer.wrap(wrapper);
                long lba=command==0x28?cdb.getInt(17)&0xffffffffL:cdb.getLong(17);
                check(length/4096==(command==0x28?cdb.getShort(22):cdb.getInt(25)));
                for (int i=0;i<length;i++) b[i]=(byte)(lba+i/4096);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length==0) {
            FakeLink link=new FakeLink();
            Disk disk=new Scsi(link).connect();
            check(disk.read(8191,2)[1]==2 && link.command==0x28);
            check(disk.read(0x100000003L*4096,1)[0]==3 && link.command==0x88);
            link.emptyFirst=true;
            try { new Scsi(link,0).connect(); throw new AssertionError("empty slot accepted"); }
            catch (Scsi.NoMedia expected) {}
            link.emptyFirst=false;
            link.expectedLun=2;
            disk=new Scsi(link,2).connect();
            check(disk.read(8192,1)[0]==2);
            System.out.println("PASS empty LUN 0, capacity and read on LUN 2");
            link.badTag=true;
            try { disk.read(0,512); throw new AssertionError("bad tag accepted"); }
            catch (IOException expected) {}
            Disk unplugged=new Disk((p,n)->{ throw new EOFException("detached"); },131072,512);
            try {
                Tree.transfer(unplugged::read,131072,new ByteArrayOutputStream());
                throw new AssertionError("disconnect ignored");
            } catch (EOFException expected) {}
            Disk shortRead=new Disk((p,n)->new byte[n-1],512,512);
            try { shortRead.read(0,1); throw new AssertionError("short read accepted"); }
            catch (IOException expected) {}
            System.out.println("PASS 4Kn, READ(10/16), bad CSW tag, disconnect, truncated source");
            return;
        }
        try (RandomAccessFile file=new RandomAccessFile(args[0],"r")) {
            int[] fatReads={0};
            Disk disk=new Disk((p,n)->{
                if (p>=24*512 && p<32*512) fatReads[0]++;
                file.seek(p);
                byte[] b=new byte[n];
                file.readFully(b);
                return b;
            },file.length(),512);
            List<Disk> parts=disk.partitions();
            boolean extended=args[0].equals("extended");
            if (extended) check(parts.size()==2);
            Disk part=parts.get(extended?1:0);
            Tree fs=part.open();
            if (!fs.type.equals(args[1])) throw new AssertionError(fs.type);
            for (int i=2;i<args.length;i+=2)
                testFile(fs,args[i],Files.readAllBytes(Paths.get(args[i+1])));
            if (args[0].equals("exfat-chain")) {
                check(fatReads[0]==2);
                System.out.println("PASS one FAT page per open for 257 clusters");
            }
        }
    }
}
