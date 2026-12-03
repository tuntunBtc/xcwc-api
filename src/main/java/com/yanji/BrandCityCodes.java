package com.yanji;

import java.util.Map;
import java.util.Set;

public final class BrandCityCodes {
    private static final Map<String, String> CODES = Map.ofEntries(
        Map.entry("杭州", "HANGZHOU"),
        Map.entry("北京", "BEIJING"),
        Map.entry("上海", "SHANGHAI"),
        Map.entry("广州", "GUANGZHOU"),
        Map.entry("深圳", "SHENZHEN"),
        Map.entry("南京", "NANJING"),
        Map.entry("苏州", "SUZHOU"),
        Map.entry("成都", "CHENGDU"),
        Map.entry("重庆", "CHONGQING"),
        Map.entry("西安", "XIAN"),
        Map.entry("武汉", "WUHAN"),
        Map.entry("长沙", "CHANGSHA"),
        Map.entry("宁波", "NINGBO"),
        Map.entry("温州", "WENZHOU"),
        Map.entry("嘉兴", "JIAXING"),
        Map.entry("湖州", "HUZHOU"),
        Map.entry("绍兴", "SHAOXING"),
        Map.entry("金华", "JINHUA"),
        Map.entry("衢州", "QUZHOU"),
        Map.entry("舟山", "ZHOUSHAN"),
        Map.entry("台州", "TAIZHOU"),
        Map.entry("丽水", "LISHUI"),
        Map.entry("洛阳", "LUOYANG")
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
}
