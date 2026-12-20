package com.nekovia.canbus;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

final class FirmwareImage {
    static final int CAPACITY=0xF400-0x2000, HEADER=16;
    final byte[] data;
    final long crc;
    private FirmwareImage(byte[] data,long crc){this.data=data;this.crc=crc;}
    static FirmwareImage parse(byte[] packet) {
        if(packet.length<HEADER+8 || packet.length>HEADER+CAPACITY)
            throw new IllegalArgumentException("Неверный размер прошивки");
        if(!Arrays.equals(Arrays.copyOf(packet,8),"CANFW1C8".getBytes(StandardCharsets.US_ASCII)))
            throw new IllegalArgumentException("Не пакет STM32F103C8 (.canfw)");
        ByteBuffer b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        int size=b.getInt(8); long expected=(b.getInt(12)&0xffffffffL);
        byte[] image=Arrays.copyOfRange(packet,HEADER,packet.length);
        CRC32 crc=new CRC32();crc.update(image);
        if(size!=image.length || crc.getValue()!=expected) throw new IllegalArgumentException("Ошибка длины/CRC32");
        long sp=(b.getInt(16)&0xffffffffL),pc=(b.getInt(20)&0xffffffffL);
        if(sp<=0x20000000L || sp>0x20005000L || (sp&7)!=0 || (pc&1)==0 ||
            (pc&~1L)<0x08002000L || (pc&~1L)>=0x08002000L+size)
            throw new IllegalArgumentException("Неверный адрес приложения");
        return new FirmwareImage(image,expected);
    }
}
