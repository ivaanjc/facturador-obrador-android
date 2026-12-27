package com.ivaanjc.facturadorobrador;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** PDF equivalente al ticket de 80 x 220 mm generado con FPDF en escritorio. */
final class PdfGenerator {
    private static final int PAGE_WIDTH = 227;   // 80 mm en puntos
    private static final int PAGE_HEIGHT = 624;  // 220 mm en puntos
    private static final float MARGIN = 11f;
    private static final float CONTENT_WIDTH = PAGE_WIDTH - MARGIN * 2;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PdfDocument document;
    private PdfDocument.Page page;
    private Canvas canvas;
    private int pageNumber;
    private float y;

    void generate(File output, boolean esFactura, String numDoc, String emisor, Cliente cliente,
                  List<Item> items) throws Exception {
        double base = 0;
        double totalIva = 0;
        Map<Integer, Double> ivaDesglose = new TreeMap<>();
        for (Item item : items) {
            base += item.subtotal();
            totalIva += item.subtotal() * item.iva / 100.0;
            ivaDesglose.merge(item.iva, item.subtotal(), Double::sum);
        }
        double total = base + totalIva;

        document = new PdfDocument();
        pageNumber = 0;
        startPage();

        drawLogo();
        y += 8;

        setFont(11, true, false, Color.BLACK);
        String titulo = esFactura ? "FACTURA SIMPLIFICADA: " + numDoc : "TICKET DE VENTA: " + numDoc;
        drawCenteredWrapped(titulo, 13);
        y += 2;

        setFont(8, false, false, Color.DKGRAY);
        String fecha = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date());
        drawCentered("Fecha: " + fecha);
        y += 16;

        drawSection("DATOS DEL EMISOR");
        setFont(8.5f, false, false, Color.BLACK);
        drawWrapped(emisor, MARGIN, CONTENT_WIDTH, 11);
        y += 6;

        if (esFactura && cliente != null && cliente.nombre != null && !cliente.nombre.trim().isEmpty()) {
            drawSection("CLIENTE");
            setFont(8.5f, false, false, Color.BLACK);
            String info = cliente.nombre + "\nNIF/CIF: " + cliente.nif + "\nDir: " + cliente.domicilio;
            drawWrapped(info, MARGIN, CONTENT_WIDTH, 11);
            y += 6;
        }

        drawTableHeader();

        setFont(8, false, false, Color.BLACK);
        for (Item item : items) {
            List<String> descLines = wrap(item.desc, 74);
            float rowHeight = Math.max(13, descLines.size() * 10.5f + 3);
            if (y + rowHeight > PAGE_HEIGHT - 24) {
                finishPage();
                startPage();
                drawTableHeader();
                setFont(8, false, false, Color.BLACK);
            }
            float rowY = y;
            for (int i = 0; i < descLines.size(); i++) {
                canvas.drawText(descLines.get(i), MARGIN, rowY + 9 + i * 10.5f, paint);
            }
            drawRight(String.format(Locale.US, "%.1f", item.cant), MARGIN + 102, rowY + 9);
            drawRight(String.format(Locale.US, "%.2f", item.precio), MARGIN + 142, rowY + 9);
            drawCenteredAt(item.iva + "%", MARGIN + 154, rowY + 9);
            drawRight(String.format(Locale.US, "%.2f", item.total()), PAGE_WIDTH - MARGIN, rowY + 9);
            y += rowHeight;
        }

        y += 5;
        line();
        y += 8;

        // Bloque de totales junto, como en el original.
        float totalsHeight = 62 + ivaDesglose.size() * 10;
        if (y + totalsHeight > PAGE_HEIGHT - 18) {
            finishPage();
            startPage();
        }

        setFont(9, false, false, Color.BLACK);
        drawTotalRow("Base Imponible:", String.format(Locale.US, "%.2f EUR", base), false);
        drawTotalRow("Cuota IVA:", String.format(Locale.US, "%.2f EUR", totalIva), false);
        setFont(10.5f, true, false, Color.BLACK);
        drawTotalRow("TOTAL:", String.format(Locale.US, "%.2f EUR", total), true);

