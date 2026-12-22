package com.nekovia.canbus;
import java.io.IOException;
import java.util.Locale;

final class SerialClient {
    interface Match { boolean test(String s); }
    interface Progress { void accept(int value); }
    interface Link extends AutoCloseable {
        void send(String line) throws IOException;
        // A complete LF-terminated line, or null once the deadline expires. Never a fragment.
        String readLine(long deadlineNs) throws IOException;
        void clear() throws IOException;
        void close() throws IOException;
    }
    final Link link;
    // Protocol state is mutated only by the serial executor; learning status is also read by the UI.
    private boolean needsHello;
    private volatile boolean learningMayBeActive;
    boolean mayBeLearning(){return learningMayBeActive;}
    SerialClient(Link link){this.link=link;}
    private String await(Match match,int timeoutMs) throws IOException {
        long end=System.nanoTime()+timeoutMs*1000000L;
        while(System.nanoTime()<end){
            String line;
            try{line=link.readLine(end);}
            catch(IOException e){needsHello=true;throw e;}
            if(line==null)break;
            if(line.startsWith("ERR "))throw new IOException(line);
            if(match.test(line))return line;
        }
        needsHello=true;
        throw new IOException("Нет полного ответа адаптера. Проверьте USB и переподключите адаптер.");
    }
    private void send(String input)throws IOException{
        if(needsHello)throw new IOException("Связь с адаптером потеряна. Переподключите адаптер.");
        try{link.send(input);}catch(IOException e){needsHello=true;throw e;}
    }
    private String command(String input,Match match,int ms)throws IOException{
        send(input);return await(match,ms);
    }
    private void ok(String input)throws IOException{command(input,"OK"::equals,3000);}
    String hello()throws IOException {
        needsHello=true;
        link.clear();
        needsHello=false;
        return command("HELLO",s->s.startsWith("APP F103C8 ")||s.equals("BOOT F103C8 1"),4000);
    }
    String target() throws IOException {
        String line=command("TARGET",s->s.startsWith("TARGET "),2000);
        if(!line.matches("TARGET F103C8 [1-9A-F][0-9A-F]{7}"))throw new IOException("Неизвестный тип адаптера");
        return line.substring("TARGET F103C8 ".length());
    }
    String targetOrNull()throws IOException {
        try{return target();}catch(IOException e){if("ERR COMMAND".equals(e.getMessage()))return null;throw e;}
    }
    static boolean legacyAllowed(String info,FirmwareImage fw){
        // Known legacy application versions or the original recovery bootloader.
        // FirmwareImage.parse already checked F103C8, layout, embedded profile and CRC.
        return info.matches("APP F103C8 (0\\.1\\.[01]|0\\.2\\.0)")||info.equals("BOOT F103C8 1");
    }
    void requireProfile(FirmwareImage firmware)throws IOException {
        if(!firmware.profileHex().equals(target()))throw new IOException("Прошивка другого профиля автомобиля");
    }
    String status() throws IOException {
        return command("STATUS",s->s.startsWith("CAN "),2000);
    }
    void learn(boolean enabled)throws IOException {
        if(enabled)learningMayBeActive=true; // even if the acknowledgement is lost
        ok("KEY LEARN "+(enabled?"1":"0"));
        learningMayBeActive=enabled;
    }
    void stopLearningIfNeeded()throws IOException {
        if(!learningMayBeActive)return;
        if(needsHello&&!hello().startsWith("APP ")){learningMayBeActive=false;return;}
        learn(false);
    }
    int[] adc()throws IOException{
        String[] parts=command("KEY ADC",s->s.startsWith("ADC "),1500).split(" ");
        if(parts.length!=3)throw new IOException("Неверный ответ АЦП");
        try {
            int a=Integer.parseInt(parts[1]),b=Integer.parseInt(parts[2]);
            if(a<0||a>4095||b<0||b>4095)throw new NumberFormatException();
            return new int[]{a,b};
        }catch(NumberFormatException ex){throw new IOException("Неверные данные АЦП",ex);}
    }
    KeyProfile getKeys()throws IOException {
        send("KEY GET");
        KeyProfile p=new KeyProfile();
        boolean headerRead=false;
        try {
            String[] h=await(s->s.startsWith("CFG "),3000).split(" ");
            headerRead=true;
            if(h.length!=6||!h[1].equals("1"))throw new IOException("Несовместимая схема настроек");
            p.mask=Integer.parseInt(h[2]);p.debounce=Integer.parseInt(h[3]);
            p.hold=Integer.parseInt(h[4]);p.repeat=Integer.parseInt(h[5]);
            boolean[] seen=new boolean[KeyProfile.COUNT];
            for(int i=0;i<KeyProfile.COUNT;i++){
                String[] a=await(s->s.startsWith("KEY "),3000).split(" ");
                if(a.length!=7)throw new IOException("Неверная строка настроек");
                int slot=Integer.parseInt(a[1]);
                if(slot<0||slot>=seen.length||seen[slot])throw new IOException("Повтор/ошибка слота");
                seen[slot]=true;
                p.keys[slot]=new KeyProfile.Binding(Integer.parseInt(a[2]),Integer.parseInt(a[3]),
                    Integer.parseInt(a[4]),Integer.parseInt(a[5]),Integer.parseInt(a[6]));
            }
            await("OK GET"::equals,3000);p.validate();
            return p;
        }catch(IllegalArgumentException ex){
            needsHello=true;throw new IOException("Некорректные настройки адаптера",ex);
        }catch(IOException ex){
            // A malformed/incomplete multi-line response may still have queued rows.
            if(headerRead||!"ERR COMMAND".equals(ex.getMessage()))needsHello=true;
            throw ex;
        }
    }
    void saveKeys(KeyProfile p)throws IOException{
        p.validate();learningMayBeActive=true;ok("KEY BEGIN");
        try {
            ok(String.format(Locale.US,"KEY GLOBAL %d %d %d %d",p.mask,p.debounce,p.hold,p.repeat));
            for(int i=0;i<KeyProfile.COUNT;i++){
                KeyProfile.Binding k=p.keys[i];
                ok(String.format(Locale.US,"KEY SET %d %d %d %d %d %d",i,k.channel,k.code,k.center,k.tolerance,k.repeat));
            }
            command("KEY SAVE","OK SAVE"::equals,5000);
            learningMayBeActive=false;
        }catch(IOException ex){
            try{ok("KEY CANCEL");learningMayBeActive=false;}catch(IOException ignored){}
            throw ex;
        }
    }
    String update(FirmwareImage firmware,Progress progress)throws IOException,InterruptedException{
        return update(firmware,progress,false,null);
    }
    String update(FirmwareImage firmware,Progress progress,boolean confirmLegacy,String confirmedFromProfile)throws IOException,InterruptedException{
        String before=hello();
        if(before.startsWith("APP ")){
            String actual=targetOrNull();
            if(actual!=null&&!actual.equals(firmware.profileHex())&&!actual.equals(confirmedFromProfile))
                throw new IOException("Прошивка предназначена для другого автомобиля/адаптера. Требуется отдельное ручное подтверждение смены профиля.");
            if(actual==null&&(!confirmLegacy||!legacyAllowed(before,firmware)))
                throw new IOException("Старая прошивка без ID: подтвердите исходный профиль для миграции");
            command("BOOT F103C8","OK RESET"::equals,4000);
            learningMayBeActive=false;
            Thread.sleep(500);
            if(!hello().equals("BOOT F103C8 1"))throw new IOException("Не удалось войти в загрузчик");
        }else if(!confirmLegacy||!legacyAllowed(before,firmware)){
            throw new IOException("Профиль в загрузчике v1 не читается. Требуется ручное подтверждение восстановления.");
        }
        progress.accept(0);
        command(String.format(Locale.US,"BEGIN F103C8 %X %08X",firmware.data.length,firmware.crc),"OK"::equals,20000);
        for(int offset=0;offset<firmware.data.length;offset+=128){
            int n=Math.min(128,firmware.data.length-offset);
            StringBuilder b=new StringBuilder(n*2);
            for(int i=0;i<n;i++) {
                int v=firmware.data[offset+i]&255;b.append("0123456789ABCDEF".charAt(v>>4));b.append("0123456789ABCDEF".charAt(v&15));
            }
            command("DATA "+Integer.toHexString(offset)+" "+b,"OK"::equals,5000);
            progress.accept((offset+n)*95/firmware.data.length);
        }
        command("END","OK"::equals,10000);
        progress.accept(96);
        command("RUN","OK"::equals,4000);
        progress.accept(97);
        Thread.sleep(3000);
        progress.accept(98);
        String result=hello();
        if(!result.startsWith("APP F103C8 "))throw new IOException("Запись проверена, но приложение не запустилось");
        progress.accept(99);
        requireProfile(firmware);
        progress.accept(100);return result;
    }
}
