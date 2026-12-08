package dev.allofus.fusioncore;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 崩溃记录：接管未捕获异常，先落一份文件再交给系统默认处理。
 * 位置：/storage/emulated/0/FusionCore/launcher/crash/crash-<时间>.log
 * 这样即使启动器自己崩了，用户也不用连电脑也能把记录导出来。
 */
public final class CrashHandler implements Thread.UncaughtExceptionHandler {

    private static Context sAppContext;

    private final Thread.UncaughtExceptionHandler previous;

    private CrashHandler(Thread.UncaughtExceptionHandler previous) {
        this.previous = previous;
    }

    static File crashDir(Context c) {
        try {
            return new File(new File(Environment.getExternalStorageDirectory(), "FusionCore/launcher"), "crash");
        } catch (Throwable t) {
            return new File(c.getFilesDir(), "crash");
        }
    }

    static void install(Context c) {
        final Context app = c.getApplicationContext();
        sAppContext = app;
        Thread.UncaughtExceptionHandler cur = Thread.getDefaultUncaughtExceptionHandler();
        if (cur instanceof CrashHandler) return;
        Thread.setDefaultUncaughtExceptionHandler(new CrashHandler(cur));
    }

    @Override
    public void uncaughtException(Thread thread, Throwable ex) {
        try {
            File dir = crashDir(null);
            if (!dir.isDirectory()) dir.mkdirs();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File out = new File(dir, "crash-" + ts + ".log");

            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            pw.println("时间: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            pw.println("线程: " + (thread == null ? "?" : thread.getName()));
            pw.println("设备: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                    + " / Android " + android.os.Build.VERSION.RELEASE);
            pw.println("----------");
            if (ex != null) ex.printStackTrace(pw);
            pw.flush();

            Fs.writeAllText(out, sw.toString());
        } catch (Throwable ignored) {
        }

        // 崩溃时自动打一份诊断包（含启动器日志 + BepInEx 日志 + 这条崩溃记录）
        try {
            Context app = sAppContext;
            if (app != null) {
                AppLog.e("Crash", "未捕获异常，准备自动导出诊断包", ex);
                AppLog.exportBundle(app, "崩溃自动导出");
            }
        } catch (Throwable ignored) {
        }

        if (previous != null) previous.uncaughtException(thread, ex);
    }
}
