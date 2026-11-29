package com.dwinovo.numen.pathing.api;

import java.util.concurrent.TimeUnit;

/**
 * 宿主能调的搜索参数。眼下只有一个:首段搜索想多久(出厂 200 毫秒,见 {@code Allowance#FIRST_NANOS} 的说明)。
 *
 * <p>首段时间一到,搜索把手里离目标最近的半程交出去让身体先动。机器慢或地形复杂时,200 毫秒里还没搜到绕开水面的岸,
 * 半程就已经朝着直线下了水——想得久一点,路线好一点,起步晚一点,这个取舍留给服主。任何线程可读可写。
 */
public final class SearchTuning {

    /** 出厂的首段时限。 */
    public static final long DEFAULT_FIRST_NANOS = TimeUnit.MILLISECONDS.toNanos(200);
    private static final long MIN_MILLIS = 50;
    private static final long MAX_MILLIS = 5000;

    private static volatile long firstNanos = DEFAULT_FIRST_NANOS;

    private SearchTuning() {}

    /** 首段搜索的时限(纳秒)。 */
    public static long firstNanos() {
        return firstNanos;
    }

    /** 设首段搜索的时限(毫秒),夹在 50 到 5000 之间。 */
    public static void firstMillis(long millis) {
        firstNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(MIN_MILLIS, Math.min(MAX_MILLIS, millis)));
    }
}
