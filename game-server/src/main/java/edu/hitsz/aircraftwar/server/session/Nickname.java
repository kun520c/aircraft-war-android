package edu.hitsz.aircraftwar.server.session;

final class Nickname {
    private Nickname() {
    }

    static String normalize(String raw) {
        if (raw == null) {
            throw new SessionException(SessionException.Error.INVALID_NICKNAME);
        }
        // 先检查原始内容，避免首尾控制字符被去空白操作悄悄放行。
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch <= 0x1f || (ch >= 0x7f && ch <= 0x9f)) {
                throw new SessionException(SessionException.Error.INVALID_NICKNAME);
            }
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= raw.length() || !Character.isLowSurrogate(raw.charAt(i + 1))) {
                    throw new SessionException(SessionException.Error.INVALID_NICKNAME);
                }
                i++;
            } else if (Character.isLowSurrogate(ch)) {
                throw new SessionException(SessionException.Error.INVALID_NICKNAME);
            }
        }
        int start = 0;
        int end = raw.length();
        while (start < end && isTrimSpace(raw.charAt(start))) {
            start++;
        }
        while (end > start && isTrimSpace(raw.charAt(end - 1))) {
            end--;
        }
        int length = raw.codePointCount(start, end);
        if (length < 1 || length > 20) {
            throw new SessionException(SessionException.Error.INVALID_NICKNAME);
        }
        return raw.substring(start, end);
    }

    private static boolean isTrimSpace(char ch) {
        // 契约的空白集合包含不换行空格，与 String.strip() 的集合不同。
        return ch == 0x20 || ch == 0xa0 || ch == 0x1680
                || (ch >= 0x2000 && ch <= 0x200a)
                || ch == 0x2028 || ch == 0x2029 || ch == 0x202f
                || ch == 0x205f || ch == 0x3000;
    }
}
