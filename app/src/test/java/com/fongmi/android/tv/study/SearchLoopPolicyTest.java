package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class SearchLoopPolicyTest {

    private static SubtitleTimeline.Row row(long start, long end) {
        return new SubtitleTimeline.Row(new SubtitleTimeline.Cue(start, end, "word"), null);
    }

    @Test public void buildsPaddedMergedSegments() {
        List<SubtitleTimeline.Row> rows = Arrays.asList(
                row(1000, 2000), row(2200, 2900),   // 间隔 200 < 300 合并
                row(6000, 7000),                    // 独立段
                row(6100, 6800),                    // 重叠合并
                row(3000, 3000)                     // 无效区间过滤
        );
        List<SearchLoopPolicy.Segment> segs = SearchLoopPolicy.buildSegments(rows, 120, 250);
        assertEquals(2, segs.size());
        assertEquals(880, segs.get(0).startMs);
        assertEquals(3150, segs.get(0).endMs);
        assertEquals(5880, segs.get(1).startMs);
        assertEquals(7250, segs.get(1).endMs);
    }

    @Test public void emptyOrInvalidRows() {
        assertTrue(SearchLoopPolicy.buildSegments(null).isEmpty());
        assertTrue(SearchLoopPolicy.buildSegments(Collections.singletonList(row(500, 500))).isEmpty());
    }

    @Test public void nearestStartFromCurrentPosition() {
        List<SearchLoopPolicy.Segment> segs = SearchLoopPolicy.buildSegments(
                Arrays.asList(row(1000, 2000), row(6000, 7000), row(12000, 13000)));
        assertEquals(0, SearchLoopPolicy.nearestStartIndex(segs, 500));
        assertEquals(1, SearchLoopPolicy.nearestStartIndex(segs, 3000));
        assertEquals(2, SearchLoopPolicy.nearestStartIndex(segs, 9000));
        assertEquals(0, SearchLoopPolicy.nearestStartIndex(segs, 20000));
    }

    @Test public void tickRepeatsThenAdvancesAndWraps() {
        List<SearchLoopPolicy.Segment> segs = SearchLoopPolicy.buildSegments(
                Arrays.asList(row(1000, 2000), row(6000, 7000)), 0, 0);
        // 保护窗内不跳
        SearchLoopPolicy.Decision guarded = SearchLoopPolicy.tick(segs, 0, 0, 2, 2100, 1000, 1200);
        assertEquals(SearchLoopPolicy.ACTION_NONE, guarded.action);
        // 第一段结束，repeat=2 → 回本段起点
        SearchLoopPolicy.Decision rep = SearchLoopPolicy.tick(segs, 0, 0, 2, 2100, 2000, 1000);
        assertEquals(SearchLoopPolicy.ACTION_REPEAT_SAME, rep.action);
        assertEquals(0, rep.index);
        assertEquals(1, rep.repeatsDone);
        assertEquals(1000, rep.seekCueMs);
        assertEquals(2000 + SearchLoopPolicy.SEEK_GUARD_MS, rep.guardUntilMs);
        // 第二遍结束 → 跳下一段
        SearchLoopPolicy.Decision next = SearchLoopPolicy.tick(segs, 0, 1, 2, 2100, 3000, 1000);
        assertEquals(SearchLoopPolicy.ACTION_NEXT_SEGMENT, next.action);
        assertEquals(1, next.index);
        assertEquals(0, next.repeatsDone);
        assertEquals(6000, next.seekCueMs);
        // 末段结束 → 回首段循环
        SearchLoopPolicy.Decision wrap = SearchLoopPolicy.tick(segs, 1, 0, 1, 7100, 4000, 1000);
        assertEquals(SearchLoopPolicy.ACTION_NEXT_SEGMENT, wrap.action);
        assertEquals(0, wrap.index);
        assertEquals(1000, wrap.seekCueMs);
    }

    @Test public void seekPositionUsesCueOffset() {
        assertEquals(1120, SearchLoopPolicy.seekPositionFor(1000, 120, 60000));
        assertEquals(600, SearchLoopPolicy.seekPositionFor(1000, 120, 600));
        assertEquals(0, SearchLoopPolicy.seekPositionFor(0, -500, 60000));
    }
}
