package com.zfdang.zsmth_android.helpers;

import android.webkit.CookieManager;

/**
 * UTMP 三件套 cookie 读取: 兼容水木历次改版的 cookie 名。
 *
 * 旧: main[UTMPUSERID] / main[UTMPKEY] / main[UTMPNUM], 域 .newsmth.net
 * 2026-12-17: __Host-www2-UTMPUSERID / KEY / NUM, 域 www2.newsmth.net(host-only)
 * 2026-12-21: www2 关闭迁回 www, 新名 __Host-desktop-UTMPUSERID / KEY / NUM, 域 www.newsmth.net(host-only)
 *
 * __Host- 前缀是 host-only cookie, 只能在对应域读到。
 * 读取时优先取新名(desktop→www2), 取不到再回退旧名 main[], 保证各版本会话都能识别。
 */
public final class UtmpCookie {
    private UtmpCookie() {}

    private static final String[] KEYS_USER = {"__Host-desktop-UTMPUSERID=", "__Host-www2-UTMPUSERID=", "main[UTMPUSERID]="};
    private static final String[] KEYS_KEY = {"__Host-desktop-UTMPKEY=", "__Host-www2-UTMPKEY=", "main[UTMPKEY]="};
    private static final String[] KEYS_NUM = {"__Host-desktop-UTMPNUM=", "__Host-www2-UTMPNUM=", "main[UTMPNUM]="};

    /** 从完整 cookie 串里按候选名(新→旧)取第一个命中的值, 没有返回 null */
    private static String pick(String cookies, String[] keys) {
        if (cookies == null) return null;
        for (String key : keys) {
            for (String part : cookies.split(";")) {
                String p = part.trim();
                if (p.startsWith(key)) return p.substring(key.length());
            }
        }
        return null;
    }

    /** 从指定 URL 域读取 cookie 串后取某个值 */
    public static String read(String url, String[] keys) {
        try {
            String cookies = CookieManager.getInstance().getCookie(url);
            return pick(cookies, keys);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String readUserId(String url) { return read(url, KEYS_USER); }
    public static String readKey(String url) { return read(url, KEYS_KEY); }
    public static String readNum(String url) { return read(url, KEYS_NUM); }

    /** 从已有 cookie 串直接取值(不再次读 CookieManager) */
    public static String pickUserId(String cookies) { return pick(cookies, KEYS_USER); }
    public static String pickKey(String cookies) { return pick(cookies, KEYS_KEY); }
    public static String pickNum(String cookies) { return pick(cookies, KEYS_NUM); }

    /** 判断 cookie 名是否属于 UTMP 三件套(历次名字都算) */
    public static boolean isUtmpName(String name) {
        if (name == null) return false;
        return name.startsWith("__Host-desktop-UTMP") || name.startsWith("__Host-www2-UTMP")
            || name.startsWith("main[UTMP");
    }

    public static final String DOMAIN_NEW = "www.newsmth.net";
    public static final String URL_NEW = "https://www.newsmth.net/";
    private static final String[] NAMES_NEW = {"__Host-desktop-UTMPUSERID", "__Host-desktop-UTMPKEY", "__Host-desktop-UTMPNUM"};
    private static final String[] NAMES_OLD = {"main[UTMPUSERID]", "main[UTMPKEY]", "main[UTMPNUM]"};

    /** 把三件套写入 WebView cookie(新名 host-only + 旧名兜底都写)。expire=true 则为过期清除。 */
    public static void writeTriple(CookieManager cm, String userId, String key, String num, boolean expire) {
        String[] vals = {userId, key, num};
        // 新名: __Host- 要求 Secure + Path=/ + 不能带 Domain, 必须用 www URL 写
        for (int i = 0; i < 3; i++) {
            String tail = expire
                ? "=; Path=/; Secure; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT"
                : "=" + vals[i] + "; Path=/; Secure";
            try { cm.setCookie(URL_NEW, NAMES_NEW[i] + tail); } catch (Throwable ignore) {}
        }
        // 旧名: .newsmth.net 域, 兼容仍在用旧域的逻辑
        String domain = ".newsmth.net";
        String oldTail = expire
            ? "=; Path=/; Domain=" + domain + "; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT"
            : "; Path=/; Domain=" + domain;
        for (int i = 0; i < 3; i++) {
            String value = expire ? NAMES_OLD[i] + oldTail : NAMES_OLD[i] + "=" + vals[i] + oldTail;
            try { cm.setCookie(domain, value); } catch (Throwable ignore) {}
        }
        try { cm.flush(); } catch (Throwable ignore) {}
    }
}
