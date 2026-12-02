package dev.zhimo.ime;

import dev.zhimo.ime.core.Candidate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class DouyinBoardChecks {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void run() {
        long now = 1700000000000L;
        HotWords.Pack board = new HotWords.Pack(now, HotWords.MIRROR, Arrays.asList(
                new HotWords.Word("山海情深", "shan'hai'qing'shen"),
                new HotWords.Word("山海", "shan'hai"),
                new HotWords.Word("山海情", "shan'hai'qing"),
                new HotWords.Word("山海晴", "shan'hai'qing")));
        Candidate memory = new Candidate("山海", "shan'hai", 7, "pinned");
        Candidate correction = new Candidate("上海", "shang'hai", 7).corrected("shanghai", 7);
        Candidate normal = new Candidate("晒", "shai", 4);
        List<Candidate> base = Arrays.asList(memory, correction, normal);
        List<Candidate> matches = board.rank(base, "shanhaiqing", false, "", now);
        require(matches.get(0) == memory && matches.get(1) == correction && matches.get(3) == normal,
                "board cannot reorder memory, correction or ordinary choices");
        require(matches.size() == 4 && matches.get(2).text.equals("山海情")
                && matches.get(2).trend == Candidate.Trend.DOUYIN_BOARD
                && matches.get(2).consumed == "shanhaiqing".length(), "one best reading, board order breaks ties");
        Candidate nativeMatch = new Candidate("山海情", "shan'hai'qing", 11, 5.0, new int[]{19});
        List<Candidate> duplicate = board.rank(Arrays.asList(memory, correction, normal, nativeMatch), "shanhaiqing", false, "", now);
        require(duplicate.size() == 4 && duplicate.get(2).tokens[0] == 19 && duplicate.get(3) == normal,
                "existing full match moves once and retains the native token");
        List<Candidate> head = Arrays.asList(nativeMatch, new Candidate("山海晴", "shan'hai'qing", 11));
        require(board.rank(head, "shanhaiqing", false, "", now).get(0) == nativeMatch,
                "higher ranked matching local words keep their identity and position");
        require(board.rank(Collections.singletonList(memory), "shanhaiqing", false, "", now).size() == 1
                && board.rank(Collections.emptyList(), "shanhaiqing", false, "", now).isEmpty(),
                "no board result until two local choices exist");
        require(board.rank(base, "xxxx", false, "", now) == base
                && board.rank(base, "746", true, "li'", now) == base,
                "unrelated input and mismatched T9 locks leave the row alone");
        require(board.rank(base, "shq", false, "", now).get(2).text.equals("山海情")
                && board.rank(base, "7426424", true, "shan'", now).get(2).text.equals("山海情深"),
                "QWERTY initials and a correctly locked two-syllable T9 prefix match");
        require(board.rank(base, "shanhai", false, "", now).get(2).text.equals("山海情深"),
                "head duplicate is skipped and a fresh two-syllable prefix can match");
        require(board.rank(base, "shanhai", false, "", now + 3 * HotWords.DAY) == base
                && board.rank(base, "shanhaiqing", false, "", now + 3 * HotWords.DAY).get(2).text.equals("山海情"),
                "older boards require a full word or input covering each syllable");
        require(board.rank(base, "shanhaiqing", false, "", now + 7 * HotWords.DAY) == base
                && board.rank(base, "shanhaiqing", false, "", now - 2 * 3600000) == base,
                "expired and future-dated boards cannot fill the slot");
        HotWords.Pack exported = new HotWords.Pack(now, HotWords.OFFICIAL, board.words);
        HotWords.Pack file = new HotWords.Pack(now, HotWords.FILE, board.words);
        require(exported.rank(base, "shq", false, "", now).get(2).trend == Candidate.Trend.DOUYIN_BOARD
                && file.rank(Collections.emptyList(), "shq", false, "", now).get(0).trend == Candidate.Trend.LOCAL_PACK,
                "official exports use the same slot, local imports keep their original recall");
    }
}
