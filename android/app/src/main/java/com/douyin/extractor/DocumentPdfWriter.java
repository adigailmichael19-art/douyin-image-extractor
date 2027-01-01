package com.douyin.extractor;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 1.062 内置文档排版引擎：把富文本标记按 A4 纸张排版为多页 PDF（Android PdfDocument + 唯一 Noto Sans SC 字体）。
 * 支持标题层级、加粗/斜体/行内代码、列表、引用、代码块、表格、分割线、自动分页、页眉页脚页码。
 */
final class DocumentPdfWriter {
    static final float PAGE_WIDTH = 595f;   // A4 72dpi
    static final float PAGE_HEIGHT = 842f;
    private static final float MARGIN_LEFT = 48f;
    private static final float MARGIN_RIGHT = 48f;
    private static final float MARGIN_TOP = 58f;
    private static final float MARGIN_BOTTOM = 46f;
    private static final float CONTENT_WIDTH = PAGE_WIDTH - MARGIN_LEFT - MARGIN_RIGHT;
    private static final int COLOR_INK = 0xFF10201F;
    private static final int COLOR_MUTED = 0xFF6B7F7C;
    private static final int COLOR_ACCENT = 0xFF176C6B;
    private static final int COLOR_LINE = 0xFFD5E0DE;
    private static final int COLOR_CODE_BG = 0xFFF1F5F4;
    private static final int COLOR_QUOTE_BG = 0xFFF3F8F7;
    private static final int COLOR_TABLE_HEAD = 0xFFDDEBE8;

    static final class Result {
        int pages;
        int blocks;
        int chars;
    }

    private DocumentPdfWriter() {
    }

