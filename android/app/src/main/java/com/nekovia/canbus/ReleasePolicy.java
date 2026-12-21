package com.nekovia.canbus;

import java.io.IOException;
import java.net.URI;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

final class ReleasePolicy {
    static final String REPO="NekoviaLabs/canbus_android_car";
    static final String API="https://api.github.com/repos/"+REPO+"/releases?per_page=20";
    static final int APK_LIMIT=40*1024*1024;
    private static final String VER="[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}";
    static final Pattern APK=Pattern.compile("Nekovia-CANBUS-([1-9][0-9]{0,9})-("+VER+"(?:-beta\\.[1-9][0-9]{0,5})?)\\.apk");
    static final Pattern FW=Pattern.compile("Nekovia-CANBUS-F103C8-([1-9A-F][0-9A-F]{7})-("+VER+")\\.canfw");
    static URI asset(String tag,String name,String url)throws IOException {
        if(tag==null||!tag.matches("v"+VER+"(?:-beta\\.[1-9][0-9]{0,5})?")||
            !(APK.matcher(name).matches()||FW.matcher(name).matches()))throw new IOException("Недопустимый релиз");
        String expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+name;
        if(!expected.equals(url))throw new IOException("Неверный адрес файла релиза");
        return URI.create(expected);
    }
    static String digest(String hash)throws IOException {
        if(hash==null||!hash.matches("sha256:[a-f0-9]{64}"))throw new IOException("Нет SHA-256 файла");
        return hash.substring(7);
    }
    static URI redirect(URI current,String location)throws IOException {
        if(location==null||location.length()>12000)throw new IOException("Нет адреса перенаправления");
        try{
            URI u=current.resolve(location);String h=u.getHost();
            if(!"https".equals(u.getScheme())||u.getRawUserInfo()!=null||u.getRawFragment()!=null||
                (u.getPort()!=-1&&u.getPort()!=443)||
                !("release-assets.githubusercontent.com".equals(h)||"objects.githubusercontent.com".equals(h)||
                  "github-releases.githubusercontent.com".equals(h)))throw new IOException("Неизвестный адрес загрузки");
            return u;
        }catch(IllegalArgumentException ex){throw new IOException("Некорректный адрес",ex);}
    }
    static int compare(String a,String b){
        if(!a.matches(VER)||!b.matches(VER))throw new IllegalArgumentException("Некорректная версия прошивки");
        String[] x=a.split("\\."),y=b.split("\\.");
        for(int i=0;i<3;i++){int c=Integer.compare(Integer.parseInt(x[i]),Integer.parseInt(y[i]));if(c!=0)return c;}
        return 0;
    }
}
