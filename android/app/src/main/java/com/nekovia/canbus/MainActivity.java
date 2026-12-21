package com.nekovia.canbus;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import com.hoho.android.usbserial.driver.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String USB_PERMISSION="com.nekovia.canbus.USB_PERMISSION";
    private static final int PICK_FIRMWARE=41;
    private static final int BG=0xff10181f,CARD=0xff1d2b35,TEXT=0xffe6f0f3,MUTED=0xff9db3bd,ACCENT=0xff78d8c6;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private UsbManager usb;
    private volatile SerialClient client;
    private volatile UsbDevice attached;
    private boolean busy, destroyed, learning, keysAvailable, pollPending, visible;
    private int tabIndex;
    private TextView headline, connection, diagnostic, adcLabel, updateLabel, appUpdateLabel, targetLabel;
    private LinearLayout root, content;
    private final View[] screens=new View[4];
    private final Button[] tabs=new Button[4];
    private Button connectButton, disconnectButton, learnButton, readButton, saveButton, firmwareButton, statusButton, appCheckButton, appInstallButton, fwCheckButton, fwRemoteButton;
    private ReleaseClient.Item appUpdate, fwUpdate;
    private String targetProfile;
    private CheckBox enable1,enable2;
    private EditText debounce,hold,repeat;
    private final Row[] rows=new Row[KeyProfile.COUNT];
    private ProgressBar progress;
    private String deviceInfo="Не подключено";
    private boolean updating;
    private final Runnable ticker=new Runnable(){public void run(){
        if(destroyed)return;
        if(visible && tabIndex==1 && keysAvailable && client!=null && !busy && !pollPending){
            final SerialClient c=client;pollPending=true;
            io.execute(()->{
                try{int[] a=c.adc(); ui.post(()->{if(!destroyed&&client==c)adcLabel.setText("KEY1: "+a[0]+"     KEY2: "+a[1]);});}
                catch(Exception e){ui.post(()->{if(!destroyed&&client==c){adcLabel.setText("АЦП недоступен: "+message(e));learning=false;refreshButtons();}});}
                finally{ui.post(()->pollPending=false);}
            });
        }
        ui.postDelayed(this,450);
    }};
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context ctx,Intent intent){
            String action=intent.getAction();
            UsbDevice device;
            if(Build.VERSION.SDK_INT>=33)device=intent.getParcelableExtra(UsbManager.EXTRA_DEVICE,UsbDevice.class);
            else device=intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if(USB_PERMISSION.equals(action)){
                if(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false)&&device!=null)open(device);
                else setInfo("Доступ к USB не предоставлен");
            }else if(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)&&device!=null&&device.equals(attached)){
                keysAvailable=false;learning=false;setInfo("Адаптер отключён");setTarget(null);
                // Close after any in-flight read/write exits; no simultaneous port access.
                io.execute(()->{closeClient();ui.post(()->{if(!destroyed)refreshButtons();});});refreshButtons();
            }
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);usb=(UsbManager)getSystemService(USB_SERVICE);
        IntentFilter filter=new IntentFilter(USB_PERMISSION);filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,filter);
        createUi();ui.post(ticker);
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView label(String t,int size,int color){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setPadding(dp(3),dp(4),dp(3),dp(4));return v;
    }
    private Button button(String t,Runnable click){
        Button b=new Button(this);b.setText(t);b.setAllCaps(false);b.setTextColor(TEXT);b.setMinHeight(dp(44));b.setOnClickListener(v->click.run());return b;
    }
    private void weight(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private EditText number(String hint){
        EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(TEXT);e.setHintTextColor(MUTED);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);e.setHint(hint);e.setTextSize(15);return e;
    }
    private CheckBox check(String t){CheckBox c=new CheckBox(this);c.setText(t);c.setTextColor(TEXT);return c;}
    private Spinner spinner(String[] values){
        Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);return s;
    }
    private LinearLayout panel(LinearLayout parent){
        LinearLayout c=column();c.setPadding(dp(12),dp(10),dp(12),dp(10));c.setBackgroundColor(CARD);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,0,0,dp(9));parent.addView(c,p);return c;
    }
    private ScrollView scroll(LinearLayout body){
        ScrollView s=new ScrollView(this);s.setFillViewport(true);body.setPadding(dp(10),dp(8),dp(10),dp(12));
        s.addView(body,new ScrollView.LayoutParams(-1,-2));return s;
    }
    private void createUi(){
        root=column();root.setBackgroundColor(BG);root.setPadding(dp(10),dp(6),dp(10),dp(5));
        headline=label("Nekovia CANBUS",23,ACCENT);
        LinearLayout brand=row();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.nekovia_canbus);logo.setContentDescription("Nekovia CANBUS");brand.addView(logo,new LinearLayout.LayoutParams(dp(48),dp(48)));brand.addView(headline);root.addView(brand);
        connection=label(deviceInfo,14,MUTED);root.addView(connection);
        LinearLayout nav=row();String[] names={"Адаптер","Кнопки руля","Обновление","Поддержка проекта"};
        for(int i=0;i<tabs.length;i++){final int ix=i;tabs[i]=button(names[i],()->showTab(ix));weight(nav,tabs[i]);}
        root.addView(nav);
        content=column();root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        screens[0]=makeHome();screens[1]=makeKeys();screens[2]=makeUpdate();screens[3]=makeSupport();
        for(View v:screens)content.addView(v,new LinearLayout.LayoutParams(-1,-1));
        setContentView(root);showTab(0);refreshButtons();
    }
    private View makeHome(){
        LinearLayout list=column(),p=panel(list);
        p.addView(label("Подключение USB",19,TEXT));
        p.addView(label("STM32F103 · CH340 · 115200 бод",14,MUTED));
        LinearLayout buttons=row();connectButton=button("Подключить",this::connect);
        disconnectButton=button("Отключить",this::disconnect);weight(buttons,connectButton);weight(buttons,disconnectButton);p.addView(buttons);
        LinearLayout d=panel(list);d.addView(label("Диагностика",19,TEXT));
        diagnostic=label("Подключите адаптер для чтения состояния.",16,MUTED);d.addView(diagnostic);
        statusButton=button("Прочитать состояние",this::readStatus);d.addView(statusButton);
        return scroll(list);
    }
    private View makeKeys(){
        LinearLayout list=column(),p=panel(list);
        p.addView(label("Аналоговые входы",19,TEXT));
        LinearLayout en=row();enable1=check("KEY1 · PB1");enable2=check("KEY2 · PB0");weight(en,enable1);weight(en,enable2);p.addView(en);
        adcLabel=label("KEY1: —     KEY2: —",19,ACCENT);p.addView(adcLabel);
        LinearLayout act=row();readButton=button("Прочитать",this::readKeys);learnButton=button("Обучение",this::toggleLearn);
        saveButton=button("Сохранить",this::saveKeys);weight(act,readButton);weight(act,learnButton);weight(act,saveButton);p.addView(act);
        p.addView(label("В режиме обучения удерживайте кнопку на руле и нажмите «Считать» в нужной строке. Перед сохранением отпустите все кнопки.",14,MUTED));
        LinearLayout times=panel(list);times.addView(label("Скорость реакции и повтора",18,TEXT));
        LinearLayout r=row();
        debounce=number("15");hold=number("300");repeat=number("100");
        weight(r,field("Дребезг, мс",debounce));weight(r,field("До повтора, мс",hold));weight(r,field("Повтор, мс",repeat));times.addView(r);
        for(int i=0;i<rows.length;i++){
            final int index=i;
            LinearLayout c=panel(list);c.addView(label("Кнопка "+(i+1),17,TEXT));
            Row k=new Row();rows[i]=k;
            k.channel=spinner(new String[]{"KEY1","KEY2"}); k.action=spinner(KeyProfile.NAMES);
            LinearLayout first=row();weight(first,k.channel);weight(first,k.action);c.addView(first);
            k.center=number("АЦП");k.tolerance=number("±");k.repeats=check("Повтор");
            k.capture=button("Считать",()->capture(index));
            LinearLayout second=row();weight(second,field("Значение",k.center));weight(second,field("Допуск",k.tolerance));second.addView(k.repeats);
            c.addView(second);c.addView(k.capture);
        }
        return scroll(list);
    }
    private LinearLayout field(String text,EditText e){LinearLayout c=column();c.addView(label(text,12,MUTED));c.addView(e);return c;}
    private View makeUpdate(){
        LinearLayout list=column(),app=panel(list);
        app.addView(label("Обновление приложения",19,TEXT));
        String installed="—";
        try{installed=ApkUpdate.installed(this).versionName;}catch(Exception ignored){}
        appUpdateLabel=label("Установлено: "+installed,15,MUTED);app.addView(appUpdateLabel);
        appCheckButton=button("Проверить обновление приложения",this::checkAppUpdate);
        appInstallButton=button("Скачать и установить APK",this::installAppUpdate);
        app.addView(appCheckButton);app.addView(appInstallButton);
        LinearLayout p=panel(list);
        p.addView(label("Обновление адаптера STM32",19,TEXT));
        targetLabel=label("Подключите адаптер для определения профиля",14,MUTED);p.addView(targetLabel);
        p.addView(label("Прошивка должна соответствовать типу платы и профилю автомобиля. Только на стенде, без CAN автомобиля.",14,MUTED));
        fwCheckButton=button("Проверить прошивку на GitHub",this::checkFirmwareUpdate);p.addView(fwCheckButton);
        fwRemoteButton=button("Скачать и записать выбранную прошивку",this::installFirmwareUpdate);p.addView(fwRemoteButton);
        firmwareButton=button("Выбрать локальный файл .canfw…",()->{
            if(busy||client==null)return;
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i,PICK_FIRMWARE);
        });p.addView(firmwareButton);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);p.addView(progress,new LinearLayout.LayoutParams(-1,dp(22)));
        updateLabel=label("Ожидание файла",15,MUTED);p.addView(updateLabel);
        p.addView(label("Не отключайте USB до подтверждения версии. Первая миграция или восстановление без ID возможны только вручную с подтверждением выбранного профиля.",14,MUTED));
        return scroll(list);
    }
    private void checkAppUpdate(){
        appUpdate=null;appUpdateLabel.setText("Проверка GitHub…");
        task(()->ReleaseClient.checkApp(ApkUpdate.code(ApkUpdate.installed(this))),r->{
            appUpdate=r;appUpdateLabel.setText(r==null?"Подходящих новых версий нет":"Доступно приложение "+r.version);
        });
    }
    private void installAppUpdate(){
        final ReleaseClient.Item selected=appUpdate;
        if(selected==null||busy)return;
        if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
            appUpdateLabel.setText("Разрешите установку из этого приложения и повторите.");
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
            return;
        }
        appUpdateLabel.setText("Загрузка и проверка подписи APK…");
        task(()->{ApkUpdate.download(this,selected);return true;},r->{
            appUpdateLabel.setText("APK проверен. Подтвердите установку в Android.");
            Intent intent=new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.parse("content://"+getPackageName()+".updates/apk"),"application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{startActivity(intent);}catch(Exception e){appUpdateLabel.setText("Не удалось открыть установщик Android");}
        });
    }
    private void checkFirmwareUpdate(){
        if(client==null||busy||targetProfile==null)return;
        fwUpdate=null;updateLabel.setText("Проверка профиля и GitHub…");
        final SerialClient c=client;
        task(()->{
            String info=c.hello(),profile=c.target();
            String version=info.startsWith("APP F103C8 ")?info.substring("APP F103C8 ".length()):null;
            return ReleaseClient.checkFirmware(profile,version);
        },r->{fwUpdate=r;updateLabel.setText(r==null?"Подходящих новых прошивок нет":"Доступна прошивка "+r.version+" · профиль "+r.profile);});
    }
    private void installFirmwareUpdate(){
        final ReleaseClient.Item selected=fwUpdate;
        if(client==null||targetProfile==null||selected==null||busy)return;
        final SerialClient selectedClient=client;
        new AlertDialog.Builder(this).setTitle("Обновить адаптер до "+selected.version+"?")
            .setMessage("Профиль "+selected.profile+". Адаптер должен быть отключён от автомобиля. Не отключайте USB во время записи.")
            .setNegativeButton("Отмена",null).setPositiveButton("Обновить",(dialog,id)->{if(client!=selectedClient)return;startFirmwareUpdate(()->{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                ReleaseClient.download(selected,out);
                FirmwareImage image=FirmwareImage.parse(out.toByteArray());
                if(!selected.profile.equals(image.profileHex()))throw new IOException("Профиль файла не совпадает с релизом");
                return image;
            },false,null);}).show();
    }
    private void setTarget(String profile){
        targetProfile=profile;fwUpdate=null;
        targetLabel.setText(profile==null?"Профиль пока неизвестен. Интернет-обновление заблокировано; для старой версии доступна ручная миграция.":
            "STM32F103C8 · профиль "+profile+("4C520001".equals(profile)?" · Land Rover / исходный протокол":""));
    }
    private View makeSupport(){
        LinearLayout list=column(),p=panel(list);
        p.addView(label("Поддержка проекта",19,TEXT));
        TextView thanks=label("Если Nekovia CANBUS оказался полезен, вы можете добровольно поддержать его развитие. Спасибо за поддержку!",16,TEXT);
        p.addView(thanks);
        ImageView qr=new ImageView(this);
        qr.setImageResource(R.drawable.support_qr);
        qr.setContentDescription("QR-код для поддержки проекта");
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int size=Math.min(dp(280),Math.max(dp(120),getResources().getDisplayMetrics().widthPixels-dp(72)));
        LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(size,size);
        qp.gravity=Gravity.CENTER_HORIZONTAL;qp.topMargin=dp(12);qp.bottomMargin=dp(12);
        p.addView(qr,qp);
        TextView hint=label("Отсканируйте QR-код камерой телефона. Поддержка добровольная и не влияет на доступ к функциям.",14,MUTED);
        hint.setGravity(Gravity.CENTER);p.addView(hint);
        return scroll(list);
    }
    private static final class Row{Spinner channel,action;EditText center,tolerance;CheckBox repeats;Button capture;}
    private void showTab(int index){
        if(busy)return;
        if(tabIndex==1&&index!=1&&learning){
            toggleLearn(); // asynchronous exit; flash update is not started while busy
        }
        tabIndex=index;
        for(int i=0;i<tabs.length;i++){screens[i].setVisibility(i==index?View.VISIBLE:View.GONE);tabs[i].setTextColor(i==index?ACCENT:TEXT);}
        refreshButtons();
    }
    private void setInfo(String s){deviceInfo=s;connection.setText(s);}
    private static String message(Exception e){return e.getMessage()!=null?e.getMessage():e.getClass().getSimpleName();}
    private void refreshButtons(){
        boolean connected=client!=null;
        connectButton.setEnabled(!busy&&!connected);disconnectButton.setEnabled(!busy&&connected);
        statusButton.setEnabled(!busy&&connected&&deviceInfo.startsWith("APP "));
        firmwareButton.setEnabled(!busy&&connected);
        fwCheckButton.setEnabled(!busy&&connected&&targetProfile!=null);
        fwRemoteButton.setEnabled(!busy&&connected&&targetProfile!=null&&fwUpdate!=null&&targetProfile.equals(fwUpdate.profile));
        appCheckButton.setEnabled(!busy);appInstallButton.setEnabled(!busy&&appUpdate!=null);
        readButton.setEnabled(!busy&&connected);learnButton.setEnabled(!busy&&connected&&keysAvailable);
        saveButton.setEnabled(!busy&&connected&&keysAvailable);
        learnButton.setText(learning?"Закончить обучение":"Обучение");
        enable1.setEnabled(keysAvailable&&!busy);enable2.setEnabled(keysAvailable&&!busy);
        for(Row r:rows)r.capture.setEnabled(!busy&&keysAvailable&&learning);
    }
    private interface Work<T>{T run()throws Exception;}
    private interface Done<T>{void accept(T result);}
    private <T> void task(Work<T> work,Done<T> done){
        if(busy||destroyed)return;
        busy=true;refreshButtons();
        io.execute(()->{
            try{T result=work.run();ui.post(()->{
                if(destroyed)return;busy=false;done.accept(result);refreshButtons();
            });}
            catch(Exception e){ui.post(()->{
                if(destroyed)return;busy=false;
                if(client==null)setInfo("Нет соединения");
                if(updating){updateLabel.setText("Обновление не завершено. Повторите запись после подключения.");updating=false;}
                refreshButtons();getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                new AlertDialog.Builder(this).setTitle("Операция не выполнена").setMessage(message(e)).setPositiveButton("OK",null).show();
            });}
        });
    }
    private void connect(){
        if(busy||client!=null)return;
        if(!getPackageManager().hasSystemFeature("android.hardware.usb.host")){
            new AlertDialog.Builder(this).setMessage("USB Host не заявлен устройством. Попытка подключения всё равно возможна.").setPositiveButton("Понятно",null).show();
        }
        List<UsbSerialDriver> list=UsbSerialProber.getDefaultProber().findAllDrivers(usb);
        List<UsbDevice> devices=new ArrayList<>();
        for(UsbSerialDriver driver:list)if(driver instanceof Ch34xSerialDriver)devices.add(driver.getDevice());
        if(devices.isEmpty()){setInfo("CH340 не найден. Проверьте USB Host и кабель.");return;}
        if(devices.size()==1){request(devices.get(0));return;}
        String[] names=new String[devices.size()];for(int i=0;i<names.length;i++)names[i]=devices.get(i).getDeviceName();
        new AlertDialog.Builder(this).setTitle("Выберите адаптер CH340").setItems(names,(d,i)->request(devices.get(i))).show();
    }
    private void request(UsbDevice d){
        if(usb.hasPermission(d)){open(d);return;}
        PendingIntent pi=PendingIntent.getBroadcast(this,0,new Intent(USB_PERMISSION).setPackage(getPackageName()),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        usb.requestPermission(d,pi);
    }
    private static final class Connected{String version,target;KeyProfile profile;}
    private void open(UsbDevice d){
        if(busy||client!=null)return;
        setInfo("Подключение к CH340…");
        task(()->{
            UsbSerialDriver driver=UsbSerialProber.getDefaultProber().probeDevice(d);
            if(!(driver instanceof Ch34xSerialDriver))throw new IOException("Это не CH340");
            UsbDeviceConnection conn=usb.openDevice(d);
            if(conn==null)throw new IOException("Не удалось открыть USB");
            UsbSerialPort port=driver.getPorts().get(0);
            SerialClient c=null;
            try{
                port.open(conn);port.setParameters(115200,8,UsbSerialPort.STOPBITS_1,UsbSerialPort.PARITY_NONE);
                port.setDTR(false);port.setRTS(false);
                c=new SerialClient(new UsbLink(port));
                Thread.sleep(3000);Connected result=new Connected();result.version=c.hello();
                try{result.target=c.target();}catch(IOException ignored){result.target=null;}
                if(result.version.startsWith("APP ")) {
                    try{result.profile=c.getKeys();}catch(IOException e){if(!"ERR COMMAND".equals(e.getMessage()))throw e;}
                }
                client=c;attached=d;return result;
            }catch(Exception e){if(c!=null){try{c.link.close();}catch(IOException ignored){}}else{try{port.close();}catch(Exception ignored){}conn.close();}throw e;}
        },r->{setInfo(r.version);diagnostic.setText("Подключено к "+d.getDeviceName());setTarget(r.target);applyProfile(r.profile);});
    }
    private void closeClient(){
        SerialClient c=client;client=null;attached=null;
        if(c!=null)try{c.link.close();}catch(IOException ignored){}
    }
    private void disconnect(){
        task(()->{if(client!=null&&learning)try{client.learn(false);}catch(IOException ignored){}closeClient();return true;},
            r->{setInfo("Не подключено");setTarget(null);keysAvailable=false;learning=false;diagnostic.setText("Нет соединения");adcLabel.setText("KEY1: —     KEY2: —");});
    }
    private void readStatus(){if(client!=null)task(()->client.status(),s->diagnostic.setText(s));}
    private void applyProfile(KeyProfile p){
        keysAvailable=p!=null;
        if(p==null){adcLabel.setText("Настройка кнопок требует прошивку 0.2.0 или новее");return;}
        enable1.setChecked((p.mask&1)!=0);enable2.setChecked((p.mask&2)!=0);
        debounce.setText(""+p.debounce);hold.setText(""+p.hold);repeat.setText(""+p.repeat);
        for(int i=0;i<rows.length;i++){
            KeyProfile.Binding k=p.keys[i];Row r=rows[i];
            r.channel.setSelection(k.channel-1);r.action.setSelection(KeyProfile.codeIndex(k.code));
            r.center.setText(""+k.center);r.tolerance.setText(""+k.tolerance);r.repeats.setChecked(k.repeat!=0);
        }
    }
    private void readKeys(){if(client!=null)task(()->client.getKeys(),this::applyProfile);}
    private void toggleLearn(){
        if(!keysAvailable||client==null||busy)return;
        boolean next=!learning;
        task(()->{client.learn(next);return next;},v->{learning=v && visible;if(v&&!visible){final SerialClient c=client;io.execute(()->{if(c!=null)try{c.learn(false);}catch(IOException ignored){}});}adcLabel.setText(learning?"Удерживайте кнопку руля…":"Режим обучения выключен");});
    }
    private int value(EditText e){return Integer.parseInt(e.getText().toString().trim());}
    private KeyProfile getDraft(){
        KeyProfile p=new KeyProfile();p.mask=(enable1.isChecked()?1:0)|(enable2.isChecked()?2:0);
        p.debounce=value(debounce);p.hold=value(hold);p.repeat=value(repeat);
        for(int i=0;i<rows.length;i++){
            Row r=rows[i];
            p.keys[i]=new KeyProfile.Binding(r.channel.getSelectedItemPosition()+1,KeyProfile.CODES[r.action.getSelectedItemPosition()],value(r.center),value(r.tolerance),r.repeats.isChecked()?1:0);
        }p.validate();return p;
    }
    private void capture(int slot){
        if(busy||!learning||client==null)return;
        int channel=rows[slot].channel.getSelectedItemPosition();
        task(()->{
            int[] readings=new int[7];
            for(int i=0;i<readings.length;i++){readings[i]=client.adc()[channel];Thread.sleep(35);}
            Arrays.sort(readings);
            if(readings[6]-readings[0]>35)throw new IOException("Сигнал нестабилен. Удерживайте кнопку и повторите.");
            if(readings[3]>=4080)throw new IOException("Похоже, кнопка отпущена. Удерживайте её и повторите.");
            return readings[3];
        },v->{rows[slot].center.setText(""+v);adcLabel.setText("Кнопка "+(slot+1)+": "+v+" · значение получено");});
    }
    private void saveKeys(){
        if(client==null||busy||!keysAvailable)return;
        try{
            KeyProfile p=getDraft();
            task(()->{client.saveKeys(p);return client.getKeys();},r->{learning=false;applyProfile(r);Toast.makeText(this,"Настройки сохранены в STM32",Toast.LENGTH_SHORT).show();});
        }catch(IllegalArgumentException ex){new AlertDialog.Builder(this).setTitle("Проверьте настройки").setMessage(message(ex)).setPositiveButton("OK",null).show();}
    }
    private static final class LocalCandidate { final FirmwareImage image; final boolean legacy; final String actual; LocalCandidate(FirmwareImage i,String a){image=i;actual=a;legacy=a==null;} }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=PICK_FIRMWARE||resultCode!=RESULT_OK||data==null||data.getData()==null||client==null)return;
        Uri uri=data.getData();
        final SerialClient selectedClient=client;
        // Parse the file and independently read the adapter before showing confirmation.
        task(()->{
            FirmwareImage image=loadImage(uri);
            String info=selectedClient.hello();
            String actual=info.startsWith("APP ")?selectedClient.targetOrNull():null;
            if(actual==null&&!SerialClient.legacyAllowed(info,image))
                throw new IOException("Нельзя подтвердить профиль адаптера. Запись заблокирована.");
            return new LocalCandidate(image,actual);
        },candidate->{
            if(client!=selectedClient)return;
            final FirmwareImage image=candidate.image;
            final boolean legacy=candidate.legacy;
            final boolean switchProfile=!legacy&&!candidate.actual.equals(image.profileHex());
            final String confirmedFrom=switchProfile?candidate.actual:null;
            if(switchProfile){
                new AlertDialog.Builder(this).setTitle("Внимание: прошивка для другого автомобиля/адаптера")
                    .setMessage("Текущий профиль: "+candidate.actual+"\nПрофиль файла: "+image.profileHex()+
                        "\n\nУстанавливай только если намеренно меняешь профиль и проверил совместимость платы. Отключи адаптер от автомобиля. Автоматические обновления будут использовать новый ID.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Установить другой профиль",(d,id)->{
                        new AlertDialog.Builder(this).setTitle("Подтвердить смену профиля?")
                            .setMessage("Профиль "+candidate.actual+" → "+image.profileHex()+". Не отключай USB во время записи.")
                            .setNegativeButton("Отмена",null).setPositiveButton("Подтверждаю",(confirm,n)->{
                                if(client==selectedClient)startFirmwareUpdate(()->image,false,confirmedFrom);
                            }).show();
                    }).show();
                return;
            }
            String warning=legacy?
                "Адаптер не сообщает текущий ID. Выбранный профиль: "+image.profileHex()+". Проверь, что прошивка предназначена для твоей платы и нужного автомобиля. После записи адаптер будет сообщать новый ID. Только на стенде.":
                "Профиль файла "+image.profileHex()+" соответствует адаптеру. Адаптер должен быть отключён от автомобиля. Не отключайте USB до окончания обновления.";
            new AlertDialog.Builder(this).setTitle(legacy?"Профиль адаптера неизвестен":"Записать новую прошивку?")
                .setMessage(warning).setNegativeButton("Отмена",null)
                .setPositiveButton(legacy?"Подтверждаю выбранный профиль":"Обновить",(dialog,id)->{
                    if(client==selectedClient)startFirmwareUpdate(()->image,legacy,null);
                }).show();
        });
    }
    private FirmwareImage loadImage(Uri uri)throws IOException{
        try(InputStream s=getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(s==null)throw new IOException("Файл не открыт");
            byte[] buf=new byte[4096];int n;
            while((n=s.read(buf))!=-1){if(out.size()+n>FirmwareImage.HEADER+FirmwareImage.CAPACITY)throw new IOException("Файл слишком большой");out.write(buf,0,n);}
            return FirmwareImage.parse(out.toByteArray());
        }
    }
    private void startFirmwareUpdate(Work<FirmwareImage> source,boolean legacy,String confirmedFrom){
        if(busy||client==null)return;
        final SerialClient c=client;
        updating=true;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateLabel.setText("Проверка файла и вход в загрузчик…");progress.setProgress(0);
        task(()->{
            FirmwareImage image=source.run();
            if(learning)c.learn(false);
            String version=c.update(image,n->ui.post(()->{if(!destroyed){progress.setProgress(n);updateLabel.setText(n<100?"Запись и проверка: "+n+"%":"Прошивка проверена");}}),legacy,confirmedFrom);
            Connected r=new Connected();r.version=version;r.target=c.target();
            try{r.profile=c.getKeys();}catch(IOException e){if(!"ERR COMMAND".equals(e.getMessage()))throw e;}
            return r;
        },r->{updating=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);learning=false;setInfo(r.version);setTarget(r.target);applyProfile(r.profile);updateLabel.setText("Обновлено: "+r.version);progress.setProgress(100);});
    }
    @Override protected void onStart(){super.onStart();visible=true;}
    @Override protected void onStop(){
        visible=false;
        if(learning&&!busy){
            learning=false;
            final SerialClient c=client;
            io.execute(()->{if(c!=null)try{c.learn(false);}catch(IOException ignored){}});
            refreshButtons();
        }
        super.onStop();
    }
    @Override protected void onDestroy(){
        destroyed=true;ui.removeCallbacksAndMessages(null);unregisterReceiver(receiver);
        io.execute(()->{if(client!=null&&learning)try{client.learn(false);}catch(IOException ignored){}closeClient();});
        io.shutdown();super.onDestroy();
    }
}