        if (!ivaDesglose.isEmpty()) {
            y += 3;
            setFont(7.5f, false, false, Color.DKGRAY);
            for (Map.Entry<Integer, Double> entry : ivaDesglose.entrySet()) {
                double cuota = entry.getValue() * entry.getKey() / 100.0;
                canvas.drawText(String.format(Locale.US, "IVA %d%%: Base %.2f EUR | Cuota %.2f EUR",
                        entry.getKey(), entry.getValue(), cuota), MARGIN, y, paint);
                y += 10;
            }
        }

        y += 10;
        setFont(8, false, true, Color.DKGRAY);
        drawCentered("Gracias por su visita");

        finishPage();
        File parent = output.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(output)) {
            document.writeTo(out);
        } finally {
            document.close();
        }
    }

    private void startPage() {
        pageNumber++;
        PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create();
        page = document.startPage(info);
        canvas = page.getCanvas();
        canvas.drawColor(Color.WHITE);
        y = MARGIN + 4;
    }

    private void finishPage() {
        document.finishPage(page);
    }

    private void drawLogo() {
        float cx = PAGE_WIDTH / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(43, 122, 120));
        canvas.drawCircle(cx, y + 22, 22, paint);
        paint.setColor(Color.rgb(232, 131, 58));
        canvas.drawCircle(cx + 17, y + 6, 6, paint);
        setFont(22, true, false, Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("B", cx, y + 30, paint);
        paint.setTextAlign(Paint.Align.LEFT);
        y += 50;
        setFont(8, true, false, Color.rgb(43, 122, 120));
        drawCentered("OBRADOR BELIS");
        y += 12;
    }

    private void drawSection(String title) {
        setFont(9, true, false, Color.BLACK);
        canvas.drawText(title, MARGIN, y, paint);
        y += 4;
        line();
        y += 11;
    }

    private void drawTableHeader() {
        line();
        y += 11;
        setFont(8, true, false, Color.BLACK);
        canvas.drawText("Articulo", MARGIN, y, paint);
        drawCenteredAt("Cant", MARGIN + 92, y);
        drawRight("Precio", MARGIN + 142, y);
        drawCenteredAt("IVA", MARGIN + 154, y);
        drawRight("Total", PAGE_WIDTH - MARGIN, y);
        y += 5;
        line();
        y += 8;
    }

    private void drawTotalRow(String label, String value, boolean big) {
        canvas.drawText(label, MARGIN, y, paint);
        drawRight(value, PAGE_WIDTH - MARGIN, y);
        y += big ? 16 : 13;
    }

    private void line() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.7f);
        paint.setColor(Color.rgb(90, 90, 90));
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void setFont(float size, boolean bold, boolean italic, int color) {
        paint.setTextSize(size);
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);
        int style = bold && italic ? Typeface.BOLD_ITALIC : bold ? Typeface.BOLD : italic ? Typeface.ITALIC : Typeface.NORMAL;
        paint.setTypeface(Typeface.create("sans-serif", style));
    }

    private void drawCentered(String text) {
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, PAGE_WIDTH / 2f, y, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawCenteredAt(String text, float centerX, float baselineY) {
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, centerX, baselineY, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawRight(String text, float rightX, float baselineY) {
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(text, rightX, baselineY, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawCenteredWrapped(String text, float lineHeight) {
        for (String line : wrap(text, CONTENT_WIDTH)) {
            drawCentered(line);
            y += lineHeight;
        }
    }

    private void drawWrapped(String text, float x, float width, float lineHeight) {
        for (String paragraph : text.split("\n", -1)) {
            if (paragraph.isEmpty()) {
                y += lineHeight;
                continue;
            }
            for (String line : wrap(paragraph, width)) {
                canvas.drawText(line, x, y, paint);
                y += lineHeight;
            }
        }
    }

    private List<String> wrap(String text, float maxWidth) {
        List<String> lines = new ArrayList<>();
        String safe = text == null ? "" : text.trim();
        if (safe.isEmpty()) {
            lines.add("");
            return lines;
        }
        String current = "";
        for (String word : safe.split("\\s+")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate;
            } else {
                lines.add(current);
                current = word;
            }
            while (paint.measureText(current) > maxWidth && current.length() > 1) {
                int cut = current.length() - 1;
                while (cut > 1 && paint.measureText(current.substring(0, cut)) > maxWidth) cut--;
                lines.add(current.substring(0, cut));
                current = current.substring(cut);
            }
        }
        if (!current.isEmpty()) lines.add(current);
        return lines;
    }
}
