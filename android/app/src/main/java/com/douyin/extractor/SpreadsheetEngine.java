package com.douyin.extractor;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.062 轻量电子表格公式引擎（纯 Java）：支持单元格引用、区域、算术、比较与
 * SUM / AVERAGE / MIN / MAX / COUNT / COUNTA / ROUND / ABS / INT / IF / CONCAT / LEN 等常用函数。
 * 用于 XLSX 导入时计算公式、导出时写入公式与缓存结果，不依赖任何第三方库。
 */
final class SpreadsheetEngine {
    interface CellResolver {
        /** 返回单元格的已求值文本；空单元格返回 "" 或 null。 */
        String value(String ref);
    }

    private static final class FormulaError extends RuntimeException {
        final String code;
        FormulaError(String code) { super(code); this.code = code; }
    }

    private static final class RangeValue {
        final List<String> values;
        RangeValue(List<String> values) { this.values = values; }
    }

    private static final class Parser {
        private final String source;
        private final CellResolver resolver;
        private int pos;
        private int depth;

        Parser(String source, CellResolver resolver) {
            this.source = source;
            this.resolver = resolver;
        }

        Object parse() {
            skipSpaces();
            Object value = parseComparison();
            skipSpaces();
            if (pos < source.length()) throw new FormulaError("#VALUE!");
            return value;
        }

        private void skipSpaces() {
            while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) pos++;
        }

        private boolean match(String token) {
            skipSpaces();
            if (source.startsWith(token, pos)) {
                pos += token.length();
                return true;
            }
            return false;
        }

        private Object parseComparison() {
            Object left = parseAdd();
            while (true) {
                skipSpaces();
                String op = null;
                for (String candidate : new String[]{"<>", ">=", "<=", "=", ">", "<"}) {
                    if (source.startsWith(candidate, pos)) { op = candidate; break; }
                }
                if (op == null) break;
                pos += op.length();
                Object right = parseAdd();
                left = compare(left, right, op) ? 1.0 : 0.0;
            }
            return left;
        }

        private boolean compare(Object left, Object right, String op) {
            double a = number(left);
            double b = number(right);
            switch (op) {
                case "=": return Math.abs(a - b) < 1e-9;
                case "<>": return Math.abs(a - b) >= 1e-9;
                case ">": return a > b;
                case "<": return a < b;
                case ">=": return a >= b - 1e-9;
                case "<=": return a <= b + 1e-9;
                default: return false;
            }
        }

        private Object parseAdd() {
            Object left = parseMul();
            while (true) {
                skipSpaces();
                if (match("+")) left = number(left) + number(parseMul());
                else if (match("-")) left = number(left) - number(parseMul());
                else break;
            }
            return left;
        }

        private Object parseMul() {
            Object left = parsePower();
            while (true) {
                skipSpaces();
                if (match("*")) left = number(left) * number(parsePower());
                else if (match("/")) {
                    double denominator = number(parsePower());
                    if (Math.abs(denominator) < 1e-12) throw new FormulaError("#DIV/0!");
                    left = number(left) / denominator;
                } else break;
            }
            return left;
        }

        private Object parsePower() {
            Object left = parseUnary();
            if (match("^")) left = Math.pow(number(left), number(parsePower()));
            return left;
        }

        private Object parseUnary() {
            skipSpaces();
            if (match("+")) return parseUnary();
            if (match("-")) return -number(parseUnary());
            return parsePrimary();
        }

