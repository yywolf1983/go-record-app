package com.gosgf.app.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SGFParser {
    static {
        try {
            System.loadLibrary("gosgf");
        } catch (UnsatisfiedLinkError e) {
            // 本地库加载失败，使用 Java 实现
        }
    }
    
    public static class SGFParseException extends Exception {
        public SGFParseException(String message) {
            super(message);
        }
    }
    
    public static class Node {
        public Map<String, List<String>> properties;
        public List<Node> children;
        
        public Node() {
            properties = new HashMap<>();
            children = new ArrayList<>();
        }
        
        public void addProperty(String key, String value) {
            if (!properties.containsKey(key)) {
                properties.put(key, new ArrayList<>());
            }
            properties.get(key).add(value);
        }
        
        public void addChild(Node child) {
            children.add(child);
        }
    }
    
    public static Node parse(String sgfContent) throws SGFParseException {
        if (sgfContent == null || sgfContent.isEmpty()) {
            throw new SGFParseException("Empty SGF content");
        }
        
        // 使用Java实现解析
        Node root = new Node();
        int index = 0;

        // 跳过 UTF-8 BOM (U+FEFF)
        if (sgfContent.length() > 0 && sgfContent.charAt(0) == '\uFEFF') {
            index = 1;
        }

        // 跳过前导空白
        while (index < sgfContent.length() && Character.isWhitespace(sgfContent.charAt(index))) {
            index++;
        }

        // 检查是否以'('开头
        if (index < sgfContent.length() && sgfContent.charAt(index) == '(') {
            index++;
            // 跳过空白
            while (index < sgfContent.length() && Character.isWhitespace(sgfContent.charAt(index))) {
                index++;
            }
            // 解析树结构
            // parseTree的第一个节点将作为root本身解析
            index = parseTree(sgfContent, index, root, true, 0);
        } else {
            throw new SGFParseException("Invalid SGF format: missing opening '('");
        }
        
        return root;
    }
    
    private static final int MAX_TREE_DEPTH = 500;

    private static int parseTree(String content, int index, Node parent, boolean isRoot, int depth)
            throws SGFParseException {
        // 递归深度上限：防止恶意/损坏的深层 SGF 触发 StackOverflowError（Error 不被 catch(Exception) 捕获）
        if (depth > MAX_TREE_DEPTH) {
            throw new SGFParseException("SGF 嵌套层数超过上限 " + MAX_TREE_DEPTH);
        }
        // 解析游戏树：GameTree = "(" Sequence { GameTree } ")"
        // Sequence = Node { Node }
        // 子游戏树从序列的最后一个节点开始

        Node currentNode = null;  // 当前序列的最后一个节点


        while (index < content.length()) {
            char c = content.charAt(index);

            if (c == ';') {
                // 开始新节点
                index++;

                Node node;

                if (isRoot && currentNode == null) {
                    // 最外层的第一个节点是root本身
                    node = parent;
                    currentNode = node;
                } else if (currentNode == null) {
                    // 序列的第一个节点（非root的情况）
                    node = new Node();
                    parent.children.add(node);
                    currentNode = node;
                } else {
                    // 后续节点，添加到currentNode
                    node = new Node();
                    currentNode.children.add(node);
                    currentNode = node;
                }

                // 解析节点属性
                index = parseNode(content, index, node);

            } else if (c == '(') {
                // 开始子游戏树（变体）
                index++;

                // 跳过空白
                while (index < content.length() && Character.isWhitespace(content.charAt(index))) {
                    index++;
                }

                // 子游戏树从序列的最后一个节点开始分支
                // 如果currentNode为null（序列为空），则从parent开始
                Node branchParent = (currentNode != null) ? currentNode : parent;


                // 递归解析子游戏树（不是root）
                index = parseTree(content, index, branchParent, false, depth + 1);

            } else if (c == ')') {
                // 结束当前游戏树
                index++;
                int childCount = (currentNode != null) ? currentNode.children.size() : 0;
                return index;

            } else if (Character.isWhitespace(c)) {
                // 跳过空白
                index++;

            } else {
                throw new SGFParseException("Invalid character at position " + index + ": " + c);
            }
        }

        return index;
    }
    
    private static int parseNode(String content, int index, Node node) throws SGFParseException {
        while (index < content.length()) {
            char c = content.charAt(index);
            
            if (c == '(' || c == ')' || c == ';') {
                // 节点结束
                return index;
            } else if (Character.isWhitespace(c)) {
                // 跳过空白字符
                index++;
            } else if (Character.isLetter(c)) {
                // 解析属性
                int endIndex = index;
                while (endIndex < content.length() && Character.isLetter(content.charAt(endIndex))) {
                    endIndex++;
                }
                String key = content.substring(index, endIndex);
                index = endIndex;
                
                // 解析属性值
                while (index < content.length() && content.charAt(index) == '[') {
                    int valueEnd = findClosingBracket(content, index + 1);
                    if (valueEnd == -1) {
                        throw new SGFParseException("Unclosed bracket at position " + index);
                    }
                    String value = content.substring(index + 1, valueEnd);
                    // 处理转义字符
                    value = value.replace("\\]", "]").replace("\\\\", "\\");
                    node.addProperty(key, value);
                    index = valueEnd + 1;
                }
            } else {
                throw new SGFParseException("Invalid character at position " + index + ": " + c);
            }
        }
        
        return index;
    }
    
    private static int findClosingBracket(String content, int startIndex) {
        int index = startIndex;
        while (index < content.length()) {
            char c = content.charAt(index);
            if (c == '\\') {
                // 跳过转义字符
                index += 2;
            } else if (c == ']') {
                return index;
            } else {
                index++;
            }
        }
        return -1;
    }
    
    public static String generate(Node root) {
        StringBuilder sb = new StringBuilder();
        sb.append("(");
        generateTree(root, sb);
        sb.append(")");
        return sb.toString();
    }

    private static void generateTree(Node node, StringBuilder sb) {
        // 生成当前节点
        if (!node.properties.isEmpty() || !node.children.isEmpty()) {
            sb.append(";").append(generateNode(node));
        }

        // 生成子节点
        for (int i = 0; i < node.children.size(); i++) {
            Node child = node.children.get(i);
            // 所有子节点（变体）都需要用括号包围
            // 这是SGF FF4规范的要求：变体是独立的子游戏树
            sb.append("(");
            generateTree(child, sb);
            sb.append(")");
        }
    }
    
    private static String generateNode(Node node) {
        StringBuilder sb = new StringBuilder();
        
        for (Map.Entry<String, List<String>> entry : node.properties.entrySet()) {
            String key = entry.getKey();
            List<String> values = entry.getValue();
            
            for (String value : values) {
                // 转义特殊字符
                value = value.replace("\\", "\\\\").replace("]", "\\]");
                sb.append(key).append("[").append(value).append("]");
            }
        }
        
        return sb.toString();
    }
    
    // 辅助方法：解析顶点坐标
    /** 默认按 19 路上限解析（历史行为，供既有 API 与单测保持兼容） */
    public static int[] parseVertex(String vertex) {
        return parseVertex(vertex, 19);
    }

    /**
     * 按棋盘尺寸解析顶点。SGF 用 a.. 表示列，超过 19 路需要放开原 19 上限。
     */
    public static int[] parseVertex(String vertex, int size) {
        if (vertex == null || vertex.length() < 2) {
            return new int[]{-1, -1};
        }
        int limit = Math.max(2, Math.min(size, 52));
        
        // 处理大小写字母（SGF规范要求大小写不敏感）
        char xChar = Character.toLowerCase(vertex.charAt(0));
        char yChar = Character.toLowerCase(vertex.charAt(1));
        
        int x = xChar - 'a';
        int y = yChar - 'a';

        // 验证坐标范围
        if (x < 0 || y < 0 || x >= limit || y >= limit) {
            return new int[]{-1, -1};
        }
        
        return new int[]{x, y};
    }
    
    // 辅助方法：生成顶点坐标
    /** 默认 19 路生成（历史行为） */
    public static String generateVertex(int x, int y) {
        return generateVertex(x, y, 19);
    }

    public static String generateVertex(int x, int y, int size) {
        int limit = Math.max(2, Math.min(size, 52));
        if (x < 0 || y < 0 || x >= limit || y >= limit) {
            return "";
        }
        
        char xChar = (char) ('a' + x);
        char yChar = (char) ('a' + y);
        
        return String.valueOf(xChar) + yChar;
    }
    
    // 辅助方法：解析压缩的顶点列表
    public static List<int[]> parseCompressedVertices(String input) {
        return parseCompressedVertices(input, 19);
    }

    public static List<int[]> parseCompressedVertices(String input, int size) {
        List<int[]> vertices = new ArrayList<>();
        if (input == null || input.isEmpty()) {
            return vertices;
        }
        
        // 处理空格分隔的顶点列表
        int i = 0;
        while (i < input.length()) {
            char c = input.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            
            // 检查是否是范围表示
            if (i + 4 <= input.length() && input.charAt(i + 2) == ':') {
                String start = input.substring(i, i + 2);
                String end = input.substring(i + 3, i + 5);
                int[] startCoord = parseVertex(start, size);
                int[] endCoord = parseVertex(end, size);
                
                if (startCoord[0] != -1 && endCoord[0] != -1) {
                    for (int x = Math.min(startCoord[0], endCoord[0]); x <= Math.max(startCoord[0], endCoord[0]); x++) {
                        for (int y = Math.min(startCoord[1], endCoord[1]); y <= Math.max(startCoord[1], endCoord[1]); y++) {
                            vertices.add(new int[]{x, y});
                        }
                    }
                }
                i += 5;
            } else if (i + 1 < input.length()) {
                // 单个顶点，如 "aa"
                String vertex = input.substring(i, i + 2);
                int[] coord = parseVertex(vertex, size);
                if (coord[0] != -1) {
                    vertices.add(coord);
                }
                i += 2;
            } else {
                i++;
            }
        }
        
        return vertices;
    }
}