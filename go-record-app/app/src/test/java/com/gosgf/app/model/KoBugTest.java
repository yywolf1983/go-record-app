package com.gosgf.app.model;

import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

import java.lang.reflect.Field;

public class KoBugTest {
    private GoBoard board;

    @Before
    public void setUp() {
        board = new GoBoard();
    }

    private String koInfo() throws Exception {
        Field f = GoBoard.class.getDeclaredField("koMove");
        f.setAccessible(true);
        Object m = f.get(board);
        return m == null ? "null" : m.toString();
    }

    /**
     * 构造一个“真正会提子”的单劫（原用例构造有误：白(2,3) 回提时黑(2,2) 仍有 (2,1) 的气，
     * 那一手实际上是自杀，不会被提子，因此无法构成劫）。
     *
     * 本用例采用标准劫形：
     *   白 A(5,5) 仅剩 P(6,5) 一口气；P 的其余邻居 (6,4)(6,6)(7,5) 均为白。
     *   黑落 P 提掉 A，且黑 P 仅剩 A 空出的那一口气 -> 形成劫。
     *   白随即在 A 回提黑 P，盘面回到落 P 前 -> 必须被拦截，并提示“打劫”。
     */
    @Test
    public void testKoRetryBlocked() throws Exception {
        board.placeStone(4, 5);   // 1 黑
        board.placeStone(5, 5);   // 2 白 A（将来被提的劫子）
        board.placeStone(5, 4);   // 3 黑
        board.placeStone(6, 4);   // 4 白
        board.placeStone(5, 6);   // 5 黑
        board.placeStone(6, 6);   // 6 白
        board.placeStone(9, 9);   // 7 黑（无关占位，保持轮次）
        board.placeStone(7, 5);   // 8 白（封住 P 的右气）
        assertTrue("黑应在 (6,5) 提掉白(5,5) 形成劫", board.placeStone(6, 5)); // 9
        System.out.println("DEBUG koMove after capture = " + koInfo());

        boolean retry = board.placeStone(5, 5); // 10 白立即回提
        System.out.println("DEBUG retry result=" + retry + " err=" + board.getLastErrorMessage());
        assertFalse("打劫不能立即回提 (5,5) 应被拦", retry);
        assertEquals("应提示打劫禁着", "此处为打劫，不能立即回提", board.getLastErrorMessage());
    }

    /**
     * 棋盘提示过滤依赖 isLegalMove：打劫立即回提点必须判为非法，且判定过程无副作用
     * （否则后台分析会在过滤提示时意外改动棋盘）。
     */
    @Test
    public void testIsLegalMoveRejectsKoRetryWithoutSideEffect() {
        board.placeStone(4, 5);   // 黑
        board.placeStone(5, 5);   // 白 A（劫子）
        board.placeStone(5, 4);   // 黑
        board.placeStone(6, 4);   // 白
        board.placeStone(5, 6);   // 黑
        board.placeStone(6, 6);   // 白
        board.placeStone(9, 9);   // 黑（无关占位）
        board.placeStone(7, 5);   // 白
        assertTrue("黑应在 (6,5) 提劫", board.placeStone(6, 5));

        int[][] before = board.getBoardSnapshot();
        int playerBefore = board.getCurrentPlayer();
        int movesBefore = board.getCurrentMoveIndex();

        assertFalse("打劫立即回提点 (5,5) 应判为非法", board.isLegalMove(5, 5));

        assertArrayEquals("合法性判定不得改变棋盘", before, board.getBoardSnapshot());
        assertEquals("合法性判定不得改变行棋方", playerBefore, board.getCurrentPlayer());
        assertEquals("合法性判定不得写入棋谱", movesBefore, board.getCurrentMoveIndex());
    }
}
