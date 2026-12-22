package com.nekovia.canbus;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.CRC32;

final class FirmwareImage {
    static final int CAPACITY=0xF400-0x2000, HEADER=20;
    static final byte[] MAGIC="CANFW2C8".getBytes(StandardCharsets.US_ASCII),
        PROFILE_MAGIC="NEKPRF2!".getBytes(StandardCharsets.US_ASCII);
    final byte[] data;
    final long crc,profile;
    private FirmwareImage(byte[] data,long crc,long profile){this.data=data;this.crc=crc;this.profile=profile;}
    String profileHex(){return String.format(Locale.US,"%08X",profile);}
    static long compiledProfile(byte[] data){
        long found=0;
        for(int i=0;i+8<=data.length;i++){
            int j=0;while(j<8&&data[i+j]==PROFILE_MAGIC[j])j++;
            if(j!=8)continue;
            if(found!=0)throw new IllegalArgumentException("Повтор идентификатора профиля");
            if(i+12>data.length)throw new IllegalArgumentException("Неполный идентификатор профиля");
            found=ByteBuffer.wrap(data,i+8,4).order(ByteOrder.LITTLE_ENDIAN).getInt()&0xffffffffL;
            if(found<0x10000000L)throw new IllegalArgumentException("Неверный ID профиля");
        }
        if(found==0)throw new IllegalArgumentException("Нет идентификатора профиля в прошивке");
        return found;
    }
    static FirmwareImage parse(byte[] packet) {
        if(packet.length<HEADER+8 || packet.length>HEADER+CAPACITY)
            throw new IllegalArgumentException("Неверный размер прошивки");
        if(!Arrays.equals(Arrays.copyOf(packet,8),MAGIC))
            throw new IllegalArgumentException("Нужен пакет CANFW2C8 с ID профиля. Старые .canfw не допускаются.");
        ByteBuffer b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        long profile=b.getInt(8)&0xffffffffL;
        int size=b.getInt(12); long expected=b.getInt(16)&0xffffffffL;
        byte[] image=Arrays.copyOfRange(packet,HEADER,packet.length);
        CRC32 crc=new CRC32();crc.update(image);
        if(size!=image.length || crc.getValue()!=expected)throw new IllegalArgumentException("Ошибка длины/CRC32");
        long sp=b.getInt(HEADER)&0xffffffffL,pc=b.getInt(HEADER+4)&0xffffffffL;
        if(sp<=0x20000000L || sp>0x20005000L || (sp&7)!=0 || (pc&1)==0 ||
            (pc&~1L)<0x08002000L || (pc&~1L)>=0x08002000L+size)
            throw new IllegalArgumentException("Неверный адрес приложения");
        if(compiledProfile(image)!=profile)throw new IllegalArgumentException("Профиль пакета не соответствует приложению");
        return new FirmwareImage(image,expected,profile);
    }
}
