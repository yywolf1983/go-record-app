package com.gosgf.app.util;

import com.gosgf.app.model.GoBoard;
import com.gosgf.app.model.GoBoard.Move;
import com.gosgf.app.model.GoBoard.Position;

import java.util.ArrayList;
import java.util.List;

public class SGFConverter {
    // 说明：app/src/main/cpp 下 CMakeLists 引用的 sgf_parser.c / sgf_converter.c / native_interface.c
    // 从未存在于仓库，libgosgf 也从未参与任何构建产物，原 loadLibrary + native 声明属死代码，已移除。
    private static final String PROP_GAME_TYPE = "GM";
    private static final String PROP_FILE_FORMAT = "FF";
    private static final String PROP_BOARD_SIZE = "SZ";
    private static final String PROP_BLACK_PLAYER = "PB";
    private static final String PROP_WHITE_PLAYER = "PW";
    private static final String PROP_RESULT = "RE";
    private static final String PROP_DATE = "DT";
    private static final String PROP_KOMI = "KM";
    private static final String PROP_HANDICAP = "HA";
    private static final String PROP_BLACK_STONES = "AB";
    private static final String PROP_WHITE_STONES = "AW";
    private static final String PROP_BLACK_MOVE = "B";
    private static final String PROP_WHITE_MOVE = "W";
    private static final String PROP_COMMENT = "C";
    private static final String PROP_PLAYER_TO_MOVE = "PL";
    private static final String PROP_CIRCLE = "CR";
    private static final String PROP_CROSS = "MA";
    private static final String PROP_SQUARE = "SQ";
    private static final String PROP_TRIANGLE = "TR";
    private static final String PROP_LABEL = "LB";
    private static final String PROP_ARROW = "AR";
    private static final String PROP_LINE = "LN";
    
    public static SGFParser.Node convertToSGF(GoBoard board) {
        SGFParser.Node root = new SGFParser.Node();

        // 添加游戏信息
        root.addProperty(PROP_GAME_TYPE, "1"); // 1 表示围棋
        root.addProperty(PROP_FILE_FORMAT, "4"); // FF[4] 标准
        // 棋盘尺寸按实际 size 写出：此前写死 SZ[19]，9/13 路棋谱另存后全部错位
        root.addProperty(PROP_BOARD_SIZE, String.valueOf(board.getBoardSize()));

        // 添加玩家信息
        if (board.getBlackPlayer() != null && !board.getBlackPlayer().isEmpty()) {
            root.addProperty(PROP_BLACK_PLAYER, board.getBlackPlayer());
        }
        if (board.getWhitePlayer() != null && !board.getWhitePlayer().isEmpty()) {
            root.addProperty(PROP_WHITE_PLAYER, board.getWhitePlayer());
        }
        if (board.getResult() != null && !board.getResult().isEmpty()) {
            root.addProperty(PROP_RESULT, board.getResult());
        }
        if (board.getDate() != null && !board.getDate().isEmpty()) {
            root.addProperty(PROP_DATE, board.getDate());
        }

        // 贴目（KM）：此前从不读写，导致载入后贴目回落成默认值
        root.addProperty(PROP_KOMI, formatKomi(board.getKomi()));

        // 添加让子信息
        int handicap = board.getHandicap();
        root.addProperty(PROP_HANDICAP, String.valueOf(handicap));

        // 添加先手方信息（如果不是默认的黑先）
        if (board.getFirstPlayer() == GoBoard.WHITE) {
            root.addProperty(PROP_PLAYER_TO_MOVE, "W");
        }

        // 添加座子信息（AB/AW属性）
        addHandicapStonesToNode(board, root);

        // 标记（CR/MA/SQ/TR）随光标节点保存：先写回当前节点属性，再逐节点输出
        board.persistMarksToCurrentNode();

        // 如果有游戏树，转换为SGF节点树
        GoBoard.SGFNode gameTreeRoot = board.getGameTreeRoot();
        if (gameTreeRoot != null) {
            // 将游戏树转换为SGF节点树
            convertGameTreeToSGF(gameTreeRoot, root);
        } else {
            // 没有游戏树，使用moveHistory构建简单的线性序列
            buildTreeFromMoveHistory(board, root);
        }

        return root;
    }

