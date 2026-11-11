package edu.hitsz.aircraftwar.server.account;

import java.util.regex.Pattern;

public final class Nickname {

    // Han 还包含部首和迭代符号；只取 Lo 文字，避免将这些符号当作汉字放行。
    private static final Pattern ALLOWED = Pattern.compile("[[\\p{IsHan}&&\\p{Lo}]A-Za-z0-9_]+");

    private Nickname() {
    }

    public static String normalize(String raw) {
        // 首尾换行和制表符也不能作为可去除空白被忽略。
        if (raw == null || raw.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("昵称不能包含控制字符");
        }

        int start = 0;
        int end = raw.length();

        // Java 21 的 isSpaceChar 包含设计约定的 19 种空白，包括不换行空格。
        while (start < end && Character.isSpaceChar(raw.charAt(start))) {
            start++;
        }

        while (end > start && Character.isSpaceChar(raw.charAt(end - 1))) {
            end--;
        }

        String nickname = raw.substring(start, end);
        int length = nickname.codePointCount(0, nickname.length());

        // 白名单也拒绝内部空白、Emoji 和未配对代理项；扩展区汉字按一个码点计数。
        if (length < 1 || length > 20 || !ALLOWED.matcher(nickname).matches()) {
            throw new IllegalArgumentException("昵称须为 1–20 个汉字、ASCII 字母、数字或下划线");
        }

        return nickname;
    }
}