    static Result writePdf(File output, String title, String markup, Typeface typeface) throws IOException {
        Result result = new Result();
        List<RichTextMarkup.Block> blocks = RichTextMarkup.parse(markup);
        result.blocks = blocks.size();
        result.chars = markup == null ? 0 : markup.length();
        PdfDocument document = new PdfDocument();
        State state = new State(document, typeface == null ? Typeface.DEFAULT : typeface, title);
        try {
            state.newPage();
            for (RichTextMarkup.Block block : blocks) {
                drawBlock(state, block);
            }
            if (state.blocksDrawn == 0 && state.title != null && !state.title.isEmpty()) {
                TextPaint fallback = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                fallback.setColor(COLOR_INK);
                fallback.setTextSize(16f);
                fallback.setTypeface(Typeface.create(state.typeface, Typeface.BOLD));
                state.canvas.drawText(state.title, MARGIN_LEFT, state.y + 18f, fallback);
            }
            state.finishPage();
            result.pages = state.pageNumber;
            File parent = output.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(output)) {
                document.writeTo(out);
            }
        } finally {
            document.close();
        }
        return result;
    }

    private static final class State {
        final PdfDocument document;
        final Typeface typeface;
        final String title;
        final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        PdfDocument.Page page;
        Canvas canvas;
        int pageNumber;
        float y;
        int blocksDrawn;

        State(PdfDocument document, Typeface typeface, String title) {
            this.document = document;
            this.typeface = typeface;
            this.title = title == null ? "" : title.trim();
        }

        void newPage() {
            finishPage();
            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                    (int) PAGE_WIDTH, (int) PAGE_HEIGHT, pageNumber + 1).create();
            page = document.startPage(info);
            canvas = page.getCanvas();
            canvas.drawColor(Color.WHITE);
            pageNumber++;
            // 页眉：文档标题（左）+ Omni 文档（右）
            Paint header = new Paint(Paint.ANTI_ALIAS_FLAG);
            header.setColor(COLOR_MUTED);
            header.setTypeface(Typeface.create(typeface, Typeface.NORMAL));
            header.setTextSize(8.5f);
            String shortTitle = title.length() > 36 ? title.substring(0, 36) + "…" : title;
            if (!shortTitle.isEmpty()) canvas.drawText(shortTitle, MARGIN_LEFT, 34f, header);
            header.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("Omni 文档", PAGE_WIDTH - MARGIN_RIGHT, 34f, header);
            header.setTextAlign(Paint.Align.LEFT);
            linePaint.setColor(COLOR_LINE);
            linePaint.setStrokeWidth(0.6f);
            canvas.drawLine(MARGIN_LEFT, 40f, PAGE_WIDTH - MARGIN_RIGHT, 40f, linePaint);
            y = MARGIN_TOP;
        }

        void finishPage() {
            if (page == null) return;
            Paint footer = new Paint(Paint.ANTI_ALIAS_FLAG);
            footer.setColor(COLOR_MUTED);
            footer.setTextAlign(Paint.Align.CENTER);
            footer.setTextSize(8.5f);
            canvas.drawText("— " + pageNumber + " —", PAGE_WIDTH / 2f, PAGE_HEIGHT - 24f, footer);
            document.finishPage(page);
            page = null;
            canvas = null;
        }

        void ensureSpace(float height) {
            if (y + height > PAGE_HEIGHT - MARGIN_BOTTOM) newPage();
        }
    }

    private static void drawBlock(State state, RichTextMarkup.Block block) {
        state.blocksDrawn++;
        switch (block.type) {
            case HEADING:
                drawHeading(state, block);
                break;
            case PARAGRAPH:
                drawParagraphSpans(state, block.spans, 10.5f, false, 1.75f, 0, 0);
                state.y += 6f;
                break;
            case BULLET:
                drawListBlock(state, "•", block.spans);
                break;
            case NUMBERED:
                drawListBlock(state, block.raw + ".", block.spans);
                break;
            case QUOTE:
                drawQuote(state, block);
                break;
            case CODE:
                drawCode(state, block.raw);
                break;
            case TABLE:
                drawTable(state, block);
                break;
            case HR:
                state.ensureSpace(14f);
                state.y += 6f;
                state.linePaint.setColor(COLOR_LINE);
                state.linePaint.setStrokeWidth(0.8f);
                state.canvas.drawLine(MARGIN_LEFT, state.y, PAGE_WIDTH - MARGIN_RIGHT, state.y, state.linePaint);
                state.y += 10f;
                break;
            default:
                break;
        }
    }

    private static void drawHeading(State state, RichTextMarkup.Block block) {
        float size = block.level <= 1 ? 20f : block.level == 2 ? 16f : 13.5f;
        float spacing = block.level <= 1 ? 1.35f : 1.45f;
        state.y += block.level <= 1 ? 4f : 8f;
        CharSequence text = spansToCharSequence(block.spans,
                block.level <= 2 || true, false, 0.92f);
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        if (block.level >= 3 && !hasBold(block.spans)) {
            // 三级以下标题仍用加粗区分层级。
        }
        StaticLayout layout = makeLayout(state, sb, size, true, spacing, (int) CONTENT_WIDTH);
        drawLayoutFlow(state, layout, MARGIN_LEFT, CONTENT_WIDTH);
        if (block.level == 1) {
            state.linePaint.setColor(COLOR_ACCENT);
            state.linePaint.setStrokeWidth(1.2f);
            state.canvas.drawLine(MARGIN_LEFT, state.y + 2f, PAGE_WIDTH - MARGIN_RIGHT, state.y + 2f, state.linePaint);
            state.y += 5f;
        }
        state.y += 6f;
    }

    private static boolean hasBold(List<RichTextMarkup.Span> spans) {
        for (RichTextMarkup.Span span : spans) if (span.bold) return true;
        return false;
    }

    private static void drawParagraphSpans(State state, List<RichTextMarkup.Span> spans, float size,
                                           boolean forceBold, float spacing, float indentLeft,
                                           float extraTop) {
        SpannableStringBuilder sb = spansToCharSequence(spans, forceBold, false, 0.92f);
        StaticLayout layout = makeLayout(state, sb, size, forceBold, spacing,
                Math.max(40, (int) (CONTENT_WIDTH - indentLeft)));
        state.y += extraTop;
        drawLayoutFlow(state, layout, MARGIN_LEFT + indentLeft, CONTENT_WIDTH - indentLeft);
    }

    private static void drawListBlock(State state, String marker, List<RichTextMarkup.Span> spans) {
        SpannableStringBuilder sb = spansToCharSequence(spans, false, false, 0.92f);
        StaticLayout layout = makeLayout(state, sb, 10.5f, false, 1.7f,
                Math.max(40, (int) CONTENT_WIDTH - 20));
        state.ensureSpace(Math.min(layout.getHeight(), PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM));
        float markerWidth = 16f;
        Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        markerPaint.setColor(COLOR_ACCENT);
        markerPaint.setTypeface(Typeface.create(state.typeface, Typeface.BOLD));
        markerPaint.setTextSize(10.5f);
        // 多页列表项：只在第一页画 marker
        int startLine = 0;
        boolean firstSlice = true;
        while (startLine < layout.getLineCount()) {
            float available = PAGE_HEIGHT - MARGIN_BOTTOM - state.y;
            if (available < 16f) { state.newPage(); continue; }
            int endLine = layout.getLineForVertical(Math.min(layout.getHeight(),
                    (int) (layout.getLineTop(startLine) + available)));
            if (endLine <= startLine) endLine = startLine + 1;
            if (endLine > layout.getLineCount()) endLine = layout.getLineCount();
            float sliceHeight = layout.getLineBottom(endLine - 1) - layout.getLineTop(startLine);
            if (firstSlice) {
                state.canvas.drawText(marker, MARGIN_LEFT, state.y - layout.getLineTop(0)
                        + layout.getLineBaseline(0), markerPaint);
                firstSlice = false;
            }
            state.canvas.save();
            state.canvas.clipRect(MARGIN_LEFT, state.y, PAGE_WIDTH - MARGIN_RIGHT,
                    Math.min(PAGE_HEIGHT - MARGIN_BOTTOM, state.y + sliceHeight + 2f));
            state.canvas.translate(MARGIN_LEFT + markerWidth, state.y - layout.getLineTop(startLine));
            layout.draw(state.canvas);
            state.canvas.restore();
            state.y += sliceHeight + 3f;
            startLine = endLine;
            if (startLine < layout.getLineCount()) state.newPage();
        }
        state.y += 2f;
    }

    private static void drawQuote(State state, RichTextMarkup.Block block) {
        SpannableStringBuilder sb = spansToCharSequence(block.spans, false, false, 0.92f);
        StaticLayout layout = makeLayout(state, sb, 10.5f, false, 1.65f, (int) CONTENT_WIDTH - 26);
        float boxHeight = layout.getHeight() + 16f;
        state.ensureSpace(Math.min(boxHeight, PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM));
        state.fillPaint.setColor(COLOR_QUOTE_BG);
        state.canvas.drawRoundRect(new RectF(MARGIN_LEFT, state.y, PAGE_WIDTH - MARGIN_RIGHT,
                state.y + Math.min(boxHeight, PAGE_HEIGHT - MARGIN_BOTTOM - state.y)), 4f, 4f, state.fillPaint);
        state.fillPaint.setColor(COLOR_ACCENT);
        state.canvas.drawRect(MARGIN_LEFT, state.y, MARGIN_LEFT + 3f,
                state.y + Math.min(boxHeight, PAGE_HEIGHT - MARGIN_BOTTOM - state.y), state.fillPaint);
        float top = state.y + 8f;
        state.y = top;
        drawLayoutFlow(state, layout, MARGIN_LEFT + 14f, CONTENT_WIDTH - 26);
        state.y += 10f;
    }

    private static void drawCode(State state, String code) {
        if (code == null) code = "";
        float size = 8.8f;
        String[] lines = code.split("\n", -1);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(COLOR_CODE_BG);
        for (String line : lines) {
            SpannableStringBuilder sb = new SpannableStringBuilder(line.isEmpty() ? " " : line);
            StaticLayout layout = makeLayout(state, sb, size, false, 1.5f, (int) CONTENT_WIDTH - 20);
            float height = layout.getHeight() + 6f;
            state.ensureSpace(height);
            state.canvas.drawRect(MARGIN_LEFT, state.y, PAGE_WIDTH - MARGIN_RIGHT, state.y + height, bg);
            state.canvas.save();
            state.canvas.translate(MARGIN_LEFT + 10f, state.y + 3f);
            layout.draw(state.canvas);
            state.canvas.restore();
            state.y += height;
        }
        state.y += 8f;
    }

    private static void drawTable(State state, RichTextMarkup.Block block) {
        if (block.rows.isEmpty()) return;
        int cols = 0;
        for (List<RichTextMarkup.Span> row : block.rows) cols = Math.max(cols, row.size());
        if (cols == 0) return;
        float[] widths = new float[cols];
        float totalWeight = 0;
        for (int c = 0; c < cols; c++) {
            int maxLen = 4;
            for (List<RichTextMarkup.Span> row : block.rows) {
                if (c < row.size()) {
                    int len = row.get(c).text.length();
                    maxLen = Math.max(maxLen, Math.min(28, len));
                }
            }
            widths[c] = maxLen;
            totalWeight += maxLen;
        }
        for (int c = 0; c < cols; c++) widths[c] = CONTENT_WIDTH * widths[c] / totalWeight;
        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setColor(COLOR_LINE);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(0.6f);
        for (int r = 0; r < block.rows.size(); r++) {
            List<RichTextMarkup.Span> row = block.rows.get(r);
            boolean header = r == 0;
            StaticLayout[] layouts = new StaticLayout[cols];
            float rowHeight = 0;
            for (int c = 0; c < cols; c++) {
                RichTextMarkup.Span cell = c < row.size()
                        ? row.get(c) : new RichTextMarkup.Span("", false, false, false);
                SpannableStringBuilder sb = spansToCharSequence(Collections.singletonList(cell), header, false, 0.92f);
                layouts[c] = makeLayout(state, sb, 9f, header, 1.45f,
                        Math.max(20, (int) (widths[c] - 10f)));
                rowHeight = Math.max(rowHeight, layouts[c].getHeight() + 8f);
            }
            if (rowHeight > PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM) {
                rowHeight = PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM;
            }
            state.ensureSpace(rowHeight);
            float x = MARGIN_LEFT;
            for (int c = 0; c < cols; c++) {
                if (header) {
                    state.fillPaint.setColor(COLOR_TABLE_HEAD);
                    state.canvas.drawRect(x, state.y, x + widths[c], state.y + rowHeight, state.fillPaint);
                }
                state.canvas.drawRect(x, state.y, x + widths[c], state.y + rowHeight, border);
                state.canvas.save();
                state.canvas.clipRect(x + 4f, state.y + 3f, x + widths[c] - 4f, state.y + rowHeight - 3f);
                state.canvas.translate(x + 5f, state.y + 4f);
                layouts[c].draw(state.canvas);
                state.canvas.restore();
                x += widths[c];
            }
            state.y += rowHeight;
        }
        state.y += 10f;
    }

    private static SpannableStringBuilder spansToCharSequence(List<RichTextMarkup.Span> spans,
                                                             boolean forceBold, boolean forceItalic,
                                                             float codeScale) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (RichTextMarkup.Span span : spans) {
            int start = sb.length();
            sb.append(span.text);
            int end = sb.length();
            if (end <= start) continue;
            boolean bold = forceBold || span.bold;
            boolean italic = forceItalic || span.italic;
            if (bold && italic) sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            else if (bold) sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            else if (italic) sb.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (span.code) {
                sb.setSpan(new BackgroundColorSpan(COLOR_CODE_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(codeScale), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return sb;
    }

    private static StaticLayout makeLayout(State state, CharSequence text, float size, boolean bold,
                                           float spacing, int width) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(COLOR_INK);
        paint.setTextSize(size);
        paint.setTypeface(Typeface.create(state.typeface, bold ? Typeface.BOLD : Typeface.NORMAL));
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.max(20, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, spacing)
                .build();
    }

    /** 绘制 StaticLayout，超出当前页时自动分页续排。 */
    private static void drawLayoutFlow(State state, StaticLayout layout, float x, float width) {
        int lineCount = layout.getLineCount();
        if (lineCount == 0) {
            state.y += 6f;
            return;
        }
        int startLine = 0;
        while (startLine < lineCount) {
            float available = PAGE_HEIGHT - MARGIN_BOTTOM - state.y;
            if (available < 12f) { state.newPage(); continue; }
            int endLine = layout.getLineForVertical(Math.min(layout.getHeight(),
                    (int) (layout.getLineTop(startLine) + available)));
            if (endLine <= startLine) endLine = startLine + 1;
            if (endLine > lineCount) endLine = lineCount;
            float sliceHeight = layout.getLineBottom(endLine - 1) - layout.getLineTop(startLine);
            state.canvas.save();
            state.canvas.clipRect(x, state.y, x + width + 2f,
                    Math.min(PAGE_HEIGHT - MARGIN_BOTTOM, state.y + sliceHeight + 2f));
            state.canvas.translate(x, state.y - layout.getLineTop(startLine));
            layout.draw(state.canvas);
            state.canvas.restore();
            state.y += sliceHeight;
            startLine = endLine;
            if (startLine < lineCount) state.newPage();
        }
    }
}
