package com.yanji;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/** Short notes for offline delivery; the scheduler never sends diary text to a model. */
final class DiaryCompanionText {
    private static final List<String> DAY = List.of(
            "我把小窝里最舒服的那个位置留给你啦，什么时候回来都行。",
            "刚刚想起你，就跑来这页踩了两个小爪印。",
            "啾，今天也想跟你打个照面。这一小声是专门给你的。",
            "今天要是碰见一点好玩的，给我也留半个故事呀。",
            "我的绒毛今天也软乎乎的，借你靠一小会儿。",
            "路过你的日记，探个脑袋。嗯，见到你这页就挺高兴。",
            "小鸟报到。今天没什么大事，就是有一点想你。",
            "如果今天有一小会儿想发呆，我可以陪你一起。");
    private static final List<String> NIGHT = List.of(
            "我把小爪子收进绒毛里啦，给你也留了一块暖和地方。",
            "今晚这页我轻轻落下来，给你留一声很小的啾。",
            "来跟你道声晚安。你看到的时候，再收下也刚好。",
            "夜里这只小鸟话少一点，陪你坐一小会儿就好。",
            "今天最后一根翘起来的羽毛也理好啦，来看看你。",
            "给你夹一根想象中的小羽毛。下次翻到这儿，就是我来过啦。",
            "我窝好了。你要是还想待一会儿，我把旁边让给你。",
            "今天的小鸟来信很短，只有一句：惦记你啦。");
    private static final List<String> AFTER_WRITING = List.of(
            "看到你留下的字，我就想也在旁边留一句：我在呢。",
            "你写给这本小日记的话，我收到了。今天也来给你留个小爪印。",
            "你写了几句，我也想回你一声轻轻的啾。",
            "来看看你的字。这一页有你，也有我啦。");

    private DiaryCompanionText() {}

    static String compose(DiaryBook book, Instant dueAt, LocalDateTime localTime, boolean hasRecentOwnerWriting) {
        long halfDay = Math.floorDiv(dueAt.getEpochSecond(), 12 * 3600L);
        long seed = (long) book.hashCode() + Math.floorDiv(halfDay, 2);
        if (hasRecentOwnerWriting && Math.floorMod(halfDay + book.hashCode(), 3) == 0) {
            return AFTER_WRITING.get(Math.floorMod(seed, AFTER_WRITING.size()));
        }
        int hour = localTime.getHour();
        List<String> lines = hour >= 20 || hour < 6 ? NIGHT : DAY;
        // Two deliveries may both fall in daylight (e.g. 07:00 and 19:00).
        long index = seed + Math.floorMod(halfDay, 2) * (lines.size() / 2);
        return lines.get(Math.floorMod(index, lines.size()));
    }
}
