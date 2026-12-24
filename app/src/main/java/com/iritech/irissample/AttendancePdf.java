package com.iritech.irissample;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/** Bảng điểm danh khổ A4 dọc, có chỗ ký của giảng viên ở trang cuối. */
final class AttendancePdf {
    static final int WIDTH = 595, HEIGHT = 842;
    private static final int MARGIN = 36, ROW = 20, HEADER = 128, SIGNATURE = 120;

    final String title, subject, teacher, period, summary;
    final String[] columns;
    /** Độ rộng tương đối của từng cột. */
    final int[] weights;
    final List<String[]> rows;

    AttendancePdf(String title, String subject, String teacher, String period, String summary,
                  String[] columns, int[] weights, List<String[]> rows) {
        this.title = title;
        this.subject = subject;
        this.teacher = teacher;
        this.period = period;
        this.summary = summary;
        this.columns = columns;
        this.weights = weights;
        this.rows = rows;
    }

    /** Dòng cuối của bảng và phần ký luôn vừa trong một trang. */
    private int perPage() {
        return (HEIGHT - HEADER - SIGNATURE - MARGIN) / ROW - 1;
    }

    int pages() {
        return Math.max(1, (rows.size() + perPage() - 1) / perPage());
    }

    void write(OutputStream output) throws IOException {
        PdfDocument document = new PdfDocument();
        try {
            for (int page = 0; page < pages(); page++) {
                PdfDocument.Page sheet = document.startPage(
                        new PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, page + 1).create());
                draw(sheet.getCanvas(), page);
                document.finishPage(sheet);
            }
            document.writeTo(output);
        } finally {
            document.close();
        }
    }

    void draw(Canvas canvas, int page) {
        canvas.drawColor(Color.WHITE);
        TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.BLACK);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(16);
        text.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(title, WIDTH / 2f, MARGIN + 14, text);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(11);
        int full = WIDTH - 2 * MARGIN;
        line(canvas, text, "Môn học: " + subject, MARGIN, MARGIN + 36, full);
        line(canvas, text, "Giảng viên: " + teacher, MARGIN, MARGIN + 52, full);
        line(canvas, text, "Thời gian: " + period, MARGIN, MARGIN + 68, full);
        line(canvas, text, summary, MARGIN, MARGIN + 84, full);

        int total = 0;
        for (int weight : weights) total += weight;
        float[] edges = new float[weights.length + 1];
        edges[0] = MARGIN;
        for (int i = 0; i < weights.length; i++) edges[i + 1] = edges[i] + full * weights[i] / (float) total;
        Paint grid = new Paint();
        grid.setColor(Color.GRAY);
        grid.setStrokeWidth(0.6f);
        grid.setStyle(Paint.Style.STROKE);
        text.setTextSize(10);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        float y = HEADER;
        row(canvas, text, grid, edges, columns, y);
        text.setTypeface(Typeface.DEFAULT);
        int from = page * perPage(), to = Math.min(rows.size(), from + perPage());
        for (int i = from; i < to; i++) row(canvas, text, grid, edges, rows.get(i), y += ROW);

        text.setTextAlign(Paint.Align.CENTER);
        if (page == pages() - 1) {
            float centre = WIDTH - MARGIN - 100, top = y + ROW + 26;
            canvas.drawText("Ngày ..... tháng ..... năm .........", centre, top, text);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText("Giảng viên", centre, top + 16, text);
            text.setTypeface(Typeface.DEFAULT);
            canvas.drawText("(Ký và ghi rõ họ tên)", centre, top + 30, text);
        }
        canvas.drawText("Trang " + (page + 1) + "/" + pages(), WIDTH / 2f, HEIGHT - 20, text);
    }

    private static void row(Canvas canvas, TextPaint text, Paint grid, float[] edges, String[] cells, float top) {
        for (int i = 0; i < cells.length; i++) {
            canvas.drawRect(edges[i], top, edges[i + 1], top + ROW, grid);
            line(canvas, text, cells[i], edges[i] + 4, top + 14, edges[i + 1] - edges[i] - 8);
        }
    }

    private static void line(Canvas canvas, TextPaint text, String value, float x, float y, float width) {
        CharSequence fitted = TextUtils.ellipsize(value == null ? "" : value, text, width, TextUtils.TruncateAt.END);
        canvas.drawText(fitted.toString(), x, y, text);
    }
}