        private Object parsePrimary() {
            skipSpaces();
            if (pos >= source.length()) throw new FormulaError("#VALUE!");
            char c = source.charAt(pos);
            if (c == '(') {
                if (++depth > 64) throw new FormulaError("#VALUE!");
                pos++;
                Object value = parseComparison();
                if (!match(")")) throw new FormulaError("#VALUE!");
                depth--;
                return value;
            }
            if (c == '"') {
                pos++;
                StringBuilder text = new StringBuilder();
                while (pos < source.length()) {
                    char ch = source.charAt(pos++);
                    if (ch == '"') {
                        if (pos < source.length() && source.charAt(pos) == '"') {
                            text.append('"');
                            pos++;
                        } else {
                            return text.toString();
                        }
                    } else {
                        text.append(ch);
                    }
                }
                throw new FormulaError("#VALUE!");
            }
            if (Character.isDigit(c) || c == '.') {
                int start = pos;
                while (pos < source.length() && (Character.isDigit(source.charAt(pos)) || source.charAt(pos) == '.')) pos++;
                // 支持科学计数法 1e-3
                if (pos < source.length() && (source.charAt(pos) == 'e' || source.charAt(pos) == 'E')) {
                    int save = pos++;
                    if (pos < source.length() && (source.charAt(pos) == '+' || source.charAt(pos) == '-')) pos++;
                    int digitsStart = pos;
                    while (pos < source.length() && Character.isDigit(source.charAt(pos))) pos++;
                    if (pos == digitsStart) pos = save;
                }
                try {
                    return Double.parseDouble(source.substring(start, pos));
                } catch (NumberFormatException e) {
                    throw new FormulaError("#VALUE!");
                }
            }
            if (Character.isLetter(c) || c == '_' || c == '$') {
                int start = pos;
                while (pos < source.length()) {
                    char ch = source.charAt(pos);
                    if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '$' || ch == '.') pos++;
                    else break;
                }
                String ident = source.substring(start, pos);
                skipSpaces();
                if (pos < source.length() && source.charAt(pos) == '(') {
                    pos++;
                    List<Object> args = new ArrayList<>();
                    skipSpaces();
                    if (!match(")")) {
                        while (true) {
                            args.add(parseArgument());
                            if (match(")")) break;
                            if (!match(",")) throw new FormulaError("#VALUE!");
                        }
                    }
                    return callFunction(ident.toUpperCase(Locale.ROOT), args);
                }
                // Sheet 前缀（如 Sheet1!A1）忽略工作表名，只按当前表解析。
                if (pos < source.length() && source.charAt(pos) == '!') {
                    pos++;
                    start = pos;
                    while (pos < source.length()) {
                        char ch = source.charAt(pos);
                        if (Character.isLetterOrDigit(ch) || ch == '$') pos++;
                        else break;
                    }
                    ident = source.substring(start, pos);
                }
                int[] cell = parseCellRef(ident);
                if (cell == null) {
                    if ("TRUE".equalsIgnoreCase(ident)) return 1.0;
                    if ("FALSE".equalsIgnoreCase(ident)) return 0.0;
                    throw new FormulaError("#NAME?");
                }
                String ref = columnName(cell[0]) + (cell[1] + 1);
                if (pos < source.length() && source.charAt(pos) == ':') {
                    pos++;
                    int start2 = pos;
                    while (pos < source.length()) {
                        char ch = source.charAt(pos);
                        if (Character.isLetterOrDigit(ch) || ch == '$') pos++;
                        else break;
                    }
                    int[] cell2 = parseCellRef(source.substring(start2, pos));
                    if (cell2 == null) throw new FormulaError("#REF!");
                    return new RangeValue(rangeValues(cell, cell2));
                }
                String value = resolver == null ? null : resolver.value(ref);
                return value == null ? "" : value;
            }
            throw new FormulaError("#VALUE!");
        }

        private Object parseArgument() {
            skipSpaces();
            // 区域 A1:B2 直接作为参数
            int save = pos;
            int start = pos;
            while (pos < source.length()) {
                char ch = source.charAt(pos);
                if (Character.isLetterOrDigit(ch) || ch == '$') pos++;
                else break;
            }
            if (pos > start && pos < source.length() && source.charAt(pos) == ':') {
                int[] a = parseCellRef(source.substring(start, pos));
                pos++;
                int start2 = pos;
                while (pos < source.length()) {
                    char ch = source.charAt(pos);
                    if (Character.isLetterOrDigit(ch) || ch == '$') pos++;
                    else break;
                }
                int[] b = parseCellRef(source.substring(start2, pos));
                if (a != null && b != null) return new RangeValue(rangeValues(a, b));
            }
            pos = save;
            return parseComparison();
        }

        private List<String> rangeValues(int[] a, int[] b) {
            int c1 = Math.min(a[0], b[0]);
            int c2 = Math.max(a[0], b[0]);
            int r1 = Math.min(a[1], b[1]);
            int r2 = Math.max(a[1], b[1]);
            if ((long) (c2 - c1 + 1) * (r2 - r1 + 1) > 20000L) throw new FormulaError("#REF!");
            List<String> values = new ArrayList<>();
            for (int r = r1; r <= r2; r++) {
                for (int c = c1; c <= c2; c++) {
                    String ref = columnName(c) + (r + 1);
                    String value = resolver == null ? null : resolver.value(ref);
                    values.add(value == null ? "" : value);
                }
            }
            return values;
        }

        private Object callFunction(String name, List<Object> args) {
            switch (name) {
                case "SUM": return aggregate(args, 0);
                case "AVERAGE":
                case "AVG": {
                    double[] nums = collectNumbers(args);
                    if (nums.length == 0) throw new FormulaError("#DIV/0!");
                    double sum = 0;
                    for (double n : nums) sum += n;
                    return sum / nums.length;
                }
                case "MIN": {
                    double[] nums = collectNumbers(args);
                    if (nums.length == 0) return 0.0;
                    double v = nums[0];
                    for (double n : nums) v = Math.min(v, n);
                    return v;
                }
                case "MAX": {
                    double[] nums = collectNumbers(args);
                    if (nums.length == 0) return 0.0;
                    double v = nums[0];
                    for (double n : nums) v = Math.max(v, n);
                    return v;
                }
                case "COUNT": return (double) collectNumbers(args).length;
                case "COUNTA": return (double) collectNonEmpty(args).size();
                case "ROUND": {
                    if (args.isEmpty()) throw new FormulaError("#VALUE!");
                    double value = number(args.get(0));
                    int digits = args.size() > 1 ? (int) number(args.get(1)) : 0;
                    double factor = Math.pow(10, digits);
                    return Math.round(value * factor) / factor;
                }
                case "ABS": return Math.abs(number(arg(args, 0)));
                case "INT": return Math.floor(number(arg(args, 0)));
                case "SQRT": return Math.sqrt(number(arg(args, 0)));
                case "POWER": return Math.pow(number(arg(args, 0)), number(arg(args, 1)));
                case "IF": {
                    if (args.size() < 2) throw new FormulaError("#VALUE!");
                    boolean condition = truthy(args.get(0));
                    return condition ? args.get(1) : (args.size() > 2 ? args.get(2) : 0.0);
                }
                case "AND": {
                    boolean result = true;
                    for (Object item : flatten(args)) {
                        if (item instanceof String && ((String) item).trim().isEmpty()) continue;
                        if (!truthy(item)) { result = false; break; }
                    }
                    return result ? 1.0 : 0.0;
                }
                case "OR": {
                    boolean result = false;
                    for (Object item : flatten(args)) {
                        if (item instanceof String && ((String) item).trim().isEmpty()) continue;
                        if (truthy(item)) { result = true; break; }
                    }
                    return result ? 1.0 : 0.0;
                }
                case "CONCAT":
                case "CONCATENATE": {
                    StringBuilder out = new StringBuilder();
                    for (Object item : flatten(args)) out.append(asText(item));
                    return out.toString();
                }
                case "LEN": return (double) asText(arg(args, 0)).length();
                default: throw new FormulaError("#NAME?");
            }
        }

        private Object arg(List<Object> args, int index) {
            if (index >= args.size()) throw new FormulaError("#VALUE!");
            return args.get(index);
        }

        private double aggregate(List<Object> args, double initial) {
            double sum = initial;
            for (double n : collectNumbers(args)) sum += n;
            return sum;
        }

        private List<Object> flatten(List<Object> args) {
            List<Object> out = new ArrayList<>();
            for (Object arg : args) {
                if (arg instanceof RangeValue) out.addAll(((RangeValue) arg).values);
                else out.add(arg);
            }
            return out;
        }

        private double[] collectNumbers(List<Object> args) {
            List<Double> nums = new ArrayList<>();
            for (Object item : flatten(args)) {
                if (item instanceof Number) {
                    nums.add(((Number) item).doubleValue());
                } else if (item instanceof String) {
                    String text = ((String) item).trim();
                    if (text.isEmpty()) continue;
                    try {
                        nums.add(Double.parseDouble(text.replace(",", "")));
                    } catch (NumberFormatException ignored) {
                        // 文本单元格在 SUM/AVERAGE 中忽略，符合表格软件习惯。
                    }
                }
            }
            double[] out = new double[nums.size()];
            for (int i = 0; i < out.length; i++) out[i] = nums.get(i);
            return out;
        }

        private List<String> collectNonEmpty(List<Object> args) {
            List<String> out = new ArrayList<>();
            for (Object item : flatten(args)) {
                String text = asText(item).trim();
                if (!text.isEmpty()) out.add(text);
            }
            return out;
        }

        private boolean truthy(Object value) {
            if (value instanceof String) {
                String text = ((String) value).trim();
                if ("TRUE".equalsIgnoreCase(text)) return true;
                if ("FALSE".equalsIgnoreCase(text) || text.isEmpty()) return false;
                try { return Double.parseDouble(text) != 0; } catch (NumberFormatException e) { return false; }
            }
            if (value instanceof Number) return ((Number) value).doubleValue() != 0;
            return false;
        }

        private String asText(Object value) {
            if (value instanceof RangeValue) {
                StringBuilder out = new StringBuilder();
                for (String item : ((RangeValue) value).values) out.append(item);
                return out.toString();
            }
            if (value instanceof Number) return formatNumber(((Number) value).doubleValue());
            return String.valueOf(value);
        }

        private double number(Object value) {
            if (value instanceof Number) return ((Number) value).doubleValue();
            if (value instanceof String) {
                String text = ((String) value).trim();
                if (text.isEmpty()) return 0.0;
                try {
                    return Double.parseDouble(text.replace(",", ""));
                } catch (NumberFormatException e) {
                    throw new FormulaError("#VALUE!");
                }
            }
            throw new FormulaError("#VALUE!");
        }
    }

    private SpreadsheetEngine() {
    }

    static boolean isFormula(String raw) {
        return raw != null && raw.trim().startsWith("=");
    }

    /** 求值并返回格式化文本；错误返回 #VALUE! / #DIV/0! / #REF! / #NAME?。 */
    static String evaluate(String formula, CellResolver resolver) {
        if (formula == null) return "";
        String expr = formula.trim();
        if (expr.startsWith("=")) expr = expr.substring(1);
        if (expr.isEmpty()) return "";
        try {
            Object value = new Parser(expr, resolver).parse();
            if (value instanceof Number) return formatNumber(((Number) value).doubleValue());
            if (value instanceof RangeValue) return ((RangeValue) value).values.isEmpty() ? "" : ((RangeValue) value).values.get(0);
            return String.valueOf(value);
        } catch (FormulaError e) {
            return e.code;
        } catch (RuntimeException e) {
            return "#VALUE!";
        }
    }

    static double evaluateNumber(String formula, CellResolver resolver) {
        String expr = formula == null ? "" : formula.trim();
        if (expr.startsWith("=")) expr = expr.substring(1);
        Object value = new Parser(expr, resolver).parse();
        if (value instanceof Number) return ((Number) value).doubleValue();
        if (value instanceof String) {
            try { return Double.parseDouble(((String) value).trim()); }
            catch (NumberFormatException e) { throw new FormulaError("#VALUE!"); }
        }
        throw new FormulaError("#VALUE!");
    }

    /** 解析 A1 / $A$1 / Sheet1!B12 为 {列 0-based, 行 0-based}；非法返回 null。 */
    static int[] parseCellRef(String ref) {
        if (ref == null) return null;
        String value = ref.trim();
        int bang = value.lastIndexOf('!');
        if (bang >= 0) value = value.substring(bang + 1);
        int i = 0;
        if (i < value.length() && value.charAt(i) == '$') i++;
        int colStart = i;
        while (i < value.length() && Character.isLetter(value.charAt(i))) i++;
        if (i == colStart || i - colStart > 3) return null;
        int col = 0;
        for (int k = colStart; k < i; k++) {
            col = col * 26 + (Character.toUpperCase(value.charAt(k)) - 'A' + 1);
        }
        if (i < value.length() && value.charAt(i) == '$') i++;
        int rowStart = i;
        while (i < value.length() && Character.isDigit(value.charAt(i))) i++;
        if (i == rowStart || i != value.length()) return null;
        int row;
        try {
            row = Integer.parseInt(value.substring(rowStart, i));
        } catch (NumberFormatException e) {
            return null;
        }
        if (row <= 0 || col <= 0) return null;
        return new int[]{col - 1, row - 1};
    }

    static String columnName(int index) {
        StringBuilder name = new StringBuilder();
        int value = Math.max(0, index);
        do {
            name.insert(0, (char) ('A' + value % 26));
            value = value / 26 - 1;
        } while (value >= 0);
        return name.toString();
    }

    static int columnIndex(String ref) {
        if (ref == null) return 0;
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = Character.toUpperCase(ref.charAt(i));
            if (c < 'A' || c > 'Z') break;
            col = col * 26 + (c - 'A' + 1);
        }
        return Math.max(0, col - 1);
    }

    static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "#NUM!";
        if (Math.abs(value) < 1e-10) value = 0;
        if (Math.abs(value - Math.rint(value)) < 1e-9 && Math.abs(value) < 1e15) {
            return Long.toString(Math.round(value));
        }
        DecimalFormat format = new DecimalFormat("0.######", DecimalFormatSymbols.getInstance(Locale.US));
        return format.format(value);
    }
}
