package com.ivaanjc.facturadorobrador;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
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

/**
 * Genera el documento en dos tamaños, ambos con el logo de Obrador Belis:
 * folio A4 (595 x 842 pt) para enviar por WhatsApp o correo, y el tamaño
 * de siempre, 80 x 220 mm (227 x 624 pt), para el PDF descargado.
 */
final class PdfGenerator {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PdfDocument document;
    private PdfDocument.Page page;
    private Canvas canvas;
    private Bitmap logo;
    private boolean a4;
    private int pageWidth;
    private int pageHeight;
    private float margin;
    private int pageNumber;
    private float y;

    private float contentWidth() {
        return pageWidth - margin * 2;
    }

    void generate(File output, boolean esFactura, String numDoc, String emisor, Cliente cliente,
                  List<Item> items, Bitmap logoBitmap, boolean folioA4) throws Exception {
        logo = logoBitmap;
        a4 = folioA4;
        pageWidth = a4 ? 595 : 227;    // A4 / 80 mm en puntos
        pageHeight = a4 ? 842 : 624;   // A4 / 220 mm en puntos
        margin = a4 ? 42f : 11f;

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
        y += a4 ? 14 : 8;

        setFont(a4 ? 16 : 11, true, false, Color.rgb(43, 32, 24));
        String titulo = esFactura ? "FACTURA SIMPLIFICADA: " + numDoc : "TICKET DE VENTA: " + numDoc;
        drawCenteredWrapped(titulo, a4 ? 20 : 13);
        y += 2;

        setFont(a4 ? 10.5f : 8, false, false, Color.DKGRAY);
        String fecha = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date());
        drawCentered("Fecha: " + fecha);
        y += a4 ? 26 : 16;

        if (a4) {
            drawIssuerAndClient(esFactura, emisor, cliente);
        } else {
            drawSection("DATOS DEL EMISOR");
            setFont(8.5f, false, false, Color.BLACK);
            drawWrapped(emisor, margin, contentWidth(), 11);
            y += 6;
            if (esFactura && cliente != null && cliente.nombre != null && !cliente.nombre.trim().isEmpty()) {
                drawSection("CLIENTE");
                setFont(8.5f, false, false, Color.BLACK);
                String info = cliente.nombre + "\nNIF/CIF: " + cliente.nif + "\nDir: " + cliente.domicilio;
                drawWrapped(info, margin, contentWidth(), 11);
                y += 6;
            }
        }

        drawTableHeader();

        float fontItems = a4 ? 10.5f : 8;
        float lineItems = a4 ? 14 : 10.5f;
        setFont(fontItems, false, false, Color.BLACK);
        for (Item item : items) {
            List<String> descLines = wrap(item.desc, descWidth());
            float rowHeight = Math.max(a4 ? 18 : 13, descLines.size() * lineItems + 4);
            if (y + rowHeight > pageHeight - (a4 ? 48 : 24)) {
                finishPage();
                startPage();
                drawTableHeader();
                setFont(fontItems, false, false, Color.BLACK);
            }
            float rowY = y;
            float baseline = rowY + (a4 ? 12 : 9);
            for (int i = 0; i < descLines.size(); i++) {
                canvas.drawText(descLines.get(i), margin, baseline + i * lineItems, paint);
            }
            drawRight(String.format(Locale.US, "%.1f", item.cant), colCant(), baseline);
            drawRight(String.format(Locale.US, "%.2f", item.precio), colPrecio(), baseline);
            drawCenteredAt(item.iva + "%", colIva(), baseline);
            drawRight(String.format(Locale.US, "%.2f", item.total()), pageWidth - margin, baseline);
            y += rowHeight;
        }

        y += a4 ? 8 : 5;
        line();
        y += a4 ? 14 : 8;

        float totalsHeight = (a4 ? 92 : 62) + ivaDesglose.size() * (a4 ? 14 : 10);
        if (y + totalsHeight > pageHeight - (a4 ? 36 : 18)) {
            finishPage();
            startPage();
        }

        setFont(a4 ? 11.5f : 9, false, false, Color.BLACK);
        drawTotalRow("Base Imponible:", String.format(Locale.US, "%.2f EUR", base), false);
        drawTotalRow("Cuota IVA:", String.format(Locale.US, "%.2f EUR", totalIva), false);
        setFont(a4 ? 14 : 10.5f, true, false, Color.rgb(43, 32, 24));
        drawTotalRow("TOTAL:", String.format(Locale.US, "%.2f EUR", total), true);

