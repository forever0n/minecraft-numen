package com.dwinovo.numen.nav;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import com.dwinovo.numen.Constants;
import com.dwinovo.numen.api.NumenPaths;
import com.dwinovo.numen.pathing.api.SearchTuning;

/**
 * 服主对"赶路"的开关,{@code config/numen/server/walking.properties}。赶路是模型直接叫的 {@code numen.move.walk}、
 * {@code away}、{@code follow};动手的活(挖矿、建造)替自己走过去的那一趟不归这里管,照旧可挖可搭。
 * <ul>
 *   <li>{@code travel_dig}、{@code travel_place}:赶路时许不许顺手挖、许不许垫方块。这一份构建默认都关:只走现成的路,
 *       走不通以"要改地形才有路"收场,说清要挖几格、放几格——要不要挖由模型明着用 {@code numen.work.dig} 决定;</li>
 *   <li>{@code travel_wade_penalty}:赶路时水里每走一格另加的罚分(刻)。出厂是 3,这一份默认 20:水里本来就比岸上慢两三倍,
 *       罚分高了,限时的搜索会更早去试岸上的路,而不是朝着目标直线下水;</li>
 *   <li>{@code first_search_ms}:首段搜索想多久(毫秒,50 到 5000)。出厂 200。对所有走路的活都起作用,不只是赶路。</li>
 * </ul>
 *
 * <p>没有这个文件就按默认值写一份;旧文件里缺的项补在末尾。文件改了不用重启:每隔几秒看一眼修改时间。只在主线程上读。
 */
public final class WalkingConfig {

    private static final String FILE = "walking.properties";
    private static final long RECHECK_NANOS = 5_000_000_000L;
    private static final double DEFAULT_WADE_PENALTY = 20.0;
    private static final double MAX_WADE_PENALTY = 200.0;
    private static final long DEFAULT_FIRST_SEARCH_MS = 200;

    /** 每一项、它的默认值、写进文件时的说明。顺序就是文件里的顺序。 */
    private static final Map<String, String[]> KEYS = keys();

    private static boolean travelDig;
    private static boolean travelPlace;
    private static double travelWadePenalty = DEFAULT_WADE_PENALTY;
    private static long loadedStamp = Long.MIN_VALUE;
    private static long checkedAt;
    private static boolean checked;

    private WalkingConfig() {}

    /** 赶路时许不许顺手挖。 */
    public static boolean travelDig() {
        refresh();
        return travelDig;
    }

    /** 赶路时许不许垫方块(搭桥、垫柱、垫脚)。 */
    public static boolean travelPlace() {
        refresh();
        return travelPlace;
    }

    /** 赶路时水里每走一格另加的罚分(刻)。 */
    public static double travelWadePenalty() {
        refresh();
        return travelWadePenalty;
    }

    private static Map<String, String[]> keys() {
        Map<String, String[]> keys = new LinkedHashMap<>();
        keys.put("travel_dig", new String[] {"false",
                "false: a trip only uses ground that is already walkable and fails with the blocks it would take."});
        keys.put("travel_place", new String[] {"false", "false: a trip never bridges, pillars or places a step."});
        keys.put("travel_wade_penalty", new String[] {String.valueOf(DEFAULT_WADE_PENALTY),
                "Extra cost in ticks for every block of water on a trip (upstream default 3). Higher = prefers the shore."});
        keys.put("first_search_ms", new String[] {String.valueOf(DEFAULT_FIRST_SEARCH_MS),
                "How long the first route search may think before the body starts moving, 50-5000 (upstream default 200)."
                        + " Applies to every walk, not only trips."});
        return keys;
    }

    private static void refresh() {
        long now = System.nanoTime();
        if (checked && now - checkedAt < RECHECK_NANOS) {
            return;
        }
        checked = true;
        checkedAt = now;
        Path file = NumenPaths.config().resolve("server").resolve(FILE);
        try {
            Properties props = new Properties();
            if (Files.exists(file)) {
                try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    props.load(in);
                }
            }
            if (complete(file, props)) {
                // 补过缺的项,文件变了:按新的再读一遍
                props.clear();
                try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    props.load(in);
                }
            }
            long stamp = Files.getLastModifiedTime(file).toMillis();
            if (stamp == loadedStamp) {
                return;
            }
            travelDig = Boolean.parseBoolean(value(props, "travel_dig"));
            travelPlace = Boolean.parseBoolean(value(props, "travel_place"));
            travelWadePenalty = Math.max(0, Math.min(MAX_WADE_PENALTY,
                    number(value(props, "travel_wade_penalty"), DEFAULT_WADE_PENALTY)));
            long firstSearchMs = (long) number(value(props, "first_search_ms"), DEFAULT_FIRST_SEARCH_MS);
            SearchTuning.firstMillis(firstSearchMs);
            loadedStamp = stamp;
            Constants.LOG.info("[numen-task] 赶路的开关 {}: travel_dig={} travel_place={} travel_wade_penalty={} first_search_ms={}",
                    file, travelDig, travelPlace, travelWadePenalty, SearchTuning.firstNanos() / 1_000_000L);
        } catch (IOException e) {
            // 读不了就按最保守的来:不挖不放,别的按默认
            travelDig = false;
            travelPlace = false;
            travelWadePenalty = DEFAULT_WADE_PENALTY;
            Constants.LOG.warn("[numen-task] 读不了 {},赶路按不挖不放: {}", file, e.toString());
        }
    }

    private static String value(Properties props, String key) {
        return props.getProperty(key, KEYS.get(key)[0]).trim();
    }

    private static double number(String text, double fallback) {
        try {
            double value = Double.parseDouble(text);
            return Double.isFinite(value) ? value : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 文件里缺的项按默认值补在末尾(文件不存在就整份写出来)。补过返回 true。 */
    private static boolean complete(Path file, Properties props) throws IOException {
        StringBuilder missing = new StringBuilder();
        boolean fresh = !Files.exists(file);
        if (fresh) {
            missing.append("# Travel = numen.move.walk / away / follow called by the companion's brain.\n")
                    .append("# Work that walks to its own target (mining, building) keeps digging and building as before.\n");
        }
        for (Map.Entry<String, String[]> key : KEYS.entrySet()) {
            if (!props.containsKey(key.getKey())) {
                missing.append("# ").append(key.getValue()[1]).append('\n')
                        .append(key.getKey()).append('=').append(key.getValue()[0]).append('\n');
            }
        }
        if (missing.isEmpty()) {
            return false;
        }
        Files.createDirectories(file.getParent());
        String text = (fresh ? "" : "\n") + missing;
        Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        return true;
    }
}
