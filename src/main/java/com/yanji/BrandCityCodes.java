package com.yanji;

import java.util.Map;
import java.util.Set;

/**
 * 统一城市编码表：采用「国标 GB/T 2260 省级 2 位字母码 + 市级 2~3 位首字母简拼」（直辖市直接 2 位）。
 * 跨省零撞车，省内重码（如浙江湖州）扩 3 位（ZJ-HUZ）。
 */
public final class BrandCityCodes {
    private static final Map<String, String> CODES = Map.ofEntries(
        Map.entry("北京", "BJ"),
        Map.entry("上海", "SH"),
        Map.entry("天津", "TJ"),
        Map.entry("重庆", "CQ"),
        Map.entry("杭州", "ZJ-HZ"),
        Map.entry("宁波", "ZJ-NB"),
        Map.entry("温州", "ZJ-WZ"),
        Map.entry("嘉兴", "ZJ-JX"),
        Map.entry("湖州", "ZJ-HUZ"),
        Map.entry("绍兴", "ZJ-SX"),
        Map.entry("金华", "ZJ-JH"),
        Map.entry("衢州", "ZJ-QZ"),
        Map.entry("舟山", "ZJ-ZS"),
        Map.entry("台州", "ZJ-TZ"),
        Map.entry("丽水", "ZJ-LS"),
        Map.entry("南京", "JS-NJ"),
        Map.entry("苏州", "JS-SZ"),
        Map.entry("扬州", "JS-YZ"),
        Map.entry("广州", "GD-GZ"),
        Map.entry("深圳", "GD-SZ"),
        Map.entry("黄山", "AH-HS"),
        Map.entry("成都", "SC-CD"),
        Map.entry("西安", "SN-XA"),
        Map.entry("武汉", "HB-WH"),
        Map.entry("长沙", "HN-CS"),
        Map.entry("洛阳", "HA-LY")
    );

    private BrandCityCodes() {}

    public static String code(String cityName) {
        return CODES.get(name(cityName));
    }

    static String name(String cityName) {
        String name = cityName == null ? "" : cityName.strip();
        return name.endsWith("市") ? name.substring(0, name.length() - 1) : name;
    }

    static Set<String> names() {
        return CODES.keySet();
    }

    public static Set<String> allNames() {
        return CODES.keySet();
    }
}
