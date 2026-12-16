package com.gosgf.app;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.util.Log;
import android.widget.FrameLayout;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.RadioGroup;
import android.content.SharedPreferences;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.gosgf.app.engine.KataGoEngine;
import com.gosgf.app.engine.KataGoEngine.AnalysisResult;
import com.gosgf.app.model.GoBoard;
import com.gosgf.app.model.GoBoard.Move;
import com.gosgf.app.util.SGFConverter;
import com.gosgf.app.util.SGFParser;
import com.gosgf.app.view.BoardView;
import com.gosgf.app.view.BoardView.AnalysisMark;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

    public class MainActivity extends AppCompatActivity {
    private GoBoard board;
    private BoardView boardView;
    private ScrollView commentScrollView;
    private TextView commentText;
    private TextView moveCountText; // 步数显示
    private BoardView.OnBranchSelectListener branchSelectListener;
    private BoardView.OnBranchDeleteListener branchDeleteListener;

    private static final String TAG = "MainActivity";

    private ImageButton btnNew;
    private ImageButton btnLoad;
    private ImageButton btnSave;
    private ImageButton btnPrevious;
    private ImageButton btnNext;
    private ImageButton btnPass;
    private ImageButton btnComment;
    private ImageButton btnMark;
    private ImageButton btnPlace;
    private ImageButton btnDeleteBranch;
    private ImageButton btnScore;
    private ImageButton btnShowNumbers;
    private Button btnEngineAnalyze;

    // 摆子模式状态
    private boolean isPlaceMode = false;
    private TextView btnPlaceLabel;
    private java.util.List<View> toggleButtons; // 摆子时禁用的按钮

    // 拍照识别：相机/相册入口
    private ImageButton btnScan;
    private android.net.Uri pendingCameraUri = null;
    private ActivityResultLauncher<Intent> cameraLauncher;
    private ActivityResultLauncher<Intent> galleryLauncher;
    private ActivityResultLauncher<Intent> cornerAdjustLauncher;
    private com.gosgf.app.util.MokuRecognizer mokuRecognizer = null;
    private AlertDialog mokuProgressDialog = null;

    // Activity Result Launchers
    private ActivityResultLauncher<Intent> loadFileLauncher;
    private ActivityResultLauncher<Intent> saveFileLauncher;
    private ActivityResultLauncher<Intent> modelPickerLauncher;

    // KataGo 引擎（随包内置）
    private KataGoEngine katagoEngine;
    private volatile boolean enginePrepared = false; // 主线程/分析线程/AI线程/估算线程共享
    private volatile Thread analysisThread = null; // 当前分析后台线程，用于生命周期安全回收
    private final AtomicInteger analysisEngineToken = new AtomicInteger(0); // 当前分析持有的引擎令牌

    // 估算：后台低算力校正用（与实时分析共用引擎，引擎忙则跳过校正）
    private int estimateToken = 0; // 每次估算+1，取代旧校正结果
    private AlertDialog lastEstimateDialog = null;
    private TextView lastEstimateLeadView = null;
    private final Handler scoreEstimateHandler = new Handler(Looper.getMainLooper());
    // 拍照识别令牌：Activity 销毁/用户取消后，过期结果不得再回写 UI
    private int scanToken = 0;

    // 最近一次引擎分析结果（以引擎计算、相对“当前行棋方”为准）
    // 分析后台线程写、UI 线程读，volatile 保证可见性（double 的 volatile 读写在 JVM 上原子）
    private volatile double lastWinrate = -1;   // <0 表示尚无结果
    private volatile double lastScoreLead = 0;  // 当前行棋方领先子数（负=落后）

    // Sabaki 风格：实时分析开关（开启后在棋盘上持续显示最优几手）
    private boolean liveAnalysis = false;
    // 全自动分析：每步落子/导航后立即自动分析（无需点击分析按钮）
    private boolean autoAnalyze = false;
    // 引擎独占令牌（owner token）：0 表示空闲，非 0 表示持有者任务 id。
    // 取代原先裸的 boolean engineBusy：旧任务作废后其 finally 不得清掉新任务刚置位的忙标志，
    // 否则会出现「AI/分析任务正占用引擎，标志却被旧任务清成 false」导致并发访问 native 的竞态。
    // 只有当前 owner（token 匹配）才能释放；所有读写均可跨线程，故用 AtomicInteger。
    private final AtomicInteger engineOwner = new AtomicInteger(0);
    private final AtomicInteger engineTokenSeq = new AtomicInteger(0);
    private volatile boolean engineBusy = false; // UI/估算侧的快速只读镜像，由 acquire/release 同步维护
    private final AtomicInteger analysisToken = new AtomicInteger(0); // 每次分析+1，棋盘变化时取消旧分析使其结果作废
    private ValueAnimator liveBtnAnim;
    private Runnable liveTextRunnable;
    private int liveDot = 0;
    private final Handler liveTextHandler = new Handler(Looper.getMainLooper());

    // KataGo 设置（长按「实时分析」按钮弹出设置页，改动后下一次分析自动生效）
    private SharedPreferences katagoPrefs;
    private static final String PREF_MAX_VISITS = "katago_max_visits"; // 0..4 → 映射访问次数
    private static final String PREF_TOP_N = "katago_top_n";
    private static final String PREF_KOMI = "katago_komi";
    private static final String PREF_THREADS = "katago_threads";
    private static final String PREF_MODEL_PATH = "katago_model_path"; // 用户选定的模型绝对路径

    // 默认模型下载地址（KataGo kata1-b15c192，适合手机 EIGEN 后端）
    private static final String DEFAULT_MODEL_URL =
            "https://media.katagotraining.org/uploaded/networks/models/kata1/kata1-b15c192-s1672170752-d466197061.txt.gz";
    private static final String DEFAULT_MODEL_FILENAME = "kata1-b15c192-s1672170752-d466197061.txt.gz";
    private volatile boolean modelDownloadCancelled = false;
    private static final String PREF_AUTO_ANALYZE = "katago_auto_analyze"; // 全自动分析开关
    /** 死活模式:dynamicPlayoutDoublingAdvantageCapPerOppLead=0.0, 不随优势降搜索量 */
    private static final String PREF_TSUME_MODE = "katago_tsume_mode";
    /** 实时分析 / 人机对战共用的时间尺度（秒），范围 1-30，默认 5 */
    private static final String PREF_MAX_TIME = "katago_max_time";
    private static final int DEFAULT_MAX_TIME = 5;
    // 分析强度档位 → 实际 maxVisits（EIGEN 纯 CPU 下档位越低越快；AGM H6 等低端机用低档）
    private static final int[] STRENGTH_VISITS = {50, 100, 200, 400, 800};
    private static final String[] KOMI_VALUES = {"7.5", "6.5", "0.5", "5.5", "0.0"};
    private static final Integer[] THREAD_VALUES = {1, 2, 4, 6, 8};

    // ==================== 人机对战 ====================
    private TextView tvVsStatus; // 状态行
    private Button btnVsAiBlack; // 菜单下方开关：AI执黑
    private Button btnVsAiWhite; // 菜单下方开关：AI执白
    private boolean vsMode = false;          // 是否处于人机对战
    private int humanColor = GoBoard.BLACK;  // 用户执子
    private int aiColor = GoBoard.WHITE;    // AI 执子
    private boolean aiThinking = false;     // AI 正在思考（禁止用户落子）
    private int vsToken = 0;                // 令牌：使过期的 AI 任务结果作废
    private Thread aiMoveThread = null;     // 当前 AI 落子后台线程
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // 隐藏标题栏
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        // 读取默认棋盘大小(用户可通过长按"新建"修改)
        int defaultSize = getPreferences(Context.MODE_PRIVATE).getInt("default_board_size", GoBoard.DEFAULT_BOARD_SIZE);

        // 尝试从保存的状态恢复棋局
        if (savedInstanceState != null) {
            String savedBoardState = savedInstanceState.getString("board_state", null);
            if (savedBoardState != null) {
                board = new GoBoard();
                board.deserialize(savedBoardState);
            } else {
                board = new GoBoard(defaultSize);
            }
        } else {
            // 尝试从SharedPreferences恢复上次的棋局
            String savedState = getPreferences(Context.MODE_PRIVATE).getString("last_game_state", null);
            if (savedState != null) {
                board = new GoBoard();
                board.deserialize(savedState);
            } else {
                board = new GoBoard(defaultSize);
            }
        }

        // 初始化视图
        boardView = findViewById(R.id.boardView);
        boardView.setBoard(board);
        // 恢复“显示步数”开关状态
        boolean showNumbers = getPreferences(Context.MODE_PRIVATE).getBoolean("show_move_numbers", false);
        if (showNumbers) boardView.toggleMoveNumbers();
        boardView.setOnBoardTouchListener(this::onBoardTouch);

        // 初始化注释显示
        commentScrollView = findViewById(R.id.commentScrollView);
        commentText = findViewById(R.id.commentText);
        moveCountText = findViewById(R.id.moveCountText);
        updateCommentDisplay();

        // 初始化分支选择监听器
        branchSelectListener = branchMove -> {
            boolean success = board.selectBranchMove(branchMove);
            if (success) {
                String positionKey = branchMove.x + "," + branchMove.y;
                boardView.setSelectedBranchPosition(positionKey);
                boardView.refresh();
                updateCommentDisplay();
                Toast.makeText(MainActivity.this, "已选择分支", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(MainActivity.this, "选择分支失败", Toast.LENGTH_SHORT).show();
            }
        };

        // 初始化分支删除监听器
        branchDeleteListener = branchMove -> {
            // 转换坐标为棋盘坐标（如D4）
            String coordinate = convertToCoordinate(branchMove.x, branchMove.y);
            String playerName = branchMove.player == GoBoard.BLACK ? "黑" : "白";

            new AlertDialog.Builder(MainActivity.this)
                .setTitle("删除分支")
                .setMessage("确定要删除 " + playerName + "手 " + coordinate + " 的分支吗？")
                .setPositiveButton("删除", (dialog, which) -> {
                    boolean success = board.deleteBranch(branchMove);
                    if (success) {
                        boardView.refresh();
                        updateCommentDisplay();
                        Toast.makeText(MainActivity.this, "分支已删除", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(MainActivity.this, "删除分支失败", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        };

        boardView.setOnBranchSelectListener(branchSelectListener);
        boardView.setOnBranchDeleteListener(branchDeleteListener);

        // 初始化Activity Result Launchers
        initActivityResultLaunchers();
        
        // 初始化按钮
        initButtons();
    }
    
    private void initActivityResultLaunchers() {
        // 初始化加载文件的Launcher
        loadFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK) {
                    Intent data = result.getData();
                    if (data != null && data.getData() != null) {
                        loadFile(data.getData());
                    }
                }
            }
        );
        
        // 初始化保存文件的Launcher
        saveFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK) {
                    Intent data = result.getData();
                    if (data != null && data.getData() != null) {
                        saveFile(data.getData());
                    }
                }
            }
        );

        // 模型文件选择器：从任意目录选择 .bin.gz 模型（KataGo 权重不再内置 APK）
        modelPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK) {
                    Intent data = result.getData();
                    if (data != null && data.getData() != null) {
                        importModelFile(data.getData());
                    }
                }
            }
        );

        // 拍照识别：相机 → 直接进入角点调整(原图上, 不再裁剪)
        cameraLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                Log.i(TAG, "cameraLauncher 回调: resultCode=" + result.getResultCode()
                        + " pendingCameraUri=" + pendingCameraUri);
                if (result.getResultCode() == RESULT_OK && pendingCameraUri != null) {
                    startCornerAdjust(pendingCameraUri);
                }
                pendingCameraUri = null;
            }
        );
        // 拍照识别：相册 → 直接进入角点调整(原图上, 不再裁剪)
        galleryLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                Log.i(TAG, "galleryLauncher 回调: resultCode=" + result.getResultCode());
                if (result.getResultCode() == RESULT_OK) {
                    android.net.Uri uri = com.gosgf.app.util.ImageSourcePicker
                            .resolvePickedUri(result.getData());
                    Log.i(TAG, "galleryLauncher resolvePickedUri → " + uri);
                    if (uri != null) {
                        // 持久化读权限，避免后续访问失败
                        try {
                            getContentResolver().takePersistableUriPermission(uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (SecurityException ignored) {}
                        startCornerAdjust(uri);
                    }
                }
            }
        );
        // 角点调整完成后识别(用调整后的四角, 后续识别流程不变)
        cornerAdjustLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                Log.i(TAG, "cornerAdjustLauncher 回调: resultCode=" + result.getResultCode());
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    android.content.Intent data = result.getData();
                    String path = data.getStringExtra(CornerAdjustActivity.EXTRA_IMAGE_PATH);
                    float[] xs = data.getFloatArrayExtra(CornerAdjustActivity.EXTRA_CORNER_XS);
                    float[] ys = data.getFloatArrayExtra(CornerAdjustActivity.EXTRA_CORNER_YS);
                    if (path != null && xs != null && ys != null
                            && xs.length == 4 && ys.length == 4) {
                        float[][] corners = new float[4][2];
                        for (int i = 0; i < 4; i++) {
                            corners[i][0] = xs[i];
                            corners[i][1] = ys[i];
                        }
                        runRecognitionWithCorners(android.net.Uri.fromFile(new java.io.File(path)), corners);
                    }
                }
            }
        );
    }

    /** 从用户选择的 URI 复制模型到应用私有目录，并保存绝对路径 */
    private void importModelFile(android.net.Uri uri) {
        try {
            // 持久化权限，便于后续访问（即使应用重启）
            final int takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
            try {
                getContentResolver().takePersistableUriPermission(uri, takeFlags);
            } catch (SecurityException ignored) {}

            // 目标文件名保留源文件原名（不再统一重命名为 katago_model.*），
            // 但必须保证以 .gz 结尾，否则 KataGo 不会按 gzip 解压而加载失败。
            // 优先 DISPLAY_NAME → 其次 getLastPathSegment（可能是文档 ID 如 msf:xxx）
            String srcName = queryUriDisplayName(uri);
            if (srcName.isEmpty() && uri != null && uri.getLastPathSegment() != null) {
                srcName = uri.getLastPathSegment();
                int slash = Math.max(srcName.lastIndexOf('/'), srcName.lastIndexOf('\\'));
                if (slash >= 0) srcName = srcName.substring(slash + 1);
            }
            if (srcName.isEmpty()) {
                srcName = "katago_model_" + System.currentTimeMillis();
            }
            // 去掉可能混入的路径分隔符
            int slash = Math.max(srcName.lastIndexOf('/'), srcName.lastIndexOf('\\'));
            if (slash >= 0) srcName = srcName.substring(slash + 1);
            // 强制保证 .gz 后缀（KataGo 按扩展名判断是否 gzip；msf:xxx 这类无后缀名必须补）
            if (!srcName.toLowerCase().endsWith(".gz")) {
                // 若原名已带 .txt/.bin 等子类型，升级成 .txt.gz/.bin.gz；否则补 .bin.gz
                srcName = srcName + ".gz";
            }
            File dest = new File(getFilesDir(), srcName);
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.FileOutputStream fos = new java.io.FileOutputStream(dest)) {
                if (in == null) throw new java.io.IOException("无法打开模型文件");
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            }
            katagoPrefs.edit().putString(PREF_MODEL_PATH, dest.getAbsolutePath()).apply();
            Log_e("已复制模型到内部: " + dest.getAbsolutePath(), null);
            // 直接在原 Toast 上显示真实文件名，确保用户立刻看到原名
            Toast.makeText(this, "已导入模型：" + dest.getName(), Toast.LENGTH_SHORT).show();
            // 模型变更：作废对战 AI 任务并停掉分析，回收引擎独占权后再 close 重建。
            // KataGoEngine 内部已用 NATIVE_LOCK 保证 close 不与 analyze 并发崩溃。
            vsToken++;
            aiThinking = false;
            clearEngineOwner();
            // closeEngine 要等 native 分析锁（最长 30s），必须离开 UI 线程，否则 ANR
            final String newModelName = dest.getName();
            new Thread(() -> {
                stopAnalysisAndWait();
                if (katagoEngine != null) katagoEngine.closeEngine();
                katagoEngine = null;
                enginePrepared = false;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    // 若分析已开启，立即用新模型重分析
                    if (liveAnalysis) runAnalysis();
                    // 刷新设置页上的路径显示
                    if (modelPathText != null) {
                        modelPathText.setText(newModelName);
                    }
                });
            }, "EngineReload").start();
        } catch (Exception e) {
            Log_e("导入模型失败", e);
            Toast.makeText(this, "导入模型失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private TextView modelPathText; // 设置页中显示当前模型路径的 TextView

    /** 从 DocumentProvider URI 查询文件显示名（部分文件管理器 getLastPathSegment 取不到时用） */
    private String queryUriDisplayName(android.net.Uri uri) {
        if (uri == null) return "";
        String name = "";
        try (android.database.Cursor c = getContentResolver()
                .query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                        null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {}
        return name != null ? name : "";
    }

    /** 下载默认模型到应用私有目录 */
    private void downloadDefaultModel(View settingsView) {
        modelDownloadCancelled = false;
        File dest = new File(getFilesDir(), DEFAULT_MODEL_FILENAME);

        // 进度弹窗
        TextView tvProgress = new TextView(this);
        tvProgress.setPadding(48, 32, 48, 16);
        tvProgress.setTextSize(13);
        tvProgress.setTextColor(getResources().getColor(R.color.text_primary));
        tvProgress.setText(getString(R.string.katago_model_downloading, "0 B", "?"));

        AlertDialog progressDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.katago_model_download)
                .setView(tvProgress)
                .setNegativeButton(R.string.katago_model_download_cancel, (d, w) -> {
                    modelDownloadCancelled = true;
                })
                .setCancelable(false)
                .create();
        progressDialog.show();

        // 禁用设置页下载按钮防止重复点击
        View downloadBtn = settingsView.findViewById(R.id.btn_model_download);
        View selectBtn = settingsView.findViewById(R.id.btn_model_select);
        if (downloadBtn != null) downloadBtn.setEnabled(false);
        if (selectBtn != null) selectBtn.setEnabled(false);

        new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            File tmpFile = new File(getFilesDir(), DEFAULT_MODEL_FILENAME + ".downloading");
            long totalSize = -1;
            long downloaded = 0;
            try {
                java.net.URL url = new java.net.URL(DEFAULT_MODEL_URL);
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setRequestMethod("GET");
                conn.connect();

                int response = conn.getResponseCode();
                if (response != 200) {
                    throw new IOException("HTTP " + response);
                }

                totalSize = conn.getContentLengthLong();
                if (totalSize <= 0) totalSize = -1;

                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(tmpFile)) {
                    byte[] buf = new byte[65536];
                    int n;
                    long lastUpdate = 0;
                    while ((n = in.read(buf)) > 0) {
                        if (modelDownloadCancelled) {
                            throw new IOException("已取消");
                        }
                        fos.write(buf, 0, n);
                        downloaded += n;
                        // 每 300ms 更新一次 UI
                        long now = System.currentTimeMillis();
                        if (now - lastUpdate > 300) {
                            final long d = downloaded;
                            final long t = totalSize;
                            runOnUiThread(() -> {
                                if (!isFinishing() && !isDestroyed()) {
                                    tvProgress.setText(getString(R.string.katago_model_downloading,
                                            formatSize(d), t > 0 ? formatSize(t) : "?"));
                                }
                            });
                            lastUpdate = now;
                        }
                    }
                }

                if (modelDownloadCancelled) {
                    tmpFile.delete();
                    return;
                }

                // 下载完成：原子重命名
                if (dest.exists()) dest.delete();
                if (!tmpFile.renameTo(dest)) {
                    // rename 失败，手动复制
                    try (InputStream in = new java.io.FileInputStream(tmpFile);
                         FileOutputStream fos = new FileOutputStream(dest)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                    tmpFile.delete();
                }

                final String modelPath = dest.getAbsolutePath();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progressDialog.dismiss();
                    Toast.makeText(MainActivity.this, R.string.katago_model_download_done, Toast.LENGTH_SHORT).show();

                    // 保存模型路径并刷新引擎（与 importModelFile 相同流程）
                    katagoPrefs.edit().putString(PREF_MODEL_PATH, modelPath).apply();
                    vsToken++;
                    aiThinking = false;
                    clearEngineOwner();
                    if (modelPathText != null) {
                        modelPathText.setText(dest.getName());
                    }
                    // 刷新设置页按钮
                    if (downloadBtn != null) downloadBtn.setEnabled(true);
                    if (selectBtn != null) selectBtn.setEnabled(true);

                    new Thread(() -> {
                        stopAnalysisAndWait();
                        if (katagoEngine != null) katagoEngine.closeEngine();
                        katagoEngine = null;
                        enginePrepared = false;
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (liveAnalysis) runAnalysis();
                        });
                    }, "EngineReload").start();
                });

            } catch (Exception e) {
                Log.e("KataGoDownload", "下载模型失败", e);
                final String err = e.getMessage();
                tmpFile.delete();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progressDialog.dismiss();
                    if (downloadBtn != null) downloadBtn.setEnabled(true);
                    if (selectBtn != null) selectBtn.setEnabled(true);
                    Toast.makeText(MainActivity.this,
                            getString(R.string.katago_model_download_failed, err),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "KataGoModelDownload").start();
    }

    /** 格式化字节数为人类可读的字符串 */
    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private void initButtons() {
        // 工具栏按钮
        btnNew = findViewById(R.id.btn_new);
        btnLoad = findViewById(R.id.btn_load);
        btnSave = findViewById(R.id.btn_save);

        // 导航栏按钮
        btnPrevious = findViewById(R.id.btn_previous);
        btnNext = findViewById(R.id.btn_next);
        btnPass = findViewById(R.id.btn_pass);

        // 功能栏按钮
        btnComment = findViewById(R.id.btn_comment);
        btnMark = findViewById(R.id.btn_mark);
        btnPlace = findViewById(R.id.btn_place);
        btnDeleteBranch = findViewById(R.id.btn_delete_branch);
        btnScore = findViewById(R.id.btn_score);
        btnShowNumbers = findViewById(R.id.btn_show_numbers);

        // 人机对战：状态行 + 菜单下方两个开关（点击同色结束，异色切换）
        tvVsStatus = findViewById(R.id.tv_vs_status);
        btnVsAiBlack = findViewById(R.id.btn_vs_ai_black);
        btnVsAiWhite = findViewById(R.id.btn_vs_ai_white);
        btnVsAiBlack.setOnClickListener(v -> toggleVsByColor(true));
        btnVsAiWhite.setOnClickListener(v -> toggleVsByColor(false));
        updateVsStatus();

        // 摆子模式标签
        btnPlaceLabel = findViewById(R.id.btn_place_label);

        // 摆子时需要禁用的按钮列表（排除 btnPlace 本身）
        toggleButtons = java.util.Arrays.asList(
            btnNew, btnLoad, btnSave, btnShowNumbers, btnScore,
            btnMark, btnPass, btnComment, btnDeleteBranch,
            btnPrevious, btnNext
        );

        // 设置点击监听器
        btnNew.setOnClickListener(v -> onNewGame(getPreferences(Context.MODE_PRIVATE).getInt("default_board_size", GoBoard.DEFAULT_BOARD_SIZE)));
        btnNew.setOnLongClickListener(v -> { showBoardSizePicker(); return true; });
        btnLoad.setOnClickListener(v -> onLoadGame());
        btnSave.setOnClickListener(v -> onSaveGame());

        btnPrevious.setOnClickListener(v -> onPrevious());
        btnPrevious.setOnLongClickListener(v -> { onPreviousMultiStep(); return true; });
        btnNext.setOnClickListener(v -> onNext());
        btnNext.setOnLongClickListener(v -> { onNextMultiStep(); return true; });
        btnPass.setOnClickListener(v -> onPass());

        btnComment.setOnClickListener(v -> onComment());
        btnMark.setOnClickListener(v -> onMark());
        // btnPlace 融合摆子+识别:摆子模式下点击=完成摆子,非摆子模式点击=弹出选项菜单
        // 长按: 弹出识别参数设置
        btnPlace.setOnClickListener(v -> {
            if (isPlaceMode) onPlace();
            else showPlaceOrScanMenu();
        });
        btnPlace.setOnLongClickListener(v -> { showRecognitionSettings(); return true; });
        btnDeleteBranch.setOnClickListener(v -> onDeleteBranch());
        btnScore.setOnClickListener(v -> onScore());
        btnShowNumbers.setOnClickListener(v -> onShowNumbers());

        // KataGo 引擎按钮（实时分析开关，开启后首次自动在后台初始化引擎）
        btnEngineAnalyze = findViewById(R.id.btn_engine_analyze);
        // 点击：Sabaki 风格的实时分析开关；长按：弹出 KataGo 设置页
        btnEngineAnalyze.setOnClickListener(v -> onAnalyzeButtonClick());
        btnEngineAnalyze.setOnLongClickListener(v -> { showKataGoSettings(); return true; });

        katagoPrefs = getSharedPreferences("katago_settings", MODE_PRIVATE);
        autoAnalyze = katagoPrefs.getBoolean(PREF_AUTO_ANALYZE, false);
        // 同步设置中的贴目到棋盘，确保估算口径与 KataGo 引擎一致
        board.setKomi((float) Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5")));
    }

    /**
     * 分析按钮单击：开启实时分析（若未开启）或直接重新分析当前局面（若已开启）。
     * 注意：点击按钮不会关闭分析——关闭只发生在落子/棋局变化时（见 cancelLiveAnalysis）。
     * 这样分析结束后用户未落子时，点一次即可重新分析，无需两次点击。
     */
    private void onAnalyzeButtonClick() {
        if (vsMode && aiThinking) {
            // AI 正在独占引擎，无法分析：只提示稍候，不排队，避免产生非预期的自动分析
            Toast.makeText(this, R.string.vs_wait_thinking, Toast.LENGTH_SHORT).show();
            return;
        }
        liveAnalysis = true;
        Toast.makeText(this, R.string.engine_analyzing, Toast.LENGTH_SHORT).show();
        runAnalysis();
    }

    /** 取消分析：清除棋盘标记并复位按钮（棋盘变化后调用，确保提示消失） */
    private void cancelLiveAnalysis() {
        // 无条件中止：使进行中的旧分析作废，避免旧结果回写新棋盘
        analysisToken.incrementAndGet();
        liveAnalysis = false;
        stopLiveAnim();
        // 棋局已变化，旧分析结果失效，清除步数行末的胜率/优子
        lastWinrate = -1;
        lastScoreLead = 0;
        // 同步刷新步数行，去掉已失效的胜率/优子后缀（避免递归调用 updateCommentDisplay）
        if (moveCountText != null) {
            int cur = board.getCurrentMoveIndex();
            String pl = board.getCurrentPlayer() == GoBoard.BLACK ? "黑方" : "白方";
            moveCountText.setText("步数: " + cur + " " + pl);
        }
        if (btnEngineAnalyze != null) btnEngineAnalyze.setText(R.string.menu_engine_live_off);
        boardView.clearAnalysisMarks();
        boardView.refresh();
    }

    /** 长按「实时分析」弹出 KataGo 设置页（仅主要设置项） */
    private void showKataGoSettings() {
        View view = getLayoutInflater().inflate(R.layout.dialog_katago_settings, null);

        SeekBar seekStrength = view.findViewById(R.id.seek_strength);
        TextView tvStrength = view.findViewById(R.id.tv_strength);
        SeekBar seekTopN = view.findViewById(R.id.seek_topn);
        TextView tvTopN = view.findViewById(R.id.tv_topn);
        SeekBar seekTimeScale = view.findViewById(R.id.seek_time_scale);
        TextView tvTimeScale = view.findViewById(R.id.tv_time_scale);
        Spinner spinnerKomi = view.findViewById(R.id.spinner_komi);
        Spinner spinnerThreads = view.findViewById(R.id.spinner_threads);

        // 模型文件（从任意目录选择，不再内置 APK）
        TextView tvModelPath = view.findViewById(R.id.tv_model_path);
        modelPathText = tvModelPath;
        String curModel = katagoPrefs.getString(PREF_MODEL_PATH, "");
        if (curModel.isEmpty()) {
            tvModelPath.setText(R.string.katago_model_not_set);
        } else {
            tvModelPath.setText(new File(curModel).getName());
        }
        view.findViewById(R.id.btn_model_select).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            // 模型可能是 .bin.gz 或 .txt.gz 等多种 gzip 格式，用 */* 显示所有文件，
            // 避免系统按扩展名/MIME 过滤掉 .txt.gz 这类文件。
            intent.setType("*/*");
            modelPickerLauncher.launch(intent);
        });

        // 下载默认模型按钮
        view.findViewById(R.id.btn_model_download).setOnClickListener(v -> {
            if (!curModel.isEmpty() && new File(curModel).exists()) {
                // 已有模型：提示用户是否覆盖
                new AlertDialog.Builder(this)
                        .setTitle(R.string.katago_model_download)
                        .setMessage(R.string.katago_model_already_set)
                        .setPositiveButton(android.R.string.ok, (d, w) -> downloadDefaultModel(view))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            } else {
                downloadDefaultModel(view);
            }
        });

        // 分析强度（默认低档 100 visits：EIGEN 纯 CPU 下保证 AGM H6 等低端机可秒级返回）
        int strengthIdx = katagoPrefs.getInt(PREF_MAX_VISITS, 1);
        seekStrength.setProgress(strengthIdx);
        tvStrength.setText(String.valueOf(STRENGTH_VISITS[strengthIdx]));
        seekStrength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                tvStrength.setText(String.valueOf(STRENGTH_VISITS[p]));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        // 分析时间尺度（秒）：1-30，实时分析与人机对战共用
        int timeScale = readMaxTimeSeconds();
        seekTimeScale.setProgress(timeScale);
        tvTimeScale.setText(timeScale + "s");
        seekTimeScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                tvTimeScale.setText(clampTimeScale(p) + "s");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        // 显示步数
        int topN = katagoPrefs.getInt(PREF_TOP_N, 5);
        seekTopN.setProgress(topN);
        tvTopN.setText(String.valueOf(topN));
        seekTopN.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                tvTopN.setText(String.valueOf(p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        // 贴目
        ArrayAdapter<String> komiAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, KOMI_VALUES);
        komiAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerKomi.setAdapter(komiAdapter);
        String curKomi = katagoPrefs.getString(PREF_KOMI, "7.5");
        for (int i = 0; i < KOMI_VALUES.length; i++) {
            if (KOMI_VALUES[i].equals(curKomi)) { spinnerKomi.setSelection(i); break; }
        }

        // 线程数
        ArrayAdapter<Integer> threadAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, THREAD_VALUES);
        threadAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerThreads.setAdapter(threadAdapter);
        int curThreads = katagoPrefs.getInt(PREF_THREADS, 4);
        for (int i = 0; i < THREAD_VALUES.length; i++) {
            if (THREAD_VALUES[i] == curThreads) { spinnerThreads.setSelection(i); break; }
        }

        // 全自动分析开关
        Switch switchAutoAnalyze = view.findViewById(R.id.switch_auto_analyze);
        switchAutoAnalyze.setChecked(katagoPrefs.getBoolean(PREF_AUTO_ANALYZE, false));

        // 死活模式开关
        Switch switchTsume = view.findViewById(R.id.switch_tsume_mode);
        switchTsume.setChecked(katagoPrefs.getBoolean(PREF_TSUME_MODE, false));

        new AlertDialog.Builder(this)
                .setView(view)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    boolean auto = switchAutoAnalyze.isChecked();
                    boolean tsume = switchTsume.isChecked();
                    katagoPrefs.edit()
                            .putInt(PREF_MAX_VISITS, seekStrength.getProgress())
                            .putInt(PREF_MAX_TIME, clampTimeScale(seekTimeScale.getProgress()))
                            .putInt(PREF_TOP_N, seekTopN.getProgress())
                            .putString(PREF_KOMI, KOMI_VALUES[spinnerKomi.getSelectedItemPosition()])
                            .putInt(PREF_THREADS, THREAD_VALUES[spinnerThreads.getSelectedItemPosition()])
                            .putBoolean(PREF_AUTO_ANALYZE, auto)
                            .putBoolean(PREF_TSUME_MODE, tsume)
                            .apply();
                    autoAnalyze = auto;
                    // 立即把设置中的贴目同步到棋盘，使估算口径随之更新
                    board.setKomi((float) Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5")));
                    // 自动分析设置即时生效（对战开关已移至主菜单下方，不在此处处理）
                    if (autoAnalyze) {
                        liveAnalysis = true;
                        if (!aiThinking && !engineBusy) runAnalysis();
                    } else {
                        cancelLiveAnalysis();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** 读取时间尺度设置（秒），钳制到 1-30 */
    private int readMaxTimeSeconds() {
        if (katagoPrefs == null) return DEFAULT_MAX_TIME;
        return clampTimeScale(katagoPrefs.getInt(PREF_MAX_TIME, DEFAULT_MAX_TIME));
    }

    /** 把 SeekBar / 设置值钳制到 1-30 秒 */
    private int clampTimeScale(int v) {
        return Math.max(1, Math.min(30, v));
    }

    /** 分析进行时按钮变色 + "分析中..." 文字动画 */
    private void startLiveAnim() {
        if (liveBtnAnim != null) return; // 已在动画中
        // 只有后台分析进程真正在运行时才启动动画（否则不显示"分析中"）
        if (!engineBusy) return;
        // 文字动画：分析中 / 分析中. / 分析中.. / 分析中...
        liveDot = 0;
        liveTextRunnable = new Runnable() {
            @Override
            public void run() {
                if (!engineBusy) return; // 后台进程不在运行则停止动画
                liveDot = (liveDot + 1) % 4;
                StringBuilder s = new StringBuilder("分析中");
                for (int i = 0; i < liveDot; i++) s.append(".");
                if (btnEngineAnalyze != null) btnEngineAnalyze.setText(s.toString());
                liveTextHandler.postDelayed(this, 400);
            }
        };
        liveTextHandler.post(liveTextRunnable);
        // 背景色在橙色高亮与绿色之间呼吸脉冲
        int colorHot = Color.parseColor("#FF7A1A");
        int colorIdle = Color.parseColor("#2E7D32");
        liveBtnAnim = ValueAnimator.ofObject(new ArgbEvaluator(), colorHot, colorIdle);
        liveBtnAnim.setDuration(700);
        liveBtnAnim.setRepeatMode(ValueAnimator.REVERSE);
        liveBtnAnim.setRepeatCount(ValueAnimator.INFINITE);
        liveBtnAnim.addUpdateListener(a -> {
            if (btnEngineAnalyze != null)
                btnEngineAnalyze.setBackgroundTintList(
                        ColorStateList.valueOf((int) a.getAnimatedValue()));
        });
        liveBtnAnim.start();
    }

    /** 停止动画，恢复静态绿色按钮（必须在主线程执行，因涉及 View 动画） */
    /** 等引擎空闲后再启动分析：每 150ms 重试；上限覆盖 maxTime（最长 30s）+ 余量，全程不阻塞 UI 线程。
     *  注：主路径已是「作废分析在 finally 主动接力」，此处仅作兜底。 */
    private void scheduleAnalysisWhenIdle(final int attempt) {
        // 150ms/次，覆盖 maxTime 上界 30s 需 200 次，留余量取 220 次（约 33s）
        final int maxAttempts = 220;
        scoreEstimateHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (!liveAnalysis) return;
            if (engineBusy) {
                if (attempt < maxAttempts) scheduleAnalysisWhenIdle(attempt + 1);
                return;
            }
            runAnalysis();
        }, 150);
    }

    private void stopLiveAnim() {
        liveTextHandler.removeCallbacks(liveTextRunnable);
        liveTextRunnable = null;
        runOnUiThread(() -> {
            if (liveBtnAnim != null) {
                liveBtnAnim.cancel();
                liveBtnAnim = null;
            }
            if (btnEngineAnalyze == null) return; // 按钮尚未初始化（如 onCreate 早期）
            btnEngineAnalyze.setBackgroundTintList(null);
            // 后台进程已停止：恢复为普通静态文案，不再显示"分析中"
            btnEngineAnalyze.setText(R.string.menu_engine_live_off);
        });
    }

    /**
     * Sabaki 风格：后台分析当前局面，仅在棋盘上用圆圈+胜率标出最优几手，不弹窗。
     * 落子 / 上一步 / 下一步 / 加载棋谱后都会自动调用，实现"不断给出最优步子"。
     */
    private void runAnalysis() {
        if (!liveAnalysis) {
            return;
        }
        if (engineBusy) {
            // 引擎忙时忽略本次请求（不自动排队，需用户再次点击）
            return;
        }
        if (board == null || board.getGameTree() == null) return;

        final int engineToken = acquireEngine(); // 独占引擎；失败则放弃本次分析
        if (engineToken == 0) return;
        analysisEngineToken.set(engineToken);
        startLiveAnim();
        final int myToken = analysisToken.incrementAndGet(); // 本次分析令牌，用于棋盘变化时丢弃旧结果

        analysisThread = new Thread(() -> {
            List<AnalysisMark> marks = null;
            final double[] resultStats = {-1, 0}; // [胜率, 目差]；仅当 token 有效时提交到全局字段
            try {
                if (katagoEngine == null) katagoEngine = new KataGoEngine();
                // 原子 check-then-prepare：与分析/AI/估算线程并发时也不会重复 initialize()。
                // enginePrepared 仅为 UI 侧快速判断， natives 侧的 initialized 才是权威。
                if (!enginePrepared) {
                    String modelPath = katagoPrefs.getString(PREF_MODEL_PATH, "");
                    String err = katagoEngine.ensurePrepared(this, modelPath);
                    if (err != null) {
                        Log_e("prepare 失败: " + err, null);
                        final String finalErr = err;
                        runOnUiThread(() -> Toast.makeText(this,
                                "引擎准备失败（完整错误见 logcat）：\n" + finalErr,
                                Toast.LENGTH_LONG).show());
                        return;
                    }
                    enginePrepared = true;
                }

                // 取当前真实棋盘状态的快照发给引擎（不挖死子：死活完全由 KataGo 判定，全自动）。
                // 用深拷贝避免后台分析期间主线程落子造成的数据竞争。
                int[][] boardState = board.getBoardSnapshot();
                int boardSize = boardState.length; // 棋盘边长（通常 19）
                int who = board.getCurrentPlayer();

                // 读取 KataGo 设置（长按按钮设置，下一次分析自动生效）
                int strengthIdx = katagoPrefs.getInt(PREF_MAX_VISITS, 1);
                // 自动/实时分析降档以加快结果返回（最多 100 visits）
                if (strengthIdx > 1) strengthIdx = 1;
                int maxVisits = STRENGTH_VISITS[strengthIdx];
                int threads = katagoPrefs.getInt(PREF_THREADS, 4);
                int topN = katagoPrefs.getInt(PREF_TOP_N, 5);
                boolean includePolicy = true;
                double komi = Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5"));
                boolean tsumeMode = katagoPrefs.getBoolean(PREF_TSUME_MODE, false);
                // 时间尺度：实时分析每次思考的最长秒数（1-30s），与 maxVisits 任一先到即停
                double maxTimeSeconds = readMaxTimeSeconds();
                // 同步设置中的贴目到棋盘（ScoreEstimator），使落子瞬间的启发式兜底
                // 与 KataGo 引擎使用同一贴目，避免覆盖时因贴目不一致而跳变。
                board.setKomi((float) komi);

                AnalysisResult result = katagoEngine.analyze(boardState, boardSize, maxVisits, who,
                        komi, threads, includePolicy, tsumeMode, maxTimeSeconds);

                // 暂存引擎计算结果，仅在 token 有效时于主线程提交，避免作废的旧局面结果污染显示
                resultStats[0] = result.rootWinrate;
                resultStats[1] = result.rootScoreLead;

                // 只取最优 N 手，像 Sabaki 一样只在棋盘上给出最优的几个步子
                marks = new ArrayList<>();
                int top = Math.min(topN, result.moves.size());
                for (int i = 0; i < top; i++) {
                    KataGoEngine.AnalysisMove m = result.moves.get(i);
                    marks.add(new AnalysisMark(m.x, m.y, m.winrate, m.order));
                }
            } catch (Exception e) {
                Log_e("KataGo分析异常", e);
            } finally {
                // 仅当自己仍是 owner 才释放：若期间被人机对战抢占了引擎，
                // 本作废任务的 release 不得把 AI 任务的忙标志清成 false。
                releaseEngine(engineToken);
                analysisEngineToken.compareAndSet(engineToken, 0);
                // 后台进程结束，无条件停止动画（不显示"分析中"）
                stopLiveAnim();
                // 若期间棋盘已变化（令牌不一致），丢弃旧局面的结果，保持提示消失
                final List<AnalysisMark> finalMarks = marks;
                if (myToken == analysisToken.get()) {
                    runOnUiThread(() -> {
                        // 过滤当前局面下无法落子的候选点（打劫立即回提、自杀、全局同形），
                        // 避免棋盘提示与实际可落子位置不一致
                        List<AnalysisMark> legalMarks = null;
                        if (finalMarks != null) {
                            legalMarks = new ArrayList<>();
                            for (AnalysisMark mark : finalMarks) {
                                if (mark.x < 0 || mark.y < 0) continue; // pass 本就不绘制
                                if (board.isLegalMove(mark.x, mark.y)) legalMarks.add(mark);
                            }
                        }
                        if (legalMarks != null) boardView.setAnalysisMarks(legalMarks);
                        else boardView.clearAnalysisMarks();
                        // 仅在结果有效时提交胜率/目差到全局字段（此时必在主线程，安全）
                        lastWinrate = resultStats[0];
                        lastScoreLead = resultStats[1];
                        // 刷新步数行末的胜率/优子（以引擎结果为准）
                        int cur = board.getCurrentMoveIndex();
                        String pl = board.getCurrentPlayer() == GoBoard.BLACK ? "黑方" : "白方";
                        moveCountText.setText("步数: " + cur + " " + pl + buildAnalysisSuffix());
                    });
                } else {
                    // 局面在本次分析期间变化（令牌失配），旧结果已丢弃。
                    // 主动接力分析最新局面：不依赖 scheduleAnalysisWhenIdle 的固定轮询窗口
                    // （该窗口可能小于 maxTime，导致长思考后新局面再也不分析）。
                    // 引擎已在本 finally 开头释放，runAnalysis 内部会再查 engineBusy/令牌，安全。
                    runOnUiThread(() -> {
                        if (liveAnalysis && autoAnalyze && !vsMode
                                && !isFinishing() && !isDestroyed()) {
                            runAnalysis();
                        }
                    });
                }
                if (Thread.currentThread() == analysisThread) analysisThread = null;
            }
        });
        analysisThread.start();
    }

    /**
     * 等待后台分析线程结束（最多 3s）并精确释放其引擎令牌。
     * 只释放「分析任务自己」持有的 token：若期间引擎已被人机对战任务接管，
     * 分析 token 已失配，releaseEngine 不会误清 AI 任务的忙标志。
     * 不改 liveAnalysis 开关本身。
     */
    private void stopAnalysisAndWait() {
        Thread t = analysisThread;
        if (t != null && t.isAlive() && t != Thread.currentThread()) {
            // 等待窗口覆盖当前 maxTime（最长 30s）+ 余量，确保 native 分析结束后再 close，
            // 避免 closeEngine 阻塞在 NATIVE_LOCK 上遗留竞态。仅在模型切换后台线程调用，不阻塞 UI。
            try {
                t.join((long) readMaxTimeSeconds() * 1000 + 2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        analysisThread = null;
        int tok = analysisEngineToken.getAndSet(0);
        releaseEngine(tok);
    }

    private void Log_e(String msg, Exception e) {
        android.util.Log.e("MainActivity", msg, e);
    }

    /** 安全取错误消息：null 时用占位文案，避免 Toast 显示字面量 "null"。 */
    private String safeError(Throwable t) {
        if (t == null) return getString(R.string.vs_error_unknown);
        String m = t.getMessage();
        return (m == null || m.isEmpty()) ? getString(R.string.vs_error_unknown) : m;
    }

    // ==================== 引擎独占令牌（跨线程） ====================
    /** 尝试独占引擎；返回非零 token 表示获取成功，0 表示已被其它任务占用。 */
    private int acquireEngine() {
        int token = engineTokenSeq.incrementAndGet();
        if (engineOwner.compareAndSet(0, token)) {
            engineBusy = true;
            return token;
        }
        return 0;
    }

    /**
     * 强制夺取引擎独占权（用于人机对战抢占分析引擎）。返回新 token。
     * 夺取后旧 owner 的 release 会因 token 不匹配而失效，不会误清 busy 标志。
     */
    private int forceAcquireEngine() {
        int token = engineTokenSeq.incrementAndGet();
        engineOwner.set(token);
        engineBusy = true;
        return token;
    }

    /** 仅当自己仍是 owner 时释放；作废任务的 release 无效。 */
    private void releaseEngine(int token) {
        if (token != 0 && engineOwner.compareAndSet(token, 0)) {
            engineBusy = false;
        }
    }

    /** 无条件清空占用（仅生命周期收尾调用，如 onDestroy / 切换模型）。 */
    private void clearEngineOwner() {
        engineOwner.set(0);
        engineBusy = false;
    }

    private void onBoardTouch(int x, int y) {
        // 人机对战：AI 回合 / AI 思考期间禁止用户落子
        if (vsMode) {
            if (aiThinking) {
                Toast.makeText(this, R.string.vs_wait_thinking, Toast.LENGTH_SHORT).show();
                return;
            }
            if (board.getCurrentPlayer() != humanColor) {
                Toast.makeText(this, R.string.vs_not_your_turn, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        boardView.setTerritoryMode(false);
        boolean success = board.placeStone(x, y);
        if (success) {
            // 放大落子完成后自动恢复 1x 全景，便于继续看整盘；落子失败则保持当前视角
            boardView.resetZoom();
            boardView.refresh();
            updateCommentDisplay();
            // 用户落子后轮到 AI，自动触发应手
            if (vsMode && board.getCurrentPlayer() == aiColor) {
                requestAiMove();
            }
        } else {
            String errorMessage = board.getLastErrorMessage();
            if (errorMessage != null && !errorMessage.isEmpty()) {
                Toast.makeText(this, errorMessage, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "此处不能落子", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void onNewGame() {
        onNewGame(board.getBoardSize());
    }

    private void onNewGame(int size) {
        // 改变棋局历史会破坏对战状态，自动退出人机对战
        exitVsMode(false);
        if (size <= 0) size = GoBoard.DEFAULT_BOARD_SIZE;
        // 若尺寸变化, 需要重新构造 GoBoard 并绑定到 boardView
        if (board == null || board.getBoardSize() != size) {
            board = new GoBoard(size);
            boardView.setBoard(board);
            boardView.setOnBoardTouchListener(this::onBoardTouch);
            if (branchSelectListener != null) boardView.setOnBranchSelectListener(branchSelectListener);
            if (branchDeleteListener != null) boardView.setOnBranchDeleteListener(branchDeleteListener);
            if (markPlaceListener != null) boardView.setOnMarkPlaceListener(markPlaceListener);
        }
        board.newGame(size);
        // 同步 KataGo 设置中的贴目(棋盘新建会重置 komi)
        board.setKomi((float) Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5")));
        boardView.refresh();
        updateCommentDisplay();
        // 清除保存的游戏状态
        clearSavedGameState();
    }

    /** 长按新建：弹出棋盘大小选择(9/13/19 + 自定义)，选择后保存并立即开新局。
     *  自定义允许输入 2~25 路的任意整数。 */
    private void showBoardSizePicker() {
        final int[] presets = {9, 13, 19};
        final String[] presetLabels = {"9 路(小棋盘)", "13 路(中棋盘)", "19 路(标准)", "自定义…"};
        int currentSize = board != null ? board.getBoardSize() : GoBoard.DEFAULT_BOARD_SIZE;
        int checked = 2;
        for (int i = 0; i < presets.length; i++) if (presets[i] == currentSize) checked = i;
        final int[] selected = {checked};

        androidx.appcompat.app.AlertDialog.Builder b = new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("选择棋盘大小")
            .setSingleChoiceItems(presetLabels, checked, (d, w) -> {
                selected[0] = w;
                if (w == presets.length) {
                    // 用户点了"自定义…", 立刻关单选框弹输入框
                    d.dismiss();
                    showCustomBoardSizeInput();
                }
            })
            .setPositiveButton("确定", (d, w) -> {
                if (selected[0] < presets.length) {
                    int newSize = presets[selected[0]];
                    applyNewBoardSize(newSize);
                }
            })
            .setNegativeButton("取消", null);
        b.show();
    }

    private static final int MIN_CUSTOM_SIZE = 2;
    private static final int MAX_CUSTOM_SIZE = 25;

    /** 自定义路数输入框，合法范围 2~25 */
    private void showCustomBoardSizeInput() {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(String.format("输入 %d~%d 之间的整数", MIN_CUSTOM_SIZE, MAX_CUSTOM_SIZE));
        int currentSize = board != null ? board.getBoardSize() : GoBoard.DEFAULT_BOARD_SIZE;
        input.setText(Integer.toString(currentSize));
        input.selectAll();

        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("自定义棋盘路数")
            .setView(input)
            .setPositiveButton("确定", (d, w) -> {
                String txt = input.getText() == null ? "" : input.getText().toString().trim();
                try {
                    int n = Integer.parseInt(txt);
                    if (n < MIN_CUSTOM_SIZE || n > MAX_CUSTOM_SIZE) {
                        Toast.makeText(this, "范围 " + MIN_CUSTOM_SIZE + "~" + MAX_CUSTOM_SIZE, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    applyNewBoardSize(n);
                } catch (NumberFormatException e) {
                    Toast.makeText(this, "请输入合法整数", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void applyNewBoardSize(int newSize) {
        getPreferences(Context.MODE_PRIVATE).edit().putInt("default_board_size", newSize).apply();
        onNewGame(newSize);
        Toast.makeText(this, "已切换到 " + newSize + " 路棋盘", Toast.LENGTH_SHORT).show();
    }

    /** 以引擎计算结果为准，拼接“胜率/优子”后缀到步数行末（相对当前行棋方）。
     *  若引擎结果尚不可用（未分析/分析中），则提示“计算中…”，避免显示一个会被覆盖的粗糙估值误导用户。 */
    private String buildAnalysisSuffix() {
        if (lastWinrate >= 0) {
            double winPct = lastWinrate * 100.0;
            if (lastScoreLead >= 0) {
                return String.format(Locale.US, " | 胜率%.1f%% 优%.2f子", winPct, lastScoreLead);
            } else {
                return String.format(Locale.US, " | 胜率%.1f%% 差%.2f子", winPct, -lastScoreLead);
            }
        }
        // 兜底：引擎结果未回来前，统一提示“计算中…”，不在界面上呈现未定估值
        return " | 计算中…";
    }

    /**
     * 更新注释和步数显示
     */
    private void updateCommentDisplay() {
        // 更新步数显示
        int currentIndex = board.getCurrentMoveIndex();
        int totalMoves = board.getMoveHistory().size();
        String player = board.getCurrentPlayer() == GoBoard.BLACK ? "黑方" : "白方";
        // 对战时若未开启分析，步数行不挂「计算中…」；开启时与打谱一致显示胜率/目差
        String suffix = (vsMode && !liveAnalysis) ? "" : buildAnalysisSuffix();
        moveCountText.setText("步数: " + currentIndex + " " + player + suffix);

        // 更新注释显示
        String comment = board.getCurrentComment();
        if (comment != null && !comment.isEmpty()) {
            commentText.setText(comment);
        } else {
            commentText.setText("");
        }

        // 局面已变化：若开启全自动分析，则立即对当前局面重新分析；
        // 否则清除旧标记并复位（需用户再次点击分析按钮）
        if (vsMode) {
            // 局面已变：作废旧分析结果、清除标记。
            // 对战期间分析严格跟随「自动分析」开关：未开启则落子后不再自动分析；
            // 用户手动点「实时分析」只对当前局面生效一次。
            analysisToken.incrementAndGet();
            stopLiveAnim();
            lastWinrate = -1;
            lastScoreLead = 0;
            boardView.clearAnalysisMarks();
            liveAnalysis = autoAnalyze;
            updateVsStatus();
        } else if (autoAnalyze && !isFinishing()) {
            liveAnalysis = true;
            // 局面已变，立即清除棋盘上一步的旧标记，避免残留，等新分析回来再绘制
            boardView.clearAnalysisMarks();
            // 若上一步分析仍在运行（engineBusy=true），runAnalysis 会直接丢弃本次请求，
            // 导致旧提示被 stopLiveAnim 清掉后再也不出现。这里先等待旧分析结束
            // （其 finally 因 token 不匹配不会重绘旧局面），再启动新的分析，提示即可连续显示。
            if (engineBusy) {
                // 不阻塞 UI：旧分析结束后再重试启动新分析（原先 join(3s) 在 UI 线程 → ANR）
                scheduleAnalysisWhenIdle(0);
            } else {
                runAnalysis();
            }
        } else {
            cancelLiveAnalysis();
        }
    }

    private void onPlace() {
        // 摆子会重建棋局，自动退出人机对战
        exitVsMode(false);
        // 切换摆子模式
        isPlaceMode = !isPlaceMode;
        boardView.setPlaceMode(isPlaceMode);
        if (isPlaceMode) {
            // === 进入摆子模式 ===
            // 把当前棋盘状态同步到座子列表，以当前局面为基础修改
            board.syncBoardToHandicap();
            // 禁用其他按钮，改变摆子按钮外观(红色醒目)
            setButtonsEnabledForSetup(false);
            btnPlaceLabel.setText("完成");
            btnPlaceLabel.setTextColor(android.graphics.Color.WHITE);
            btnPlace.setBackgroundResource(R.drawable.btn_place_active);
            // 不在此处 Toast,Toast 由调用方控制(避免识别后重复提示)
        } else {
            // === 完成摆子 ===
            // 恢复按钮外观
            setButtonsEnabledForSetup(true);
            btnPlaceLabel.setText("摆子");
            btnPlaceLabel.setTextColor(getResources().getColor(R.color.text_secondary));
            btnPlace.setBackgroundResource(R.drawable.btn_secondary);

            // 保存当前座子（必须在后台线程之前因为board会被newGame重置）
            final java.util.List<GoBoard.Position> savedBlackStones = new java.util.ArrayList<>(board.getBlackHandicapStones());
            final java.util.List<GoBoard.Position> savedWhiteStones = new java.util.ArrayList<>(board.getWhiteHandicapStones());

            Toast.makeText(this, "处理中...", Toast.LENGTH_SHORT).show();

            // 耗时操作放到后台线程，避免主线程 ANR
            new Thread(() -> {
                // 重新开始游戏（清除之前的走子）
                board.newGame();

                // 恢复座子
                board.clearHandicapStones();
                for (GoBoard.Position pos : savedBlackStones) {
                    board.addBlackHandicapStone(pos.x, pos.y);
                }
                for (GoBoard.Position pos : savedWhiteStones) {
                    board.addWhiteHandicapStone(pos.x, pos.y);
                }
                board.applyHandicapStones();

                // 自动提掉死子
                int deadCount = board.cleanupDeadStonesAfterSetup();

                // 最终统计
                int blackCount = board.getBlackHandicapStones().size();
                int whiteCount = board.getWhiteHandicapStones().size();
                int total = blackCount + whiteCount;
                // 注意：摆子不应等同于“让子数(handiap)”。handicap 表示标准让子布局，
                // 若按黑子数量设置，保存的 SGF 会带上错误的 HA，重新加载时 setupHandicap
                // 会按标准星位再放一批黑子（四角），导致多出棋子。摆子仅依赖座子列表(AB/AW)还原。
                board.setHandicap(0);

                String deadInfo = deadCount > 0 ? "，已自动提" + deadCount + "死子" : "";

                // 回到主线程弹对话框
                new Handler(Looper.getMainLooper()).post(() -> {
                    String[] playerOptions = {"黑方先手", "白方先手"};
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("选择下一步")
                        .setItems(playerOptions, (dialog, which) -> {
                            if (which == 0) {
                                board.setCurrentPlayer(GoBoard.BLACK);
                                Toast.makeText(MainActivity.this, "已设置 " + blackCount + "黑 " + whiteCount + "白 共" + total + "子，黑方先手" + deadInfo, Toast.LENGTH_SHORT).show();
                            } else {
                                board.setCurrentPlayer(GoBoard.WHITE);
                                Toast.makeText(MainActivity.this, "已设置 " + blackCount + "黑 " + whiteCount + "白 共" + total + "子，白方先手" + deadInfo, Toast.LENGTH_SHORT).show();
                            }
                            boardView.refresh();
                            updateCommentDisplay();
                        })
                        .show();
                });
            }).start();
        }
    }

    /** 摆子模式下禁用/启用其他按钮 */
    private void setButtonsEnabledForSetup(boolean enabled) {
        float alpha = enabled ? 1.0f : 0.4f;
        for (View btn : toggleButtons) {
            btn.setEnabled(enabled);
            btn.setAlpha(alpha);
        }
    }

    // ==================== 拍照识别 (Moku ONNX) ====================

    /** 点击识别按钮：弹出"拍照/相册"选择对话框。 */
    /** 弹出菜单选择 [摆子 / 拍照识别 / 相册识别],带图标。 */
    private void showPlaceOrScanMenu() {
        String[] options = {
            getString(R.string.place_stones),
            getString(R.string.scan_camera),
            getString(R.string.scan_gallery)
        };
        int[] icons = {
            R.drawable.ic_place,
            R.drawable.ic_camera,
            R.drawable.ic_gallery
        };
        // 自定义 ArrayAdapter: 左图标 + 文字
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                this, android.R.layout.select_dialog_item, options) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                TextView tv = (TextView) view;
                tv.setCompoundDrawablesWithIntrinsicBounds(icons[position], 0, 0, 0);
                tv.setCompoundDrawablePadding(24);
                tv.setTextSize(16);
                return view;
            }
        };
        new AlertDialog.Builder(this)
            .setTitle(R.string.place_stones)
            .setAdapter(adapter, (dialog, which) -> {
                switch (which) {
                    case 0:
                        onPlace();
                        Toast.makeText(this, "在当前局面上摆子(黑棋),完成后点'完成'按钮",
                                Toast.LENGTH_SHORT).show();
                        break;
                    case 1: startCameraCapture(); break;
                    case 2: startGalleryPick(); break;
                }
            })
            .show();
    }

/** 调起相机拍照（需先取得 CAMERA 权限）。 */
    private void startCameraCapture() {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.CAMERA)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            android.util.Log.w(TAG, "startCameraCapture: 缺 CAMERA 权限, 请求中");
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 1010);
            return;
        }
        Intent intent = new Intent();
        pendingCameraUri = com.gosgf.app.util.ImageSourcePicker
                .createCameraIntent(this, intent, "board_" + System.currentTimeMillis());
        android.util.Log.i(TAG, "startCameraCapture: launch uri=" + pendingCameraUri);
        cameraLauncher.launch(intent);
    }

    /** 调起相册选图（Android 13+ 用 READ_MEDIA_IMAGES；以下用 READ_EXTERNAL_STORAGE）。 */
    private void startGalleryPick() {
        String perm;
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            perm = android.Manifest.permission.READ_MEDIA_IMAGES;
        } else {
            perm = android.Manifest.permission.READ_EXTERNAL_STORAGE;
        }
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(perm)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            android.util.Log.w(TAG, "startGalleryPick: 缺 " + perm + ", 请求中");
            requestPermissions(new String[]{perm}, 1011);
            return;
        }
        Intent intent = new Intent();
        com.gosgf.app.util.ImageSourcePicker.createGalleryIntent(intent);
        android.util.Log.i(TAG, "startGalleryPick: launch");
        galleryLauncher.launch(Intent.createChooser(intent, getString(R.string.scan_gallery)));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length == 0 || grantResults[0]
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        if (requestCode == 1010) startCameraCapture();
        else if (requestCode == 1011) startGalleryPick();
    }

    /** 长按摆子: 弹出识别参数设置对话框 */
    private void showRecognitionSettings() {
        com.gosgf.app.util.RecognitionSettings rs =
                com.gosgf.app.util.RecognitionSettings.load(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_recognition_settings, null);

        SeekBar seekThreshold = view.findViewById(R.id.seekThreshold);
        TextView tvThresholdVal = view.findViewById(R.id.tvThresholdVal);
        SeekBar seekCornerThreshold = view.findViewById(R.id.seekCornerThreshold);
        TextView tvCornerThresholdVal = view.findViewById(R.id.tvCornerThresholdVal);
        SeekBar seekMaxDeviation = view.findViewById(R.id.seekMaxDeviation);
        TextView tvMaxDeviationVal = view.findViewById(R.id.tvMaxDeviationVal);
        SeekBar seekOverflowMargin = view.findViewById(R.id.seekOverflowMargin);
        TextView tvOverflowMarginVal = view.findViewById(R.id.tvOverflowMarginVal);
        SeekBar seekAbsBlackLum = view.findViewById(R.id.seekAbsBlackLum);
        TextView tvAbsBlackLumVal = view.findViewById(R.id.tvAbsBlackLumVal);
        SeekBar seekAbsWhiteLum = view.findViewById(R.id.seekAbsWhiteLum);
        TextView tvAbsWhiteLumVal = view.findViewById(R.id.tvAbsWhiteLumVal);

        // threshold: 0.015~0.10 → 0~100
        seekThreshold.setMax(100);
        seekThreshold.setProgress((int) ((rs.threshold - 0.015f) / 0.085f * 100));
        tvThresholdVal.setText(String.format(Locale.getDefault(), "%.3f", rs.threshold));
        seekThreshold.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float v = 0.015f + progress / 100f * 0.085f;
                tvThresholdVal.setText(String.format(Locale.getDefault(), "%.3f", v));
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        // cornerThreshold: 0.001~0.05 → 0~50
        seekCornerThreshold.setMax(50);
        seekCornerThreshold.setProgress((int) ((rs.cornerThreshold - 0.001f) / 0.049f * 50));
        tvCornerThresholdVal.setText(String.format(Locale.getDefault(), "%.3f", rs.cornerThreshold));
        seekCornerThreshold.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float v = 0.001f + progress / 50f * 0.049f;
                tvCornerThresholdVal.setText(String.format(Locale.getDefault(), "%.3f", v));
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        // maxDeviation: 0.3~1.0 → 0~100
        seekMaxDeviation.setMax(100);
        seekMaxDeviation.setProgress((int) ((rs.maxDeviation - 0.3f) / 0.7f * 100));
        tvMaxDeviationVal.setText(String.format(Locale.getDefault(), "%.2f", rs.maxDeviation));
        seekMaxDeviation.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float v = 0.3f + progress / 100f * 0.7f;
                tvMaxDeviationVal.setText(String.format(Locale.getDefault(), "%.2f", v));
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        // overflowMargin: 0.0~0.15 → 0~30
        seekOverflowMargin.setMax(30);
        seekOverflowMargin.setProgress((int) (rs.overflowMargin / 0.15f * 30));
        tvOverflowMarginVal.setText(String.format(Locale.getDefault(), "%.2f", rs.overflowMargin));
        seekOverflowMargin.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float v = progress / 30f * 0.15f;
                tvOverflowMarginVal.setText(String.format(Locale.getDefault(), "%.2f", v));
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        // absBlackLum: 10~80 → 0~100
        seekAbsBlackLum.setMax(70);
        seekAbsBlackLum.setProgress(rs.absBlackLum - 10);
        tvAbsBlackLumVal.setText(String.valueOf(rs.absBlackLum));
        seekAbsBlackLum.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                tvAbsBlackLumVal.setText(String.valueOf(progress + 10));
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        // absWhiteLum: 200~255 → 0~55
        seekAbsWhiteLum.setMax(55);
        seekAbsWhiteLum.setProgress(rs.absWhiteLum - 200);
        tvAbsWhiteLumVal.setText(String.valueOf(rs.absWhiteLum));
        seekAbsWhiteLum.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                tvAbsWhiteLumVal.setText(String.valueOf(progress + 200));
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        new AlertDialog.Builder(this)
            .setTitle("识别参数设置")
            .setView(view)
            .setPositiveButton("保存", (d, w) -> {
                rs.threshold = 0.015f + seekThreshold.getProgress() / 100f * 0.085f;
                rs.cornerThreshold = 0.001f + seekCornerThreshold.getProgress() / 50f * 0.049f;
                rs.maxDeviation = 0.3f + seekMaxDeviation.getProgress() / 100f * 0.7f;
                rs.overflowMargin = seekOverflowMargin.getProgress() / 30f * 0.15f;
                rs.absBlackLum = seekAbsBlackLum.getProgress() + 10;
                rs.absWhiteLum = seekAbsWhiteLum.getProgress() + 200;
                rs.save(this);
                Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show();
            })
            .setNeutralButton("恢复默认", (d, w) -> {
                rs.resetToDefault();
                rs.save(this);
                Toast.makeText(this, "已恢复默认设置", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    /** 启动角点调整 Activity(前置流程): 原图上自动检测角点 → 标注 → 手动调整 → 识别 */
    private void startCornerAdjust(android.net.Uri uri) {
        Intent intent = new Intent(this, CornerAdjustActivity.class);
        intent.putExtra(CornerAdjustActivity.EXTRA_INPUT_URI, uri);
        cornerAdjustLauncher.launch(intent);
    }

    /** 用调整后的四角识别(后续识别流程不变, 走 recognizeWithCorners) */
    private void runRecognitionWithCorners(final android.net.Uri uri, final float[][] corners) {
        Log.i(TAG, "runRecognitionWithCorners: uri=" + uri);
        final int scanTok = ++scanToken;
        mokuProgressDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.scan_board)
                .setMessage(R.string.scan_recognizing)
                .setCancelable(true)
                .setNegativeButton("取消", (d, w) -> scanToken++)
                .show();
        new Thread(() -> {
            Exception err = null;
            com.gosgf.app.util.MokuRecognizer.RecognitionResult result = null;
            android.graphics.Bitmap bmp = null;
            try {
                bmp = loadBitmapFromUri(uri);
                Log.i(TAG, "loadBitmapFromUri → " + (bmp == null ? "null" :
                        (bmp.getWidth() + "x" + bmp.getHeight())));
                if (bmp == null) throw new java.io.IOException("无法读取图片");
                if (mokuRecognizer == null || !mokuRecognizer.isReady()) {
                    ensureMokuLoaded();
                }
                if (mokuRecognizer == null || !mokuRecognizer.isReady()) {
                    throw new IllegalStateException("模型加载失败");
                }
                com.gosgf.app.util.RecognitionSettings rs =
                        com.gosgf.app.util.RecognitionSettings.load(this);
                result = mokuRecognizer.recognizeWithCorners(bmp, rs.threshold, corners, rs);
            } catch (Exception e) {
                err = e;
                Log.e(TAG, "识别异常(四角): " + e.getClass().getSimpleName()
                        + ": " + e.getMessage(), e);
            } finally {
                if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            }
            final com.gosgf.app.util.MokuRecognizer.RecognitionResult r = result;
            final Exception finalErr = err;
            runOnUiThread(() -> {
                // 已取消 / 已被新一次识别取代 / Activity 已销毁：丢弃本次结果
                if (scanTok != scanToken) return;
                if (isFinishing() || isDestroyed()) return;
                // 角点界面生成的临时图用完即删，避免 cache 目录无限增长
                if (uri != null && "file".equals(uri.getScheme())
                        && uri.getPath() != null && uri.getPath().contains("corner_adjusted_")) {
                    new java.io.File(uri.getPath()).delete();
                }
                if (mokuProgressDialog != null) {
                    mokuProgressDialog.dismiss();
                    mokuProgressDialog = null;
                }
                if (finalErr != null) {
                    Toast.makeText(this, getString(R.string.scan_failed, finalErr.getMessage()),
                            Toast.LENGTH_LONG).show();
                } else {
                    applyRecognitionResult(r);
                }
            });
        }).start();
    }

    /** 加载 ONNX 模型 (从 assets/moku.onnx 复制到 cache 后初始化 MokuRecognizer)。 */
    private void ensureMokuLoaded() {
        if (mokuRecognizer != null && mokuRecognizer.isReady()) return;
        try {
            java.io.File cacheFile = new java.io.File(getCacheDir(), "moku.onnx");
            if (!cacheFile.exists() || cacheFile.length() == 0) {
                try (java.io.InputStream is = getAssets().open("moku.onnx");
                     java.io.FileOutputStream fos = new java.io.FileOutputStream(cacheFile)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
                }
                Log.i(TAG, "ONNX 模型已复制到 cache: " + cacheFile.length() + " bytes");
            }
            mokuRecognizer = new com.gosgf.app.util.MokuRecognizer();
            mokuRecognizer.init(cacheFile.getAbsolutePath());
            Log.i(TAG, "MokuRecognizer 初始化完成");
        } catch (Exception e) {
            Log.e(TAG, "ensureMokuLoaded 失败: " + e.getMessage(), e);
            mokuRecognizer = null;
        }
    }

    /**
     * 从 Uri 读取图片为 Bitmap,限制最大边长防止 OOM。
     * 关键:用两次流式解码(只读尺寸 → 真 decodeStream),避免把原图
     * 整个读进 byte[] 造成大图 OOM。
     */
    private android.graphics.Bitmap loadBitmapFromUri(android.net.Uri uri) {
        // 第一遍:只取尺寸,不解码像素
        android.graphics.BitmapFactory.Options opts =
                new android.graphics.BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (java.io.InputStream in1 = getContentResolver().openInputStream(uri)) {
            if (in1 == null) return null;
            android.graphics.BitmapFactory.decodeStream(in1, null, opts);
        } catch (Exception e) {
            android.util.Log.w("MainActivity", "decode bounds 失败: " + e.getMessage());
            return null;
        }
        int maxEdge = 2560; // 提高分辨率，保留棋子细节避免压缩失真
        int sample = 1;
        while (opts.outWidth / sample > maxEdge || opts.outHeight / sample > maxEdge) {
            sample *= 2;
        }
        // 第二遍:真解码,带 inSampleSize。用 ARGB_8888(8bit RGB,与 Kaya 的
        // RGBA 像素缓冲一致;RGB_565 只有 5/6bit 色深,棋子/棋盘线颜色会失真,
        // 导致识别结果与 Kaya 不一致)
        android.graphics.BitmapFactory.Options dec =
                new android.graphics.BitmapFactory.Options();
        dec.inSampleSize = sample;
        dec.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
        android.graphics.Bitmap bmp;
        try (java.io.InputStream in2 = getContentResolver().openInputStream(uri)) {
            if (in2 == null) return null;
            bmp = android.graphics.BitmapFactory.decodeStream(in2, null, dec);
        } catch (Exception e) {
            android.util.Log.w("MainActivity", "decode 失败: " + e.getMessage());
            return null;
        }
        if (bmp == null) return null;

        // EXIF 方向:照片 JPEG 常带 Orientation(竖拍=ROTATE_90/270)。
        // Kaya Web 端 createImageBitmap 会自动应用 EXIF, 而 decodeStream 不会——
        // 不旋转会导致竖拍照片方向错误、棋盘识别整体错位, 必须与 Kaya 对齐。
        int rotation = 0;
        try (java.io.InputStream exifIn = getContentResolver().openInputStream(uri)) {
            if (exifIn != null) {
                android.media.ExifInterface exif = new android.media.ExifInterface(exifIn);
                switch (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL)) {
                    case android.media.ExifInterface.ORIENTATION_ROTATE_90:
                        rotation = 90; break;
                    case android.media.ExifInterface.ORIENTATION_ROTATE_180:
                        rotation = 180; break;
                    case android.media.ExifInterface.ORIENTATION_ROTATE_270:
                        rotation = 270; break;
                    default: break;
                }
            }
        } catch (Exception e) {
            android.util.Log.w("MainActivity", "EXIF 读取失败(按无旋转处理): " + e.getMessage());
        }
        if (rotation != 0) {
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(rotation);
            android.graphics.Bitmap rotated = android.graphics.Bitmap.createBitmap(
                    bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (rotated != bmp) bmp.recycle();
            bmp = rotated;
            android.util.Log.i("MainActivity", "应用 EXIF 旋转 " + rotation + "°");
        }
        return bmp;
    }

    // 旧的 readAll/readAssetBytes 已被流式实现替代,删除避免误用。

    /**
     * 把识别的 19×19 棋盘矩阵应用到棋盘：复用摆子完成路径。
     * - newGame + clearHandicapStones 重置
     * - 遍历矩阵,黑棋 → addBlackHandicapStone,白棋 → addWhiteHandicapStone
     * - applyHandicapStones 应用,提死子,setHandicap(0),默认黑方先手
     * <p>
     * 仅支持 19 路棋盘。识别前已由用户手动裁剪（拍照/相册后先裁剪），
     * 故识别后直接应用并进入摆子模式核对,不再弹确认框。
     */
    private void applyRecognitionResult(
            com.gosgf.app.util.MokuRecognizer.RecognitionResult r) {
        if (r == null || r.board == null) {
            Toast.makeText(this, R.string.scan_no_stones, Toast.LENGTH_SHORT).show();
            return;
        }
        if (r.board.length != 19) {
            // 模型当前仅输出 19 路；若将来扩展到其他路数需在此处理
            Toast.makeText(this, R.string.scan_only_19, Toast.LENGTH_LONG).show();
            return;
        }
        int blackCount = 0;
        int whiteCount = 0;
        for (int[] row : r.board) {
            if (row == null) continue;
            for (int v : row) {
                if (v == com.gosgf.app.util.MokuRecognizer.BLACK) blackCount++;
                else if (v == com.gosgf.app.util.MokuRecognizer.WHITE) whiteCount++;
            }
        }
        if (blackCount + whiteCount == 0) {
            // 空盘（识别失败/拍错图/四角标错）绝不能覆盖当前棋谱：曾出现"识别完成 0 子"
            // 把用户正在记录的棋谱直接清空、且 onPause 已持久化、无法恢复的事故。
            String reason = (r.message != null && !r.message.isEmpty())
                    ? r.message : "未识别到任何棋子";
            Toast.makeText(this, reason + "；已保留当前棋谱", Toast.LENGTH_LONG).show();
            return;
        }
        // 写入前备份当前棋谱，覆盖动作由此变得可恢复
        final String backupPath = backupCurrentGame("before_scan");
        new AlertDialog.Builder(this)
                .setTitle("应用识别结果")
                .setMessage("识别到 黑" + blackCount + " 白" + whiteCount + " 子。\n\n"
                        + "应用后将覆盖当前棋谱并进入摆子模式核对。"
                        + (backupPath != null ? "\n原棋谱已备份到应用私有目录。" : ""))
                .setNegativeButton("取消", null)
                .setPositiveButton("覆盖并应用", (d, w) -> applyRecognitionToBoard(r))
                .show();
    }

    /** 把当前棋谱备份到私有目录，返回备份文件绝对路径（失败返回 null）。 */
    private String backupCurrentGame(String tag) {
        try {
            java.io.File dir = new java.io.File(getFilesDir(), "backup");
            if (!dir.exists() && !dir.mkdirs()) return null;
            java.io.File f = new java.io.File(dir, tag + ".sgf");
            String sgf = SGFConverter.convertBoardToSGFString(board);
            try (java.io.OutputStream os = new java.io.FileOutputStream(f);
                 java.io.OutputStreamWriter w =
                         new java.io.OutputStreamWriter(os, java.nio.charset.StandardCharsets.UTF_8)) {
                w.write(sgf);
            }
            return f.getAbsolutePath();
        } catch (Exception e) {
            Log_e("备份棋谱失败", e);
            return null;
        }
    }

    /** 实际把识别矩阵写入棋盘（后台线程执行）。 */
    private void applyRecognitionToBoard(
            final com.gosgf.app.util.MokuRecognizer.RecognitionResult r) {
        Toast.makeText(this, r.message, Toast.LENGTH_LONG).show();
        final float savedKomi = board.getKomi();
        final int savedSize = board.getBoardSize();
        new Thread(() -> {
            final int[] counts = new int[3]; // black, white, dead
            final String[] errHolder = new String[1];
            try {
                board.newGame(savedSize);
                board.setKomi(savedKomi);   // newGame 会重建估算器，komi 必须显式保留
                board.clearHandicapStones();
                for (int row = 0; row < r.board.length; row++) {
                    for (int col = 0; col < r.board[row].length; col++) {
                        int v = r.board[row][col];
                        if (v == com.gosgf.app.util.MokuRecognizer.BLACK) {
                            board.addBlackHandicapStone(col, row);
                        } else if (v == com.gosgf.app.util.MokuRecognizer.WHITE) {
                            board.addWhiteHandicapStone(col, row);
                        }
                    }
                }
                board.applyHandicapStones();
                counts[2] = board.cleanupDeadStonesAfterSetup();
                board.setHandicap(0);
                counts[0] = board.getBlackHandicapStones().size();
                counts[1] = board.getWhiteHandicapStones().size();
            } catch (RuntimeException e) {
                errHolder[0] = e.toString();
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (errHolder[0] != null) {
                    Toast.makeText(this, "应用识别结果失败：" + errHolder[0], Toast.LENGTH_LONG).show();
                    return;
                }
                int deadCount = counts[2];
                String deadInfo = deadCount > 0 ? "，已自动提" + deadCount + "死子" : "";
                String summaryMsg = "识别完成: 黑" + counts[0] + " 白" + counts[1]
                        + " 共" + (counts[0] + counts[1]) + "子" + deadInfo + ",进入摆子模式可调整";
                boardView.refresh();
                updateCommentDisplay();
                Toast.makeText(this, summaryMsg, Toast.LENGTH_LONG).show();
                onPlace();
            });
        }).start();
    }

    // ==================== 拍照识别 end ====================


    private void onLoadGame() {
        // 加载棋谱会重建棋局，自动退出人机对战
        exitVsMode(false);
        // 请求文件访问权限
        requestStoragePermission();
    }
    
    private void requestStoragePermission() {
        // 对于Android 13+，不需要存储权限，使用ACTION_OPEN_DOCUMENT即可
        // 直接打开文件选择器
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // 设置多种MIME类型，确保能够识别.sgf文件
        String[] mimeTypes = {"text/plain", "application/x-go-sgf", "application/sgf", "text/sgf"};
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        intent.setType("*/*"); // 设置为通配符，确保能够看到所有文件
        // 添加文件扩展名过滤器
        intent.putExtra(Intent.EXTRA_TITLE, "选择SGF文件");
        loadFileLauncher.launch(intent);
    }

    private void onSaveGame() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // 设置为SGF文件类型
        intent.setType("application/x-go-sgf");
        // 添加其他可能的MIME类型
        String[] mimeTypes = {"application/x-go-sgf", "application/sgf", "text/sgf", "text/plain"};
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        // 确保默认文件名为game.sgf
        intent.putExtra(Intent.EXTRA_TITLE, "game.sgf");
        saveFileLauncher.launch(intent);
    }
    
private void onShowNumbers() {
        boardView.toggleMoveNumbers();
    }

    private void onPrevious() {
        // 回放历史会脱离对战局面，自动退出人机对战
        exitVsMode(false);
        boardView.setTerritoryMode(false);
        boolean success = board.previousMove();
        if (success) {
            boardView.refresh();
            updateCommentDisplay();
        }
    }

    private void onNext() {
        // 回放历史会脱离对战局面，自动退出人机对战
        exitVsMode(false);
        boardView.setTerritoryMode(false);
        boolean success = board.nextMove();
        if (success) {
            boardView.refresh();
            updateCommentDisplay();
        }
    }

    /** 长按上一步：跳转到绝对步数 */
    private void onPreviousMultiStep() {
        showJumpToStepDialog();
    }

    /** 长按下一步：跳转到绝对步数 */
    private void onNextMultiStep() {
        showJumpToStepDialog();
    }

    /**
     * 绝对步数跳转对话框
     * 输入目标步数（0=初始局面），直接跳到该步
     */
    private void showJumpToStepDialog() {
        int totalSteps = board.getTotalMoves();
        if (totalSteps <= 0) {
            Toast.makeText(this, "棋局没有走子，无法跳转", Toast.LENGTH_SHORT).show();
            return;
        }

        int currentStep = board.getCurrentMoveIndex();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 30, 40, 10);

        TextView infoText = new TextView(this);
        infoText.setText("当前第 " + currentStep + " 步，共 " + totalSteps + " 步");
        infoText.setTextSize(15);
        infoText.setTextColor(0xFF333333);
        infoText.setPadding(0, 0, 0, 16);
        layout.addView(infoText);

        EditText input = new EditText(this);
        input.setHint("输入目标步数（0-" + totalSteps + "）");
        input.setTextSize(16);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setPadding(12, 10, 12, 10);
        input.setBackgroundResource(android.R.drawable.edit_text);
        layout.addView(input);

        new AlertDialog.Builder(this)
            .setTitle("跳转到指定步数")
            .setView(layout)
            .setPositiveButton("跳转", (dialog, which) -> {
                // 跳转历史会脱离对战局面，自动退出人机对战
                exitVsMode(false);
                String text = input.getText().toString().trim();
                if (text.isEmpty()) {
                    Toast.makeText(MainActivity.this, "请输入步数", Toast.LENGTH_SHORT).show();
                    return;
                }
                int targetStep;
                try {
                    targetStep = Integer.parseInt(text);
                } catch (NumberFormatException e) {
                    Toast.makeText(MainActivity.this, "请输入有效数字", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (targetStep < 0 || targetStep > totalSteps) {
                    Toast.makeText(MainActivity.this, "步数超出范围（0-" + totalSteps + "）", Toast.LENGTH_SHORT).show();
                    return;
                }
                boardView.setTerritoryMode(false);
                final int target = targetStep;
                Toast.makeText(MainActivity.this, "跳转中...", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    boolean ok = board.goToStep(target);
                    new Handler(Looper.getMainLooper()).post(() -> {
                        boardView.refresh();
                        updateCommentDisplay();
                        if (ok) {
                            Toast.makeText(MainActivity.this, "已跳转到第 " + target + " 步", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "跳转失败", Toast.LENGTH_SHORT).show();
                        }
                    });
                }).start();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void onPass() {
        // 人机对战：AI 回合 / AI 思考期间禁止用户虚手
        if (vsMode) {
            if (aiThinking) {
                Toast.makeText(this, R.string.vs_wait_thinking, Toast.LENGTH_SHORT).show();
                return;
            }
            if (board.getCurrentPlayer() != humanColor) {
                Toast.makeText(this, R.string.vs_not_your_turn, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        boardView.setTerritoryMode(false);
        board.placeStone(-1, -1);
        boardView.refresh();
        updateCommentDisplay();
        if (vsMode) {
            // 用户虚手 + 上一手 AI 虚手 → 对局结束
            checkGameOver();
            if (vsMode && board.getCurrentPlayer() == aiColor) {
                requestAiMove();
            }
        }
    }

    // ==================== 人机对战 ====================

    /** 主菜单下方两个开关：点「AI执黑/AI执白」开启对战；再点同色结束，点异色切换。 */
    private void toggleVsByColor(boolean aiIsBlack) {
        int wantedAi = aiIsBlack ? GoBoard.BLACK : GoBoard.WHITE;
        if (vsMode && aiColor == wantedAi) {
            exitVsMode(true);
            return;
        }
        applyVsSettings(true, aiIsBlack ? GoBoard.WHITE : GoBoard.BLACK);
    }

    /** 应用人机对战配置：随时开/关、随时任选一方。 */
    private void applyVsSettings(boolean enabled, int human) {
        if (!enabled) {
            if (vsMode) exitVsMode(true);
            return;
        }
        if (!vsMode) {
            startVsMode(human);
        } else {
            switchVsColor(human);
        }
    }

    /** 对战进行中随时切换执子方：不重置棋局，作废旧 AI 任务后按新身份继续。 */
    private void switchVsColor(int human) {
        if (!vsMode || human == humanColor) return;
        vsToken++;              // 作废进行中的 AI 任务，避免其按旧身份落子
        aiThinking = false;
        humanColor = human;
        aiColor = (human == GoBoard.BLACK) ? GoBoard.WHITE : GoBoard.BLACK;
        updateCommentDisplay();
        updateVsStatus();
        if (board.getCurrentPlayer() == aiColor) {
            requestAiMove();
        } else if (liveAnalysis && !isFinishing() && !engineBusy) {
            runAnalysis();
        }
    }

    /** 开启人机对战：固定接续当前局面（随时可开），不重置棋谱。 */
    private void startVsMode(int human) {
        // 先清除上一局的旧标记与过期结果
        cancelLiveAnalysis();
        vsToken++;              // 使任何旧 AI 任务结果作废
        aiThinking = false;
        vsMode = true;
        liveAnalysis = autoAnalyze; // 仅当开启「自动分析」，对战每回合才自动分析
        humanColor = human;
        aiColor = (human == GoBoard.BLACK) ? GoBoard.WHITE : GoBoard.BLACK;

        // 固定接续当前局面，实现「随时开启」；如需空盘请先点「新局」再开启对战。
        // 不走 onNewGame：该方法会退出对战模式。
        board.setKomi((float) Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5")));
        boardView.setTerritoryMode(false);
        boardView.refresh();

        String me = getString(humanColor == GoBoard.BLACK ? R.string.vs_color_black : R.string.vs_color_white);
        String ai = getString(aiColor == GoBoard.BLACK ? R.string.vs_color_black : R.string.vs_color_white);
        updateCommentDisplay();
        Toast.makeText(this, getString(R.string.vs_started, me, ai), Toast.LENGTH_SHORT).show();
        updateVsStatus();

        // 当前轮到 AI 则立即应手（落子后自动分析）；否则立即分析当前局面
        if (board.getCurrentPlayer() == aiColor) {
            requestAiMove();
        } else if (liveAnalysis && !isFinishing()) {
            runAnalysis();
        }
    }

    /** 结束对战；保留当前棋谱供复盘。showToast=false 用于棋局被其他操作重建时静默退出。 */
    private void exitVsMode(boolean showToast) {
        if (!vsMode) return;
        vsMode = false;
        aiThinking = false;
        vsToken++;          // 作废进行中的 AI 任务
        // 回到普通打谱模式：分析状态回归「自动分析」开关，避免残留对战期的分析标记
        liveAnalysis = autoAnalyze;
        updateVsStatus();
        if (showToast) {
            Toast.makeText(this, R.string.vs_stopped, Toast.LENGTH_SHORT).show();
        }
    }

    /** 刷新人机对战状态行，并同步菜单下方两个开关的高亮 */
    private void updateVsStatus() {
        if (tvVsStatus == null) return;
        boolean blackOn = vsMode && aiColor == GoBoard.BLACK;
        boolean whiteOn = vsMode && aiColor == GoBoard.WHITE;
        // 激活按钮：深绿底 + 白字 + 白色棋子图标；未激活：白底描边 + 深色字/图标
        if (btnVsAiBlack != null) {
            btnVsAiBlack.setBackgroundResource(blackOn ? R.drawable.bg_vs_button_active : R.drawable.bg_vs_button);
            btnVsAiBlack.setTextColor(blackOn ? android.graphics.Color.WHITE
                    : getResources().getColor(R.color.text_primary));
            btnVsAiBlack.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    blackOn ? R.drawable.ic_stone_black_on : R.drawable.ic_stone_black, 0, 0, 0);
        }
        if (btnVsAiWhite != null) {
            btnVsAiWhite.setBackgroundResource(whiteOn ? R.drawable.bg_vs_button_active : R.drawable.bg_vs_button);
            btnVsAiWhite.setTextColor(whiteOn ? android.graphics.Color.WHITE
                    : getResources().getColor(R.color.text_primary));
            btnVsAiWhite.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    whiteOn ? R.drawable.ic_stone_white_on : R.drawable.ic_stone_white, 0, 0, 0);
        }
        if (!vsMode) {
            tvVsStatus.setText(R.string.vs_status_off);
            return;
        }
        if (aiThinking) {
            tvVsStatus.setText(R.string.vs_thinking);
        } else {
            String me = getString(humanColor == GoBoard.BLACK ? R.string.vs_color_black : R.string.vs_color_white);
            String ai = getString(aiColor == GoBoard.BLACK ? R.string.vs_color_black : R.string.vs_color_white);
            tvVsStatus.setText(getString(R.string.vs_status_turn, me, ai, getString(R.string.vs_your_turn)));
        }
    }

    /** 请求 AI 应手：后台用 KataGo 选最佳着法并落子。 */
    private void requestAiMove() {
        if (!vsMode || aiThinking || isFinishing()) return;
        if (board.getCurrentPlayer() != aiColor) return;

        final int myToken = ++vsToken;
        // 抢占引擎独占权：夺取后旧分析/旧 AI 任务的 release 均失效，
        // 避免过期任务把本任务的忙标志清掉（P0 竞态根因）。
        final int engineToken = forceAcquireEngine();
        aiThinking = true;
        updateVsStatus();

        aiMoveThread = new Thread(() -> {
            try {
                // 等待可能仍在运行的实时分析线程，避免并发 prepare / close native 引擎
                Thread t = analysisThread;
                if (t != null && t.isAlive() && t != Thread.currentThread()) {
                    try { t.join(3000); } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (myToken != vsToken || !vsMode) return;

                if (katagoEngine == null) katagoEngine = new KataGoEngine();
                String modelPath = katagoPrefs.getString(PREF_MODEL_PATH, "");
                // 原子 check-then-prepare：与分析线程并发时也不会重复 initialize()
                String err = katagoEngine.ensurePrepared(MainActivity.this, modelPath);
                if (err != null) {
                    final String finalErr = err;
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this,
                                getString(R.string.vs_engine_unavailable) + "\n" + finalErr,
                                Toast.LENGTH_LONG).show();
                        exitVsMode(false);
                    });
                    return;
                }
                enginePrepared = true;

                int[][] boardState = board.getBoardSnapshot();
                int boardSize = boardState.length;
                int who = board.getCurrentPlayer();
                int strengthIdx = katagoPrefs.getInt(PREF_MAX_VISITS, 1);
                int idx = Math.max(0, Math.min(strengthIdx, STRENGTH_VISITS.length - 1));
                int maxVisits = STRENGTH_VISITS[idx]; // 对战不降档，棋力由设置决定
                int threads = katagoPrefs.getInt(PREF_THREADS, 4);
                double komi = Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5"));
                boolean tsumeMode = katagoPrefs.getBoolean(PREF_TSUME_MODE, false);
                double maxTimeSeconds = readMaxTimeSeconds();
                board.setKomi((float) komi);

                AnalysisResult result = katagoEngine.analyze(boardState, boardSize, maxVisits, who,
                        komi, threads, false, tsumeMode, maxTimeSeconds);
                if (myToken != vsToken || !vsMode || result == null) return;

                // 候选着法按 order 升序排列：KataGo 的 moveInfos 通常已排好，
                // 显式排序可保证「跳过禁着点后改下次优点」的顺序稳定。
                final List<KataGoEngine.AnalysisMove> candidates =
                        new ArrayList<>(result.moves);
                java.util.Collections.sort(candidates,
                        (a, b) -> Integer.compare(a.order, b.order));

                runOnUiThread(() -> {
                    if (myToken != vsToken || !vsMode) return;
                    if (board.getCurrentPlayer() != aiColor) return;
                    boolean ok = false;
                    // KataGo 只收到 initialStones，不含「上一手提子形成的劫」等历史约束，
                    // 因此可能推荐打劫/同形禁着点。placeStone 失败无副作用（不改棋盘、
                    // 历史与行棋方），据此逐个跳过禁着点，改下引擎的次优点。
                    for (KataGoEngine.AnalysisMove m : candidates) {
                        if (m.x < 0 || m.y < 0 || m.x >= boardSize || m.y >= boardSize) continue; // 虚手候选
                        if (board.placeStone(m.x, m.y)) { ok = true; break; }
                    }
                    if (!ok) {
                        // 全部候选非法（或引擎只给 pass）→ 虚手，避免对战卡死
                        ok = board.placeStone(-1, -1);
                        Toast.makeText(MainActivity.this, R.string.vs_ai_pass, Toast.LENGTH_SHORT).show();
                    }
                    boardView.setTerritoryMode(false);
                    boardView.refresh();
                    updateCommentDisplay();
                    if (!ok) {
                        Toast.makeText(MainActivity.this,
                                getString(R.string.vs_ai_failed,
                                        board.getLastErrorMessage() == null || board.getLastErrorMessage().isEmpty()
                                                ? getString(R.string.vs_error_unknown) : board.getLastErrorMessage()),
                                Toast.LENGTH_SHORT).show();
                        exitVsMode(false);
                        return;
                    }
                    updateVsStatus();
                    checkGameOver();
                });
            } catch (Exception e) {
                Log_e("人机对战 AI 落子异常", e);
                runOnUiThread(() -> {
                    if (myToken == vsToken && vsMode) {
                        Toast.makeText(MainActivity.this,
                                getString(R.string.vs_ai_failed, safeError(e)),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            } finally {
                // 仅当前 owner 能释放引擎；作废任务的释放无效，不会清掉新任务的忙标志。
                releaseEngine(engineToken);
                // 只有自己仍是当前 AI 任务时才复位思考状态与线程引用，
                // 避免过期任务把新任务正在进行的 aiThinking 清成 false 导致用户重复落子。
                final boolean stillCurrent = (myToken == vsToken);
                if (stillCurrent) {
                    aiThinking = false;
                    if (Thread.currentThread() == aiMoveThread) aiMoveThread = null;
                }
                // 后台线程已释放引擎占用，再 post 到主线程触发分析；runAnalysis 内部会
                // 再次检查 engineBusy 与令牌，故此处不会与新任务并发。
                runOnUiThread(() -> {
                    updateVsStatus();
                    if (stillCurrent && vsMode && !isFinishing() && liveAnalysis) {
                        // AI 已应手，当前轮到用户：此时引擎空闲，分析新局面并绘制候选点/胜率
                        runAnalysis();
                    }
                });
            }
        }, "VsAiMove");
        aiMoveThread.start();
    }

    /** 连续两手虚手 → 对局结束，退出对战模式并保留棋谱 */
    private void checkGameOver() {
        if (!vsMode) return;
        List<GoBoard.Move> h = board.getMoveHistory();
        if (h == null || h.size() < 2) return;
        GoBoard.Move last = h.get(h.size() - 1);
        GoBoard.Move prev = h.get(h.size() - 2);
        if (last.x == -1 && prev.x == -1) {
            Toast.makeText(this, R.string.vs_game_over, Toast.LENGTH_LONG).show();
            exitVsMode(false);
        }
    }

    /** 将棋盘坐标(x,y)转换为显示坐标（如D4）；按实际路数生成字母表，跳过 I */
    private String convertToCoordinate(int x, int y) {
        int size = (board != null) ? board.getBoardSize() : 19;
        if (x < 0 || x >= size || y < 0 || y >= size) {
            return "?";
        }
        int col = (x >= 8) ? x + 1 : x;
        return String.valueOf((char) ('A' + col)) + (y + 1);
    }

    private void onComment() {
        // 获取当前注释
        String currentComment = board.getCurrentComment();

        // 创建编辑对话框
        EditText editText = new EditText(this);
        editText.setText(currentComment);
        editText.setHint("输入注释...");
        editText.setMinLines(6); // 增大注释框

        new AlertDialog.Builder(this)
            .setTitle("编辑注释")
            .setView(editText)
            .setPositiveButton("保存", (dialog, which) -> {
                String newComment = editText.getText().toString();
                board.setCurrentComment(newComment);
                Toast.makeText(this, "注释已保存", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    // 标记模式
    private boolean isMarkMode = false;
    private int currentMarkType = 0; // 0=圆圈, 1=叉号, 2=方块, 3=三角形
    private BoardView.OnMarkPlaceListener markPlaceListener;

    private void onMark() {
        if (isMarkMode) {
            // 退出标记模式
            isMarkMode = false;
            boardView.refresh();
            return;
        }

        // 弹出标记类型选择
        String[] markTypes = {"圆圈 ○", "叉号 ✕", "方块 □", "三角形 △"};
        new AlertDialog.Builder(this)
            .setTitle("选择标记类型")
            .setItems(markTypes, (dialog, which) -> {
                currentMarkType = which;
                isMarkMode = true;
                boardView.setMarkMode(true);

                // 关闭摆子模式
                isPlaceMode = false;
                boardView.setPlaceMode(false);

                // 设置标记放置监听器
                markPlaceListener = (x, y) -> {
                    boolean found = false;
                    // 检查所有类型的标记
                    if (currentMarkType == 0) {
                        for (GoBoard.Position pos : board.getMarks()) {
                            if (pos.x == x && pos.y == y) { board.removeMark(x, y); found = true; break; }
                        }
                        if (!found) board.addMark(x, y);
                    } else if (currentMarkType == 1) {
                        for (GoBoard.Position pos : board.getCrossMarks()) {
                            if (pos.x == x && pos.y == y) { board.removeCrossMark(x, y); found = true; break; }
                        }
                        if (!found) board.addCrossMark(x, y);
                    } else if (currentMarkType == 2) {
                        for (GoBoard.Position pos : board.getSquareMarks()) {
                            if (pos.x == x && pos.y == y) { board.removeSquareMark(x, y); found = true; break; }
                        }
                        if (!found) board.addSquareMark(x, y);
                    } else if (currentMarkType == 3) {
                        for (GoBoard.Position pos : board.getTriangleMarks()) {
                            if (pos.x == x && pos.y == y) { board.removeTriangleMark(x, y); found = true; break; }
                        }
                        if (!found) board.addTriangleMark(x, y);
                    }
                    boardView.refresh();
                };
                boardView.setOnMarkPlaceListener(markPlaceListener);
                boardView.refresh();
            })
            .show();
    }
    
private void onDeleteBranch() {
        try {
            // 获取当前位置的分支
            List<Move> branchMoves = board.getBranchMoves();

            if (branchMoves == null || branchMoves.isEmpty()) {
                Toast.makeText(this, "当前位置没有分支", Toast.LENGTH_SHORT).show();
                return;
            }

            // 构建分支列表（带棋盘坐标）
            String[] branchItems = new String[branchMoves.size()];
            for (int i = 0; i < branchMoves.size(); i++) {
                Move move = branchMoves.get(i);
                String coordinate = convertToCoordinate(move.x, move.y);
                String playerName = move.player == GoBoard.BLACK ? "黑" : "白";
                branchItems[i] = "分支" + (i + 1) + ": " + playerName + "手 " + coordinate;
            }

            new AlertDialog.Builder(this)
                .setTitle("删除分支 (选择要删除的分支)")
                .setItems(branchItems, (dialog, which) -> {
                    try {
                        Move selectedMove = branchMoves.get(which);
                        if (selectedMove == null) {
                            Toast.makeText(MainActivity.this, "选择无效", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        String coordinate = convertToCoordinate(selectedMove.x, selectedMove.y);

                        // 确认删除
                        new AlertDialog.Builder(MainActivity.this)
                            .setTitle("确认删除")
                            .setMessage("确定要删除这个分支吗？\n" +
                                (selectedMove.player == GoBoard.BLACK ? "黑" : "白") + "手 " + coordinate)
                            .setPositiveButton("删除", (d, w) -> {
                                try {
                                    boolean success = board.deleteBranch(selectedMove);
                                    if (success) {
                                        boardView.refresh();
                                        updateCommentDisplay();
                                        Toast.makeText(MainActivity.this, "分支已删除", Toast.LENGTH_SHORT).show();
                                    } else {
                                        Toast.makeText(MainActivity.this, "删除分支失败", Toast.LENGTH_SHORT).show();
                                    }
                                } catch (Exception e) {
                                    e.printStackTrace();
                                    Toast.makeText(MainActivity.this, "删除时出错: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton("取消", null)
                            .show();
                    } catch (Exception e) {
                        e.printStackTrace();
                        Toast.makeText(MainActivity.this, "选择分支时出错: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "获取分支列表时出错: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 估算当前局面胜负 —— 参照 Sabaki 的快速估算：纯启发式（影响图 + 死活判定），
     * 毫秒级出结果，不依赖 KataGo 引擎，因此总能「秒出」。
     * 结果以相对当前行棋方的目差展示（与自动分析的口径一致）。
     */
    /**
     * 估算：毫秒级纯启发式秒出弹窗，同时后台用极低 visits 的 KataGo scoring 校正
     * 「领先目数」并自动刷新弹窗。整体仍属「估算」（非精算），校正限时 1.5s。
     */
    private void onScore() {
        boardView.setTerritoryMode(true);

        // 同步设置中的贴目到棋盘（启发式估算使用同一贴目，避免口径不一致）
        double komi = Double.parseDouble(katagoPrefs.getString(PREF_KOMI, "7.5"));
        board.setKomi((float) komi);

        // 估算目数口径：子 + 确定死目(小目块) + 势力范围估算目（大空/争议区按势力归属）
        int bs = board.countBlackStones();
        int bDead = board.getDeadBlackTerritory();   // 确定死目
        int bInf = board.getInfluenceBlackPoints();  // 势力范围估算目
        int ws = board.countWhiteStones();
        int wDead = board.getDeadWhiteTerritory();
        int wInf = board.getInfluenceWhitePoints();
        int blackTotal = bs + bDead + bInf;          // 黑合计（含势力，不含贴目）
        int whiteTotal = ws + wDead + wInf;          // 白合计（含势力，不含贴目）

        // 面积法（已含势力范围）所得相对黑方目差（含贴目）
        float estDiffBlack = board.getEstimatedScoreDifference();
        final int estLeadBlack = (int) Math.round(estDiffBlack);
        final boolean blackToMove = board.getCurrentPlayer() == GoBoard.BLACK;

        // 立即用启发式填充弹窗（秒出，直白列出黑/白/贴目 + 结论）
        View view = getLayoutInflater().inflate(R.layout.dialog_score_estimate, null);

        ((TextView) view.findViewById(R.id.tv_black)).setText(
                String.format(Locale.US, "黑方　%d 目", blackTotal));
        ((TextView) view.findViewById(R.id.tv_white)).setText(
                String.format(Locale.US, "白方　%d 目", whiteTotal));
        ((TextView) view.findViewById(R.id.tv_komi)).setText(
                String.format(Locale.US, "黑方贴目　%.1f（黑 − 贴目 对比 白）", komi));

        final TextView tvLead = view.findViewById(R.id.tv_lead);
        if (estLeadBlack > 0) {
            tvLead.setText(String.format(Locale.US, "黑领先 %d 目", estLeadBlack));
        } else if (estLeadBlack < 0) {
            tvLead.setText(String.format(Locale.US, "白领先 %d 目", -estLeadBlack));
        } else {
            tvLead.setText("双方均势");
        }

        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("胜负估算")
            .setView(view)
            .setPositiveButton("确定", null)
            .show();
        lastEstimateDialog = dialog;
        lastEstimateLeadView = tvLead;

        // 后台用低 visits KataGo 校正（≤1.5s），回来自动刷新领先目数
        runEstimateRefresh(komi, blackToMove);
    }

    /**
     * 后台引擎估算校正：用比实时分析更高（受 2 秒预算封顶）的 visits 跑一次 KataGo scoring，
     * 回来刷新弹窗「领先目数」为引擎值（标注"引擎估算"）。仍为估算、不弹精算窗。
     * 引擎忙时短等（最多 ~1500ms）以争取计算机会；拿不到则保留启发式结果。
     */
    private void runEstimateRefresh(final double komi, final boolean blackToMove) {
        if (katagoEngine == null || !enginePrepared) return;
        final int token = ++estimateToken;
        final int[][] snapshot = board.getBoardSnapshot();
        final int boardSize = snapshot.length;
        final int nextPlayer = blackToMove ? GoBoard.BLACK : GoBoard.WHITE;
        final int threads = katagoPrefs.getInt(PREF_THREADS, 4);
        final int strengthIdx = katagoPrefs.getInt(PREF_MAX_VISITS, 1);
        // visits 比实时分析（≤100）更高，但封顶 200 以确保 2 秒内返回
        final int estVisits = Math.min(STRENGTH_VISITS[strengthIdx] * 3, 200);
        final boolean tsumeMode = katagoPrefs.getBoolean(PREF_TSUME_MODE, false);

        new Thread(() -> {
            // 引擎忙时短等，争取一次真正的计算机会（不阻塞 UI）。
            // 上限 1500ms：兼顾弹窗响应速度与拿到引擎结果的概率；同时若已被新估算取代
            // （token 失配）立即放弃，避免弹窗关闭后仍空等。
            long waited = 0;
            while (engineBusy && waited < 1500 && token == estimateToken) {
                try { Thread.sleep(50); waited += 50; } catch (InterruptedException ignored) { break; }
            }
            final double[] correction = {-1}; // -1 表示不可用
            try {
                if (engineBusy) return; // 仍忙，保留启发式结果
                // 估算校正固定 1.5s 时间预算（与注释一致），不受实时分析时间尺度影响
                KataGoEngine.AnalysisResult r = katagoEngine.analyze(
                        snapshot, boardSize, estVisits, nextPlayer, komi, threads, false, tsumeMode, 1.5);
                if (r != null) {
                    // rootScoreLead 为「当前行棋方」领先目数，折算为相对黑方
                    correction[0] = blackToMove ? r.rootScoreLead : -r.rootScoreLead;
                }
            } catch (Exception e) {
                // 校正失败：保留启发式结果，不影响估算弹窗
            }
            final double corrected = correction[0];
            if (token != estimateToken) return; // 已被新的估算取代
            scoreEstimateHandler.post(() -> {
                if (token != estimateToken) return;
                if (lastEstimateDialog == null || !lastEstimateDialog.isShowing()) return;
                if (lastEstimateLeadView == null) return;
                if (corrected > -0.5) { // 取到有效校正
                    int leadBlack = (int) Math.round(corrected);
                    String txt;
                    if (leadBlack > 0) {
                        txt = String.format(Locale.US, "黑领先 %d 目", leadBlack);
                    } else if (leadBlack < 0) {
                        txt = String.format(Locale.US, "白领先 %d 目", -leadBlack);
                    } else {
                        txt = "双方均势";
                    }
                    lastEstimateLeadView.setText(txt);
                }
            });
        }, "ScoreEstimateRefresh").start();

        // 1.8s 后强制失效本次校正（即使引擎未回，也已用启发式秒出，不影响体验）
        scoreEstimateHandler.postDelayed(() -> {
            if (token == estimateToken) estimateToken = -1;
        }, 1800);
    }

    private void loadFile(final Uri uri) {
        if (uri == null) return;
        Toast.makeText(this, "正在加载棋谱…", Toast.LENGTH_SHORT).show();
        // 读写与解析全部放后台线程：大棋谱在主线程 StringBuilder 拼接会 ANR
        new Thread(() -> {
            String error = null;
            String content = null;
            try {
                byte[] raw = readUriBytes(uri, 8 * 1024 * 1024);
                if (raw == null || raw.length == 0) throw new IOException("文件为空或无法打开");
                content = new String(raw, detectSgfCharset(raw));
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String sgfContent = content;
            final String loadError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (loadError != null || sgfContent == null) {
                    Toast.makeText(this, "加载失败：" + loadError, Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    SGFConverter.loadBoardFromSGFString(board, sgfContent);
                    boardView.refresh();
                    updateCommentDisplay();
                    Toast.makeText(this, "棋谱已加载", Toast.LENGTH_SHORT).show();
                } catch (SGFParser.SGFParseException e) {
                    Toast.makeText(this, "无法解析SGF文件：" + e.getMessage(), Toast.LENGTH_LONG).show();
                } catch (StackOverflowError e) {
                    Toast.makeText(this, "SGF 变着嵌套过深，已中止解析", Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, "解析SGF文件时出错：" + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }, "LoadSGF").start();
    }

    /** 读取 URI 全部字节，超过上限直接拒绝（避免大文件 OOM/ANR） */
    private byte[] readUriBytes(Uri uri, int maxBytes) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("无法打开文件");
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) {
                    throw new IOException("文件过大（上限 " + (maxBytes / 1024 / 1024) + "MB）");
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    /**
     * 判断 SGF 编码：优先 CA[...] 声明；无声明时先按 UTF-8 严格解码，
     * 失败再回退 GB18030（老棋谱常见 GBK/GB2312）。此前硬编码 UTF-8 会乱码。
     */
    private String detectSgfCharset(byte[] raw) {
        String ascii = new String(raw, 0, Math.min(raw.length, 2048),
                java.nio.charset.StandardCharsets.ISO_8859_1);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("CA\\[([A-Za-z0-9_\\-]+)\\]").matcher(ascii);
        if (m.find()) {
            String ca = m.group(1);
            if ("GB2312".equalsIgnoreCase(ca) || "GBK".equalsIgnoreCase(ca)) return "GB18030";
            try {
                return java.nio.charset.Charset.forName(ca).name();
            } catch (Exception ignored) { }
        }
        try {
            java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(raw));
            return "UTF-8";
        } catch (Exception e) {
            return "GB18030";
        }
    }

private void saveFile(Uri uri) {
        if (uri == null) {
            Toast.makeText(this, getString(R.string.save_failed), Toast.LENGTH_SHORT).show();
            return;
        }
        // SAF 返回的是 ParcelFileDescriptor.AutoCloseOutputStream 等实现，强转 FileOutputStream
        // 会抛 ClassCastException（且不属于 IOException，直接崩溃进程）。统一按 OutputStream 处理。
        String sgfString = SGFConverter.convertBoardToSGFString(board);
        boolean ok = false;
        String error = null;
        try (java.io.OutputStream outputStream = getContentResolver().openOutputStream(uri, "wt")) {
            if (outputStream == null) throw new IOException("无法打开输出流");
            java.io.OutputStreamWriter writer =
                    new java.io.OutputStreamWriter(outputStream, java.nio.charset.StandardCharsets.UTF_8);
            writer.write(sgfString);
            writer.flush();
            ok = true;
        } catch (IOException | RuntimeException e) {
            error = e.getMessage();
            Log_e("保存 SGF 失败", e instanceof Exception ? (Exception) e : null);
        }
        if (ok) {
            Toast.makeText(this, getString(R.string.save_success), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, getString(R.string.save_failed)
                    + (error != null ? "：" + error : ""), Toast.LENGTH_LONG).show();
        }
    }
    
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // 保存当前棋局状态
        if (board != null) {
            String boardState = board.serialize();
            outState.putString("board_state", boardState);
        }
    }
    
    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        // 恢复棋局状态
        if (savedInstanceState != null && board != null) {
            String savedBoardState = savedInstanceState.getString("board_state", null);
            if (savedBoardState != null) {
                board.deserialize(savedBoardState);
                boardView.refresh();
                updateCommentDisplay();
            }
        }
    }
    
    @Override
    protected void onPause() {
        super.onPause();
        // 保存棋局到SharedPreferences，以便应用被杀死后也能恢复
        saveGameStateToPreferences();
        // 保存“显示步数”开关状态
        getPreferences(Context.MODE_PRIVATE).edit()
            .putBoolean("show_move_numbers", boardView.isShowMoveNumbers())
            .apply();
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        // 刷新显示
        if (boardView != null) {
            boardView.refresh();
        }
    }
    
    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 保存棋局状态
        saveGameStateToPreferences();
        // 作废所有进行中的分析 / AI 任务：令牌失配后，其回调中的 token 校验会拦截 UI 回写，
        // 因此无需在 UI 线程 join 等待。此前 join(3s) + closeEngine() 在 maxTime 最长 30s
        // 的场景下会阻塞 UI 线程等待 native 锁，造成 ANR。
        vsToken++;
        analysisToken.incrementAndGet();
        aiThinking = false;
        aiMoveThread = null;
        stopLiveAnim();
        clearEngineOwner();
        // native 引擎是进程级单例（static native），且 KataGoEngine 已用 NATIVE_LOCK 保证
        // 与 analyze 严格串行、不会并发崩溃。此处不再 close：屏幕旋转重建 Activity 时
        // 关闭会误伤新实例正在使用的引擎；让引擎随进程存活，避免重复加载模型的开销。
        // 注意：这里绝不能 join 等待（native 分析最长 30s，join(3s) 会直接 ANR），只作废令牌。
        scanToken++;
        // 取消可能仍在排队的估算校正，避免 Activity 销毁后刷新已释放的弹窗
        scoreEstimateHandler.removeCallbacksAndMessages(null);
        estimateToken = -1;
        lastEstimateDialog = null;
        lastEstimateLeadView = null;
        // 拍照识别：释放进度弹窗
        if (mokuProgressDialog != null) {
            mokuProgressDialog.dismiss();
            mokuProgressDialog = null;
        }
    }
    
    /**
     * 保存棋局状态到SharedPreferences
     */
    private void saveGameStateToPreferences() {
        if (board != null) {
            String boardState = board.serialize();
            getPreferences(Context.MODE_PRIVATE).edit()
                .putString("last_game_state", boardState)
                .apply();
        }
    }
    
    /**
     * 清除保存的棋局状态
     */
    private void clearSavedGameState() {
        getPreferences(Context.MODE_PRIVATE).edit()
            .remove("last_game_state")
            .apply();
    }
}