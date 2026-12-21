package com.nekovia.canbus;
import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.util.*;

final class ApkUpdate {
    @SuppressWarnings("deprecation") static long code(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }
    static PackageInfo installed(Context c)throws Exception{return c.getPackageManager().getPackageInfo(c.getPackageName(),0);}
    @SuppressWarnings("deprecation") static void download(Context context,ReleaseClient.Item item)throws Exception{
        File temp=File.createTempFile("update-download-",".apk",context.getCacheDir());
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){ReleaseClient.download(item,out);}
            PackageManager pm=context.getPackageManager();
            int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
            PackageInfo a=pm.getPackageArchiveInfo(temp.getAbsolutePath(),flags),b=pm.getPackageInfo(context.getPackageName(),flags);
            if(a==null||!context.getPackageName().equals(a.packageName)||code(a)<=code(b)||code(a)!=item.code||!item.version.equals(a.versionName))
                throw new IOException("Неверный пакет или версия приложения");
            Signature[] as=Build.VERSION.SDK_INT>=28&&a.signingInfo!=null?a.signingInfo.getApkContentsSigners():a.signatures;
            Signature[] bs=Build.VERSION.SDK_INT>=28&&b.signingInfo!=null?b.signingInfo.getApkContentsSigners():b.signatures;
            if(as==null||bs==null||as.length==0||!new HashSet<>(Arrays.asList(as)).equals(new HashSet<>(Arrays.asList(bs))))
                throw new IOException("Подпись APK не совпадает. Обновление запрещено.");
            File output=new File(context.getCacheDir(),"update.apk");
            if(!temp.renameTo(output))throw new IOException("Не удалось сохранить обновление");
        }finally{temp.delete();}
    }
}
