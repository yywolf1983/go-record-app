package com.gosgf.app.view;

import com.gosgf.app.R;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.gosgf.app.model.GoBoard;
import com.gosgf.app.model.GoBoard.Position;

public class BoardView extends View {
    private static final int STAR_SIZE = 6; // 星位点大小，适当减小

    private int boardSize() {
        return board != null ? board.getBoardSize() : GoBoard.DEFAULT_BOARD_SIZE;
    }
    
    private GoBoard board;
    private float cellSize;
    private float boardWidth;
    private float boardHeight;
    private Paint boardPaint;
    private Paint linePaint;
    private Paint blackStonePaint;
    private Paint whiteStonePaint;
    private Paint starPaint;
    private Paint lastMovePaint;
    private Paint markPaint;
    private Paint branchStonePaint; // 分支虚影画笔

    private int boardWoodColor;
    private int boardFrameColor;
    private int boardLineColor;
    private int lastMoveColor;

    private OnBoardTouchListener touchListener;
    private OnBranchSelectListener branchSelectListener;
    private OnBranchDeleteListener branchDeleteListener;
    private OnMarkPlaceListener markPlaceListener;

    // 摆子模式
    private boolean isPlaceMode = false;
    private int lastPlaceX = -1; // 上一次摆子的位置
    private int lastPlaceY = -1;

    // 标记模式
    private boolean isMarkMode = false;

    // 死子标记模式
    private boolean isDeadStoneMarkMode = false;
    private int deadStonePlayer = 0; // 标记死子的玩家

    // 引擎分析候选点（KataGo 推荐落点）
    private java.util.List<AnalysisMark> analysisMarks = new java.util.ArrayList<>();

    // 领地估算模式
    private boolean isTerritoryMode = false;

    // 显示步数模式
    private boolean showMoveNumbers = false;

    // 虚影位置缓存
    private java.util.Map<String, GoBoard.Move> branchPositions;
    private java.util.Set<String> selectedBranchPositions; // 已选择的分支位置

    // 长按检测
    private long touchDownTime;
    private int touchDownX, touchDownY;
    private static final long LONG_PRESS_THRESHOLD = 500; // 长按阈值：300ms 太短，正常点按就会触发删分支

    // ===== 缩放 / 平移 =====
    /** 内容坐标 -> 屏幕坐标: screen = content * zoom + offset */
    private float zoom = 1f;
    private float offsetX = 0f;
    private float offsetY = 0f;
    private static final float MIN_ZOOM = 1f;
    private static final float MAX_ZOOM = 5f;
    /** 视角复位动画：基础时长 + 按放大倍数递增，最多 420ms */
    private static final long ZOOM_RESET_BASE_MS = 240;
    private static final long ZOOM_RESET_MAX_MS = 420;
    /** 单击判定阈值(dp)：超出即视为拖动平移，不落子 */
    private static final int TAP_SLOP_DP = 12;

    private ScaleGestureDetector scaleDetector;
    private float scaleLastFocusX, scaleLastFocusY;

    // 手势状态
    private boolean isDragging = false;        // 已进入拖动/缩放手势，本次按下不再落子
    private boolean isMultiTouch = false;      // 本次手势出现过多指
    private boolean touchInBoard = false;      // 按下点是否落在棋盘格上
    private float downScreenX, downScreenY;
    private float lastScreenX, lastScreenY;
    private float tapSlopPx;

    /** 视角动画（复位用），用户触摸时立即取消 */
    private ValueAnimator zoomAnimator;

    public interface OnBoardTouchListener {
        void onBoardTouch(int x, int y);
    }

    public interface OnBranchSelectListener {
        void onBranchSelect(GoBoard.Move branchMove);
    }

    public interface OnBranchDeleteListener {
        void onBranchDelete(GoBoard.Move branchMove);
    }

    public interface OnMarkPlaceListener {
        void onMarkPlace(int x, int y);
    }
    
    public BoardView(Context context) {
        super(context);
        init();
    }
    