    /**
     * 将座子信息添加到SGF节点
     * 只有设置了让子数(handicap > 0)时才保存座子
     */
    private static void addHandicapStonesToNode(GoBoard board, SGFParser.Node node) {
        // 只有当有座子时才保存
        boolean hasBlackHandicap = board.getHandicap() > 0 || !board.getBlackHandicapStones().isEmpty();
        boolean hasWhiteHandicap = !board.getWhiteHandicapStones().isEmpty();
        if (!hasBlackHandicap && !hasWhiteHandicap) {
            return; // 没有座子
        }

        // 只保存黑棋座子列表中的棋子
        for (GoBoard.Position pos : board.getBlackHandicapStones()) {
            String vertex = boardToVertex(pos.x, pos.y);
            node.addProperty(PROP_BLACK_STONES, vertex);
        }

        // 只保存白棋座子列表中的棋子
        for (GoBoard.Position pos : board.getWhiteHandicapStones()) {
            String vertex = boardToVertex(pos.x, pos.y);
            node.addProperty(PROP_WHITE_STONES, vertex);
        }
    }

/**
     * 将GoBoard游戏树转换为SGF节点树
     */
    private static void convertGameTreeToSGF(GoBoard.SGFNode gameNode, SGFParser.Node sgfNode) {
        // 递归处理所有子节点
        for (GoBoard.SGFNode gameChild : gameNode.children) {
            SGFParser.Node sgfChild = new SGFParser.Node();

            // 添加走子属性
            if (gameChild.move != null) {
                String vertex = (gameChild.move.x < 0 || gameChild.move.y < 0)
                        ? "" : boardToVertex(gameChild.move.x, gameChild.move.y);
                if (gameChild.move.player == GoBoard.BLACK) {
                    sgfChild.addProperty(PROP_BLACK_MOVE, vertex);
                } else {
                    sgfChild.addProperty(PROP_WHITE_MOVE, vertex);
                }
            }

            // 添加注释
            if (gameChild.comment != null && !gameChild.comment.isEmpty()) {
                sgfChild.addProperty(PROP_COMMENT, gameChild.comment);
            }

            // 添加其他属性
            if (gameChild.properties != null) {
                for (java.util.Map.Entry<String, java.util.List<String>> entry : gameChild.properties.entrySet()) {
                    String key = entry.getKey();
                    // 跳过已经处理的走子属性
                    if (!key.equals(PROP_BLACK_MOVE) && !key.equals(PROP_WHITE_MOVE)) {
                        for (String value : entry.getValue()) {
                            sgfChild.addProperty(key, value);
                        }
                    }
                }
            }

            sgfNode.addChild(sgfChild);

            // 递归处理子节点
            convertGameTreeToSGF(gameChild, sgfChild);
        }
    }

    /**
     * 从moveHistory构建简单的线性SGF树
     */
    private static void buildTreeFromMoveHistory(GoBoard board, SGFParser.Node root) {
        java.util.List<GoBoard.Move> moveHistory = board.getMoveHistory();
        SGFParser.Node currentNode = root;

        for (GoBoard.Move move : moveHistory) {
            SGFParser.Node moveNode = new SGFParser.Node();
            String vertex = (move.x < 0 || move.y < 0) ? "" : boardToVertex(move.x, move.y);

            if (move.player == GoBoard.BLACK) {
                moveNode.addProperty(PROP_BLACK_MOVE, vertex);
            } else {
                moveNode.addProperty(PROP_WHITE_MOVE, vertex);
            }

            currentNode.addChild(moveNode);
            currentNode = moveNode;
        }
    }
    
    public static void loadFromSGF(GoBoard board, SGFParser.Node root) {
        // 先按 SZ 决定尺寸再重置（此前写死 19 路，9/13 路棋谱会整体落在左上角）
        int size = parseBoardSize(root, board.getBoardSize());
        board.newGame(size);

        // 处理根节点属性
        processNodeProperties(board, root);

        if (root.children.isEmpty()) {
            return;
        }
        // 构建游戏树（含所有变着分支）
        GoBoard.SGFNode gameTree = buildGameTree(root, null);
        // 没有 PL 属性时，用第一个走子的颜色确定先手方
        if (!root.properties.containsKey(PROP_PLAYER_TO_MOVE)) {
            detectFirstPlayerFromTree(board, gameTree);
        }
        board.setGameTreeRoot(gameTree);
        // 光标停在根节点（展示初始局面），但 moveHistory 记录主线全部走子
        board.syncMoveHistoryFromMainLine();
    }

    // 构建 GoBoard 游戏树结构
    private static GoBoard.SGFNode buildGameTree(SGFParser.Node sgfNode, GoBoard.SGFNode parent) {
        GoBoard.SGFNode node = new GoBoard.SGFNode(parent);

        // 复制属性
        if (sgfNode.properties != null) {
            node.properties.putAll(sgfNode.properties);
        }

        // 读取注释
        if (sgfNode.properties.containsKey(PROP_COMMENT)) {
            node.comment = sgfNode.properties.get(PROP_COMMENT).get(0);
        }

        // 走子信息
        Move move = getMoveFromNode(sgfNode);
        if (move != null) {
            node.move = move;
        }

        // 递归处理子节点（所有分支）
        if (sgfNode.children != null && !sgfNode.children.isEmpty()) {
            for (int i = 0; i < sgfNode.children.size(); i++) {
                SGFParser.Node sgfChild = sgfNode.children.get(i);
                GoBoard.SGFNode child = buildGameTree(sgfChild, node);
                child.index = i;
                node.children.add(child);
            }
        }

        return node;
    }
    
