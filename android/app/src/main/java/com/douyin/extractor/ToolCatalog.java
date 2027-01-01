package com.douyin.extractor;

/** 1.12 工具箱目录：文档处理 + 实时预览文件 + 内置浏览器，统一收纳在底部「工具箱」页签。 */
final class ToolCatalog {

    static final int TOOL_IMAGE_PDF = 0;
    static final int TOOL_MERGE = 1;
    static final int TOOL_SPLIT = 2;
    static final int TOOL_EDIT_PAGES = 3;
    static final int TOOL_WATERMARK = 4;
    static final int TOOL_PDF_IMAGES = 5;
    static final int TOOL_COMPRESS = 6;
    static final int TOOL_TEXT = 7;
    static final int TOOL_PREVIEW = 8;
    /** 1.11 及以前「打开资源库」的 id 别名，资源库已独立为底部页签，8 号位改为实时预览文件。 */
    @Deprecated
    static final int TOOL_LIBRARY = TOOL_PREVIEW;
    static final int TOOL_DOC = 9;
    static final int TOOL_BROWSER = 10;

    static final class Spec {
        final int id;
        final String glyph;
        final int titleRes;
        final int subtitleRes;

        Spec(int id, String glyph, int titleRes, int subtitleRes) {
            this.id = id;
            this.glyph = glyph;
            this.titleRes = titleRes;
            this.subtitleRes = subtitleRes;
        }
    }

    static final Spec[] ALL = {
            new Spec(TOOL_IMAGE_PDF, "转", R.string.tool_image_pdf, R.string.tool_image_pdf_sub),
            new Spec(TOOL_MERGE, "合", R.string.tool_merge_pdf, R.string.tool_merge_pdf_sub),
            new Spec(TOOL_SPLIT, "拆", R.string.tool_split_pdf, R.string.tool_split_pdf_sub),
            new Spec(TOOL_EDIT_PAGES, "编", R.string.tool_edit_pages, R.string.tool_edit_pages_sub),
            new Spec(TOOL_WATERMARK, "印", R.string.tool_watermark, R.string.tool_watermark_sub),
            new Spec(TOOL_PDF_IMAGES, "图", R.string.tool_pdf_images, R.string.tool_pdf_images_sub),
            new Spec(TOOL_COMPRESS, "压", R.string.tool_compress_pdf, R.string.tool_compress_pdf_sub),
            new Spec(TOOL_TEXT, "文", R.string.tool_text_editor, R.string.tool_text_editor_sub),
            new Spec(TOOL_PREVIEW, "览", R.string.tool_preview_file, R.string.tool_preview_file_sub),
            new Spec(TOOL_DOC, "排", R.string.tool_doc_convert, R.string.tool_doc_convert_sub),
            new Spec(TOOL_BROWSER, "网", R.string.tool_browser, R.string.tool_browser_sub),
    };

    private ToolCatalog() {
    }

    static int indexOf(int id) {
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].id == id) {
                return i;
            }
        }
        return -1;
    }
}
