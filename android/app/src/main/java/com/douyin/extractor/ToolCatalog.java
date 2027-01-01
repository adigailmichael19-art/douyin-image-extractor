package com.douyin.extractor;

/** Static catalog of the document tools shown in the bottom glass tool sheet. */
final class ToolCatalog {

    static final int TOOL_IMAGE_PDF = 0;
    static final int TOOL_MERGE = 1;
    static final int TOOL_SPLIT = 2;
    static final int TOOL_EDIT_PAGES = 3;
    static final int TOOL_WATERMARK = 4;
    static final int TOOL_PDF_IMAGES = 5;
    static final int TOOL_COMPRESS = 6;
    static final int TOOL_TEXT = 7;
    static final int TOOL_LIBRARY = 8;
    static final int TOOL_DOC = 9;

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
            new Spec(TOOL_LIBRARY, "库", R.string.tool_library, R.string.tool_library_sub),
            new Spec(TOOL_DOC, "排", R.string.tool_doc_convert, R.string.tool_doc_convert_sub),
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