    /**
     * 从游戏树中检测先手方
     * 如果第一个走子是白棋，则设置先手方为白棋
     */
    private static void detectFirstPlayerFromTree(GoBoard board, GoBoard.SGFNode treeRoot) {
        if (treeRoot == null || treeRoot.children.isEmpty()) {
            return;
        }
        // 检查第一个子节点的走子颜色
        GoBoard.SGFNode firstChild = treeRoot.children.get(0);
        if (firstChild.move != null && firstChild.move.player == GoBoard.WHITE) {
            board.setFirstPlayer(GoBoard.WHITE);
        }
    }

    // 从节点获取走子
    private static GoBoard.Move getMoveFromNode(SGFParser.Node node) {
        if (node == null) {
            return null;
        }
        
        if (node.properties.containsKey(PROP_BLACK_MOVE)) {
            return parseMove(node.properties.get(PROP_BLACK_MOVE).get(0), GoBoard.BLACK);
        } else if (node.properties.containsKey(PROP_WHITE_MOVE)) {
            return parseMove(node.properties.get(PROP_WHITE_MOVE).get(0), GoBoard.WHITE);
        }
        
        return null;
    }
    
    // 以下方法已废弃，新版本使用统一的游戏树结构，不再需要单独处理分支
    
    // 处理节点属性
    private static void processNodeProperties(GoBoard board, SGFParser.Node node) {
        if (board == null || node == null) {
            return;
        }

        // 加载游戏信息
        if (node.properties.containsKey(PROP_BLACK_PLAYER)) {
            board.setBlackPlayer(node.properties.get(PROP_BLACK_PLAYER).get(0));
        }
        if (node.properties.containsKey(PROP_WHITE_PLAYER)) {
            board.setWhitePlayer(node.properties.get(PROP_WHITE_PLAYER).get(0));
        }
        if (node.properties.containsKey(PROP_RESULT)) {
            board.setResult(node.properties.get(PROP_RESULT).get(0));
        }
        if (node.properties.containsKey(PROP_DATE)) {
            board.setDate(node.properties.get(PROP_DATE).get(0));
        }

        // 贴目（KM）
        if (node.properties.containsKey(PROP_KOMI)) {
            try {
                board.setKomi(Float.parseFloat(node.properties.get(PROP_KOMI).get(0)));
            } catch (NumberFormatException ignored) {
            }
        }

        // 先清空旧座子，再按 HA/AB/AW 重建。
        // 旧实现先 setupHandicap 再 clearHandicapStones，导致 HA[4] 无 AB 的标准让子谱
        // 座子刚放上就被清掉，整盘错乱。
        board.clearHandicapStones();
        boolean hasExplicitStones = node.properties.containsKey(PROP_BLACK_STONES)
                || node.properties.containsKey(PROP_WHITE_STONES);
        if (node.properties.containsKey(PROP_HANDICAP)) {
            try {
                int handicap = Integer.parseInt(node.properties.get(PROP_HANDICAP).get(0));
                board.setHandicap(handicap);
                if (handicap > 0 && !hasExplicitStones) {
                    board.setupHandicap(handicap);
                    board.setFirstPlayer(GoBoard.WHITE); // 让子局默认白先
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // 加载先手方信息 (PL属性) - 优先级高于让子设置
        if (node.properties.containsKey(PROP_PLAYER_TO_MOVE)) {
            String pl = node.properties.get(PROP_PLAYER_TO_MOVE).get(0);
            if ("W".equalsIgnoreCase(pl)) {
                board.setFirstPlayer(GoBoard.WHITE);
            } else if ("B".equalsIgnoreCase(pl)) {
                board.setFirstPlayer(GoBoard.BLACK);
            }
        }

        // 加载初始棋子位置（AB/AW属性）
        if (node.properties.containsKey(PROP_BLACK_STONES)) {
            for (String vertexList : node.properties.get(PROP_BLACK_STONES)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(vertexList, board.getBoardSize());
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        board.addBlackHandicapStone(coord[0], coord[1]);
                    }
                }
            }
        }
        if (node.properties.containsKey(PROP_WHITE_STONES)) {
            for (String vertexList : node.properties.get(PROP_WHITE_STONES)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(vertexList, board.getBoardSize());
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        board.addWhiteHandicapStone(coord[0], coord[1]);
                    }
                }
            }
        }

