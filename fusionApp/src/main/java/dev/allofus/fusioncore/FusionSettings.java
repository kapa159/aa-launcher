package dev.allofus.fusioncore;

import android.content.Context;
import android.content.SharedPreferences;

public final class FusionSettings {
    private static final String PREFS_NAME = "fusion_settings";
    private static final String KEY_DOWNLOAD_UNSTRIPPED_LIBUNITY = "download_unstripped_libunity";
    private static final String KEY_ACTIVITY_OVERRIDE = "activity_override";
    private static final String KEY_LIBUNITY_SOURCE = "libunity_source";
    private static final String KEY_CUSTOM_PACK_PASSWORD = "custom_pack_password";

    /** 额外自定义资源包的解压密码（发布包默认 0721）。 */


    /** 未剥离 libunity 的来源：bundled(随包) / online(镜像) / official(官方直连)。 */
    public static String getLibUnitySource(Context context) {
        return prefs(context).getString(KEY_LIBUNITY_SOURCE, "bundled");
    }

    public static void setLibUnitySource(Context context, String source) {
        String v = source == null ? "bundled" : source.trim();
        if (!"bundled".equals(v) && !"online".equals(v) && !"official".equals(v)) {
            v = "bundled";
        }
        prefs(context).edit().putString(KEY_LIBUNITY_SOURCE, v).apply();
    }

    private FusionSettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean getUseUnstrippedLibUnityForGame(Context context, String targetPackage) {
        return prefs(context).getBoolean(targetPackage + ":" + KEY_DOWNLOAD_UNSTRIPPED_LIBUNITY, true);
    }

    public static void setUseUnstrippedLibUnityForGame(Context context, String targetPackage, boolean enabled) {
        prefs(context).edit().putBoolean(targetPackage + ":" + KEY_DOWNLOAD_UNSTRIPPED_LIBUNITY, enabled).apply();
    }

    public static String getActivityOverrideForGame(Context context, String targetPackage) {
        return prefs(context).getString(targetPackage + ":" + KEY_ACTIVITY_OVERRIDE, context.getString(R.string.settings_automatic));
    }

    public static void setActivityOverrideForGame(Context context, String targetPackage, String activityName) {
        prefs(context).edit().putString(targetPackage + ":" + KEY_ACTIVITY_OVERRIDE, activityName).apply();
    }
}