    public BoardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }
    
    public BoardView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }
    
    private void init() {
        // 缓存主题配色
        boardWoodColor = ContextCompat.getColor(getContext(), R.color.board_background);
        boardFrameColor = ContextCompat.getColor(getContext(), R.color.board_frame);
        boardLineColor = ContextCompat.getColor(getContext(), R.color.board_line);
        lastMoveColor = ContextCompat.getColor(getContext(), R.color.last_move);

        // 初始化画笔
        boardPaint = new Paint();
        boardPaint.setColor(boardWoodColor);
        boardPaint.setStyle(Paint.Style.FILL);

        linePaint = new Paint();
        linePaint.setColor(boardLineColor);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2);

        blackStonePaint = new Paint();
        blackStonePaint.setColor(Color.BLACK);
        blackStonePaint.setStyle(Paint.Style.FILL);

        whiteStonePaint = new Paint();
        whiteStonePaint.setColor(Color.WHITE);
        whiteStonePaint.setStyle(Paint.Style.FILL);

        starPaint = new Paint();
        starPaint.setColor(boardLineColor);
        starPaint.setStyle(Paint.Style.FILL);

        lastMovePaint = new Paint();
        lastMovePaint.setColor(lastMoveColor);
        lastMovePaint.setStyle(Paint.Style.STROKE);
        lastMovePaint.setStrokeWidth(3);

        markPaint = new Paint();
        markPaint.setColor(lastMoveColor);
        markPaint.setStyle(Paint.Style.STROKE);
        markPaint.setStrokeWidth(2);

        branchStonePaint = new Paint();
        branchStonePaint.setStyle(Paint.Style.FILL);
        branchStonePaint.setAlpha(100); // 半透明

        branchPositions = new java.util.HashMap<>();
        selectedBranchPositions = new java.util.HashSet<>();

        tapSlopPx = TAP_SLOP_DP * getResources().getDisplayMetrics().density;

        // 双指缩放：只改 zoom/offset，绘制与命中都走同一套变换
        scaleDetector = new ScaleGestureDetector(getContext(),
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector detector) {
                        cancelZoomAnimation(); // 双指接管当前视角
                        scaleLastFocusX = detector.getFocusX();
                        scaleLastFocusY = detector.getFocusY();
                        return true;
                    }

                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        if (board == null) return false;

                        // 先跟随双指焦点平移，再以焦点为锚点缩放
                        float focusX = detector.getFocusX();
                        float focusY = detector.getFocusY();
                        offsetX += focusX - scaleLastFocusX;
                        offsetY += focusY - scaleLastFocusY;
                        scaleLastFocusX = focusX;
                        scaleLastFocusY = focusY;

                        float newZoom = clampZoom(zoom * detector.getScaleFactor());
                        // 焦点下的内容点保持不动
                        float anchorX = (focusX - offsetX) / zoom;
                        float anchorY = (focusY - offsetY) / zoom;
                        zoom = newZoom;
                        offsetX = focusX - anchorX * zoom;
                        offsetY = focusY - anchorY * zoom;

                        clampOffset();
                        invalidate();
                        return true;
                    }
                });
        scaleDetector.setQuickScaleEnabled(false);
    }
    
    public void setBoard(GoBoard board) {
        int oldSize = this.board != null ? this.board.getBoardSize() : -1;
        this.board = board;
        int newSize = board != null ? board.getBoardSize() : -1;
        // 切换棋盘大小（9/13/19路等）时缩放比例已无意义，回到 1x
        if (oldSize > 0 && newSize > 0 && oldSize != newSize) {
            zoom = MIN_ZOOM;
            offsetX = 0f;
            offsetY = 0f;
        }
        invalidate();
    }
    
    public void setOnBoardTouchListener(OnBoardTouchListener listener) {
        this.touchListener = listener;
    }

    public void setOnBranchSelectListener(OnBranchSelectListener listener) {
        this.branchSelectListener = listener;
    }

    public void setOnBranchDeleteListener(OnBranchDeleteListener listener) {
        this.branchDeleteListener = listener;
    }

    public void setOnMarkPlaceListener(OnMarkPlaceListener listener) {
        this.markPlaceListener = listener;
    }

    // 设置标记模式
    public void setMarkMode(boolean enabled) {
        this.isMarkMode = enabled;
        if (enabled) {
            isPlaceMode = false; // 关闭摆子模式
        }
    }

    // 获取标记模式状态
    public boolean isMarkMode() {
        return isMarkMode;
    }

    // 设置已选择的分支位置
    public void setSelectedBranchPosition(String positionKey) {
        selectedBranchPositions.clear();
        selectedBranchPositions.add(positionKey);
        invalidate();
    }

    // 设置领地估算模式
    public void setTerritoryMode(boolean enabled) {
        this.isTerritoryMode = enabled;
        invalidate();
    }

    // 获取领地估算模式状态
    public boolean isTerritoryMode() {
        return isTerritoryMode;
    }

    // 切换显示步数模式
    public void toggleMoveNumbers() {
        showMoveNumbers = !showMoveNumbers;
        invalidate();
    }

    // 获取显示步数模式状态
    public boolean isShowMoveNumbers() {
        return showMoveNumbers;
    }
    
    // 棋盘尺寸锁定区间（dp），避免被容器撑大或挤小
    private static final int MAX_BOARD_DP = 460;
    private static final int MIN_BOARD_DP = 280;
    /** 基础边距(dp)。margin 取 max(基础边距, min(w,h)/35)，保证边距对称、棋盘居中且最大化 */
    private static final int BASE_MARGIN_DP = 16;

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int size = Math.min(width, height);

        float density = getResources().getDisplayMetrics().density;
        int maxPx = (int) (MAX_BOARD_DP * density);
        int minPx = (int) (MIN_BOARD_DP * density);
        if (size > maxPx) size = maxPx;
        if (size < minPx) size = minPx;

        setMeasuredDimension(size, size);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        calculateLayout(w, h);
    }

    /** 根据棋盘大小动态重算布局(居中 + 最大化 + 对称边距)。
     *  切棋盘大小、尺寸变化时都要调用。
     *  要点: 四边预留 1.3*cellSize(=棋子半径cellSize/2 + 坐标区约cellSize*0.8 + 少许余量),
     *        避免小棋盘 cellSize 变大后棋子越出屏幕或坐标重叠到棋子。 */
    private void calculateLayout(int w, int h) {
        if (w <= 0 || h <= 0) return;
        int n = Math.max(2, boardSize());

        // 边距按 cellSize 比例预留: 棋子半径 ≈ cellSize/2, 加上坐标区 cellSize*0.8
        // 约束: cellSize * (N-1) + 2*1.3*cellSize <= min(w, h)
        //   => cellSize <= min(w,h) / (N-1 + 2.6)
        cellSize = Math.min((float)w / (n - 1 + 2.6f), (float)h / (n - 1 + 2.6f));
        boardWidth = cellSize * (n - 1);
        boardHeight = cellSize * (n - 1);
        // 居中: 四边余量均分
        marginLeft = (int) ((w - boardWidth) / 2);
        marginTop = (int) ((h - boardHeight) / 2);

        // 布局变化后（切棋盘大小/旋屏）保持缩放有效，并重算平移边界
        clampOffset();
    }

    // 棋盘左边距
    private int marginLeft = 45;
    // 棋盘上边距
    private int marginTop = 45;

    // 复用画笔：onDraw 每帧 new Paint 会在满盘时产生上百次分配，导致抖动
    private Paint outerPaint;
    private Paint shadowPaint;
    private Paint borderPaint;
    
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        
        if (board == null) {
            return;
        }
        
        if (outerPaint == null) {
            outerPaint = new Paint();
            outerPaint.setStyle(Paint.Style.FILL);
            shadowPaint = new Paint();
            shadowPaint.setColor(0x22000000);
            shadowPaint.setStyle(Paint.Style.FILL);
            borderPaint = new Paint();
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(2);
            borderPaint.setAntiAlias(true);
        }
        // 绘制外框（木色边框）
        outerPaint.setColor(boardFrameColor);
        canvas.drawRect(0, 0, getWidth(), getHeight(), outerPaint);

        // ===== 棋盘内容统一走 zoom/offset 变换：绘制与触摸命中共用同一套坐标 =====
        canvas.save();
        canvas.translate(offsetX, offsetY);
        canvas.scale(zoom, zoom);

        // 棋盘阴影（伪阴影，增强立体感）
        canvas.drawRect(marginLeft + 5, marginTop + 7,
                marginLeft + boardWidth + 5, marginTop + boardHeight + 7, shadowPaint);

        // 绘制棋盘背景（木纹色）
        canvas.drawRect(marginLeft, marginTop, marginLeft + boardWidth, marginTop + boardHeight, boardPaint);

        // 棋盘边框线
        borderPaint.setColor(boardLineColor);
        canvas.drawRect(marginLeft, marginTop, marginLeft + boardWidth, marginTop + boardHeight, borderPaint);

        // 绘制棋盘线条
        drawBoardLines(canvas);

        // 绘制星位点
        drawStarPoints(canvas);

        // 绘制棋子
        drawStones(canvas);

        // 绘制领地估算（在棋子之后，标记之前）
        if (isTerritoryMode) {
            drawTerritory(canvas);
        }

        // 绘制分支虚影
        drawBranchStones(canvas);

        // 绘制最后一步
        drawLastMove(canvas);

        // 绘制标记
        drawMarks(canvas);

        // 绘制引擎分析候选点
        drawAnalysisMarks(canvas);

        // 绘制坐标
        drawCoordinates(canvas);

        canvas.restore();
    }
    
    private void drawBoardLines(Canvas canvas) {
        // 绘制横线
        for (int i = 0; i < boardSize(); i++) {
            float y = marginTop + i * cellSize;
            canvas.drawLine(marginLeft, y, marginLeft + boardWidth, y, linePaint);
        }

        // 绘制竖线
        for (int i = 0; i < boardSize(); i++) {
            float x = marginLeft + i * cellSize;
            canvas.drawLine(x, marginTop, x, marginTop + boardHeight, linePaint);
        }
    }
    
    /** 根据棋盘大小返回星位点位置。
     *  9路: (2,2)(2,6)(4,4)(6,2)(6,6) — 4角+天元
     *  13路: (3,3)(3,9)(6,6)(9,3)(9,9) — 4角+天元
     *  19路: (3,3)(3,9)(3,15)(9,3)(9,9)(9,15)(15,3)(15,9)(15,15) — 标准9星
     *  其他尺寸: 仅天元居中
     */
    private int[][] getStarPoints(int size) {
        if (size < 5) {
            int c0 = (size - 1) / 2;
            return new int[][]{{c0, c0}};
        }
        // 通用星位：边距 3/2/1，与 9、13、19 路的传统星位完全一致
        int margin = (size >= 13) ? 3 : (size >= 9 ? 2 : 1);
        int far = size - 1 - margin;
        int c = (size - 1) / 2;
        return new int[][]{
                {margin, margin}, {margin, c}, {margin, far},
                {c, margin}, {c, c}, {c, far},
                {far, margin}, {far, c}, {far, far}
        };
    }

    private void drawStarPoints(Canvas canvas) {
        int[][] pts = getStarPoints(boardSize());
        for (int[] p : pts) {
            float px = marginLeft + p[0] * cellSize;
            float py = marginTop + p[1] * cellSize;
            canvas.drawCircle(px, py, STAR_SIZE, starPaint);
        }
    }

    /** 生成字母坐标(跳过 I, 标准围棋记谱 A..T 但跳过 I): A B C D E F G H J K L M N O P Q R S T */
    private String getLetter(int idx) {
        // A=0, 跳过 I(=8), 故 >=8 时 +1
        int mapped = (idx >= 8) ? idx + 1 : idx;
        return String.valueOf((char) ('A' + mapped));
    }

    private void drawCoordinates(Canvas canvas) {
        int n = boardSize();
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setTextSize(cellSize * 0.45f);
        textPaint.setColor(0xFF5D4037);

        float halfCell = cellSize * 0.5f;

        // 底部字母
        textPaint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i++) {
            float x = marginLeft + i * cellSize;
            float y = marginTop + boardHeight + cellSize * 0.7f + textPaint.getTextSize() * 0.35f;
            canvas.drawText(getLetter(i), x, y, textPaint);
        }

        // 右侧数字：从 1 到 n(从上到下)
        textPaint.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < n; i++) {
            float x = marginLeft + boardWidth + halfCell;
            float y = marginTop + i * cellSize + textPaint.getTextSize() * 0.35f;
            canvas.drawText(Integer.toString(n - i), x, y, textPaint);
        }
    }

    private void drawStones(Canvas canvas) {
        int[][] boardState = board.getBoard();
        
        java.util.Map<String, Integer> moveNumberMap = new java.util.HashMap<>();
        if (showMoveNumbers) {
            GoBoard.SGFNode currentNode = board.getGameTree().getCurrentNode();
            if (currentNode != null) {
                java.util.List<GoBoard.SGFNode> path = new java.util.ArrayList<>();
                GoBoard.SGFNode temp = currentNode;
                while (temp != null) {
                    path.add(0, temp);
                    temp = temp.parent;
                }
                int moveNumber = 1;
                for (GoBoard.SGFNode node : path) {
                    if (node.move != null && node.move.x != -1 && node.move.y != -1) {
                        String key = node.move.x + "," + node.move.y;
                        moveNumberMap.put(key, moveNumber);
                        moveNumber++;
                    }
                }
            }
        }

        for (int y = 0; y < boardSize(); y++) {
            for (int x = 0; x < boardSize(); x++) {
                int stone = boardState[y][x];
                if (stone != GoBoard.EMPTY) {
                    float px = marginLeft + x * cellSize;
                    float py = marginTop + y * cellSize;
                    float radius = cellSize / 2 - 0.2f;

                    if (stone == GoBoard.BLACK) {
                        Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        shadowPaint.setColor(0x40000000);
                        canvas.drawCircle(px + 2, py + 2, radius, shadowPaint);
                        canvas.drawCircle(px, py, radius, blackStonePaint);
                        Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        highlightPaint.setColor(0x80FFFFFF);
                        highlightPaint.setStyle(Paint.Style.FILL);
                        canvas.drawCircle(px - radius * 0.3f, py - radius * 0.3f, radius * 0.2f, highlightPaint);
                        
                        if (showMoveNumbers) {
                            String key = x + "," + y;
                            Integer num = moveNumberMap.get(key);
                            if (num != null) {
                                Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                                textPaint.setColor(Color.WHITE);
                                textPaint.setTextSize(radius * 1.0f);
                                textPaint.setTypeface(Typeface.DEFAULT_BOLD);
                                textPaint.setTextAlign(Paint.Align.CENTER);
                                canvas.drawText(String.valueOf(num), px, py + radius * 0.32f, textPaint);
                            }
                        }
                    } else if (stone == GoBoard.WHITE) {
                        Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        shadowPaint.setColor(0x40000000);
                        canvas.drawCircle(px + 2, py + 2, radius, shadowPaint);
                        canvas.drawCircle(px, py, radius, whiteStonePaint);
                        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        borderPaint.setColor(0xFF5D4037);
                        borderPaint.setStyle(Paint.Style.STROKE);
                        borderPaint.setStrokeWidth(1.5f);
                        canvas.drawCircle(px, py, radius, borderPaint);
                        Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        highlightPaint.setColor(0xFFFFFFFF);
                        highlightPaint.setStyle(Paint.Style.FILL);
                        canvas.drawCircle(px - radius * 0.3f, py - radius * 0.3f, radius * 0.25f, highlightPaint);
                        
                        if (showMoveNumbers) {
                            String key = x + "," + y;
                            Integer num = moveNumberMap.get(key);
                            if (num != null) {
                                Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                                textPaint.setColor(Color.BLACK);
                                textPaint.setTextSize(radius * 1.0f);
                                textPaint.setTypeface(Typeface.DEFAULT_BOLD);
                                textPaint.setTextAlign(Paint.Align.CENTER);
                                canvas.drawText(String.valueOf(num), px, py + radius * 0.32f, textPaint);
                            }
                        }
                    }
                }
            }
        }
    }
    
    private void drawLastMove(Canvas canvas) {
        GoBoard.Move lastMove = board.getLastMove();
        if (lastMove != null && lastMove.x != -1 && lastMove.y != -1) {
            float px = marginLeft + lastMove.x * cellSize;
            float py = marginTop + lastMove.y * cellSize;
            
            float stoneRadius = cellSize / 2 - 0.2f;
            float radius = stoneRadius + 2;

            canvas.drawCircle(px, py, radius, lastMovePaint);
        }
    }

    private void drawMarks(Canvas canvas) {
        float radius = cellSize / 3;
        float markerSize = cellSize / 2.5f;

        Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        circlePaint.setColor(Color.RED);
        circlePaint.setStyle(Paint.Style.STROKE);
        circlePaint.setStrokeWidth(3);

        Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        crossPaint.setColor(Color.RED);
        crossPaint.setStyle(Paint.Style.STROKE);
        crossPaint.setStrokeWidth(3);

        Paint squarePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        squarePaint.setColor(Color.RED);
        squarePaint.setStyle(Paint.Style.STROKE);
        squarePaint.setStrokeWidth(3);

        Paint trianglePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        trianglePaint.setColor(Color.RED);
        trianglePaint.setStyle(Paint.Style.STROKE);
        trianglePaint.setStrokeWidth(3);

        // 绘制圆圈标记 (CR)
        java.util.List<GoBoard.Position> marks = board.getMarks();
        if (marks != null) {
            for (GoBoard.Position pos : marks) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                canvas.drawCircle(px, py, radius, circlePaint);
            }
        }

        // 绘制叉号标记 (MA)
        java.util.List<GoBoard.Position> crossMarks = board.getCrossMarks();
        if (crossMarks != null) {
            for (GoBoard.Position pos : crossMarks) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                float s = markerSize / 2;
                canvas.drawLine(px - s, py - s, px + s, py + s, crossPaint);
                canvas.drawLine(px + s, py - s, px - s, py + s, crossPaint);
            }
        }

        // 绘制方块标记 (SQ)
        java.util.List<GoBoard.Position> squareMarks = board.getSquareMarks();
        if (squareMarks != null) {
            for (GoBoard.Position pos : squareMarks) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                float s = markerSize / 2;
                canvas.drawRect(px - s, py - s, px + s, py + s, squarePaint);
            }
        }

        // 绘制三角形标记 (TR)
        java.util.List<GoBoard.Position> triangleMarks = board.getTriangleMarks();
        if (triangleMarks != null) {
            for (GoBoard.Position pos : triangleMarks) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                float s = markerSize / 2;
                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(px, py - s);
                path.lineTo(px - s, py + s);
                path.lineTo(px + s, py + s);
                path.close();
                canvas.drawPath(path, trianglePaint);
            }
        }

        // 绘制死子标记（X形状）
        java.util.List<GoBoard.Position> deadBlackStones = board.getDeadBlackStones();
        java.util.List<GoBoard.Position> deadWhiteStones = board.getDeadWhiteStones();

        Paint deadStonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        deadStonePaint.setColor(Color.RED);
        deadStonePaint.setStyle(Paint.Style.STROKE);
        deadStonePaint.setStrokeWidth(4);

        float deadMarkerSize = cellSize / 2.5f;

        // 绘制黑棋死子标记
        if (deadBlackStones != null) {
            for (GoBoard.Position pos : deadBlackStones) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                float s = deadMarkerSize;
                // 绘制X形状
                canvas.drawLine(px - s, py - s, px + s, py + s, deadStonePaint);
                canvas.drawLine(px + s, py - s, px - s, py + s, deadStonePaint);
            }
        }

        // 绘制白棋死子标记
        if (deadWhiteStones != null) {
            for (GoBoard.Position pos : deadWhiteStones) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                float s = deadMarkerSize;
                // 绘制X形状
                canvas.drawLine(px - s, py - s, px + s, py + s, deadStonePaint);
                canvas.drawLine(px + s, py - s, px - s, py + s, deadStonePaint);
            }
        }
    }

    private void drawAnalysisMarks(Canvas canvas) {
        if (analysisMarks == null || analysisMarks.isEmpty()) return;

        // 大小一致；颜色按排名渐进（同绿系，前三选由深到浅且阶梯明显，其余统一稍浅但仍清晰）；文字白字+深绿描边清晰可读
        final float RADIUS = cellSize * 0.42f;   // 所有标记大小一致（放大，便于识别）
        final float NUM_SIZE = cellSize * 0.58f;      // 数字字号（加大）
        final float PERCENT_SIZE = cellSize * 0.34f;  // 百分号字号（减小）

        // 前三选颜色渐进（深→浅，阶梯明显），其余统一稍浅但可见
        final int[] FILL_COLORS = {
                Color.parseColor("#00897B"), // 第1选 深青绿（最醒目）
                Color.parseColor("#43A047"), // 第2选 中绿
                Color.parseColor("#9CCC65"), // 第3选 浅绿（与前两选明显区分）
                Color.parseColor("#C5E1A5"), // 第4选及以后 稍浅但清晰可见
        };
        final int RING_COLOR = Color.parseColor("#1B5E20"); // 深绿描边，保证文字对比
        final int TEXT_COLOR = Color.WHITE;

        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);

        Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringPaint.setColor(RING_COLOR);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(5f);

        Paint numPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        numPaint.setColor(TEXT_COLOR);
        numPaint.setTextAlign(Paint.Align.LEFT);
        numPaint.setTextSize(NUM_SIZE);
        numPaint.setTypeface(Typeface.DEFAULT_BOLD);

        Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        percentPaint.setColor(TEXT_COLOR);
        percentPaint.setTextAlign(Paint.Align.LEFT);
        percentPaint.setTextSize(PERCENT_SIZE);
        percentPaint.setTypeface(Typeface.DEFAULT_BOLD);

        Paint numStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        numStrokePaint.setColor(RING_COLOR);
        numStrokePaint.setTextAlign(Paint.Align.LEFT);
        numStrokePaint.setTextSize(NUM_SIZE);
        numStrokePaint.setTypeface(Typeface.DEFAULT_BOLD);
        numStrokePaint.setStyle(Paint.Style.STROKE);
        numStrokePaint.setStrokeWidth(5);

        Paint percentStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        percentStrokePaint.setColor(RING_COLOR);
        percentStrokePaint.setTextAlign(Paint.Align.LEFT);
        percentStrokePaint.setTextSize(PERCENT_SIZE);
        percentStrokePaint.setTypeface(Typeface.DEFAULT_BOLD);
        percentStrokePaint.setStyle(Paint.Style.STROKE);
        percentStrokePaint.setStrokeWidth(4);

        for (AnalysisMark m : analysisMarks) {
            if (m.x < 0 || m.y < 0) continue; // 跳过 pass
            float px = marginLeft + m.x * cellSize;
            float py = marginTop + m.y * cellSize;

            int order = Math.max(0, m.order);
            int fill = FILL_COLORS[Math.min(order, FILL_COLORS.length - 1)];

            fillPaint.setColor(fill);
            canvas.drawCircle(px, py, RADIUS, fillPaint);
            canvas.drawCircle(px, py, RADIUS, ringPaint);

            String numStr = String.valueOf((int) Math.round(m.winrate * 100));
            String pctStr = "%";
            float numW = numPaint.measureText(numStr);
            float pctW = percentPaint.measureText(pctStr);
            float totalW = numW + pctW;
            float startX = px - totalW / 2f;
            float numY = py + NUM_SIZE * 0.5f - NUM_SIZE * 0.12f; // 按数字基线居中
            // 百分号下对齐：底部与数字底部一致
            float pctY = numY + numPaint.descent() - percentPaint.descent();
            float pctX = startX + numW;

            canvas.drawText(numStr, startX, numY, numStrokePaint);   // 深绿描边
            canvas.drawText(numStr, startX, numY, numPaint);          // 白字
            canvas.drawText(pctStr, pctX, pctY, percentStrokePaint);
            canvas.drawText(pctStr, pctX, pctY, percentPaint);
        }
    }

    private void drawTerritory(Canvas canvas) {
        float territoryDotSize = cellSize / 4;
        float influenceDotSize = cellSize / 4.0f;

        // --- 确定围空（BFS，较深色） ---

        Paint blackTerritoryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        blackTerritoryPaint.setColor(Color.BLACK);
        blackTerritoryPaint.setStyle(Paint.Style.FILL);
        blackTerritoryPaint.setAlpha(150);

        Paint whiteTerritoryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        whiteTerritoryPaint.setColor(Color.WHITE);
        whiteTerritoryPaint.setStyle(Paint.Style.FILL);
        whiteTerritoryPaint.setAlpha(150);

        Paint whiteBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        whiteBorderPaint.setColor(0xFF5D4037);
        whiteBorderPaint.setStyle(Paint.Style.STROKE);
        whiteBorderPaint.setStrokeWidth(1);

        // 仅「小目块」作为确定死目实心点；大块单色空不画实心点，改由下方势力范围呈现
        java.util.List<GoBoard.Position> blackTerritory = board.getBlackTerritorySmallPositions();
        if (blackTerritory != null) {
            for (GoBoard.Position pos : blackTerritory) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                canvas.drawCircle(px, py, territoryDotSize, blackTerritoryPaint);
            }
        }

        java.util.List<GoBoard.Position> whiteTerritory = board.getWhiteTerritorySmallPositions();
        if (whiteTerritory != null) {
            for (GoBoard.Position pos : whiteTerritory) {
                float px = marginLeft + pos.x * cellSize;
                float py = marginTop + pos.y * cellSize;
                canvas.drawCircle(px, py, territoryDotSize, whiteTerritoryPaint);
                canvas.drawCircle(px, py, territoryDotSize, whiteBorderPaint);
            }
        }

        // --- 势力范围（平方反比势力，按强度调节透明度/大小，强处浓且大、弱处淡且小） ---
        // 用「全部势力点」统一绘制：黑/白明确归属点 + 中立争议点（灰色），确保整片势力范围都有点覆盖。

        Paint blackInfluencePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        blackInfluencePaint.setColor(Color.BLACK);
        blackInfluencePaint.setStyle(Paint.Style.FILL);

        Paint whiteInfluencePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        whiteInfluencePaint.setColor(Color.WHITE);
        whiteInfluencePaint.setStyle(Paint.Style.FILL);

        Paint neutralInfluencePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        neutralInfluencePaint.setColor(0xFF9E9E9E); // 中立争议区：灰色
        neutralInfluencePaint.setStyle(Paint.Style.FILL);

        java.util.List<com.gosgf.app.model.ScoreEstimator.InfluencePoint> allInf =
                board.getAllInfluencePoints();
        if (allInf != null) {
            for (com.gosgf.app.model.ScoreEstimator.InfluencePoint p : allInf) {
                float px = marginLeft + p.x * cellSize;
                float py = marginTop + p.y * cellSize;

                Paint paint;
                float alpha, r;
                if (p.owner == com.gosgf.app.model.GoBoard.BLACK) {
                    paint = blackInfluencePaint;
                } else if (p.owner == com.gosgf.app.model.GoBoard.WHITE) {
                    paint = whiteInfluencePaint;
                } else {
                    paint = neutralInfluencePaint;
                }
                // 强度 0~1：强处浓且大、弱处稍淡但仍清晰（半径下限 0.75 保证可见）
                alpha = (p.owner == 0) ? (60 + 60 * p.strength) : (70 + 85 * p.strength);
                r = influenceDotSize * (0.75f + 0.25f * p.strength);
                paint.setAlpha((int) alpha);
                canvas.drawCircle(px, py, r, paint);
            }
        }
    }

    private void drawBranchStones(Canvas canvas) {
        java.util.List<GoBoard.Move> branchMoves = board.getBranchMoves();

        // 清空位置缓存,但保留已选择的分支位置
        branchPositions.clear();

        // 使用索引作为分支编号
        for (int i = 0; i < branchMoves.size(); i++) {
            GoBoard.Move move = branchMoves.get(i);
            if (move.x == -1 || move.y == -1) {
                continue; // 跳过虚手
            }

            float px = marginLeft + move.x * cellSize;
            float py = marginTop + move.y * cellSize;
            float radius = cellSize / 2 - 0.5f; // 增大分支虚影半径
            String key = move.x + "," + move.y;
            int branchNumber = i + 1; // 分支编号从1开始

            // 检查是否是已选择的分支
            boolean isSelected = selectedBranchPositions.contains(key);
            if (isSelected) {
                // 绘制已选择分支的标记(外圈)
                Paint selectedPaint = new Paint();
                selectedPaint.setColor(Color.GREEN);
                selectedPaint.setStyle(Paint.Style.STROKE);
                selectedPaint.setStrokeWidth(4);
                canvas.drawCircle(px, py, radius + 3, selectedPaint);
            }

            // 根据棋子颜色设置虚影颜色
            if (move.player == GoBoard.BLACK) {
                branchStonePaint.setColor(Color.BLACK);
                branchStonePaint.setAlpha(isSelected ? 120 : 80); // 已选择的更不透明
            } else {
                branchStonePaint.setColor(Color.WHITE);
                branchStonePaint.setAlpha(isSelected ? 150 : 120);
            }

            canvas.drawCircle(px, py, radius, branchStonePaint);

            // 绘制分支编号
            Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            numberPaint.setTextAlign(Paint.Align.CENTER);
            numberPaint.setTextSize(radius * 1.2f);
            // 根据棋子颜色选择文字颜色（黑子用白字，白子用黑字）
            if (move.player == GoBoard.BLACK) {
                numberPaint.setColor(Color.WHITE);
            } else {
                numberPaint.setColor(Color.BLACK);
            }

            // 计算文字基线位置，使其垂直居中
            Paint.FontMetrics fontMetrics = numberPaint.getFontMetrics();
            float textOffset = (fontMetrics.descent - fontMetrics.ascent) / 2 - fontMetrics.descent;
            canvas.drawText(String.valueOf(branchNumber), px, py + textOffset, numberPaint);

            // 记录虚影位置和对应的走法
            branchPositions.put(key, move);
        }
    }
    
    // ===== 缩放 / 平移工具方法 =====

    private float clampZoom(float value) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, value));
    }

    /** 限制平移偏移：棋盘内容不脱离视图；内容小于视图时居中（zoom=1 即恢复原布局位置） */
    private void clampOffset() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            offsetX = 0f;
            offsetY = 0f;
            return;
        }
        if (zoom <= MIN_ZOOM + 0.001f) {
            zoom = MIN_ZOOM;
            offsetX = 0f;
            offsetY = 0f;
            return;
        }

        float left = marginLeft;
        float top = marginTop;
        float right = marginLeft + boardWidth;
        float bottom = marginTop + boardHeight;

        // 内容左右/上下都不能露出空白：offset 的有效区间
        float minOffX = w - right * zoom;
        float maxOffX = -left * zoom;
        float minOffY = h - bottom * zoom;
        float maxOffY = -top * zoom;

        if (minOffX > maxOffX) {
            offsetX = (w - (left + right) * zoom) / 2f; // 内容比视图窄：居中
        } else {
            offsetX = Math.max(minOffX, Math.min(maxOffX, offsetX));
        }
        if (minOffY > maxOffY) {
            offsetY = (h - (top + bottom) * zoom) / 2f;
        } else {
            offsetY = Math.max(minOffY, Math.min(maxOffY, offsetY));
        }
    }

    /** 屏幕坐标 -> 内容坐标（即未缩放时的布局坐标） */
    private float toContentX(float screenX) {
        return (screenX - offsetX) / zoom;
    }

    private float toContentY(float screenY) {
        return (screenY - offsetY) / zoom;
    }

    /** 内容坐标 -> 棋盘交点坐标，越界返回 null */
    private int[] contentToBoard(float contentX, float contentY) {
        if (cellSize <= 0) return null;
        // 用 floor 而非截断：负值一侧也保持「交点 ±半个格子」的对称命中范围
        int boardX = (int) Math.floor((contentX - marginLeft + cellSize / 2) / cellSize);
        int boardY = (int) Math.floor((contentY - marginTop + cellSize / 2) / cellSize);
        if (boardX >= 0 && boardX < boardSize() && boardY >= 0 && boardY < boardSize()) {
            return new int[]{boardX, boardY};
        }
        return null;
    }

    public float getZoom() {
        return zoom;
    }

    public boolean isZoomed() {
        return zoom > MIN_ZOOM + 0.001f;
    }

    /** 以视图中心为锚点设置缩放（1x ~ 5x），自动裁剪平移范围 */
    public void setZoom(float target) {
        float anchorX = toContentX(getWidth() / 2f);
        float anchorY = toContentY(getHeight() / 2f);
        zoom = clampZoom(target);
        offsetX = getWidth() / 2f - anchorX * zoom;
        offsetY = getHeight() / 2f - anchorY * zoom;
        clampOffset();
        invalidate();
    }

    public void zoomIn() {
        setZoom(zoom * 1.5f);
    }

    public void zoomOut() {
        setZoom(zoom / 1.5f);
    }

    /** 恢复原始视图：带缓动动画逐步缩回 1x、无平移；用户触摸会立即接管当前视角 */
    public void resetZoom() {
        if (zoom <= MIN_ZOOM + 0.001f && Math.abs(offsetX) < 0.5f && Math.abs(offsetY) < 0.5f) {
            return; // 已在 1x 全景，无需动画
        }
        long duration = Math.min(ZOOM_RESET_MAX_MS,
                ZOOM_RESET_BASE_MS + (long) ((zoom - MIN_ZOOM) * 70));
        animateZoomTo(MIN_ZOOM, 0f, 0f, duration);
    }

    /** 从当前 zoom/offset 缓动到目标视角 */
    private void animateZoomTo(final float targetZoom, final float targetOffsetX, final float targetOffsetY, long duration) {
        cancelZoomAnimation();

        final float startZoom = zoom;
        final float startOffsetX = offsetX;
        final float startOffsetY = offsetY;

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (float) animation.getAnimatedValue();
                zoom = startZoom + (targetZoom - startZoom) * t;
                offsetX = startOffsetX + (targetOffsetX - startOffsetX) * t;
                offsetY = startOffsetY + (targetOffsetY - startOffsetY) * t;
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                // 被用户手势中断时 zoomAnimator 已被置空，此时不要跳变到目标值
                if (zoomAnimator != animation) return;
                zoom = targetZoom;
                offsetX = targetOffsetX;
                offsetY = targetOffsetY;
                zoomAnimator = null;
                clampOffset();
                invalidate();
            }
        });

        zoomAnimator = animator;
        animator.start();
    }

    private void cancelZoomAnimation() {
        ValueAnimator animator = zoomAnimator;
        zoomAnimator = null;
        if (animator != null && animator.isRunning()) {
            animator.cancel();
        }
    }

    /** 单击落在棋盘交点上的处理（原 ACTION_DOWN 逻辑，改为抬手时执行，避免拖动/缩放时误落子） */
    private void performTap(int boardX, int boardY) {
        if (board == null) return;
        if (boardX < 0 || boardY < 0 || boardX >= boardSize() || boardY >= boardSize()) return;

        // 检查是否点击了分支虚影
        String key = boardX + "," + boardY;
        if (branchPositions.containsKey(key)) {
            GoBoard.Move branchMove = branchPositions.get(key);
            android.util.Log.d("BoardView", "点击分支虚影: " + branchMove.x + "," + branchMove.y);
            if (branchSelectListener != null) {
                branchSelectListener.onBranchSelect(branchMove);
            }
            return;
        }

        // 摆子模式
        if (isPlaceMode) {
            int currentStone = board.getBoard()[boardY][boardX];
            boolean isSamePosition = (boardX == lastPlaceX && boardY == lastPlaceY);

            if (isSamePosition) {
                // 同一位置点击：黑棋→白棋→删除→黑棋 循环
                if (currentStone == GoBoard.BLACK) {
                    board.removeHandicapStone(boardX, boardY);
                    board.addWhiteHandicapStone(boardX, boardY);
                } else if (currentStone == GoBoard.WHITE) {
                    board.removeHandicapStone(boardX, boardY);
                    lastPlaceX = -1; // 重置位置
                    lastPlaceY = -1;
                }
            } else {
                // 不同位置：放置黑棋
                board.addBlackHandicapStone(boardX, boardY);
                lastPlaceX = boardX;
                lastPlaceY = boardY;
            }
            refresh();
            return;
        }

        // 标记模式
        if (isMarkMode) {
            if (markPlaceListener != null) {
                markPlaceListener.onMarkPlace(boardX, boardY);
            }
            return;
        }

        // 死子标记模式
        if (isDeadStoneMarkMode) {
            int currentStone = board.getBoard()[boardY][boardX];
            if (currentStone != GoBoard.EMPTY) {
                // 检查点击的棋子是否匹配要标记的玩家
                if ((deadStonePlayer == GoBoard.BLACK && currentStone == GoBoard.BLACK) ||
                    (deadStonePlayer == GoBoard.WHITE && currentStone == GoBoard.WHITE)) {
                    // 检查是否已经有死子标记
                    boolean hasDeadMark = false;
                    for (Position pos : board.getDeadBlackStones()) {
                        if (pos.x == boardX && pos.y == boardY) {
                            hasDeadMark = true;
                            break;
                        }
                    }
                    if (!hasDeadMark) {
                        for (Position pos : board.getDeadWhiteStones()) {
                            if (pos.x == boardX && pos.y == boardY) {
                                hasDeadMark = true;
                                break;
                            }
                        }
                    }

                    if (hasDeadMark) {
                        // 移除死子标记
                        board.removeDeadStone(boardX, boardY);
                        Toast.makeText(getContext(), "已移除死子标记", Toast.LENGTH_SHORT).show();
                    } else {
                        // 添加死子标记
                        if (deadStonePlayer == GoBoard.BLACK) {
                            board.addDeadBlackStone(boardX, boardY);
                            Toast.makeText(getContext(), "已标记黑棋死子", Toast.LENGTH_SHORT).show();
                        } else {
                            board.addDeadWhiteStone(boardX, boardY);
                            Toast.makeText(getContext(), "已标记白棋死子", Toast.LENGTH_SHORT).show();
                        }
                    }
                    refresh();
                }
            }
            return;
        }

        // 普通落子（创建新分支）：无论是否有其他分支，都允许创建
        if (touchListener != null) {
            touchListener.onBoardTouch(boardX, boardY);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (board == null) {
            return super.onTouchEvent(event);
        }

        // 双指缩放交给 ScaleGestureDetector（只响应多指，不影响单指点按）
        scaleDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                // 新的一按立即接管视角：中断进行中的复位动画，从当前比例继续
                cancelZoomAnimation();
                downScreenX = event.getX();
                downScreenY = event.getY();
                lastScreenX = downScreenX;
                lastScreenY = downScreenY;
                touchDownTime = System.currentTimeMillis();
                isDragging = false;
                isMultiTouch = false;

                int[] hit = contentToBoard(toContentX(downScreenX), toContentY(downScreenY));
                touchInBoard = hit != null;
                touchDownX = hit != null ? hit[0] : -1;
                touchDownY = hit != null ? hit[1] : -1;
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                // 第二指落下即判定为缩放手势，本次不落子
                isMultiTouch = true;
                isDragging = true;
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (event.getPointerCount() > 1 || scaleDetector.isInProgress()) {
                    isMultiTouch = true;
                    break;
                }
                float x = event.getX();
                float y = event.getY();
                float dx = x - lastScreenX;
                float dy = y - lastScreenY;
                lastScreenX = x;
                lastScreenY = y;

                if (!isDragging) {
                    float totalX = x - downScreenX;
                    float totalY = y - downScreenY;
                    if (totalX * totalX + totalY * totalY > tapSlopPx * tapSlopPx) {
                        isDragging = true; // 超出点击容差：视为拖动，抬手不落子
                    }
                }
                if (isDragging && isZoomed()) {
                    // 放大后单指拖动查看局部
                    offsetX += dx;
                    offsetY += dy;
                    clampOffset();
                    invalidate();
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                // 抬起一指后剩余手指继续拖动：把参照点挪到剩余手指上
                isMultiTouch = true;
                isDragging = true;
                int upIndex = event.getActionIndex();
                int remainIndex = (upIndex == 0) ? 1 : 0;
                if (remainIndex < event.getPointerCount()) {
                    lastScreenX = event.getX(remainIndex);
                    lastScreenY = event.getY(remainIndex);
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                long touchDuration = System.currentTimeMillis() - touchDownTime;
                float dx = event.getX() - downScreenX;
                float dy = event.getY() - downScreenY;
                boolean still = (dx * dx + dy * dy) <= tapSlopPx * tapSlopPx;

                if (!isMultiTouch && !isDragging && still) {
                    if (touchDuration >= LONG_PRESS_THRESHOLD) {
                        // 长按：仅对分支虚影生效（删除该分支）
                        if (touchInBoard) {
                            String key = touchDownX + "," + touchDownY;
                            GoBoard.Move branchMove = branchPositions.get(key);
                            if (branchMove != null && branchDeleteListener != null) {
                                branchDeleteListener.onBranchDelete(branchMove);
                            }
                        }
                    } else {
                        performTap(touchDownX, touchDownY);
                    }
                }
                isDragging = false;
                isMultiTouch = false;
                touchInBoard = false;
                break;
            }
            case MotionEvent.ACTION_CANCEL: {
                isDragging = false;
                isMultiTouch = false;
                touchInBoard = false;
                break;
            }
            default:
                break;
        }

        return true;
    }

    // 辅助方法：将屏幕坐标转换为棋盘坐标（含缩放/平移换算）
    public int[] screenToBoard(float x, float y) {
        return contentToBoard(toContentX(x), toContentY(y));
    }

    // 辅助方法：将棋盘坐标转换为屏幕坐标（含缩放/平移换算）
    public float[] boardToScreen(int x, int y) {
        float screenX = (marginLeft + x * cellSize) * zoom + offsetX;
        float screenY = (marginTop + y * cellSize) * zoom + offsetY;
        return new float[]{screenX, screenY};
    }

    // 设置摆子模式
    public void setPlaceMode(boolean enabled) {
        this.isPlaceMode = enabled;
    }

    // 获取摆子模式状态
    public boolean isPlaceMode() {
        return isPlaceMode;
    }

    // 设置死子标记模式
    public void setDeadStoneMarkMode(boolean enabled, int player) {
        this.isDeadStoneMarkMode = enabled;
        this.deadStonePlayer = player;
        if (enabled) {
            // 关闭其他模式
            isPlaceMode = false;
            isMarkMode = false;
        }
    }

    // 获取死子标记模式状态
    public boolean isDeadStoneMarkMode() {
        return isDeadStoneMarkMode;
    }

    // 设置引擎分析候选点（x,y 为棋盘坐标，-1 表示 pass 跳过绘制）
    public void setAnalysisMarks(java.util.List<AnalysisMark> marks) {
        this.analysisMarks = marks != null ? marks : new java.util.ArrayList<>();
        invalidate();
    }

    // 清除引擎分析标记
    public void clearAnalysisMarks() {
        analysisMarks.clear();
        invalidate();
    }

    /** 引擎分析候选点数据 */
    public static class AnalysisMark {
        public int x;
        public int y;
        public double winrate; // 0-1
        public int order;      // 0 = 最佳

        public AnalysisMark(int x, int y, double winrate, int order) {
            this.x = x;
            this.y = y;
            this.winrate = winrate;
            this.order = order;
        }
    }

    // 重绘棋盘: 切棋盘大小等场景下先重算布局, 保证居中最大化
    public void refresh() {
        calculateLayout(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        // 视图销毁时停掉动画，避免持有已销毁视图
        cancelZoomAnimation();
        super.onDetachedFromWindow();
    }
}