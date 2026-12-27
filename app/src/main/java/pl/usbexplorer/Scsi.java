package pl.usbexplorer;

import java.io.*;
import java.nio.*;
import static java.nio.ByteOrder.*;
import static pl.usbexplorer.Disk.*;

final class Scsi {
    interface Link {
        void send(byte[] b) throws IOException;
        void receive(byte[] b) throws IOException;
    }
    private final Link link;
    private int tag, sector;

    Scsi(Link link) { this.link=link; }

    private static final class Failed extends IOException {
        Failed() { super("Dysk odrzucił polecenie SCSI"); }
    }

    private byte[] command(byte[] cdb, int n) throws IOException {
        ByteBuffer cbw=ByteBuffer.allocate(31).order(LITTLE_ENDIAN);
        cbw.putInt(0x43425355).putInt(++tag).putInt(n).put((byte)128)
            .put((byte)0).put((byte)cdb.length).put(cdb);
        link.send(cbw.array());
        byte[] data=new byte[n], csw=new byte[13];
        if (n>0) link.receive(data);
        link.receive(csw);
        if (u32(csw,0)!=0x53425355 || (int)u32(csw,4)!=tag)
            throw new IOException("Nieprawidłowa odpowiedź USB Mass Storage");
        if (csw[12]==1) throw new Failed();
        if (csw[12]!=0 || u32(csw,8)!=0) throw new IOException("Niepełny odczyt USB");
        return data;
    }

    Disk connect() throws IOException {
        for (int attempt=0;;attempt++) {
            try {
                command(new byte[6],0); // TEST UNIT READY
                break;
            } catch (Failed f) {
                byte[] sense=command(new byte[]{3,0,0,0,18,0},18);
                if (attempt>=9 || u8(sense,12)==0x3a)
                    throw new IOException("Nośnik niegotowy. Kod SCSI "+u8(sense,12));
                try { Thread.sleep(300); }
                catch (InterruptedException e) { throw new InterruptedIOException(); }
            }
        }
        byte[] cap=command(new byte[]{0x25,0,0,0,0,0,0,0,0,0},8);
        ByteBuffer info=ByteBuffer.wrap(cap);
        long last=info.getInt()&0xffffffffL;
        if (last==0xffffffffL) {
            byte[] cdb=new byte[16];
            cdb[0]=(byte)0x9e;
            cdb[1]=0x10;
            cdb[13]=32;
            info=ByteBuffer.wrap(command(cdb,32));
            last=info.getLong();
        }
        sector=info.getInt();
        check(power(sector) && sector>=512 && sector<=4096 && last>0 && last<Long.MAX_VALUE/sector);
        return new Disk(this::read,(last+1)*sector,sector);
    }

    private byte[] read(long offset, int n) throws IOException {
        byte[] result=new byte[n];
        for (int done=0; done<n;) {
            long lba=offset/sector;
            int skip=(int)(offset%sector);
            int blocks=Math.min(65536/sector,(n-done+skip+sector-1)/sector);
            ByteBuffer cdb;
            if (lba+blocks-1<=0xffffffffL) {
                cdb=ByteBuffer.allocate(10);
                cdb.put((byte)0x28).put((byte)0).putInt((int)lba).put((byte)0).putShort((short)blocks);
            } else {
                cdb=ByteBuffer.allocate(16);
                cdb.put((byte)0x88).put((byte)0).putLong(lba).putInt(blocks);
            }
            byte[] data=command(cdb.array(),blocks*sector);
            int take=Math.min(data.length-skip,n-done);
            System.arraycopy(data,skip,result,done,take);
            offset+=take;
            done+=take;
        }
        return result;
    }
}
