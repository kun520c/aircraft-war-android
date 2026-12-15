package edu.hitsz.aircraftwar.android;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 名称系统：全局唯一的「玩家昵称」来源。
 *
 * <p>所有地方都以这里为准：
 * <ul>
 *   <li>单机：成绩入库时的 display_name、本地排行榜显示；</li>
 *   <li>联机：游客昵称（服务端 guest_player.nickname）、房间成员列表、在线榜/历史；</li>
 *   <li>改名后：服务端 JOIN 实时读昵称，所以历史在线成绩也会显示新名字。</li>
 * </ul>
 *
 * <p>存储用 SharedPreferences（键值对，适合单个配置），文件/键名沿用实验三的约定，
 * 老版本存过的昵称自动生效。
 */
public final class NameStore {

    private static final String PREFS = "player";
    private static final String KEY = "nickname";
    public static final String DEFAULT = "玩家";

    private NameStore() {
    }

    public static String get(Context context) {
        String name = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, DEFAULT);
        return (name == null || name.isEmpty()) ? DEFAULT : name;
    }

    public static void save(Context context, String name) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, name).apply();
    }

    /**
     * 规范化 + 校验，规则与服务端 {@code Nickname.normalize} 一致：
     * 首尾空白去掉；1–20 个 Unicode 码点；只允许汉字（Han 文字）、ASCII 字母、数字、下划线；
     * 内部空格、控制字符、emoji 都拒绝。
     *
     * @return 规范化后的昵称；不合法时返回 null
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            if (Character.isISOControl(cp)) {
                return null;
            }
            i += Character.charCount(cp);
        }

        int start = 0;
        int end = raw.length();
        while (start < end && Character.isSpaceChar(raw.charAt(start))) {
            start++;
        }
        while (end > start && Character.isSpaceChar(raw.charAt(end - 1))) {
            end--;
        }
        String name = raw.substring(start, end);

        int length = name.codePointCount(0, name.length());
        if (length < 1 || length > 20) {
            return null;
        }
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            boolean ascii = cp < 128
                    && (Character.isLetterOrDigit((char) cp) || cp == '_');
            boolean han = Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
                    && Character.isLetter(cp);
            if (!ascii && !han) {
                return null;
            }
            i += Character.charCount(cp);
        }
        return name;
    }
}