        if (!ivaDesglose.isEmpty()) {
            y += 3;
            setFont(a4 ? 9.5f : 7.5f, false, false, Color.DKGRAY);
            for (Map.Entry<Integer, Double> entry : ivaDesglose.entrySet()) {
                double cuota = entry.getValue() * entry.getKey() / 100.0;
                String texto = String.format(Locale.US, "IVA %d%%: Base %.2f EUR | Cuota %.2f EUR",
                        entry.getKey(), entry.getValue(), cuota);
                if (a4) drawRight(texto, pageWidth - margin, y);
                else canvas.drawText(texto, margin, y, paint);
                y += a4 ? 14 : 10;
            }
        }

        y += a4 ? 22 : 10;
        setFont(a4 ? 11 : 8, false, true, Color.DKGRAY);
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

    private void drawIssuerAndClient(boolean esFactura, String emisor, Cliente cliente) {
        float colWidth = contentWidth() / 2 - 10;
        float leftX = margin;
        float rightX = margin + contentWidth() / 2 + 10;
        float top = y;

        setFont(10.5f, true, false, Color.rgb(43, 32, 24));
        canvas.drawText("DATOS DEL EMISOR", leftX, y, paint);
        boolean hayCliente = esFactura && cliente != null && cliente.nombre != null
                && !cliente.nombre.trim().isEmpty();
        if (hayCliente) canvas.drawText("CLIENTE", rightX, y, paint);
        y += 6;
        line();
        y += 16;

        float startY = y;
        setFont(10.5f, false, false, Color.BLACK);
        drawWrapped(emisor, leftX, colWidth, 14);
        float leftEnd = y;
        if (hayCliente) {
            y = startY;
            String info = cliente.nombre + "\nNIF/CIF: " + cliente.nif + "\nDir: " + cliente.domicilio;
            drawWrapped(info, rightX, colWidth, 14);
            y = Math.max(leftEnd, y);
        }
        y += 12;
    }

    private float descWidth() {
        return a4 ? 250 : 74;
    }

    private float colCant() {
        return a4 ? margin + 330 : margin + 102;
    }

    private float colPrecio() {
        return a4 ? margin + 405 : margin + 142;
    }

    private float colIva() {
        return a4 ? margin + 445 : margin + 154;
    }

    private void startPage() {
        pageNumber++;
        PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create();
        page = document.startPage(info);
        canvas = page.getCanvas();
        canvas.drawColor(Color.WHITE);
        y = margin + 4;
    }

    private void finishPage() {
        document.finishPage(page);
    }

    private void drawLogo() {
        if (logo == null) return;
        float targetHeight = a4 ? 150 : 72;
        float scale = targetHeight / logo.getHeight();
        float targetWidth = logo.getWidth() * scale;
        float maxWidth = contentWidth();
        if (targetWidth > maxWidth) {
            targetWidth = maxWidth;
            targetHeight = logo.getHeight() * (maxWidth / logo.getWidth());
        }
        float left = (pageWidth - targetWidth) / 2f;
        RectF dest = new RectF(left, y, left + targetWidth, y + targetHeight);
        paint.setFilterBitmap(true);
        canvas.drawBitmap(logo, null, dest, paint);
        y += targetHeight;
    }

    private void drawSection(String title) {
        setFont(9, true, false, Color.BLACK);
        canvas.drawText(title, margin, y, paint);
        y += 4;
        line();
        y += 11;
    }

    private void drawTableHeader() {
        line();
        y += a4 ? 16 : 11;
        setFont(a4 ? 10.5f : 8, true, false, Color.rgb(43, 32, 24));
        canvas.drawText("Articulo", margin, y, paint);
        drawCenteredAt("Cant", colCant() - (a4 ? 14 : 10), y);
        drawRight("Precio", colPrecio(), y);
        drawCenteredAt("IVA", colIva(), y);
        drawRight("Total", pageWidth - margin, y);
        y += a4 ? 7 : 5;
        line();
        y += a4 ? 12 : 8;
    }

    private void drawTotalRow(String label, String value, boolean big) {
        if (a4) {
            float labelX = pageWidth - margin - 230;
            canvas.drawText(label, labelX, y, paint);
        } else {
            canvas.drawText(label, margin, y, paint);
        }
        drawRight(value, pageWidth - margin, y);
        y += big ? (a4 ? 22 : 16) : (a4 ? 17 : 13);
    }

    private void line() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(a4 ? 0.9f : 0.7f);
        paint.setColor(Color.rgb(150, 125, 95));
        canvas.drawLine(margin, y, pageWidth - margin, y, paint);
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
        canvas.drawText(text, pageWidth / 2f, y, paint);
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
        for (String line : wrap(text, contentWidth())) {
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
