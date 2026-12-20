package com.nekovia.canbus;
final class KeyProfile {
    static final int COUNT=12;
    static final int[] CODES={0,1,2,6,35,16};
    static final String[] NAMES={"Не назначена","Громкость +","Громкость −","Предыдущий трек","Следующий трек","Источник / Mode"};
    int mask=1,debounce=15,hold=300,repeat=100;
    final Binding[] keys=new Binding[COUNT];
    static final class Binding {
        int channel=1,code=0,center=0,tolerance=100,repeat=0;
        Binding(){}
        Binding(int ch,int code,int center,int tolerance,int repeat) {
            this.channel=ch;this.code=code;this.center=center;this.tolerance=tolerance;this.repeat=repeat;
        }
    }
    KeyProfile(){for(int i=0;i<COUNT;i++)keys[i]=new Binding();}
    static int codeIndex(int code) {
        for(int i=0;i<CODES.length;i++) if(CODES[i]==code)return i;
        throw new IllegalArgumentException("Неизвестный код кнопки: "+code);
    }
    void validate() {
        if(mask<0||mask>3||debounce<5||debounce>150||hold<100||hold>2000||repeat<50||repeat>1000)
            throw new IllegalArgumentException("Проверьте интервалы: 5–150, 100–2000, 50–1000 мс");
        for(int i=0;i<COUNT;i++){
            Binding a=keys[i]; codeIndex(a.code);
            if(a.channel<1||a.channel>2||a.center<0||a.center>4095||a.tolerance<5||a.tolerance>500||a.repeat<0||a.repeat>1)
                throw new IllegalArgumentException("Некорректные данные кнопки "+(i+1));
            if(a.code==0)continue;
            for(int j=0;j<i;j++){
                Binding b=keys[j];
                if(b.code!=0 && a.channel==b.channel && Math.abs(a.center-b.center)<=a.tolerance+b.tolerance)
                    throw new IllegalArgumentException("Пересекаются интервалы кнопок "+(j+1)+" и "+(i+1));
            }
        }
    }
}