        // 加载标记（CR属性 - 圆圈标记）
        if (node.properties.containsKey(PROP_CIRCLE)) {
            for (String vertexList : node.properties.get(PROP_CIRCLE)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(vertexList, board.getBoardSize());
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        board.addMark(coord[0], coord[1]);
                    }
                }
            }
        }

        // 加载叉号标记（MA属性）
        if (node.properties.containsKey(PROP_CROSS)) {
            for (String vertexList : node.properties.get(PROP_CROSS)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(vertexList, board.getBoardSize());
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        board.addCrossMark(coord[0], coord[1]);
                    }
                }
            }
        }

        // 加载方块标记（SQ属性）
        if (node.properties.containsKey(PROP_SQUARE)) {
            for (String vertexList : node.properties.get(PROP_SQUARE)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(vertexList, board.getBoardSize());
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        board.addSquareMark(coord[0], coord[1]);
                    }
                }
            }
        }

        // 加载三角形标记（TR属性）
        if (node.properties.containsKey(PROP_TRIANGLE)) {
            for (String vertexList : node.properties.get(PROP_TRIANGLE)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(vertexList, board.getBoardSize());
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        board.addTriangleMark(coord[0], coord[1]);
                    }
                }
            }
        }
    }
    

    
    /** KM 格式化：整数贴目不输出小数点 */
    private static String formatKomi(float komi) {
        if (komi == Math.round(komi)) return String.valueOf(Math.round(komi));
        return String.valueOf(komi);
    }

    /** 读取根节点 SZ：支持 SZ[13] 与 SZ[13:19]（矩形按第一维处理） */
    private static int parseBoardSize(SGFParser.Node root, int fallback) {
        if (root == null || root.properties == null) return fallback;
        List<String> values = root.properties.get(PROP_BOARD_SIZE);
        if (values == null || values.isEmpty() || values.get(0) == null) return fallback;
        String first = values.get(0).split(":")[0].trim();
        try {
            int size = Integer.parseInt(first);
            if (size >= 2 && size <= 52) return size;
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }

    /** 解析一手：空值即 Pass（SGF 用 B[] / W[] 表示虚手） */
    private static GoBoard.Move parseMove(String vertex, int player) {
        if (vertex == null || vertex.trim().isEmpty()) {
            return new GoBoard.Move(-1, -1, player);
        }
        int[] coord = SGFParser.parseVertex(vertex.trim(), 52);
        if (coord[0] == -1 || coord[1] == -1) return null;
        return new GoBoard.Move(coord[0], coord[1], player);
    }

    public static String convertBoardToSGFString(GoBoard board) {
        SGFParser.Node root = convertToSGF(board);
        return SGFParser.generate(root);
    }
    
    public static void loadBoardFromSGFString(GoBoard board, String sgfString) throws SGFParser.SGFParseException {
        SGFParser.Node root = SGFParser.parse(sgfString);
        loadFromSGF(board, root);
    }
    
    // 辅助方法：将棋盘坐标转换为SGF顶点表示
    public static String boardToVertex(int x, int y) {
        // 生成侧按最大范围输出，解析侧才需要按当前棋盘尺寸校验
        return SGFParser.generateVertex(x, y, 52);
    }
    
    // 辅助方法：将SGF顶点表示转换为棋盘坐标
    public static int[] vertexToBoard(String vertex) {
        return SGFParser.parseVertex(vertex);
    }
    
    // 辅助方法：处理标记
    public static void addMarkToNode(SGFParser.Node node, String markType, List<Position> positions) {
        if (positions.isEmpty()) {
            return;
        }
        
        StringBuilder sb = new StringBuilder();
        for (Position pos : positions) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(boardToVertex(pos.x, pos.y));
        }
        
        node.addProperty(markType, sb.toString());
    }
    
    // 辅助方法：处理标签
    public static void addLabelToNode(SGFParser.Node node, Position position, String label) {
        String vertex = boardToVertex(position.x, position.y);
        node.addProperty(PROP_LABEL, vertex + ":" + label);
    }
    
    // 辅助方法：从节点中提取标记
    public static List<Position> getMarksFromNode(SGFParser.Node node, String markType) {
        List<Position> positions = new ArrayList<>();
        
        if (node.properties.containsKey(markType)) {
            for (String value : node.properties.get(markType)) {
                List<int[]> coords = SGFParser.parseCompressedVertices(value);
                for (int[] coord : coords) {
                    if (coord[0] != -1 && coord[1] != -1) {
                        positions.add(new Position(coord[0], coord[1]));
                    }
                }
            }
        }
        
        return positions;
    }
}