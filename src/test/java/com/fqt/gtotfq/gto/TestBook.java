package com.fqt.gtotfq.gto;

import java.util.HashMap;
import java.util.Map;
import java.util.zip.CRC32;

/** A small invented book in the pack's key format. */
final class TestBook {
    private final Map<String, Map<String, String>> languages = new HashMap<>();

    static String key(String place, String chinese) {
        CRC32 crc = new CRC32();
        crc.update(chinese.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return "gtocore.quest." + place + "." + String.format("%08x", crc.getValue());
    }

    TestBook line(String place, String chinese) {
        languages.computeIfAbsent("zh_cn", code -> new HashMap<>()).put(key(place, chinese), chinese);
        return this;
    }

    TestBook translated(String language, String place, String chinese, String text) {
        line(place, chinese);
        languages.computeIfAbsent(language, code -> new HashMap<>()).put(key(place, chinese), text);
        return this;
    }

    TestBook label(String name, String chinese, String english) {
        languages.computeIfAbsent("zh_cn", code -> new HashMap<>()).put("gtocore.questbook." + name, chinese);
        if (english != null) languages.computeIfAbsent("en_us", code -> new HashMap<>()).put("gtocore.questbook." + name, english);
        return this;
    }

    GtoBook build() { return new GtoBook(languages); }

    static GtoBook sample() {
        return new TestBook()
                .line("book", "Test Book")
                .line("group.main", "主线")
                .line("second", "2. 河边磨坊").line("second", "Steam")
                .line("second.boiler", "锅炉").line("second.boiler", "把水倒进锅炉里，然后点火").line("second.boiler", "小心{高温}")
                .line("first", "1. 林中小屋").line("first", "Hello!")
                .line("first.axe", "石斧").line("first.axe", "先找一些燧石和木棍").line("first.axe", "用[item]砍树")
                .line("first.formula", "E=mc")
                .translated("en_us", "extra", "小贴士", "Tips")
                .translated("en_us", "extra.chat", "加入我们的聊天室", "Join our chat room today")
                .translated("ru_ru", "extra.chat", "加入我们的聊天室", "Присоединяйтесь к чату")
                .translated("en_us", "extra.broken", "用{锤子}敲", "Hit it with a hammer")
                .label("detail.tasks", "任务", "Quest")
                .label("status.progress", "已收集 %s/%s", null)
                .label("edit.delete", "删除", "Delete")
                .build();
    }
}
