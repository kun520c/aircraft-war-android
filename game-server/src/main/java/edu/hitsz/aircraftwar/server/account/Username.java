package edu.hitsz.aircraftwar.server.account;

import java.util.Locale;
import java.util.regex.Pattern;

public final class Username {

    private static final Pattern ALLOWED = Pattern.compile("[A-Za-z][A-Za-z0-9_]{3,31}");

    private Username() {
    }

    public static String normalize(String raw) {
        // 先校验 ASCII 输入，拒绝空格；不能把非法字符经过大小写转换变成合法登录名。
        if (raw == null || !ALLOWED.matcher(raw).matches()) {
            throw new IllegalArgumentException("用户名须为 4–32 个 ASCII 字母、数字或下划线，且以字母开头");
        }

        return raw.toLowerCase(Locale.ROOT);
    }
}
